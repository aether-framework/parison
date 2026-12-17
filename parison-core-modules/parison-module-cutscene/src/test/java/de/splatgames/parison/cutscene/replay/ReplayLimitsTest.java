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
package de.splatgames.parison.cutscene.replay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.If;
import de.splatgames.parison.cutscene.api.core.Memory;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.replay.fold.SceneFold;
import de.splatgames.parison.cutscene.replay.fold.SceneOutline;
import de.splatgames.parison.cutscene.replay.fold.SceneSetting;
import de.splatgames.parison.cutscene.replay.fold.TooLargeException;
import de.splatgames.parison.cutscene.replay.time.Timeline;
import de.splatgames.parison.cutscene.replay.time.Timelines;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.stream.IntStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Holds what is sent against the limits, at each limit and one over it, and the answer against a size.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReplayLimitsTest {

    /**
     * Returns a scene as it is sent.
     *
     * @param steps  how many steps it has
     * @param people how many people it has
     * @return the JSON
     */
    @NotNull
    private static ObjectNode sent(final int steps, final int people) {
        final ObjectNode scene = JsonNodeFactory.instance.objectNode();
        final ArrayNode all = scene.putArray("steps");
        IntStream.range(0, steps).forEach(step -> all.addObject());
        final ArrayNode cast = scene.putArray("cast");
        IntStream.range(0, people).forEach(person -> cast.addObject());
        return scene;
    }

    /**
     * Returns as many entries as asked for.
     *
     * @param size how many
     * @param text what each one says
     * @return the entries
     */
    @NotNull
    private static Map<String, String> entries(final int size, @NotNull final String text) {
        final Map<String, String> entries = new HashMap<>();
        IntStream.range(0, size).forEach(entry -> entries.put("e" + entry, text));
        return entries;
    }

    /**
     * Returns steps that lie in each other.
     *
     * @param depth how many
     * @return the scene
     */
    @NotNull
    private static Scene nested(final int depth) {
        final List<SceneStep> steps = new ArrayList<>();
        for (int level = 1; level <= depth; level++) {
            final SceneStep.Builder step = Stage.step("s" + level, CoreSteps.IF, new If(Stage.is(Stage.FLAGS
                    .getFirst())));
            steps.add((level == 1 ? step : step.inside(Stage.inside("s" + (level - 1), If.ELSE))).build());
        }
        return Stage.scene(List.of(), steps.toArray(SceneStep[]::new));
    }

    /**
     * Returns a scene with a memory in which people look different.
     *
     * @param looks    how many do
     * @param variants how many dimensions of the maps it sets
     * @return the scene
     */
    @NotNull
    private static Scene memory(final int looks, final int variants) {
        return Stage.scene(List.of(), Stage.step("then", CoreSteps.MEMORY, new Memory(Optional.empty(),
                Optional.empty(), Optional.empty(), entries(variants, "x"), entries(looks, "young"), Map.of()))
                .build());
    }

    /**
     * Checks a scene that was read.
     *
     * @param scene the scene
     */
    private static void check(@NotNull final Scene scene) {
        ReplayLimits.check(scene, SceneOutline.of(scene, Stage.KINDS));
    }

    @Test
    @DisplayName("a scene of 2,000 steps and 64 people is read, and one more of either is refused in one sentence")
    void refusesBeforeReading() {
        assertThatCode(() -> ReplayLimits.checkSent(List.of(sent(2_000, 64)))).doesNotThrowAnyException();
        assertThatThrownBy(() -> ReplayLimits.checkSent(List.of(sent(2_001, 1)))).isInstanceOf(TooLargeException.class)
                .hasMessage("This scene has 2,001 steps. Up to 2,000 can be timed at once; split it into several "
                        + "scenes");
        assertThatThrownBy(() -> ReplayLimits.checkSent(List.of(sent(1, 65)))).isInstanceOf(TooLargeException.class)
                .hasMessage("This scene has 65 people. Up to 64 can be timed at once; take out who has nothing to do");
    }

    @Test
    @DisplayName("what is sent in all may hold 200,000 values, however they lie in each other")
    void refusesTooManyValues() {
        final ObjectNode large = JsonNodeFactory.instance.objectNode();
        final ArrayNode values = large.putArray("values");
        IntStream.range(0, 199_998).forEach(values::add);
        assertThatCode(() -> ReplayLimits.checkSent(List.of(large))).doesNotThrowAnyException();
        assertThatThrownBy(() -> ReplayLimits.checkSent(List.of(large, JsonNodeFactory.instance.objectNode())))
                .isInstanceOf(TooLargeException.class).hasMessageContaining("200,000");

        ObjectNode deep = JsonNodeFactory.instance.objectNode();
        for (int level = 0; level < 100_000; level++) {
            final ObjectNode around = JsonNodeFactory.instance.objectNode();
            around.set("in", deep);
            deep = around;
        }
        final ObjectNode all = deep;
        assertThatCode(() -> ReplayLimits.checkSent(List.of(all))).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("2,000 answers, 64 places, 2,000 texts and a million characters are taken, and no more")
    void refusesTooMuchTold() {
        final Map<String, String> none = Map.of();
        assertThatCode(() -> ReplayLimits.checkTold(entries(2_000, "a"), entries(64, "x"), entries(2_000,
                "x".repeat(500)))).doesNotThrowAnyException();
        assertThatThrownBy(() -> ReplayLimits.checkTold(entries(2_001, "a"), none, none))
                .isInstanceOf(TooLargeException.class).hasMessageContaining("2,001 answers");
        assertThatThrownBy(() -> ReplayLimits.checkTold(none, entries(65, "x"), none))
                .isInstanceOf(TooLargeException.class).hasMessageContaining("65 places");
        assertThatThrownBy(() -> ReplayLimits.checkTold(none, none, entries(2_001, "x")))
                .isInstanceOf(TooLargeException.class).hasMessageContaining("2,001 texts");
        assertThatThrownBy(() -> ReplayLimits.checkTold(none, none, Map.of("line", "x".repeat(1_000_001))))
                .isInstanceOf(TooLargeException.class).hasMessageContaining("1,000,001 characters");
    }

    @Test
    @DisplayName("8 levels, 64 looks and 64 dimensions are taken, and one more of each is refused")
    void refusesTooDeep() {
        assertThatCode(() -> check(nested(8))).doesNotThrowAnyException();
        assertThatThrownBy(() -> check(nested(9))).isInstanceOf(TooLargeException.class)
                .hasMessageContaining("8 levels");
        assertThatThrownBy(() -> check(nested(90))).isInstanceOf(TooLargeException.class)
                .hasMessageContaining("8 levels");
        assertThatCode(() -> check(memory(64, 64))).doesNotThrowAnyException();
        assertThatThrownBy(() -> check(memory(65, 0))).isInstanceOf(TooLargeException.class)
                .hasMessageContaining("65 looks");
        assertThatThrownBy(() -> check(memory(0, 65))).isInstanceOf(TooLargeException.class)
                .hasMessageContaining("65 dimensions");
    }

    @Test
    @DisplayName("a stored scene is held against the same limits")
    void refusesStoredScenes() {
        final SceneStep[] steps = IntStream.range(0, 2_001).mapToObj(step -> Stage.step("s" + step, CoreSteps.WAIT,
                new Wait(1)).build()).toArray(SceneStep[]::new);
        assertThatThrownBy(() -> check(Stage.scene(List.of(), steps))).isInstanceOf(TooLargeException.class)
                .hasMessageStartingWith("This scene has 2,001 steps.");
        final List<CastMember> cast = IntStream.range(0, 65).mapToObj(who -> Stage.member("p" + who, null)).toList();
        assertThatThrownBy(() -> check(Stage.scene(cast))).isInstanceOf(TooLargeException.class)
                .hasMessageStartingWith("This scene has 65 people.");
    }

    @ParameterizedTest(name = "call {0}")
    @ValueSource(ints = {1, 2, 5, 12, 25})
    @DisplayName("the work stops at once when whoever asked for it is gone, wherever it is")
    void stopsWhenNobodyWaits(final int last) {
        final int[] calls = {0};
        final SceneSetting setting = new SceneSetting(largest(), Stage.KINDS, Stage.WORLD, new Stage.Plain(),
                Services.none(), WorldOverride.EMPTY, Map.of(), () -> {
                    calls[0]++;
                    if (calls[0] >= last) {
                        throw new IllegalStateException("gone");
                    }
                });

        assertThatThrownBy(() -> Timelines.of(SceneFold.of(setting), Map.of(), "test", Map.of(), subject -> true))
                .isInstanceOf(IllegalStateException.class).hasMessage("gone");
        assertThat(calls[0]).isEqualTo(last);
    }

    @Test
    @DisplayName("every step asks whether somebody still waits, when it is played through and when it is timed")
    void asksAtEveryStep() {
        final int[] calls = {0};
        final SceneSetting setting = new SceneSetting(largest(), Stage.KINDS, Stage.WORLD, new Stage.Plain(),
                Services.none(), WorldOverride.EMPTY, Map.of(), () -> calls[0]++);

        final SceneFold fold = SceneFold.of(setting);
        fold.run(Map.of());
        final int played = calls[0];
        assertThat(played).isGreaterThanOrEqualTo(2_000);
        Timelines.of(fold, Map.of(), "test", Map.of(), subject -> true);
        assertThat(calls[0] - 2 * played).isGreaterThanOrEqualTo(2_000);
    }

    @Test
    @DisplayName("the largest scene answers with what changes: less than a kilobyte a step and 40 bytes a person")
    void answerGrowsWithWhatChanges() {
        final Timeline timeline = Timelines.of(Stage.fold(largest()), Map.of(), "test", Map.of(), subject -> true);

        assertThat(timeline.steps()).hasSize(2_000);
        assertThat(timeline.steps().values().stream().map(Timeline.Step::before).mapToInt(change ->
                change.people().map(Map::size).orElse(0) + change.facts().map(Map::size).orElse(0)).max()
                .orElseThrow()).isLessThanOrEqualTo(2);
        assertThat(RecordCodecs.derive(Timeline.class).encodeStart(JsonNodeOps.INSTANCE, timeline).result()
                .orElseThrow().toString().getBytes(StandardCharsets.UTF_8).length).isLessThan(2_000 * 1_024);
    }

    /**
     * Returns a scene with as many steps and people as there may be, who all walk and all start somewhere.
     *
     * @return the scene
     */
    @NotNull
    static Scene largest() {
        final Random random = new Random(11);
        final List<CastMember> cast = IntStream.range(0, 64).mapToObj(who -> Stage.member("p" + who,
                CastStart.at(Stage.cell(who % 11, who / 11)))).toList();
        return Stage.scene(cast, IntStream.range(0, 2_000).mapToObj(step -> Stage.step("s" + step, CoreSteps.WALK,
                Walk.of("p" + random.nextInt(64), Stage.cell(
                        random.nextInt(11), random.nextInt(11)))).build()).toArray(SceneStep[]::new));
    }
}
