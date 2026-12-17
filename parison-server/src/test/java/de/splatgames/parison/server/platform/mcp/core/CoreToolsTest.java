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

package de.splatgames.parison.server.platform.mcp.core;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.platform.mcp.content.ContentRig;
import de.splatgames.parison.server.platform.mcp.content.DeskFixture;
import de.splatgames.parison.server.platform.mcp.content.document.DocumentAddress;
import de.splatgames.parison.server.platform.mcp.tool.ToolDispatcher;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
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
 * The core tools run through the dispatcher as an agent calls them, on a running server: the generic change of values
 * with its checks and its failure paths, the agent's own suggestions, history and call log, the reading tools and
 * their cursors.
 *
 * <p>The project is {@link ContentRig}'s; the member is an editor, and the agent's grant reaches both fixture modules
 * with every action. Each failure path checks that nothing was written.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class CoreToolsTest {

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
     * The project.
     */
    private ContentRig.World world;

    /**
     * The agent under test.
     */
    private Actor agent;

    /**
     * Another agent of the same person.
     */
    private Actor other;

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
     * Sets up the project and connects two agents of the member with every action on both modules.
     */
    @BeforeEach
    void setUp() {
        final ContentRig rig = new ContentRig(this.port, this.users, this.rules, this.connections, this.jdbc);
        this.world = rig.world("EDITOR");
        final Map<String, ModuleGrant> modules = new LinkedHashMap<>();
        final List<Action> all = List.of(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE);
        modules.put(DeskFixture.ID, new ModuleGrant(List.of(), all, Map.of(), false));
        modules.put(ContributorFixture.ID, new ModuleGrant(List.of(), all, Map.of(), false));
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(this.world.project().toString(),
                Optional.empty(), Optional.empty(), modules, false)));
        this.agent = rig.connect(this.world, "Lektor", AgentMode.ACCEPT_ALL, grant);
        this.other = rig.connect(this.world, "Gärtner", AgentMode.ACCEPT_ALL, grant);
    }

    @Test
    @DisplayName("a value changed from what was read is stored, read back, in the agent's history and call log")
    void changeStored() {
        final String note = this.world.doc("noteTop").id().toString();
        final ToolOutcome changed = this.call("document_values_change", Map.of("project", this.world.project()
                .toString(), "changes", List.of(Map.of("document", note, "path", "/title", "from", "", "to",
                "Harbor of Sonnenbach"))));
        assertThat(changed.error()).as(changed.text()).isFalse();
        assertThat(changed.edits().stored()).isEqualTo(1);

        final JsonNode read = this.answer("document_read", Map.of("project", this.world.project().toString(),
                "document", note, "path", "/title"));
        assertThat(read.path("value").asString()).isEqualTo("Harbor of Sonnenbach");

        final JsonNode history = this.answer("document_history_read", Map.of("project", this.projectName(),
                "document", note, "mine", true));
        assertThat(history.path("changes").size()).isEqualTo(1);
        assertThat(history.path("changes").get(0).path("path").asString()).isEqualTo("/title");
        assertThat(history.path("changes").get(0).path("user").path("agent").isObject()).isTrue();
        assertThat(this.answer("document_history_read", Map.of("project", this.world.project().toString(),
                "document", note, "mine", true), this.other).path("changes").size())
                .as("another agent's own history holds none of it").isZero();

        final JsonNode calls = this.answer("agent_calls_read", Map.of());
        assertThat(calls.toString()).contains("document_values_change").contains("document_read");
        assertThat(this.answer("agent_calls_read", Map.of(), this.other).toString())
                .doesNotContain("document_values_change");

        final JsonNode found = this.answer("search", Map.of("query", "sonnenbach"));
        assertThat(found.path("results").get(0).path("id").asString())
                .isEqualTo(DocumentAddress.json(this.world.project(), this.world.doc("noteTop").id()).uri());
        final JsonNode fetched = this.answer("fetch", Map.of("id", found.path("results").get(0).path("id")
                .asString()));
        assertThat(fetched.path("text").asString()).contains("Harbor of Sonnenbach");
        assertThat(fetched.path("metadata").path("module").asString()).isEqualTo(DeskFixture.ID);
    }

    @Test
    @DisplayName("a type its module keeps to its own tools is refused whole, and nothing of the call is written")
    void onlyThroughTools() {
        final ToolOutcome refused = this.call("document_values_change", Map.of("project",
                this.world.project().toString(), "changes", List.of(
                        Map.of("document", this.world.doc("noteTop").id().toString(), "path", "/title", "from", "",
                                "to", "Written"),
                        Map.of("document", this.world.doc("ledgerA").id().toString(), "path", "/text", "from", "",
                                "to", "Forged"))));
        assertThat(refused.error()).isTrue();
        assertThat(refused.text()).contains("only through that module's own tools").contains("ledger");
        assertThat(refused.edits().stored()).isZero();
        assertThat(this.title("noteTop")).as("the other document of the call is untouched").isEmpty();
        assertThat(this.answer("document_read", Map.of("project", this.world.project().toString(), "document",
                this.world.doc("ledgerA").id().toString(), "path", "/text")).path("value").asString()).isEmpty();
    }

    @Test
    @DisplayName("values off the data model, of the wrong type, or over a changed base are refused; nothing written")
    void modelAndBase() {
        final String note = this.world.doc("noteTop").id().toString();
        final ToolOutcome unknown = this.call("document_values_change", Map.of("project",
                this.world.project().toString(), "changes", List.of(Map.of("document", note, "path", "/color",
                        "to", "red"))));
        assertThat(unknown.error()).isTrue();
        assertThat(unknown.text()).contains("data model");

        final ToolOutcome typed = this.call("document_values_change", Map.of("project",
                this.world.project().toString(), "changes", List.of(Map.of("document", note, "path", "/title",
                        "from", "", "to", 42))));
        assertThat(typed.error()).isTrue();
        assertThat(typed.text()).contains("data model");

        final ToolOutcome stale = this.call("document_values_change", Map.of("project",
                this.world.project().toString(), "changes", List.of(Map.of("document", note, "path", "/title",
                        "from", "Not what is there", "to", "Klinge"))));
        assertThat(stale.error()).isTrue();
        assertThat(stale.edits().stored()).isZero();
        assertThat(this.title("noteTop")).isEmpty();

        final ToolOutcome hidden = this.call("document_values_change", Map.of("project",
                this.world.project().toString(), "changes", List.of(Map.of("document",
                        UUID.randomUUID().toString(), "path", "/title", "from", "", "to", "x"))));
        assertThat(hidden.error()).isTrue();
        assertThat(hidden.text()).startsWith("There is no document");
    }

    @Test
    @DisplayName("a change the agent asks to suggest waits, is listed as its own, and is withdrawn by id")
    void suggestions() {
        final String note = this.world.doc("noteA").id().toString();
        final ToolOutcome suggested = this.call("document_values_change", Map.of("project",
                this.world.project().toString(), "suggest", true, "changes", List.of(Map.of("document", note,
                        "path", "/text", "from", "", "to", "Bring the lantern"))));
        assertThat(suggested.error()).as(suggested.text()).isFalse();
        assertThat(suggested.edits().suggested()).isEqualTo(1);
        assertThat(this.answer("document_read", Map.of("project", this.world.project().toString(), "document", note,
                "path", "/text")).path("value").asString()).as("a suggestion is not part of the document").isEmpty();

        final JsonNode own = this.answer("suggestions_read", Map.of("project", this.world.project().toString()));
        assertThat(own.path("suggestions").size()).isEqualTo(1);
        assertThat(own.path("suggestions").get(0).path("to").asString()).isEqualTo("Bring the lantern");
        assertThat(this.answer("suggestions_read", Map.of("project", this.world.project().toString()), this.other)
                .path("suggestions").size()).as("another agent does not see it").isZero();

        final String id = own.path("suggestions").get(0).path("id").asString();
        final ToolOutcome foreign = this.call("suggestions_withdraw", Map.of("project",
                this.world.project().toString(), "suggestions", List.of(id)), this.other);
        assertThat(foreign.error()).as("another agent cannot withdraw it").isTrue();
        final JsonNode withdrawn = this.answer("suggestions_withdraw", Map.of("project",
                this.world.project().toString(), "suggestions", List.of(id)));
        assertThat(withdrawn.path("withdrawn").asInt()).isEqualTo(1);
        assertThat(this.answer("suggestions_read", Map.of("project", this.world.project().toString()))
                .path("suggestions").size()).isZero();
    }

    @Test
    @DisplayName("projects, documents and parts read with filters, and a list's cursor serves only its agent")
    void reading() {
        final JsonNode projects = this.answer("projects_read", Map.of());
        assertThat(projects.path("projects").get(0).path("id").asString())
                .isEqualTo(this.world.project().toString());
        assertThat(projects.path("projects").get(0).path("modules").size()).isEqualTo(2);

        final JsonNode notes = this.answer("documents_read", Map.of("project", this.world.project().toString(),
                "module", DeskFixture.ID, "type", "note"));
        assertThat(notes.path("documents").size()).isEqualTo(3);
        final JsonNode inA = this.answer("documents_read", Map.of("project", this.world.project().toString(),
                "folder", this.world.folderA().toString()));
        assertThat(inA.path("documents").size()).isEqualTo(2);

        final JsonNode region = this.answer("document_parts_read", Map.of("project",
                this.world.project().toString(), "document", this.world.doc("canvasTop").id().toString(), "kind",
                "tiles", "layer", "ground", "region", Map.of("x", 0, "y", 0, "width", 40, "height", 10)));
        assertThat(region.path("absent").toString()).contains("tiles/ground/0,0").contains("tiles/ground/1,0");
        final JsonNode index = this.answer("document_parts_read", Map.of("project",
                this.world.project().toString(), "document", this.world.doc("canvasTop").id().toString()));
        assertThat(index.path("keys").isArray()).isTrue();

        final ToolOutcome whole = this.call("document_parts_read", Map.of("project",
                this.world.project().toString(), "document", this.world.doc("noteTop").id().toString()));
        assertThat(whole.error()).as("a whole document has no parts").isTrue();
    }

    @Test
    @DisplayName("a document list's cursor opens only for the agent and the filters it was given for")
    void cursorBound() {
        for (int index = 0; index < 120; index++) {
            assertThat(this.world.admin().send("POST", this.world.path() + "/documents", HttpTestClient.json(Map.of(
                    "module", DeskFixture.ID, "type", "note", "name", "bulk " + index))).status()).isEqualTo(201);
        }
        final JsonNode first = this.answer("documents_read", Map.of("project", this.world.project().toString()));
        final String cursor = first.path("cursor").asString();
        assertThat(cursor).isNotBlank();
        assertThat(this.call("documents_read", Map.of("project", this.world.project().toString(), "cursor",
                cursor)).error()).isFalse();
        assertThat(this.call("documents_read", Map.of("project", this.world.project().toString(), "cursor",
                cursor), this.other).error()).as("another agent").isTrue();
        assertThat(this.call("documents_read", Map.of("project", this.world.project().toString(), "module",
                DeskFixture.ID, "cursor", cursor)).error()).as("other filters").isTrue();
    }

    /**
     * Returns the project's name, which names it in a tool's arguments as well as its id does.
     *
     * @return the name
     */
    @NotNull
    private String projectName() {
        return this.answer("projects_read", Map.of()).path("projects").get(0).path("name").asString();
    }

    /**
     * Reads the title of a note.
     *
     * @param key the note's key in the world
     * @return the title
     */
    @NotNull
    private String title(@NotNull final String key) {
        return this.answer("document_read", Map.of("project", this.world.project().toString(), "document",
                this.world.doc(key).id().toString(), "path", "/title")).path("value").asString();
    }

    /**
     * Calls a tool as the agent under test and returns its result, which must not be an error.
     *
     * @param name      the tool
     * @param arguments the arguments
     * @return the structured result
     */
    @NotNull
    private JsonNode answer(@NotNull final String name, @NotNull final Map<String, Object> arguments) {
        return this.answer(name, arguments, this.agent);
    }

    /**
     * Calls a tool and returns its result, which must not be an error.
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
     * Calls a tool as the agent under test.
     *
     * @param name      the tool
     * @param arguments the arguments
     * @return the outcome
     */
    @NotNull
    private ToolOutcome call(@NotNull final String name, @NotNull final Map<String, Object> arguments) {
        return this.call(name, arguments, this.agent);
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
