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

package de.splatgames.parison.server.content.suggestion;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.document.patch.DocumentPatches;
import de.splatgames.parison.server.content.document.patch.JsonPaths;
import de.splatgames.parison.server.content.document.patch.PatchResult;
import de.splatgames.parison.server.content.document.patch.PathEdit;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.suggestion.service.AcceptOutcome;
import de.splatgames.parison.server.content.suggestion.service.AcceptResult;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionDraft;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import de.splatgames.parison.server.content.suggestion.service.SuggestionStatus;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.policy.AgentModes;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicyService;
import de.splatgames.parison.server.identity.agent.policy.Routing;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Seeded model-based run of suggestions on a translation table: two people and two agents, one of them in each of the
 * four modes, interleave stored changes, suggestions with fresh and outdated bases, accepting and rejecting.
 *
 * <p>Every agent change is routed by the server's own {@link AgentModes}, so the mode, not the test, decides what
 * waits; a deletion waits in every mode but "accept all". A model replays every stored and accepted change and the
 * life of every suggestion. After every step (the statuses on half of the steps, so accepting also meets suggestions
 * that went stale unnoticed):
 * <ul>
 *   <li>the table holds exactly the model's values: no suggestion landed without being accepted;</li>
 *   <li>no value an agent proposed and nobody accepted appears anywhere in the table;</li>
 *   <li>every suggestion has the model's status: open while its base or its proposal still holds, stale from the
 *       first moment neither does, and stale for ever after;</li>
 *   <li>an accepted suggestion wrote exactly its proposal, in a history row naming its agent and its tool call (what
 *       the agent's undo reverts), and a stale one was never applied;</li>
 *   <li>the second agent sees only its own suggestions.</li>
 * </ul>
 * At the end an export of the project carries no pending proposal either.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:suggestionchaos;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1"})
@ActiveProfiles("test")
@Import(SuggestionRig.Beans.class)
final class SuggestionChaosTest {

    /**
     * Makes the names of every run unique, because the runs share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * Builds JSON.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The entries of the table.
     */
    private static final List<String> ENTRIES = List.of("019a0000-0000-7000-8000-0000000000a1",
            "019a0000-0000-7000-8000-0000000000a2", "019a0000-0000-7000-8000-0000000000a3");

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
     * Keeps and decides suggestions.
     */
    @Autowired
    private Suggestions suggestions;

    /**
     * Applies stored changes.
     */
    @Autowired
    private DocumentPatches patches;

    /**
     * Reads the table.
     */
    @Autowired
    private DocumentService documents;

    /**
     * Finds the table's place.
     */
    @Autowired
    private DocumentRepository rows;

    /**
     * Routes an agent's change.
     */
    @Autowired
    private AgentModes modes;

    /**
     * Answers what the agents may do.
     */
    @Autowired
    private Permissions permissions;

    /**
     * Lets agents of the project delete, which is off by default.
     */
    @Autowired
    private AgentPolicyService policies;

    /**
     * Finds the people.
     */
    @Autowired
    private UserRepository users;

    /**
     * Reads the history and switches agents on.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The agent connections the server knows.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * The owner, behind the first agent.
     */
    private UserEntity aiko;

    /**
     * An editor, behind the second agent.
     */
    private UserEntity jonas;

    /**
     * Aiko's browser, for the export.
     */
    private HttpTestClient aikos;

    /**
     * The project.
     */
    private UUID project;

    /**
     * The table.
     */
    private UUID table;

    /**
     * Switches agents on.
     */
    @BeforeEach
    void switchAgentsOn() {
        SuggestionRig.switchAgents(this.jdbc, true);
    }

    /**
     * Switches agents off again.
     */
    @AfterEach
    void switchAgentsOff() {
        SuggestionRig.switchAgents(this.jdbc, false);
    }

    /**
     * Returns every mode with the seeds: three in the gate, all in the long run.
     *
     * @return the arguments, mode and seed
     */
    @NotNull
    static Stream<Arguments> runs() {
        return Arrays.stream(AgentMode.values()).flatMap(mode -> ChaosRun.seeds(3, 11, 12, 13, 14, 15, 16, 17, 18)
                .mapToObj(seed -> Arguments.of(mode, seed)));
    }

    @ParameterizedTest(name = "{0}, seed {1}")
    @MethodSource("runs")
    @DisplayName("a suggestion lands only when accepted, exactly, never stale, and never leaks into reads or exports")
    void suggestionsMatchTheModel(@NotNull final AgentMode mode, final long seed) {
        this.createTable();
        final ChaosRun run = new ChaosRun("suggestions on a table, " + mode, seed);
        final AgentRef first = SuggestionRig.connect(this.connections, this.aiko, this.project.toString(),
                "core.translation", "Claude " + seed, mode, mode == AgentMode.SUGGEST_PER_AREA);
        final AgentRef second = SuggestionRig.connect(this.connections, this.jonas, this.project.toString(),
                "core.translation", "Lektor " + seed, AgentMode.ACCEPT_ALL, false);
        final Map<String, String> values = new HashMap<>();
        for (final String leaf : leaves()) {
            values.put(leaf, "seed");
        }
        final List<Model> models = new ArrayList<>();
        final List<String> leaves = leaves();
        final Routing deletion = this.modes.route(this.permissions.of(this.project, new Actor(this.aiko, first)),
                Action.DELETE, this.place(), false);
        run.require(deletion == (mode == AgentMode.ACCEPT_ALL ? Routing.STORE : Routing.SUGGEST), () -> "a deletion "
                + "in the mode " + mode + " is routed " + deletion);
        for (int step = 0; step < 36; step++) {
            final int choice = run.below(10);
            final String leaf = run.pick(leaves);
            if (choice < 3) {
                final UserEntity person = run.chance(0.5) ? this.aiko : this.jonas;
                final String value = "p" + step;
                run.step(person.username() + " sets " + leaf + " to " + value);
                final PatchResult result = this.patches.apply(Actor.of(person), List.of(this.edit(leaf,
                        values.get(leaf), value)));
                run.require(result.applied(), () -> "a person's change with the current base was refused: " + result);
                values.put(leaf, value);
            } else if (choice < 6) {
                final boolean fresh = run.chance(0.8);
                final String base = fresh ? values.get(leaf) : "outdated";
                final boolean asks = run.chance(0.3);
                final Actor agent = new Actor(this.aiko, first.withCall(UUID.randomUUID()));
                final Routing routing = this.modes.route(this.permissions.of(this.project, agent), Action.CHANGE,
                        this.place(), asks);
                run.step("agent " + mode + " changes " + leaf + " from " + base + (asks ? ", asking to suggest" : "")
                        + ": " + routing);
                if (mode == AgentMode.SUGGEST_FIRST || mode == AgentMode.SUGGEST_PER_AREA || asks) {
                    run.require(routing == Routing.SUGGEST, () -> "the mode " + mode + " let a change through: "
                            + routing);
                }
                if (routing == Routing.STORE) {
                    final String value = "s" + step;
                    final PatchResult result = this.patches.apply(agent, List.of(this.edit(leaf, base, value)));
                    run.require(result.applied() == fresh, () -> "a stored agent change with "
                            + (fresh ? "a fresh" : "an outdated") + " base: " + result);
                    if (fresh) {
                        values.put(leaf, value);
                    }
                } else if (routing == Routing.SUGGEST) {
                    this.propose(run, models, agent, "A", leaf, base, "A" + step, values);
                }
            } else if (choice == 6) {
                final Actor agent = new Actor(this.jonas, second.withCall(UUID.randomUUID()));
                run.step("second agent suggests " + leaf);
                this.propose(run, models, agent, "B", leaf, values.get(leaf), "B" + step, values);
            } else if (choice < 9) {
                final List<Model> pending = models.stream().filter(model -> model.state == SuggestionStatus.OPEN
                        || model.state == SuggestionStatus.STALE || model.state == SuggestionStatus.REJECTED).toList();
                if (!pending.isEmpty()) {
                    final Model model = run.pick(pending);
                    final UserEntity person = run.chance(0.5) ? this.aiko : this.jonas;
                    run.step(person.username() + " accepts " + model);
                    this.accept(run, model, person, values);
                }
            } else {
                final List<Model> pending = models.stream().filter(model -> model.state == SuggestionStatus.OPEN
                        || model.state == SuggestionStatus.STALE).toList();
                if (!pending.isEmpty()) {
                    final Model model = run.pick(pending);
                    run.step("aiko rejects " + model);
                    final String before = this.text();
                    this.suggestions.reject(Actor.of(this.aiko), model.id);
                    model.state = SuggestionStatus.REJECTED;
                    run.require(before.equals(this.text()), () -> "rejecting changed the table");
                }
            }
            this.check(run, models, values, second);
        }
        final String exported = SuggestionRig.text(this.aikos.download("POST", "/api/v1/projects/" + this.project
                + "/export", null).body());
        for (final Model model : models) {
            if (model.state != SuggestionStatus.ACCEPTED) {
                run.require(!exported.contains("\"" + model.proposed + "\"") && !exported.contains(","
                        + model.proposed + "\n") && !exported.contains(model.proposed + ","), () ->
                        "the export carries the pending proposal " + model);
            }
        }
    }

    /**
     * Lets an agent suggest and records the suggestion in the model.
     *
     * @param run      the run
     * @param models   the model's suggestions
     * @param agent    the agent with its call
     * @param who      {@code A} or {@code B}
     * @param leaf     the leaf
     * @param base     what the agent read
     * @param proposed what it proposes
     * @param values   the model's values
     */
    private void propose(@NotNull final ChaosRun run,
                         @NotNull final List<Model> models,
                         @NotNull final Actor agent,
                         @NotNull final String who,
                         @NotNull final String leaf,
                         @NotNull final String base,
                         @NotNull final String proposed,
                         @NotNull final Map<String, String> values) {
        final Suggestion stored = this.suggestions.propose(agent, new SuggestionDraft(this.project, this.table,
                SuggestionKind.PATH, NODES.objectNode().put("path", path(leaf).toString()), NODES.stringNode(base),
                NODES.stringNode(proposed), "because " + proposed));
        for (final Model model : models) {
            // Suggesting marks the agent's outdated suggestions stale first; a fitting one on the leaf is replaced.
            if (model.who.equals(who) && model.state == SuggestionStatus.OPEN) {
                if (!values.get(model.leaf).equals(model.base) && !values.get(model.leaf).equals(model.proposed)) {
                    model.state = SuggestionStatus.STALE;
                } else if (model.leaf.equals(leaf)) {
                    model.state = null;
                }
            }
        }
        final boolean stale = !values.get(leaf).equals(base) && !values.get(leaf).equals(proposed);
        final Model model = new Model(stored.id(), who, leaf, base, proposed, stored.callId(),
                Objects.requireNonNull(agent.agent()).connectionId());
        model.state = stale ? SuggestionStatus.STALE : SuggestionStatus.OPEN;
        models.add(model);
        run.require(stored.status() == model.state, () -> "a new suggestion is " + stored.status() + ", the model "
                + "says " + model.state);
    }

    /**
     * Accepts a suggestion and checks the outcome against the model.
     *
     * @param run    the run
     * @param model  the suggestion
     * @param person who accepts
     * @param values the model's values
     */
    private void accept(@NotNull final ChaosRun run,
                        @NotNull final Model model,
                        @NotNull final UserEntity person,
                        @NotNull final Map<String, String> values) {
        final String before = this.text();
        final Integer rowsBefore = this.jdbc.queryForObject("select count(*) from content_change where "
                + "agent_call_id = ? and agent_connection_id = ?", Integer.class, model.callId, model.connectionId);
        final AcceptResult result = this.suggestions.accept(Actor.of(person), model.id);
        if (model.state == SuggestionStatus.OPEN && !values.get(model.leaf).equals(model.base)
                && !values.get(model.leaf).equals(model.proposed)) {
            model.state = SuggestionStatus.STALE;
        }
        switch (Objects.requireNonNull(model.state)) {
            case OPEN -> {
                run.require(result.outcome() == AcceptOutcome.ACCEPTED, () -> "an open suggestion was not "
                        + "accepted: " + result);
                final boolean changes = !values.get(model.leaf).equals(model.proposed);
                values.put(model.leaf, model.proposed);
                model.state = SuggestionStatus.ACCEPTED;
                run.require(result.suggestion().decidedBy() != null
                        && result.suggestion().decidedBy().equals(person.id()), () -> "the acceptance does not "
                        + "name who accepted: " + result.suggestion());
                if (changes) {
                    final Integer rowsAfter = this.jdbc.queryForObject("select count(*) from content_change where "
                                    + "agent_call_id = ? and agent_connection_id = ?", Integer.class, model.callId,
                            model.connectionId);
                    run.require(rowsAfter != null && rowsBefore != null && rowsAfter > rowsBefore, () -> "the "
                            + "accepted change has no history row naming its agent and call");
                }
            }
            case STALE -> {
                run.require(result.outcome() == AcceptOutcome.STALE, () -> "a stale suggestion was " + result);
                run.require(before.equals(this.text()), () -> "a stale suggestion changed the table");
            }
            case REJECTED -> {
                run.require(result.outcome() == AcceptOutcome.REFUSED, () -> "a rejected suggestion was " + result);
                run.require(before.equals(this.text()), () -> "a rejected suggestion changed the table");
            }
            default -> throw run.failure("unexpected model state " + model.state);
        }
    }

    /**
     * Checks the table and every suggestion against the model.
     *
     * @param run    the run
     * @param models the model's suggestions
     * @param values the model's values
     * @param second the second agent
     */
    private void check(@NotNull final ChaosRun run,
                       @NotNull final List<Model> models,
                       @NotNull final Map<String, String> values,
                       @NotNull final AgentRef second) {
        final JsonNode content = this.content();
        for (final String leaf : leaves()) {
            final JsonNode value = JsonPaths.valueAt(content, path(leaf));
            final String held = value == null ? null : value.asString();
            run.require(values.get(leaf).equals(held), () -> leaf + " holds " + held + ", the model says "
                    + values.get(leaf));
        }
        final String text = content.toString();
        for (final Model model : models) {
            if (model.state != SuggestionStatus.ACCEPTED) {
                run.require(!text.contains("\"" + model.proposed + "\""), () -> "the table shows the pending "
                        + "proposal " + model);
            }
        }
        // Half of the steps nobody reads the suggestions, so accepting meets suggestions that went stale unnoticed
        // and must refuse them itself.
        if (run.chance(0.5)) {
            return;
        }
        for (final Model model : models) {
            if (model.state == SuggestionStatus.OPEN && !values.get(model.leaf).equals(model.base)
                    && !values.get(model.leaf).equals(model.proposed)) {
                model.state = SuggestionStatus.STALE;
            }
        }
        final Map<UUID, SuggestionStatus> listed = new HashMap<>();
        for (final Suggestion suggestion : this.suggestions.open(Actor.of(this.aiko), this.project, this.table)) {
            listed.put(suggestion.id(), suggestion.status());
        }
        for (final Model model : models) {
            final SuggestionStatus expected = model.state == SuggestionStatus.OPEN
                    || model.state == SuggestionStatus.STALE ? model.state : null;
            run.require(Objects.equals(listed.get(model.id), expected), () -> model + " is listed as "
                    + listed.get(model.id) + ", the model says " + expected);
        }
        final Actor secondAgent = new Actor(this.jonas, second);
        for (final Suggestion seen : this.suggestions.open(secondAgent, this.project, this.table)) {
            run.require(seen.connectionId().equals(second.connectionId()), () -> "the second agent sees another "
                    + "agent's suggestion " + seen.id());
        }
    }

    /**
     * Creates the people, the project and the table with three entries in two languages, all holding "seed".
     */
    private void createTable() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = "sc" + RUN.incrementAndGet();
        this.aikos = admin.createUser(this.port, run + "aiko");
        admin.createUser(this.port, run + "jonas");
        final HttpTestClient.Answer created = this.aikos.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Suggestions " + run)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(this.aikos.send("PUT", created.location() + "/modules/core.translation", null).status())
                .isEqualTo(200);
        assertThat(this.aikos.send("PUT", created.location() + "/members/" + run + "jonas",
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        this.project = UUID.fromString(created.location().substring(created.location().lastIndexOf('/') + 1));
        this.aiko = this.users.findByUsername(run + "aiko").orElseThrow();
        this.jonas = this.users.findByUsername(run + "jonas").orElseThrow();
        final HttpTestClient.Answer table = this.aikos.send("POST", created.location() + "/documents",
                HttpTestClient.json(Map.of("module", "core.translation", "type", "table", "name", "Items")));
        assertThat(table.status()).as(table.body()).isEqualTo(201);
        this.table = UUID.fromString(table.location().substring(table.location().lastIndexOf('/') + 1));
        final JsonNode content = this.content();
        final ArrayNode entries = NODES.arrayNode();
        for (final String id : ENTRIES) {
            final ObjectNode entry = entries.addObject().put("id", id).put("key", "k" + id.substring(id.length() - 1));
            final ObjectNode texts = entry.putObject("texts");
            texts.putObject("en").put("text", "Source");
            for (final String language : LANGUAGES) {
                texts.putObject(language).put("text", "seed");
            }
        }
        final PatchResult result = this.patches.apply(Actor.of(this.aiko), List.of(
                new PathEdit(this.table, DocumentPath.ROOT.property("locales"), JsonPaths.valueAt(content,
                        DocumentPath.ROOT.property("locales")), NODES.arrayNode().add("en").add("de").add("ja")),
                new PathEdit(this.table, DocumentPath.ROOT.property("entries"), JsonPaths.valueAt(content,
                        DocumentPath.ROOT.property("entries")), entries)));
        assertThat(result.applied()).as(result.toString()).isTrue();
        this.policies.change(this.aiko, this.project, AgentMode.ACCEPT_ALL, EnumSet.allOf(Action.class), false, false);
    }

    /**
     * Returns where the table sits.
     *
     * @return the place
     */
    @NotNull
    private DocumentPlace place() {
        final DocumentEntity document = this.rows.findById(this.table).orElseThrow();
        return new DocumentPlace(this.project, this.table, document.moduleId(), document.typeName(),
                document.folderId());
    }

    /**
     * Builds an edit of one leaf.
     *
     * @param leaf  the leaf, {@code <entry>/<language>}
     * @param base  what was read
     * @param value what is written
     * @return the edit
     */
    @NotNull
    private PathEdit edit(@NotNull final String leaf, @NotNull final String base, @NotNull final String value) {
        return new PathEdit(this.table, path(leaf), NODES.stringNode(base), NODES.stringNode(value));
    }

    /**
     * Reads the table as Aiko.
     *
     * @return its content
     */
    @NotNull
    private JsonNode content() {
        return this.documents.read(this.project, this.table, this.aiko).content();
    }

    /**
     * Reads the table as text.
     *
     * @return its content as JSON text
     */
    @NotNull
    private String text() {
        return this.content().toString();
    }

    /**
     * Lists the leaves, {@code <entry>/<language>}.
     *
     * @return the leaves
     */
    @NotNull
    private static List<String> leaves() {
        final List<String> leaves = new ArrayList<>();
        for (final String entry : ENTRIES) {
            for (final String language : LANGUAGES) {
                leaves.add(entry + "/" + language);
            }
        }
        return leaves;
    }

    /**
     * Returns the path of a leaf.
     *
     * @param leaf the leaf
     * @return its path
     */
    @NotNull
    private static DocumentPath path(@NotNull final String leaf) {
        final int slash = leaf.indexOf('/');
        return DocumentPath.ROOT.property("entries").element(leaf.substring(0, slash)).property("texts")
                .property(leaf.substring(slash + 1)).property("text");
    }

    /**
     * A suggestion as the model knows it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Model {

        /**
         * Its id.
         */
        @NotNull
        private final UUID id;

        /**
         * The agent, {@code A} or {@code B}.
         */
        @NotNull
        private final String who;

        /**
         * The leaf.
         */
        @NotNull
        private final String leaf;

        /**
         * What the agent read.
         */
        @NotNull
        private final String base;

        /**
         * What it proposes.
         */
        @NotNull
        private final String proposed;

        /**
         * Its tool call.
         */
        @NotNull
        private final UUID callId;

        /**
         * Its agent's connection.
         */
        @NotNull
        private final UUID connectionId;

        /**
         * Where it stands; {@code null} once a newer suggestion of its agent replaced it.
         */
        @Nullable
        private SuggestionStatus state;

        /**
         * Creates a model suggestion.
         *
         * @param id           its id
         * @param who          the agent
         * @param leaf         the leaf
         * @param base         what was read
         * @param proposed     what it proposes
         * @param callId       its call
         * @param connectionId its agent's connection
         */
        Model(@NotNull final UUID id,
              @NotNull final String who,
              @NotNull final String leaf,
              @NotNull final String base,
              @NotNull final String proposed,
              @NotNull final UUID callId,
              @NotNull final UUID connectionId) {
            this.id = id;
            this.who = who;
            this.leaf = leaf;
            this.base = base;
            this.proposed = proposed;
            this.callId = callId;
            this.connectionId = connectionId;
        }

        /**
         * Describes the suggestion for failure messages.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return this.who + " " + this.leaf + " " + this.base + "->" + this.proposed + " (" + this.state + ")";
        }
    }
}
