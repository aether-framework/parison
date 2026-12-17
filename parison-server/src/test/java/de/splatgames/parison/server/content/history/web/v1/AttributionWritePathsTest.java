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

package de.splatgames.parison.server.content.history.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicyService;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.testing.AgentRequests;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Drives random sequences of a person's and their agents' requests through the server and checks, after every
 * request, every row of every table that names who changed something.
 *
 * <p>Three actors share one account: the person, and two agents with their own connections, each request of an agent
 * in a tool call of its own or in the previous one again. The requests create, save, rename, move and delete
 * documents, create, rename and delete folders, undo deletions, comment and edit comments, upload files and their
 * revisions, rename them and rename the project. The agents reach the project through real connections that grant
 * the translation module, with agents switched on; an agent never acts above an editor, so its attempt to rename the
 * project is refused and must change nothing. After every request the rule is checked on every one of the tables
 * with agent columns:
 * <ul>
 *   <li>a row the request wrote for the person (new, or with its time moved) names exactly the request's agent, or
 *       none for the person's own request;</li>
 *   <li>a copy into the trash, and a row coming back from it, names the agent its original named;</li>
 *   <li>a row the request left alone keeps the agent it named;</li>
 *   <li>a row without a person names no agent.</li>
 * </ul>
 * The clock moves between requests by a random amount below and above the merging windows, so rows are continued as
 * well as started.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:attribution;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1", "parison.history.prune-cron=-"})
@ActiveProfiles("test")
@Import({HistoryApiTest.Clocks.class, AgentRequests.class, AttributionWritePathsTest.Connections.class})
final class AttributionWritePathsTest {

    /**
     * Makes the user names of every run unique, because the runs share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The steps of one run.
     */
    private static final int STEPS = 60;

    /**
     * Every table with agent columns: how its rows are keyed, which column names the person, which time moves when
     * the person writes the row again, and the table its rows are copied to or from.
     */
    private static final List<Table> TABLES = List.of(
            new Table("document", "id", "updated_by", "updated_at", "trashed_document"),
            new Table("project", "id", "updated_by", "updated_at", null),
            new Table("document_change", "id", "user_id", "changed_at", null),
            new Table("content_change", "id", "user_id", "changed_at", "trashed_content_change"),
            new Table("document_part_revision", "id", "user_id", "changed_at", "trashed_document_part_revision"),
            new Table("document_stroke", "id", "user_id", "changed_at", "trashed_document_stroke"),
            new Table("document_comment", "id", "author_id", "coalesce(edited_at, created_at)",
                    "trashed_document_comment"),
            new Table("folder", "id", "updated_by", "updated_at", "trashed_folder"),
            new Table("folder_deletion", "id", "user_id", "deleted_at", null),
            new Table("asset", "id", "updated_by", "updated_at", "trashed_asset"),
            new Table("asset_revision", "id", "created_by", "created_at", null),
            new Table("folder_template", "id", "updated_by", "updated_at", null),
            new Table("trashed_document", "id", "updated_by", "updated_at", "document"),
            new Table("trashed_content_change", "id", "user_id", "changed_at", "content_change"),
            new Table("trashed_document_part_revision", "id", "user_id", "changed_at", "document_part_revision"),
            new Table("trashed_document_stroke", "id", "user_id", "changed_at", "document_stroke"),
            new Table("trashed_document_comment", "id", "author_id", "coalesce(edited_at, created_at)",
                    "document_comment"),
            new Table("trashed_folder", "id", "updated_by", "updated_at", "folder"),
            new Table("trashed_asset", "id", "updated_by", "updated_at", "asset"));

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads the rows.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The agent connections the server knows, in memory, so the agents reach the project through a real grant.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * Sets the project's agent policy, so the agents may delete as the requests do.
     */
    @Autowired
    private AgentPolicyService policies;

    /**
     * Finds the person's account.
     */
    @Autowired
    private UserRepository users;

    /**
     * The clock of the server.
     */
    @Autowired
    private SettableClock clock;

    /**
     * The person.
     */
    private HttpTestClient owner;

    /**
     * The person's account id.
     */
    private UUID ownerId;

    /**
     * The path of the project.
     */
    private String project;

    /**
     * The prefix of this run's names.
     */
    private String prefix;

    /**
     * Creates the person and the project.
     */
    @BeforeEach
    void createProject() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.prefix = "a" + RUN.incrementAndGet();
        this.owner = admin.createUser(this.port, this.prefix + "owner");
        this.ownerId = this.jdbc.queryForObject("select id from app_user where username = ?", UUID.class,
                this.prefix + "owner");
        final HttpTestClient.Answer created = this.owner.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Attribution " + this.prefix)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.project = created.location();
        assertThat(this.owner.send("PUT", this.project + "/modules/core.translation", null).status()).isEqualTo(200);
        this.switchAgents(true);
        this.policies.change(this.users.findById(this.ownerId).orElseThrow(), this.projectId(), AgentMode.ACCEPT_ALL,
                Set.of(Action.ADD, Action.CHANGE, Action.DELETE, Action.COMMENT), false, false);
    }

    /**
     * Switches agents off for the installation again.
     */
    @AfterEach
    void switchAgentsOff() {
        this.switchAgents(false);
    }

    /**
     * Connects an agent for the person with every action on the translation module of the project.
     *
     * @param name           the agent's name
     * @param ownParticipant whether it appears as its own participant
     * @return the agent, outside a tool call
     */
    @NotNull
    private AgentRef connect(@NotNull final String name, final boolean ownParticipant) {
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(this.projectId().toString(),
                Optional.empty(), Optional.empty(), Map.of("core.translation", new ModuleGrant(List.of(),
                List.of(Action.values()), Map.of(), false)), false)));
        final AgentConnection connection = this.connections.connect(new ConnectionRequest(this.ownerId,
                "test-client", "Claude", "claude.ai", name, ownParticipant, AgentMode.ACCEPT_ALL, grant));
        return new AgentRef(connection.id(), name, ownParticipant, "test-client", null);
    }

    /**
     * Returns the id of the project.
     *
     * @return the id
     */
    @NotNull
    private UUID projectId() {
        return UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
    }

    /**
     * Switches agents on or off for the installation.
     *
     * @param on whether agents are on
     */
    private void switchAgents(final boolean on) {
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (this.jdbc.update("update server_setting set setting_value = ?, updated_at = ? where name = "
                + "'agents.enabled'", Boolean.toString(on), now) == 0) {
            this.jdbc.update("insert into server_setting (name, setting_value, updated_at) values ('agents.enabled', "
                    + "?, ?)", Boolean.toString(on), now);
        }
    }

    /**
     * Returns the seeds: 1 and 2 in the gate, all five in the long run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("no write path loses the agent: every row a request writes names exactly the agent that sent it")
    void everyWriteNamesItsAgent(final long seed) {
        final ChaosRun run = new ChaosRun("attribution of every write", seed);
        final World world = new World();
        final AgentRef claude = this.connect("Claude " + this.prefix, false);
        final AgentRef lektor = this.connect("Lektor " + this.prefix, true);
        final Map<String, UUID> calls = new HashMap<>();
        Map<String, Map<String, Row>> before = this.snapshot();
        for (int step = 0; step < STEPS; step++) {
            final int choice = run.below(3);
            AgentRef agent = null;
            if (choice > 0) {
                final AgentRef base = choice == 1 ? claude : lektor;
                final UUID call = calls.containsKey(base.name()) && run.chance(0.4) ? calls.get(base.name())
                        : UUID.randomUUID();
                calls.put(base.name(), call);
                agent = base.withCall(call);
            }
            this.clock.advance(Duration.ofSeconds(1 + run.below(run.chance(0.7) ? 120 : 900)));
            final String done = this.act(run, world, agent);
            run.step((agent == null ? "person" : agent.name() + " call " + agent.callId()) + ": " + done);
            final Map<String, Map<String, Row>> after = this.snapshot();
            this.check(run, before, after, Attribution.of(agent));
            before = after;
        }
        final Integer agentRows = this.jdbc.queryForObject("select count(*) from document_change where user_id = ? "
                + "and agent_connection_id is not null", Integer.class, this.ownerId);
        assertThat(agentRows).as("the agents' requests wrote rows").isPositive();
    }

    @Test
    @DisplayName("history and activity name the agent and narrow to one agent's changes")
    void historyAndActivityNameTheAgent() {
        final AgentRef claude = this.connect("Claude " + this.prefix, false).withCall(UUID.randomUUID());
        final String document = this.created(null, "Table", null);
        this.save(document, "/a", "mine", null);
        this.clock.advance(Duration.ofSeconds(5));
        this.save(document, "/b", "agent's", claude);

        final JsonNode all = this.owner.send("GET", document + "/history", null).tree();
        assertThat(all.size()).isEqualTo(2);
        final JsonNode byAgent = this.owner.send("GET", document + "/history?agent=" + claude.connectionId(), null)
                .tree();
        assertThat(byAgent.size()).isEqualTo(1);
        final JsonNode agent = byAgent.get(0).get("user").get("agent");
        assertThat(agent.get("connectionId").stringValue()).isEqualTo(claude.connectionId().toString());
        assertThat(agent.get("name").stringValue()).isEqualTo(claude.name());
        assertThat(agent.get("ownParticipant").booleanValue()).isFalse();
        assertThat(agent.get("personId").stringValue()).isEqualTo(this.ownerId.toString());
        assertThat(agent.get("personName").stringValue()).isEqualTo(this.prefix + "owner");
        assertThat(all.values().stream().filter(row -> row.get("user").get("agent") == null).count())
                .as("the person's own change names no agent").isEqualTo(1);
        final JsonNode latest = this.owner.send("GET", document + "/history/latest", null).tree();
        assertThat(latest.toString()).contains(claude.connectionId().toString());

        final String projectId = this.project.substring(this.project.lastIndexOf('/') + 1);
        final JsonNode changes = this.owner.send("GET", "/api/v1/changes?projectId=" + projectId + "&agent="
                + claude.connectionId(), null).tree();
        assertThat(changes.size()).isEqualTo(1);
        assertThat(changes.get(0).get("kind").stringValue()).isEqualTo("UPDATED");
        assertThat(changes.get(0).get("agent").get("name").stringValue()).isEqualTo(claude.name());
        final JsonNode everything = this.owner.send("GET", "/api/v1/changes?projectId=" + projectId, null).tree();
        assertThat(everything.values().stream().filter(row -> row.get("agent") != null).count()).isEqualTo(1);
    }

    /**
     * Makes one random request.
     *
     * @param run   the run
     * @param world what the run has made
     * @param agent the agent who sends it, or {@code null} for the person
     * @return what was done, for the log
     */
    @NotNull
    private String act(@NotNull final ChaosRun run, @NotNull final World world, @Nullable final AgentRef agent) {
        final int action = world.documents.isEmpty() ? 0 : run.below(14);
        return switch (action) {
            case 0, 1 -> {
                final String folder = world.folders.isEmpty() || run.chance(0.5) ? null : run.pick(world.folders);
                final String document = this.created(folder, "Doc " + world.documents.size(), agent);
                world.documents.add(document);
                yield "create document " + document;
            }
            case 2, 3, 4 -> {
                final String document = run.pick(world.documents);
                this.save(document, "/s" + run.below(4), "v" + run.below(1000), agent);
                yield "save " + document;
            }
            case 5 -> {
                final String document = run.pick(world.documents);
                final long version = this.read(document).get("summary").get("version").longValue();
                final Map<String, Object> body = new LinkedHashMap<>();
                body.put("version", version);
                if (run.chance(0.5) || world.folders.isEmpty()) {
                    body.put("name", "Renamed " + run.below(100000));
                } else {
                    body.put("folder", run.pick(world.folders));
                }
                this.expect(this.owner.send("PATCH", document, HttpTestClient.json(body), headers(agent)), 200);
                yield "rename or move " + document;
            }
            case 6 -> {
                final Map<String, Object> body = new LinkedHashMap<>();
                body.put("name", "Folder " + run.below(100000));
                body.put("parent", world.folders.isEmpty() || run.chance(0.6) ? null : run.pick(world.folders));
                final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/folders",
                        HttpTestClient.json(body), headers(agent));
                this.expect(created, 201);
                world.folders.add(created.tree().get("id").stringValue());
                yield "create folder";
            }
            case 7 -> {
                if (world.folders.isEmpty()) {
                    yield "nothing";
                }
                final String folder = run.pick(world.folders);
                final HttpTestClient.Answer renamed = this.owner.send("PATCH", this.project + "/folders/" + folder,
                        HttpTestClient.json(Map.of("name", "Folder " + run.below(100000), "version",
                                this.folderVersion(folder))), headers(agent));
                this.expect(renamed, 200);
                yield "rename folder " + folder;
            }
            case 8 -> {
                final String document = run.pick(world.documents);
                final HttpTestClient.Answer comment = this.owner.send("POST", document + "/comments",
                        HttpTestClient.json(Map.of("body", "Note " + run.below(1000))), headers(agent));
                this.expect(comment, 201);
                world.comments.add(new String[] {document, comment.tree().get("id").stringValue()});
                yield "comment on " + document;
            }
            case 9 -> {
                if (world.comments.isEmpty()) {
                    yield "nothing";
                }
                final String[] comment = run.pick(world.comments);
                final HttpTestClient.Answer edited = this.owner.send("PATCH", comment[0] + "/comments/" + comment[1]
                        + "/comments/" + comment[1],
                        HttpTestClient.json(Map.of("body", "Edited " + run.below(1000))), headers(agent));
                if (edited.status() == 404) {
                    world.comments.remove(comment);
                    yield "comment gone";
                }
                this.expect(edited, 200);
                yield "edit comment " + comment[1];
            }
            case 10 -> {
                if (world.folders.isEmpty()) {
                    yield "nothing";
                }
                final String folder = run.pick(world.folders);
                final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/folders/" + folder
                        + "?mode=" + (run.chance(0.7) ? "EVERYTHING" : "KEEP") + "&version="
                        + this.folderVersion(folder), null, headers(agent));
                this.expect(deleted, 200);
                world.deletions.add("/folders/deletions/" + deleted.tree().get("deletion").stringValue());
                world.refresh(this);
                yield "delete folder " + folder;
            }
            case 11 -> {
                if (world.deletions.isEmpty()) {
                    yield "nothing";
                }
                final String deletion = world.deletions.remove(run.below(world.deletions.size()));
                final HttpTestClient.Answer undone = this.owner.send("POST", this.project + deletion + "/undo",
                        null, headers(agent));
                world.refresh(this);
                yield "undo " + deletion + " -> " + undone.status();
            }
            case 12 -> {
                if (world.files.isEmpty() || run.chance(0.4)) {
                    final HttpTestClient.Answer added = this.owner.upload(this.project + "/assets"
                            + query(agent, '?'), "multipart/form-data; boundary=b", multipart("f" + run.below(1000)
                            + ".txt", "text " + run.below(1000)));
                    this.expect(added, 201);
                    world.files.add(added.tree().get("id").stringValue());
                    yield "upload file";
                }
                final String file = run.pick(world.files);
                final JsonNode listed = this.file(file);
                if (listed == null) {
                    world.files.remove(file);
                    yield "file gone";
                }
                final long version = listed.get("version").longValue();
                if (run.chance(0.5)) {
                    this.expect(this.owner.upload(this.project + "/assets/" + file + "/revisions?version=" + version
                            + query(agent, '&'), "multipart/form-data; boundary=b", multipart("r.txt", "again "
                            + run.below(1000))), 200);
                    yield "new revision of " + file;
                }
                if (run.chance(0.5)) {
                    final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/assets/" + file
                            + "?version=" + version, null, headers(agent));
                    this.expect(deleted, 200);
                    world.deletions.add("/entries/deletions/" + deleted.tree().get("deletion").stringValue());
                    world.files.remove(file);
                    yield "delete file " + file;
                }
                this.expect(this.owner.send("PATCH", this.project + "/assets/" + file, HttpTestClient.json(Map.of(
                        "name", "n" + run.below(100000) + ".txt", "version", version)), headers(agent)), 200);
                yield "rename file " + file;
            }
            default -> {
                if (run.chance(0.5)) {
                    final String document = run.pick(world.documents);
                    final long version = this.read(document).get("summary").get("version").longValue();
                    final HttpTestClient.Answer deleted = this.owner.send("DELETE", document + "?version=" + version,
                            null, headers(agent));
                    this.expect(deleted, 200);
                    world.deletions.add("/entries/deletions/" + deleted.tree().get("deletion").stringValue());
                    world.documents.remove(document);
                    yield "delete document " + document;
                }
                final JsonNode read = this.owner.send("GET", this.project, null).tree();
                this.expect(this.owner.send("PATCH", this.project, HttpTestClient.json(Map.of("name", "Attribution "
                        + this.prefix + " " + run.below(1000), "version", read.get("version").longValue())),
                        headers(agent)), agent == null ? 200 : 403);
                // An agent never acts above an editor, so renaming the project is the person's alone; the agent's
                // refused rename must leave the project's row, and the agent it names, as they were.
                yield agent == null ? "rename project" : "rename project, refused to the agent";
            }
        };
    }

    /**
     * Checks the rule on every table after a request.
     *
     * @param run    the run, for the failure message
     * @param before the rows before the request
     * @param after  the rows after it
     * @param acting the attribution the request carried
     */
    private void check(@NotNull final ChaosRun run,
                       @NotNull final Map<String, Map<String, Row>> before,
                       @NotNull final Map<String, Map<String, Row>> after,
                       @NotNull final Attribution acting) {
        for (final Table table : TABLES) {
            final Map<String, Row> was = before.get(table.name());
            final Map<String, Row> counterpart = table.copies() == null ? Map.of()
                    : before.get(table.copies().startsWith("trashed_") ? table.copies() + "#id" : table.copies());
            for (final Map.Entry<String, Row> entry : after.get(table.name()).entrySet()) {
                final Row row = entry.getValue();
                final Row old = was.get(entry.getKey());
                final Row source = counterpart.get(row.id().toString());
                final String where = table.name() + " row " + entry.getKey();
                if (row.person() == null) {
                    run.require(row.attribution().isNone(), () -> where + " names an agent but no person: " + row);
                } else if (old != null && Objects.equals(old.stamp(), row.stamp())) {
                    run.require(old.attribution().equals(row.attribution()), () -> where + " was left alone but its "
                            + "agent changed from " + old.attribution() + " to " + row.attribution());
                } else if (old == null && source != null && Objects.equals(source.stamp(), row.stamp())) {
                    run.require(source.attribution().equals(row.attribution()), () -> where + " is a copy of "
                            + table.copies() + " but names " + row.attribution() + " instead of "
                            + source.attribution());
                } else if (row.person().equals(this.ownerId)) {
                    run.require(row.attribution().equals(acting), () -> where + " was written by the request but names "
                            + row.attribution() + " instead of " + acting + ": " + row);
                }
            }
        }
    }

    /**
     * Reads every row of every table with agent columns.
     *
     * @return the rows by table, then by key
     */
    @NotNull
    private Map<String, Map<String, Row>> snapshot() {
        final Map<String, Map<String, Row>> rows = new HashMap<>();
        for (final Table table : TABLES) {
            final Map<String, Row> found = new HashMap<>();
            final boolean trashed = table.name().startsWith("trashed_");
            this.jdbc.query("select " + table.key() + " as row_id, " + (trashed ? "deletion_id" : "null")
                    + " as deletion, " + table.person() + " as person, " + table.stamp() + " as stamp, "
                    + Attribution.COLUMNS + " from " + table.name(), result -> {
                        final UUID id = result.getObject("row_id", UUID.class);
                        final Object deletion = result.getObject("deletion");
                        final Row row = new Row(id, result.getObject("person", UUID.class),
                                String.valueOf(result.getObject("stamp")), Attribution.read(result));
                        found.put(deletion == null ? id.toString() : deletion + ":" + id, row);
                    });
            rows.put(table.name(), found);
        }
        for (final Table table : TABLES) {
            if (table.name().startsWith("trashed_")) {
                final Map<String, Row> byId = new HashMap<>();
                rows.get(table.name()).values().forEach(row -> byId.put(row.id().toString(), row));
                rows.put(table.name() + "#id", byId);
            }
        }
        return rows;
    }

    /**
     * Creates a translation table.
     *
     * @param folder the folder id, or {@code null} for the top
     * @param name   the name
     * @param agent  the agent who creates it, or {@code null}
     * @return the document's path
     */
    @NotNull
    private String created(@Nullable final String folder, @NotNull final String name, @Nullable final AgentRef agent) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", "core.translation");
        body.put("type", "table");
        body.put("name", name + " " + UUID.randomUUID().toString().substring(0, 8));
        body.put("folder", folder);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body), headers(agent));
        this.expect(created, 201);
        return created.location();
    }

    /**
     * Saves a document with one property of its extra data set.
     *
     * @param document the document's path
     * @param key      the property, as {@code /name}
     * @param value    the value
     * @param agent    the agent who saves, or {@code null}
     */
    private void save(@NotNull final String document,
                      @NotNull final String key,
                      @NotNull final String value,
                      @Nullable final AgentRef agent) {
        final JsonNode read = this.read(document);
        final ObjectNode content = (ObjectNode) read.get("content");
        final ObjectNode extra = content.has("extra") && content.get("extra").isObject()
                ? (ObjectNode) content.get("extra") : content.putObject("extra");
        extra.put(key.substring(1), value);
        final HttpTestClient.Answer saved = this.owner.send("PUT", document + "/content", "{\"content\":" + content
                + ",\"dataVersion\":" + read.get("summary").get("dataVersion").intValue() + ",\"version\":"
                + read.get("summary").get("version").longValue() + "}", headers(agent));
        this.expect(saved, 200);
    }

    /**
     * Reads a document.
     *
     * @param document the document's path
     * @return the document
     */
    @NotNull
    private JsonNode read(@NotNull final String document) {
        final HttpTestClient.Answer read = this.owner.send("GET", document + "?open=false", null);
        this.expect(read, 200);
        return read.tree();
    }

    /**
     * Returns the version of a folder.
     *
     * @param folder the folder id
     * @return its version
     */
    private long folderVersion(@NotNull final String folder) {
        final Long version = this.jdbc.queryForObject("select version from folder where id = ?", Long.class,
                UUID.fromString(folder));
        return Objects.requireNonNull(version);
    }

    /**
     * Returns a file as listed.
     *
     * @param file the file id
     * @return the file, or {@code null} if it is not listed any more
     */
    @Nullable
    private JsonNode file(@NotNull final String file) {
        for (final JsonNode listed : this.owner.send("GET", this.project + "/assets", null).tree().values()) {
            if (listed.get("id").stringValue().equals(file)) {
                return listed;
            }
        }
        return null;
    }

    /**
     * Fails unless an answer succeeded, with the status expected in the message.
     *
     * @param answer the answer
     * @param status the status expected, of which only the class is checked
     */
    private void expect(@NotNull final HttpTestClient.Answer answer, final int status) {
        assertThat(answer.status() / 100).as(answer.status() + " instead of " + status + ": " + answer.body())
                .isEqualTo(status / 100);
    }

    /**
     * Returns the headers of a request.
     *
     * @param agent the agent who sends it, or {@code null} for the person
     * @return the headers
     */
    @NotNull
    private static Map<String, String> headers(@Nullable final AgentRef agent) {
        return agent == null ? Map.of() : AgentRequests.as(agent);
    }

    /**
     * Returns the query parameter of an upload.
     *
     * @param agent     the agent who sends it, or {@code null} for the person
     * @param separator {@code ?} or {@code &}
     * @return the parameter with its separator, empty for the person
     */
    @NotNull
    private static String query(@Nullable final AgentRef agent, final char separator) {
        return agent == null ? "" : separator + AgentRequests.parameter(agent);
    }

    /**
     * Builds a multipart body with one file under the boundary {@code b}.
     *
     * @param name the file's name
     * @param text its content
     * @return the body
     */
    @NotNull
    private static byte[] multipart(@NotNull final String name, @NotNull final String text) {
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--b\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n" + text + "\r\n--b--\r\n")
                .getBytes(StandardCharsets.UTF_8));
        return body.toByteArray();
    }

    /**
     * A table with agent columns.
     *
     * @param name   the table
     * @param key    the column that tells its rows apart
     * @param person the column that names the person
     * @param stamp  the time that moves when the person writes the row again
     * @param copies the table its rows are copied from or to, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Table(@NotNull String name,
                         @NotNull String key,
                         @NotNull String person,
                         @NotNull String stamp,
                         @Nullable String copies) {
    }

    /**
     * One row as the check sees it.
     *
     * @param id          the row's id
     * @param person      the person it names, or {@code null}
     * @param stamp       its time, as text
     * @param attribution its agent columns
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Row(@NotNull UUID id,
                       @Nullable UUID person,
                       @NotNull String stamp,
                       @NotNull Attribution attribution) {
    }

    /**
     * Puts the agent connections in memory.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    static class Connections {

        /**
         * Creates the configuration.
         */
        Connections() {
        }

        /**
         * Returns the connections.
         *
         * @return the connections in memory
         */
        @NotNull
        @Bean
        @Primary
        InMemoryAgentConnections attributionAgentConnections() {
            return new InMemoryAgentConnections();
        }
    }

    /**
     * What a run has made and can act on.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class World {

        /**
         * The documents' paths.
         */
        private final List<String> documents = new ArrayList<>();

        /**
         * The folders' ids.
         */
        private final List<String> folders = new ArrayList<>();

        /**
         * The comments: document path and comment id.
         */
        private final List<String[]> comments = new ArrayList<>();

        /**
         * The deletions that can be undone, as paths below the project.
         */
        private final List<String> deletions = new ArrayList<>();

        /**
         * The files' ids.
         */
        private final List<String> files = new ArrayList<>();

        /**
         * Reads which documents, folders and files exist after a deletion or an undo.
         *
         * @param test the test, to read with
         */
        void refresh(@NotNull final AttributionWritePathsTest test) {
            final String projectId = test.project.substring(test.project.lastIndexOf('/') + 1);
            this.documents.clear();
            test.jdbc.queryForList("select id from document where project_id = ?", UUID.class,
                    UUID.fromString(projectId)).forEach(id -> this.documents.add(test.project + "/documents/" + id));
            this.folders.clear();
            test.jdbc.queryForList("select id from folder where project_id = ?", UUID.class,
                    UUID.fromString(projectId)).forEach(id -> this.folders.add(id.toString()));
            this.files.clear();
            test.jdbc.queryForList("select id from asset where project_id = ?", UUID.class,
                    UUID.fromString(projectId)).forEach(id -> this.files.add(id.toString()));
        }
    }
}
