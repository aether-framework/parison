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

import de.splatgames.parison.cutscene.api.core.Changes;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.If;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.replay.fold.SceneRun;
import de.splatgames.parison.cutscene.replay.fold.SceneWays;
import de.splatgames.parison.cutscene.replay.time.Timeline;
import de.splatgames.parison.module.api.testing.Seeds;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Compares the replay with {@link SlowModel} on random scenes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReplayModelTest {

    /**
     * How many scenes are made up for each seed.
     */
    private static final int SCENES = 300;

    /**
     * Returns the seeds.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 11L, 23L, 47L, 101L, 211L, 307L, 401L, 503L);
    }

    /**
     * Returns the answers a scene is played with: some that are offered, some that are not, else none.
     *
     * @param scene  the scene
     * @param random where the numbers come from
     * @return the answers by the steps that ask
     */
    @NotNull
    static Map<String, String> answers(@NotNull final Scene scene, @NotNull final Random random) {
        final Map<String, String> answers = new HashMap<>();
        for (final SceneStep step : scene.steps()) {
            if (random.nextBoolean()) {
                answers.put(step.id(), random.nextInt(4) == 0 ? If.ELSE : "a" + random.nextInt(3));
            }
        }
        return answers;
    }

    /**
     * Tells whether nothing in a scene stays after a memory.
     *
     * @param scene the scene
     * @return whether no change in it lasts
     */
    private static boolean isNothingLasting(@NotNull final Scene scene) {
        return scene.steps().stream().flatMap(step -> step.payload().stream())
                .filter(payload -> payload.type().equals(CoreSteps.CHANGE.payload()))
                .flatMap(payload -> CoreSteps.CHANGE.read(payload).stream()).noneMatch(Changes::lasts);
    }

    /**
     * Compares the state around every step.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the state after a step is the same whether one plays up to it, jumps to it or skips the scene")
    void stateIsWhatTheModelSays(final long seed) {
        final Random random = new Random(seed);
        int compared = 0;
        for (int number = 0; number < SCENES; number++) {
            final Scene scene = RandomScene.of(random, 3 + random.nextInt(14), true);
            final Map<String, String> answers = answers(scene, random);
            final SlowModel model = new SlowModel(scene, answers);
            final SceneRun run = Stage.fold(scene).run(answers);
            final String what = "scene " + number + " " + Stage.text(scene) + answers;

            assertThat(reached(run)).as(what).isEqualTo(model.before.keySet());
            model.before.forEach((step, moment) -> assertThat(Stage.written(run.steps().get(step).before()))
                    .as("before " + step + " in " + what).isEqualTo(moment));
            model.behind.forEach((step, moment) -> assertThat(Stage.written(run.steps().get(step).after()))
                    .as("after " + step + " in " + what).isEqualTo(moment));
            assertThat(Stage.written(run.after())).as("after " + what).isEqualTo(model.after);
            // Jumping to a step needs nothing of what comes later.
            final int last = random.nextInt(scene.steps().size());
            final SceneStep jump = scene.steps().get(last);
            final SceneRun cut = Stage.fold(scene.toBuilder().steps(scene.steps().subList(0, last + 1)).build())
                    .run(answers);
            assertThat(cut.steps().get(jump.id()).before()).as("jump to " + jump.id() + " in " + what)
                    .isEqualTo(run.steps().get(jump.id()).before());
            compared += model.before.size();
        }
        assertThat(compared).isGreaterThan(SCENES * 2);
    }

    /**
     * Returns the steps a run reaches.
     *
     * @param run the run
     * @return their ids
     */
    @NotNull
    private static Set<String> reached(@NotNull final SceneRun run) {
        return run.steps().entrySet().stream().filter(step -> step.getValue().reached()).map(Map.Entry::getKey)
                .collect(Collectors.toSet());
    }

    /**
     * Checks every memory.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("after a memory everything is as it was before, on every way through it")
    void memoryRestoresEverything(final long seed) {
        final Random random = new Random(seed);
        int memories = 0;
        for (int number = 0; number < SCENES * 2; number++) {
            final Scene scene = RandomScene.of(random, 12, true);
            if (!isNothingLasting(scene)) {
                continue;
            }
            final SceneRun run = Stage.fold(scene).run(answers(scene, random));
            for (final SceneStep step : scene.steps()) {
                if (step.payload().orElseThrow().type().equals(CoreSteps.MEMORY.payload())) {
                    memories++;
                    assertThat(Stage.written(run.steps().get(step.id()).after())).as(step.id() + " in "
                            + Stage.text(scene)).isEqualTo(Stage.written(run.steps().get(step.id()).before()));
                }
            }
        }
        assertThat(memories).isGreaterThan(50);
    }

    /**
     * Compares all ways at once with every single one.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("all ways together know before each step and afterward exactly what the single ways lead to")
    void waysAreAllWays(final long seed) {
        final Random random = new Random(seed);
        int several = 0;
        for (int number = 0; number < SCENES; number++) {
            final Scene scene = RandomScene.of(random, 3 + random.nextInt(12), false);
            final List<SlowModel> single = every(scene);
            final SceneWays ways = Stage.fold(scene).ways();

            assertThat(ways.isComplete()).isTrue();
            for (final SceneStep step : scene.steps()) {
                final List<Map<String, String>> before = single.stream().map(way -> way.before.get(step.id()))
                        .filter(way -> way != null).toList();
                final String what = step.id() + " in scene " + number + " " + Stage.text(scene);
                assertThat(ways.isReached(step.id())).as(what).isEqualTo(!before.isEmpty());
                Stage.things().forEach((name, thing) -> assertThat(ways.before(step.id(), thing).stream()
                        .map(value -> Stage.written(thing, value)).collect(Collectors.toSet()))
                        .as(name + " before " + what)
                        .isEqualTo(before.stream().map(way -> way.get(name)).collect(Collectors.toSet())));
            }
            Stage.things().forEach((name, thing) -> assertThat(ways.after(thing).stream()
                    .map(value -> Stage.written(thing, value)).collect(Collectors.toSet()))
                    .as(name + " after " + Stage.text(scene))
                    .isEqualTo(single.stream().map(way -> way.after.get(name)).collect(Collectors.toSet())));
            several += single.size() > 2 ? 1 : 0;
        }
        assertThat(several).isGreaterThan(SCENES / 20);
    }

    /**
     * Plays every way through a scene.
     *
     * @param scene the scene
     * @return the ways
     */
    @NotNull
    private static List<SlowModel> every(@NotNull final Scene scene) {
        final List<SlowModel> all = new ArrayList<>();
        final List<int[]> picks = new ArrayList<>();
        do {
            final int[] next = {0};
            all.add(new SlowModel(scene, (step, open) -> {
                if (next[0] == picks.size()) {
                    picks.add(new int[]{0, open.size()});
                }
                return open.get(picks.get(next[0]++)[0]);
            }));
            while (!picks.isEmpty() && ++picks.getLast()[0] == picks.getLast()[1]) {
                picks.removeLast();
            }
        } while (!picks.isEmpty());
        return all;
    }

    /**
     * Swaps neighbors that do not touch the same.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("steps that start with the same step start at the same times in whatever order they were merged")
    void mergedOrderDoesNotMatter(final long seed) {
        final Random random = new Random(seed);
        for (int number = 0; number < SCENES; number++) {
            final List<SceneStep> together = new ArrayList<>(MergedSteps.of(random));
            final SceneStep first = together.getFirst();
            final SceneStep last = together.getLast();
            final Timeline one = Stage.time(Stage.scene(MergedSteps.cast(), together.toArray(SceneStep[]::new)),
                    Map.of());
            final List<SceneStep> middle = new ArrayList<>(together.subList(1, together.size() - 1));
            Collections.shuffle(middle, random);
            middle.addFirst(first);
            middle.add(last);
            final Timeline other = Stage.time(Stage.scene(MergedSteps.cast(), middle.toArray(SceneStep[]::new)),
                    Map.of());

            final Set<String> ids = new HashSet<>(one.order());
            assertThat(ids).hasSize(together.size());
            ids.forEach(id -> {
                assertThat(other.steps().get(id).from()).as("start of " + id).isEqualTo(one.steps().get(id).from());
                assertThat(other.steps().get(id).to()).as("end of " + id).isEqualTo(one.steps().get(id).to());
                assertThat(other.steps().get(id).waitsFor()).as("what " + id + " waits for")
                        .isEqualTo(one.steps().get(id).waitsFor());
            });
            assertThat(Whole.after(other)).isEqualTo(Whole.after(one));
        }
    }
}
