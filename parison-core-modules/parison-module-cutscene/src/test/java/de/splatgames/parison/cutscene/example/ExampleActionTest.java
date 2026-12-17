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
package de.splatgames.parison.cutscene.example;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.cutscene.CutsceneModule;
import de.splatgames.parison.cutscene.api.CutsceneApi;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.example.ExampleAction.CopiedExample;
import de.splatgames.parison.cutscene.example.ExampleAction.CopyExample;
import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ActionRun;
import de.splatgames.parison.module.api.testing.ActionRunResult;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.speech.Participant;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests copying the example: one copy brings a map, two characters and a scene that plays on that map with them, all
 * together or nothing; a second copy brings a second set, and asking again with the same mark brings nothing new.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ExampleActionTest {

    /**
     * Creates the test class.
     */
    ExampleActionTest() {
        // Nothing to initialize.
    }

    /**
     * One copy makes the map, the two characters and the scene, and the scene stands its people on the map's places.
     */
    @Test
    @DisplayName("one copy makes a map, two characters and a scene placed on that map")
    void oneCopy() {
        final Project project = new Project();
        final ActionRunResult<CopiedExample> result = project.copy("de", "attempt-1");

        result.applied().assertStored();
        assertThat(creations(result)).extracting(Edit.DocumentEdit::name).containsExactlyInAnyOrder(
                "Beispiel: Anleger", "Beispiel: Mira", "Beispiel: Tom", "Beispiel: Abend am Anleger");
        assertThat(result.requireOutput().added()).isTrue();
        final Scene scene = project.scene(result.requireOutput().scene());
        assertThat(scene.steps()).hasSize(ExampleWords.read().steps().size());
        final DocumentRef map = scene.map().orElseThrow();
        assertThat(project.maps).extracting(ProjectDocument::id).containsExactly(map.id());
        assertThat(scene.cast()).extracting(CastMember::id).containsExactly("mira", "tom");
        for (final CastMember member : scene.cast()) {
            final CharacterRef character = member.participant().flatMap(Participant::character).orElseThrow();
            assertThat(project.characters).extracting(ProjectDocument::id).contains(character.character().id());
            final LocationRef place = member.from().flatMap(CastStart::spot).flatMap(spot -> spot.as(Spot.PLACE))
                    .orElseThrow();
            assertThat(place.map()).isEqualTo(map);
            final TileMap content = project.maps.getFirst().content();
            assertThat(content.objects().values()).anySatisfy(layer ->
                    assertThat(layer.find(place.object())).hasValueSatisfying(object ->
                            assertThat(object.name()).isEqualTo(member.id())));
        }
    }

    /**
     * The copy's name in the game reads as the example's: the retry mark adds only its end, never the whole mark.
     */
    @Test
    @DisplayName("the copy's name in the game reads as the example's, with only the end of the mark")
    void readableKey() {
        final Project project = new Project();
        final String id = project.copy("de", "01a27a12-bc29-4f00").requireOutput().scene();

        assertThat(project.scene(id).key()).isEqualTo("example_pier_evening_294f00");
    }

    /**
     * A second copy into the same project makes a second map, second characters with keys of their own and a second
     * scene.
     */
    @Test
    @DisplayName("a second copy into the same project makes a second set of everything")
    void twice() {
        final Project project = new Project();
        project.copy("en", "one").applied().assertStored();
        project.copy("en", "two").applied().assertStored();

        project.assertCopies(2);
    }

    /**
     * Asking again with the same mark makes nothing and names the first scene.
     */
    @Test
    @DisplayName("a repeated attempt makes nothing and names the first scene")
    void repeated() {
        final Project project = new Project();
        final String first = project.copy("en", "again").requireOutput().scene();
        final ActionRunResult<CopiedExample> second = project.copy("en", "again");

        assertThat(second.requireOutput().added()).isFalse();
        assertThat(second.requireOutput().scene()).isEqualTo(first);
        assertThat(second.edits()).isEmpty();
        project.assertCopies(1);
    }

    /**
     * A copy that fails after the map is made leaves nothing, and asking again with the same mark completes it.
     */
    @Test
    @DisplayName("a copy that fails midway leaves nothing, and its retry makes one complete copy")
    void failedMidway() {
        final Project project = new Project();
        final ActionRunResult<CopiedExample> failed = project.copyWithoutCharacters("en", "midway");

        assertThat(failed.failed()).isTrue();
        assertThat(failed.edits()).isEmpty();
        project.assertCopies(0);
        project.copy("en", "midway").applied().assertStored();
        project.assertCopies(1);
    }

    /**
     * A blank mark makes nothing.
     */
    @Test
    @DisplayName("a blank mark makes nothing")
    void refused() {
        final ActionRunResult<CopiedExample> blank = new Project().copy("en", "  ");

        assertThat(blank.failed()).isTrue();
        assertThat(blank.edits()).isEmpty();
    }

    /**
     * A language the example is not written in gets English.
     */
    @Test
    @DisplayName("an unknown language falls back to English")
    void fallback() {
        assertThat(creations(new Project().copy("fr-CA", "fr"))).extracting(Edit.DocumentEdit::name)
                .contains("Example: evening at the pier", "Example: pier");
        assertThat(creations(new Project().copy("ja-JP", "ja"))).extracting(Edit.DocumentEdit::name)
                .contains("サンプル：桟橋の夕暮れ", "サンプル：ミラ");
    }

    /**
     * Seeds for {@link #model(long)}.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(10, LongStream.range(1, 201).toArray());
    }

    /**
     * Whatever mix of new copies, repeated marks, copies that fail midway and their retries a person makes, the
     * project holds exactly one complete copy per mark that succeeded once, and nothing of a mark that never did.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @MethodSource("seeds")
    @DisplayName("copies, retries and failures midway always leave one complete copy per succeeded mark")
    void model(final long seed) {
        final Random random = new Random(seed);
        final Project project = new Project();
        final List<String> marks = new ArrayList<>();
        final Set<String> done = new HashSet<>();
        for (int round = 0; round < 8; round++) {
            final String mark = marks.isEmpty() || random.nextInt(3) == 0 ? "mark" + round
                    : marks.get(random.nextInt(marks.size()));
            if (!marks.contains(mark)) {
                marks.add(mark);
            }
            final String language = List.of("en", "de", "ja").get(random.nextInt(3));
            if (random.nextInt(4) == 0) {
                final ActionRunResult<CopiedExample> failed = project.copyWithoutCharacters(language, mark);
                assertThat(failed.edits()).as("seed %d", seed).isEmpty();
                assertThat(failed.failed()).as("seed %d", seed).isEqualTo(!done.contains(mark));
            } else {
                final ActionRunResult<CopiedExample> copied = project.copy(language, mark);
                assertThat(copied.requireOutput().added()).as("seed %d", seed).isEqualTo(!done.contains(mark));
                done.add(mark);
            }
            project.assertCopies(done.size());
        }
    }

    /**
     * The words are complete in three languages, every line has a speaker, and the browser has the same file.
     *
     * @throws IOException if a file cannot be read
     */
    @Test
    @DisplayName("the words are complete in three languages and the browser has the same file")
    void words() throws IOException {
        final ExampleWords words = ExampleWords.read();

        assertThat(words.map()).containsOnlyKeys("en", "de", "ja");
        assertThat(words.steps()).isNotEmpty().allSatisfy(step -> {
            assertThat(step.says()).containsOnlyKeys("en", "de", "ja");
            assertThat(step.says().values()).allSatisfy(text -> assertThat(text).isNotBlank());
            if (step.type().equals("line")) {
                assertThat(words.people()).extracting(ExampleWords.Person::id).contains(step.who());
            }
        });
        assertThat(words.steps()).extracting(ExampleWords.Step::id).doesNotHaveDuplicates();
        final JsonMapper json = JsonMapper.builder().build();
        assertThat(json.readTree(Files.readString(Path.of("src/main/web/src/example/words.json"))))
                .isEqualTo(json.readTree(ExampleWords.class.getResourceAsStream(ExampleWords.FILE)));
    }

    /**
     * Returns the documents a run creates.
     *
     * @param result the run
     * @return the creations in order
     */
    @NotNull
    private static List<Edit.DocumentEdit> creations(@NotNull final ActionRunResult<CopiedExample> result) {
        return result.edits().stream().filter(Edit.DocumentEdit.class::isInstance).map(Edit.DocumentEdit.class::cast)
                .filter(edit -> edit.action() == Edit.DocumentAction.CREATE).toList();
    }

    /**
     * A project the copies are stored in, one run after the other.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Project {

        /**
         * The scenes.
         */
        @NotNull
        private final List<ProjectDocument<Scene>> scenes = new ArrayList<>();

        /**
         * The maps.
         */
        @NotNull
        private final List<ProjectDocument<TileMap>> maps = new ArrayList<>();

        /**
         * The characters.
         */
        @NotNull
        private final List<ProjectDocument<CharacterContent>> characters = new ArrayList<>();

        /**
         * Creates an empty project.
         */
        Project() {
            // Empty.
        }

        /**
         * Copies the example and stores what the copy made.
         *
         * @param language the language
         * @param attempt  the mark
         * @return the run
         */
        @NotNull
        ActionRunResult<CopiedExample> copy(@NotNull final String language, @NotNull final String attempt) {
            return this.store(this.run(ModuleTester.of(CutsceneModule.class).reading(MapModule.class)
                    .reading(NpcModule.class).action(ExampleAction.COPY), language, attempt, true));
        }

        /**
         * Copies the example in a host without the characters' module, so the copy fails after it made the map.
         *
         * @param language the language
         * @param attempt  the mark
         * @return the run
         */
        @NotNull
        ActionRunResult<CopiedExample> copyWithoutCharacters(@NotNull final String language,
                                                             @NotNull final String attempt) {
            return this.store(this.run(ModuleTester.of(CutsceneModule.class).reading(MapModule.class)
                    .action(ExampleAction.COPY), language, attempt, false));
        }

        /**
         * Returns a stored scene.
         *
         * @param id the scene's id
         * @return the scene
         */
        @NotNull
        Scene scene(@NotNull final String id) {
            return this.scenes.stream().filter(scene -> scene.id().equals(id)).findFirst().orElseThrow().content();
        }

        /**
         * Checks that the project holds exactly a number of complete copies.
         *
         * @param copies the number of copies
         */
        void assertCopies(final int copies) {
            assertThat(this.scenes).hasSize(copies);
            assertThat(this.maps).hasSize(copies);
            assertThat(this.characters).hasSize(2 * copies);
            assertThat(this.scenes).extracting(scene -> scene.content().key()).doesNotHaveDuplicates();
            assertThat(this.characters).extracting(character -> character.content().key()).doesNotHaveDuplicates();
            final Set<String> used = new HashSet<>();
            for (final ProjectDocument<Scene> scene : this.scenes) {
                used.add(scene.content().map().orElseThrow().id());
                for (final CastMember member : scene.content().cast()) {
                    used.add(member.participant().flatMap(Participant::character).orElseThrow().character().id());
                }
            }
            final Set<String> stored = new HashSet<>();
            this.maps.forEach(map -> stored.add(map.id()));
            this.characters.forEach(character -> stored.add(character.id()));
            assertThat(used).isEqualTo(stored);
        }

        /**
         * Runs a copy over the project's documents.
         *
         * @param run      the run
         * @param language the language
         * @param attempt  the mark
         * @param people   whether the run reads the characters' module; a host without it does not hand the copy
         *                 the project's characters, which the copy never reads before it makes its own
         * @return the result
         */
        @NotNull
        private ActionRunResult<CopiedExample> run(@NotNull final ActionRun<CopyExample, CopiedExample> run,
                                                   @NotNull final String language, @NotNull final String attempt,
                                                   final boolean people) {
            final List<ProjectDocument<?>> all = new ArrayList<>();
            all.addAll(this.scenes);
            all.addAll(this.maps);
            if (people) {
                all.addAll(this.characters);
            }
            return run.documents(all.toArray(ProjectDocument<?>[]::new)).run(new CopyExample(language, attempt));
        }

        /**
         * Stores what a run made.
         *
         * @param result the run
         * @return the run
         */
        @NotNull
        private ActionRunResult<CopiedExample> store(@NotNull final ActionRunResult<CopiedExample> result) {
            for (final Edit.DocumentEdit made : creations(result)) {
                final String id = made.document().id();
                if (made.type().equals(CutsceneApi.SCENE)) {
                    this.scenes.add(new ProjectDocument<>(CutsceneApi.SCENE, id, made.name(),
                            result.applied().document(CutsceneApi.SCENE, id)));
                } else if (made.type().equals(MapApi.MAP)) {
                    this.maps.add(new ProjectDocument<>(MapApi.MAP, id, made.name(),
                            result.applied().document(MapApi.MAP, id)));
                } else {
                    assertThat(made.type()).isEqualTo(NpcApi.CHARACTER);
                    this.characters.add(new ProjectDocument<>(NpcApi.CHARACTER, id, made.name(),
                            result.applied().document(NpcApi.CHARACTER, id)));
                }
            }
            return result;
        }
    }
}
