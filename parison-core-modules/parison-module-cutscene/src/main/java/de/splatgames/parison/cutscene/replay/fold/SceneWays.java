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
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Every way through a scene at once.
 *
 * <p>The ways part at each answer and at each condition nobody can tell. Behind the step they parted at, two of them
 * become one again as soon as they differ in nothing a later step reads. So 40 choices one after another are 80 ways
 * and not a trillion. The values such ways differ in are kept for each thing on its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SceneWays {

    /**
     * How many ways are kept at once; beyond it, not all of them are looked at.
     */
    public static final int MAX_WAYS = 4_096;

    /**
     * How many steps are read on all ways together before only one way is followed.
     */
    private static final int MAX_WORK = 100_000;

    /**
     * What may be true before each step, by its id.
     */
    @NotNull
    private final Map<String, Collection<Layer>> before;

    /**
     * What may be true after the scene.
     */
    @NotNull
    private final Collection<Layer> after;

    /**
     * Whether every way was looked at.
     */
    private final boolean complete;

    /**
     * Creates the result.
     *
     * @param before   what may be true before each step
     * @param after    what may be true after the scene
     * @param complete whether every way was looked at
     */
    private SceneWays(@NotNull final Map<String, Collection<Layer>> before, @NotNull final Collection<Layer> after,
                      final boolean complete) {
        this.before = before;
        this.after = after;
        this.complete = complete;
    }

    /**
     * Goes along every way.
     *
     * @param outline the steps of the scene
     * @param rules   what they do
     * @return what may be true
     */
    @NotNull
    static SceneWays of(@NotNull final SceneOutline outline, @NotNull final Rules rules) {
        final Walker walker = new Walker(outline, rules);
        final Collection<Layer> last = walker.walk(outline.roots(), List.of(rules.start()));
        final List<Layer> ends = new ArrayList<>(walker.ends);
        ends.addAll(last);
        return new SceneWays(walker.before, walker.merged(ends.stream().map(rules::after).toList(),
                outline.order().size()), walker.complete);
    }

    /**
     * Tells whether every way was looked at.
     *
     * @return whether nothing but what this found can happen; otherwise not all ways were checked
     */
    public boolean isComplete() {
        return this.complete;
    }

    /**
     * Tells whether any way plays a step.
     *
     * @param step the id of the step
     * @return whether some way that was looked at comes to it and plays it
     */
    public boolean isReached(@NotNull final String step) {
        return this.before.containsKey(Objects.requireNonNull(step, "step"));
    }

    /**
     * Returns the moments a step may play in.
     *
     * @param step the id of the step
     * @return the moments, one for all ways nothing later tells apart; none for a step no way plays
     */
    @NotNull
    public List<SceneMoment> before(@NotNull final String step) {
        return this.before.getOrDefault(Objects.requireNonNull(step, "step"), List.of()).stream().map(Layer::moment)
                .toList();
    }

    /**
     * Returns everything that may be true of a thing when a step plays.
     *
     * @param step  the id of the step
     * @param thing the thing
     * @return its possible values, empty among them where nothing is known; none for a step no way plays
     */
    @NotNull
    public Set<Optional<Object>> before(@NotNull final String step, @NotNull final Thing thing) {
        return values(this.before.getOrDefault(Objects.requireNonNull(step, "step"), List.of()), thing);
    }

    /**
     * Returns the moments the game may go on with.
     *
     * @return the moments after the scene, one for all ways that only differ in single values
     */
    @NotNull
    public List<SceneMoment> after() {
        return this.after.stream().map(Layer::moment).toList();
    }

    /**
     * Returns everything that may be true of a thing after the scene.
     *
     * @param thing the thing
     * @return its possible values, empty among them where nothing is known
     */
    @NotNull
    public Set<Optional<Object>> after(@NotNull final Thing thing) {
        return values(this.after, thing);
    }

    /**
     * Collects the values of a thing.
     *
     * @param layers the moments
     * @param thing  the thing
     * @return its values in all of them
     */
    @NotNull
    private static Set<Optional<Object>> values(@NotNull final Collection<Layer> layers,
                                                @NotNull final Thing thing) {
        Objects.requireNonNull(thing, "thing");
        final Set<Optional<Object>> values = new LinkedHashSet<>();
        layers.forEach(layer -> values.addAll(layer.values(thing)));
        return Collections.unmodifiableSet(values);
    }

    /**
     * Returns the size of the result.
     *
     * @return a short description
     */
    @NotNull
    @Override
    public String toString() {
        return "SceneWays[" + this.before.size() + " steps, " + this.after.size() + " ends"
                + (this.complete ? "]" : ", not all]");
    }

    /**
     * Goes along all ways from step to step.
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
         * The index of the last step that reads a thing.
         */
        @NotNull
        private final Map<Thing, Integer> lastRead = new HashMap<>();

        /**
         * The things any step changes.
         */
        @NotNull
        private final Set<Thing> changed = new LinkedHashSet<>();

        /**
         * The index of the last step that may read anything, or -1.
         */
        private int lastReadAll = -1;

        /**
         * What may be true before each step.
         */
        @NotNull
        private final Map<String, Collection<Layer>> before = new LinkedHashMap<>();

        /**
         * Where ways ended the scene early.
         */
        @NotNull
        private final List<Layer> ends = new ArrayList<>();

        /**
         * How many steps were read on all ways together.
         */
        private int work;

        /**
         * Whether no way was given up so far.
         */
        private boolean complete = true;

        /**
         * Creates a walker.
         *
         * @param outline the steps
         * @param rules   what they do
         */
        private Walker(@NotNull final SceneOutline outline, @NotNull final Rules rules) {
            this.rules = rules;
            // What a step touches hardly depends on the moment, and one that asks for the world counts as reading all.
            final SceneMoment start = rules.start().moment();
            for (final SceneOutline.Node node : outline.order()) {
                final boolean memory = node.data(CoreSteps.MEMORY).isPresent()
                        || node.data(CoreSteps.END).isPresent();
                note(node, rules.happening(node, start).touches(), memory);
                rules.ways(node, start).forEach(way -> note(node, rules.touches(way.outcome()), false));
            }
        }

        /**
         * Notes what a step touches.
         *
         * @param node    the step
         * @param touches what it touches
         * @param waits   whether it reads everything only to wait, and does nothing with it
         */
        private void note(@NotNull final SceneOutline.Node node, @NotNull final Touches touches,
                          final boolean waits) {
            touches.reads().forEach(thing -> this.lastRead.merge(thing, node.index(), Math::max));
            this.changed.addAll(touches.changes());
            if (touches.readsAll() && !waits) {
                this.lastReadAll = Math.max(this.lastReadAll, node.index());
            }
        }

        /**
         * Goes along steps that lie beside each other.
         *
         * @param nodes the steps
         * @param from  what may be true before the first
         * @return what may be true after the last
         */
        @NotNull
        private Collection<Layer> walk(@NotNull final List<SceneOutline.Node> nodes,
                                       @NotNull final Collection<Layer> from) {
            Collection<Layer> layers = from;
            for (final SceneOutline.Node node : nodes) {
                if (layers.isEmpty()) {
                    return layers;
                }
                layers = pass(node, layers);
            }
            return layers;
        }

        /**
         * Plays a step with everything inside it on all ways that come to it.
         *
         * @param node   the step
         * @param layers what may be true before it
         * @return what may be true after it
         */
        @NotNull
        private Collection<Layer> pass(@NotNull final SceneOutline.Node node,
                                       @NotNull final Collection<Layer> layers) {
            this.work += layers.size();
            final List<Layer> plays = new ArrayList<>();
            final List<Layer> after = new ArrayList<>();
            for (final Layer layer : layers) {
                final Truth when = this.rules.truth(node.step().when(), layer.moment());
                if (when != Truth.FALSE) {
                    plays.add(layer);
                }
                if (when != Truth.TRUE) {
                    after.add(layer);
                }
            }
            if (plays.isEmpty()) {
                return after;
            }
            this.before.put(node.id(), plays);
            final Map<String, List<Layer>> inside = new LinkedHashMap<>();
            for (final Layer layer : plays) {
                final Layer played = this.rules.play(node, this.rules.happening(node, layer.moment()), layer);
                final List<Rules.Way> open = this.rules.ways(node, layer.moment()).stream().filter(Rules.Way::open)
                        .toList();
                open.forEach(way -> inside.computeIfAbsent(way.outcome().id(), id -> new ArrayList<>())
                        .add(this.rules.enter(node, way, played)));
                if (node.data(CoreSteps.END).isPresent()) {
                    this.ends.add(played);
                } else if (open.isEmpty()) {
                    after.add(played);
                }
            }
            inside.forEach((outcome, entered) -> walk(node.children(outcome), merged(entered, node.index()))
                    .forEach(layer -> after.add(this.rules.leave(node, layer))));
            return merged(after, node.last());
        }

        /**
         * Makes ways one that nothing later tells apart.
         *
         * @param layers what may be true on the ways
         * @param index  the index of the last step that was read on them
         * @return the ways that are left, at most {@link SceneWays#MAX_WAYS}
         */
        @NotNull
        private Collection<Layer> merged(@NotNull final Collection<Layer> layers, final int index) {
            if (layers.size() < 2) {
                return layers;
            }
            final Set<Thing> free = this.lastReadAll > index ? Set.of() : new LinkedHashSet<>(this.changed);
            free.removeIf(thing -> this.lastRead.getOrDefault(thing, -1) > index);
            final List<Thing> live = this.changed.stream().filter(thing -> !free.contains(thing)).toList();
            final Map<List<Object>, List<Layer>> alike = new LinkedHashMap<>();
            layers.forEach(layer -> alike.computeIfAbsent(key(layer, live), key -> new ArrayList<>()).add(layer));
            final int most = this.work > MAX_WORK ? 1 : MAX_WAYS;
            if (alike.size() > most) {
                this.complete = false;
            }
            return alike.values().stream().limit(most).map(group -> join(group, free)).toList();
        }

        /**
         * Returns what a later step may tell ways apart by.
         *
         * @param layer the moment with those outside its memories
         * @param live  the things a later step reads
         * @return what is true of them, also outside of the open memories
         */
        @NotNull
        private static List<Object> key(@NotNull final Layer layer, @NotNull final List<Thing> live) {
            final List<Object> key = new ArrayList<>();
            for (Layer level = layer; level != null; level = level.below()) {
                for (final Thing thing : live) {
                    key.add(level.values(thing));
                    key.add(level.moment().isSure(thing));
                }
            }
            return key;
        }

        /**
         * Makes ways one.
         *
         * @param layers the ways, alike in everything a later step reads
         * @param free   the things they may differ in
         * @return the first of them, with the values of the others beside its own
         */
        @NotNull
        private static Layer join(@NotNull final List<Layer> layers, @NotNull final Set<Thing> free) {
            final Layer first = layers.getFirst();
            if (layers.size() == 1) {
                return first;
            }
            final Map<Thing, Set<Optional<Object>>> also = new LinkedHashMap<>(first.also());
            for (final Thing thing : free) {
                final Set<Optional<Object>> values = new LinkedHashSet<>();
                layers.forEach(layer -> values.addAll(layer.values(thing)));
                if (values.size() > 1) {
                    also.put(thing, values);
                }
            }
            return new Layer(doubted(layers), also, first.below() == null ? null
                    : join(layers.stream().map(Layer::below).toList(), free));
        }

        /**
         * Returns the moment of the first way with the doubts of all of them.
         *
         * @param layers the ways
         * @return the moment
         */
        @NotNull
        private static SceneMoment doubted(@NotNull final List<Layer> layers) {
            final Set<String> unsure = new LinkedHashSet<>();
            Set<Thing> sure = null;
            for (final Layer layer : layers) {
                final SceneMoment moment = layer.moment();
                if (!moment.unsure().isEmpty()) {
                    unsure.addAll(moment.unsure());
                    if (sure == null) {
                        sure = new HashSet<>(moment.sure());
                    } else {
                        sure.retainAll(moment.sure());
                    }
                }
            }
            return layers.getFirst().moment().withDoubt(unsure, sure == null ? Set.of() : sure);
        }
    }
}
