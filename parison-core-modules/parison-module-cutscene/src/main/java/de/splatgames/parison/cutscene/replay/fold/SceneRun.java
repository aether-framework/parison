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

package de.splatgames.parison.cutscene.replay.fold;

import de.splatgames.parison.cutscene.api.core.CoreSteps;
import de.splatgames.parison.world.api.condition.Truth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One way through a scene: what is true before and after each step.
 *
 * <p>Every step that has a place is there. A step on a way that is not taken, or behind the end of the scene, is
 * read as if the run came to it, and says that it does not.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneRun {

    /**
     * The steps in the order of the scene.
     */
    @NotNull
    private final Map<String, Passed> steps;

    /**
     * The moment the scene starts in.
     */
    @NotNull
    private final SceneMoment start;

    /**
     * The moment after the scene.
     */
    @NotNull
    private final SceneMoment after;

    /**
     * What had to be assumed before each step and before the end.
     */
    @NotNull
    private final Rests rests;

    /**
     * Creates a run.
     *
     * @param outline the steps of the scene
     * @param steps   the steps in the order of the scene
     * @param start   the moment the scene starts in
     * @param after   the moment after the scene
     */
    private SceneRun(@NotNull final SceneOutline outline, @NotNull final Map<String, Passed> steps,
                     @NotNull final SceneMoment start, @NotNull final SceneMoment after) {
        this.steps = Collections.unmodifiableMap(steps);
        this.start = start;
        this.after = after;
        this.rests = Rests.of(outline, steps, step -> steps.get(step).assumed());
    }

    /**
     * Goes along a scene.
     *
     * @param outline the steps of the scene
     * @param rules   what they do
     * @param answers the way taken at a step, by the id of the step
     * @return the run
     */
    @NotNull
    static SceneRun of(@NotNull final SceneOutline outline, @NotNull final Rules rules,
                       @NotNull final Map<String, String> answers) {
        final Layer start = rules.start();
        final Walker walker = new Walker(rules, answers);
        final Layer end = walker.walk(outline.roots(), start, true);
        // The steps were noted in the order they were read, which differs where a way that is not taken comes first.
        final Map<String, Passed> ordered = new LinkedHashMap<>();
        outline.order().forEach(node -> ordered.put(node.id(), walker.passed.get(node.id())));
        return new SceneRun(outline, ordered, start.moment(),
                rules.after(walker.finish == null ? end : walker.finish).moment());
    }

    /**
     * Returns the steps.
     *
     * @return the steps that have a place, by their ids, in the order of the scene
     */
    @NotNull
    public Map<String, Passed> steps() {
        return this.steps;
    }

    /**
     * Returns the moment the scene starts in.
     *
     * @return the moment before the first step
     */
    @NotNull
    public SceneMoment start() {
        return this.start;
    }

    /**
     * Returns what is true after the scene.
     *
     * @return the moment the game goes on with
     */
    @NotNull
    public SceneMoment after() {
        return this.after;
    }

    /**
     * Returns what had to be assumed before each step and before the end.
     *
     * @return the assumptions; whatever rests on none is certain
     */
    @NotNull
    public Rests rests() {
        return this.rests;
    }

    /**
     * Returns the size of the run.
     *
     * @return a short description
     */
    @NotNull
    @Override
    public String toString() {
        return "SceneRun[" + this.steps.size() + " steps]";
    }

    /**
     * What a run found at a step.
     *
     * @param before  the moment the step plays in
     * @param after   the moment after it, with everything inside it
     * @param plays   whether its condition lets it play
     * @param reached whether the run comes to it and it plays
     * @param ways    the ways through it, in their order
     * @param touches what the step itself touches, without its ways and what lies inside
     * @param assumed everything that had to be assumed at it to go on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Passed(@NotNull SceneMoment before, @NotNull SceneMoment after, boolean plays, boolean reached,
                         @NotNull List<PassedWay> ways, @NotNull Touches touches,
                         @NotNull Set<Assumed> assumed) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Passed {
            Objects.requireNonNull(before, "before");
            Objects.requireNonNull(after, "after");
            ways = List.copyOf(ways);
            Objects.requireNonNull(touches, "touches");
            assumed = Collections.unmodifiableSet(new LinkedHashSet<>(assumed));
        }
    }

    /**
     * A way through a step.
     *
     * @param outcome its id; steps may lie in a way their step does not have any more
     * @param open    whether the scene may go it at this moment
     * @param taken   whether this run goes it
     * @param touches what it reads, and what it changes before the first step inside plays
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record PassedWay(@NotNull String outcome, boolean open, boolean taken, @NotNull Touches touches) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public PassedWay {
            Objects.requireNonNull(outcome, "outcome");
            Objects.requireNonNull(touches, "touches");
        }
    }

    /**
     * Goes from step to step.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Walker {

        /**
         * What the steps do.
         */
        @NotNull
        private final Rules rules;

        /**
         * The answers that were given, by the id of the step.
         */
        @NotNull
        private final Map<String, String> answers;

        /**
         * What was found so far.
         */
        @NotNull
        private final Map<String, Passed> passed = new LinkedHashMap<>();

        /**
         * Where the run ended the scene, or {@code null} while it did not.
         */
        @Nullable
        private Layer finish;

        /**
         * Creates a walker.
         *
         * @param rules   what the steps do
         * @param answers the answers that were given
         */
        private Walker(@NotNull final Rules rules, @NotNull final Map<String, String> answers) {
            this.rules = rules;
            this.answers = answers;
        }

        /**
         * Goes along steps that lie beside each other.
         *
         * @param nodes the steps
         * @param from  the moment before the first
         * @param comes whether the run comes here
         * @return the moment after the last
         */
        @NotNull
        private Layer walk(@NotNull final List<SceneOutline.Node> nodes, @NotNull final Layer from,
                           final boolean comes) {
            Layer layer = from;
            Layer ended = null;
            for (final SceneOutline.Node node : nodes) {
                layer = pass(node, layer, comes && this.finish == null);
                if (comes && ended == null && this.finish != null) {
                    ended = layer;
                }
            }
            // What stands after the end of the scene is read too, but it never comes to change anything.
            return ended == null ? layer : ended;
        }

        /**
         * Plays one step with everything inside it.
         *
         * @param node  the step
         * @param layer the moment before it
         * @param comes whether the run comes to it
         * @return the moment after it
         */
        @NotNull
        private Layer pass(@NotNull final SceneOutline.Node node, @NotNull final Layer layer, final boolean comes) {
            final SceneMoment before = layer.moment();
            final Truth when = this.rules.truth(node.step().when(), before);
            final boolean plays = when != Truth.FALSE;
            final boolean reached = plays && comes;
            final Rules.Happening happening = this.rules.happening(node, before);
            Layer after = this.rules.play(node, happening, layer);
            if (reached && node.data(CoreSteps.END).isPresent()) {
                this.finish = after;
            }
            final List<Rules.Way> ways = this.rules.ways(node, before);
            final List<String> open = ways.stream().filter(Rules.Way::open).map(way -> way.outcome().id()).toList();
            final String given = this.answers.get(node.id());
            final String taken = open.contains(given) ? given : open.isEmpty() ? null : open.getFirst();
            final List<PassedWay> found = new ArrayList<>();
            final Layer entered = after;
            for (final Rules.Way way : ways) {
                final String outcome = way.outcome().id();
                final boolean goes = outcome.equals(taken);
                final Layer inside = this.rules.enter(node, way, entered);
                final Layer end = this.rules.leave(node, walk(node.children(outcome), inside, reached && goes));
                if (goes) {
                    after = end;
                }
                found.add(new PassedWay(outcome, way.open(), goes, this.rules.touches(way.outcome())));
            }
            final Set<String> lost = new LinkedHashSet<>(node.children().keySet());
            ways.forEach(way -> lost.remove(way.outcome().id()));
            for (final String outcome : lost) {
                walk(node.children(outcome), entered, false);
                found.add(new PassedWay(outcome, false, false, Touches.NOTHING));
            }
            final Set<Assumed> assumed = EnumSet.noneOf(Assumed.class);
            if (when == Truth.UNKNOWN) {
                assumed.add(Assumed.PLAYS);
            }
            if (Rules.asks(node) && open.size() > 1 && !open.contains(given)) {
                assumed.add(Assumed.ANSWER);
            }
            if (isWayAssumed(node, ways, taken)) {
                assumed.add(Assumed.WAY);
            }
            final Layer result = plays ? after : layer;
            this.passed.put(node.id(), new Passed(before, result.moment(), plays, reached, found,
                    plays ? happening.touches() : this.rules.reads(node), assumed));
            return result;
        }

        /**
         * Tells whether nobody can say that the way that is taken really is the one.
         *
         * @param node  the step
         * @param ways  the ways through it
         * @param taken the way that is taken, or {@code null} when none is open
         * @return whether it is assumed
         */
        private static boolean isWayAssumed(@NotNull final SceneOutline.Node node,
                                            @NotNull final List<Rules.Way> ways, @Nullable final String taken) {
            final Optional<Rules.Way> first = ways.stream().filter(Rules.Way::open).findFirst();
            if (taken == null || first.isEmpty()) {
                return false;
            }
            // The player may choose any answer that is offered; without one, the first way that holds is the one.
            return Rules.asks(node) ? ways.stream().anyMatch(way -> way.outcome().id().equals(taken)
                    && way.truth() != Truth.TRUE) : first.get().truth() != Truth.TRUE
                            || !first.get().outcome().id().equals(taken);
        }
    }
}
