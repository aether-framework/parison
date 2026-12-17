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

package de.splatgames.parison.server.platform.modules.agent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.ServiceRef;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.platform.mcp.tool.ToolDispatcher;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import de.splatgames.parison.server.workspace.project.permission.service.RuleService;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Who learns what of a story on a running server: the story's service and its tools show a person, and the person's
 * agent, the documents that person may read and not a word of the others.
 *
 * <p>The project has an open point and a point, a character and an arc in a folder only its owner sees. Every text
 * of those contains {@code zzsecret}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:storyreading;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class StoryReadingAccessTest {

    /**
     * The Story module.
     */
    @NotNull
    private static final String STORY = "core.story";

    /**
     * What every hidden text contains.
     */
    @NotNull
    private static final String SECRET = "zzsecret";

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
     * Computes what somebody may do.
     */
    @Autowired
    private Permissions permissions;

    /**
     * Opens calls as the server does for module code.
     */
    @Autowired
    private ModuleCalls calls;

    /**
     * Knows the loaded modules.
     */
    @Autowired
    private ModuleRegistry registry;

    /**
     * Stores agent connections.
     */
    @Autowired
    private AgentConnections connections;

    /**
     * Runs tools as the endpoint does.
     */
    @Autowired
    private ToolDispatcher dispatcher;

    /**
     * Writes settings.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The owner of the project.
     */
    private HttpTestClient owner;

    /**
     * The owner's account.
     */
    private UserEntity ownerAccount;

    /**
     * The account of a member who does not see the folder.
     */
    private UserEntity member;

    /**
     * The path of the project.
     */
    private String project;

    /**
     * The project's id.
     */
    private UUID projectId;

    /**
     * The point everybody sees.
     */
    private String open;

    /**
     * The point in the hidden folder.
     */
    private String hidden;

    /**
     * Creates the test class.
     */
    StoryReadingAccessTest() {
        // JUnit instantiates it.
    }

    /**
     * Creates the project, its member, its folder and its story.
     */
    @BeforeEach
    void createStory() {
        AgentSignIn.agents(this.jdbc, true, false);
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = admin.createUser(this.port, "olga" + run);
        admin.createUser(this.port, "mira" + run);
        this.ownerAccount = this.users.findByUsername("olga" + run).orElseThrow();
        this.member = this.users.findByUsername("mira" + run).orElseThrow();
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Tale")))
                .location();
        this.projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc", STORY)) {
            assertThat(this.owner.send("PUT", this.project + "/modules/" + module, null).status()).as(module)
                    .isLessThan(300);
        }
        assertThat(this.owner.send("PUT", this.project + "/members/mira" + run,
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        final JsonNode folder = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", "Ending"))).tree();
        final String folderId = folder.get("id").asString();
        assertThat(this.owner.send("PUT", this.project + "/folders/" + folderId + "/access",
                HttpTestClient.json(Map.of("view", Map.of("restricted", true, "teams", List.of(), "people",
                        List.of()), "version", folder.path("version").asLong(0)))).status()).isEqualTo(200);

        final String character = this.create("core.npc", "character", SECRET + " queen", folderId);
        this.create(STORY, "story", "Story", null);
        this.open = this.create(STORY, "point", "Open point", null);
        this.write(this.open, "Open point", "She arrives.", character);
        this.hidden = this.create(STORY, "point", SECRET + " point", folderId);
        this.write(this.hidden, SECRET + " title", SECRET + " summary", character);
        this.create(STORY, "arc", SECRET + " arc", folderId);
    }

    @Test
    @DisplayName("the service shows the owner everything and a member nothing of the hidden folder")
    void serviceShowsWhatThePersonReads() {
        assertThat(this.reading(Actor.of(this.ownerAccount))).contains(this.open, "She arrives.", this.hidden,
                SECRET + " title", SECRET + " summary");

        assertThat(this.reading(Actor.of(this.member))).contains(this.open, "She arrives.", "points=1",
                "presence=GONE").doesNotContain(this.hidden, SECRET);
    }

    @Test
    @DisplayName("a member who may not read the Story module does not get the service")
    void serviceNeedsTheModule() {
        this.rules.setModuleAccess(Actor.of(this.ownerAccount), this.rules.memberWay(this.projectId,
                this.member.username()), STORY, ModuleAccess.NONE);

        assertThatThrownBy(() -> this.reading(Actor.of(this.member)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("not available");
        final Actor actor = Actor.of(this.member);
        try (ModuleCall call = this.calls.open(this.permissions.of(this.projectId, actor), actor, this.projectId,
                ModuleId.of("core.npc"))) {
            assertThat(call.services().find(this.service())).isEmpty();
        }
    }

    @Test
    @DisplayName("the tools show an agent what its person reads, and a hidden point answers like a missing one")
    void toolsShowWhatThePersonReads() {
        final Actor agent = this.connect(this.member, STORY, "core.npc", "core.world");

        final ToolOutcome story = this.call(agent, "story__story_read", Map.of());
        assertThat(story.error()).as(story.text()).isFalse();
        assertThat(story.text() + story.structured()).contains(this.open).doesNotContain(this.hidden, SECRET);
        assertThat(Objects.requireNonNull(story.structured()).at("/counts/points").intValue()).isEqualTo(1);

        final ToolOutcome points = this.call(agent, "story__points_read", Map.of("ids", List.of(this.open)));
        assertThat(points.error()).as(points.text()).isFalse();
        assertThat(points.text() + points.structured()).contains("She arrives.").doesNotContain(this.hidden, SECRET);

        final String missing = UUID.randomUUID().toString();
        final ToolOutcome refused = this.call(agent, "story__points_read", Map.of("ids", List.of(this.hidden)));
        assertThat(refused.error()).isTrue();
        assertThat(refused.text()).doesNotContain(SECRET).isEqualTo(this.call(agent, "story__points_read",
                Map.of("ids", List.of(missing))).text().replace(missing, this.hidden));
    }

    @Test
    @DisplayName("an agent that may read the story but not the characters learns no character's name")
    void toolsStayWithinTheGrant() {
        final Actor agent = this.connect(this.ownerAccount, STORY);

        final ToolOutcome story = this.call(agent, "story__story_read", Map.of());

        assertThat(story.error()).as(story.text()).isFalse();
        assertThat(Objects.requireNonNull(story.structured()).at("/people/0/presence").stringValue())
                .isEqualTo("unavailable");
        assertThat(story.text() + story.structured()).doesNotContain(SECRET + " queen");
    }

    /**
     * Reads the story through its service as another module of the project does.
     *
     * @param actor the person
     * @return everything the reading holds, as text
     */
    @NotNull
    private String reading(@NotNull final Actor actor) {
        final ServiceRef<?> ref = this.service();
        try (ModuleCall call = this.calls.open(this.permissions.of(this.projectId, actor), actor, this.projectId,
                ModuleId.of(STORY))) {
            final Object service = call.services().find(ref).orElseThrow();
            return ref.type().getMethod("reading").invoke(service).toString();
        } catch (final ReflectiveOperationException failure) {
            throw new LinkageError("The service is called another way", failure);
        }
    }

    /**
     * Returns the reference the loaded module publishes its service with; the class is the module's own, which this
     * test cannot name.
     *
     * @return the reference
     */
    @NotNull
    private ServiceRef<?> service() {
        return Objects.requireNonNull(this.registry.find(ModuleId.of(STORY)).orElseThrow().definition()).services()
                .stream().<ServiceRef<?>>map(ServiceDefinition::ref).findFirst().orElseThrow();
    }

    /**
     * Connects an agent that may read modules of the project.
     *
     * @param person  the person it belongs to
     * @param modules the modules
     * @return the agent
     */
    @NotNull
    private Actor connect(@NotNull final UserEntity person, @NotNull final String... modules) {
        final Map<String, ModuleGrant> granted = new LinkedHashMap<>();
        for (final String module : modules) {
            granted.put(module, new ModuleGrant(List.of(), List.of(Action.READ), Map.of(), false));
        }
        final UUID connection = this.connections.connect(new ConnectionRequest(person.id(), "test-client", "Claude",
                "claude.ai", "Reader", false, AgentMode.ACCEPT_ALL, new ConnectionGrant(List.of(new ProjectGrant(
                        this.projectId.toString(), Optional.empty(), Optional.empty(), granted, false))))).id();
        return new Actor(person, new AgentRef(connection, "Reader", false, "test-client", null));
    }

    /**
     * Calls a tool as the endpoint does.
     *
     * @param agent the agent
     * @param tool  the tool's published name
     * @param input the input without the project
     * @return the outcome
     */
    @NotNull
    private ToolOutcome call(@NotNull final Actor agent, @NotNull final String tool,
                             @NotNull final Map<String, Object> input) {
        final Map<String, Object> arguments = new LinkedHashMap<>(input);
        arguments.put("project", this.projectId.toString());
        return this.dispatcher.call(agent, tool, JSON.valueToTree(arguments), () -> false);
    }

    /**
     * Creates a document as the owner.
     *
     * @param module the module
     * @param type   the type
     * @param name   the name
     * @param folder the folder, or {@code null} for the top
     * @return the id
     */
    @NotNull
    private String create(@NotNull final String module, @NotNull final String type, @NotNull final String name,
                          @Nullable final String folder) {
        final Map<String, Object> body = new LinkedHashMap<>(Map.of("module", module, "type", type, "name", name));
        if (folder != null) {
            body.put("folder", folder);
        }
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("summary").get("id").stringValue();
    }

    /**
     * Writes a point with one character.
     *
     * @param point     the point's id
     * @param title     the title
     * @param summary   what happens
     * @param character the character's id
     */
    private void write(@NotNull final String point, @NotNull final String title, @NotNull final String summary,
                       @NotNull final String character) {
        final String path = this.project + "/documents/" + point;
        final JsonNode document = this.owner.send("GET", path, null).tree();
        final ObjectNode content = (ObjectNode) document.get("content").deepCopy();
        content.put("title", title).put("summary", summary);
        final ArrayNode people = content.putArray("people");
        people.addObject().put("id", "c1").putObject("character").putObject("character").put("document", character);
        final HttpTestClient.Answer saved = this.owner.send("PUT", path + "/content", HttpTestClient.json(Map.of(
                "dataVersion", document.get("summary").get("dataVersion").intValue(), "content", content, "version",
                document.get("summary").get("version").longValue())));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }
}
