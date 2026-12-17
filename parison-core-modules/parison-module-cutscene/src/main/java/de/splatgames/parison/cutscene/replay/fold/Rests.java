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
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What everything in a run rests on: the kinds of assumptions that were made on the way to it.
 *
 * <p>A step that rests on nothing is certain. One after an assumption is only as true as that assumption, whatever
 * is known about the step itself.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Rests {

    /**
     * What was found at each step.
     */
    @NotNull
    private final Map<String, SceneRun.Passed> steps;

    /**
     * What is assumed at a step itself, by its id.
     */
    @NotNull
    private final Function<String, Set<Assumed>> own;

    /**
     * What was assumed before each step.
     */
    @NotNull
    private final Map<String, Set<Assumed>> before = new HashMap<>();

    /**
     * What was assumed until each way through a step is over.
     */
    @NotNull
    private final Map<String, Map<String, Set<Assumed>>> ways = new HashMap<>();

    /**
     * What was assumed until the scene is over.
     */
    @NotNull
    private final Set<Assumed> end;

    /**
     * What was assumed until the scene was ended by a step, or {@code null} before that.
     */
    @Nullable
    private Set<Assumed> finish;

    /**
     * Goes along a run.
     *
     * @param outline the steps of the scene
     * @param steps   what was found at each step
     * @param own     what is assumed at a step itself, by its id
     */
    private Rests(@NotNull final SceneOutline outline, @NotNull final Map<String, SceneRun.Passed> steps,
                  @NotNull final Function<String, Set<Assumed>> own) {
        this.steps = steps;
        this.own = own;
        final Set<Assumed> bottom = walk(outline.roots(), Set.of(), true);
        this.end = this.finish == null ? bottom : this.finish;
    }

    /**
     * Finds out what everything in a run rests on.
     *
     * @param outline the steps of the scene
     * @param steps   what was found at each step, by its id
     * @param own     what is assumed at a step itself, by its id
     * @return the assumptions
     * @throws NullPointerException if a parameter is {@code null}
     */
    @NotNull
    public static Rests of(@NotNull final SceneOutline outline, @NotNull final Map<String, SceneRun.Passed> steps,
                           @NotNull final Function<String, Set<Assumed>> own) {
        return new Rests(Objects.requireNonNull(outline, "outline"), Objects.requireNonNull(steps, "steps"),
                Objects.requireNonNull(own, "own"));
    }

    /**
     * Returns what was assumed on the way to a step.
     *
     * @param step the id of the step
     * @return the assumptions without its own, empty for one that is certain or has no place in the scene
     */
    @NotNull
    public Set<Assumed> before(@NotNull final String step) {
        return this.before.getOrDefault(step, Set.of());
    }

    /**
     * Returns what was assumed until a way through a step is over, as if it is the one that is taken.
     *
     * @param step the id of the step
     * @param way  the way
     * @return the assumptions, with those at the step itself
     */
    @NotNull
    public Set<Assumed> way(@NotNull final String step, @NotNull final String way) {
        return this.ways.getOrDefault(step, Map.of()).getOrDefault(way, Set.of());
    }

    /**
     * Returns what was assumed until the scene is over.
     *
     * @return the assumptions, empty when its end is certain
     */
    @NotNull
    public Set<Assumed> end() {
        return this.end;
    }

    /**
     * Goes along steps that follow each other.
     *
     * @param nodes the steps
     * @param from  what was assumed before the first one
     * @param comes whether the run comes to them
     * @return what was assumed after the last one, or until the scene ended among them
     */
    @NotNull
    private Set<Assumed> walk(@NotNull final List<SceneOutline.Node> nodes, @NotNull final Set<Assumed> from,
                              final boolean comes) {
        Set<Assumed> now = from;
        Set<Assumed> ended = null;
        for (final SceneOutline.Node node : nodes) {
            now = pass(node, now, comes && this.finish == null);
            if (comes && ended == null && this.finish != null) {
                ended = now;
            }
        }
        return ended == null ? now : ended;
    }

    /**
     * Passes a step with everything inside it.
     *
     * @param node  the step
     * @param now   what was assumed before it
     * @param comes whether the run comes to it
     * @return what was assumed after it
     */
    @NotNull
    private Set<Assumed> pass(@NotNull final SceneOutline.Node node, @NotNull final Set<Assumed> now,
                              final boolean comes) {
        final SceneRun.Passed passed = Objects.requireNonNull(this.steps.get(node.id()), node.id());
        this.before.put(node.id(), now);
        final Set<Assumed> inside = both(now, this.own.apply(node.id()));
        if (comes && passed.reached() && node.data(CoreSteps.END).isPresent()) {
            this.finish = inside;
        }
        Set<Assumed> after = inside;
        final Map<String, Set<Assumed>> ends = new HashMap<>();
        for (final SceneRun.PassedWay way : passed.ways()) {
            final Set<Assumed> end = walk(node.children(way.outcome()), inside,
                    comes && passed.reached() && way.taken());
            ends.put(way.outcome(), end);
            after = way.taken() ? end : after;
        }
        this.ways.put(node.id(), ends);
        return passed.plays() ? after : now;
    }

    /**
     * Puts assumptions together.
     *
     * @param some the ones
     * @param more the others
     * @return all of them, in the order they are declared in
     */
    @NotNull
    private static Set<Assumed> both(@NotNull final Set<Assumed> some, @NotNull final Set<Assumed> more) {
        if (some.containsAll(more)) {
            return some;
        }
        final Set<Assumed> all = EnumSet.copyOf(more);
        all.addAll(some);
        return Collections.unmodifiableSet(all);
    }

    /**
     * Returns the assumptions for a log.
     *
     * @return what the end rests on
     */
    @NotNull
    @Override
    public String toString() {
        return "Rests" + this.end;
    }
}
