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

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.history.revert.AgentRevert;
import de.splatgames.parison.server.content.history.revert.RevertPreview;
import de.splatgames.parison.server.content.history.revert.RevertResult;
import de.splatgames.parison.server.content.history.revert.RevertScope;
import de.splatgames.parison.server.content.history.revert.RevertWindow;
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
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The tools agents write scenes and stories with, run through the server as an agent's call runs: what they write is
 * stored with the agent in the history, a suggested call stores nothing and waits for review, a refused call stores
 * nothing, and the person can undo the agent's work.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class StoryAndSceneWriteToolsTest {

    /**
     * Reads and writes the JSON of calls.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Finds people.
     */
    @Autowired
    private UserRepository users;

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
     * Undoes an agent's work.
     */
    @Autowired
    private AgentRevert reverts;

    /**
     * Turns agents on.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The owner of the project, signed in.
     */
    private HttpTestClient owner;

    /**
     * The owner's account.
     */
    private UserEntity ownerAccount;

    /**
     * The project's path.
     */
    private String project;

    /**
     * The project's id.
     */
    private UUID projectId;

    /**
     * The agent of the owner.
     */
    private Actor agent;

    /**
     * A second agent of the owner, on a connection whose every edit waits for review as a suggestion.
     */
    private Actor suggester;

    /**
     * Creates a project with the cutscene and story modules and connects two agents of its owner that may read, add
     * and change there: one whose edits are stored, and one whose edits all wait as suggestions.
     */
    @BeforeEach
    void createProject() {
        AgentSignIn.agents(this.jdbc, true, false);
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = admin.createUser(this.port, "wren" + run);
        this.ownerAccount = this.users.findByUsername("wren" + run).orElseThrow();
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Harbor")))
                .location();
        this.projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc", "core.cutscene",
                "core.story")) {
            assertThat(this.owner.send("PUT", this.project + "/modules/" + module, null).status()).as(module)
                    .isLessThan(300);
        }
        final Map<String, ModuleGrant> granted = new LinkedHashMap<>();
        for (final String module : List.of("core.cutscene", "core.story")) {
            granted.put(module, new ModuleGrant(List.of(), List.of(Action.READ, Action.ADD, Action.CHANGE), Map.of(),
                    false));
        }
        for (final String module : List.of("core.npc", "core.world", "core.map", "core.translation")) {
            granted.put(module, new ModuleGrant(List.of(), List.of(Action.READ), Map.of(), false));
        }
        final UUID connection = this.connections.connect(new ConnectionRequest(this.ownerAccount.id(), "test-client",
                "Claude", "claude.ai", "Writer", false, AgentMode.ACCEPT_ALL, new ConnectionGrant(List.of(
                        new ProjectGrant(this.projectId.toString(), Optional.empty(), Optional.empty(), granted,
                                false))))).id();
        this.agent = new Actor(this.ownerAccount, new AgentRef(connection, "Writer", false, "test-client", null));
        final UUID suggesting = this.connections.connect(new ConnectionRequest(this.ownerAccount.id(),
                "proposing-client", "Claude", "claude.ai", "Proposer", false, AgentMode.SUGGEST_FIRST,
                new ConnectionGrant(List.of(new ProjectGrant(this.projectId.toString(), Optional.empty(),
                        Optional.empty(), granted, false))))).id();
        this.suggester = new Actor(this.ownerAccount, new AgentRef(suggesting, "Proposer", false, "proposing-client",
                null));
    }

    /**
     * Steps an agent adds land in the scene with the agent in its history; a suggested add and a refused add store
     * nothing, and undoing the agent's work leaves the scene empty again.
     */
    @Test
    @DisplayName("an agent adds steps to a scene, suggests, is refused, and is undone")
    void addsSceneSteps() {
        final String scene = this.create("core.cutscene", "scene", "Arrival");

        final JsonNode added = this.answer("cutscene__scene_steps_add", Map.of("scene", scene, "version",
                this.version(scene), "steps", List.of(Map.of("kind", "core.cutscene:choice", "data",
                        "{\"answers\": [{\"id\": \"stay\"}, {\"id\": \"go\"}]}"), Map.of("kind",
                        "core.cutscene:wait", "data", "{\"millis\": 300}", "with", "previous"))));
        assertThat(added.path("steps").intValue()).isEqualTo(2);
        final String choice = added.at("/added/0/id").stringValue();
        assertThat(added.at("/added/0/texts").toString()).contains("step." + choice + ".answer.stay");
        assertThat(added.at("/added/1/missing")).isEmpty();
        final JsonNode inner = this.answer("cutscene__scene_steps_add", Map.of("scene", scene, "version",
                added.path("version").stringValue(), "in", Map.of("step", choice, "outcome", "go"), "steps",
                List.of(Map.of("kind", "core.cutscene:wait", "data", "{\"millis\": 100}"))));
        assertThat(inner.path("steps").intValue()).isEqualTo(3);
        final JsonNode opened = this.opened(scene);
        assertThat(opened.path("steps").size()).isEqualTo(3);
        final String waiting = inner.at("/added/0/id").stringValue();
        final JsonNode held = StreamSupport.stream(opened.path("steps").spliterator(), false)
                .filter(step -> waiting.equals(step.path("id").stringValue())).findFirst()
                .orElseThrow(() -> new AssertionError("the step added inside is not in " + opened));
        assertThat(held.at("/in/step").stringValue()).isEqualTo(choice);
        assertThat(held.at("/in/outcome").stringValue()).isEqualTo("go");
        assertThat(this.agentChanges(scene)).isPositive();

        final int before = this.agentChanges(scene);
        final ToolOutcome refused = this.call("cutscene__scene_steps_add", Map.of("scene", scene, "version",
                this.version(scene), "steps", List.of(Map.of("kind", "core.cutscene:wait"), Map.of("kind",
                        "acme.nothing:here"))));
        assertThat(refused.error()).as(refused.text()).isTrue();
        assertThat(this.opened(scene).path("steps").size()).as("a refused call stores nothing").isEqualTo(3);
        assertThat(this.agentChanges(scene)).isEqualTo(before);

        final JsonNode suggested = this.answer(this.suggester, "cutscene__scene_steps_add", Map.of("scene", scene,
                "version", this.version(scene), "steps", List.of(Map.of("kind", "core.cutscene:wait"))));
        assertThat(suggested).isNotNull();
        assertThat(this.opened(scene).path("steps").size()).as("a suggestion stores nothing").isEqualTo(3);
        assertThat(this.answer(this.suggester, "suggestions_read", Map.of()).path("suggestions").size())
                .isEqualTo(1);

        this.undo();
        assertThat(this.opened(scene).path("steps")).as("the undo takes the agent's steps back").isEmpty();
    }

    /**
     * Points an agent adds and moves come in the order asked for, an arc is begun and then changed field by field,
     * each with the agent in its history; a suggested move and a refused arc change store nothing.
     */
    @Test
    @DisplayName("an agent adds and orders story points and writes an arc, suggests, and is refused")
    void writesTheStory() {
        final String mira = this.create("core.npc", "character", "Mira");

        final JsonNode first = this.answer("story__points_add", Map.of("points", List.of(Map.of("title", "Dawn"),
                Map.of("title", "Dusk"))));
        final String dawn = first.at("/ids/0").stringValue();
        final String dusk = first.at("/ids/1").stringValue();
        final JsonNode second = this.answer("story__points_add", Map.of("after", "start", "points",
                List.of(Map.of("title", "Night", "summary", "Before it all"))));
        final String night = second.at("/ids/0").stringValue();
        assertThat(second.path("version").stringValue()).isEqualTo(this.order());
        final JsonNode ordered = this.answer("story__points_move", Map.of("version", second.path("version")
                .stringValue(), "points", List.of(dusk), "after", "start"));
        assertThat(ids(ordered.path("order"))).containsExactly(dusk, night, dawn);
        assertThat(ordered.path("version").stringValue()).isEqualTo(this.order());
        assertThat(this.agentChanges(dawn)).isPositive();

        final JsonNode begun = this.answer("story__arc_change", Map.of("character", mira, "role", "lead", "want",
                "to leave the harbor"));
        assertThat(begun.path("begun").booleanValue()).isTrue();
        final String arc = begun.path("arc").stringValue();
        final JsonNode changed = this.answer("story__arc_change", Map.of("character", mira, "version",
                begun.path("version").stringValue(), "lack", "courage"));
        assertThat(changed.path("begun").booleanValue()).isFalse();
        assertThat(changed.path("arc").stringValue()).isEqualTo(arc);
        assertThat(changed.path("changed").intValue()).isEqualTo(1);
        assertThat(this.agentChanges(arc)).isPositive();

        final int before = this.agentChanges(arc);
        final ToolOutcome refused = this.call("story__arc_change", Map.of("character", mira, "version",
                changed.path("version").stringValue(), "role", "villain", "want", "everything"));
        assertThat(refused.error()).as(refused.text()).isTrue();
        assertThat(this.agentChanges(arc)).as("a refused call stores nothing").isEqualTo(before);

        this.answer(this.suggester, "story__points_move", Map.of("version", this.order(), "points", List.of(dawn),
                "after", "start"));
        assertThat(this.answer(this.suggester, "suggestions_read", Map.of()).path("suggestions").size())
                .isEqualTo(1);
        final JsonNode unchanged = this.answer("story__points_move", Map.of("version", this.order(), "points",
                List.of(dusk), "after", "start"));
        assertThat(ids(unchanged.path("order"))).as("a suggestion stores nothing").containsExactly(dusk, night,
                dawn);
    }

    /**
     * An arc the agent cannot see is never begun a second time: one in the trash and one in a folder the agent's
     * person may not open each refuse the change, and no second arc appears beside them.
     */
    @Test
    @DisplayName("an arc in the trash or in a closed folder is never begun a second time")
    void neverBeginsASecondArc() {
        final String mira = this.create("core.npc", "character", "Mira");
        final JsonNode begun = this.answer("story__arc_change", Map.of("character", mira, "role", "lead", "want",
                "to leave the harbor"));
        final String arc = begun.path("arc").stringValue();
        final JsonNode document = this.owner.send("GET", this.project + "/documents/" + arc, null).tree();
        assertThat(this.owner.send("DELETE", this.project + "/documents/" + arc + "?version="
                + document.get("summary").get("version").longValue(), null).status()).isLessThan(300);
        final ToolOutcome trashed = this.call("story__arc_change", Map.of("character", mira, "role", "lead",
                "want", "to stay"));
        assertThat(trashed.error()).as(trashed.text()).isTrue();
        assertThat(trashed.text()).contains("Nothing was written").contains("trash");
        assertThat(this.arcs()).as("no second arc beside the one in the trash").isZero();

        final String tomas = this.create("core.npc", "character", "Tomas");
        final JsonNode folder = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", "Closed"))).tree();
        final String folderId = folder.get("id").asString();
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "core.story", "type", "arc", "name", "Tomas", "folder",
                        folderId)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String hidden = created.tree().get("summary").get("id").stringValue();
        this.writeArc(hidden, tomas, "to keep the secret");
        assertThat(this.owner.send("PUT", this.project + "/folders/" + folderId + "/access",
                HttpTestClient.json(Map.of("view", Map.of("restricted", true, "teams", List.of(), "people",
                        List.of()), "version", folder.path("version").asLong(0)))).status()).isEqualTo(200);
        final int arcs = this.arcs();
        final Actor member = this.memberAgent();
        final Map<String, Object> input = new LinkedHashMap<>(Map.of("character", tomas, "role", "ally", "want",
                "to tell"));
        input.put("project", this.projectId.toString());
        final ToolOutcome closed = this.dispatcher.call(member, "story__arc_change", JSON.valueToTree(input),
                () -> false);
        assertThat(closed.error()).as(closed.text()).isTrue();
        assertThat(closed.text()).contains("Nothing was written").doesNotContain("trash").doesNotContain("folder");
        assertThat(this.arcs()).as("no second arc beside the closed one").isEqualTo(arcs);
        assertThat(this.owner.send("GET", this.project + "/documents/" + hidden, null).tree()
                .at("/content/want").stringValue()).isEqualTo("to keep the secret");
    }

    /**
     * Another character's arc in the trash does not keep a character without an arc from beginning one.
     */
    @Test
    @DisplayName("an arc in the trash blocks only its own character")
    void beginsAnArcBesideAnotherCharactersTrashedArc() {
        final String mira = this.create("core.npc", "character", "Mira");
        final String arc = this.answer("story__arc_change", Map.of("character", mira, "role", "lead", "want",
                "to leave")).path("arc").stringValue();
        final JsonNode document = this.owner.send("GET", this.project + "/documents/" + arc, null).tree();
        assertThat(this.owner.send("DELETE", this.project + "/documents/" + arc + "?version="
                + document.get("summary").get("version").longValue(), null).status()).isLessThan(300);
        final String tomas = this.create("core.npc", "character", "Tomas");
        final ToolOutcome begun = this.call("story__arc_change", Map.of("character", tomas, "role", "ally",
                "want", "to stay"));
        assertThat(begun.error()).as(begun.text()).isFalse();
    }

    /**
     * A person who changes the arc or the story order after the agent read them keeps the change: the agent's write
     * on the version it read is refused and stores nothing.
     */
    @Test
    @DisplayName("a person's change after the agent read is kept and the stale write is refused")
    void keepsAPersonsChange() {
        final String mira = this.create("core.npc", "character", "Mira");
        final JsonNode begun = this.answer("story__arc_change", Map.of("character", mira, "role", "lead", "want",
                "to leave the harbor"));
        final String arc = begun.path("arc").stringValue();
        this.writeArc(arc, mira, "to find her brother");
        final ToolOutcome stale = this.call("story__arc_change", Map.of("character", mira, "version",
                begun.path("version").stringValue(), "want", "to sail"));
        assertThat(stale.error()).as(stale.text()).isTrue();
        assertThat(stale.text()).contains("Nothing was written").contains("changed since you read it");
        final ToolOutcome versionless = this.call("story__arc_change", Map.of("character", mira, "want", "to sail"));
        assertThat(versionless.error()).as(versionless.text()).isTrue();
        assertThat(this.owner.send("GET", this.project + "/documents/" + arc, null).tree().at("/content/want")
                .stringValue()).isEqualTo("to find her brother");

        final JsonNode added = this.answer("story__points_add", Map.of("points", List.of(Map.of("title", "Dawn"),
                Map.of("title", "Dusk"))));
        final String dawn = added.at("/ids/0").stringValue();
        final String dusk = added.at("/ids/1").stringValue();
        final String read = added.path("version").stringValue();
        this.answer(this.agent, "story__points_move", Map.of("version", read, "points", List.of(dusk), "after",
                "start"));
        final ToolOutcome moved = this.call("story__points_move", Map.of("version", read, "points", List.of(dawn),
                "after", dusk));
        assertThat(moved.error()).as(moved.text()).isTrue();
        assertThat(moved.text()).contains("Nothing was written").contains("changed since you read it");
        assertThat(this.answer("story__story_read", Map.of()).path("points").size()).isEqualTo(2);
        assertThat(ids(this.answer("story__story_read", Map.of()).path("points"))).containsExactly(dusk, dawn);
    }

    /**
     * Adding a point between two that share a rank gives existing points new ranks, which the tool declares as a
     * change; the dispatcher runs it and the new point lands where it was asked for.
     */
    @Test
    @DisplayName("adding between points of the same rank moves them as a declared change")
    void addsBetweenTiedPoints() {
        final String first = this.create("core.story", "point", "First");
        final String second = this.create("core.story", "point", "Second");
        this.rank(first, "V");
        this.rank(second, "V");
        final List<String> before = ids(this.answer("story__story_read", Map.of()).path("points"));
        final JsonNode added = this.answer("story__points_add", Map.of("after", before.getFirst(), "points",
                List.of(Map.of("title", "Between"))));
        final String between = added.at("/ids/0").stringValue();
        assertThat(ids(this.answer("story__story_read", Map.of()).path("points")))
                .containsExactly(before.getFirst(), between, before.get(1));
        assertThat(added.path("version").stringValue()).isEqualTo(this.order());
    }

    /**
     * Makes a new member of the project an editor and connects an agent of theirs that may read, add and change the
     * story and read the characters.
     *
     * @return the member's agent
     */
    @NotNull
    private Actor memberAgent() {
        final String name = "kai" + UUID.randomUUID().toString().substring(0, 6);
        new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port, name);
        assertThat(this.owner.send("PUT", this.project + "/members/" + name,
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        final UserEntity person = this.users.findByUsername(name).orElseThrow();
        final Map<String, ModuleGrant> granted = new LinkedHashMap<>();
        granted.put("core.story", new ModuleGrant(List.of(), List.of(Action.READ, Action.ADD, Action.CHANGE),
                Map.of(), false));
        granted.put("core.npc", new ModuleGrant(List.of(), List.of(Action.READ), Map.of(), false));
        final UUID connection = this.connections.connect(new ConnectionRequest(person.id(), "member-client",
                "Claude", "claude.ai", "Helper", false, AgentMode.ACCEPT_ALL, new ConnectionGrant(List.of(
                        new ProjectGrant(this.projectId.toString(), Optional.empty(), Optional.empty(), granted,
                                false))))).id();
        return new Actor(person, new AgentRef(connection, "Helper", false, "member-client", null));
    }

    /**
     * Returns the version of the story order as the agent reads it.
     *
     * @return the version
     */
    @NotNull
    private String order() {
        return this.answer("story__story_read", Map.of()).path("order").stringValue();
    }

    /**
     * Counts the arcs of the project the owner can see, outside the trash.
     *
     * @return how many there are
     */
    private int arcs() {
        final JsonNode documents = this.owner.send("GET", this.project + "/documents", null).tree();
        int count = 0;
        for (final JsonNode document : documents) {
            if ("arc".equals(document.path("type").asString(""))) {
                count++;
            }
        }
        return count;
    }

    /**
     * Writes an arc's character and what it wants as the owner, as a person saves it in the editor.
     *
     * @param arc       the arc's id
     * @param character the character's id
     * @param want      what the character wants
     */
    private void writeArc(@NotNull final String arc, @NotNull final String character, @NotNull final String want) {
        final String path = this.project + "/documents/" + arc;
        final JsonNode document = this.owner.send("GET", path, null).tree();
        final ObjectNode content = (ObjectNode) document.get("content").deepCopy();
        content.put("want", want);
        content.putObject("character").putObject("character").put("document", character);
        this.save(path, document, content);
    }

    /**
     * Gives a point a rank as the owner.
     *
     * @param point the point's id
     * @param rank  the rank
     */
    private void rank(@NotNull final String point, @NotNull final String rank) {
        final String path = this.project + "/documents/" + point;
        final JsonNode document = this.owner.send("GET", path, null).tree();
        final ObjectNode content = (ObjectNode) document.get("content").deepCopy();
        content.put("rank", rank);
        this.save(path, document, content);
    }

    /**
     * Saves a document's content as the owner.
     *
     * @param path     the document's path
     * @param document the document as read
     * @param content  the new content
     */
    private void save(@NotNull final String path, @NotNull final JsonNode document, @NotNull final ObjectNode content) {
        final HttpTestClient.Answer saved = this.owner.send("PUT", path + "/content", HttpTestClient.json(Map.of(
                "dataVersion", document.get("summary").get("dataVersion").intValue(), "content", content, "version",
                document.get("summary").get("version").longValue())));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Creates a document as the owner.
     *
     * @param module the module
     * @param type   the document type
     * @param name   the name
     * @return the id
     */
    @NotNull
    private String create(@NotNull final String module, @NotNull final String type, @NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", module, "type", type, "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("summary").get("id").stringValue();
    }

    /**
     * Reads a scene as the agent.
     *
     * @param scene the scene
     * @return the opened scene
     */
    @NotNull
    private JsonNode opened(@NotNull final String scene) {
        return this.answer("cutscene__scenes_read", Map.of("scene", scene)).path("scene");
    }

    /**
     * Returns the version of a scene as the agent reads it.
     *
     * @param scene the scene
     * @return the version
     */
    @NotNull
    private String version(@NotNull final String scene) {
        return this.opened(scene).path("version").stringValue();
    }

    /**
     * Counts the changes of a document the agent made.
     *
     * @param document the document
     * @return how many changes its history shows for the agent
     */
    private int agentChanges(@NotNull final String document) {
        final JsonNode history = this.answer("document_history_read", Map.of("document", document, "mine", true));
        int count = 0;
        for (final JsonNode change : history.path("changes")) {
            if (change.path("user").path("agent").isObject()) {
                count++;
            }
        }
        return count;
    }

    /**
     * Undoes today's work of the agent as its person.
     */
    private void undo() {
        final RevertScope scope = new RevertScope(Objects.requireNonNull(this.agent.agent()).connectionId(),
                RevertWindow.TODAY, null);
        final RevertPreview preview = this.reverts.preview(Actor.of(this.ownerAccount), scope);
        final RevertResult result = this.reverts.run(Actor.of(this.ownerAccount), scope, preview.token());
        assertThat(result.ran()).as(result.toString()).isTrue();
    }

    /**
     * Calls a tool as the agent and requires an answer.
     *
     * @param tool  the tool
     * @param input the arguments without the project
     * @return the structured answer
     */
    @NotNull
    private JsonNode answer(@NotNull final String tool, @NotNull final Map<String, Object> input) {
        return this.answer(this.agent, tool, input);
    }

    /**
     * Calls a tool as one of the agents and requires an answer.
     *
     * @param actor the agent
     * @param tool  the tool
     * @param input the arguments without the project
     * @return the structured answer
     */
    @NotNull
    private JsonNode answer(@NotNull final Actor actor, @NotNull final String tool,
                            @NotNull final Map<String, Object> input) {
        final Map<String, Object> arguments = new LinkedHashMap<>(input);
        arguments.put("project", this.projectId.toString());
        final ToolOutcome outcome = this.dispatcher.call(actor, tool, JSON.valueToTree(arguments), () -> false);
        assertThat(outcome.error()).as(tool + ": " + outcome.text()).isFalse();
        return Objects.requireNonNull(outcome.structured());
    }

    /**
     * Calls a tool as the agent.
     *
     * @param tool  the tool
     * @param input the arguments without the project
     * @return the outcome
     */
    @NotNull
    private ToolOutcome call(@NotNull final String tool, @NotNull final Map<String, Object> input) {
        final Map<String, Object> arguments = new LinkedHashMap<>(input);
        arguments.put("project", this.projectId.toString());
        return this.dispatcher.call(this.agent, tool, JSON.valueToTree(arguments), () -> false);
    }

    /**
     * Returns the texts of a JSON array.
     *
     * @param array the array
     * @return its texts
     */
    @NotNull
    private static List<String> ids(@NotNull final JsonNode array) {
        final List<String> ids = new ArrayList<>();
        array.forEach(id -> ids.add(id.stringValue()));
        return ids;
    }
}
