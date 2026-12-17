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

import de.splatgames.parison.cutscene.api.core.Camera;
import de.splatgames.parison.cutscene.api.core.Changes;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.Memory;
import de.splatgames.parison.cutscene.api.core.Place;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.scene.StepStart;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.cutscene.replay.fold.SceneFold;
import de.splatgames.parison.cutscene.replay.fold.SceneSetting;
import de.splatgames.parison.cutscene.replay.time.ReadingSpeed;
import de.splatgames.parison.cutscene.replay.time.Timeline;
import de.splatgames.parison.cutscene.replay.time.Timelines;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.npc.api.speech.Line;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.FactKey;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

/**
 * Tells single times and what stands in their place where nobody can tell them, on the ways of real maps.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TimelinesTest {

    /**
     * Mira in the second column of the second row, and Jon beside her.
     */
    @NotNull
    private static final List<CastMember> CAST = List.of(Stage.member("mira", CastStart.at(Stage.cell(1, 1))),
            Stage.member("jon", CastStart.at(Stage.cell(1, 2))));

    /**
     * Times a scene on a map.
     *
     * @param ground the map
     * @param scene  the scene
     * @param seen   tells which facts the person may know
     * @return the timeline
     */
    @NotNull
    private static Timeline time(@NotNull final Ground ground, @NotNull final Scene scene,
                                 @NotNull final Predicate<String> seen) {
        return Timelines.of(SceneFold.of(SceneSetting.of(scene, Stage.KINDS, Stage.WORLD, ground)), Map.of(), "test",
                Map.of(), seen);
    }

    /**
     * Returns an open map.
     *
     * @param walls its walls
     * @return the map
     */
    @NotNull
    private static Ground village(@NotNull final MapObject... walls) {
        return RealMaps.village("orthogonal", 20, 10, List.of(walls));
    }

    /**
     * Returns a step in which Mira walks.
     *
     * @param id its id
     * @param x  the column she walks to
     * @param y  the row she walks to
     * @return the step
     */
    @NotNull
    private static SceneStep.Builder walk(@NotNull final String id, final int x, final int y) {
        return Stage.step(id, CoreSteps.WALK, Walk.of("mira", Stage.cell(x, y)));
    }

    /**
     * Returns a step that waits.
     *
     * @param id     its id
     * @param millis how long
     * @return the step
     */
    @NotNull
    private static SceneStep.Builder pause(@NotNull final String id, final int millis) {
        return Stage.step(id, CoreSteps.WAIT, new Wait(millis));
    }

    /**
     * Returns a known time.
     *
     * @param stretch the stretch
     * @param millis  the milliseconds
     * @return the time
     */
    @NotNull
    private static Timeline.Time at(final int stretch, final long millis) {
        return new Timeline.Time(true, Optional.of(stretch), Optional.of(millis), Optional.empty(), Optional.empty());
    }

    @Test
    @DisplayName("somebody without a pace walks four cells a second, around a wall, and the answer says so")
    void walksAroundAWall() {
        final Timeline timeline = time(village(RealMaps.wall(1, 3, 0, 1, 3)), Stage.scene(CAST,
                walk("free", 1, 3).build(), walk("around", 5, 1).build()), subject -> true);

        final Timeline.Step free = timeline.steps().get("free");
        assertThat(free.to()).isEqualTo(at(0, 500));
        assertThat(free.assumes()).contains("pace");
        final Timeline.Step around = timeline.steps().get("around");
        assertThat(around.from()).isEqualTo(at(0, 500));
        // Four cells straight and one across a corner, which is never cut at the wall.
        assertThat(around.length().millis()).contains(1_354L);
        assertThat(around.route().orElseThrow()).startsWith(new Timeline.Point(24, 56))
                .endsWith(new Timeline.Point(88, 24));
        assertThat(around.route().orElseThrow()).noneMatch(point -> point.x() > 48 && point.x() < 64
                && point.y() < 48);
        assertThat(Whole.after(timeline).people().get("mira").at()).contains(new Timeline.Point(88, 24));
    }

    @Test
    @DisplayName("on an isometric map the first cell lies half the height to the right, and a step is measured on it")
    void walksOnAnIsometricMap() {
        final Timeline timeline = time(RealMaps.village("isometric", 20, 10, List.of()), Stage.scene(CAST,
                walk("walk", 4, 1).build()), subject -> true);

        // 10 rows put the first cell's corner at 80; three cells along a row go 24 right and 12 down.
        assertThat(timeline.start().people().get("mira").at()).contains(new Timeline.Point(80, 12));
        assertThat(Whole.after(timeline).people().get("mira").at()).contains(new Timeline.Point(104, 24));
        assertThat(timeline.steps().get("walk").length().millis())
                .contains(Math.round(Math.hypot(24, 12) / 64 * 1_000));
    }

    @Test
    @DisplayName("a blocked way has no length, says how far one gets, and nobody knows where they are then")
    void blockedWay() {
        final Timeline timeline = time(village(RealMaps.wall(1, 10, 0, 1, 10)), Stage.scene(CAST,
                Stage.step("walk", CoreSteps.WALK, Walk.of("mira", Stage.cell(15, 1)).blocked(Walk.STOP)).build(),
                pause("later", 100).build(), pause("beside", 300).start(StepStart.with("walk")).build()),
                subject -> true);

        final Timeline.Step walk = timeline.steps().get("walk");
        assertThat(walk.length()).isEqualTo(new Timeline.Length(false, Optional.empty(), Optional.of("no-way"),
                Optional.of("walk")));
        assertThat(walk.blocked()).contains(new Timeline.Point(152, 24));
        assertThat(timeline.steps().get("later").from()).isEqualTo(new Timeline.Time(false, Optional.of(0),
                Optional.empty(), Optional.of("no-way"), Optional.of("walk")));
        assertThat(timeline.steps().get("beside").to()).isEqualTo(at(0, 300));
        assertThat(Whole.after(timeline).people().get("mira").where()).isEqualTo("unknown");
        assertThat(Whole.after(timeline).people().get("jon").where()).isEqualTo("here");
    }

    @Test
    @DisplayName("a line ends when the player goes on, and what follows starts at 0 of the next stretch")
    void lineWaitsForThePlayer() {
        final Scene scene = Stage.scene(CAST, pause("first", 700).build(),
                Stage.step("line", CoreSteps.LINE, Line.builder().speaker("mira").build()).build(),
                pause("last", 200).build());
        final Timeline timeline = Timelines.of(Stage.fold(scene), Map.of(), "test",
                Map.of("line", ReadingSpeed.USUAL.millis("A line of exactly thirty chars")), subject -> true);

        final Timeline.Step line = timeline.steps().get("line");
        assertThat(line.from()).isEqualTo(at(0, 700));
        assertThat(line.length().why()).contains("player");
        assertThat(line.reading()).contains(2_000L);
        assertThat(timeline.steps().get("last").from()).isEqualTo(at(1, 0));
        assertThat(timeline.stretches()).hasSize(2);
        assertThat(timeline.stretches().get(1).length().millis()).contains(200L);
    }

    @Test
    @DisplayName("a step of a module that is off makes only the times behind it unknown")
    void foreignStep() {
        final Timeline timeline = Stage.time(Stage.scene(CAST, pause("before", 300).build(),
                Stage.foreign("dance").build(), pause("beside", 400).start(StepStart.after("before")).build(),
                pause("behind", 100).build(),
                Stage.step("line", CoreSteps.LINE, Line.builder().build()).build(), pause("fresh", 100).build()),
                Map.of());

        assertThat(timeline.steps().get("before").to()).isEqualTo(at(0, 300));
        assertThat(timeline.steps().get("dance").length().why()).contains("module-off");
        assertThat(timeline.steps().get("beside").to()).isEqualTo(at(0, 700));
        assertThat(timeline.steps().get("behind").from().why()).contains("module-off");
        assertThat(timeline.steps().get("behind").from().step()).contains("dance");
        assertThat(timeline.steps().get("fresh").from()).isEqualTo(at(1, 0));
    }

    @Test
    @DisplayName("two steps that move the same person do not overlap, and the second one names the first")
    void samePersonWaits() {
        final Timeline timeline = Stage.time(Stage.scene(CAST,
                Stage.step("walk", CoreSteps.WALK, Walk.of("mira", Stage.cell(5, 1)).pace(64)).build(),
                Stage.step("jump", CoreSteps.PLACE, new Place("mira", Stage.cell(0, 0), Optional.empty()))
                        .start(StepStart.with("walk")).length(0).build()), Map.of());

        assertThat(timeline.steps().get("jump").from()).isEqualTo(at(0, 1_000));
        assertThat(timeline.steps().get("jump").waitsFor()).containsExactly("walk");
        assertThat(Whole.after(timeline).people().get("mira").at()).contains(new Timeline.Point(0, 0));
    }

    @Test
    @DisplayName("somebody gets times and reasons, but no name and no place of a map or a fact they may not see")
    void hidesWhatThePersonMayNotSee() {
        final Scene scene = Stage.scene(List.of(CAST.getFirst(),
                        Stage.member("bo", CastStart.at(Spot.cell(Stage.CAVE, 77, 78)))),
                pause("first", 300).build(),
                Stage.step("hidden", CoreSteps.WALK, Walk.of("bo", Spot.cell(Stage.CAVE, 79, 78)).pace(50)).build(),
                Stage.step("look", CoreSteps.CAMERA, new Camera(Optional.of(Spot.cell(Stage.CAVE, 77, 78)),
                        Optional.empty())).length(0).build(),
                Stage.step("secret", CoreSteps.CHANGE, Changes.of(List.of(
                        Effect.fact(FactKey.count("core.items:held", "ring-of-doom"), Effect.Change.SET,
                                new IntegerValue(1)),
                        Effect.fact(FactKey.count("core.items:held", "carrot"), Effect.Change.SET,
                                new IntegerValue(4))))).length(0).build(),
                Stage.step("then", CoreSteps.MEMORY, new Memory(Optional.empty(), Optional.empty(),
                        Optional.of(Stage.CAVE), Map.of(), Map.of(), Map.of())).length(0).build(),
                pause("inside", 100).inside(Stage.inside("then", Memory.INSIDE)).build());
        final Timeline timeline = time(village(), scene, "carrot"::equals);

        final String answer = RecordCodecs.derive(Timeline.class).encodeStart(JsonNodeOps.INSTANCE, timeline).result()
                .orElseThrow().toString();
        assertThat(answer).doesNotContain("cave", "ring-of-doom", "77", "78", "79").contains("carrot");
        assertThat(timeline.steps().get("first").to()).isEqualTo(at(0, 300));
        assertThat(timeline.steps().get("hidden").length().why()).contains("no-map");
        assertThat(Whole.before(timeline).get("inside").map()).isEmpty();
        assertThat(Whole.after(timeline).map()).contains("village");
    }

    @Test
    @Timeout(value = 20, unit = TimeUnit.SECONDS)
    @DisplayName("500 steps with people who walk over a map of 720 by 480 cells with 5,000 walls are timed at once")
    void longScene() {
        final Timeline timeline = time(largeVillage(), longScene(new Random(5)), subject -> true);

        assertThat(timeline.steps()).hasSize(500);
        assertThat(timeline.steps().values().stream().filter(step -> step.length().known()).count())
                .isGreaterThan(200);
    }

    /**
     * Returns a map as large as the largest one people draw.
     *
     * @return the map
     */
    @NotNull
    static Ground largeVillage() {
        final Random random = new Random(7);
        final List<MapObject> walls = new ArrayList<>();
        for (int number = 1; number <= 5_000; number++) {
            walls.add(RealMaps.wall(number, random.nextInt(710), random.nextInt(470), 1 + random.nextInt(6),
                    1 + random.nextInt(4)));
        }
        return RealMaps.village("orthogonal", 720, 480, walls);
    }

    /**
     * Returns a scene in which six people walk around within a part of the map, look and talk.
     *
     * @param random where the numbers come from
     * @return the scene
     */
    @NotNull
    static Scene longScene(@NotNull final Random random) {
        final List<CastMember> cast = new ArrayList<>();
        for (int who = 0; who < 6; who++) {
            cast.add(Stage.member("p" + who, CastStart.at(Stage.cell(300 + who * 3, 200))));
        }
        final List<SceneStep> steps = new ArrayList<>();
        for (int number = 0; number < 500; number++) {
            final String who = "p" + random.nextInt(6);
            final SceneStep.Builder step = random.nextInt(4) == 0
                    ? Stage.step("s" + number, CoreSteps.LINE, Line.builder().speaker(who).build())
                    : Stage.step("s" + number, CoreSteps.WALK, Walk.of(who, Stage.cell(290 + random.nextInt(40),
                            190 + random.nextInt(30))));
            if (number > 0 && random.nextInt(3) == 0) {
                step.start(StepStart.with("s" + (number - 1)));
            }
            steps.add(step.build());
        }
        return Stage.scene(cast, steps.toArray(SceneStep[]::new));
    }
}
