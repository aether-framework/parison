/*
 * Copyright (c) 2026 Splatgames.de Software and Contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package de.splatgames.parison.server.content.history.revert;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.patch.DocumentPatches;
import de.splatgames.parison.server.content.document.patch.JsonPaths;
import de.splatgames.parison.server.content.document.patch.LeafKind;
import de.splatgames.parison.server.content.document.patch.LeafOutcome;
import de.splatgames.parison.server.content.document.patch.PatchResult;
import de.splatgames.parison.server.content.document.patch.PathEdit;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks base-checked patches and the undo of an agent's work on translation tables, with two people and two agents
 * of one of them.
 *
 * <p>The seeded runs interleave changes of the person behind the agent, of a second person, of the agent (with fresh
 * and with outdated bases) and of the person's second agent, at random distances that make separate runs, and then
 * undo the agent's last run, its day or everything. A model replays every change of every value and states what each
 * must hold afterwards: the value before the agent's last uninterrupted run where the agent wrote last within the
 * window, and what it held otherwise. The stored table must match the model value for value; an agent change with an
 * outdated base must have been refused, naming who changed the value; and a second undo must change nothing. Fixed
 * cases cover the failure paths: a change between preview and confirmation, a token of another person or scope, a
 * revoked agent, entries the agent added and removed, and patches across documents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:agentrevert;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1", "parison.history.prune-cron=-"})
@ActiveProfiles("test")
@Import({AgentRevertTest.Clocks.class, RevertAgents.Beans.class})
final class AgentRevertTest {

    /**
     * Makes the names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The node factory.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The entries of a table.
     */
    private static final List<String> ENTRIES = List.of("019a0000-0000-7000-8000-000000000001",
            "019a0000-0000-7000-8000-000000000002", "019a0000-0000-7000-8000-000000000003");

    /**
     * The translated languages.
     */
    private static final List<String> LANGUAGES = List.of("de", "ja");

    /**
     * The port the server listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Applies patches.
     */
    @Autowired
    private DocumentPatches patches;

    /**
     * Undoes agents' work.
     */
    @Autowired
    private AgentRevert reverts;

    /**
     * Reads the tables.
     */
    @Autowired
    private DocumentService documents;

    /**
     * Finds the people.
     */
    @Autowired
    private UserRepository users;

    /**
     * The server's clock.
     */
    @Autowired
    private SettableClock clock;

    /**
     * Reads rows.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The agent connections the server knows.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * The person behind the agent.
     */
    private UserEntity aiko;

    /**
     * Another person of the project.
     */
    private UserEntity jonas;

    /**
     * Aiko's signed-in client.
     */
    private HttpTestClient aikos;

    /**
     * The project.
     */
    private UUID project;

    /**
     * The tables.
     */
    private List<UUID> tables;

    /**
     * Aiko's agent.
     */
    private AgentRef agent;

    /**
     * Aiko's second agent.
     */
    private AgentRef second;

    /**
     * Creates the people, the project and two tables with three entries in two languages.
     */
    @BeforeEach
    void createTables() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = "r" + RUN.incrementAndGet();
        final HttpTestClient owner = admin.createUser(this.port, run + "aiko");
        this.aikos = owner;
        admin.createUser(this.port, run + "jonas");
        final HttpTestClient.Answer created = owner.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Revert " + run)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(owner.send("PUT", created.location() + "/modules/core.translation", null).status())
                .isEqualTo(200);
        assertThat(owner.send("PUT", created.location() + "/members/" + run + "jonas", HttpTestClient.json(Map.of(
                "role", "EDITOR"))).status()).isEqualTo(200);
        this.project = UUID.fromString(created.location().substring(created.location().lastIndexOf('/') + 1));
        this.aiko = this.users.findByUsername(run + "aiko").orElseThrow();
        this.jonas = this.users.findByUsername(run + "jonas").orElseThrow();
        RevertAgents.switchAgents(this.jdbc, true);
        this.agent = RevertAgents.connect(this.connections, this.aiko, this.project.toString(), "core.translation",
                "Claude " + run);
        this.second = RevertAgents.connect(this.connections, this.aiko, this.project.toString(), "core.translation",
                "Lektor " + run);
        this.tables = new ArrayList<>();
        for (final String name : List.of("Items", "Quests")) {
            final HttpTestClient.Answer table = owner.send("POST", created.location() + "/documents",
                    HttpTestClient.json(Map.of("module", "core.translation", "type", "table", "name", name)));
            assertThat(table.status()).as(table.body()).isEqualTo(201);
            final UUID id = UUID.fromString(table.location().substring(table.location().lastIndexOf('/') + 1));
            this.tables.add(id);
            this.seed(id);
        }
    }

    /**
     * Switches agents off again.
     */
    @AfterEach
    void switchAgentsOff() {
        RevertAgents.switchAgents(this.jdbc, false);
    }

    /**
     * Returns the seeds: three in the gate, all in the long run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(3, 1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("an undo puts back exactly the agent's untouched run and never a later change of anyone else")
    void undoMatchesTheModel(final long seed) {
        final ChaosRun run = new ChaosRun("agent undo on tables", seed);
        final Map<String, List<Change>> history = new HashMap<>();
        final Map<String, String> values = new HashMap<>();
        for (final UUID table : this.tables) {
            for (final String entry : ENTRIES) {
                for (final String language : LANGUAGES) {
                    values.put(key(table, entry, language), "seed");
                }
            }
        }
        final List<String> keys = List.copyOf(values.keySet()).stream().sorted().toList();
        for (int step = 0; step < 40; step++) {
            this.clock.advance(Duration.ofSeconds(run.chance(0.2) ? 60L * (11 + run.below(20))
                    : 10L + run.below(240)));
            final String key = run.pick(keys);
            final String value = "s" + seed + "-" + step;
            final int who = run.below(5);
            final Actor actor = switch (who) {
                case 0 -> Actor.of(this.aiko);
                case 1 -> Actor.of(this.jonas);
                case 2 -> new Actor(this.aiko, this.second.withCall(UUID.randomUUID()));
                default -> new Actor(this.aiko, this.agent.withCall(UUID.randomUUID()));
            };
            final boolean outdated = who >= 3 && run.chance(0.2);
            final String base = outdated ? "never-" + step : values.get(key);
            run.step(actor.participant() + " sets " + key + " from " + base + " to " + value);
            final PatchResult result = this.patches.apply(actor, List.of(edit(key, base, value)));
            if (outdated) {
                run.require(!result.applied(), () -> "a change with an outdated base was stored");
                final LeafOutcome leaf = result.leaves().getFirst();
                run.require(leaf.kind() == LeafKind.REFUSED && leaf.by() != null
                        && text(leaf.current()).equals(values.get(key)), () -> "the refusal " + leaf
                        + " does not name what the value holds and who changed it");
                continue;
            }
            run.require(result.applied(), () -> "a change with the current base was refused: " + result);
            history.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new Change(actor, this.clock.instant(),
                    values.get(key), value));
            values.put(key, value);
        }
        final RevertWindow window = run.pick(List.of(RevertWindow.LAST_RUN, RevertWindow.TODAY, RevertWindow.ALL));
        final Instant since = this.since(window, history);
        run.step("undo " + window + " since " + since);
        final RevertScope scope = new RevertScope(this.agent.connectionId(), window, null);
        final RevertPreview preview = this.reverts.preview(Actor.of(this.aiko), scope);
        final RevertResult result = this.reverts.run(Actor.of(this.aiko), scope, preview.token());
        run.require(result.ran(), () -> "the undo did not run although nothing changed: " + result);
        int undone = 0;
        for (final String key : keys) {
            final List<Change> changes = history.getOrDefault(key, List.of());
            final String expected = since == null ? values.get(key) : expected(changes, values.get(key), since);
            final String actual = this.value(key);
            run.require(expected.equals(actual), () -> key + " holds " + actual + " after the undo, the model says "
                    + expected + "; changes " + changes);
            if (!expected.equals(values.get(key))) {
                undone++;
            }
        }
        final int undoneCount = undone;
        run.require(preview.documents().stream().mapToInt(DocumentRevert::undone).sum() == undoneCount,
                () -> "the preview counts " + preview.documents() + ", the model " + undoneCount);
        final RevertPreview again = this.reverts.preview(Actor.of(this.aiko), scope);
        run.require(again.documents().stream().mapToInt(DocumentRevert::undone).sum() == 0,
                () -> "a second preview still undoes " + again.documents());
        final Map<String, String> before = new HashMap<>();
        keys.forEach(key -> before.put(key, this.value(key)));
        run.require(this.reverts.run(Actor.of(this.aiko), scope, again.token()).ran(), () -> "a second undo failed");
        keys.forEach(key -> run.require(before.get(key).equals(this.value(key)), () -> "a second undo changed "
                + key));
    }

    @Test
    @DisplayName("a change between preview and confirmation stores nothing and answers the fresh preview")
    void changeBetweenPreviewAndConfirmation() {
        final String key = key(this.tables.getFirst(), ENTRIES.getFirst(), "ja");
        final String other = key(this.tables.getFirst(), ENTRIES.get(1), "ja");
        this.agentSets(key, "seed", "agent");
        this.agentSets(other, "seed", "agent too");
        final RevertScope scope = new RevertScope(this.agent.connectionId(), RevertWindow.LAST_RUN, null);
        final RevertPreview preview = this.reverts.preview(Actor.of(this.aiko), scope);
        assertThat(preview.documents()).singleElement().satisfies(document -> {
            assertThat(document.undone()).isEqualTo(2);
            assertThat(document.left()).isEmpty();
        });
        this.clock.advance(Duration.ofSeconds(5));
        assertThat(this.patches.apply(Actor.of(this.jonas), List.of(edit(key, "agent", "jonas"))).applied()).isTrue();
        final RevertResult stale = this.reverts.run(Actor.of(this.aiko), scope, preview.token());
        assertThat(stale.ran()).isFalse();
        assertThat(this.value(other)).as("nothing is stored by a stale confirmation").isEqualTo("agent too");
        assertThat(stale.fresh()).isNotNull();
        assertThat(stale.fresh().documents()).singleElement().satisfies(document -> {
            assertThat(document.undone()).isEqualTo(1);
            assertThat(document.left()).singleElement().satisfies(left -> {
                assertThat(left.path().toString()).isEqualTo(path(ENTRIES.getFirst(), "ja").toString());
                assertThat(left.by().personId()).isEqualTo(this.jonas.id());
                assertThat(left.by().agent()).isNull();
            });
        });
        final RevertResult done = this.reverts.run(Actor.of(this.aiko), scope, stale.fresh().token());
        assertThat(done.ran()).isTrue();
        assertThat(this.value(key)).isEqualTo("jonas");
        assertThat(this.value(other)).isEqualTo("seed");
        final Map<String, Object> row = this.jdbc.queryForMap("select user_id, agent_connection_id, kind from "
                + "content_change where document_id = ? and path = ? order by revision desc, changed_at desc "
                + "fetch first 1 rows only", this.tables.getFirst(), path(ENTRIES.get(1), "ja").toString());
        assertThat(row.get("user_id")).isEqualTo(this.aiko.id());
        assertThat(row.get("agent_connection_id")).as("the undo is the person's own change").isNull();
        assertThat(row.get("kind")).isEqualTo("restore");
    }

    @Test
    @DisplayName("a token works only for its person and scope, and another person finds nothing to undo")
    void tokenIsBound() {
        final String key = key(this.tables.getFirst(), ENTRIES.getFirst(), "de");
        this.agentSets(key, "seed", "agent");
        final RevertScope all = new RevertScope(this.agent.connectionId(), RevertWindow.ALL, null);
        final RevertPreview preview = this.reverts.preview(Actor.of(this.aiko), all);
        assertThat(this.reverts.preview(Actor.of(this.jonas), all).documents()).isEmpty();
        assertThat(this.reverts.run(Actor.of(this.jonas), all, preview.token()).ran()).isFalse();
        final RevertScope one = new RevertScope(this.agent.connectionId(), RevertWindow.ALL,
                this.tables.get(1));
        assertThat(this.reverts.run(Actor.of(this.aiko), one, preview.token()).ran()).isFalse();
        assertThat(this.reverts.run(Actor.of(this.aiko), all, "forged").ran()).isFalse();
        assertThat(this.value(key)).isEqualTo("agent");
        assertThatThrownBy(() -> this.reverts.preview(new Actor(this.aiko, this.second), all))
                .isInstanceOf(ApiException.class);
        assertThat(this.reverts.run(new Actor(this.aiko, this.agent), all, preview.token()).ran())
                .as("the agent may undo its own work, as its person").isTrue();
        assertThat(this.value(key)).isEqualTo("seed");
    }

    @Test
    @DisplayName("the work of a revoked agent can still be undone, document by document")
    void revokedAgentIsUndone() {
        final String first = key(this.tables.getFirst(), ENTRIES.getFirst(), "de");
        final String second = key(this.tables.get(1), ENTRIES.getFirst(), "de");
        this.agentSets(first, "seed", "one");
        this.agentSets(second, "seed", "two");
        this.connections.revokeNow(this.agent.connectionId());
        final RevertScope scope = new RevertScope(this.agent.connectionId(), RevertWindow.ALL, this.tables.get(1));
        final RevertPreview preview = this.reverts.preview(Actor.of(this.aiko), scope);
        assertThat(preview.documents()).extracting(DocumentRevert::documentId).containsExactly(this.tables.get(1));
        assertThat(this.reverts.run(Actor.of(this.aiko), scope, preview.token()).ran()).isTrue();
        assertThat(this.value(first)).isEqualTo("one");
        assertThat(this.value(second)).isEqualTo("seed");
    }

    @Test
    @DisplayName("entries the agent added are removed and entries it removed come back, unless someone built on them")
    void addedAndRemovedEntries() {
        final UUID table = this.tables.getFirst();
        final String added = "019a0000-0000-7000-8000-0000000000a1";
        final String kept = "019a0000-0000-7000-8000-0000000000a2";
        final ObjectNode entry = NODES.objectNode().put("id", added).put("key", "added");
        entry.putObject("texts").putObject("en").put("text", "Added");
        final ObjectNode other = NODES.objectNode().put("id", kept).put("key", "kept");
        other.putObject("texts").putObject("en").put("text", "Kept");
        final JsonNode removed = JsonPaths.valueAt(this.content(table), DocumentPath.ROOT.property("entries")
                .element(ENTRIES.get(2)));
        final PatchResult result = this.patches.apply(new Actor(this.aiko, this.agent.withCall(UUID.randomUUID())),
                List.of(new PathEdit(table, DocumentPath.ROOT.property("entries").element(added), null, entry),
                        new PathEdit(table, DocumentPath.ROOT.property("entries").element(kept), null, other),
                        new PathEdit(table, DocumentPath.ROOT.property("entries").element(ENTRIES.get(2)), removed,
                                null)));
        assertThat(result.applied()).as(result.toString()).isTrue();
        this.clock.advance(Duration.ofSeconds(30));
        final DocumentPath keptText = DocumentPath.ROOT.property("entries").element(kept).property("texts")
                .property("en").property("text");
        assertThat(this.patches.apply(Actor.of(this.jonas), List.of(new PathEdit(table, keptText,
                NODES.stringNode("Kept"), NODES.stringNode("Jonas kept it")))).applied()).isTrue();
        final RevertScope scope = new RevertScope(this.agent.connectionId(), RevertWindow.LAST_RUN, table);
        final RevertPreview preview = this.reverts.preview(Actor.of(this.aiko), scope);
        assertThat(preview.documents().getFirst().left()).extracting(left -> left.path().toString())
                .as("an added entry someone wrote into stays whole").contains(keptText.toString())
                .allMatch(path -> path.startsWith(entriesPath(kept)));
        assertThat(this.reverts.run(Actor.of(this.aiko), scope, preview.token()).ran()).isTrue();
        final JsonNode after = this.content(table);
        final DocumentPath entries = DocumentPath.ROOT.property("entries");
        assertThat(JsonPaths.valueAt(after, entries.element(added))).as("the untouched added entry is gone").isNull();
        assertThat(JsonPaths.valueAt(after, keptText)).isNotNull();
        assertThat(JsonPaths.valueAt(after, keptText).stringValue()).isEqualTo("Jonas kept it");
        assertThat(JsonPaths.valueAt(after, entries.element(kept).property("key"))).as("the kept entry keeps its key")
                .isNotNull();
        assertThat(JsonPaths.same(JsonPaths.valueAt(after, entries.element(ENTRIES.get(2))), removed))
                .as("the removed entry is back as it was").isTrue();
    }

    @Test
    @DisplayName("a patch is all or nothing across documents, and an unchanged base is already done")
    void patchAcrossDocuments() {
        final String first = key(this.tables.getFirst(), ENTRIES.getFirst(), "de");
        final String second = key(this.tables.get(1), ENTRIES.getFirst(), "de");
        this.clock.advance(Duration.ofSeconds(1));
        assertThat(this.patches.apply(Actor.of(this.jonas), List.of(edit(second, "seed", "jonas"))).applied())
                .isTrue();
        final PatchResult refused = this.patches.apply(new Actor(this.aiko, this.agent.withCall(UUID.randomUUID())),
                List.of(edit(first, "seed", "agent"), edit(second, "seed", "agent")));
        assertThat(refused.applied()).isFalse();
        assertThat(refused.leaves()).extracting(LeafOutcome::kind).containsExactly(LeafKind.APPLIED,
                LeafKind.REFUSED);
        assertThat(refused.leaves().get(1).by()).isNotNull();
        assertThat(refused.leaves().get(1).by().personId()).isEqualTo(this.jonas.id());
        assertThat(refused.leaves().get(1).by().displayName()).isEqualTo(this.jonas.displayName());
        assertThat(this.value(first)).as("nothing is stored when any value is refused").isEqualTo("seed");
        final PatchResult done = this.patches.apply(new Actor(this.aiko, this.agent.withCall(UUID.randomUUID())),
                List.of(edit(first, "seed", "agent"), edit(second, "seed", "jonas")));
        assertThat(done.applied()).isTrue();
        assertThat(done.leaves()).extracting(LeafOutcome::kind).containsExactly(LeafKind.APPLIED, LeafKind.ALREADY);
        assertThat(this.value(first)).isEqualTo("agent");
        final Map<String, Object> row = this.jdbc.queryForMap("select agent_connection_id, agent_call_id from "
                + "content_change where document_id = ? and path = ? order by revision desc fetch first 1 rows only",
                this.tables.getFirst(), path(ENTRIES.getFirst(), "de").toString());
        assertThat(row.get("agent_connection_id")).isEqualTo(this.agent.connectionId());
        assertThat(row.get("agent_call_id")).isNotNull();
        assertThat(this.patches.apply(Actor.of(this.aiko), List.of(new PathEdit(this.tables.getFirst(),
                DocumentPath.ROOT.property("entries").element(ENTRIES.getFirst()).property("id"),
                NODES.stringNode(ENTRIES.getFirst()), NODES.stringNode("x")))).leaves().getFirst().kind())
                .as("an element's id is never set").isEqualTo(LeafKind.REFUSED);
        assertThatThrownBy(() -> this.patches.apply(Actor.of(this.aiko), List.of())).isInstanceOf(
                ApiException.class);
    }

    @Test
    @DisplayName("an undo touches stored changes only and leaves the agent's open suggestions open")
    void suggestionsStayOpen() {
        final String key = key(this.tables.getFirst(), ENTRIES.getFirst(), "de");
        this.agentSets(key, "seed", "agent");
        final UUID suggestion = UUID.randomUUID();
        this.jdbc.update("insert into suggestion (id, project_id, document_id, connection_id, person_id, agent_name, "
                + "call_id, kind, target, base, proposed, status, created_at) values (?, ?, ?, ?, ?, ?, ?, 'PATH', ?, "
                + "?, ?, 'OPEN', ?)", suggestion, this.project, this.tables.getFirst(), this.agent.connectionId(),
                this.aiko.id(), this.agent.name(), UUID.randomUUID(), "{\"path\":\""
                + path(ENTRIES.get(1), "de") + "\"}", "\"seed\"", "\"proposed\"",
                OffsetDateTime.ofInstant(this.clock.instant(), ZoneOffset.UTC));
        final RevertScope scope = new RevertScope(this.agent.connectionId(), RevertWindow.ALL, null);
        final RevertPreview preview = this.reverts.preview(Actor.of(this.aiko), scope);
        assertThat(preview.suggestionsToReject()).isZero();
        final RevertResult result = this.reverts.run(Actor.of(this.aiko), scope, preview.token());
        assertThat(result.ran()).isTrue();
        assertThat(result.rejectedSuggestions()).isZero();
        assertThat(this.value(key)).isEqualTo("seed");
        assertThat(this.jdbc.queryForObject("select status from suggestion where id = ?", String.class, suggestion))
                .isEqualTo("OPEN");
    }

    @Test
    @DisplayName("the API previews, refuses a request without window or token, and runs what was confirmed")
    void restPreviewAndRun() {
        final String key = key(this.tables.getFirst(), ENTRIES.getFirst(), "ja");
        this.agentSets(key, "seed", "agent");
        final String base = "/api/v1/agents/" + this.agent.connectionId() + "/revert";
        assertThat(this.aikos.send("POST", base + "/preview", "{}").status()).isEqualTo(422);
        final HttpTestClient.Answer preview = this.aikos.send("POST", base + "/preview",
                HttpTestClient.json(Map.of("window", "LAST_RUN")));
        assertThat(preview.status()).as(preview.body()).isEqualTo(200);
        assertThat(preview.tree().path("undone").asInt()).isEqualTo(1);
        assertThat(preview.tree().path("documents").get(0).path("project").asString())
                .isEqualTo(this.project.toString());
        assertThat(this.aikos.send("POST", base, HttpTestClient.json(Map.of("window", "LAST_RUN"))).status())
                .isEqualTo(422);
        final HttpTestClient.Answer stale = this.aikos.send("POST", base, HttpTestClient.json(Map.of("window",
                "LAST_RUN", "token", "outdated")));
        assertThat(stale.status()).isEqualTo(200);
        assertThat(stale.tree().path("ran").asBoolean()).isFalse();
        assertThat(stale.tree().path("fresh").path("token").asString()).isEqualTo(preview.tree().path("token")
                .asString());
        final HttpTestClient.Answer done = this.aikos.send("POST", base, HttpTestClient.json(Map.of("window",
                "LAST_RUN", "token", preview.tree().path("token").asString())));
        assertThat(done.status()).as(done.body()).isEqualTo(200);
        assertThat(done.tree().path("ran").asBoolean()).isTrue();
        assertThat(done.tree().has("fresh")).isFalse();
        assertThat(this.value(key)).isEqualTo("seed");
    }

    /**
     * Returns the path of an entry as text.
     *
     * @param entry the entry's id
     * @return the path
     */
    @NotNull
    private static String entriesPath(@NotNull final String entry) {
        return DocumentPath.ROOT.property("entries").element(entry).toString();
    }

    /**
     * Fills a table with the entries, each with an English source and the seed value in every language.
     *
     * @param table the table
     */
    private void seed(@NotNull final UUID table) {
        final JsonNode content = this.content(table);
        final ArrayNode entries = NODES.arrayNode();
        for (final String id : ENTRIES) {
            final ObjectNode entry = entries.addObject().put("id", id).put("key", "k" + id.substring(id.length() - 1));
            final ObjectNode texts = entry.putObject("texts");
            texts.putObject("en").put("text", "Source");
            for (final String language : LANGUAGES) {
                texts.putObject(language).put("text", "seed");
            }
        }
        final ArrayNode locales = NODES.arrayNode().add("en").add("de").add("ja");
        final PatchResult result = this.patches.apply(Actor.of(this.aiko), List.of(
                new PathEdit(table, DocumentPath.ROOT.property("locales"),
                        JsonPaths.valueAt(content, DocumentPath.ROOT.property("locales")), locales),
                new PathEdit(table, DocumentPath.ROOT.property("entries"),
                        JsonPaths.valueAt(content, DocumentPath.ROOT.property("entries")), entries)));
        assertThat(result.applied()).as(result.toString()).isTrue();
    }

    /**
     * Lets the agent change one value in a call of its own.
     *
     * @param key   the value's key
     * @param base  what the agent read
     * @param value what it writes
     */
    private void agentSets(@NotNull final String key, @NotNull final String base, @NotNull final String value) {
        this.clock.advance(Duration.ofSeconds(5));
        final PatchResult result = this.patches.apply(new Actor(this.aiko, this.agent.withCall(UUID.randomUUID())),
                List.of(edit(key, base, value)));
        assertThat(result.applied()).as(result.toString()).isTrue();
    }

    /**
     * Returns the start of a window as the model sees it.
     *
     * @param window  the window
     * @param history the changes per value
     * @return the start, or {@code null} if the agent changed nothing
     */
    @Nullable
    private Instant since(@NotNull final RevertWindow window, @NotNull final Map<String, List<Change>> history) {
        final List<Instant> times = new ArrayList<>();
        history.values().forEach(changes -> changes.stream().filter(change -> this.agent.connectionId().equals(
                change.actor().agent() == null ? null : change.actor().agent().connectionId())).forEach(change ->
                times.add(change.at())));
        if (times.isEmpty()) {
            return null;
        }
        return switch (window) {
            case ALL -> Instant.EPOCH;
            case TODAY -> LocalDate.now(this.clock).atStartOfDay(this.clock.getZone()).toInstant();
            case LAST_RUN -> {
                times.sort(null);
                Instant start = times.getLast();
                for (int index = times.size() - 2; index >= 0; index--) {
                    if (Duration.between(times.get(index), start).compareTo(AgentReverts.RUN_GAP) > 0) {
                        break;
                    }
                    start = times.get(index);
                }
                yield start;
            }
        };
    }

    /**
     * Tells whether a change is the agent's within a window.
     *
     * @param change the change
     * @param since  the start of the window
     * @return {@code true} if the agent made it at or after {@code since}
     */
    private boolean agents(@NotNull final Change change, @NotNull final Instant since) {
        final AgentRef by = change.actor().agent();
        return by != null && by.connectionId().equals(this.agent.connectionId()) && !change.at().isBefore(since);
    }

    /**
     * Replays a value's changes and says what it must hold after the undo.
     *
     * @param changes the value's changes, oldest first
     * @param current what it holds now
     * @param since   the start of the window
     * @return what it must hold
     */
    @NotNull
    private String expected(@NotNull final List<Change> changes,
                            @NotNull final String current,
                            @NotNull final Instant since) {
        String before = current;
        for (int index = changes.size() - 1; index >= 0 && this.agents(changes.get(index), since); index--) {
            before = changes.get(index).before();
        }
        return before;
    }

    /**
     * Reads a table as Aiko sees it.
     *
     * @param table the table
     * @return its content
     */
    @NotNull
    private JsonNode content(@NotNull final UUID table) {
        return this.documents.read(this.project, table, this.aiko).content();
    }

    /**
     * Reads one value.
     *
     * @param key the value's key
     * @return its text
     */
    @NotNull
    private String value(@NotNull final String key) {
        final String[] parts = key.split("\\|", -1);
        return text(JsonPaths.valueAt(this.content(UUID.fromString(parts[0])), path(parts[1], parts[2])));
    }

    /**
     * Builds the edit of one value.
     *
     * @param key   the value's key
     * @param base  what the editor read
     * @param value what it writes
     * @return the edit
     */
    @NotNull
    private static PathEdit edit(@NotNull final String key, @NotNull final String base, @NotNull final String value) {
        final String[] parts = key.split("\\|", -1);
        return new PathEdit(UUID.fromString(parts[0]), path(parts[1], parts[2]), NODES.stringNode(base),
                NODES.stringNode(value));
    }

    /**
     * Returns the key of one value.
     *
     * @param table    the table
     * @param entry    the entry
     * @param language the language
     * @return the key
     */
    @NotNull
    private static String key(@NotNull final UUID table, @NotNull final String entry, @NotNull final String language) {
        return table + "|" + entry + "|" + language;
    }

    /**
     * Returns the path of a text.
     *
     * @param entry    the entry
     * @param language the language
     * @return the path
     */
    @NotNull
    private static DocumentPath path(@NotNull final String entry, @NotNull final String language) {
        return DocumentPath.ROOT.property("entries").element(entry).property("texts").property(language)
                .property("text");
    }

    /**
     * Reads a text value.
     *
     * @param value the value, or {@code null}
     * @return its text, or {@code <absent>}
     */
    @NotNull
    private static String text(@Nullable final JsonNode value) {
        return value == null ? "<absent>" : value.stringValue();
    }

    /**
     * One change of a value in the model.
     *
     * @param actor  who made it
     * @param at     when
     * @param before the value before
     * @param after  the value after
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Change(@NotNull Actor actor, @NotNull Instant at, @NotNull String before, @NotNull String after) {
    }

    /**
     * Gives the server a clock the test moves.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {

        /**
         * Creates the configuration.
         */
        Clocks() {
        }

        /**
         * Returns the clock every component of the server uses.
         *
         * @return the clock
         */
        @NotNull
        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }
    }
}
