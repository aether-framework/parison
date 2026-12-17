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

package de.splatgames.parison.cutscene.export;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.replay.RandomScenes;
import de.splatgames.parison.cutscene.step.CoreStepKinds;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.speech.TextSlot;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * The JSON Schemas that describe the open format: every export fits them, and they refuse what does not fit, so that
 * the description an engine developer reads is the format Parison writes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OpenSceneSchemaTest {

    /**
     * The kinds of steps the tests know.
     */
    private static final KnownSteps CORE = KnownSteps.of(CoreStepKinds::all);

    /**
     * The schema of the scene file.
     */
    private static final SchemaCheck SCENE = new SchemaCheck(schema(OpenSceneFormat.SCENE_SCHEMA));

    /**
     * The schema of a file of words.
     */
    private static final SchemaCheck STRINGS = new SchemaCheck(schema(OpenSceneFormat.STRINGS_SCHEMA));

    /**
     * Returns the seeds.
     *
     * @return the seeds of the gate, or all of them in the long run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 7L, 43L, 97L, 211L, 307L, 401L, 503L, 601L);
    }

    /**
     * Every stored example scene, exported with words in two languages and what a check found, fits the schemas.
     *
     * @param name the example
     */
    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"greeting", "festival", "flashback"})
    @DisplayName("the export of every example scene fits the schemas")
    void golden(@NotNull final String name) {
        final Scene scene = Exports.golden(name);
        final List<Problem> found = List.of(Problem.warning("never-plays", Place.of(DocumentRef.of("d"),
                DocumentPath.ROOT.property("steps").element(scene.steps().getFirst().id())), "never"),
                Problem.info("ways-unchecked", Place.of(DocumentRef.of("d")), "ways"));
        final FileSet files = Exports.export(scene, CORE, words(scene, new Random(1)), found).files();

        assertFits(files, name);
        assertThat(files.paths()).as("words of %s", name).contains("strings/en.json", "strings/de.json");
    }

    /**
     * Random scenes with every kind of step, holes, lost steps and missing words fit the schemas.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the export of random scenes fits the schemas")
    void random(final long seed) {
        final Random random = new Random(seed);
        final Scene scene = RandomScenes.of(random, 40, true);

        assertFits(Exports.export(scene, CORE, words(scene, random), List.of()).files(), "seed " + seed);
    }

    /**
     * The yes to a flashing is written where the schema says.
     */
    @Test
    @DisplayName("the yes to a flashing fits the schema")
    void confirmed() {
        final Scene scene = Exports.golden("festival");
        final FileSet files = new OpenSceneFormat(CORE).write(SceneExporter.of("0193b0a0-0000-7000-8000-00000000ffff",
                "Scene", CORE, Exports.names(scene, Map.of())), List.of(), Optional.of("3f2a"));

        assertFits(files, "confirmed");
        assertThat(Exports.JSON.readTree(files.text(OpenSceneFormat.SCENE_FILE)).path("flashing").path("confirmed")
                .asString()).isEqualTo("3f2a");
    }

    /**
     * The schemas refuse files that break the format, so that fitting them says something.
     */
    @Test
    @DisplayName("the schemas refuse a damaged scene file and a damaged file of words")
    void refusesDamage() {
        final JsonNode written = Exports.export(Exports.golden("festival"), CORE).scene();
        final ObjectNode noFormat = (ObjectNode) written.deepCopy();
        noFormat.remove("format");
        final ObjectNode laterVersion = (ObjectNode) written.deepCopy();
        laterVersion.put("version", "1");
        final ObjectNode stepWithoutId = (ObjectNode) written.deepCopy();
        ((ObjectNode) stepWithoutId.path("steps").get(0)).remove("id");
        final ObjectNode badChanges = (ObjectNode) written.deepCopy();
        ((ObjectNode) badChanges.path("steps").get(0)).put("changes", "some");

        assertThat(SCENE.errors(written)).isEmpty();
        assertThat(SCENE.errors(noFormat)).anyMatch(error -> error.contains("format is missing"));
        assertThat(SCENE.errors(laterVersion)).anyMatch(error -> error.startsWith("$.version"));
        assertThat(SCENE.errors(stepWithoutId)).anyMatch(error -> error.contains("id is missing"));
        assertThat(SCENE.errors(badChanges)).anyMatch(error -> error.startsWith("$.steps[0].changes"));
        assertThat(STRINGS.errors(Exports.JSON.readTree("{\"a.b\": 3}"))).isNotEmpty();
        assertThat(STRINGS.errors(Exports.JSON.readTree("{\"a.b\": \"Hello\"}"))).isEmpty();
    }

    /**
     * The description page names every field of the scene file and of a step, so that the page and the schema do not
     * drift apart.
     *
     * @throws IOException if the page cannot be read
     */
    @Test
    @DisplayName("the description page names every field of the schema")
    void pageNamesEveryField() throws IOException {
        final String page = Files.readString(Path.of("../../docs/module-ui/cutscene-format.md"));
        final JsonNode schema = schema(OpenSceneFormat.SCENE_SCHEMA);
        final List<JsonNode> described = List.of(schema, schema.path("$defs").path("step"),
                schema.path("$defs").path("outcome"), schema.path("$defs").path("problem"));

        for (final JsonNode part : described) {
            part.path("properties").propertyNames().forEach(field -> assertThat(page).as("field %s", field)
                    .contains("`" + field + "`"));
        }
        assertThat(page).contains(OpenSceneFormat.SCENE_SCHEMA, OpenSceneFormat.STRINGS_SCHEMA);
    }

    /**
     * Checks the files of an export against the schemas.
     *
     * @param files the files
     * @param what  what they are, for the message
     */
    private static void assertFits(@NotNull final FileSet files, @NotNull final String what) {
        assertThat(SCENE.errors(Exports.JSON.readTree(files.text(OpenSceneFormat.SCENE_FILE))))
                .as("scene file of %s", what).isEmpty();
        for (final String path : files.paths()) {
            if (path.startsWith("strings/")) {
                assertThat(path).as("file of words of %s", what).matches("strings/[A-Za-z0-9-]+\\.json");
                assertThat(STRINGS.errors(Exports.JSON.readTree(files.text(path)))).as("%s of %s", path, what)
                        .isEmpty();
            } else {
                assertThat(path).as("file of %s", what).isEqualTo(OpenSceneFormat.SCENE_FILE);
            }
        }
    }

    /**
     * Gives some texts of a scene words in English and German and leaves the others empty.
     *
     * @param scene  the scene
     * @param random where the choice comes from
     * @return the words by text key and language
     */
    @NotNull
    private static Map<String, Map<String, String>> words(@NotNull final Scene scene, @NotNull final Random random) {
        final Map<String, Map<String, String>> words = new HashMap<>();
        final String owner = ProjectNames.owner(scene, "Scene");
        for (final SceneStep step : scene.steps()) {
            step.payload().flatMap(CORE::reading).ifPresent(kind -> {
                for (final TextSlot slot : kind.texts(step.payload().get())) {
                    if (words.isEmpty() || random.nextBoolean()) {
                        words.put(owner + ".step." + step.id() + "." + slot.name(),
                                Map.of("en", "Hello " + step.id(), "de", "Hallo " + step.id()));
                    }
                }
            });
        }
        return words;
    }

    /**
     * Reads a schema of the module.
     *
     * @param name its name beside the format's class
     * @return the schema
     */
    @NotNull
    private static JsonNode schema(@NotNull final String name) {
        try (InputStream in = Objects.requireNonNull(OpenSceneFormat.class.getResourceAsStream(name), name)) {
            return Exports.JSON.readTree(in);
        } catch (final IOException failed) {
            throw new IllegalStateException(failed);
        }
    }
}
