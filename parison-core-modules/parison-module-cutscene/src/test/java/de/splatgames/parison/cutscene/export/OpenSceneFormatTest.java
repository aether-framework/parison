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

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.replay.RandomScenes;
import de.splatgames.parison.cutscene.step.CoreStepKinds;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.module.api.check.Place;
import de.splatgames.parison.module.api.check.Problem;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.npc.api.speech.TextSlot;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;

/**
 * The open format writes every scene as it is: nothing a scene holds goes missing without a refusal or a problem that
 * names the step, the same scene gives the same bytes whatever order the kinds were loaded in, and only what no game
 * could play is refused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OpenSceneFormatTest {

    /**
     * The core kinds of steps.
     */
    @NotNull
    private static final KnownSteps CORE = KnownSteps.of(CoreStepKinds::all);

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 17L, 31L, 59L, 101L, 227L, 313L, 419L, 521L);
    }

    /**
     * The festival keeps every step, also the one of a module that is off, whose data is written as stored.
     */
    @Test
    @DisplayName("every step of the festival is written, the unknown one as stored")
    void festival() {
        final Scene scene = Exports.golden("festival");
        final JsonNode written = Exports.export(scene, CORE).scene();
        assertThat(written.path("format").asString()).isEqualTo("parison.scene");
        assertThat(ids(written)).containsExactlyInAnyOrderElementsOf(stored(scene));
        final JsonNode rockets = step(written, "0193b0a0-0000-7000-8000-000000000a09");
        assertThat(rockets.path("kind").asString()).isEqualTo("acme.fireworks:rockets");
        assertThat(rockets.path("data").path("rockets").asInt()).isEqualTo(12);
        assertThat(rockets.path("changes").asString()).isEqualTo("unknown");
        assertThat(problem(written, "kind-unknown").path("steps").toString())
                .contains("0193b0a0-0000-7000-8000-000000000a09");
        assertThat(written.path("adds").toString()).contains("acme.fireworks:rockets");
        final JsonNode choice = step(written, "0193b0a0-0000-7000-8000-000000000a05");
        assertThat(choice.path("outcomes").get(0).path("steps").get(0).path("id").asString())
                .isEqualTo("0193b0a0-0000-7000-8000-000000000a06");
    }

    /**
     * The bytes do not depend on the order the kinds were loaded in, nor on the order the check reported in.
     */
    @Test
    @DisplayName("the same scene gives the same bytes whatever the loading order")
    void sameBytes() {
        final Scene scene = Exports.golden("festival");
        final List<StepKind> reversed = new ArrayList<>(CoreStepKinds.all());
        Collections.reverse(reversed);
        final List<Problem> found = List.of(
                Problem.warning("never-plays", place("0193b0a0-0000-7000-8000-000000000a08"), "never"),
                Problem.info("ways-unchecked", Place.of(DocumentRef.of("d")), "ways"));
        final List<Problem> shuffled = new ArrayList<>(found);
        Collections.reverse(shuffled);
        final Exports.Result first = Exports.export(scene, CORE, Map.of(), found);
        final Exports.Result second = Exports.export(Exports.golden("festival"), KnownSteps.of(() -> reversed),
                Map.of(), shuffled);
        assertThat(second.files()).isEqualTo(first.files());
    }

    /**
     * Random scenes lose nothing: every stored step is written once, every text has its words or a problem names
     * its step, and every problem names where it is.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("random scenes lose no step and no text silently")
    void random(final long seed) {
        final Random random = new Random(seed);
        final Scene scene = RandomScenes.of(random, 40, true);
        final Map<String, Map<String, String>> words = new HashMap<>();
        final String owner = ProjectNames.owner(scene, "Scene");
        final List<String[]> texts = new ArrayList<>();
        for (final SceneStep step : scene.steps()) {
            step.payload().flatMap(CORE::reading).ifPresent(kind -> {
                for (final TextSlot slot : kind.texts(step.payload().get())) {
                    final String key = owner + ".step." + step.id() + "." + slot.name();
                    texts.add(new String[] {step.id(), key});
                    if (random.nextBoolean()) {
                        words.put(key, Map.of("en", "Hello " + step.id(), "de", "Hallo"));
                    }
                }
            });
        }
        final Exports.Result result = Exports.export(scene, CORE, words, List.of());
        final JsonNode written = result.scene();
        assertThat(ids(written)).as("seed %d", seed).containsExactlyInAnyOrderElementsOf(stored(scene));
        final String english = result.files().contains("strings/en.json") ? result.files().text("strings/en.json")
                : "{}";
        final JsonNode strings = Exports.JSON.readTree(english);
        for (final String[] text : texts) {
            if (!strings.has(text[1])) {
                assertThat(stepsOf(written, "text-missing")).as("text %s of seed %d", text[1], seed)
                        .contains(text[0]);
            }
        }
        for (final JsonNode problem : written.path("problems")) {
            assertThat(problem.path("steps").isEmpty() && problem.path("place").asString().isEmpty())
                    .as("problem %s names where it is", problem).isFalse();
            assertThat(problem.path("message").path("de").asString()).isNotBlank();
            assertThat(problem.path("message").path("ja").asString()).isNotBlank();
        }
        for (final JsonNode lost : written.path("lost")) {
            assertThat(stepsOf(written, "step-lost")).contains(lost.path("id").asString());
        }
        result.refusal().ifPresent(refusal -> assertThat(stored(scene))
                .anyMatch(id -> refusal.reason().text().contains(id)));
    }

    /**
     * A line nobody in the cast says is refused, and the reason names the step, in three languages.
     */
    @Test
    @DisplayName("a line without a known speaker is refused")
    void speaker() {
        final Scene scene = Scene.builder("test").cast(List.of(CastMember.of(Participant.extra("mira", "Mira"))))
                .steps(List.of(SceneStep.builder("said", CoreSteps.LINE.step(Line.builder().speaker("ghost").build()))
                        .build(), SceneStep.builder("nobody", CoreSteps.LINE.step(Line.builder().build())).build(),
                        SceneStep.builder("fine", CoreSteps.LINE.step(Line.builder().speaker("mira").build()))
                                .build())).build();
        final Exports.Result result = Exports.export(scene, CORE);
        assertThat(result.refusal()).isPresent();
        final String reason = result.refusal().get().reason().text();
        assertThat(reason).contains("said").contains("nobody").doesNotContain("fine");
        assertThat(result.refusal().get().reason().in("de")).contains("said");
        assertThat(result.refusal().get().reason().in("ja")).contains("nobody");
    }

    /**
     * A step that needs a place and has none is refused; a place beside somebody is fine.
     */
    @Test
    @DisplayName("a step without its place is refused")
    void place() {
        final ContributedPayload nowhere = ContributedPayload.CODEC.parse(JsonNodeOps.INSTANCE, Exports.JSON.readTree(
                "{\"$payload\":\"core.cutscene:walk\",\"version\":1,\"data\":{\"who\":\"mira\"}}")).result()
                .orElseThrow();
        final Scene scene = Scene.builder("test").cast(List.of(CastMember.of(Participant.extra("mira", "Mira"))))
                .steps(List.of(SceneStep.builder("lost-way", nowhere).build(),
                        SceneStep.builder("beside", CoreSteps.WALK.step(Walk.of("mira", Spot.near("player"))))
                                .build())).build();
        final Exports.Result result = Exports.export(scene, CORE);
        assertThat(result.refusal()).isPresent();
        assertThat(result.refusal().get().reason().text()).contains("lost-way").doesNotContain("beside");
    }

    /**
     * A scene without a map, where everybody walks beside somebody, is written without a refusal.
     */
    @Test
    @DisplayName("a scene without a map is written")
    void noMap() {
        final Scene scene = Scene.builder("test").cast(List.of(CastMember.of(Participant.extra("mira", "Mira"))))
                .steps(List.of(SceneStep.builder("beside", CoreSteps.WALK.step(Walk.of("mira", Spot.near("player"))))
                        .build())).build();
        final Exports.Result result = Exports.export(scene, CORE);
        assertThat(result.refusal()).isEmpty();
        assertThat(ids(result.scene())).containsExactly("beside");
    }

    /**
     * A scene whose ids were all given new keeps none of the old ones anywhere in its files.
     */
    @Test
    @DisplayName("a scene with new ids keeps no old id")
    void newIds() {
        final String stored = Exports.stored("festival").toString();
        final Matcher matcher = Pattern.compile("0193b0a0-0000-7000-8000-000000000a[0-9a-f]{2}").matcher(stored);
        final Set<String> old = new HashSet<>();
        while (matcher.find()) {
            old.add(matcher.group());
        }
        String renewed = stored;
        for (final String id : old) {
            renewed = renewed.replace(id, "0198ffff-0000-7000-8000-000000000" + id.substring(id.length() - 3));
        }
        final Exports.Result result = Exports.export(Exports.read(Exports.JSON.readTree(renewed)), CORE);
        for (final String path : result.files().paths()) {
            final String text = result.files().text(path);
            assertThat(old).noneMatch(text::contains);
        }
        assertThat(old).hasSizeGreaterThan(5);
    }

    /**
     * Returns the place of a step.
     *
     * @param id the id of the step
     * @return the place
     */
    @NotNull
    private static Place place(@NotNull final String id) {
        return Place.of(DocumentRef.of("d"),
                DocumentPath.ROOT.property("steps").element(id));
    }

    /**
     * Returns the ids of every stored step.
     *
     * @param scene the scene
     * @return the ids
     */
    @NotNull
    private static List<String> stored(@NotNull final Scene scene) {
        return scene.steps().stream().map(SceneStep::id).toList();
    }

    /**
     * Returns the ids of every written step, in the tree and apart.
     *
     * @param written the scene file
     * @return the ids, once for every time they are written
     */
    @NotNull
    static List<String> ids(@NotNull final JsonNode written) {
        final List<String> ids = new ArrayList<>();
        collect(written.path("steps"), ids);
        collect(written.path("lost"), ids);
        return ids;
    }

    /**
     * Collects the ids of steps and the steps in their outcomes.
     *
     * @param steps the steps
     * @param ids   takes the ids
     */
    private static void collect(@NotNull final JsonNode steps, @NotNull final List<String> ids) {
        for (final JsonNode step : steps) {
            ids.add(step.path("id").asString());
            for (final JsonNode outcome : step.path("outcomes")) {
                collect(outcome.path("steps"), ids);
            }
        }
    }

    /**
     * Finds a written step.
     *
     * @param written the scene file
     * @param id      its id
     * @return the step
     */
    @NotNull
    static JsonNode step(@NotNull final JsonNode written, @NotNull final String id) {
        final List<JsonNode> found = new ArrayList<>();
        find(written.path("steps"), id, found);
        find(written.path("lost"), id, found);
        assertThat(found).as("step %s", id).hasSize(1);
        return found.getFirst();
    }

    /**
     * Finds steps by id in a tree.
     *
     * @param steps the steps
     * @param id    the id
     * @param found takes the steps
     */
    private static void find(@NotNull final JsonNode steps, @NotNull final String id,
                             @NotNull final List<JsonNode> found) {
        for (final JsonNode step : steps) {
            if (step.path("id").asString().equals(id)) {
                found.add(step);
            }
            for (final JsonNode outcome : step.path("outcomes")) {
                find(outcome.path("steps"), id, found);
            }
        }
    }

    /**
     * Returns the first problem of a code.
     *
     * @param written the scene file
     * @param code    the code
     * @return the problem
     */
    @NotNull
    private static JsonNode problem(@NotNull final JsonNode written, @NotNull final String code) {
        for (final JsonNode problem : written.path("problems")) {
            if (problem.path("code").asString().equals(code)) {
                return problem;
            }
        }
        throw new AssertionError("no problem " + code + " in " + written.path("problems"));
    }

    /**
     * Returns every step the problems of a code name.
     *
     * @param written the scene file
     * @param code    the code
     * @return the ids of the steps
     */
    @NotNull
    private static List<String> stepsOf(@NotNull final JsonNode written, @NotNull final String code) {
        final List<String> steps = new ArrayList<>();
        for (final JsonNode problem : written.path("problems")) {
            if (problem.path("code").asString().equals(code)) {
                problem.path("steps").forEach(step -> steps.add(step.asString()));
            }
        }
        return steps;
    }
}
