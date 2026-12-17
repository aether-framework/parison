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
import de.splatgames.parison.cutscene.api.core.End;
import de.splatgames.parison.cutscene.api.core.SoundStart;
import de.splatgames.parison.cutscene.api.core.SoundStop;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.CastStart;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.StepStart;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.cutscene.replay.fold.SceneFold;
import de.splatgames.parison.cutscene.replay.fold.SceneSetting;
import de.splatgames.parison.cutscene.replay.time.Timeline;
import de.splatgames.parison.cutscene.replay.time.Timelines;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import de.splatgames.parison.module.api.service.ServiceDefinition;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.npc.api.Attendance;
import de.splatgames.parison.npc.api.NpcApi;
import de.splatgames.parison.npc.api.Whereabout;
import de.splatgames.parison.npc.api.Whereabouts;
import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.schedule.Facing;
import de.splatgames.parison.npc.api.schedule.day.Assumptions;
import de.splatgames.parison.npc.api.schedule.day.Position;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.npc.api.speech.Participant;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.effect.WorldOverride;
import de.splatgames.parison.world.api.settings.VariantBinding;
import de.splatgames.parison.world.api.settings.VariantSource;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tells what stands in the place of a number nobody can give, and what is said of sounds, looks and the end.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TimelineReasonsTest {

    /**
     * Mira in the second column of the second row.
     */
    @NotNull
    private static final List<CastMember> CAST = List.of(Stage.member("mira", CastStart.at(Stage.cell(1, 1))));

    /**
     * Times a scene.
     *
     * @param ground   the maps
     * @param services what the other modules say
     * @param world    the world
     * @param scene    the scene
     * @return the timeline
     */
    @NotNull
    private static Timeline time(@NotNull final Ground ground, @NotNull final Services services,
                                 @NotNull final World world, @NotNull final Scene scene) {
        return Timelines.of(SceneFold.of(new SceneSetting(scene, Stage.KINDS, world, ground, services,
                WorldOverride.EMPTY, Map.of(), () -> { })), Map.of(), "test", Map.of(), subject -> true);
    }

    /**
     * Returns a step in which Mira walks one cell.
     *
     * @param pace how many pixels she walks in a second
     * @return the step
     */
    @NotNull
    private static SceneStep walk(final double pace) {
        return Stage.step("walk", CoreSteps.WALK, Walk.of("mira", Stage.cell(2, 1)).pace(pace)).build();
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

    @Test
    @DisplayName("a way on a map whose grid nobody can walk yet says so, and one on a missing map says that")
    void gridThatCannotBeWalked() {
        final Scene scene = Stage.scene(CAST, walk(64));

        assertThat(time(RealMaps.village("staggered", 9, 9, List.of()), Services.none(), Stage.WORLD, scene).steps()
                .get("walk").length().why()).contains("map-shape");
        assertThat(time(Ground.NONE, Services.none(), Stage.WORLD, scene).steps().get("walk").length().why())
                .contains("no-map");
    }

    @Test
    @DisplayName("a length of a day is told, and anything longer is called too long and never a number")
    void tooLong() {
        final Timeline day = Stage.time(Stage.scene(CAST, pause("wait", 1).length(86_400_000).build()), Map.of());
        assertThat(day.end().millis()).contains(86_400_000L);

        for (final SceneStep step : List.of(walk(1e-300), walk(Double.MIN_VALUE), walk(0.0001),
                pause("walk", 1).length(86_400_001).build(), pause("walk", Integer.MAX_VALUE).build())) {
            final Timeline timeline = Stage.time(Stage.scene(CAST, step, pause("behind", 5).build()), Map.of());
            assertThat(timeline.steps().get("walk").length().why()).as(step.toString()).contains("too-long");
            assertThat(timeline.steps().get("walk").length().millis()).isEmpty();
            assertThat(timeline.steps().get("behind").from().why()).contains("too-long");
            assertThat(timeline.end().millis()).isEmpty();
            assertThat(timeline.stretches().getFirst().length().why()).contains("too-long");
        }
    }

    @Test
    @DisplayName("whoever's day puts them on a map the person may not see is missing, and not said to be anywhere")
    void dayOnAHiddenMap() {
        final CharacterRef character = CharacterRef.of("0198d0c0-0000-7000-8000-0000000000aa");
        final CastMember mira = CastMember.of(Participant.character("mira", character)).from(CastStart.BY_DAY);

        final Ground ground = RealMaps.village("orthogonal", 9, 9, List.of());
        final Timeline.Person hidden = time(ground, day(Stage.CAVE), Stage.WORLD, Stage.scene(List.of(mira))).start()
                .people().get("mira");
        assertThat(hidden).isEqualTo(time(ground, Services.none(), Stage.WORLD, Stage.scene(List.of(mira))).start()
                .people().get("mira"));
        assertThat(hidden).isEqualTo(new Timeline.Person("unknown", Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty()));
        assertThat(time(ground, day(Stage.VILLAGE), Stage.WORLD, Stage.scene(List.of(mira))).start().people()
                .get("mira")).isEqualTo(new Timeline.Person("here", Optional.of("village"),
                        Optional.of(new Timeline.Point(56, 72)), Optional.of("east"), Optional.empty()));
    }

    /**
     * Returns the days of everybody, who all stand at the same place the whole day.
     *
     * @param map the map they stand on
     * @return the services
     */
    @NotNull
    private static Services day(@NotNull final DocumentRef map) {
        return Services.of(ServiceCall.of("p1", new ServiceCaller("person-1", ModuleId.of("core.cutscene")),
                        ProjectDocuments.none()),
                List.of(ServiceDefinition.of(NpcApi.WHEREABOUTS, "1.0", call -> new Standstill(map))));
    }

    @Test
    @DisplayName("a sound that goes on after its step is told at the step, and only a loop is heard from then on")
    void startedSounds() {
        final AssetRef bell = new AssetRef(new UUID(1, 1), null);
        final Timeline timeline = Stage.time(Stage.scene(CAST,
                Stage.step("ring", CoreSteps.SOUND_START, new SoundStart("bells", bell, false, Optional.empty(),
                        Optional.of(0.5))).build(),
                Stage.step("music", CoreSteps.SOUND_START, new SoundStart("music", bell, true, Optional.empty(),
                        Optional.empty())).build(),
                Stage.step("quiet", CoreSteps.SOUND_STOP, new SoundStop("music")).build()),
                Map.of());

        final String file = bell.asset().toString();
        assertThat(timeline.steps().get("ring").sound())
                .contains(new Timeline.StartedSound("bells", file, 0.5, false));
        assertThat(timeline.steps().get("music").sound())
                .contains(new Timeline.StartedSound("music", file, 1, true));
        assertThat(timeline.steps().get("quiet").sound()).isEmpty();
        final Map<String, Timeline.Moment> before = Whole.before(timeline);
        assertThat(before.get("music").sounds()).isEmpty();
        assertThat(before.get("quiet").sounds()).isEqualTo(Map.of("music", new Timeline.Sound(file, 1, true)));
        assertThat(Whole.after(timeline).sounds()).isEmpty();
    }

    @Test
    @DisplayName("the variant of the maps is the one the world chooses, and follows what a step changes")
    void variantOfTheWorld() {
        final World world = Stage.world(List.of(new VariantBinding("lantern", VariantSource.FLAG,
                Optional.of(Stage.FLAGS.getFirst()))));
        final Timeline timeline = time(new Stage.Plain(), Services.none(), world, Stage.scene(CAST,
                Stage.step("light", CoreSteps.CHANGE, Changes.of(List.of(
                        Stage.set(Stage.FLAGS.getFirst(), true)))).build()));

        assertThat(timeline.start().variant()).isEqualTo(Map.of("lantern", "off"));
        assertThat(timeline.after().variant()).contains(Map.of("lantern", "on"));
    }

    @Test
    @DisplayName("what stands behind the end counts neither into the length of the scene nor into its stretches")
    void behindTheEnd() {
        final Timeline timeline = Stage.time(Stage.scene(CAST, pause("wait", 300).build(),
                Stage.step("end", CoreSteps.END, new End()).build(),
                pause("skipped", 900).when(Stage.is(Stage.FLAGS.getFirst())).build(),
                Stage.step("ask", CoreSteps.CHOICE, Choice.builder().answers(List.of(Answer.builder("a").build()))
                        .build()).build(),
                pause("late", 5_000).start(StepStart.with("wait")).build()), Map.of());

        assertThat(timeline.end()).isEqualTo(new Timeline.Time(true, Optional.of(0), Optional.of(300L),
                Optional.empty(), Optional.empty()));
        assertThat(timeline.stretches().getFirst()).isEqualTo(new Timeline.Stretch(Optional.empty(),
                new Timeline.Length(true, Optional.of(300L), Optional.empty(), Optional.empty()), true));
        assertThat(timeline.stretches().stream().filter(Timeline.Stretch::taken)).hasSize(1);
        assertThat(timeline.steps().get("ask").reached()).isFalse();
    }

    /**
     * The days of people who never move.
     *
     * @param map the map they stand on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Standstill(@NotNull DocumentRef map) implements Whereabouts {

        /**
         * Puts everybody into the same cell.
         *
         * @param character   who
         * @param time        when
         * @param assumptions what is assumed
         * @return the cell
         */
        @NotNull
        @Override
        public Whereabout at(@NotNull final CharacterRef character,
                             @NotNull final GameTime time,
                             @NotNull final Assumptions assumptions) {
            return new Whereabout.Here(new Position(this.map, new CellPoint(3, 4),
                    Optional.empty(), Optional.empty(), Optional.of(Facing.EAST), Optional.empty(), false));
        }

        /**
         * Is not asked here.
         *
         * @param map         the map
         * @param time        when
         * @param assumptions what is assumed
         * @return never
         */
        @NotNull
        @Override
        public Attendance on(@NotNull final DocumentRef map,
                             @NotNull final GameTime time,
                             @NotNull final Assumptions assumptions) {
            throw new UnsupportedOperationException("Nobody asks who is on " + map);
        }
    }
}
