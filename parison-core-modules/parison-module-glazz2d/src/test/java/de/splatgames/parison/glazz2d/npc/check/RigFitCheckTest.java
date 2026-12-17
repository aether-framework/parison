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
package de.splatgames.parison.glazz2d.npc.check;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.check.CheckContext;
import de.splatgames.parison.module.api.check.DocumentCheck;
import de.splatgames.parison.module.api.check.Mention;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.check.Severity;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.NpcModule;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.appearance.Appearance;
import de.splatgames.parison.npc.api.appearance.Look;
import de.splatgames.parison.npc.api.appearance.Variant;
import de.splatgames.parison.npc.api.character.CharacterContent;
import de.splatgames.parison.npc.api.character.CharacterValues;
import de.splatgames.parison.npc.api.reference.RigRef;
import de.splatgames.parison.npc.api.rig.Animation;
import de.splatgames.parison.npc.api.rig.Direction;
import de.splatgames.parison.npc.api.rig.Foot;
import de.splatgames.parison.npc.api.rig.RigContent;
import de.splatgames.parison.world.api.condition.Condition;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Random;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests the rig check against a model: each fault of each rig a document's own looks name is reported exactly once,
 * at the first look that names the rig.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
class RigFitCheckTest {

    /**
     * The projects of one seed.
     */
    private static final int ROUNDS = 40;

    /**
     * The animations a random rig picks from.
     */
    @NotNull
    private static final List<String> ANIMATIONS = List.of("idle", "walk", "run");

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 1, 2, 3, 5, 8, 13, 21, 34, 55, 89);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("each fault of each rig is reported once per document, at the first look that names the rig")
    void model(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < ROUNDS; round++) {
            final String when = "seed " + seed + " round " + round;
            final List<ProjectDocument<RigContent>> rigs = new ArrayList<>();
            for (int index = 0; index < 1 + random.nextInt(4); index++) {
                rigs.add(new ProjectDocument<>(NpcApi.RIG, "rig-" + index, "Rig " + index, rig(random)));
            }
            final List<String> names = new ArrayList<>(rigs.stream().map(ProjectDocument::id).toList());
            names.add("rig-gone");
            final ProjectDocument<CharacterContent> document = new ProjectDocument<>(
                    random.nextBoolean() ? NpcApi.CHARACTER : NpcApi.ARCHETYPE, "doc-" + round, "Doc",
                    character(random, names));
            final List<ProjectDocument<?>> all = new ArrayList<>(rigs);
            all.add(document);
            final List<Problem> problems = new ArrayList<>();

            new RigFitCheck().check(document, new Context(ProjectDocuments.of(all), problems));

            assertThat(problems).as(when).containsExactlyInAnyOrderElementsOf(expected(document, rigs));
        }
    }

    @Test
    @DisplayName("a 32 pixel rig without a walk and with idle facing down only is three problems at the base look")
    void namedFaults() {
        final RigContent rig = new RigContent(32, 32, 4, new Foot(16, 30, 10, 4),
                List.of(new Direction("down", "Down")),
                List.of(new Animation("idle", "Idle", 0, 1, List.of(100), List.of("down"), true)),
                List.of(), List.of(), List.of(), List.of(), List.of());
        final ProjectDocument<RigContent> rigDocument = new ProjectDocument<>(NpcApi.RIG, "small", "Small", rig);
        final ProjectDocument<CharacterContent> character = new ProjectDocument<>(NpcApi.CHARACTER, "mira", "Mira",
                withLooks(sheet("small"), List.of(sheet("small"))));
        final List<Problem> problems = new ArrayList<>();

        new RigFitCheck().check(character, new Context(ProjectDocuments.of(List.of(rigDocument, character)),
                problems));

        assertThat(problems).extracting(Problem::code).containsExactly(RigFit.Fault.SIZE, RigFit.Fault.ANIMATION,
                RigFit.Fault.DIRECTION);
        assertThat(problems).extracting(Problem::severity).containsOnly(Severity.WARNING);
        assertThat(problems).allSatisfy(problem -> assertThat(problem.place().path()).isEqualTo(DocumentPath.ROOT
                .property("values").property("appearance").property("look").property("sheet").property("rig")));
        assertThat(problems.get(2).message()).contains("left, right, up");
        assertThat(problems.get(0).text()).isEqualTo("The rig 'Small' has frames of 32 × 32 pixels, and Glazz2D "
                + "exports characters only at 48 × 48. Open the rig and set the width and height under Frame to 48");
        assertThat(problems.get(0).text("de")).isEqualTo("Das Rig „Small“ hat Frames von 32 × 32 Pixeln, Glazz2D "
                + "exportiert Figuren aber nur in 48 × 48. Öffne das Rig und stelle unter „Frame“ Breite und Höhe "
                + "auf 48");
        assertThat(problems.get(0).text("ja-JP")).startsWith("リグ「Small」のフレームは 32 × 32 ピクセル")
                .endsWith("「フレーム」で幅と高さを 48 にしてください");
        assertThat(problems).allSatisfy(problem -> assertThat(problem.mentions()).singleElement()
                .satisfies(mention -> assertThat(mention.hidden()).as("withheld from who cannot open the rig")
                        .isNull()));
    }

    /**
     * Runs the rig check the way a project does: Glazz2D's integration contributes it to the real Characters module,
     * which accepts it and runs it among a character's own checks.
     */
    @Test
    @DisplayName("the Characters module accepts the rig check and runs it among a character's checks")
    void runsInsideTheCharacters() {
        final ModuleDefinition characters = ModuleTester.of(NpcModule.class).definition();
        final IntegrationOutcome outcome = ModuleTester.of(Glazz2dModule.class)
                .integrate(ModulePresence.of(characters));
        assertThat(outcome.refused()).as("the Characters module offers its checks point").isEmpty();
        final RigContent rig = new RigContent(32, 32, 4, new Foot(16, 30, 10, 4),
                List.of(new Direction("down", "Down")),
                List.of(new Animation("idle", "Idle", 0, 1, List.of(100), List.of("down"), true)),
                List.of(), List.of(), List.of(), List.of(), List.of());
        final ProjectDocument<RigContent> rigDocument = new ProjectDocument<>(NpcApi.RIG, "small", "Small", rig);
        final ProjectDocument<CharacterContent> character = new ProjectDocument<>(NpcApi.CHARACTER, "mira", "Mira",
                withLooks(sheet("small"), List.of()));
        final List<Problem> problems = new ArrayList<>();
        final Context context = new Context(ProjectDocuments.of(List.of(rigDocument, character)), problems,
                Extensions.from(outcome.contributions()));

        for (final DocumentCheck<CharacterContent> check : characters.document(NpcApi.CHARACTER).orElseThrow()
                .checks()) {
            check.check(character, context);
        }

        assertThat(problems).extracting(Problem::code).contains(RigFit.Fault.SIZE, RigFit.Fault.ANIMATION,
                RigFit.Fault.DIRECTION);
    }

    @Test
    @DisplayName("every fault is worded in English, German with du and Japanese, the rig's name quoted")
    void messages() {
        final RigContent rig = new RigContent(16, 24, 1, new Foot(8, 22, 4, 2), List.of(), List.of(),
                List.of(), List.of(), List.of(), List.of(), List.of());

        final List<RigFit.Fault> faults = RigFit.faults(rig);

        assertThat(faults).extracting(RigFit.Fault::code).containsExactly(RigFit.Fault.SIZE, RigFit.Fault.ANIMATION,
                RigFit.Fault.ANIMATION);
        for (final RigFit.Fault fault : faults) {
            assertThat(fault.messages()).containsOnlyKeys("en", "de", "ja");
            assertThat(fault.messages().values()).allSatisfy(message -> assertThat(message).contains("{rig}"));
            assertThat(fault.message("de")).doesNotContain(" Sie ", "Ihr ", "Ihre ");
            assertThat(fault.message("fr")).isEqualTo(fault.message("en"));
            final Problem problem = fault.problem(Place.of(DocumentRef.of("kid"), DocumentPath.ROOT),
                    Mention.withheld("rig", DocumentRef.of("rig-kid"), "Kid"));
            assertThat(problem.translations()).containsOnlyKeys("de", "ja");
            assertThat(List.of(problem.text(), problem.text("de"), problem.text("ja"))).allSatisfy(text ->
                    assertThat(text).contains("Kid").doesNotContain("{rig}"));
        }
        assertThat(faults.get(0).message("de")).contains("Öffne", "Breite und Höhe auf 48");
        assertThat(faults.get(1).message("de")).contains("Füge", "Richtungen und Animationen");
        assertThatThrownBy(() -> faults.get(0).problem(Place.of(DocumentRef.of("kid"), DocumentPath.ROOT),
                Mention.withheld("other", DocumentRef.of("rig-kid"), "Kid")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(RigFitCheck.shortName("A\nB")).isEqualTo("A");
        assertThat(RigFitCheck.shortName("x".repeat(200))).hasSize(RigFitCheck.MAX_NAME);
    }

    @Test
    @DisplayName("a rig made with the Characters module's defaults has the frame size Glazz2D exports")
    void defaultRigFits() {
        final RigContent fresh = ModuleTester.of(NpcModule.class).definition().document(NpcApi.RIG).orElseThrow()
                .newContent();

        assertThat(fresh.frameWidth()).isEqualTo(RigFit.FRAME_WIDTH);
        assertThat(fresh.frameHeight()).isEqualTo(RigFit.FRAME_HEIGHT);
        assertThat(RigFit.faults(fresh)).extracting(RigFit.Fault::code).doesNotContain(RigFit.Fault.SIZE)
                .as("a fresh rig has no animations yet, which the check asks for as warnings")
                .containsOnly(RigFit.Fault.ANIMATION);
    }

    @Test
    @DisplayName("a rig that fits is no problem, and a document without its own appearance is not looked at")
    void quiet() {
        final ProjectDocument<RigContent> fits = new ProjectDocument<>(NpcApi.RIG, "fits", "Fits", fitting());
        final ProjectDocument<CharacterContent> drawn = new ProjectDocument<>(NpcApi.CHARACTER, "a", "A",
                withLooks(sheet("fits"), List.of()));
        final ProjectDocument<CharacterContent> inheriting = new ProjectDocument<>(NpcApi.CHARACTER, "b", "B",
                new CharacterContent("b", List.of(), Optional.empty(), CharacterValues.INHERIT_ALL, List.of(),
                        Map.of(), OptionalInt.empty()));
        final List<Problem> problems = new ArrayList<>();
        final Context context = new Context(ProjectDocuments.of(List.of(fits, drawn, inheriting)), problems);

        new RigFitCheck().check(drawn, context);
        new RigFitCheck().check(inheriting, context);

        assertThat(problems).isEmpty();
    }

    /**
     * Computes the problems the check must report, the simple way.
     *
     * @param document the checked document
     * @param rigs     the project's rigs
     * @return the problems
     */
    @NotNull
    private static List<Problem> expected(@NotNull final ProjectDocument<CharacterContent> document,
                                          @NotNull final List<ProjectDocument<RigContent>> rigs) {
        final Appearance appearance = document.content().values().appearance().orElseThrow();
        final DocumentPath base = DocumentPath.ROOT.property("values").property("appearance");
        final Map<String, DocumentPath> first = new LinkedHashMap<>();
        first.putIfAbsent(appearance.look().rig().rig().id(), path(appearance.look(), base.property("look")));
        for (final Variant variant : appearance.variants()) {
            first.putIfAbsent(variant.look().rig().rig().id(), path(variant.look(),
                    base.property("variants").element(variant.id()).property("look")));
        }
        final List<Problem> problems = new ArrayList<>();
        for (final ProjectDocument<RigContent> rig : rigs) {
            final DocumentPath path = first.get(rig.id());
            if (path == null) {
                continue;
            }
            final RigContent content = rig.content();
            final Place place = Place.of(document, path);
            final Mention mention = Mention.withheld("rig", DocumentRef.of(rig.id()), rig.name());
            final List<RigFit.Fault> faults = RigFit.faults(content);
            if (content.frameWidth() != 48 || content.frameHeight() != 48) {
                assertThat(faults.get(0).code()).isEqualTo(RigFit.Fault.SIZE);
                problems.add(faults.get(0).problem(place, mention));
            }
            for (final String key : List.of("idle", "walk")) {
                final Optional<Animation> animation = content.animation(key);
                final String code = animation.isEmpty() ? RigFit.Fault.ANIMATION
                        : animation.get().directions().containsAll(List.of("down", "left", "right", "up")) ? null
                        : RigFit.Fault.DIRECTION;
                if (code != null) {
                    problems.add(faults.stream()
                            .filter(fault -> fault.code().equals(code) && fault.message("en").contains("'" + key + "'"))
                            .findFirst().orElseThrow().problem(place, mention));
                }
            }
        }
        return problems;
    }

    /**
     * Returns the path of a look's rig.
     *
     * @param look the look
     * @param path the look's path
     * @return the path
     */
    @NotNull
    private static DocumentPath path(@NotNull final Look look, @NotNull final DocumentPath path) {
        return path.property(look instanceof Look.Layered ? "layered" : "sheet").property("rig");
    }

    /**
     * Makes a random rig: mostly 48 by 48, some animations of the engine's and others, each facing some directions.
     *
     * @param random the random source
     * @return the rig
     */
    @NotNull
    private static RigContent rig(@NotNull final Random random) {
        final List<String> directions = List.of("down", "left", "right", "up");
        final List<Animation> animations = new ArrayList<>();
        int first = 0;
        for (final String key : ANIMATIONS) {
            if (random.nextInt(4) == 0) {
                continue;
            }
            final List<String> faces = new ArrayList<>(directions);
            Collections.shuffle(faces, random);
            final List<String> chosen = random.nextBoolean() ? faces : faces.subList(0, 1 + random.nextInt(4));
            animations.add(new Animation(key, key, first, 2, List.of(100, 100), List.copyOf(chosen), true));
            first += chosen.size() * 2;
        }
        final int size = random.nextInt(4) == 0 ? 16 + 16 * random.nextInt(4) : 48;
        final int height = random.nextInt(8) == 0 ? 64 : size;
        return new RigContent(size, height, 8, new Foot(size / 2, height - 2, 10, 4),
                directions.stream().map(key -> new Direction(key, key)).toList(), animations, List.of(), List.of(),
                List.of(), List.of(), List.of());
    }

    /**
     * Makes a rig that fits the engine.
     *
     * @return the rig
     */
    @NotNull
    private static RigContent fitting() {
        final List<String> directions = List.of("down", "left", "right", "up");
        return new RigContent(48, 48, 8, new Foot(24, 38, 10, 4),
                directions.stream().map(key -> new Direction(key, key)).toList(), List.of(
                new Animation("idle", "Idle", 0, 1, List.of(100), directions, true),
                new Animation("walk", "Walk", 4, 2, List.of(100, 100), directions, true)),
                List.of(), List.of(), List.of(), List.of(), List.of());
    }

    /**
     * Makes a random character whose looks name random rigs, some of them twice and some missing.
     *
     * @param random the random source
     * @param rigs   the rig ids to pick from
     * @return the character
     */
    @NotNull
    private static CharacterContent character(@NotNull final Random random, @NotNull final List<String> rigs) {
        final List<Look> variants = new ArrayList<>();
        for (int index = 0; index < random.nextInt(5); index++) {
            variants.add(look(random, rigs.get(random.nextInt(rigs.size()))));
        }
        return withLooks(look(random, rigs.get(random.nextInt(rigs.size()))), variants);
    }

    /**
     * Makes a layered or sheet look on a rig.
     *
     * @param random the random source
     * @param rig    the rig's id
     * @return the look
     */
    @NotNull
    private static Look look(@NotNull final Random random, @NotNull final String rig) {
        return random.nextBoolean() ? sheet(rig)
                : new Look.Layered(new RigRef(DocumentRef.of(rig)), "base", Map.of(), false);
    }

    /**
     * Makes a sheet look on a rig.
     *
     * @param rig the rig's id
     * @return the look
     */
    @NotNull
    private static Look sheet(@NotNull final String rig) {
        return new Look.Sheet(new RigRef(DocumentRef.of(rig)), AssetRef.of(new UUID(0, 1)));
    }

    /**
     * Makes a character with a base look and variants of other looks.
     *
     * @param base     the base look
     * @param variants the variants' looks
     * @return the character
     */
    @NotNull
    private static CharacterContent withLooks(@NotNull final Look base, @NotNull final List<Look> variants) {
        final List<Variant> list = new ArrayList<>();
        for (int index = 0; index < variants.size(); index++) {
            list.add(new Variant(StableIds.next(), "Variant " + index, Condition.ALWAYS, index, 1,
                    variants.get(index)));
        }
        final CharacterValues values = new CharacterValues(Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.of(new Appearance(base, list)), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());
        return new CharacterContent("someone", List.of(), Optional.empty(), values, List.of(), Map.of(),
                OptionalInt.empty());
    }

    /**
     * A check context over fixed documents and contributions that collects the problems.
     *
     * @param documents  the project's documents
     * @param problems   the problems reported
     * @param extensions the contributions of the project's modules
     */
    private record Context(@NotNull ProjectDocuments documents, @NotNull List<Problem> problems,
                           @NotNull Extensions extensions) implements CheckContext {

        /**
         * Creates a context without contributions.
         *
         * @param documents the project's documents
         * @param problems  the problems reported
         */
        private Context(@NotNull final ProjectDocuments documents, @NotNull final List<Problem> problems) {
            this(documents, problems, Extensions.none());
        }

        /**
         * Returns the project's name.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String project() {
            return "project";
        }

        /**
         * Returns no services.
         *
         * @return no services
         */
        @NotNull
        @Override
        public Services services() {
            return Services.none();
        }

        /**
         * Collects a problem.
         *
         * @param problem the problem
         */
        @Override
        public void report(@NotNull final Problem problem) {
            this.problems.add(problem);
        }
    }
}
