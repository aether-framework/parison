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
package de.splatgames.parison.server.content.archive.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.document.following.OwedFollowing;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.problem.service.ProblemChecks;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the Cutscenes module on a real server: a scene is kept as it was stored, what it uses is found, every import
 * gets a scene of its own, and a text belongs to its line whatever happens to the line and its scene.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class CutsceneModuleApiTest {

    /**
     * Reads and writes JSON.
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    /**
     * Numbers the projects, so their names differ.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * A condition that a flag is set, with the place of the world document and of the flag.
     */
    private static final String WHEN = """
            {"term": "core.world/flag", "subject": "here", "params":
              {"flag": {"world": {"document": "${world}"}, "flag": "${flag}"}}}""";

    /**
     * The module jars the server loads: every built one and the Glazz2D engine module, whose scene format reads the
     * texts of a scene too.
     */
    private static final Path MODULES = modulesDirectory();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Tells when the rows of every scene have followed.
     */
    @Autowired
    private OwedFollowing owed;

    /**
     * Tells when the checks have run.
     */
    @Autowired
    private ProblemChecks checks;

    /**
     * The owner of the projects.
     */
    private HttpTestClient http;

    /**
     * The path of the project.
     */
    private String project;

    /**
     * The id of the world document, which declares the flag.
     */
    private String world;

    /**
     * The id of the flag.
     */
    private String flag;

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
     * Copies the built module jars and the Glazz2D engine module into one directory of this test JVM.
     *
     * @return the directory
     */
    @NotNull
    private static Path modulesDirectory() {
        final Path built = Path.of(Objects.requireNonNull(System.getProperty("parison.test.modules"),
                "the build sets parison.test.modules"));
        final Path engine = Path.of(Objects.requireNonNull(System.getProperty("parison.test.engine.modules"),
                "the build sets parison.test.engine.modules"));
        final Path directory = Path.of("target", "cutscene-modules-" + System.getProperty("parison.test.fork", "0"));
        try (Stream<Path> jars = Files.list(built)) {
            Files.createDirectories(directory);
            for (final Path jar : jars.filter(file -> file.toString().endsWith(".jar")).toList()) {
                Files.copy(jar, directory.resolve(jar.getFileName()), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.copy(engine.resolve("parison-module-glazz2d.jar"), directory.resolve("parison-module-glazz2d.jar"),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return directory;
    }

    /**
     * Creates a project with a world that has a flag.
     */
    @BeforeEach
    void createProject() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
        this.project = this.http.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Harbor " + RUN.incrementAndGet()))).location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc",
                "core.cutscene")) {
            ok(this.http.send("PUT", this.project + "/modules/" + module, null));
        }
        this.flag = StableIds.next();
        this.world = this.create("core.world", "world", "Rules", """
                {"flags": [{"id": "${flag}", "key": "storm", "description": "", "start": false}]}""");
    }

    @Test
    @DisplayName("a new scene is empty, and one with steps nobody knows or can read is read back as it was stored")
    void createsAndStores() {
        final String fresh = this.create("core.cutscene", "scene", "Nothing yet", "{}");
        assertThat(this.content(this.project, fresh).path("steps")).isEmpty();

        final String text = """
                {"key": "welcome", "shader": {"fog": 3},
                 "cast": [{"id": "you", "who": {"player": true}}, {"id": "ghost", "who": {"cloud": 7}}],
                 "steps": [
                   {"id": "a", "note": "Softly", "step": {"$payload": "core.cutscene:wait", "version": 1,
                     "data": {"millis": 500}}},
                   {"id": "b", "mood": "grim", "step": {"$payload": "acme.fireworks:rockets", "version": 4,
                     "data": {"count": 12, "colors": ["red", null]}}},
                   {"id": "c", "in": {"step": "b", "outcome": "lit"}, "step": {"$payload": "core.cutscene:line",
                     "version": 99, "data": {"choir": true}}},
                   {"id": "d", "step": {"$payload": "core.cutscene:wait", "version": 1, "data": "torn"}},
                   {"id": "e", "step": 5}]}""";
        final String scene = this.create("core.cutscene", "scene", "Arrival", text);

        final JsonNode sent = MAPPER.readTree(text);
        final JsonNode stored = this.content(this.project, scene);
        sent.properties().forEach(field -> assertThat(stored.get(field.getKey())).as(field.getKey())
                .isEqualTo(field.getValue()));
    }

    @Test
    @DisplayName("a flag is found in the start of a scene, in a branch, in an answer and in both kinds of effects")
    void findsFlags() {
        final String effects = """
                [{"set": "flag", "flag": {"world": {"document": "${world}"}, "flag": "${flag}"}, "value": true}]""";
        final List<String> users = List.of(
                this.create("core.cutscene", "scene", "Starts under a condition", """
                        {"trigger": {"kind": "arrive", "when": ${when}}}"""),
                this.create("core.cutscene", "scene", "Branch", step("if", """
                        {"when": ${when}}""")),
                this.create("core.cutscene", "scene", "Answer under a condition", step("choice", """
                        {"answers": [{"id": "b", "when": ${when}}]}""")),
                this.create("core.cutscene", "scene", "Answer with an effect", step("choice",
                        "{\"answers\": [{\"id\": \"b\", \"effects\": " + effects + "}]}")),
                this.create("core.cutscene", "scene", "Change", step("change", "{\"effects\": " + effects + "}")));
        this.create("core.cutscene", "scene", "Uses nothing", step("end", "{}"));

        final HttpTestClient.Answer uses = this.http.send("GET", this.project
                + "/references/uses?kind=core.world/flag&target=" + this.world + "%23" + this.flag, null);

        ok(uses);
        final List<String> found = new ArrayList<>();
        uses.tree().get("documents").forEach(document -> found.add(document.get("id").stringValue()));
        assertThat(found).containsExactlyInAnyOrderElementsOf(users);
    }

    @Test
    @DisplayName("two imports of one archive each get a scene and lines that belong to their own project")
    void importsTwice() {
        final String mira = this.create("core.npc", "character", "Mira", "{}");
        final String harbor = this.create("core.map", "map", "Harbor", "{}");
        final String before = this.create("core.cutscene", "scene", "The storm", "{}");
        final String scene = this.create("core.cutscene", "scene", "After the storm", """
                {"key": "after_storm", "map": {"document": "${harbor}"},
                 "trigger": {"kind": "after", "scene": {"document": "${before}"}, "when": ${when}},
                 "cast": [{"id": "mira", "who": {"character": {"document": "${mira}"}}}],
                 "steps": [
                   {"id": "walk", "step": {"$payload": "core.cutscene:walk", "version": 1, "data": {"who": "mira",
                     "to": {"at": "cell", "map": {"document": "${harbor}"}, "x": 5, "y": 5}}}},
                   {"id": "hello", "step": {"$payload": "core.cutscene:line", "version": 1,
                     "data": {"speaker": "mira"}}}]}""".replace("${mira}", mira).replace("${harbor}", harbor)
                .replace("${before}", before));
        this.type(this.project, scene, "step.hello.text", "It is over.", "", null);
        final String references = this.http.send("GET", this.project + "/documents/" + scene + "/references", null)
                .body();
        assertThat(references).contains(mira, harbor, before, this.world);
        final String original = this.content(this.project, scene).toString();
        final HttpTestClient.Download archive = this.http.download("POST", this.project + "/export", null);
        assertThat(archive.status()).isEqualTo(200);

        for (int run = 0; run < 2; run++) {
            final HttpTestClient.Answer imported = this.http.upload("/api/v1/projects/import?name=Copy"
                    + RUN.incrementAndGet(), "application/zip", archive.body());
            ok(imported);
            final String copy = imported.location();
            final String copied = this.find(copy, "core.cutscene", "After the storm");
            assertThat(copied).isNotEqualTo(scene);
            // Only the documents have new ids; the steps, the flag and everything else stay what they were.
            assertThat(this.content(copy, copied)).hasToString(original
                    .replace(mira, this.find(copy, "core.npc", "Mira"))
                    .replace(harbor, this.find(copy, "core.map", "Harbor"))
                    .replace(before, this.find(copy, "core.cutscene", "The storm"))
                    .replace(this.world, this.find(copy, "core.world", "Rules")));
            assertThat(this.active(copy, copied)).isEqualTo(Map.of("step.hello.text", "It is over."));

            this.type(copy, copied, "step.hello.text", "Not yet.", "It is over.", null);
            assertThat(this.active(copy, copied)).isEqualTo(Map.of("step.hello.text", "Not yet."));
            assertThat(this.active(this.project, scene)).isEqualTo(Map.of("step.hello.text", "It is over."));
        }
        assertThat(this.content(this.project, scene)).hasToString(original);
    }

    /**
     * A new scene has no key, so its texts are stored under its name, which Translation may change to keep keys
     * unique and never follows when the scene is renamed. Both exports find the words by the scene they belong to,
     * before and after a rename.
     */
    @Test
    @DisplayName("the open and the Glazz2D export write the words typed into a line, also after the scene is renamed")
    void exportsTheWordsOfANewScene() {
        ok(this.http.send("PUT", this.project + "/modules/core.glazz2d", null));
        final String scene = this.create("core.cutscene", "scene", "New scene", """
                {"cast": [{"id": "you", "who": {"player": true}}],
                 "steps": [{"id": "a", "step": {"$payload": "core.cutscene:line", "version": 1,
                   "data": {"speaker": "you"}}}]}""");
        this.type(this.project, scene, "step.a.text", "The tide is turning.", "", null);

        assertThat(this.exported(scene, "parison-scene")).contains("The tide is turning.");
        // Glazz2D needs the key the editor gives a scene with its first step.
        this.store(scene, Map.of("key", JsonNodeFactory.instance.stringNode("new_scene")));
        assertThat(this.exported(scene, "glazz2d")).contains("The tide is turning.");

        final long version = this.http.send("GET", this.project + "/documents/" + scene, null).tree().get("summary")
                .get("version").longValue();
        ok(this.http.send("PATCH", this.project + "/documents/" + scene, HttpTestClient.json(Map.of("name",
                "はじまり", "version", version))));
        assertThat(this.exported(scene, "parison-scene")).contains("The tide is turning.");
        assertThat(this.exported(scene, "glazz2d")).contains("The tide is turning.");
    }

    /**
     * A scene's cast names characters of the Characters module, whose documents a check of the Cutscenes module
     * reads only through that module's service.
     */
    @Test
    @DisplayName("characters in a scene's cast are no deleted characters, and only a trashed one is reported")
    void castCharactersAreKnown() {
        final String map = this.create("core.map", "map", "Town", "{}");
        final String home = """
                {"values": {"homes": [{"id": "%s", "when": {"all": []},
                  "at": {"map": {"document": "%s"}, "object": "%s"}}]}}""";
        final String lotte = this.create("core.npc", "character", "Lotte",
                home.formatted(StableIds.next(), map, StableIds.next()));
        final String bruno = this.create("core.npc", "character", "Bruno",
                home.formatted(StableIds.next(), map, StableIds.next()));
        final String scene = this.create("core.cutscene", "scene", "Market", """
                {"cast": [{"id": "lotte", "who": {"character": {"document": "%s"}}, "from": {"schedule": true}},
                          {"id": "bruno", "who": {"character": {"document": "%s"}},
                           "from": {"at": "cell", "map": {"document": "%s"}, "x": 3, "y": 4}}]}"""
                .formatted(lotte, bruno, map));

        assertThat(this.gone(scene)).as("the characters exist").isEmpty();

        final String path = this.project + "/documents/" + bruno;
        final long version = this.http.send("GET", path, null).tree().get("summary").get("version").longValue();
        ok(this.http.send("DELETE", path + "?version=" + version, null));
        assertThat(this.gone(scene)).as("only the trashed character is gone").containsExactly("/cast/{bruno}");
    }

    /**
     * Exports a scene through the module's action and joins the files it wrote.
     *
     * @param scene  the scene's id
     * @param format the format's name
     * @return the paths and contents of the files, one after the other
     */
    @NotNull
    private String exported(@NotNull final String scene, @NotNull final String format) {
        final HttpTestClient.Answer answer = this.http.send("POST", this.project
                + "/modules/core.cutscene/actions/export", HttpTestClient.json(Map.of("version", 1, "input",
                Map.of("scene", scene, "format", format))));
        ok(answer);
        final JsonNode output = answer.tree().findValue("files");
        assertThat(output).as(answer.body()).isNotNull();
        assertThat(output.isEmpty()).as(answer.body()).isFalse();
        final StringBuilder files = new StringBuilder();
        output.forEach(file -> files.append(file.path("path").asString("")).append('\n')
                .append(file.path("content").asString("")).append('\n'));
        return files.toString();
    }

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13, 21);
    }

    /**
     * Types, deletes, puts back, moves and pastes the lines of a scene at random, and takes the scene to the trash and
     * back, and compares the texts in the game with those that were typed after each of it.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @MethodSource("seeds")
    @DisplayName("a text belongs to its line whatever is done to the line and its scene")
    void textsStayWithTheirLines(final long seed) {
        final ChaosRun run = new ChaosRun("the life of the lines of a scene", seed);
        final String scene = this.create("core.cutscene", "scene", "Quay", "{\"key\": \"quay\"}");
        final List<ObjectNode> steps = new ArrayList<>(List.of(said("s0"), asked("s1"), said("s2")));
        final List<ObjectNode> deleted = new ArrayList<>();
        final Map<String, String> typed = new TreeMap<>();
        final Map<String, JsonNode> places = new TreeMap<>();
        this.save(scene, steps);
        for (int round = 1; round <= 25; round++) {
            final int action = run.below(6);
            if (steps.isEmpty() || (action == 0 && !deleted.isEmpty())) {
                final ObjectNode back = deleted.remove(run.below(deleted.size()));
                run.step("put back " + back.get("id"));
                steps.add(run.below(steps.size() + 1), back);
                this.save(scene, steps);
            } else if (action == 1) {
                final ObjectNode gone = steps.remove(run.below(steps.size()));
                run.step("delete " + gone.get("id"));
                deleted.add(gone);
                this.save(scene, steps);
            } else if (action == 2) {
                run.step("move a step");
                steps.add(run.below(steps.size()), steps.remove(run.below(steps.size())));
                this.save(scene, steps);
            } else if (action == 3) {
                run.step("trash and undo");
                this.trashAndUndo(run, scene);
            } else {
                final ObjectNode step = run.pick(steps);
                final String slot = run.pick(slots(step));
                if (action == 4 && typed.containsKey(slot)) {
                    final ObjectNode pasted = said("s" + (steps.size() + deleted.size()));
                    final String copy = slots(pasted).getFirst();
                    run.step("paste " + slot + " as " + copy);
                    steps.add(pasted);
                    this.save(scene, steps);
                    places.put(copy, this.type(this.project, scene, copy, typed.get(slot), "", places.get(slot)));
                    typed.put(copy, typed.get(slot));
                } else {
                    run.step("type into " + slot);
                    final String text = slot + " in round " + round;
                    places.put(slot, this.type(this.project, scene, slot, text, typed.getOrDefault(slot, ""), null));
                    typed.put(slot, text);
                }
            }
            this.check(run, scene, steps, typed);
        }
        steps.addAll(deleted);
        this.save(scene, steps);
        this.check(run, scene, steps, typed);
        run.require(this.active(this.project, scene).equals(typed), () -> "With every step back, every text is back");
    }

    /**
     * Takes a scene to the trash, where none of its texts are in the game, and undoes it.
     *
     * @param run   the run
     * @param scene the scene's id
     */
    private void trashAndUndo(@NotNull final ChaosRun run, @NotNull final String scene) {
        final String path = this.project + "/documents/" + scene;
        final long version = this.http.send("GET", path, null).tree().get("summary").get("version").longValue();
        final HttpTestClient.Answer trashed = this.http.send("DELETE", path + "?version=" + version, null);
        ok(trashed);
        run.require(this.active(this.project, scene).isEmpty(), () -> "No text of a scene in the trash is in the game");
        ok(this.http.send("POST", this.project + "/entries/deletions/" + trashed.tree().get("deletion").stringValue()
                + "/undo", null));
    }

    /**
     * Requires the texts in the game to be exactly those typed into the steps the scene has.
     *
     * @param run   the run
     * @param scene the scene's id
     * @param steps the scene's steps
     * @param typed every text ever typed, by its name
     */
    private void check(@NotNull final ChaosRun run, @NotNull final String scene,
                       @NotNull final List<ObjectNode> steps, @NotNull final Map<String, String> typed) {
        final Map<String, String> wanted = new TreeMap<>(typed);
        wanted.keySet().retainAll(steps.stream().flatMap(step -> slots(step).stream()).toList());
        final Map<String, String> active = this.active(this.project, scene);
        run.require(active.equals(wanted), () -> "In the game are " + active + ", typed were " + wanted);
    }

    /**
     * Builds a step that says something.
     *
     * @param id the step's id
     * @return the step
     */
    @NotNull
    private static ObjectNode said(@NotNull final String id) {
        return MAPPER.readTree(step("line", "{}")).get("steps").get(0).asObject().put("id", id);
    }

    /**
     * Builds a step that lets the player answer yes or no.
     *
     * @param id the step's id
     * @return the step
     */
    @NotNull
    private static ObjectNode asked(@NotNull final String id) {
        return MAPPER.readTree(step("choice", "{\"answers\": [{\"id\": \"yes\"}, {\"id\": \"no\"}]}")).get("steps")
                .get(0).asObject().put("id", id);
    }

    /**
     * Names the texts of a step of {@link #said(String)} or {@link #asked(String)}.
     *
     * @param step the step
     * @return the names
     */
    @NotNull
    private static List<String> slots(@NotNull final ObjectNode step) {
        final String start = "step." + step.get("id").stringValue() + ".";
        return step.get("step").get("data").has("answers") ? List.of(start + "answer.yes", start + "answer.no")
                : List.of(start + "text");
    }

    /**
     * Writes the fields of a scene with one step.
     *
     * @param kind the step's kind in this module
     * @param data the step's data
     * @return the fields
     */
    @NotNull
    private static String step(@NotNull final String kind, @NotNull final String data) {
        return "{\"steps\": [{\"id\": \"a\", \"step\": {\"$payload\": \"core.cutscene:" + kind
                + "\", \"version\": 1, \"data\": " + data + "}}]}";
    }

    /**
     * Saves the steps of a scene.
     *
     * @param scene the scene's id
     * @param steps its steps from now on
     */
    private void save(@NotNull final String scene, @NotNull final List<ObjectNode> steps) {
        this.store(scene, Map.of("steps", MAPPER.createArrayNode().addAll(steps)));
    }

    /**
     * Types a text of a scene.
     *
     * @param project the project's path
     * @param scene   the scene's id
     * @param name    the text's name
     * @param text    the text
     * @param shown   the text that was there before
     * @param copied  where the text it was pasted from is kept, or {@code null} if it was typed
     * @return where the text is kept
     */
    @NotNull
    private JsonNode type(@NotNull final String project, @NotNull final String scene, @NotNull final String name,
                          @NotNull final String text, @NotNull final String shown, @Nullable final JsonNode copied) {
        final ObjectNode typed = MAPPER.createObjectNode().put("name", name).put("text", text).put("shown", shown);
        if (copied != null) {
            typed.set("copied", copied);
        }
        final HttpTestClient.Answer written = this.http.send("POST", project
                + "/modules/core.cutscene/actions/write_texts", HttpTestClient.json(Map.of("version", 1, "input",
                Map.of("scene", scene, "texts", List.of(typed)))));
        ok(written);
        return written.tree().findValue("string");
    }

    /**
     * Reads the texts of a scene that are in the game: those of its rows that are not set aside.
     *
     * @param project the project's path
     * @param scene   the scene's id
     * @return the texts by their names
     */
    @NotNull
    private Map<String, String> active(@NotNull final String project, @NotNull final String scene) {
        try {
            assertThat(this.owed.awaitIdle(Patience.of(Duration.ofSeconds(60))))
                    .as("the background work ended").isTrue();
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(interrupted);
        }
        final Map<String, String> active = new TreeMap<>();
        for (final JsonNode document : this.http.send("GET", project + "/documents", null).tree()) {
            if ("core.translation".equals(document.path("module").stringValue())) {
                final JsonNode table = this.content(project, document.path("id").stringValue());
                final String locale = table.path("sourceLocale").stringValue();
                for (final JsonNode entry : table.path("entries")) {
                    final JsonNode owner = entry.path("owner");
                    if (scene.equals(owner.path("document").asString("")) && owner.path("aside").isEmpty()) {
                        assertThat(active.put(owner.path("slot").stringValue(), entry.path("texts").path(locale)
                                .path("text").asString(""))).as("one row for each text").isNull();
                    }
                }
            }
        }
        return active;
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
     * Creates a document and stores fields in it.
     *
     * @param module the module
     * @param type   the type
     * @param name   the name
     * @param fields the top fields to set, as {@link #fill(String)} reads them
     * @return the document's id
     */
    @NotNull
    private String create(@NotNull final String module, @NotNull final String type, @NotNull final String name,
                          @NotNull final String fields) {
        final HttpTestClient.Answer created = this.http.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", module, "type", type, "name", name)));
        ok(created);
        final String id = created.location().substring(created.location().lastIndexOf('/') + 1);
        final Map<String, JsonNode> values = new TreeMap<>();
        MAPPER.readTree(this.fill(fields)).properties().forEach(field -> values.put(field.getKey(), field.getValue()));
        this.store(id, values);
        return id;
    }

    /**
     * Stores fields in a document.
     *
     * @param id     the document's id
     * @param fields the top fields to set
     */
    private void store(@NotNull final String id, @NotNull final Map<String, ? extends JsonNode> fields) {
        final String path = this.project + "/documents/" + id;
        final JsonNode read = this.http.send("GET", path, null).tree();
        final ObjectNode content = (ObjectNode) read.get("content").deepCopy();
        fields.forEach(content::set);
        ok(this.http.send("PUT", path + "/content", HttpTestClient.json(Map.of("content", content, "dataVersion",
                read.get("summary").get("dataVersion").intValue(), "version",
                read.get("summary").get("version").longValue()))));
    }

    /**
     * Returns where a scene's check reports a deleted character, once the checks have settled.
     *
     * @param scene the scene's id
     * @return the paths of the findings
     */
    @NotNull
    private List<String> gone(@NotNull final String scene) {
        for (int attempt = 0; attempt < 10; attempt++) {
            try {
                assertThat(this.checks.awaitIdle(Patience.of(Duration.ofSeconds(20))))
                        .as("the checks settle in time").isTrue();
            } catch (final InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                throw new AssertionError("Interrupted while waiting for the checks", interrupted);
            }
            final HttpTestClient.Answer answer = this.http.send("GET", this.project + "/documents/" + scene
                    + "/problems", null);
            ok(answer);
            if (!answer.tree().path("checking").booleanValue()) {
                return answer.tree().path("problems").valueStream()
                        .filter(problem -> "character-gone".equals(problem.path("code").asString()))
                        .map(problem -> problem.path("path").asString()).toList();
            }
        }
        throw new AssertionError("The problems of " + scene + " never settled");
    }

    /**
     * Reads the content of a document.
     *
     * @param project the project's path
     * @param id      the document's id
     * @return the content
     */
    @NotNull
    private JsonNode content(@NotNull final String project, @NotNull final String id) {
        return this.http.send("GET", project + "/documents/" + id, null).tree().get("content");
    }

    /**
     * Finds a document of a project by its name.
     *
     * @param project the project's path
     * @param module  the module
     * @param name    the name
     * @return its id
     */
    @NotNull
    private String find(@NotNull final String project, @NotNull final String module, @NotNull final String name) {
        for (final JsonNode document : this.http.send("GET", project + "/documents", null).tree()) {
            if (module.equals(document.path("module").stringValue())
                    && name.equals(document.path("name").stringValue())) {
                return document.path("id").stringValue();
            }
        }
        throw new AssertionError("no " + name + " of " + module);
    }

    /**
     * Asserts that a request was answered with success.
     *
     * @param answer the answer
     */
    private static void ok(@NotNull final HttpTestClient.Answer answer) {
        assertThat(answer.status()).as(answer.body()).isBetween(200, 299);
    }
}
