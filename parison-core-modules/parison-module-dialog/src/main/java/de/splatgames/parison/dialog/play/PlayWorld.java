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
package de.splatgames.parison.dialog.play;

import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.condition.ConditionScope;
import de.splatgames.parison.world.api.condition.Explanation;
import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.WorldMoment;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The world while a conversation goes on: it answers conditions, takes changes, and counts what that costs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PlayWorld {

    /**
     * How many parts of a condition are explained; beyond them only the reason of the whole is told.
     */
    private static final int MAX_EXPLAINED = 100;

    /**
     * How many things of the world are copied for what one term of a condition costs.
     */
    private static final int COPIES_PER_UNIT = 32;

    /**
     * The world the conditions are asked of.
     */
    @NotNull
    private final World world;

    /**
     * How many parts each condition has that was asked, so that a long one is counted once.
     */
    @NotNull
    private final IdentityHashMap<Condition, Integer> sizes = new IdentityHashMap<>();

    /**
     * What is true now.
     */
    @NotNull
    private WorldMoment moment;

    /**
     * Whether nothing happened that may have changed anything.
     */
    private boolean sure = true;

    /**
     * What was done so far, in parts of conditions.
     */
    private long work;

    /**
     * The worlds the person may not read.
     */
    @NotNull
    private final HiddenWorld hidden;

    /**
     * Creates the world at the start of a conversation.
     *
     * @param world  the world the conditions are asked of
     * @param start  what is true at the start
     * @param hidden the worlds the person may not read, whose flags and variables are unknown
     */
    PlayWorld(@NotNull final World world, @NotNull final WorldMoment start, @NotNull final HiddenWorld hidden) {
        this.world = world;
        this.moment = start;
        this.hidden = hidden;
    }

    /**
     * Returns what is true now.
     *
     * @return the moment
     */
    @NotNull
    WorldMoment moment() {
        return this.moment;
    }

    /**
     * Tells whether the world is as {@link #moment()} says.
     *
     * @return {@code false} once something may have changed anything
     */
    boolean isSure() {
        return this.sure;
    }

    /**
     * Notes that something may have changed anything.
     */
    void doubt() {
        this.sure = false;
    }

    /**
     * Returns what was done so far.
     *
     * @return a number that grows with every node, every part of a condition and every change
     */
    long work() {
        return this.work;
    }

    /**
     * Counts something that was done.
     *
     * @param units how much it was
     */
    void count(final long units) {
        this.work += units;
    }

    /**
     * Counts how much there is to copy or compare when the whole moment is.
     */
    void countMoment() {
        this.work += 1 + (this.moment.situation().flags().size() + this.moment.situation().variables().size()
                + this.moment.situation().inputs().size() + this.moment.facts().size()
                + this.moment.unresolved().size()) / COPIES_PER_UNIT;
    }

    /**
     * Asks whether a condition is true now; a flag or variable of a hidden world is unknown.
     *
     * @param condition the condition
     * @return the answer with its reason
     */
    @NotNull
    Explanation ask(@NotNull final Condition condition) {
        this.work += this.sizes.computeIfAbsent(condition, PlayWorld::size);
        final Condition asked = this.hidden.hide(condition);
        final Explanation answer = this.world.evaluate(asked, this.moment, ConditionScope.EMPTY);
        return asked.equals(condition) ? answer : this.hidden.told(answer);
    }

    /**
     * Tells whether the answer to a condition can depend on the world.
     *
     * @param condition the condition
     * @return whether there is a term in it
     */
    static boolean isOpen(@NotNull final Condition condition) {
        final Deque<Condition> open = new ArrayDeque<>(List.of(condition));
        while (!open.isEmpty()) {
            switch (open.pop()) {
                case Condition.All(var parts) -> parts.forEach(open::push);
                case Condition.Any(var parts) -> parts.forEach(open::push);
                case Condition.Not(var part) -> open.push(part);
                case Condition.Term ignored -> {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * Counts the parts of a condition.
     *
     * @param condition the condition
     * @return how many there are, at least one
     */
    private static int size(@NotNull final Condition condition) {
        final Deque<Condition> open = new ArrayDeque<>(List.of(condition));
        int size = 0;
        while (!open.isEmpty()) {
            size++;
            switch (open.pop()) {
                case Condition.All(var parts) -> parts.forEach(open::push);
                case Condition.Any(var parts) -> parts.forEach(open::push);
                case Condition.Not(var part) -> open.push(part);
                case Condition.Term ignored -> {
                    // Nothing inside.
                }
            }
        }
        return size;
    }

    /**
     * Returns the reason of an answer in a size somebody can read.
     *
     * @param condition the condition that was asked
     * @param answer    the answer
     * @return the answer, with its parts unless they are too many; empty for a condition that asks nothing
     */
    @NotNull
    Optional<Explanation> told(@NotNull final Condition condition, @NotNull final Explanation answer) {
        if (condition.equals(Condition.ALWAYS)) {
            return Optional.empty();
        }
        return Optional.of(this.sizes.computeIfAbsent(condition, PlayWorld::size) <= MAX_EXPLAINED ? answer
                : new Explanation(answer.truth(), answer.reason(), answer.term(), List.of()));
    }

    /**
     * Changes the world.
     *
     * @param effects the changes in order
     * @return whether each of them could be worked out
     */
    boolean apply(@NotNull final List<Effect> effects) {
        boolean worked = true;
        for (final Effect effect : effects) {
            this.countMoment();
            effect.as(Effect.FLAG).ifPresent(change -> this.hidden.hides(change.flag()));
            effect.as(Effect.VARIABLE).ifPresent(change -> this.hidden.hides(change.variable()));
            this.moment = this.moment.apply(effect);
            worked &= !this.moment.unresolved().contains(effect)
                    && effect.as(Effect.FACT).filter(fact -> this.moment.fact(fact.fact()).value().isEmpty()).isEmpty();
        }
        return worked;
    }

    /**
     * Tells how the world stands.
     *
     * @return whether it is sure, and what was done
     */
    @NotNull
    @Override
    public String toString() {
        return "PlayWorld[" + (this.sure ? "sure" : "unsure") + ", work " + this.work + "]";
    }
}
