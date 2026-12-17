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
package de.splatgames.parison.glazz2d.cutscene;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.CutsceneModule;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.core.Bars;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Flash;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.export.SceneExports;
import de.splatgames.parison.cutscene.api.export.SceneFormat;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.testing.SceneFormats;
import de.splatgames.parison.cutscene.export.SceneExportAction;
import de.splatgames.parison.cutscene.export.SceneExportAction.ExportScene;
import de.splatgames.parison.cutscene.export.SceneExportAction.ExportedFiles;
import de.splatgames.parison.cutscene.export.SceneExportAction.Refused;
import de.splatgames.parison.cutscene.export.SceneExportAction.WrittenFile;
import de.splatgames.parison.cutscene.step.CoreStepKinds;
import de.splatgames.parison.module.api.ModuleId;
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
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.translation.api.StringInfo;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.TranslationStrings;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the Glazz2D export of a scene: through the declared target, through the Cutscenes module's own export, with
 * and without Glazz2D, for scenes it refuses and for texts without words.
 *
 * @author Erik Pförtner
 * @since 0.4.0
 */
final class Glazz2dSceneFormatTest {

    /**
     * The id of the scene's document.
     */
    @NotNull
    private static final String ID = "0193b0a0-0000-7000-8000-00000000c0de";

    /**
     * Reads the written files.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The start of the keys of the texts of the scene {@code harvest}, before the place of a text in the scene.
     */
    @NotNull
    private static final String OWNER = "scene.harvest.";

    /**
     * The words of the scene's texts, by key and language.
     */
    @NotNull
    private static final Map<String, Map<String, String>> WORDS = Map.of(
            "scene.harvest.step.a.text", Map.of("en", "The harvest is in.", "de", "Die Ernte ist drin."),
            "scene.harvest.step.b.text", Map.of("en", "Shall we dance?"),
            "scene.harvest.step.c.answer.yes", Map.of("en", "Yes", "de", "Ja"),
            "scene.harvest.step.c.answer.no", Map.of("en", "No", "de", "Nein"));

    /**
     * Checks the format against everything its target declares, as every engine's author would.
     */
    @Test
    @DisplayName("the format writes everything its target says it plays and nothing it leaves out")
    void target() {
        SceneFormats.check(new Glazz2dSceneFormat());
        assertThat(Glazz2dSceneFormat.TARGET.picture()).hasValueSatisfying(picture -> {
            assertThat(picture.width()).isEqualTo(480);
            assertThat(picture.height()).isEqualTo(270);
        });
    }

    /**
     * Checks that installing Glazz2D does not change a byte of the open JSON.
     */
    @Test
    @DisplayName("the open JSON has the same bytes with and without Glazz2D")
    void openUnchanged() {
        final ExportedFiles without = run(harvest(), SceneExports.OPEN, List.of()).requireOutput();
        final ExportedFiles with = run(harvest(), SceneExports.OPEN, List.of(new Glazz2dSceneFormat()))
                .requireOutput();
        assertThat(without.files()).isNotEmpty();
        assertThat(with.files()).isEqualTo(without.files());
    }

    /**
     * Checks that the same scene gives the same files every time.
     */
    @Test
    @DisplayName("the Glazz2D export writes the same bytes every time")
    void sameBytes() {
        final ExportedFiles first = run(harvest(), Glazz2dSceneFormat.NAME, List.of(new Glazz2dSceneFormat()))
                .requireOutput();
        final ExportedFiles second = run(harvest(), Glazz2dSceneFormat.NAME, List.of(new Glazz2dSceneFormat()))
                .requireOutput();
        assertThat(first.refused()).isEmpty();
        assertThat(first.format()).isEqualTo(Glazz2dSceneFormat.NAME);
        assertThat(first.files()).extracting(WrittenFile::path)
                .containsExactly(Glazz2dSceneFormat.SCENE_FILE, "lang/de.json", "lang/en.json");
        assertThat(second.files()).isEqualTo(first.files());
        final JsonNode scene = file(first, Glazz2dSceneFormat.SCENE_FILE);
        assertThat(scene.path("scene").asString()).isEqualTo("harvest");
        assertThat(scene.path("steps")).extracting(step -> step.path("op").asString())
                .containsExactly("say", "say", "branch", "wait", "letterbox");
        assertThat(scene.path("steps").get(2).path("cases")).extracting(answer -> answer.path("result").asString())
                .containsExactly("yes", "no");
    }

    /**
     * Checks that a scene with steps Glazz2D cannot play is refused, said in words in every language, with the open
     * JSON as the way out.
     */
    @Test
    @DisplayName("a scene Glazz2D cannot play is refused in words, in every language, with the open JSON instead")
    void refusedInWords() {
        final List<Answer> answers = IntStream.rangeClosed(1, 5).mapToObj(n -> Answer.builder("a" + n).build())
                .toList();
        final Scene scene = Scene.builder("storm").steps(List.of(
                SceneStep.builder("a", CoreSteps.LINE.step(Line.builder().build())).build(),
                SceneStep.builder("b", CoreSteps.FLASH.step(new Flash(Optional.empty(), 0.5, 1))).build(),
                SceneStep.builder("c", CoreSteps.CHOICE.step(Choice.builder().answers(answers).build())).build()))
                .build();
        final ExportedFiles exported = run(scene, Glazz2dSceneFormat.NAME, List.of(new Glazz2dSceneFormat()))
                .requireOutput();
        assertThat(exported.files()).isEmpty();
        final Refused refused = exported.refused().orElseThrow();
        assertThat(refused.instead()).contains(SceneExports.OPEN);
        assertThat(refused.reason()).containsOnlyKeys("en", "de", "ja");
        assertThat(refused.reason().get("en")).startsWith("Glazz2D cutscene does not play: ")
                .contains("Flash (step 2)").contains("More answers than 4 (step 3)");
        assertThat(refused.reason().get("de")).startsWith("Glazz2D-Zwischensequenz spielt nicht ab: ")
                .contains("Aufblitzen (Schritt 2)").contains("Mehr Antworten als 4 (Schritt 3)");
        assertThat(refused.reason().get("ja")).contains("ステップ2").contains("ステップ3");
    }

    /**
     * Checks that texts without words, in one language or in all, are listed in the scene file, and that the tables
     * hold only the words there are.
     */
    @Test
    @DisplayName("texts without words are said in the file, for each language they lack")
    void missingTexts() {
        final Scene scene = Scene.builder("harvest").steps(List.of(
                SceneStep.builder("a", CoreSteps.LINE.step(Line.builder().build())).build(),
                SceneStep.builder("b", CoreSteps.LINE.step(Line.builder().build())).build(),
                SceneStep.builder("d", CoreSteps.LINE.step(Line.builder().build())).build())).build();
        final ExportedFiles exported = run(scene, Glazz2dSceneFormat.NAME, List.of(new Glazz2dSceneFormat()))
                .requireOutput();
        final JsonNode missing = file(exported, Glazz2dSceneFormat.SCENE_FILE).path("missing");
        assertThat(missing).hasSize(2);
        assertThat(missing.get(0).path("text").asString()).isEqualTo("scene.harvest.step.b.text");
        assertThat(missing.get(0).path("without")).extracting(JsonNode::asString).containsExactly("de");
        assertThat(missing.get(0).path("empty").asBoolean()).isFalse();
        assertThat(missing.get(1).path("text").asString()).isEqualTo("scene.harvest.step.d.text");
        assertThat(missing.get(1).path("without")).extracting(JsonNode::asString).containsExactly("de", "en");
        assertThat(missing.get(1).path("empty").asBoolean()).isTrue();
        final JsonNode german = file(exported, "lang/de.json");
        assertThat(german.path("locale").asString()).isEqualTo("de");
        assertThat(german.path("strings").propertyNames()).containsExactly("scene.harvest.step.a.text");
        assertThat(file(exported, "lang/en.json").path("strings").propertyNames())
                .containsExactly("scene.harvest.step.a.text", "scene.harvest.step.b.text");
    }

    /**
     * A project without Translation keeps no words, so the export goes through and the file names every text as
     * without words, instead of refusing as it does when Translation is there and does not answer.
     */
    @Test
    @DisplayName("without Translation the export is written and every text is said to have no words")
    void withoutTranslation() {
        final ExportedFiles exported = run(harvest(), Glazz2dSceneFormat.NAME, List.of(new Glazz2dSceneFormat()),
                Optional.empty()).requireOutput();

        assertThat(exported.refused()).isEmpty();
        final JsonNode missing = file(exported, Glazz2dSceneFormat.SCENE_FILE).path("missing");
        assertThat(missing).extracting(text -> text.path("text").asString()).containsExactly(
                "scene.harvest.step.a.text", "scene.harvest.step.b.text", "scene.harvest.step.c.answer.yes",
                "scene.harvest.step.c.answer.no");
        assertThat(missing).allSatisfy(text -> assertThat(text.path("empty").asBoolean()).isTrue());
    }

    /**
     * Returns a scene Glazz2D and the open JSON play: two lines of the player, a choice, a pause and the bars.
     *
     * @return the scene
     */
    @NotNull
    private static Scene harvest() {
        return Scene.builder("harvest").cast(List.of(CastMember.of(Participant.player("player"))
                .from(CastStart.WHEREVER))).steps(List.of(
                SceneStep.builder("a", CoreSteps.LINE.step(Line.builder().speaker("player").build())).build(),
                SceneStep.builder("b", CoreSteps.LINE.step(Line.builder().speaker("player").build())).build(),
                SceneStep.builder("c", CoreSteps.CHOICE.step(Choice.builder().answers(List.of(
                        Answer.builder("yes").build(), Answer.builder("no").build())).build())).build(),
                SceneStep.builder("e", CoreSteps.WAIT.step(new Wait(400))).build(),
                SceneStep.builder("f", CoreSteps.BARS.step(new Bars(true))).build())).build();
    }

    /**
     * Exports a scene through the Cutscenes module's own action, with Translation handing out {@link #WORDS}.
     *
     * @param scene   the scene
     * @param format  the name of the format
     * @param formats the formats the modules turned on contribute
     * @return the result
     */
    @NotNull
    private static ActionRunResult<ExportedFiles> run(@NotNull final Scene scene, @NotNull final String format,
                                                      @NotNull final List<SceneFormat> formats) {
        return run(scene, format, formats, Optional.of(new Words()));
    }

    /**
     * Exports one scene through the cutscene module's action, with the given Translation.
     *
     * @param scene   the scene
     * @param format  the format asked for
     * @param formats the formats the modules turned on contribute
     * @param strings Translation's strings, or empty if the project has no Translation
     * @return the result
     */
    @NotNull
    private static ActionRunResult<ExportedFiles> run(@NotNull final Scene scene, @NotNull final String format,
                                                      @NotNull final List<SceneFormat> formats,
                                                      @NotNull final Optional<TranslationStrings> strings) {
        final SceneExports exports = () -> List.copyOf(formats);
        final List<ServiceDefinition<?>> definitions = new ArrayList<>(List.of(
                ServiceDefinition.of(CutsceneApi.EXPORTS, "1.0", call -> exports),
                ServiceDefinition.of(CutsceneApi.KINDS, "1.0", call -> () -> List.copyOf(CoreStepKinds.all()))));
        strings.ifPresent(found -> definitions.add(ServiceDefinition.of(TranslationApi.STRINGS, "1.4",
                call -> found)));
        final Services services = Services.of(ServiceCall.of("p1", new ServiceCaller("person-1",
                ModuleId.of("core.cutscene")), ProjectDocuments.none()), definitions);
        return ModuleTester.of(CutsceneModule.class).action(SceneExportAction.EXPORT)
                .documents(new ProjectDocument<>(CutsceneApi.SCENE, ID, "Harvest", scene))
                .services(services)
                .run(new ExportScene(ID, Optional.of(format), Optional.empty()));
    }

    /**
     * Reads one written file as JSON.
     *
     * @param files the files
     * @param path  the path of the file
     * @return its tree
     */
    @NotNull
    private static JsonNode file(@NotNull final ExportedFiles files, @NotNull final String path) {
        return JSON.readTree(files.files().stream().filter(file -> file.path().equals(path)).findFirst()
                .orElseThrow().content());
    }

    /**
     * The words of {@link #WORDS}, each text in a table of its own.
     *
     * @author Erik Pförtner
     * @since 0.4.0
     */
    private static final class Words implements TranslationStrings {

        /**
         * Creates the strings.
         */
        Words() {
            // Stateless.
        }

        /**
         * Returns the rows the scene's document owns, by the place of each text in the scene, as Translation hands them
         * out to an export whatever key a row got.
         *
         * @param document the document that owns the texts
         * @return the words of {@link #WORDS} by place for the scene of these tests; no texts for any other document
         */
        @NotNull
        @Override
        public Optional<Map<String, Map<String, String>>> owned(@NotNull final DocumentRef document) {
            final Map<String, Map<String, String>> owned = new LinkedHashMap<>();
            if (document.equals(DocumentRef.of(ID))) {
                WORDS.forEach((key, words) -> owned.put(key.substring(OWNER.length()), words));
            }
            return Optional.of(owned);
        }

        /**
         * Returns the places kept in two rows; each text of these tests has one row.
         *
         * @param document the document that owns the texts
         * @return no places
         */
        @NotNull
        @Override
        public Optional<Set<String>> ownedTwice(@NotNull final DocumentRef document) {
            return Optional.of(Set.of());
        }

        /**
         * Finds a text by its key.
         *
         * @param key the key
         * @return the text, if it has words
         */
        @NotNull
        @Override
        public List<StringInfo> find(@NotNull final String key) {
            if (!WORDS.containsKey(key)) {
                return List.of();
            }
            return List.of(new StringInfo(key, key, key, key, "en", Optional.ofNullable(WORDS.get(key).get("en")),
                    Map.of()));
        }

        /**
         * Finds nothing by table and entry; the texts come from {@link #texts(String, String)}.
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
         * Keeps no data of modules.
         *
         * @param table the table
         * @param entry the entry
         * @param type  the payload type
         * @return nothing
         */
        @NotNull
        @Override
        public Optional<ContributedPayload> payload(@NotNull final String table, @NotNull final String entry,
                                                    @NotNull final PayloadType type) {
            return Optional.empty();
        }

        /**
         * Returns the words of a text.
         *
         * @param table the table, the text's key
         * @param entry the entry, the text's key as well
         * @return the words by language
         */
        @NotNull
        @Override
        public Map<String, String> texts(@NotNull final String table, @NotNull final String entry) {
            return new LinkedHashMap<>(WORDS.getOrDefault(table, Map.of()));
        }
    }
}
