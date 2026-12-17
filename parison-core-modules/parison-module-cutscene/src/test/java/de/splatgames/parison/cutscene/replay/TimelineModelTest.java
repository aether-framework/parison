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

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.replay.time.Timeline;
import de.splatgames.parison.module.api.testing.Seeds;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Compares everything the browser is answered with {@link SlowModel} on random scenes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TimelineModelTest {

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
        return Seeds.of(3, 13L, 29L, 53L, 103L, 223L, 311L, 409L, 509L);
    }

    /**
     * Times a random scene and plays it with the model.
     *
     * @param number its number, for the message
     * @param random where the numbers come from
     * @return both
     */
    @NotNull
    private static Both both(final int number, @NotNull final Random random) {
        final Scene scene = RandomScene.of(random, 3 + random.nextInt(14), true);
        final Map<String, String> answers = ReplayModelTest.answers(scene, random);
        return new Both(scene, new SlowModel(scene, answers), Stage.time(scene, answers),
                " in scene " + number + " " + Stage.text(scene) + answers);
    }

    /**
     * Compares the times of all steps.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every step starts, waits and ends when the model says, also one that is not played")
    void timesAreWhatTheModelSays(final long seed) {
        final Random random = new Random(seed);
        int imagined = 0;
        for (int number = 0; number < SCENES; number++) {
            final Both both = both(number, random);
            final Stretches stretches = new Stretches(both);
            assertThat(both.timeline().order()).as(both.what())
                    .containsExactlyElementsOf(both.scene().steps().stream().map(SceneStep::id).toList());
            for (final SceneStep step : both.scene().steps()) {
                final String what = step.id() + both.what();
                final Timeline.Step timed = both.timeline().steps().get(step.id());
                final SlowModel.Time[] reached = both.model().times.get(step.id());
                final SlowModel.Time[] times = reached == null ? both.model().timesImagined.get(step.id()) : reached;
                assertThat(timed.reached()).as("reached " + what).isEqualTo(reached != null);
                stretches.check(timed.from(), times[0], "start of " + what);
                if (isChoice(step) && times[1].equals(new SlowModel.Time(times[0].depth() + 1, 0, new TreeSet<>()))) {
                    stretches.check(timed.to(), times[0].because(step.id() + " player"), step.id() + " player",
                            "end of " + what);
                } else {
                    stretches.check(timed.to(), times[1], "end of " + what);
                }
                assertThat(text(timed.length())).as("length of " + what)
                        .isEqualTo(text(both.model().lengths.get(step.id())));
                assertThat(timed.waitsFor()).as("what " + what + " waits for")
                        .isEqualTo(both.model().waitsFor.get(step.id()));
                for (final Timeline.Way way : timed.ways()) {
                    final String name = step.id() + "/" + way.outcome();
                    stretches.check(way.from(), both.model().ways.get(name)[0], "start of " + name + both.what());
                    stretches.check(way.to(), both.model().ways.get(name)[1], "end of " + name + both.what());
                    assertThat(way.taken()).as("taken " + name + both.what())
                            .isEqualTo(both.model().taken.contains(name));
                }
                imagined += reached == null ? 1 : 0;
            }
        }
        assertThat(imagined).isGreaterThan(SCENES / 2);
    }

    /**
     * Compares the end and the stretches.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the end and the length of the stretches count what is played and nothing else")
    void endIsWhatTheModelSays(final long seed) {
        final Random random = new Random(seed);
        int several = 0;
        for (int number = 0; number < SCENES; number++) {
            final Both both = both(number, random);
            final SlowModel model = both.model();
            final Timeline timeline = both.timeline();
            new Stretches(both).check(timeline.end(), model.end, "end" + both.what());

            final List<SortedSet<String>> asking = asking(both);
            final int played = asking.size();
            final List<Timeline.Stretch> stretches = timeline.stretches();
            assertThat(stretches.size()).as("stretches" + both.what()).isGreaterThan(played);
            for (int stretch = 0; stretch < stretches.size(); stretch++) {
                final String what = "stretch " + stretch + both.what();
                assertThat(stretches.get(stretch).taken()).as(what)
                        .isEqualTo(stretch <= model.end.depth());
                if (stretch > 0 && stretch <= played) {
                    assertThat(stretches.get(stretch).opened().map(TimelineModelTest::text)).as("start of " + what)
                            .contains(asking.get(stretch - 1).first() + " player");
                }
                if (stretch < model.end.depth()) {
                    assertThat(text(stretches.get(stretch).length())).as(what)
                            .isEqualTo(asking.get(stretch).first() + " player");
                } else if (stretch == model.end.depth()) {
                    assertThat(text(stretches.get(stretch).length())).as(what).isEqualTo(text(model.end));
                }
            }
            assertThat(stretches.getFirst().opened()).isEmpty();
            several += model.end.depth() > 1 ? 1 : 0;
        }
        assertThat(several).isGreaterThan(SCENES / 30);
    }

    /**
     * Compares what is certain and what is assumed.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every step names all that is assumed at it and before it, and so do the ways and the end")
    void assumptionsAreWhatTheModelSays(final long seed) {
        final Random random = new Random(seed);
        final Set<Set<String>> met = new HashSet<>();
        for (int number = 0; number < SCENES; number++) {
            final Both both = both(number, random);
            final SlowModel model = both.model();
            both.timeline().steps().forEach((step, timed) -> {
                assertThat(timed.assumes()).as("assumed at " + step + both.what()).doesNotHaveDuplicates()
                        .containsExactlyInAnyOrderElementsOf(model.assumes.get(step));
                assertThat(timed.rests()).as("assumed before " + step + both.what()).doesNotHaveDuplicates()
                        .containsExactlyInAnyOrderElementsOf(model.rests.get(step));
                timed.ways().forEach(way -> assertThat(way.rests()).as("assumed until the end of " + step + "/"
                        + way.outcome() + both.what()).doesNotHaveDuplicates()
                        .containsExactlyInAnyOrderElementsOf(model.rests.get(step + "/" + way.outcome())));
                met.add(Set.copyOf(timed.assumes()));
            });
            assertThat(both.timeline().rests()).as("assumed until the end" + both.what()).doesNotHaveDuplicates()
                    .containsExactlyInAnyOrderElementsOf(model.endRests);
        }
        assertThat(met).contains(Set.of(), Set.of("plays"), Set.of("way"), Set.of("answer"), Set.of("pace"),
                Set.of("plays", "way"), Set.of("answer", "way"));
    }

    /**
     * Compares the moments.
     *
     * @param seed the seed
     */
    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the moment before every step, put together from the differences, is what the model says")
    void momentsAreWhatTheModelSays(final long seed) {
        final Random random = new Random(seed);
        int doubted = 0;
        for (int number = 0; number < SCENES; number++) {
            final Both both = both(number, random);
            final Map<String, Timeline.Moment> before = Whole.before(both.timeline());
            for (final SceneStep step : both.scene().steps()) {
                final Map<String, String> expected = both.model().before.getOrDefault(step.id(),
                        both.model().beforeImagined.get(step.id()));
                final Timeline.Moment moment = before.get(step.id());
                assertThat(text(moment)).as("before " + step.id() + both.what()).isEqualTo(shown(both, expected));
                doubted += moment.unsure().isEmpty() ? 0 : 1;
            }
            assertThat(text(Whole.after(both.timeline()))).as("after" + both.what())
                    .isEqualTo(shown(both, both.model().after));
        }
        assertThat(doubted).isGreaterThan(SCENES / 2);
    }

    /**
     * Writes down what the browser should be told of a moment.
     *
     * @param both what is compared
     * @param now  what is true
     * @return the texts by the parts
     */
    @NotNull
    private static Map<String, String> shown(@NotNull final Both both, @NotNull final Map<String, String> now) {
        final Map<String, String> shown = new TreeMap<>();
        both.scene().cast().forEach(member -> {
            final String look = now.get("look:" + member.id());
            shown.put("people:" + member.id(), standing(now.get("person:" + member.id())) + " look "
                    + (look.equals("own") ? member.look().orElse("") : look));
        });
        both.model().named.stream().filter(thing -> thing.startsWith("flag:") || thing.startsWith("variable:"))
                .filter(thing -> !SlowModel.UNSURE.equals(now.get(thing))).forEach(thing ->
                        shown.put(thing.equals("variable:coins") ? "facts:variable:" + Stage.COINS : "facts:" + thing,
                                now.get(thing).replace("true", "1").replace("false", "0")));
        RandomScene.CHANNELS.forEach(channel -> {
            final String sound = now.get("sound:" + channel);
            if (!sound.equals("silent") && !sound.equals(SlowModel.UNSURE)) {
                shown.put("sounds:" + channel, sound);
            }
        });
        if (!now.get("variant:season").equals("base")) {
            shown.put("variant:season", now.get("variant:season"));
        }
        final List<String> unsure = new ArrayList<>();
        for (final String thing : List.of("camera", "map")) {
            if (SlowModel.UNSURE.equals(now.get(thing))) {
                unsure.add(thing);
            } else {
                shown.put(thing, thing.equals("map") ? now.get(thing) : camera(now.get(thing)));
            }
        }
        if (!now.get("doubt").isEmpty()) {
            unsure.addAll(List.of("sounds", "variant"));
        }
        shown.put("unsure", unsure.toString());
        return shown;
    }

    /**
     * Writes down where somebody is.
     *
     * @param standing what is true
     * @return what the browser should be told
     */
    @NotNull
    private static String standing(@NotNull final String standing) {
        if (standing.equals(SlowModel.UNSURE)) {
            return "unknown  ";
        }
        final int facing = standing.indexOf(' ');
        if (!standing.contains(",")) {
            return facing < 0 ? standing + "  " : standing.substring(0, facing) + "  "
                    + standing.substring(facing + 1).toLowerCase(Locale.ROOT);
        }
        final String[] parts = standing.split(" ", -1);
        return "here " + parts[0] + point(parts[1]) + " " + parts[2].toLowerCase(Locale.ROOT);
    }

    /**
     * Writes down what the camera shows.
     *
     * @param view what is true
     * @return what the browser should be told
     */
    @NotNull
    private static String camera(@NotNull final String view) {
        final String[] parts = view.split(" ", -1);
        return (parts.length == 3 ? point(parts[1]) : "") + " " + parts[parts.length - 1];
    }

    /**
     * Writes down where a cell lies.
     *
     * @param cell the column and the row
     * @return the pixels, or an empty text for a cell the map does not have
     */
    @NotNull
    private static String point(@NotNull final String cell) {
        final int column = Integer.parseInt(cell.substring(0, cell.indexOf(',')));
        final int row = Integer.parseInt(cell.substring(cell.indexOf(',') + 1));
        return column < Stage.SIZE && row < Stage.SIZE ? " at " + column * 16 + "," + row * 16 : "";
    }

    /**
     * Writes down what the browser is told of a moment.
     *
     * @param moment the moment
     * @return the texts by the parts, without what is only the last thing known
     */
    @NotNull
    private static Map<String, String> text(@NotNull final Timeline.Moment moment) {
        final Map<String, String> told = new TreeMap<>();
        moment.people().forEach((who, person) -> told.put("people:" + who, person.where() + " "
                + person.map().orElse("") + text(person.at()) + " " + person.facing().orElse("") + " look "
                + person.look().orElse("")));
        moment.facts().forEach((fact, value) -> told.put("facts:" + fact, "" + Stage.amount(value)));
        moment.sounds().forEach((channel, sound) -> {
            if (sound.known()) {
                told.put("sounds:" + channel, sound.file() + " " + sound.volume());
            }
        });
        moment.variant().forEach((dimension, value) -> told.put("variant:" + dimension, value));
        if (!moment.unsure().contains("camera")) {
            told.put("camera", text(moment.camera().at()) + " " + moment.camera().zoom());
        }
        if (!moment.unsure().contains("map")) {
            told.put("map", moment.map().orElse(""));
        }
        told.put("unsure", moment.unsure().stream().sorted().toList().toString());
        return told;
    }

    /**
     * Writes a point down.
     *
     * @param point the point
     * @return the pixels, or an empty text
     */
    @NotNull
    private static String text(@NotNull final Optional<Timeline.Point> point) {
        return point.map(at -> " at " + (int) at.x() + "," + (int) at.y()).orElse("");
    }

    /**
     * Writes a length down.
     *
     * @param length the length
     * @return the milliseconds, or the step and why nobody can tell
     */
    @NotNull
    private static String text(@NotNull final Timeline.Length length) {
        return length.known() ? "" + length.millis().orElseThrow() : length.step().orElseThrow() + " "
                + length.why().orElseThrow();
    }

    /**
     * Writes the length of the model down.
     *
     * @param length the length, or a moment since its stretch began
     * @return the milliseconds, or the first step with the reason why nobody can tell
     */
    @NotNull
    private static String text(@NotNull final SlowModel.Time length) {
        return length.isKnown() ? "" + (long) length.millis() : length.reasons().first();
    }

    /**
     * Returns the steps at which the player is asked on the way that is played.
     *
     * @param both what is compared
     * @return the steps, one set for every stretch that they end
     */
    @NotNull
    private static List<SortedSet<String>> asking(@NotNull final Both both) {
        final List<SortedSet<String>> asking = new ArrayList<>();
        both.scene().steps().stream().filter(step -> isChoice(step) && both.model().times.containsKey(step.id()))
                .forEach(step -> {
                    final int depth = both.model().times.get(step.id())[0].depth();
                    while (asking.size() <= depth) {
                        asking.add(new TreeSet<>());
                    }
                    asking.get(depth).add(step.id());
                });
        return asking;
    }

    /**
     * Tells whether a step asks the player.
     *
     * @param step the step
     * @return whether it does
     */
    private static boolean isChoice(@NotNull final SceneStep step) {
        return step.payload().filter(payload -> payload.type().equals(CoreSteps.CHOICE.payload())).isPresent();
    }

    /**
     * A scene, timed and played.
     *
     * @param scene    the scene
     * @param model    the scene, played
     * @param timeline the scene, timed
     * @param what     how the scene is called in a message
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Both(@NotNull Scene scene, @NotNull SlowModel model, @NotNull Timeline timeline,
                        @NotNull String what) {
    }

    /**
     * Compares moments on the clock and remembers how often the player went on before each stretch.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Stretches {

        /**
         * How many of the stretches lie on the way that is played.
         */
        private final int played;

        /**
         * How often the player went on before each stretch.
         */
        @NotNull
        private final Map<Integer, Integer> depths = new HashMap<>();

        /**
         * Creates the comparison.
         *
         * @param both what is compared
         */
        Stretches(@NotNull final Both both) {
            this.played = asking(both).size();
            for (int stretch = 0; stretch <= this.played; stretch++) {
                this.depths.put(stretch, stretch);
            }
        }

        /**
         * Compares a moment.
         *
         * @param told     the moment
         * @param expected the moment of the model
         * @param what     how it is called in a message
         */
        void check(@NotNull final Timeline.Time told, @NotNull final SlowModel.Time expected,
                   @NotNull final String what) {
            check(told, expected, expected.isKnown() ? "" : expected.reasons().first(), what);
        }

        /**
         * Compares a moment.
         *
         * @param told     the moment
         * @param expected the moment of the model
         * @param reason   the step and why nobody can tell the moment, or an empty text
         * @param what     how it is called in a message
         */
        void check(@NotNull final Timeline.Time told, @NotNull final SlowModel.Time expected,
                   @NotNull final String reason, @NotNull final String what) {
            assertThat(told.known()).as(what).isEqualTo(reason.isEmpty());
            assertThat(told.known() ? "" + told.millis().orElseThrow()
                    : told.step().orElseThrow() + " " + told.why().orElseThrow()).as(what)
                    .isEqualTo(reason.isEmpty() ? "" + (long) expected.millis() : reason);
            final int stretch = told.stretch().orElseThrow();
            assertThat(this.depths.computeIfAbsent(stretch, missing -> expected.depth())).as("stretch of " + what)
                    .isEqualTo(expected.depth());
        }
    }
}
