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
import de.splatgames.parison.cutscene.api.scene.StepStart;
import de.splatgames.parison.cutscene.replay.fold.SceneFold;
import de.splatgames.parison.cutscene.replay.fold.SceneOutline;
import de.splatgames.parison.cutscene.replay.fold.SceneRun;
import de.splatgames.parison.cutscene.replay.fold.Touches;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Puts the steps of one run on the clock.
 *
 * <p>What the person wrote says when a step may start at the earliest. On top of it, a step waits for whatever it
 * reads or changes, so that watching a scene gives what reading it gives.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SceneClock {

    /**
     * What is true at each step.
     */
    @NotNull
    private final SceneRun run;

    /**
     * How long each step takes by itself.
     */
    @NotNull
    private final Lengths lengths;

    /**
     * The steps on the clock, by their index.
     */
    @NotNull
    private final Timed[] timed;

    /**
     * The pieces of time on the way that is played.
     */
    @NotNull
    private final Branch played = new Branch(true);

    /**
     * Called before each step, and throws when nobody waits for the answer any more.
     */
    @NotNull
    private final Runnable watch;

    /**
     * When the game goes on.
     */
    @NotNull
    private Instant end = Instant.ZERO;

    /**
     * Whether a step has ended the scene.
     */
    private boolean over;

    /**
     * Creates a clock.
     *
     * @param fold the scene
     * @param run  the way to time
     */
    private SceneClock(@NotNull final SceneFold fold, @NotNull final SceneRun run) {
        this.run = run;
        this.lengths = new Lengths(fold.setting());
        this.watch = fold.setting().watch();
        this.timed = new Timed[fold.outline().order().size()];
    }

    /**
     * Times a run.
     *
     * @param fold the scene
     * @param run  the way to time
     * @return the clock
     */
    @NotNull
    static SceneClock of(@NotNull final SceneFold fold, @NotNull final SceneRun run) {
        final SceneClock clock = new SceneClock(fold, run);
        final Waits waits = new Waits();
        Instant bottom = clock.walk(fold.outline().roots(), Instant.ZERO, waits, clock.played);
        if (!clock.over) {
            // Without a step that ends it, the scene goes on until the last change is made, also of a step that
            // holds nobody up.
            for (final Waits.Entry change : waits.changes()) {
                bottom = bottom.max(change.at());
            }
            clock.end = bottom;
        }
        clock.played.piece(clock.end.depth());
        return clock;
    }

    /**
     * Returns the steps on the clock.
     *
     * @return the steps, in the order of the scene
     */
    @NotNull
    List<Timed> steps() {
        return List.of(this.timed);
    }

    /**
     * Returns when the game goes on.
     *
     * @return the moment, on the way that is played
     */
    @NotNull
    Instant end() {
        return this.end;
    }

    /**
     * Returns the pieces of time on the way that is played.
     *
     * @return the pieces
     */
    @NotNull
    Branch played() {
        return this.played;
    }

    /**
     * Times steps that lie beside each other.
     *
     * @param nodes  the steps
     * @param from   when the first may start
     * @param waits  who has to be waited for
     * @param branch the pieces of time they lie in
     * @return when all of them are over that hold up what follows
     */
    @NotNull
    private Instant walk(@NotNull final List<SceneOutline.Node> nodes, @NotNull final Instant from,
                         @NotNull final Waits waits, @NotNull final Branch branch) {
        Instant end = from;
        Instant finished = null;
        Branch on = branch;
        Waits running = waits;
        for (final SceneOutline.Node node : nodes) {
            final boolean plays = passed(node).plays();
            if (finished == null && branch.isTaken() && this.over) {
                // The scene has ended. What follows is timed as if it had not, beside what really plays.
                finished = end;
                on = branch.aside(end.depth());
                running = waits.copy();
            }
            final StepStart start = node.step().start();
            final Instant written = node.anchor().map(anchor -> start.after().isPresent()
                    && passed(anchor).plays() ? this.timed[anchor.index()].to() : this.timed[anchor.index()].from())
                    .orElse(end)
                    .plus(start.delay());
            // A step that does not play is timed as if it did, and holds nobody up.
            final Timed step = time(node, written, plays ? running : running.copy(), plays ? on
                    : on.aside(written.depth()));
            this.timed[node.index()] = step;
            if (!plays) {
                running.reads(passed(node).touches(), node.id(), step.from());
            } else if (node.step().holds()) {
                end = end.max(step.to());
            }
        }
        return finished == null ? end : finished;
    }

    /**
     * Times one step with everything inside it.
     *
     * @param node    the step
     * @param written when it starts by what the person wrote
     * @param waits   who has to be waited for
     * @param branch  the pieces of time it lies in
     * @return the step on the clock
     */
    @NotNull
    private Timed time(@NotNull final SceneOutline.Node node, @NotNull final Instant written,
                       @NotNull final Waits waits, @NotNull final Branch branch) {
        this.watch.run();
        final SceneRun.Passed passed = passed(node);
        final List<Touches> touched = new ArrayList<>();
        touched.add(passed.touches());
        // Of a step that does not play only its condition was asked.
        passed.ways().stream().filter(way -> way.open() && passed.plays()).map(SceneRun.PassedWay::touches)
                .forEach(touched::add);
        final List<Waits.Entry> before = touched.stream().flatMap(touches -> waits.before(touches).stream()).toList();
        Instant from = written;
        for (final Waits.Entry entry : before) {
            from = from.max(entry.at());
        }
        final Set<String> waitsFor = new LinkedHashSet<>();
        before.stream().filter(entry -> entry.at().holdsUp(written)).map(Waits.Entry::step).sorted()
                .forEach(waitsFor::add);
        for (final Touches touches : touched) {
            waits.reads(touches, node.id(), from);
        }
        final Lengths.Length length = this.lengths.of(node, passed.before());
        final boolean asks = length.because() != null && length.because().why() == Unknown.PLAYER;
        final Instant own = asks ? from.whenPlayerGoesOn()
                : length.because() == null ? from.plus(length.millis()) : from.plus(length.because());
        waits.changes(passed.touches(), node.id(), own);
        final Branch.Piece piece = branch.piece(from.depth());
        piece.lasts(branch, from);
        if (asks) {
            piece.waits(branch, node.id());
        }
        final boolean memory = passed.touches().readsAll() && passed.touches().changesAll()
                && node.kind().filter(kind -> kind.stepType().payload().equals(CoreSteps.MEMORY.payload()))
                        .isPresent();
        Instant to = own;
        final Map<String, TimedWay> ways = new HashMap<>();
        // The ways that are not taken come first, as they must not see what the taken one does.
        for (final boolean taken : new boolean[]{false, true}) {
            for (final SceneRun.PassedWay way : passed.ways()) {
                if (way.taken() == taken) {
                    final Branch inside = taken ? branch : branch.aside(from.depth());
                    final Instant end = enter(node, way, own, taken ? waits : waits.copy(), inside, asks, memory);
                    ways.put(way.outcome(), new TimedWay(own, end, inside));
                    if (taken) {
                        to = end;
                    }
                }
            }
        }
        if (asks) {
            branch.piece(own.depth()).opens(branch, node.id());
        }
        branch.piece(to.depth()).lasts(branch, to);
        if (branch.isTaken() && !this.over && passed.reached() && node.data(CoreSteps.END).isPresent()) {
            this.over = true;
            this.end = to;
        }
        return new Timed(node, from, to, List.copyOf(waitsFor), length, ways, branch, asks && to.equals(own));
    }

    /**
     * Times what lies in one way of a step.
     *
     * @param node   the step
     * @param way    the way
     * @param from   when the first step inside may start
     * @param waits  who has to be waited for
     * @param branch the pieces of time of the way
     * @param asks   whether the player went on into the way
     * @param memory whether the step is a memory, which is only left when every change inside is over
     * @return when the way is over
     */
    @NotNull
    private Instant enter(@NotNull final SceneOutline.Node node, @NotNull final SceneRun.PassedWay way,
                          @NotNull final Instant from, @NotNull final Waits waits, @NotNull final Branch branch,
                          final boolean asks, final boolean memory) {
        if (asks) {
            branch.piece(from.depth()).opens(branch, node.id());
        }
        waits.changes(way.touches(), node.id(), from);
        Instant end = walk(children(node, way), from, waits, branch);
        if (memory) {
            final Collection<Waits.Entry> changes = waits.changes();
            for (final Waits.Entry change : changes) {
                end = end.max(change.at());
            }
            waits.changes(new Touches(Set.of(), Set.of(), true, true), node.id(), end);
        }
        branch.piece(end.depth()).lasts(branch, end);
        return end;
    }

    /**
     * Returns the steps in a way.
     *
     * @param node the step
     * @param way  the way
     * @return the steps inside, in the order of the scene
     */
    @NotNull
    private static List<SceneOutline.Node> children(@NotNull final SceneOutline.Node node,
                                                    @NotNull final SceneRun.PassedWay way) {
        return node.children(way.outcome());
    }

    /**
     * Returns what the run found at a step.
     *
     * @param node the step
     * @return what is true there
     */
    @NotNull
    private SceneRun.Passed passed(@NotNull final SceneOutline.Node node) {
        return this.run.steps().get(node.id());
    }

    /**
     * A step on the clock.
     *
     * @param node     the step
     * @param from     when it starts
     * @param to       when it is over, with everything inside it
     * @param waitsFor the ids of the steps that make it start later than the person wrote
     * @param length   how long it takes by itself
     * @param ways     its ways, by their ids
     * @param branch   the pieces of time it lies in
     * @param asks     whether it is over when the player goes on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Timed(@NotNull SceneOutline.Node node, @NotNull Instant from, @NotNull Instant to,
                 @NotNull List<String> waitsFor, @NotNull Lengths.Length length,
                 @NotNull Map<String, TimedWay> ways, @NotNull Branch branch, boolean asks) {
    }

    /**
     * A way through a step on the clock.
     *
     * @param from   when the first step inside may start
     * @param to     when it is over
     * @param branch the pieces of time it lies in
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record TimedWay(@NotNull Instant from, @NotNull Instant to, @NotNull Branch branch) {
    }
}
