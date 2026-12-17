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
import de.splatgames.parison.cutscene.replay.fold.SceneMoment;
import de.splatgames.parison.cutscene.replay.fold.SceneOutline;
import de.splatgames.parison.cutscene.replay.fold.SceneRun;
import de.splatgames.parison.cutscene.replay.fold.TooLargeException;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Writes down what is true at every step as the difference to a step before it.
 *
 * <p>Only a handful of whole moments is kept at any time, so a scene of thousands of steps costs what changes in it
 * and not its steps times everything there is.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MomentChanges {

    /**
     * How many differences one answer may hold, which are some megabytes.
     */
    static final int MAX_ENTRIES = 100_000;

    /**
     * Writes whole moments.
     */
    @NotNull
    private final Moments moments;

    /**
     * What is true at each step.
     */
    @NotNull
    private final SceneRun run;

    /**
     * The start of the scene, which everything may build on.
     */
    @NotNull
    private final Whole start;

    /**
     * What is different before each step.
     */
    @NotNull
    private final Map<String, Timeline.Change> before = new HashMap<>();

    /**
     * What is different when the game goes on.
     */
    @NotNull
    private final Timeline.Change after;

    /**
     * The step that was written last, whatever way it lies on.
     */
    @NotNull
    private Whole last;

    /**
     * The step the scene ends at, or {@code null} when it plays to the bottom.
     */
    @Nullable
    private Whole finish;

    /**
     * How many differences were written.
     */
    private int entries;

    /**
     * Writes every moment of a scene.
     *
     * @param moments writes whole moments
     * @param outline the steps of the scene
     * @param run     what is true at each step
     * @throws TooLargeException if there are too many differences
     */
    MomentChanges(@NotNull final Moments moments, @NotNull final SceneOutline outline, @NotNull final SceneRun run) {
        this.moments = moments;
        this.run = run;
        this.start = new Whole(null, run.start(), moments.of(run.start()));
        this.last = this.start;
        final Whole end = walk(outline.roots(), this.start);
        this.after = write(run.after(), moments.of(run.after()), List.of(this.finish == null ? end : this.finish,
                this.last, this.start));
    }

    /**
     * Returns what is true when the scene starts.
     *
     * @return the whole moment
     */
    @NotNull
    Timeline.Moment start() {
        return this.start.written;
    }

    /**
     * Returns what is different before a step.
     *
     * @param step the id of the step, one that has a place in the scene
     * @return the difference
     */
    @NotNull
    Timeline.Change before(@NotNull final String step) {
        return Objects.requireNonNull(this.before.get(step), step);
    }

    /**
     * Returns what is different when the game goes on.
     *
     * @return the difference
     */
    @NotNull
    Timeline.Change after() {
        return this.after;
    }

    /**
     * Writes steps that follow each other, and everything inside them.
     *
     * @param nodes the steps
     * @param from  the moment before the first one
     * @return the moment of the last step that was played
     */
    @NotNull
    private Whole walk(@NotNull final List<SceneOutline.Node> nodes, @NotNull final Whole from) {
        Whole tail = from;
        Whole beside = from;
        for (final SceneOutline.Node node : nodes) {
            final SceneRun.Passed passed = Objects.requireNonNull(this.run.steps().get(node.id()), node.id());
            final Whole here = write(node, passed, List.of(tail, beside, this.last, this.start));
            if (passed.reached() && node.kind().filter(kind -> kind.stepType().payload()
                    .equals(CoreSteps.END.payload())).isPresent()) {
                this.finish = here;
            }
            Whole inner = here;
            for (final SceneRun.PassedWay way : passed.ways()) {
                final Whole end = walk(node.children(way.outcome()), here);
                inner = way.taken() ? end : inner;
            }
            tail = passed.plays() ? inner : tail;
            beside = here;
        }
        return tail;
    }

    /**
     * Writes the moment before a step.
     *
     * @param node   the step
     * @param passed what is true there
     * @param bases  what it may build on
     * @return the whole moment
     */
    @NotNull
    private Whole write(@NotNull final SceneOutline.Node node, @NotNull final SceneRun.Passed passed,
                        @NotNull final List<Whole> bases) {
        final Timeline.Moment written = bases.stream().filter(base -> base.isOf(passed.before())).findFirst()
                .map(Whole::written).orElseGet(() -> this.moments.of(passed.before()));
        this.before.put(node.id(), write(passed.before(), written, bases));
        this.last = new Whole(node.id(), passed.before(), written);
        return this.last;
    }

    /**
     * Writes a moment as the smallest difference to one of several.
     *
     * @param moment  the moment
     * @param written the whole moment
     * @param bases   what it may build on
     * @return the difference
     */
    @NotNull
    private Timeline.Change write(@NotNull final SceneMoment moment, @NotNull final Timeline.Moment written,
                                  @NotNull final List<Whole> bases) {
        Difference best = null;
        for (final Whole base : bases) {
            final Difference one = new Difference(base, written, base.isOf(moment));
            best = best == null || one.size < best.size ? one : best;
            if (best.size == 0) {
                break;
            }
        }
        final Difference smallest = Objects.requireNonNull(best, "best");
        this.entries += smallest.size;
        if (this.entries > MAX_ENTRIES) {
            throw new TooLargeException("Too much changes in this scene to time it at once. Split it into several "
                    + "scenes, or let fewer people and facts change in it");
        }
        return smallest.change();
    }

    /**
     * A moment together with the step it belongs to.
     *
     * @param step    the id of the step, or {@code null} for the start of the scene
     * @param moment  what is true
     * @param written the same as the browser gets it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Whole(@Nullable String step, @NotNull SceneMoment moment, @NotNull Timeline.Moment written) {

        /**
         * Tells whether it was written from a moment. Steps without an effect hand the same one on, and comparing two
         * equal ones would cost as much as writing them.
         *
         * @param other the moment
         * @return whether it is that very one
         */
        @SuppressWarnings("ReferenceEquality")
        private boolean isOf(@NotNull final SceneMoment other) {
            return this.moment == other;
        }
    }

    /**
     * The difference between two moments.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Difference {

        /**
         * The step it builds on, or {@code null} for the start of the scene.
         */
        @Nullable
        private final String since;

        /**
         * The moment it leads to.
         */
        @NotNull
        private final Timeline.Moment now;

        /**
         * The moment it builds on.
         */
        @NotNull
        private final Timeline.Moment old;

        /**
         * What is not there any more.
         */
        @NotNull
        private final List<String> gone = new ArrayList<>();

        /**
         * The people that changed.
         */
        @NotNull
        private final Map<String, Timeline.Person> people;

        /**
         * The facts that changed.
         */
        @NotNull
        private final Map<String, VariableValue> facts;

        /**
         * The sounds that changed.
         */
        @NotNull
        private final Map<String, Timeline.Sound> sounds;

        /**
         * The dimensions that changed.
         */
        @NotNull
        private final Map<String, String> variant;

        /**
         * How many entries it has.
         */
        private final int size;

        /**
         * Compares two moments.
         *
         * @param base the moment it builds on
         * @param now  the moment it leads to
         * @param same whether both are known to be the same
         */
        private Difference(@NotNull final Whole base, @NotNull final Timeline.Moment now, final boolean same) {
            this.since = base.step;
            this.now = now;
            this.old = same ? now : base.written;
            if (this.old.map().isPresent() && now.map().isEmpty()) {
                this.gone.add("map");
            }
            this.people = changed("people", this.old.people(), now.people());
            this.facts = changed("facts", this.old.facts(), now.facts());
            this.sounds = changed("sounds", this.old.sounds(), now.sounds());
            this.variant = changed("variant", this.old.variant(), now.variant());
            this.size = this.gone.size() + this.people.size() + this.facts.size() + this.sounds.size()
                    + this.variant.size() + (isNew(Timeline.Moment::map) ? 1 : 0)
                    + (isNew(Timeline.Moment::camera) ? 1 : 0) + (isNew(Timeline.Moment::unsure) ? 1 : 0);
        }

        /**
         * Tells whether something that is written as a whole has changed.
         *
         * @param part the part of a moment
         * @return whether the new one has another value
         */
        private boolean isNew(@NotNull final Function<Timeline.Moment, Object> part) {
            return !part.apply(this.old).equals(part.apply(this.now));
        }

        /**
         * Returns the entries of a map that are new or different, and notes those that are gone.
         *
         * @param <V>  the type of the values
         * @param part the name of the map
         * @param from the entries before
         * @param to   the entries now
         * @return the entries to put in
         */
        @NotNull
        private <V> Map<String, V> changed(@NotNull final String part, @NotNull final Map<String, V> from,
                                           @NotNull final Map<String, V> to) {
            final Map<String, V> changed = new LinkedHashMap<>();
            if (from.equals(to)) {
                return changed;
            }
            if (to.isEmpty() && !from.isEmpty()) {
                this.gone.add(part);
                return changed;
            }
            from.keySet().stream().filter(key -> !to.containsKey(key)).map(key -> part + ":" + key)
                    .forEach(this.gone::add);
            to.forEach((key, value) -> {
                if (!value.equals(from.get(key))) {
                    changed.put(key, value);
                }
            });
            return changed;
        }

        /**
         * Returns the difference as the browser gets it.
         *
         * @return the difference, without what stays
         */
        @NotNull
        private Timeline.Change change() {
            return new Timeline.Change(Optional.ofNullable(this.since),
                    this.now.map().filter(map -> isNew(Timeline.Moment::map)), some(this.people), some(this.facts),
                    isNew(Timeline.Moment::camera) ? Optional.of(this.now.camera()) : Optional.empty(),
                    some(this.sounds), some(this.variant),
                    isNew(Timeline.Moment::unsure) ? Optional.of(this.now.unsure()) : Optional.empty(),
                    this.gone.isEmpty() ? Optional.empty() : Optional.of(this.gone));
        }

        /**
         * Returns entries unless there are none.
         *
         * @param <V>     the type of the values
         * @param entries the entries
         * @return the entries, or empty
         */
        @NotNull
        private static <V> Optional<Map<String, V>> some(@NotNull final Map<String, V> entries) {
            return entries.isEmpty() ? Optional.empty() : Optional.of(entries);
        }
    }
}
