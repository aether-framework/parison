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

import de.splatgames.parison.cutscene.CutsceneModule;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Flash;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.export.ExportedScene;
import de.splatgames.parison.cutscene.api.export.SceneExports;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.export.SceneTarget;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.export.SceneExportAction.ExportScene;
import de.splatgames.parison.cutscene.export.SceneExportAction.ExportedFiles;
import de.splatgames.parison.cutscene.step.CoreStepKinds;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * The export as browser code and agents run it: it writes the open format, asks once about flashing before it writes
 * a scene that flashes, refuses a format nobody offers, and names the steps a refusal is about.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SceneExportActionTest {

    /**
     * The id of the scene in the project.
     */
    private static final String ID = "0193b0a0-0000-7000-8000-00000000aaaa";

    /**
     * The kinds of steps the tests know.
     */
    private static final KnownSteps KNOWN = KnownSteps.of(CoreStepKinds::all);

    /**
     * A scene that is calm writes its files at once.
     */
    @Test
    @DisplayName("a calm scene is written in the open format")
    void calm() {
        final ExportedFiles files = run(Exports.golden("festival"), Optional.empty(), Optional.empty())
                .requireOutput();

        assertThat(files.format()).isEqualTo(SceneExports.OPEN);
        assertThat(files.refused()).isEmpty();
        assertThat(files.files()).extracting(SceneExportAction.WrittenFile::path).contains(OpenSceneFormat.SCENE_FILE);
        assertThat(files.files()).allSatisfy(file -> assertThat(file.encoding()).isEqualTo("utf-8"));
    }

    /**
     * A scene that flashes is refused until the yes to exactly its flashing comes back; then the yes is written into
     * the scene file.
     */
    @Test
    @DisplayName("a flashing scene is written only after the yes to its flashing")
    void flashing() {
        final Scene scene = Scene.builder("flashes").steps(List.of(SceneStep.builder("a",
                CoreSteps.FLASH.step(new Flash(Optional.empty(), 1, 4))).length(300).build())).build();

        final ExportedFiles asked = run(scene, Optional.empty(), Optional.empty()).requireOutput();
        assertThat(asked.files()).isEmpty();
        final String yes = asked.refused().orElseThrow().flashing().orElseThrow();
        assertThat(asked.refused().orElseThrow().reason()).containsOnlyKeys("en", "de", "ja");

        assertThat(run(scene, Optional.empty(), Optional.of("0000")).requireOutput().files()).isEmpty();
        final ExportedFiles written = run(scene, Optional.empty(), Optional.of(yes)).requireOutput();
        assertThat(written.refused()).isEmpty();
        assertThat(written.files().stream().filter(file -> file.path().equals(OpenSceneFormat.SCENE_FILE))
                .findFirst().orElseThrow().content()).contains("\"confirmed\" : \"" + yes + "\"");
    }

    /**
     * More earlier problems than the check shows must not hide the flashing: the export still asks for the yes to it.
     */
    @Test
    @DisplayName("a flashing scene with more problems than the check shows still asks for the yes to its flashing")
    void flashingBehindManyProblems() {
        final List<SceneStep> steps = new ArrayList<>();
        for (int index = 0; index < 301; index++) {
            steps.add(SceneStep.builder("said" + index, CoreSteps.LINE.step(Line.builder().speaker("ghost").build()))
                    .build());
        }
        steps.add(SceneStep.builder("flash", CoreSteps.FLASH.step(new Flash(Optional.empty(), 1, 4))).length(300)
                .build());
        final Scene scene = Scene.builder("flashes").steps(steps).build();

        final ExportedFiles asked = run(scene, Optional.empty(), Optional.empty()).requireOutput();

        assertThat(asked.files()).isEmpty();
        assertThat(asked.refused().orElseThrow().flashing()).isPresent();
    }

    /**
     * A format that no module offers fails without writing anything.
     */
    @Test
    @DisplayName("a format nobody offers fails")
    void unknownFormat() {
        final ActionRunResult<ExportedFiles> result = run(Exports.golden("festival"), Optional.of("nowhere"),
                Optional.empty());

        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).contains("nowhere");
    }

    /**
     * A name more than one module offers fails with the modules, instead of taking whichever loaded first.
     */
    @Test
    @DisplayName("a format name two modules offer fails and names them")
    void clashingFormatFails() {
        final ProjectExports exports = new ProjectExports(List.of(new OpenSceneFormat(KNOWN)),
                Map.of("toy", List.of(ModuleId.of("acme.one"), ModuleId.of("acme.two"))));

        final ActionRunResult<ExportedFiles> result = run(Exports.golden("festival"), Optional.of("toy"),
                Optional.empty(), exports);

        assertThat(result.failed()).isTrue();
        assertThat(result.failure()).contains("acme.one", "acme.two");
    }

    /**
     * A refusal of the open format names the steps it is about by id, so that the browser can go to them.
     */
    @Test
    @DisplayName("a refusal of the open format names its steps")
    void openRefusalNamesSteps() {
        final Scene scene = Scene.builder("lines").steps(List.of(
                SceneStep.builder("said", CoreSteps.LINE.step(Line.builder().speaker("ghost").build())).build(),
                SceneStep.builder("waits", CoreSteps.WAIT.step(new Wait(5))).build())).build();

        final ExportedFiles files = run(scene, Optional.empty(), Optional.empty()).requireOutput();

        assertThat(files.files()).isEmpty();
        assertThat(files.refused().orElseThrow().steps()).containsExactly("said");
        assertThat(files.refused().orElseThrow().flashing()).isEmpty();
    }

    /**
     * A refusal of an engine's format names the steps of every refusing finding, in the scene's order, and the open
     * format as the way out.
     */
    @Test
    @DisplayName("a refusal of an engine's format names its steps and the open format")
    void targetRefusalNamesSteps() {
        final SceneTarget target = SceneTarget.of("toy", LocalizedText.of("Toy")).plays(CoreSteps.WAIT).build();
        final Scene scene = Scene.builder("waits").steps(List.of(
                SceneStep.builder("long", CoreSteps.WAIT.step(new Wait(5))).length(5).build(),
                SceneStep.builder("plain", CoreSteps.WAIT.step(new Wait(5))).build(),
                SceneStep.builder("said", CoreSteps.LINE.step(Line.builder().build())).build())).build();
        final ProjectExports exports = new ProjectExports(List.of(new OpenSceneFormat(KNOWN), new Toy(target)));

        final ExportedFiles files = run(scene, Optional.of("toy"), Optional.empty(), exports).requireOutput();

        assertThat(files.format()).isEqualTo("toy");
        assertThat(files.refused().orElseThrow().steps()).containsExactly("long", "said");
        assertThat(files.refused().orElseThrow().instead()).contains(SceneExports.OPEN);
    }

    /**
     * The words come from the rows Translation keeps for the scene's document, by the place of the text in the scene,
     * whatever key the rows got; the key in the files stays the scene's own.
     */
    @Test
    @DisplayName("the words of a text are read by the scene's document and the text's place, not by a guessed key")
    void wordsByOwner() {
        final Scene scene = Scene.builder("").cast(List.of(CastMember.of(Participant.extra("mira", "Mira"))))
                .steps(List.of(SceneStep.builder("hello", CoreSteps.LINE.step(Line.builder().speaker("mira").build()))
                        .build())).build();
        final Strings strings = new Strings(Optional.of(Map.of("step.hello.text", Map.of("en", "Ahoy", "ja",
                "やあ"))), Optional.of(Set.of()));

        final ExportedFiles files = run(scene, Optional.empty(), Optional.empty(),
                ProjectExports.of(Extensions.none()), Optional.of(strings)).requireOutput();

        assertThat(files.refused()).isEmpty();
        assertThat(file(files, "strings/en.json")).contains("\"scene.Scene.step.hello.text\" : \"Ahoy\"");
        assertThat(file(files, "strings/ja.json")).contains("やあ");
    }

    /**
     * A project without Translation keeps no words, so nothing can be lost: the export writes the scene with its texts
     * and no words, where a Translation that does not answer refuses it.
     */
    @Test
    @DisplayName("without Translation the scene is written with its texts and no words, not refused")
    void withoutTranslationNoWords() {
        final Scene scene = Scene.builder("").cast(List.of(CastMember.of(Participant.extra("mira", "Mira"))))
                .steps(List.of(SceneStep.builder("hello", CoreSteps.LINE.step(Line.builder().speaker("mira").build()))
                        .build())).build();

        final ExportedFiles files = run(scene, Optional.empty(), Optional.empty(),
                ProjectExports.of(Extensions.none()), Optional.empty()).requireOutput();

        assertThat(files.refused()).isEmpty();
        assertThat(file(files, OpenSceneFormat.SCENE_FILE)).contains("scene.Scene.step.hello.text");
        assertThat(files.files()).extracting(SceneExportAction.WrittenFile::path)
                .noneMatch(path -> path.startsWith("strings/"));
    }

    /**
     * A Translation that cannot hand out the scene's texts refuses the export instead of writing it without words.
     */
    @Test
    @DisplayName("an export whose texts cannot be read is refused, not written without words")
    void unreadTextsRefuse() {
        final Scene scene = Scene.builder("").cast(List.of(CastMember.of(Participant.extra("mira", "Mira"))))
                .steps(List.of(SceneStep.builder("hello", CoreSteps.LINE.step(Line.builder().speaker("mira").build()))
                        .build())).build();

        final ExportedFiles files = run(scene, Optional.empty(), Optional.empty(),
                ProjectExports.of(Extensions.none()), Optional.of(new Strings(Optional.empty(), Optional.empty())))
                .requireOutput();

        assertThat(files.files()).isEmpty();
        assertThat(files.refused().orElseThrow().reason()).containsOnlyKeys("en", "de", "ja");
    }

    /**
     * A text kept in two rows is refused with its step, so that neither text is dropped without a word.
     */
    @Test
    @DisplayName("a text kept in two rows refuses the export and names its step")
    void textInTwoRowsRefuses() {
        final Scene scene = Scene.builder("").cast(List.of(CastMember.of(Participant.extra("mira", "Mira"))))
                .steps(List.of(SceneStep.builder("hello", CoreSteps.LINE.step(Line.builder().speaker("mira").build()))
                        .build())).build();
        final Strings strings = new Strings(Optional.of(Map.of("step.hello.text", Map.of("en", "Ahoy"))),
                Optional.of(Set.of("step.hello.text")));

        final ExportedFiles files = run(scene, Optional.empty(), Optional.empty(),
                ProjectExports.of(Extensions.none()), Optional.of(strings)).requireOutput();

        assertThat(files.files()).isEmpty();
        assertThat(files.refused().orElseThrow().steps()).containsExactly("hello");
    }

    /**
     * Returns the content of a written file.
     *
     * @param files the files
     * @param path  the file's path
     * @return its content
     */
    @NotNull
    private static String file(@NotNull final ExportedFiles files, @NotNull final String path) {
        return files.files().stream().filter(file -> file.path().equals(path)).findFirst().orElseThrow().content();
    }

    /**
     * Runs the export of one scene, with the exports of a project in which no other module is on.
     *
     * @param scene    the scene
     * @param format   the format asked for
     * @param flashing the yes to the flashing
     * @return the result
     */
    @NotNull
    private static ActionRunResult<ExportedFiles> run(@NotNull final Scene scene,
                                                      @NotNull final Optional<String> format,
                                                      @NotNull final Optional<String> flashing) {
        return run(scene, format, flashing, ProjectExports.of(Extensions.none()));
    }

    /**
     * Runs the export of one scene with the formats of a project.
     *
     * @param scene    the scene
     * @param format   the format asked for
     * @param flashing the yes to the flashing
     * @param exports  the formats the project offers
     * @return the result
     */
    @NotNull
    private static ActionRunResult<ExportedFiles> run(@NotNull final Scene scene,
                                                      @NotNull final Optional<String> format,
                                                      @NotNull final Optional<String> flashing,
                                                      @NotNull final ProjectExports exports) {
        return run(scene, format, flashing, exports, Optional.empty());
    }

    /**
     * Runs the export of one scene with the formats of a project and, if given, Translation's strings.
     *
     * @param scene    the scene
     * @param format   the format asked for
     * @param flashing the yes to the flashing
     * @param exports  the formats the project offers
     * @param strings  Translation's strings, or empty if Translation is off
     * @return the result
     */
    @NotNull
    private static ActionRunResult<ExportedFiles> run(@NotNull final Scene scene,
                                                      @NotNull final Optional<String> format,
                                                      @NotNull final Optional<String> flashing,
                                                      @NotNull final ProjectExports exports,
                                                      @NotNull final Optional<TranslationStrings> strings) {
        final List<ServiceDefinition<?>> definitions = new ArrayList<>(List.of(
                ServiceDefinition.of(CutsceneApi.EXPORTS, "1.0", call -> exports),
                ServiceDefinition.of(CutsceneApi.KINDS, "1.0", call -> () -> List.copyOf(CoreStepKinds.all()))));
        strings.ifPresent(found -> definitions.add(ServiceDefinition.of(TranslationApi.STRINGS, "1.0",
                call -> found)));
        final Services services = Services.of(ServiceCall.of("p1", new ServiceCaller("person-1",
                ModuleId.of("core.cutscene")), ProjectDocuments.none()), definitions);
        return ModuleTester.of(CutsceneModule.class).action(SceneExportAction.EXPORT)
                .documents(new ProjectDocument<>(CutsceneApi.SCENE, ID, "Scene", scene))
                .services(services)
                .run(new ExportScene(ID, format, flashing));
    }

    /**
     * Translation's strings as far as the export reads them: the texts the scene's document owns.
     *
     * @param owned the texts by language, by their places, or empty if Translation cannot tell
     * @param twice the places kept in two rows, or empty if Translation cannot tell
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Strings(@NotNull Optional<Map<String, Map<String, String>>> owned,
                           @NotNull Optional<Set<String>> twice) implements TranslationStrings {

        /**
         * Finds no string by key, so that a guessed key never helps.
         *
         * @param key the key
         * @return nothing
         */
        @NotNull
        @Override
        public List<StringInfo> find(@NotNull final String key) {
            return List.of();
        }

        /**
         * Finds no string.
         *
         * @param table the table
         * @param entry the entry
         * @return nothing
         */
        @NotNull
        @Override
        public Optional<StringInfo> string(@NotNull final String table, @NotNull final String entry) {
            return Optional.empty();
        }

        /**
         * Keeps no data.
         *
         * @param table the table
         * @param entry the entry
         * @param type  the type
         * @return nothing
         */
        @NotNull
        @Override
        @SuppressWarnings("rawtypes")
        public Optional<ContributedPayload> payload(@NotNull final String table, @NotNull final String entry,
                                                    @NotNull final PayloadType type) {
            return Optional.empty();
        }

        /**
         * Returns the texts the scene owns.
         *
         * @param document the document
         * @return the texts
         */
        @NotNull
        @Override
        public Optional<Map<String, Map<String, String>>> owned(@NotNull final DocumentRef document) {
            return this.owned;
        }

        /**
         * Returns the places kept in two rows.
         *
         * @param document the document
         * @return the places
         */
        @NotNull
        @Override
        public Optional<Set<String>> ownedTwice(@NotNull final DocumentRef document) {
            return this.twice;
        }
    }

    /**
     * A format that plays what its target says and writes one file.
     *
     * @param target what it plays
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Toy(@NotNull SceneTarget target) implements SceneFormat {

        /**
         * Writes one file.
         *
         * @param scene the scene
         * @return the file
         */
        @NotNull
        @Override
        public FileSet write(@NotNull final ExportedScene scene) {
            return FileSet.builder().text("toy.txt", scene.key()).build();
        }
    }
}
