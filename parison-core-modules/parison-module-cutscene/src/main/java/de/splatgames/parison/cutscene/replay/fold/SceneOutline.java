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

import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.SceneStep;
import de.splatgames.parison.cutscene.api.step.StepKind;
import de.splatgames.parison.cutscene.api.step.StepType;
import de.splatgames.parison.cutscene.step.KnownSteps;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The steps of a scene in reading order: a step, then what lies in it, then the step after it.
 *
 * <p>Every stored step is either in the order or has no place: it lies in a step that is gone, in itself, or deeper
 * than {@value #MAX_DEPTH} levels. A step without a place is kept and never plays.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneOutline {

    /**
     * How many steps can lie in each other.
     */
    public static final int MAX_DEPTH = 64;

    /**
     * The steps in reading order.
     */
    @NotNull
    private final List<Node> order;

    /**
     * The steps that lie in no other, in order.
     */
    @NotNull
    private final List<Node> roots;

    /**
     * The steps without a place, in stored order.
     */
    @NotNull
    private final List<SceneStep> lost;

    /**
     * Creates an outline.
     *
     * @param scene the scene
     * @param kinds the kinds of steps the project knows
     */
    private SceneOutline(@NotNull final Scene scene, @NotNull final KnownSteps kinds) {
        final Map<String, Map<String, List<SceneStep>>> inside = new HashMap<>();
        final List<SceneStep> first = new ArrayList<>();
        for (final SceneStep step : scene.steps()) {
            step.inside().ifPresentOrElse(around -> inside
                    .computeIfAbsent(around.step(), id -> new LinkedHashMap<>())
                    .computeIfAbsent(around.outcome(), id -> new ArrayList<>()).add(step), () -> first.add(step));
        }
        final List<Node> found = new ArrayList<>();
        this.roots = place(first, null, "", inside, kinds, found);
        this.order = Collections.unmodifiableList(found);
        final Map<String, Node> placed = new HashMap<>();
        found.forEach(node -> placed.put(node.id(), node));
        this.lost = scene.steps().stream().filter(step -> !placed.containsKey(step.id())).toList();
    }

    /**
     * Reads the order of a scene's steps.
     *
     * @param scene the scene
     * @param kinds the kinds of steps the project knows
     * @return the outline
     */
    @NotNull
    public static SceneOutline of(@NotNull final Scene scene, @NotNull final KnownSteps kinds) {
        return new SceneOutline(scene, kinds);
    }

    /**
     * Returns the steps in reading order.
     *
     * @return the steps that have a place
     */
    @NotNull
    public List<Node> order() {
        return this.order;
    }

    /**
     * Returns the steps that lie in no other.
     *
     * @return the steps in order
     */
    @NotNull
    public List<Node> roots() {
        return this.roots;
    }

    /**
     * Returns the steps without a place.
     *
     * @return the steps as stored, in stored order
     */
    @NotNull
    public List<SceneStep> lost() {
        return this.lost;
    }

    /**
     * Puts steps that lie beside each other in order, each with what lies in it.
     *
     * @param steps   the steps beside each other
     * @param around  the step they lie in, or {@code null}
     * @param outcome the way they lie in
     * @param inside  the steps by what they lie in
     * @param kinds   the known kinds
     * @param found   receives every step in reading order
     * @return the steps beside each other
     */
    @NotNull
    private static List<Node> place(@NotNull final List<SceneStep> steps, @Nullable final Node around,
                                    @NotNull final String outcome,
                                    @NotNull final Map<String, Map<String, List<SceneStep>>> inside,
                                    @NotNull final KnownSteps kinds, @NotNull final List<Node> found) {
        final int depth = around == null ? 1 : around.depth + 1;
        final Map<String, Node> before = new HashMap<>();
        final List<Node> placed = new ArrayList<>();
        for (final SceneStep step : depth > MAX_DEPTH ? List.<SceneStep>of() : steps) {
            final Node anchor = step.start().with().or(step.start()::after).map(before::get).orElse(null);
            final Node node = new Node(found.size(), step, step.payload().flatMap(kinds::reading).orElse(null),
                    step.payload().isPresent() && kinds.kindOf(step.payload().orElseThrow()).isEmpty(), depth, around,
                    outcome, anchor);
            found.add(node);
            placed.add(node);
            before.put(step.id(), node);
            // Taken out, so that no step is placed twice however the stored data refers to itself.
            final Map<String, List<SceneStep>> within = inside.remove(step.id());
            if (within != null) {
                within.forEach((way, children) -> node.children.put(way,
                        place(children, node, way, inside, kinds, found)));
            }
            node.last = found.size() - 1;
        }
        return Collections.unmodifiableList(placed);
    }

    /**
     * Returns what a person can read when they look for the outline.
     *
     * @return the number of steps and of those without a place
     */
    @NotNull
    @Override
    public String toString() {
        return "SceneOutline[" + this.order.size() + " steps, " + this.lost.size() + " without a place]";
    }

    /**
     * One step in its place.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Node {

        /**
         * Its number in reading order, from 0.
         */
        private final int index;

        /**
         * The step.
         */
        @NotNull
        private final SceneStep step;

        /**
         * Its kind, or {@code null} when nothing that is switched on can read it.
         */
        @Nullable
        private final StepKind kind;

        /**
         * Whether no switched-on module knows its kind.
         */
        private final boolean foreign;

        /**
         * On which level it lies, from 1.
         */
        private final int depth;

        /**
         * The step it lies in, or {@code null}.
         */
        @Nullable
        private final Node around;

        /**
         * The way of that step it lies in; empty when it lies in none.
         */
        @NotNull
        private final String outcome;

        /**
         * The earlier step beside it that it starts with or after, or {@code null}.
         */
        @Nullable
        private final Node anchor;

        /**
         * The steps in it by the way they lie in, in stored order.
         */
        @NotNull
        private final Map<String, List<Node>> children = new LinkedHashMap<>();

        /**
         * The number of the last step in it, its own when nothing lies in it.
         */
        private int last;

        /**
         * Creates a step in its place.
         *
         * @param index   its number in reading order
         * @param step    the step
         * @param kind    its kind, or {@code null}
         * @param foreign whether no switched-on module knows its kind
         * @param depth   its level
         * @param around  the step it lies in, or {@code null}
         * @param outcome the way it lies in
         * @param anchor  the step it starts with or after, or {@code null}
         */
        private Node(final int index, @NotNull final SceneStep step, @Nullable final StepKind kind,
                     final boolean foreign, final int depth, @Nullable final Node around,
                     @NotNull final String outcome, @Nullable final Node anchor) {
            this.index = index;
            this.step = step;
            this.kind = kind;
            this.foreign = foreign;
            this.depth = depth;
            this.around = around;
            this.outcome = outcome;
            this.anchor = anchor;
            this.last = index;
        }

        /**
         * Returns its number in reading order.
         *
         * @return the number, from 0
         */
        public int index() {
            return this.index;
        }

        /**
         * Returns the number of the last step that lies in it.
         *
         * @return the number, its own when nothing lies in it
         */
        public int last() {
            return this.last;
        }

        /**
         * Returns the id of the step.
         *
         * @return the id
         */
        @NotNull
        public String id() {
            return this.step.id();
        }

        /**
         * Returns the step.
         *
         * @return the step as stored
         */
        @NotNull
        public SceneStep step() {
            return this.step;
        }

        /**
         * Returns the kind of the step.
         *
         * @return the kind, or empty when nothing that is switched on can read the step
         */
        @NotNull
        public Optional<StepKind> kind() {
            return Optional.ofNullable(this.kind);
        }

        /**
         * Reads the step as one of the core's.
         *
         * @param type the core's type
         * @param <D>  what it stores
         * @return its data, or empty for another step
         */
        @NotNull
        public <D> Optional<D> data(@NotNull final StepType<D> type) {
            return kind().filter(known -> known.stepType().payload().equals(type.payload()))
                    .flatMap(known -> this.step.payload()).flatMap(type::read);
        }

        /**
         * Returns the level it lies on.
         *
         * @return the level, 1 for a step that lies in no other
         */
        public int depth() {
            return this.depth;
        }

        /**
         * Tells whether the step belongs to a module that is switched off or missing.
         *
         * @return whether no switched-on module knows its kind
         */
        public boolean isForeign() {
            return this.foreign;
        }

        /**
         * Returns the step it lies in.
         *
         * @return the step around it, or empty
         */
        @NotNull
        public Optional<Node> around() {
            return Optional.ofNullable(this.around);
        }

        /**
         * Returns the way of the step around it that it lies in.
         *
         * @return the outcome; empty when it lies in no step
         */
        @NotNull
        public String outcome() {
            return this.outcome;
        }

        /**
         * Returns the step it starts with or after.
         *
         * @return an earlier step beside it; empty when it starts in turn, or names a step that is no such one
         */
        @NotNull
        public Optional<Node> anchor() {
            return Optional.ofNullable(this.anchor);
        }

        /**
         * Tells whether it names a step to start with or after that is not an earlier one beside it.
         *
         * @return whether it starts in turn although it was to start otherwise
         */
        public boolean isAnchorLost() {
            return this.anchor == null && (this.step.start().with().isPresent()
                    || this.step.start().after().isPresent());
        }

        /**
         * Returns the steps in it.
         *
         * @return the steps by the way they lie in; empty when nothing lies in it
         */
        @NotNull
        public Map<String, List<Node>> children() {
            return Collections.unmodifiableMap(this.children);
        }

        /**
         * Returns the steps in one way through it.
         *
         * @param way the outcome
         * @return the steps in order, possibly none
         */
        @NotNull
        public List<Node> children(@NotNull final String way) {
            return this.children.getOrDefault(way, List.of());
        }

        /**
         * Returns the number and the id.
         *
         * @return the step in short
         */
        @NotNull
        @Override
        public String toString() {
            return this.index + ":" + id();
        }
    }
}
