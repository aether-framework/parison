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

package de.splatgames.parison.server.platform.mcp.core.history;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionChange;
import de.splatgames.parison.server.platform.mcp.content.ContentRig;
import de.splatgames.parison.server.platform.mcp.content.DeskFixture;
import de.splatgames.parison.server.platform.mcp.tool.ToolDispatcher;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.service.RuleService;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The tool {@code agent_work_undo} runs through the dispatcher as an agent calls it: an agent previews and undoes its
 * own writes, never those of another agent, and a stale token stores nothing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class AgentWorkUndoToolTest {

    /**
     * The directory with the fixture module jars.
     */
    private static final Path MODULES = DeskFixture.modulesDirectory();

    /**
     * Writes and reads JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The port of the server.
     */
    @LocalServerPort
    private int port;

    /**
     * Finds people.
     */
    @Autowired
    private UserRepository users;

    /**
     * Sets module rules.
     */
    @Autowired
    private RuleService rules;

    /**
     * Stores agent connections.
     */
    @Autowired
    private AgentConnections connections;

    /**
     * Writes settings.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * Runs tools as the endpoint does.
     */
    @Autowired
    private ToolDispatcher dispatcher;

    /**
     * The document service, to trash and move a document as the agent would.
     */
    @Autowired
    private DocumentService documents;

    /**
     * The rig that built the project.
     */
    private ContentRig rig;

    /**
     * The project.
     */
    private ContentRig.World world;

    /**
     * The agent that writes and undoes.
     */
    private Actor agent;

    /**
     * Another agent of the same person.
     */
    private Actor sibling;

    /**
     * Points the server at the directory with the module jars.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Sets up the project and connects two agents of the member that may read and change.
     */
    @BeforeEach
    void setUp() {
        this.rig = new ContentRig(this.port, this.users, this.rules, this.connections, this.jdbc);
        final ContentRig rig = this.rig;
        this.world = rig.world("EDITOR");
        final List<Action> all = List.of(Action.READ, Action.ADD, Action.CHANGE);
        final Map<String, ModuleGrant> modules = new LinkedHashMap<>();
        modules.put(DeskFixture.ID, new ModuleGrant(List.of(), all, Map.of(), false));
        modules.put(ContributorFixture.ID, new ModuleGrant(List.of(), all, Map.of(), false));
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(this.world.project().toString(),
                Optional.empty(), Optional.empty(), modules, false)));
        this.agent = rig.connect(this.world, "Lektor", AgentMode.ACCEPT_ALL, grant);
        this.sibling = rig.connect(this.world, "Gärtner", AgentMode.ACCEPT_ALL, grant);
    }

    @Test
    @DisplayName("an agent previews and undoes its own change; a stale token and another agent undo nothing")
    void ownWorkOnly() {
        final String note = this.world.doc("noteTop").id().toString();
        this.answer("document_values_change", Map.of("project", this.world.project().toString(), "changes",
                List.of(Map.of("document", note, "path", "/title", "from", "", "to", "Written"))), this.agent);
        assertThat(this.title()).isEqualTo("Written");

        final JsonNode foreign = this.answer("agent_work_undo", Map.of("window", "ALL"), this.sibling);
        assertThat(foreign.path("documents").size()).as("the sibling did nothing to undo").isZero();
        assertThat(this.title()).isEqualTo("Written");

        final JsonNode preview = this.answer("agent_work_undo", Map.of("window", "LAST_RUN"), this.agent);
        assertThat(preview.path("documents").size()).isEqualTo(1);
        assertThat(preview.path("documents").get(0).path("document").asString()).isEqualTo(note);
        assertThat(preview.path("documents").get(0).path("undone").asInt()).isEqualTo(1);
        assertThat(preview.has("outOfReach")).isFalse();
        final String token = preview.path("token").asString();
        assertThat(token).isNotBlank();
        assertThat(this.title()).as("a preview changes nothing").isEqualTo("Written");

        final ToolOutcome forged = this.call("agent_work_undo", Map.of("window", "LAST_RUN", "token",
                token.substring(0, token.length() - 2) + "xx"), this.agent);
        if (!forged.error()) {
            assertThat(Objects.requireNonNull(forged.structured()).path("ran").asBoolean()).isFalse();
        }
        assertThat(this.title()).as("a wrong token stores nothing").isEqualTo("Written");

        final ToolOutcome stolen = this.call("agent_work_undo", Map.of("window", "LAST_RUN", "token", token),
                this.sibling);
        if (!stolen.error()) {
            assertThat(Objects.requireNonNull(stolen.structured()).path("ran").asBoolean()).isFalse();
        }
        assertThat(this.title()).as("another agent's token run undoes nothing of this agent").isEqualTo("Written");

        final JsonNode ran = this.answer("agent_work_undo", Map.of("window", "LAST_RUN", "token", token),
                this.agent);
        assertThat(ran.path("ran").asBoolean()).isTrue();
        assertThat(this.title()).isEmpty();
        final JsonNode again = this.answer("agent_work_undo", Map.of("window", "LAST_RUN"), this.agent);
        assertThat(again.path("undone").asInt()).as("an undo run twice does nothing the second time").isZero();
    }

    @Test
    @DisplayName("undoing a created document needs the right to delete: without it the run is refused and the "
            + "document stays; with it the document goes to the trash")
    void createdNeedsDelete() {
        final String kept = this.create(this.agent, "Kept");
        final JsonNode preview = this.answer("agent_work_undo", Map.of("window", "ALL"), this.agent);
        assertThat(preview.path("outOfReach").asInt()).isEqualTo(1);
        assertThat(preview.path("outOfReachDocuments").get(0).asString()).isEqualTo(kept);
        final ToolOutcome refused = this.call("agent_work_undo", Map.of("window", "ALL", "token",
                preview.path("token").asString()), this.agent);
        assertThat(refused.error()).as(refused.text()).isTrue();
        assertThat(this.readable(this.agent, kept)).as("a refused undo trashes nothing").isTrue();

        final Actor cleaner = this.cleaner();
        final String gone = this.create(cleaner, "Gone");
        final JsonNode allowed = this.answer("agent_work_undo", Map.of("window", "ALL"), cleaner);
        assertThat(allowed.has("outOfReach")).isFalse();
        final ToolOutcome ran = this.call("agent_work_undo", Map.of("window", "ALL", "token",
                allowed.path("token").asString()), cleaner);
        assertThat(ran.error()).as(ran.text()).isFalse();
        assertThat(Objects.requireNonNull(ran.structured()).path("ran").asBoolean()).isTrue();
        assertThat(ran.edits().stored()).as("an undo counts as an edit").isEqualTo(1);
        assertThat(this.readable(cleaner, gone)).isFalse();
        assertThat(this.readable(this.agent, kept)).as("the other agent's document stays").isTrue();
    }

    @Test
    @DisplayName("a document the agent trashed comes back with its undo")
    void trashedComesBack() {
        final UUID note = this.world.doc("noteTop").id();
        final Actor cleaner = this.cleaner();
        ActingAs.run(cleaner, () -> this.documents.delete(this.world.project(), note, this.version(note),
                this.world.person()));
        assertThat(this.readable(this.agent, note.toString())).isFalse();

        final JsonNode foreign = this.answer("agent_work_undo", Map.of("window", "ALL"), this.agent);
        assertThat(foreign.path("documents").size()).as("another agent's trash is not this agent's").isZero();
        final JsonNode preview = this.answer("agent_work_undo", Map.of("window", "ALL"), cleaner);
        assertThat(preview.has("outOfReach")).as("a trashed document is judged where it lay: " + preview).isFalse();
        assertThat(preview.path("documents").size()).isEqualTo(1);
        assertThat(preview.path("documents").get(0).path("document").asString()).isEqualTo(note.toString());
        final JsonNode ran = this.answer("agent_work_undo", Map.of("window", "ALL", "token",
                preview.path("token").asString()), cleaner);
        assertThat(ran.path("ran").asBoolean()).isTrue();
        assertThat(this.readable(this.agent, note.toString())).as("the undo restored the document").isTrue();
    }

    @Test
    @DisplayName("an agent that must suggest its changes undoes nothing directly")
    void suggestModeRefuses() {
        final String note = this.world.doc("noteTop").id().toString();
        this.answer("document_values_change", Map.of("project", this.world.project().toString(), "changes",
                List.of(Map.of("document", note, "path", "/title", "from", "", "to", "Written"))), this.agent);
        this.connections.change(Actor.of(this.world.person()), Objects.requireNonNull(this.agent.agent())
                .connectionId(), new ConnectionChange(null, null, AgentMode.SUGGEST_DELICATE, null));

        final JsonNode preview = this.answer("agent_work_undo", Map.of("window", "ALL"), this.agent);
        assertThat(preview.path("outOfReach").asInt()).isEqualTo(1);
        final ToolOutcome refused = this.call("agent_work_undo", Map.of("window", "ALL", "token",
                preview.path("token").asString()), this.agent);
        assertThat(refused.error()).as(refused.text()).isTrue();
        assertThat(this.title()).isEqualTo("Written");
    }

    @Test
    @DisplayName("a preview counts the documents the agent may no longer read and never names them")
    void hiddenNotNamed() {
        final String noteA = this.world.doc("noteA").id().toString();
        this.answer("document_values_change", Map.of("project", this.world.project().toString(), "changes",
                List.of(Map.of("document", noteA, "path", "/title", "from", "", "to", "Secret"))), this.agent);
        this.narrow(this.agent, List.of(this.world.folderB().toString()));

        final JsonNode preview = this.answer("agent_work_undo", Map.of("window", "ALL"), this.agent);
        final String text = preview.toString();
        assertThat(text).doesNotContain(noteA).doesNotContain("zz note a")
                .doesNotContain(this.world.folderA().toString());
        assertThat(preview.path("documents").size()).isZero();
        assertThat(preview.path("notShown").asInt()).isEqualTo(1);
        assertThat(preview.path("outOfReach").asInt()).isEqualTo(1);
        assertThat(preview.path("outOfReachDocuments").size()).as("an unreadable document is only counted").isZero();
        final ToolOutcome refused = this.call("agent_work_undo", Map.of("window", "ALL", "token",
                preview.path("token").asString()), this.agent);
        assertThat(refused.error()).isTrue();
        assertThat(refused.text()).doesNotContain(noteA).doesNotContain("zz note a");
    }

    @Test
    @DisplayName("a move back into a folder out of the agent's reach is refused and the document stays")
    void moveBackNeedsFolder() {
        final UUID noteA = this.world.doc("noteA").id();
        ActingAs.run(this.agent, () -> this.documents.change(this.world.project(), noteA, null, true,
                this.world.folderB(), this.version(noteA), this.world.person()));
        this.narrow(this.agent, List.of(this.world.folderB().toString()));

        final JsonNode preview = this.answer("agent_work_undo", Map.of("window", "ALL"), this.agent);
        assertThat(preview.path("outOfReach").asInt()).as(preview.toString()).isEqualTo(1);
        assertThat(preview.path("outOfReachDocuments").get(0).asString()).isEqualTo(noteA.toString());
        final ToolOutcome refused = this.call("agent_work_undo", Map.of("window", "ALL", "token",
                preview.path("token").asString()), this.agent);
        assertThat(refused.error()).as(refused.text()).isTrue();
        assertThat(this.jdbc.sql("SELECT folder_id FROM document WHERE id = :id").param("id", noteA)
                .query(UUID.class).single()).isEqualTo(this.world.folderB());
    }

    @Test
    @DisplayName("an undo that does not fit the hourly change limit is refused and nothing is undone")
    void undoCountsAgainstBudget() {
        final String note = this.world.doc("noteTop").id().toString();
        AgentSignIn.setting(this.jdbc, "agents.writes-per-hour", "1");
        try {
            this.answer("document_values_change", Map.of("project", this.world.project().toString(), "changes",
                    List.of(Map.of("document", note, "path", "/title", "from", "", "to", "Written"))), this.agent);
            final JsonNode preview = this.answer("agent_work_undo", Map.of("window", "LAST_RUN"), this.agent);
            final ToolOutcome refused = this.call("agent_work_undo", Map.of("window", "LAST_RUN", "token",
                    preview.path("token").asString()), this.agent);
            assertThat(refused.error()).as(refused.text()).isTrue();
            assertThat(refused.text()).contains("Nothing was changed");
            assertThat(this.title()).as("the refused undo stored nothing").isEqualTo("Written");
        } finally {
            this.jdbc.sql("DELETE FROM server_setting WHERE name = 'agents.writes-per-hour'").update();
        }
    }

    @Test
    @DisplayName("a window that is none is refused")
    void badWindow() {
        final ToolOutcome refused = this.call("agent_work_undo", Map.of("window", "YESTERDAY"), this.agent);
        assertThat(refused.error()).isTrue();
    }

    /**
     * Creates a note at the project's top as an agent.
     *
     * @param actor the agent
     * @param name  the name
     * @return the new document's id
     */
    @NotNull
    private String create(@NotNull final Actor actor, @NotNull final String name) {
        return this.answer("document_create", Map.of("project", this.world.project().toString(), "module",
                DeskFixture.ID, "type", "note", "name", name, "content", Map.of("title", name, "text", "")), actor)
                .path("document").asString();
    }

    /**
     * Tells whether an agent can read a document.
     *
     * @param actor    the agent
     * @param document the document
     * @return whether the read succeeds
     */
    private boolean readable(@NotNull final Actor actor, @NotNull final String document) {
        return !this.call("document_read", Map.of("project", this.world.project().toString(), "document", document,
                "path", "/title"), actor).error();
    }

    /**
     * Reads a document's version.
     *
     * @param document the document
     * @return its version
     */
    private long version(@NotNull final UUID document) {
        return this.jdbc.sql("SELECT version FROM document WHERE id = :id").param("id", document).query(Long.class)
                .single();
    }

    /**
     * Lets the project's agents delete directly and connects one more agent of the member that may.
     *
     * @return the agent
     */
    @NotNull
    private Actor cleaner() {
        final HttpTestClient.Answer policy = this.world.admin().send("PUT", this.world.path() + "/agent-policy",
                HttpTestClient.json(Map.of("loosestMode", "ACCEPT_ALL", "actions", List.of("READ", "COMMENT", "ADD",
                        "CHANGE", "DELETE"), "acceptByOther", false)));
        assertThat(policy.status()).as(policy.body()).isEqualTo(200);
        return this.connect("Räumer", AgentMode.ACCEPT_ALL, List.of(Action.READ, Action.ADD, Action.CHANGE,
                Action.DELETE), Optional.empty());
    }

    /**
     * Connects one more agent of the member.
     *
     * @param name    its name
     * @param mode    its mode
     * @param actions what it may do in both modules
     * @param folders the folders it reaches, or empty for all
     * @return the agent
     */
    @NotNull
    private Actor connect(@NotNull final String name,
                          @NotNull final AgentMode mode,
                          @NotNull final List<Action> actions,
                          @NotNull final Optional<List<String>> folders) {
        return this.rig.connect(this.world, name, mode, this.grant(actions, folders));
    }

    /**
     * Narrows an agent's grant to some folders, keeping reading, adding and changing.
     *
     * @param actor   the agent
     * @param folders the folders it keeps
     */
    private void narrow(@NotNull final Actor actor, @NotNull final List<String> folders) {
        this.connections.change(Actor.of(this.world.person()), Objects.requireNonNull(actor.agent()).connectionId(),
                new ConnectionChange(null, null, null, this.grant(List.of(Action.READ, Action.ADD, Action.CHANGE),
                        Optional.of(folders))));
    }

    /**
     * Builds a grant over both modules of the project.
     *
     * @param actions what the agent may do
     * @param folders the folders it reaches, or empty for all
     * @return the grant
     */
    @NotNull
    private ConnectionGrant grant(@NotNull final List<Action> actions, @NotNull final Optional<List<String>> folders) {
        final Map<String, ModuleGrant> modules = new LinkedHashMap<>();
        modules.put(DeskFixture.ID, new ModuleGrant(List.of(), actions, Map.of(), false));
        modules.put(ContributorFixture.ID, new ModuleGrant(List.of(), actions, Map.of(), false));
        return new ConnectionGrant(List.of(new ProjectGrant(this.world.project().toString(), folders,
                Optional.empty(), modules, false)));
    }

    /**
     * Reads the note's title as the agent does.
     *
     * @return the title
     */
    @NotNull
    private String title() {
        return this.answer("document_read", Map.of("project", this.world.project().toString(), "document",
                this.world.doc("noteTop").id().toString(), "path", "/title"), this.agent).path("value").asString();
    }

    /**
     * Calls a tool and returns its structured result, which must be no refusal.
     *
     * @param name      the tool
     * @param arguments the arguments
     * @param actor     the agent
     * @return the structured result
     */
    @NotNull
    private JsonNode answer(@NotNull final String name,
                            @NotNull final Map<String, Object> arguments,
                            @NotNull final Actor actor) {
        final ToolOutcome outcome = this.call(name, arguments, actor);
        assertThat(outcome.error()).as(name + ": " + outcome.text()).isFalse();
        return Objects.requireNonNull(outcome.structured());
    }

    /**
     * Calls a tool as the endpoint does.
     *
     * @param name      the tool
     * @param arguments the arguments
     * @param actor     the agent
     * @return the outcome
     */
    @NotNull
    private ToolOutcome call(@NotNull final String name,
                             @NotNull final Map<String, Object> arguments,
                             @NotNull final Actor actor) {
        return this.dispatcher.call(actor, name, JSON.valueToTree(arguments), () -> false);
    }
}
