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

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore;
import de.splatgames.parison.server.content.problem.service.ProblemChecks;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Plays dialogs on a real server, as the browser does, as their owner and as somebody who does not see all of the
 * project, and reads the problems the server finds in them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class DialogPlayActionTest {

    /**
     * Reads and writes JSON.
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    /**
     * A condition that the flag is set.
     */
    private static final String WHEN = """
            {"term": "core.world/flag", "subject": "here", "params":
              {"flag": {"world": {"document": "${world}"}, "flag": "${flag}"}}}""";

    /**
     * Two answers, one only after the storm; the first one starts the storm and leads back to the question.
     */
    private static final String TALK = """
            {"cast": [{"id": "voice", "who": {"extra": "A voice"}}],
             "nodes": [{"id": "hello", "kind": "line", "line": {"speaker": "voice"}},
               {"id": "ask", "kind": "choice", "choice": {"answers": [
                 {"id": "pray", "once": true, "effects": [{"set": "flag",
                   "flag": {"world": {"document": "${world}"}, "flag": "${flag}"}, "value": true}]},
                 {"id": "leave", "when": ${when}}]}},
               {"id": "back", "in": {"node": "ask", "outcome": "pray"}, "kind": "jump", "target": "ask"},
               {"id": "bye", "kind": "end"}]}""";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The checks of the server, to wait for.
     */
    @Autowired
    private ProblemChecks checks;

    /**
     * The stored problems and runs.
     */
    @Autowired
    private ProblemStore store;

    /**
     * The owner of the project, who is no administrator.
     */
    private HttpTestClient owner;

    /**
     * An editor who may not see the secret folder.
     */
    private HttpTestClient emil;

    /**
     * The path of the project.
     */
    private String project;

    /**
     * The id of the folder only the owner sees.
     */
    private String secret;

    /**
     * The id of the flag.
     */
    private String flag;

    /**
     * The id of the document that declares the flag.
     */
    private String world;

    /**
     * Creates a project with a flag and with a folder for the owner alone.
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
                "core.cutscene", "core.dialog")) {
            ok(this.owner.send("PUT", this.project + "/modules/" + module, null));
        }
        ok(this.owner.send("PUT", this.project + "/members/emil" + run, HttpTestClient.json(Map.of("role",
                "EDITOR"))));
        this.secret = ok(this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", "Secret")))).get("id").stringValue();
        final String access = this.project + "/folders/" + this.secret + "/access";
        ok(this.owner.send("PUT", access, HttpTestClient.json(Map.of("view", Map.of("restricted", true, "people",
                List.of("olga" + run)), "version", ok(this.owner.send("GET", access, null)).get("folder")
                .get("version").longValue()))));
        this.flag = StableIds.next();
        this.world = this.create("core.world", "world", "Rules", null, """
                {"flags": [{"id": "${flag}", "key": "storm", "description": "", "start": false}]}""");
    }

    @Test
    @DisplayName("a dialog is played pick by pick, stored as well as from the screen, with what is true afterwards")
    void playsPickByPick() {
        final String dialog = this.create("core.dialog", "dialog", "At the altar", null, TALK);

        final JsonNode start = this.play(this.owner, Map.of("dialog", dialog, "picks", List.of()));
        assertThat(start.at("/stop/why").stringValue()).isEqualTo("choice");
        assertThat(states(start)).containsExactly("pray offered", "leave not-now");
        assertThat(start.get("changed")).isEmpty();

        final Map<String, String> pray = Map.of("node", "ask", "outcome", "pray");
        final JsonNode prayed = this.play(this.owner, Map.of("dialog", dialog, "picks", List.of(pray)));
        assertThat(states(prayed)).containsExactly("pray taken", "leave offered");
        assertThat(prayed.at("/now/flag:" + this.flag).toString()).contains("1");
        assertThat(prayed.get("changed").toString()).isEqualTo("[\"flag:" + this.flag + "\"]");
        assertThat(prayed.get("of")).isEqualTo(start.get("of"));

        final JsonNode left = this.play(this.emil, Map.of("content", MAPPER.readTree(this.fill(TALK)), "picks",
                List.of(pray, Map.of("node", "ask", "outcome", "leave"))));
        assertThat(left.at("/stop/why").stringValue()).isEqualTo("end");
        assertThat(left.get("steps").valueStream().map(step -> step.get("node").stringValue()))
                .containsExactly("hello", "ask", "back", "ask", "bye");
        assertThat(left.get("sure").booleanValue()).isTrue();
    }

    @Test
    @DisplayName("a dialog that does not exist, or that the person may not see, is refused with the same words")
    void hiddenIsLikeMissing() {
        final String hidden = this.create("core.dialog", "dialog", "Drowned", this.secret, TALK);

        for (final String action : List.of("play", "ways")) {
            final HttpTestClient.Answer unseen = this.ask(this.emil, action, question(action, hidden));
            final HttpTestClient.Answer gone = this.ask(this.emil, action, question(action,
                    UUID.randomUUID().toString()));

            assertThat(unseen.status()).isEqualTo(gone.status()).isBetween(400, 499);
            assertThat(unseen.detail()).isEqualTo(gone.detail()).isEqualTo(
                    "There is no such dialog outside the trash");
            assertThat(this.ask(this.owner, action, question(action, hidden)).status()).isEqualTo(200);
        }
    }

    @Test
    @DisplayName("what is assumed about a document comes back only to somebody who may see that document")
    void hidesWhatIsAssumed() {
        final String hidden = this.create("core.npc", "character", "The drowned", this.secret, "{}");
        final Map<String, Object> question = Map.of("content", MAPPER.readTree(this.fill(TALK)), "picks", List.of(),
                "world", Map.of("facts", List.of(Map.of("fact", Map.of("kind", "toy.quest:stage", "subject", hidden,
                        "count", true), "value", Map.of("integer", 3)))));

        assertThat(this.play(this.owner, question).toString()).contains(hidden);
        assertThat(this.play(this.emil, question).toString()).doesNotContain(hidden);
    }

    @Test
    @DisplayName("a dialog of more than 2,000 nodes is refused with one sentence, sent as well as stored")
    void refusesWhatIsTooLarge() {
        final ObjectNode large = MAPPER.createObjectNode();
        final ArrayNode nodes = large.putArray("nodes");
        for (int node = 0; node <= 2_000; node++) {
            nodes.addObject().put("id", "n" + node).put("kind", "end");
        }
        final String stored = this.create("core.dialog", "dialog", "Endless", null, large.toString());

        for (final String action : List.of("play", "ways")) {
            final Map<String, Object> sent = new HashMap<>(question(action, stored));
            sent.remove("dialog");
            sent.put("content", large);
            for (final Map<String, Object> input : List.of(question(action, stored), sent)) {
                final HttpTestClient.Answer refused = this.ask(this.owner, action, input);
                assertThat(refused.status()).isBetween(400, 499);
                assertThat(refused.detail()).startsWith("This dialog has 2,001 nodes. Up to 2,000 ");
            }
        }
        assertThat(this.problems(stored)).containsExactly("too-many-nodes /nodes");
    }

    @Test
    @DisplayName("a dialog's check runs again when the flag it reads through the world module goes and comes back")
    void followsWhatItReadThroughAnotherModule() {
        final String dialog = this.create("core.dialog", "dialog", "Weather", null, """
                {"nodes": [{"id": "storm", "kind": "if", "when": ${when}}, {"id": "bye", "kind": "end"}]}""");
        assertThat(this.problems(dialog)).doesNotContain("flag-gone /nodes/{storm}");
        final ProblemStore.Run run = this.store.runs(UUID.fromString(this.project.substring(this.project
                .lastIndexOf('/') + 1))).get(new ProblemStore.RunKey("document:core.dialog/dialog", dialog));
        assertThat(run.reads()).as("the run keeps that it read the world, so a restarted server knows it too")
                .contains("core.world/world");

        this.write(this.world, "{\"flags\": []}");
        assertThat(this.problems(dialog)).as("the world no longer declares the flag")
                .contains("flag-gone /nodes/{storm}");

        this.write(this.world, """
                {"flags": [{"id": "${flag}", "key": "storm", "description": "", "start": false}]}""");
        assertThat(this.problems(dialog)).as("the flag is back").doesNotContain("flag-gone /nodes/{storm}");
    }

    @Test
    @DisplayName("a node of a module that is missing tells so, and every other node is no container of a module")
    void tellsWays() {
        final JsonNode ways = ok(this.ask(this.owner, "ways", Map.of("content", MAPPER.readTree("""
                {"nodes": [{"id": "hello", "kind": "line"}, {"id": "dice", "kind": "contributed",
                  "payload": {"$payload": "toy.dice:roll", "version": 1, "data": {"sides": 6}}}]}""")))).get("output");

        assertThat(ways.toString()).isEqualTo("{\"nodes\":{\"dice\":{\"state\":\"module-off\",\"ways\":[]}}}");
    }

    @Test
    @DisplayName("a scene, a character and a flag that are gone are told where they are used, a sound dialog has none")
    void tellsWhatIsGone() {
        final String gone = UUID.randomUUID().toString();
        final String broken = this.create("core.dialog", "dialog", "Loose ends", null, """
                {"cast": [{"id": "mira", "who": {"character": {"document": "${gone}"}}}],
                 "nodes": [{"id": "scene", "kind": "call", "waits": true, "scene": {"document": "${gone}"}},
                   {"id": "storm", "kind": "if", "when": ${when}}]}""".replace("${when}", WHEN.replace("${flag}",
                StableIds.next())).replace("${gone}", gone));
        final String fine = this.create("core.dialog", "dialog", "Fine", null, """
                {"nodes": [{"id": "bye", "kind": "end"}]}""");

        // A character is referred to as a character and as the document it is, so Parison finds it at two places.
        assertThat(this.problems(broken)).containsExactlyInAnyOrder("missing-target /cast/0/who",
                "missing-target /cast/0/who/character", "missing-target /nodes/0/scene",
                "flag-gone /nodes/{storm}");
        assertThat(this.problems(fine)).isEmpty();
    }

    /**
     * Returns the problems of a document once the checks have settled.
     *
     * @param document the document's id
     * @return the code of each of its problems with its place
     */
    @NotNull
    private List<String> problems(@NotNull final String document) {
        for (int attempt = 0; attempt < 10; attempt++) {
            try {
                assertThat(this.checks.awaitIdle(Patience.of(Duration.ofSeconds(20))))
                        .as("the checks settle in time").isTrue();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for the checks", interrupted);
            }
            final JsonNode listing = ok(this.owner.send("GET", this.project + "/documents/" + document + "/problems",
                    null));
            if (!listing.path("checking").booleanValue()) {
                return listing.get("problems").valueStream().map(problem -> problem.get("code").stringValue() + " "
                        + problem.path("path").stringValue("")).toList();
            }
        }
        throw new AssertionError("The problems of " + document + " never settled");
    }

    /**
     * Returns the options where a play stands still.
     *
     * @param played the answer
     * @return each with its state
     */
    @NotNull
    private static List<String> states(@NotNull final JsonNode played) {
        final List<String> states = new ArrayList<>();
        played.at("/stop/options").forEach(option -> states.add(option.get("outcome").stringValue() + " "
                + option.get("state").stringValue()));
        return states;
    }

    /**
     * Returns the smallest question about a stored dialog.
     *
     * @param action the action
     * @param dialog the dialog's id
     * @return the input
     */
    @NotNull
    private static Map<String, Object> question(@NotNull final String action, @NotNull final String dialog) {
        return "play".equals(action) ? Map.of("dialog", dialog, "picks", List.of()) : Map.of("dialog", dialog);
    }

    /**
     * Asks an action of the module.
     *
     * @param person who asks
     * @param action the action
     * @param input  the question
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer ask(@NotNull final HttpTestClient person, @NotNull final String action,
                                      @NotNull final Map<String, ?> input) {
        return person.send("POST", this.project + "/modules/core.dialog/actions/" + action,
                HttpTestClient.json(Map.of("version", 1, "input", input)));
    }

    /**
     * Plays a dialog.
     *
     * @param person who plays
     * @param input  the question
     * @return what was played
     */
    @NotNull
    private JsonNode play(@NotNull final HttpTestClient person, @NotNull final Map<String, ?> input) {
        return ok(this.ask(person, "play", input)).get("output");
    }

    /**
     * Writes the ids of the world and its flag into a content.
     *
     * @param text the content, with {@code ${when}}, {@code ${world}} and {@code ${flag}}
     * @return the content
     */
    @NotNull
    private String fill(@NotNull final String text) {
        final String filled = text.replace("${when}", WHEN).replace("${flag}", this.flag);
        return this.world == null ? filled : filled.replace("${world}", this.world);
    }

    /**
     * Creates a document.
     *
     * @param module the module
     * @param type   the type
     * @param name   the name
     * @param folder the folder, or {@code null}
     * @param fields the top fields to set, as {@link #fill(String)} reads them
     * @return its id
     */
    @NotNull
    private String create(@NotNull final String module, @NotNull final String type, @NotNull final String name,
                          @Nullable final String folder, @NotNull final String fields) {
        final Map<String, Object> wanted = new HashMap<>(Map.of("module", module, "type", type, "name", name));
        if (folder != null) {
            wanted.put("folder", folder);
        }
        final String id = ok(this.owner.send("POST", this.project + "/documents", HttpTestClient.json(wanted)))
                .get("summary").get("id").stringValue();
        this.write(id, fields);
        return id;
    }

    /**
     * Stores fields of a document's content, keeping the others as they are.
     *
     * @param id     the document's id
     * @param fields the fields as JSON, with {@code ${when}}, {@code ${world}} and {@code ${flag}}
     */
    private void write(@NotNull final String id, @NotNull final String fields) {
        final String path = this.project + "/documents/" + id;
        final JsonNode read = ok(this.owner.send("GET", path, null));
        final ObjectNode content = (ObjectNode) read.get("content").deepCopy();
        content.setAll((ObjectNode) MAPPER.readTree(this.fill(fields)));
        ok(this.owner.send("PUT", path + "/content", HttpTestClient.json(Map.of("content", content, "dataVersion",
                read.get("summary").get("dataVersion").intValue(), "version",
                read.get("summary").get("version").longValue()))));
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
