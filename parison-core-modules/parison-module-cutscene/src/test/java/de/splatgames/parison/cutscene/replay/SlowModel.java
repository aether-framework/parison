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

import de.splatgames.parison.cutscene.api.core.Camera;
import de.splatgames.parison.cutscene.api.core.Changes;
import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.core.If;
import de.splatgames.parison.cutscene.api.core.Memory;
import de.splatgames.parison.cutscene.api.core.Place;
import de.splatgames.parison.cutscene.api.core.SoundFade;
import de.splatgames.parison.cutscene.api.core.Wait;
import de.splatgames.parison.cutscene.api.core.Walk;
import de.splatgames.parison.cutscene.api.scene.CastMember;
import de.splatgames.parison.cutscene.api.scene.Inside;
import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.npc.api.speech.Choice;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.BiFunction;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Plays a scene the slow and obvious way: one step after another, with everything that is true written into a map of
 * texts that is copied whenever it has to be remembered, and with every step compared with every earlier one.
 *
 * <p>What is not played is played as well when it is asked for, only that everything is put back afterward: a step
 * whose condition does not hold as if it held, a way that is not taken as if it were, and what stands behind the end
 * of the scene as if it had not ended.
 *
 * <p>It knows the scenes of {@link RandomScene} on the maps of {@link Stage} and nothing else. What nobody can tell
 * is {@value #UNSURE}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SlowModel {

    /**
     * What nobody can tell.
     */
    @NotNull
    static final String UNSURE = "?";

    /**
     * Everything, as something that a step reads or changes.
     */
    @NotNull
    private static final String EVERYTHING = "*";

    /**
     * No reason at all.
     */
    @NotNull
    private static final SortedSet<String> NO_REASONS = Collections.unmodifiableSortedSet(new TreeSet<>());

    /**
     * The scene.
     */
    @NotNull
    private final Scene scene;

    /**
     * Picks one of the possible ways at a step.
     */
    @NotNull
    private final BiFunction<String, List<String>, String> choose;

    /**
     * The answers of the player by the steps that ask.
     */
    @NotNull
    private final Map<String, String> answers;

    /**
     * Whether what is not played is worked out too.
     */
    private final boolean imagines;

    /**
     * How many things that are not played lie around what is being played.
     */
    private int imagined;

    /**
     * What was true before each step that played.
     */
    @NotNull
    final Map<String, Map<String, String>> before = new LinkedHashMap<>();

    /**
     * What would be true before each step that did not play.
     */
    @NotNull
    final Map<String, Map<String, String>> beforeImagined = new LinkedHashMap<>();

    /**
     * What was true after each step that played, with everything in it.
     */
    @NotNull
    final Map<String, Map<String, String>> behind = new LinkedHashMap<>();

    /**
     * When each step began and ended that played.
     */
    @NotNull
    final Map<String, Time[]> times = new LinkedHashMap<>();

    /**
     * When each step would have begun and ended that did not play.
     */
    @NotNull
    final Map<String, Time[]> timesImagined = new LinkedHashMap<>();

    /**
     * When each way through a step begins and ends, by the step and the way with a slash between them.
     */
    @NotNull
    final Map<String, Time[]> ways = new LinkedHashMap<>();

    /**
     * The ways that are taken.
     */
    @NotNull
    final Set<String> taken = new HashSet<>();

    /**
     * How long each step takes by itself.
     */
    @NotNull
    final Map<String, Time> lengths = new HashMap<>();

    /**
     * Which steps hold each step up.
     */
    @NotNull
    final Map<String, List<String>> waitsFor = new HashMap<>();

    /**
     * What is assumed at each step.
     */
    @NotNull
    final Map<String, Set<String>> assumes = new HashMap<>();

    /**
     * What was assumed before each step, and for each way before its end.
     */
    @NotNull
    final Map<String, Set<String>> rests = new HashMap<>();

    /**
     * The flags and the variable that some step asks or changes.
     */
    @NotNull
    final Set<String> named = new HashSet<>();

    /**
     * What was assumed until now.
     */
    @NotNull
    private Set<String> resting = new TreeSet<>();

    /**
     * What is true: the real moment first, and what is remembered above it.
     */
    @NotNull
    private final List<Map<String, String>> levels = new ArrayList<>();

    /**
     * What earlier steps touched.
     */
    @NotNull
    private final List<Touched> touched = new ArrayList<>();

    /**
     * When a step ended the scene, or {@code null} while none has.
     */
    @Nullable
    private Time ended;

    /**
     * When the scene is over.
     */
    @NotNull
    final Time end;

    /**
     * What was assumed until the scene is over.
     */
    @NotNull
    final Set<String> endRests;

    /**
     * What is true when the scene is over.
     */
    @NotNull
    final Map<String, String> after;

    /**
     * Plays a scene and leaves out what does not happen.
     *
     * @param scene  the scene
     * @param choose picks one of the possible ways at a step
     */
    SlowModel(@NotNull final Scene scene, @NotNull final BiFunction<String, List<String>, String> choose) {
        this(scene, choose, Map.of(), false);
    }

    /**
     * Plays a scene and works out what does not happen too.
     *
     * @param scene   the scene
     * @param answers the answers of the player; a step without a possible one goes the first way
     */
    SlowModel(@NotNull final Scene scene, @NotNull final Map<String, String> answers) {
        this(scene, (step, open) -> open.contains(answers.getOrDefault(step, "")) ? answers.get(step)
                : open.getFirst(), answers, true);
    }

    /**
     * Plays a scene.
     *
     * @param scene    the scene
     * @param choose   picks one of the possible ways at a step
     * @param answers  the answers of the player
     * @param imagines whether what is not played is worked out too
     */
    private SlowModel(@NotNull final Scene scene, @NotNull final BiFunction<String, List<String>, String> choose,
                      @NotNull final Map<String, String> answers, final boolean imagines) {
        this.scene = scene;
        this.choose = choose;
        this.answers = answers;
        this.imagines = imagines;
        final Map<String, String> first = first();
        this.levels.add(new TreeMap<>(first));
        final boolean elsewhen = !scene.world().equals(WorldOverride.EMPTY);
        if (elsewhen) {
            this.levels.add(under(first, scene.world()));
        }
        final Time last = play(Optional.empty(), Time.ZERO);
        this.end = this.ended == null ? lastChange(last) : this.ended;
        this.endRests = Set.copyOf(this.resting);
        this.after = this.levels.getFirst();
        if (!elsewhen) {
            scene.cast().stream().filter(CastMember::goesBack).forEach(member ->
                    this.after.put("person:" + member.id(), first.get("person:" + member.id())));
        }
    }

    /**
     * Returns what is true at first.
     *
     * @return the moment
     */
    @NotNull
    private Map<String, String> first() {
        final Map<String, String> first = new TreeMap<>();
        Stage.FLAGS.forEach(flag -> first.put("flag:" + flag, "false"));
        first.put("variable:coins", "0");
        first.put("camera", "player 1.0");
        first.put("map", "village");
        first.put("variant:season", "base");
        first.put("doubt", "");
        RandomScene.CHANNELS.forEach(channel -> first.put("sound:" + channel, "silent"));
        for (final CastMember member : this.scene.cast()) {
            first.put("person:" + member.id(), member.from().isEmpty() ? "away" : member.from().get().isWherever()
                    ? "anywhere " : "later");
            first.put("look:" + member.id(), "own");
        }
        // Somebody may start near somebody else, so those on a cell come first.
        for (final boolean near : new boolean[]{false, true}) {
            for (final CastMember member : this.scene.cast()) {
                final Optional<Spot> spot = member.from().flatMap(start -> start.spot());
                if (spot.isPresent() && spot.get().as(Spot.NEAR).isPresent() == near) {
                    first.put("person:" + member.id(), standing(first, spot.get(), ""));
                }
            }
        }
        return first;
    }

    /**
     * Returns a moment with differences.
     *
     * @param moment the moment
     * @param world  the differences
     * @return a copy with them
     */
    @NotNull
    private static Map<String, String> under(@NotNull final Map<String, String> moment,
                                             @NotNull final WorldOverride world) {
        final Map<String, String> copy = new TreeMap<>(moment);
        Stage.overridden(world).forEach((flag, value) -> copy.put("flag:" + flag, value.toString()));
        return copy;
    }

    /**
     * Plays the steps at one place, in the order of the list.
     *
     * @param inside the place
     * @param from   when it begins
     * @return when it ends
     */
    @NotNull
    private Time play(@NotNull final Optional<Inside> inside, @NotNull final Time from) {
        Time end = from;
        Time finished = null;
        Runnable putBack = () -> { };
        final Map<String, Time> begun = new HashMap<>();
        final Map<String, Time> over = new HashMap<>();
        for (final SceneStep step : this.scene.steps()) {
            if (!step.inside().equals(inside)) {
                continue;
            }
            if (this.ended != null && this.imagined == 0) {
                if (!this.imagines) {
                    return end;
                }
                finished = end;
                putBack = imagine();
            }
            Time start = end;
            if (step.start().with().filter(begun::containsKey).isPresent()) {
                start = begun.get(step.start().with().get());
            } else if (step.start().after().filter(begun::containsKey).isPresent()) {
                start = over.get(step.start().after().get());
            }
            start = start.plus(step.start().delay());
            if ("false".equals(truth(step.when()))) {
                final Set<String> asked = asked(step.when());
                start = waited(step.id(), start, asked, Set.of());
                if (this.imagines) {
                    final Runnable back = imagine();
                    step(step, start, false);
                    back.run();
                }
                touch(step.id(), asked, Set.of(), start, start);
                begun.put(step.id(), start);
                over.put(step.id(), start);
                continue;
            }
            final Time to = step(step, start, true);
            begun.put(step.id(), (this.imagined == 0 ? this.times : this.timesImagined).get(step.id())[0]);
            over.put(step.id(), to);
            if (this.imagined == 0) {
                this.behind.put(step.id(), new TreeMap<>(this.levels.getLast()));
            }
            if (step.holds()) {
                end = end.max(to);
            }
        }
        putBack.run();
        return finished == null ? end : finished;
    }

    /**
     * Begins to play something that does not happen.
     *
     * @return puts everything back that is true, that was touched and that was assumed
     */
    @NotNull
    private Runnable imagine() {
        final List<Map<String, String>> before = new ArrayList<>();
        this.levels.forEach(level -> before.add(new TreeMap<>(level)));
        final List<Touched> earlier = new ArrayList<>();
        this.touched.forEach(one -> earlier.add(one.copy()));
        final Set<String> assumed = new TreeSet<>(this.resting);
        this.imagined++;
        return () -> {
            this.imagined--;
            this.levels.clear();
            this.levels.addAll(before);
            this.touched.clear();
            this.touched.addAll(earlier);
            this.resting = assumed;
        };
    }

    /**
     * Plays a step.
     *
     * @param step    the step
     * @param written when it begins unless it has to wait
     * @param plays   whether it plays, as far as anybody can tell; else it has waited already
     * @return when it is over, with everything in it
     */
    @NotNull
    private Time step(@NotNull final SceneStep step, @NotNull final Time written, final boolean plays) {
        final Map<String, String> now = this.levels.getLast();
        (this.imagined == 0 ? this.before : this.beforeImagined).put(step.id(), new TreeMap<>(now));
        final Optional<Memory> memory = read(step, CoreSteps.MEMORY);
        final Optional<Choice> choice = read(step, CoreSteps.CHOICE);
        final List<Branch> branches = branches(step);
        final List<String> open = branches.stream().filter(Branch::open).map(Branch::id).toList();
        final String chosen = open.isEmpty() ? "" : this.choose.apply(step.id(), open);
        final Set<String> mayRead = asked(step.when());
        final Set<String> changes = new HashSet<>();
        Time start = written;
        if (plays) {
            touch(step, mayRead, changes);
            final Set<String> mayChange = new HashSet<>(changes);
            read(step, CoreSteps.IF).ifPresent(way -> mayRead.addAll(asked(way.when())));
            branches.stream().filter(Branch::open).map(Branch::answer).filter(Objects::nonNull).forEach(answer -> {
                mayRead.addAll(asked(answer.when()));
                answer.effects().forEach(effect -> touch(effect, mayRead, mayChange));
            });
            start = waited(step.id(), written, mayRead, mayChange);
            touch(step.id(), mayRead, Set.of(), start, start);
        }
        final Time length = choice.isPresent() ? Time.ZERO.because(step.id() + " player") : length(step, now);
        final Time end = choice.isPresent() ? new Time(start.depth() + 1, 0, NO_REASONS) : start.plus(length);
        touch(step.id(), Set.of(), changes, start, end);
        this.lengths.put(step.id(), length);
        final Set<String> own = assumed(step, branches, chosen, length, plays);
        this.assumes.put(step.id(), own);
        this.rests.put(step.id(), Set.copyOf(this.resting));
        this.resting.addAll(own);
        for (int level = 0; level < this.levels.size(); level++) {
            final boolean lasts = read(step, CoreSteps.CHANGE).filter(Changes::lasts).isPresent();
            if (level == this.levels.size() - 1 || lasts) {
                change(step, this.levels.get(level));
            }
        }
        read(step, CoreSteps.IF).ifPresent(way -> this.named.addAll(asked(way.when())));
        for (final Branch branch : branches) {
            if (this.imagines && !branch.id().equals(chosen)) {
                final Runnable back = imagine();
                enter(step, branch, end);
                back.run();
            }
        }
        Time over = end;
        for (final Branch branch : branches) {
            if (branch.id().equals(chosen)) {
                this.taken.add(step.id() + "/" + chosen);
                if (memory.isPresent()) {
                    this.levels.add(remembered(memory.get(), this.levels.getLast()));
                }
                over = enter(step, branch, end);
            }
        }
        if (memory.isPresent()) {
            this.levels.removeLast();
            if (plays) {
                over = lastChange(over);
                this.ways.get(step.id() + "/" + Memory.INSIDE)[1] = over;
                touch(step.id(), Set.of(), Set.of(EVERYTHING), over, over);
            }
        }
        if (read(step, CoreSteps.END).isPresent() && this.imagined == 0) {
            this.ended = over;
        }
        (this.imagined == 0 ? this.times : this.timesImagined).put(step.id(), new Time[]{start, over});
        return over;
    }

    /**
     * Returns the ways through a step.
     *
     * @param step the step
     * @return the ways in the order in which they are written, also those that cannot be taken
     */
    @NotNull
    private List<Branch> branches(@NotNull final SceneStep step) {
        final List<Branch> branches = new ArrayList<>();
        read(step, CoreSteps.CHOICE).ifPresent(choice -> choice.answers().forEach(answer ->
                branches.add(new Branch(answer.id(), truth(answer.when()), answer))));
        read(step, CoreSteps.IF).ifPresent(fork -> {
            final String truth = truth(fork.when());
            branches.add(new Branch(If.THEN, truth, null));
            branches.add(new Branch(If.ELSE, UNSURE.equals(truth) ? UNSURE : "" + "false".equals(truth), null));
        });
        read(step, CoreSteps.MEMORY).ifPresent(memory -> branches.add(new Branch(Memory.INSIDE, "true", null)));
        return branches;
    }

    /**
     * Goes one way through a step.
     *
     * @param step   the step
     * @param branch the way
     * @param from   when it begins
     * @return when it ends
     */
    @NotNull
    private Time enter(@NotNull final SceneStep step, @NotNull final Branch branch, @NotNull final Time from) {
        if (branch.answer() != null) {
            final Set<String> changed = new HashSet<>();
            branch.answer().effects().forEach(effect -> {
                touch(effect, new HashSet<>(), changed);
                change(effect, this.levels.getLast());
            });
            touch(step.id(), Set.of(), changed, from, from);
            this.named.addAll(asked(branch.answer().when()));
        }
        final Time over = play(Optional.of(new Inside(step.id(), branch.id())), from);
        this.ways.put(step.id() + "/" + branch.id(), new Time[]{from, over});
        this.rests.put(step.id() + "/" + branch.id(), Set.copyOf(this.resting));
        return over;
    }

    /**
     * Returns what is assumed at a step.
     *
     * @param step     the step
     * @param branches the ways through it
     * @param chosen   the way that is taken, or an empty text
     * @param length   how long it takes
     * @param plays    whether it plays, as far as anybody can tell
     * @return the kinds of assumptions
     */
    @NotNull
    private Set<String> assumed(@NotNull final SceneStep step, @NotNull final List<Branch> branches,
                                @NotNull final String chosen, @NotNull final Time length, final boolean plays) {
        final Set<String> assumed = new TreeSet<>();
        if (plays && UNSURE.equals(truth(step.when()))) {
            assumed.add("plays");
        }
        if (branches.stream().anyMatch(branch -> branch.id().equals(chosen) && UNSURE.equals(branch.truth()))) {
            assumed.add("way");
        }
        if (read(step, CoreSteps.CHOICE).isPresent() && branches.stream().filter(Branch::open).count() > 1
                && !chosen.equals(this.answers.get(step.id()))) {
            assumed.add("answer");
        }
        if (read(step, CoreSteps.WALK).filter(walk -> walk.pace().isEmpty()).isPresent() && step.length().isEmpty()
                && length.isKnown()) {
            assumed.add("pace");
        }
        return assumed;
    }

    /**
     * Returns when everything is over that was begun.
     *
     * @param end when the last step of the list is over
     * @return the latest moment at which something changes
     */
    @NotNull
    private Time lastChange(@NotNull final Time end) {
        Time last = end;
        for (final Touched earlier : this.touched) {
            last = earlier.changes().isEmpty() ? last : last.max(earlier.end());
        }
        return last;
    }

    /**
     * Returns when a step can begin, and notes which steps it waits for.
     *
     * @param step    the step
     * @param written when it would like to
     * @param reads   what it reads
     * @param changes what it changes
     * @return the moment at which nothing it touches is still being read or changed by an earlier step
     */
    @NotNull
    private Time waited(@NotNull final String step, @NotNull final Time written, @NotNull final Set<String> reads,
                        @NotNull final Set<String> changes) {
        Time start = written;
        final Set<String> waits = new TreeSet<>();
        for (final Touched earlier : this.touched) {
            final List<Time> until = new ArrayList<>();
            if (meet(earlier.changes(), reads) || meet(earlier.changes(), changes)) {
                until.add(earlier.end());
            }
            if (meet(earlier.reads(), changes)) {
                until.add(earlier.start());
            }
            for (final Time time : until) {
                start = start.max(time);
                if (!written.max(time).equals(written)) {
                    waits.add(earlier.step());
                }
            }
        }
        this.waitsFor.put(step, List.copyOf(waits));
        return start;
    }

    /**
     * Notes what a step touched. Whoever touches the same later waits for it and not for an earlier step.
     *
     * @param step    the step
     * @param reads   what it read
     * @param changes what it changed
     * @param start   when it began
     * @param end     when it ended
     */
    private void touch(@NotNull final String step, @NotNull final Set<String> reads,
                       @NotNull final Set<String> changes, @NotNull final Time start, @NotNull final Time end) {
        if (changes.contains(EVERYTHING)) {
            this.touched.clear();
        }
        this.touched.forEach(earlier -> {
            earlier.reads().removeAll(changes);
            earlier.changes().removeAll(changes);
        });
        this.named.addAll(reads);
        this.named.addAll(changes);
        this.touched.add(new Touched(step, new HashSet<>(reads), new HashSet<>(changes), start, end));
    }

    /**
     * Tells whether two steps touch the same.
     *
     * @param one   what one touches
     * @param other what the other one touches
     * @return whether there is something in both
     */
    private static boolean meet(@NotNull final Collection<String> one, @NotNull final Collection<String> other) {
        return !one.isEmpty() && !other.isEmpty() && (one.contains(EVERYTHING) || other.contains(EVERYTHING)
                || one.stream().anyMatch(other::contains));
    }

    /**
     * Returns how long a step takes.
     *
     * @param step the step
     * @param now  what is true when it begins
     * @return the milliseconds, or why nobody can tell
     */
    @NotNull
    private static Time length(@NotNull final SceneStep step, @NotNull final Map<String, String> now) {
        if (step.length().isPresent()) {
            return Time.ZERO.plus(step.length().getAsInt());
        }
        final Optional<Walk> walk = read(step, CoreSteps.WALK);
        if (walk.isPresent()) {
            final String from = now.get("person:" + walk.get().who());
            final String to = standing(now, walk.get().to(), "");
            final String why = obstacle(from, to);
            return UNSURE.equals(why) ? Time.ZERO.because(now.get("doubt") + " module-off")
                    : why.isEmpty() ? Time.ZERO.plus((double) Math.round(way(from, to) / walk.get().pace()
                            .orElse(64.0) * 1_000)) : Time.ZERO.because(step.id() + " " + why);
        }
        if (isForeign(step)) {
            return Time.ZERO.because(step.id() + " module-off");
        }
        return Time.ZERO.plus(read(step, CoreSteps.WAIT).map(Wait::millis)
                .or(() -> read(step, CoreSteps.SOUND_FADE).map(SoundFade::over)).orElse(0));
    }

    /**
     * Returns what stands in the way between two places.
     *
     * @param from the start
     * @param to   the goal
     * @return why nobody can tell how long it takes, {@value #UNSURE} when one of them is not sure, or an empty text
     */
    @NotNull
    private static String obstacle(@NotNull final String from, @NotNull final String to) {
        if (UNSURE.equals(from) || UNSURE.equals(to)) {
            return UNSURE;
        }
        if (!from.contains(",") || !to.contains(",")) {
            return "cannot-tell";
        }
        if (cell(from).length == 0 || cell(to).length == 0) {
            return "no-map";
        }
        return way(from, to) < 0 ? "no-way" : "";
    }

    /**
     * Returns how far it is from one place to another.
     *
     * @param from the start
     * @param to   the goal
     * @return the pixels, or a negative number when there is no way
     */
    private static int way(@NotNull final String from, @NotNull final String to) {
        final int[] start = cell(from);
        final int[] goal = cell(to);
        return start.length == 0 || goal.length == 0 || !map(from).equals(map(to)) || goal[0] == Stage.SIZE - 1
                ? -1 : Stage.CELL * (Math.abs(start[0] - goal[0]) + Math.abs(start[1] - goal[1]));
    }

    /**
     * Returns the map a place is on.
     *
     * @param place the place, such as {@code village 3,4 NORTH}
     * @return the map
     */
    @NotNull
    private static String map(@NotNull final String place) {
        return place.split(" ", -1)[0];
    }

    /**
     * Returns the cell a place is on.
     *
     * @param place the place
     * @return the column and the row, or nothing for no place and one outside the map
     */
    @NotNull
    private static int[] cell(@NotNull final String place) {
        final String[] parts = place.split("[ ,]", -1);
        if (parts.length < 3) {
            return new int[0];
        }
        final int[] cell = {Integer.parseInt(parts[1]), Integer.parseInt(parts[2])};
        return isOnMap(cell[0], cell[1]) ? cell : new int[0];
    }

    /**
     * Tells whether the maps have a cell.
     *
     * @param column the column
     * @param row    the row
     * @return whether they have it
     */
    private static boolean isOnMap(final int column, final int row) {
        return column >= 0 && row >= 0 && column < Stage.SIZE && row < Stage.SIZE;
    }

    /**
     * Returns the standing of somebody who is put on a spot.
     *
     * @param now    what is true
     * @param spot   the spot
     * @param facing where they look, or an empty text
     * @return the standing
     */
    @NotNull
    private static String standing(@NotNull final Map<String, String> now, @NotNull final Spot spot,
                                   @NotNull final String facing) {
        if (spot.as(Spot.CELL).isPresent()) {
            final Spot.Cell cell = spot.as(Spot.CELL).get();
            return cell.map().id() + " " + cell.x() + "," + cell.y() + " " + facing;
        }
        final String other = now.get("person:" + spot.as(Spot.NEAR).orElseThrow().who());
        if (UNSURE.equals(other)) {
            return UNSURE;
        }
        final int[] cell = cell(other);
        if (cell.length == 0) {
            return "unknown ";
        }
        // Below, or to the right of somebody in the last row, or to the left of somebody in the corner.
        final boolean below = isOnMap(cell[0], cell[1] + 1);
        final int side = isOnMap(cell[0] + 1, cell[1]) ? 1 : -1;
        return map(other) + " " + (below ? cell[0] + "," + (cell[1] + 1) : cell[0] + side + "," + cell[1]) + " "
                + facing;
    }

    /**
     * Does what a step does.
     *
     * @param step the step
     * @param now  what is true, which is changed
     */
    private static void change(@NotNull final SceneStep step, @NotNull final Map<String, String> now) {
        if (isForeign(step)) {
            now.replaceAll((thing, value) -> thing.startsWith("look:") || thing.startsWith("variant:") ? value
                    : UNSURE);
            now.put("doubt", step.id());
        }
        read(step, CoreSteps.CHANGE).ifPresent(change -> change.effects().forEach(effect -> change(effect, now)));
        read(step, CoreSteps.PLACE).ifPresent(place -> now.put("person:" + place.who(), placed(place, now)));
        read(step, CoreSteps.LEAVE).ifPresent(leave -> now.put("person:" + leave.who(), "away"));
        read(step, CoreSteps.TURN).ifPresent(turn -> now.computeIfPresent("person:" + turn.who(),
                (who, at) -> at.contains(" ") ? at.substring(0, at.lastIndexOf(' ') + 1) + turn.facing().orElseThrow()
                        : at));
        read(step, CoreSteps.WALK).ifPresent(walk -> {
            final String from = now.get("person:" + walk.who());
            final String to = standing(now, walk.to(), "");
            now.put("person:" + walk.who(), !UNSURE.equals(to) && walk.blocked().equals(Walk.STOP)
                    && way(from, to) < 0 ? "unknown " : to);
        });
        read(step, CoreSteps.GO_TO_MAP).ifPresent(go -> now.put("map", go.map().id()));
        read(step, CoreSteps.CAMERA).ifPresent(camera -> now.put("camera", camera(camera, now)));
        read(step, CoreSteps.SOUND_STOP).ifPresent(stop -> now.put("sound:" + stop.channel(), "silent"));
        read(step, CoreSteps.SOUND_START).ifPresent(sound -> now.put("sound:" + sound.channel(),
                sound.loops() ? sound.file().asset() + " " + sound.volume().orElse(1.0) : "silent"));
        read(step, CoreSteps.SOUND_FADE).ifPresent(fade -> now.computeIfPresent("sound:" + fade.channel(),
                (channel, sound) -> faded(fade, sound)));
    }

    /**
     * Returns a sound that was faded.
     *
     * @param fade  how it fades
     * @param sound what played
     * @return what plays then
     */
    @NotNull
    private static String faded(@NotNull final SoundFade fade, @NotNull final String sound) {
        return fade.to() == 0 || "silent".equals(sound) ? "silent" : UNSURE.equals(sound) ? UNSURE
                : sound.split(" ", -1)[0] + " " + fade.to();
    }

    /**
     * Returns where somebody is who was put somewhere.
     *
     * @param place the step
     * @param now   what is true
     * @return the standing
     */
    @NotNull
    private static String placed(@NotNull final Place place, @NotNull final Map<String, String> now) {
        final String at = now.get("person:" + place.who());
        return standing(now, place.at(), place.facing().map(Enum::name)
                .orElse(at.contains(" ") ? at.substring(at.lastIndexOf(' ') + 1) : ""));
    }

    /**
     * Returns what the camera shows after a step.
     *
     * @param camera the step
     * @param now    what is true
     * @return the view
     */
    @NotNull
    private static String camera(@NotNull final Camera camera, @NotNull final Map<String, String> now) {
        final String to = camera.to().map(spot -> standing(now, spot, "")).orElse("player");
        if (UNSURE.equals(to) || (camera.zoom().isEmpty() && UNSURE.equals(now.get("camera")))) {
            return UNSURE;
        }
        final String zoom = now.get("camera").substring(now.get("camera").lastIndexOf(' ') + 1);
        return (to.startsWith("unknown") ? "player" : to.strip()) + " "
                + camera.zoom().map(String::valueOf).orElse(zoom);
    }

    /**
     * Does what an effect does.
     *
     * @param effect the effect
     * @param now    what is true, which is changed
     */
    private static void change(@NotNull final Effect effect, @NotNull final Map<String, String> now) {
        effect.as(Effect.FLAG).ifPresent(flag -> now.put("flag:" + flag.flag().flag(), "" + flag.value()));
        effect.as(Effect.VARIABLE).ifPresent(variable -> now.computeIfPresent("variable:coins", (name, coins) ->
                UNSURE.equals(coins) ? UNSURE : "" + (Integer.parseInt(coins) + Stage.amount(variable.value()))));
    }

    /**
     * Returns what is true inside a memory at first.
     *
     * @param memory the memory
     * @param now    what is true around it
     * @return the moment
     */
    @NotNull
    private Map<String, String> remembered(@NotNull final Memory memory, @NotNull final Map<String, String> now) {
        final Map<String, String> inside = under(now, memory.world().orElse(WorldOverride.EMPTY));
        memory.map().ifPresent(map -> inside.put("map", map.id()));
        memory.looks().forEach((who, look) -> inside.put("look:" + who, look));
        memory.variant().forEach((dimension, value) -> inside.put("variant:" + dimension, value));
        this.scene.cast().stream().filter(member -> memory.places().containsKey(member.id())).forEach(member ->
                inside.put("person:" + member.id(), standing(inside, memory.places().get(member.id()), "")));
        return inside;
    }

    /**
     * Notes what a step reads and changes.
     *
     * @param step    the step
     * @param reads   receives what it reads
     * @param changes receives what it changes
     */
    private static void touch(@NotNull final SceneStep step, @NotNull final Set<String> reads,
                              @NotNull final Set<String> changes) {
        if (isForeign(step)) {
            changes.add(EVERYTHING);
        }
        read(step, CoreSteps.MEMORY).ifPresent(memory -> {
            reads.add(EVERYTHING);
            changes.add(EVERYTHING);
        });
        read(step, CoreSteps.END).ifPresent(end -> reads.add(EVERYTHING));
        read(step, CoreSteps.CHANGE).ifPresent(change -> change.effects().forEach(effect ->
                touch(effect, reads, changes)));
        read(step, CoreSteps.PLACE).ifPresent(place -> moved(place.who(), Optional.of(place.at()), reads, changes));
        read(step, CoreSteps.WALK).ifPresent(walk -> moved(walk.who(), Optional.of(walk.to()), reads, changes));
        read(step, CoreSteps.TURN).ifPresent(turn -> moved(turn.who(), Optional.empty(), reads, changes));
        read(step, CoreSteps.LEAVE).ifPresent(leave -> changes.add("person:" + leave.who()));
        read(step, CoreSteps.GO_TO_MAP).ifPresent(go -> changes.add("map"));
        read(step, CoreSteps.CAMERA).ifPresent(camera -> {
            near(camera.to(), reads);
            reads.add("camera");
            changes.add("camera");
        });
        read(step, CoreSteps.SOUND_STOP).ifPresent(sound -> changes.add("sound:" + sound.channel()));
        read(step, CoreSteps.SOUND_START).ifPresent(sound -> changes.add("sound:" + sound.channel()));
        read(step, CoreSteps.SOUND_FADE).ifPresent(sound -> {
            reads.add("sound:" + sound.channel());
            changes.add("sound:" + sound.channel());
        });
    }

    /**
     * Notes what moving somebody reads and changes.
     *
     * @param who     who moves
     * @param to      where to
     * @param reads   receives what it reads
     * @param changes receives what it changes
     */
    private static void moved(@NotNull final String who, @NotNull final Optional<Spot> to,
                              @NotNull final Set<String> reads, @NotNull final Set<String> changes) {
        near(to, reads);
        reads.add("person:" + who);
        changes.add("person:" + who);
    }

    /**
     * Notes who has to be found to find a spot.
     *
     * @param spot  the spot
     * @param reads receives them
     */
    private static void near(@NotNull final Optional<Spot> spot, @NotNull final Set<String> reads) {
        spot.flatMap(at -> at.as(Spot.NEAR)).ifPresent(near -> reads.add("person:" + near.who()));
    }

    /**
     * Notes what an effect reads and changes.
     *
     * @param effect  the effect
     * @param reads   receives what it reads
     * @param changes receives what it changes
     */
    private static void touch(@NotNull final Effect effect, @NotNull final Set<String> reads,
                              @NotNull final Set<String> changes) {
        effect.as(Effect.FLAG).ifPresent(flag -> changes.add("flag:" + flag.flag().flag()));
        effect.as(Effect.VARIABLE).ifPresent(variable -> {
            reads.add("variable:coins");
            changes.add("variable:coins");
        });
    }

    /**
     * Returns the flag a condition asks.
     *
     * @param condition the condition
     * @return the flag, or nothing for a condition that always holds
     */
    @NotNull
    private static Set<String> asked(@NotNull final Condition condition) {
        if (condition.equals(Condition.ALWAYS)) {
            return new HashSet<>();
        }
        final Condition on = condition instanceof Condition.Not(var denied) ? denied : condition;
        return new HashSet<>(Set.of("flag:" + Stage.FLAGS.stream().filter(flag -> Stage.is(flag).equals(on))
                .findFirst().orElseThrow()));
    }

    /**
     * Tells whether a condition holds now.
     *
     * @param condition the condition
     * @return {@code true}, {@code false} or {@value #UNSURE}
     */
    @NotNull
    private String truth(@NotNull final Condition condition) {
        if (condition.equals(Condition.ALWAYS)) {
            return "true";
        }
        final String on = this.levels.getLast().get(asked(condition).iterator().next());
        return UNSURE.equals(on) || !(condition instanceof Condition.Not) ? on : "" + "false".equals(on);
    }

    /**
     * Tells whether a step belongs to a module that is off.
     *
     * @param step the step
     * @return whether it does
     */
    private static boolean isForeign(@NotNull final SceneStep step) {
        return !step.payload().orElseThrow().type().module().value().equals("core.cutscene");
    }

    /**
     * Reads the data of a step.
     *
     * @param <D>  the type of the data
     * @param step the step
     * @param type the type of step that is wanted
     * @return its data, or empty for another type
     */
    @NotNull
    private static <D> Optional<D> read(@NotNull final SceneStep step, @NotNull final StepType<D> type) {
        return step.payload().filter(payload -> payload.type().equals(type.payload())).flatMap(type::read);
    }

    /**
     * A moment on the clock, which begins anew whenever the player went on.
     *
     * @param depth   how many times the player went on
     * @param millis  the milliseconds since then; no number when nobody can tell
     * @param reasons the steps with the reasons why nobody can tell
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Time(int depth, double millis, @NotNull SortedSet<String> reasons) {

        /**
         * The beginning.
         */
        @NotNull
        static final Time ZERO = new Time(0, 0, new TreeSet<>());

        /**
         * Tells whether somebody can tell when it is.
         *
         * @return whether it has a number
         */
        boolean isKnown() {
            return !Double.isNaN(this.millis);
        }

        /**
         * Returns the later one of two moments.
         *
         * @param other the other one
         * @return the later one; nobody can tell which one it is when one of them is not known
         */
        @NotNull
        Time max(@NotNull final Time other) {
            if (this.depth != other.depth) {
                return this.depth > other.depth ? this : other;
            }
            final SortedSet<String> both = new TreeSet<>(this.reasons);
            both.addAll(other.reasons);
            return new Time(this.depth, Math.max(this.millis, other.millis), both);
        }

        /**
         * Returns a later moment.
         *
         * @param length how much later
         * @return the moment
         */
        @NotNull
        Time plus(final double length) {
            return new Time(this.depth, this.millis + length, this.reasons);
        }

        /**
         * Returns a later moment.
         *
         * @param length how much later, where somebody can tell
         * @return the moment
         */
        @NotNull
        Time plus(@NotNull final Time length) {
            final SortedSet<String> both = new TreeSet<>(this.reasons);
            both.addAll(length.reasons);
            return new Time(this.depth, this.millis + length.millis, both);
        }

        /**
         * Returns a later moment nobody can tell.
         *
         * @param reason the step and why
         * @return the moment
         */
        @NotNull
        Time because(@NotNull final String reason) {
            final SortedSet<String> both = new TreeSet<>(this.reasons);
            both.add(reason);
            return new Time(this.depth, Double.NaN, both);
        }
    }

    /**
     * One way through a step.
     *
     * @param id     its id
     * @param truth  whether its condition holds
     * @param answer the answer it belongs to, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Branch(@NotNull String id, @NotNull String truth, @Nullable Answer answer) {

        /**
         * Tells whether it can be taken.
         *
         * @return whether its condition is not known to fail
         */
        boolean open() {
            return !"false".equals(this.truth);
        }
    }

    /**
     * What a step touched.
     *
     * @param step    the step
     * @param reads   what it read
     * @param changes what it changed
     * @param start   when it began
     * @param end     when it ended
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Touched(@NotNull String step, @NotNull Set<String> reads, @NotNull Set<String> changes,
                           @NotNull Time start, @NotNull Time end) {

        /**
         * Returns a copy that later steps can change on their own.
         *
         * @return the copy
         */
        @NotNull
        Touched copy() {
            return new Touched(this.step, new HashSet<>(this.reads), new HashSet<>(this.changes), this.start,
                    this.end);
        }
    }
}
