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

package de.splatgames.parison.server.platform.modules.action.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Asks a real server for the times of a scene, as the browser does, as its owner and as somebody who does not see all
 * of the project.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class SceneReplayActionTest {

    /**
     * Reads and writes JSON.
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    /**
     * A scene on both maps: Mira walks four cells through the harbor, the ghost three through the cave, and Mira
     * speaks and gets something.
     */
    private static final String SCENE = """
            {"map": {"document": "${harbor}"},
             "cast": [{"id": "mira", "who": {"extra": "Mira"}, "from": {"at": "cell",
                 "map": {"document": "${harbor}"}, "x": 1, "y": 1}},
               {"id": "ghost", "who": {"extra": "Ghost"}, "from": {"at": "cell",
                 "map": {"document": "${cave}"}, "x": 1, "y": 1}}],
             "steps": [
               {"id": "walk", "step": {"$payload": "core.cutscene:walk", "version": 1, "data": {"who": "mira",
                 "to": {"at": "cell", "map": {"document": "${harbor}"}, "x": 5, "y": 1}}}},
               {"id": "haunt", "start": {"with": "walk"}, "step": {"$payload": "core.cutscene:walk", "version": 1,
                 "data": {"who": "ghost", "to": {"at": "cell", "map": {"document": "${cave}"}, "x": 4, "y": 1}}}},
               {"id": "hello", "step": {"$payload": "core.cutscene:line", "version": 1, "data": {"speaker": "mira"}}},
               {"id": "rest", "step": {"$payload": "core.cutscene:wait", "version": 1, "data": {"millis": 250}}}]}""";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner of the project, who is no administrator.
     */
    private HttpTestClient owner;

    /**
     * An editor who may not see the folder with the cave.
     */
    private HttpTestClient emil;

    /**
     * The path of the project.
     */
    private String project;

    /**
     * The id of the map everyone sees.
     */
    private String harbor;

    /**
     * The id of the map only the owner sees.
     */
    private String cave;

    /**
     * Creates a project with two maps, one of them in a folder for the owner alone.
     */
    @BeforeEach
    void createProject() {
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = admin.createUser(this.port, "olga" + run);
        this.emil = admin.createUser(this.port, "emil" + run);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Harbor")))
                .location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc",
                "core.cutscene")) {
            ok(this.owner.send("PUT", this.project + "/modules/" + module, null));
        }
        ok(this.owner.send("PUT", this.project + "/members/emil" + run, HttpTestClient.json(Map.of("role",
                "EDITOR"))));
        final JsonNode folder = ok(this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", "Secret"))));
        final String secret = folder.get("id").stringValue();
        final String access = this.project + "/folders/" + secret + "/access";
        ok(this.owner.send("PUT", access, HttpTestClient.json(Map.of("view", Map.of("restricted", true, "people",
                List.of("olga" + run)), "version", ok(this.owner.send("GET", access, null)).get("folder")
                .get("version").longValue()))));
        this.harbor = this.map("Harbor", null);
        this.cave = this.map("Cave of the drowned", secret);
    }

    @Test
    @DisplayName("the owner gets every time of a scene that was never stored, and where everybody stands then")
    void timesTheSceneOnTheScreen() {
        final JsonNode timeline = this.replay(this.owner, Map.of("content", this.scene(), "texts",
                Map.of("hello", "Exactly thirty letters, really")));

        final JsonNode steps = timeline.get("steps");
        assertThat(steps.at("/walk/length/millis").longValue()).isEqualTo(1_000);
        assertThat(steps.at("/haunt/from/millis").longValue()).isZero();
        assertThat(steps.at("/haunt/length/millis").longValue()).isEqualTo(750);
        assertThat(steps.at("/hello/from/millis").longValue()).isEqualTo(1_000);
        assertThat(steps.at("/hello/length/why").stringValue()).isEqualTo("player");
        assertThat(steps.at("/hello/reading").longValue()).isEqualTo(2_000);
        assertThat(steps.at("/rest/from/stretch").intValue()).isEqualTo(1);
        assertThat(steps.at("/rest/length/millis").longValue()).isEqualTo(250);
        assertThat(people(timeline).at("/mira/at/x").doubleValue()).isEqualTo(5 * 16 + 8);
        assertThat(people(timeline).at("/ghost/map").stringValue()).isEqualTo(this.cave);
    }

    @Test
    @DisplayName("somebody who may not see a map gets every other time, and nothing that tells of the map")
    void hidesTheMap() {
        final JsonNode timeline = this.replay(this.emil, Map.of("content", this.scene()));

        assertThat(timeline.toString()).doesNotContain(this.cave, "Cave", "drowned").contains(this.harbor);
        assertThat(timeline.at("/steps/haunt/length/why").stringValue()).isEqualTo("no-map");
        assertThat(timeline.at("/steps/haunt/from/millis").longValue()).isZero();
        assertThat(timeline.at("/steps/walk/length/millis").longValue()).isEqualTo(1_000);
        assertThat(people(timeline).get("ghost").has("where")).isTrue();
        assertThat(people(timeline).get("ghost").has("at")).isFalse();
    }

    @Test
    @DisplayName("a stored scene is timed by its id, and equal questions have equal marks")
    void timesTheStoredScene() {
        final String scene = this.create("core.cutscene", "scene", "Arrival", null, this.scene());

        final JsonNode first = this.replay(this.owner, Map.of("scene", scene));

        assertThat(first.at("/steps/walk/length/millis").longValue()).isEqualTo(1_000);
        assertThat(this.replay(this.owner, Map.of("scene", scene))).isEqualTo(first);
        assertThat(this.replay(this.owner, Map.of("scene", scene, "texts", Map.of("hello", "Hi"))).get("of"))
                .isNotEqualTo(first.get("of"));
    }

    @Test
    @DisplayName("a scene that does not exist, or that the person may not see, is refused with the same words")
    void noSuchScene() {
        final String scene = this.create("core.cutscene", "scene", "Drowned", this.folderOf(this.cave), this.scene());

        final HttpTestClient.Answer hidden = this.ask(this.emil, Map.of("scene", scene));
        final HttpTestClient.Answer gone = this.ask(this.emil, Map.of("scene", UUID.randomUUID().toString()));

        assertThat(hidden.status()).isEqualTo(gone.status()).isBetween(400, 499);
        assertThat(hidden.detail()).isEqualTo(gone.detail());
        assertThat(this.ask(this.owner, Map.of("scene", scene)).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a scene of more than 2,000 steps is refused with one sentence, sent as well as stored")
    void refusesWhatIsTooLarge() {
        final ObjectNode large = this.scene();
        for (int step = large.get("steps").size(); step <= 2_000; step++) {
            ((ArrayNode) large.get("steps")).addObject().put("id", "s" + step);
        }
        final String stored = this.create("core.cutscene", "scene", "Endless", null, large);

        for (final Map<String, ?> input : List.of(Map.of("content", large), Map.of("scene", stored))) {
            final HttpTestClient.Answer refused = this.ask(this.owner, input);

            assertThat(refused.status()).isBetween(400, 499);
            assertThat(refused.detail()).isEqualTo("This scene has 2,001 steps. Up to 2,000 can be timed at once; "
                    + "split it into several scenes");
        }
    }

    /**
     * Returns where everybody is when the game goes on, put together from the changes.
     *
     * @param timeline the answer
     * @return the people by their ids
     */
    @NotNull
    private static ObjectNode people(@NotNull final JsonNode timeline) {
        final Deque<JsonNode> changes = new ArrayDeque<>();
        JsonNode change = timeline.get("after");
        changes.push(change);
        while (change.has("since")) {
            change = timeline.get("steps").get(change.get("since").stringValue()).get("before");
            changes.push(change);
        }
        final ObjectNode people = (ObjectNode) timeline.get("start").get("people").deepCopy();
        changes.stream().filter(later -> later.has("people"))
                .forEach(later -> people.setAll((ObjectNode) later.get("people")));
        return people;
    }

    /**
     * Returns the scene on the maps of this project.
     *
     * @return its fields
     */
    @NotNull
    private ObjectNode scene() {
        return (ObjectNode) MAPPER.readTree(SCENE.replace("${harbor}", this.harbor).replace("${cave}", this.cave));
    }

    /**
     * Asks for the times of a scene.
     *
     * @param person who asks
     * @param input  what to time
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer ask(@NotNull final HttpTestClient person, @NotNull final Map<String, ?> input) {
        return person.send("POST", this.project + "/modules/core.cutscene/actions/replay",
                HttpTestClient.json(Map.of("version", 1, "input", input)));
    }

    /**
     * Returns the times of a scene.
     *
     * @param person who asks
     * @param input  what to time
     * @return the timeline
     */
    @NotNull
    private JsonNode replay(@NotNull final HttpTestClient person, @NotNull final Map<String, ?> input) {
        return ok(this.ask(person, input)).get("output");
    }

    /**
     * Creates an open map of 8 by 8 cells of 16 pixels.
     *
     * @param name   its name
     * @param folder the folder, or {@code null}
     * @return its id
     */
    @NotNull
    private String map(@NotNull final String name, @Nullable final String folder) {
        final ObjectNode head = MAPPER.createObjectNode().put("width", 8).put("height", 8).put("tileWidth", 16)
                .put("tileHeight", 16).put("infinite", false);
        return this.create("core.map", "map", name, folder, MAPPER.createObjectNode().set("head", head));
    }

    /**
     * Returns the folder of a document.
     *
     * @param document the document's id
     * @return the folder's id
     */
    @NotNull
    private String folderOf(@NotNull final String document) {
        return ok(this.owner.send("GET", this.project + "/documents/" + document, null)).get("summary")
                .get("folder").stringValue();
    }

    /**
     * Creates a document.
     *
     * @param module the module
     * @param type   the type
     * @param name   the name
     * @param folder the folder, or {@code null}
     * @param fields the fields to change; those of an object are changed one by one
     * @return its id
     */
    @NotNull
    private String create(@NotNull final String module, @NotNull final String type, @NotNull final String name,
                          @Nullable final String folder, @NotNull final JsonNode fields) {
        final Map<String, Object> wanted = new HashMap<>(Map.of("module", module, "type", type, "name", name));
        if (folder != null) {
            wanted.put("folder", folder);
        }
        final String id = ok(this.owner.send("POST", this.project + "/documents", HttpTestClient.json(wanted)))
                .get("summary").get("id").stringValue();
        final String path = this.project + "/documents/" + id;
        final JsonNode read = ok(this.owner.send("GET", path, null));
        final ObjectNode content = (ObjectNode) read.get("content").deepCopy();
        fields.properties().forEach(field -> {
            if (content.get(field.getKey()) instanceof final ObjectNode before
                    && field.getValue() instanceof final ObjectNode after) {
                before.setAll(after);
            } else {
                content.set(field.getKey(), field.getValue());
            }
        });
        ok(this.owner.send("PUT", path + "/content", HttpTestClient.json(Map.of("content", content, "dataVersion",
                read.get("summary").get("dataVersion").intValue(), "version",
                read.get("summary").get("version").longValue()))));
        return id;
    }

    /**
     * Requires an answer to be a good one.
     *
     * @param answer the answer
     * @return its body
     */
    @NotNull
    private static JsonNode ok(@NotNull final HttpTestClient.Answer answer) {
        assertThat(answer.status()).as(answer.body()).isBetween(200, 299);
        return answer.tree();
    }
}
