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

package de.splatgames.parison.cutscene.replay.time;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.replay.fold.Assumed;
import de.splatgames.parison.cutscene.replay.fold.Ground;
import de.splatgames.parison.cutscene.replay.fold.Rests;
import de.splatgames.parison.cutscene.replay.fold.SceneFold;
import de.splatgames.parison.cutscene.replay.fold.SceneOutline;
import de.splatgames.parison.cutscene.replay.fold.SceneRun;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Works out when everything in a scene happens, on the way the given answers lead.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Timelines {

    /**
     * How many points the routes of one answer may have in all.
     */
    private static final int MAX_POINTS = 20_000;

    /**
     * Nothing that is different from the start of the scene.
     */
    @NotNull
    private static final Timeline.Change NOTHING = new Timeline.Change(Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
            Optional.empty(), Optional.empty());

    /**
     * The scene.
     */
    @NotNull
    private final SceneFold fold;

    /**
     * The way that is played.
     */
    @NotNull
    private final SceneRun run;

    /**
     * Called before each step, and throws when nobody waits for the answer any more.
     */
    @NotNull
    private final Runnable watch;

    /**
     * Writes the moments down.
     */
    @NotNull
    private final MomentChanges changes;

    /**
     * The numbers of the pieces of time.
     */
    @NotNull
    private final IdentityHashMap<Branch.Piece, Integer> numbers = new IdentityHashMap<>();

    /**
     * The pieces of time, by their numbers.
     */
    @NotNull
    private final List<Branch.Piece> pieces = new ArrayList<>();

    /**
     * How many points the routes so far have.
     */
    private long points;

    /**
     * Creates it for one way.
     *
     * @param fold the scene
     * @param run  the way that is played
     * @param seen tells by its subject whether the person may know a fact of another module
     */
    private Timelines(@NotNull final SceneFold fold, @NotNull final SceneRun run,
                      @NotNull final Predicate<String> seen) {
        this.fold = fold;
        this.run = run;
        this.watch = fold.setting().watch();
        this.changes = new MomentChanges(new Moments(fold.setting(), seen, run), fold.outline(), run);
    }

    /**
     * Works out when everything in a scene happens.
     *
     * @param fold    the scene
     * @param answers the answers of the player, by the steps that ask; the first one counts where none is given
     * @param of      what tells this question from another one
     * @param reading how long people read, by the steps that say something
     * @param seen    tells by its subject whether the person may know a fact of another module
     * @return what happens when, and what is true then
     */
    @NotNull
    public static Timeline of(@NotNull final SceneFold fold, @NotNull final Map<String, String> answers,
                              @NotNull final String of, @NotNull final Map<String, Long> reading,
                              @NotNull final Predicate<String> seen) {
        return new Timelines(fold, fold.run(answers), seen).build(of, reading);
    }

    /**
     * Puts everything together.
     *
     * @param of      what tells this question from another one
     * @param reading how long people read, by the steps that say something
     * @return the timeline
     */
    @NotNull
    private Timeline build(@NotNull final String of, @NotNull final Map<String, Long> reading) {
        final SceneClock clock = SceneClock.of(this.fold, this.run);
        clock.played().piece(0);
        clock.played().pieces().forEach(this::number);
        final Map<String, SceneClock.Timed> walks = new HashMap<>();
        clock.steps().forEach(timed -> walks.put(timed.node().id(), timed));
        final Rests rests = Rests.of(this.fold.outline(), this.run.steps(), step -> assumed(walks.get(step)));
        final Map<String, Timeline.Step> steps = new LinkedHashMap<>();
        for (final SceneClock.Timed timed : clock.steps()) {
            this.watch.run();
            steps.put(timed.node().id(), step(timed, rests, Optional.ofNullable(reading.get(timed.node().id()))));
        }
        for (final SceneStep lost : this.fold.outline().lost()) {
            steps.put(lost.id(), lost(lost.id()));
        }
        final Timeline.Time end = time(clock.end(), clock.played());
        final List<Timeline.Stretch> stretches = new ArrayList<>();
        // Writing a stretch down never finds a new one, so the list does not grow here.
        for (final Branch.Piece piece : this.pieces) {
            stretches.add(new Timeline.Stretch(piece.openers().stream().findFirst()
                    .map(step -> unknown(new Unknown.Because(Unknown.PLAYER, step))),
                    stretches.size() == clock.end().depth() ? length(clock.end()) : length(piece),
                    piece.isTaken() && stretches.size() <= clock.end().depth()));
        }
        return new Timeline(of, steps, List.copyOf(steps.keySet()), stretches, end, names(rests.end()),
                this.changes.start(), this.changes.after());
    }

    /**
     * Returns the number of a piece of time.
     *
     * @param piece the piece
     * @return its number, a new one when it has none yet
     */
    private int number(@NotNull final Branch.Piece piece) {
        return this.numbers.computeIfAbsent(piece, missing -> {
            this.pieces.add(piece);
            return this.pieces.size() - 1;
        });
    }

    /**
     * Writes a step down.
     *
     * @param timed   the step on the clock
     * @param rests   what everything rests on
     * @param reading how long people read what it says
     * @return the step
     */
    @NotNull
    private Timeline.Step step(@NotNull final SceneClock.Timed timed, @NotNull final Rests rests,
                               @NotNull final Optional<Long> reading) {
        final SceneRun.Passed passed = this.run.steps().get(timed.node().id());
        final Timeline.Time from = time(timed.from(), timed.branch());
        final Timeline.Time to = timed.asks()
                ? unknown(new Unknown.Because(Unknown.PLAYER, timed.node().id()), timed.from(), timed.branch())
                : time(timed.to(), timed.branch());
        final List<Timeline.Way> ways = new ArrayList<>();
        for (final SceneRun.PassedWay way : passed.ways()) {
            final SceneClock.TimedWay inside = timed.ways().get(way.outcome());
            ways.add(new Timeline.Way(way.outcome(), way.taken(), timed.node().children(way.outcome()).stream()
                    .map(SceneOutline.Node::id).toList(), time(inside.from(), inside.branch()),
                    time(inside.to(), inside.branch()),
                    names(rests.way(timed.node().id(), way.outcome()))));
        }
        final Lengths.Length length = timed.length();
        return new Timeline.Step(from, to, length.because() == null ? known(length.millis())
                : unknown(length.because()), passed.reached(), timed.waitsFor(), ways,
                this.changes.before(timed.node().id()),
                route(length.route()), Optional.ofNullable(length.blocked()).flatMap(Ground.Way::blocked)
                        .map(point -> new Timeline.Point(point.x(), point.y())),
                names(assumed(timed)), names(rests.before(timed.node().id())), sound(timed.node()), reading);
    }

    /**
     * Returns what is assumed at a step itself.
     *
     * @param timed the step on the clock
     * @return the assumptions
     */
    @NotNull
    private Set<Assumed> assumed(@NotNull final SceneClock.Timed timed) {
        final Set<Assumed> assumed = this.run.steps().get(timed.node().id()).assumed();
        if (!timed.length().usual()) {
            return assumed;
        }
        final Set<Assumed> all = EnumSet.of(Assumed.PACE);
        all.addAll(assumed);
        return all;
    }

    /**
     * Writes assumptions down.
     *
     * @param assumed the assumptions
     * @return their names, always in the same order
     */
    @NotNull
    private static List<String> names(@NotNull final Set<Assumed> assumed) {
        return assumed.stream().sorted().map(one -> one.name().toLowerCase(Locale.ROOT)).toList();
    }

    /**
     * Writes down which sound a step starts.
     *
     * @param node the step
     * @return the sound, which goes on when the step is over, or empty for another step
     */
    @NotNull
    private static Optional<Timeline.StartedSound> sound(@NotNull final SceneOutline.Node node) {
        return node.data(CoreSteps.SOUND_START).map(sound -> new Timeline.StartedSound(sound.channel(),
                sound.file().asset().toString(), sound.volume().orElse(1.0), sound.loops()));
    }

    /**
     * Writes a way along a map down, as long as the answer does not get too long.
     *
     * @param way the way, or {@code null} for a step in which nobody walks
     * @return its points, or empty without a way and when the ways so far have too many points
     */
    @NotNull
    private Optional<List<Timeline.Point>> route(@Nullable final Ground.Way way) {
        if (way != null && way.open()) {
            this.points += way.points().size();
        }
        return this.points > MAX_POINTS ? Optional.empty() : points(way);
    }

    /**
     * Writes a step down that lies nowhere in the scene, such as in a step that was deleted elsewhere.
     *
     * @param step the step
     * @return the step without any time, which is never reached
     */
    @NotNull
    private Timeline.Step lost(@NotNull final String step) {
        final Unknown.Because because = new Unknown.Because(Unknown.CANNOT_TELL, step);
        final Timeline.Time never = new Timeline.Time(false, Optional.empty(), Optional.empty(),
                Optional.of(because.why().code()), Optional.of(step));
        return new Timeline.Step(never, never, unknown(because), false, List.of(), List.of(),
                NOTHING, Optional.empty(), Optional.empty(), List.of(), List.of(), Optional.empty(), Optional.empty());
    }

    /**
     * Writes a way along a map down.
     *
     * @param way the way, or {@code null} for a step in which nobody walks
     * @return its points, or empty without a way
     */
    @NotNull
    private static Optional<List<Timeline.Point>> points(@Nullable final Ground.Way way) {
        return Optional.ofNullable(way).filter(Ground.Way::open)
                .map(open -> open.points().stream().map(point -> new Timeline.Point(point.x(), point.y())).toList());
    }

    /**
     * Writes a moment on the clock down.
     *
     * @param instant the moment
     * @param branch  the pieces of time it lies in
     * @return the time, or why nobody can tell it
     */
    @NotNull
    private Timeline.Time time(@NotNull final Instant instant, @NotNull final Branch branch) {
        if (!instant.because().isEmpty()) {
            return unknown(instant.because().first(), instant, branch);
        }
        return new Timeline.Time(true, Optional.of(number(branch.piece(instant.depth()))),
                Optional.of(instant.millis()), Optional.empty(), Optional.empty());
    }

    /**
     * Writes a time down nobody can tell.
     *
     * @param because the reason
     * @param instant a moment in the same stretch
     * @param branch  the pieces of time it lies in
     * @return the time
     */
    @NotNull
    private Timeline.Time unknown(@NotNull final Unknown.Because because, @NotNull final Instant instant,
                                  @NotNull final Branch branch) {
        return new Timeline.Time(false, Optional.of(number(branch.piece(instant.depth()))), Optional.empty(),
                Optional.of(because.why().code()), Optional.of(because.step()));
    }

    /**
     * Returns how long a piece of time is.
     *
     * @param piece the piece
     * @return its length; unknown when it ends with a wait for the player
     */
    @NotNull
    private static Timeline.Length length(@NotNull final Branch.Piece piece) {
        return piece.waiting().isEmpty() ? length(piece.end())
                : unknown(new Unknown.Because(Unknown.PLAYER, piece.waiting().first()));
    }

    /**
     * Returns how long a piece of time is that ends at a moment.
     *
     * @param end the moment
     * @return the length, or why nobody can tell it
     */
    @NotNull
    private static Timeline.Length length(@NotNull final Instant end) {
        return end.isKnown() ? known(end.millis()) : unknown(end.because().first());
    }

    /**
     * Writes a length down.
     *
     * @param millis the milliseconds
     * @return the length
     */
    @NotNull
    private static Timeline.Length known(final long millis) {
        return new Timeline.Length(true, Optional.of(millis), Optional.empty(), Optional.empty());
    }

    /**
     * Writes a length down nobody can tell.
     *
     * @param because the reason
     * @return the length
     */
    @NotNull
    private static Timeline.Length unknown(@NotNull final Unknown.Because because) {
        return new Timeline.Length(false, Optional.empty(), Optional.of(because.why().code()),
                Optional.of(because.step()));
    }
}
