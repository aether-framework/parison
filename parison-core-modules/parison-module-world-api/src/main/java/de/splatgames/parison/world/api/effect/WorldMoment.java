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

package de.splatgames.parison.world.api.effect;

import de.splatgames.parison.world.api.calendar.GameTime;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.situation.Situation;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What is true at one moment of the game: the time, the {@link Situation} and the facts of other modules.
 *
 * <p>{@link #apply(Effect)} returns the moment after a change and {@link #under(WorldOverride)} the same moment with
 * some things set, as a memory or a dream does. Neither changes the moment it is called on, nor throws for what
 * it cannot work out: such a fact is {@linkplain #fact(FactKey) not known}, and such a change is listed in
 * {@link #unresolved()}.
 *
 * <p>Get one from {@link de.splatgames.parison.world.api.World#moment(GameTime)}, whose situation names every declared
 * flag and variable. Two moments are equal if the same is true in both. Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorldMoment {

    /**
     * The time.
     */
    @NotNull
    private final GameTime time;

    /**
     * The situation; a variable whose value cannot be known is not in it.
     */
    @NotNull
    private final Situation situation;

    /**
     * What is known about every fact a change or an override named.
     */
    @NotNull
    @Unmodifiable
    private final Map<FactKey, FactValue> facts;

    /**
     * The changes whose outcome is not known.
     */
    @NotNull
    @Unmodifiable
    private final Set<Effect> unresolved;

    /**
     * Creates a moment.
     *
     * @param time       the time
     * @param situation  the situation at that time
     * @param facts      what is known about facts, which the moment owns from here on
     * @param unresolved the changes whose outcome is not known, which the moment owns from here on
     */
    private WorldMoment(@NotNull final GameTime time, @NotNull final Situation situation,
                        @NotNull final Map<FactKey, FactValue> facts, @NotNull final Set<Effect> unresolved) {
        this.time = time;
        this.situation = situation;
        this.facts = Collections.unmodifiableMap(facts);
        this.unresolved = Collections.unmodifiableSet(unresolved);
    }

    /**
     * Creates a moment in which no fact is known.
     *
     * @param time      the time
     * @param situation the situation at that time
     * @return the moment
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the two name another time of the day
     */
    @NotNull
    @Contract("_, _ -> new")
    public static WorldMoment of(@NotNull final GameTime time, @NotNull final Situation situation) {
        if (Objects.requireNonNull(time, "time").minute()
                != Objects.requireNonNull(situation, "situation").minute()) {
            throw new IllegalArgumentException("The situation is at minute " + situation.minute() + ", the time at "
                    + time.minute());
        }
        return new WorldMoment(time, situation, new LinkedHashMap<>(), new LinkedHashSet<>());
    }

    /**
     * Returns the time.
     *
     * @return the game day and the minute
     */
    @NotNull
    public GameTime time() {
        return this.time;
    }

    /**
     * Returns the situation, as conditions ask it.
     *
     * @return the situation; a variable that a change left unknown is not in it
     */
    @NotNull
    public Situation situation() {
        return this.situation;
    }

    /**
     * Returns what is known about a fact.
     *
     * @param key the fact
     * @return what is known; never an error, since a moment may not know any fact
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public FactValue fact(@NotNull final FactKey key) {
        final FactValue known = this.facts.get(Objects.requireNonNull(key, "key"));
        return known == null ? FactValue.notKnown(key) : known;
    }

    /**
     * Returns every fact a change or an override named, also one whose value is still not known.
     *
     * @return what is known by fact, in the order they were named
     */
    @NotNull
    @Unmodifiable
    public Map<FactKey, FactValue> facts() {
        return this.facts;
    }

    /**
     * Returns the changes whose outcome this moment does not know, so that it can be said.
     *
     * <p>These are changes of a kind this version does not know, and amounts added to a variable whose value is not
     * known or has another type. Setting the variable settles the latter.
     *
     * @return the changes, each once; empty if everything is known
     */
    @NotNull
    @Unmodifiable
    public Set<Effect> unresolved() {
        return this.unresolved;
    }

    /**
     * Tells whether no change left a variable unknown.
     *
     * @param variable the variable's stable id
     * @return {@code false} if {@link #unresolved()} names the variable
     * @throws NullPointerException if {@code variable} is {@code null}
     */
    public boolean isResolved(@NotNull final String variable) {
        Objects.requireNonNull(variable, "variable");
        return this.unresolved.stream().noneMatch(effect -> adds(effect, variable));
    }

    /**
     * Tells whether a change is about a variable.
     *
     * @param effect the change
     * @param id     the variable's stable id
     * @return {@code true} if it changes that variable
     */
    private static boolean adds(@NotNull final Effect effect, @NotNull final String id) {
        return effect.as(Effect.VARIABLE).filter(change -> change.variable().variable().equals(id)).isPresent();
    }

    /**
     * Returns the moment after a change.
     *
     * @param effect the change
     * @return the moment after it; what it does not name stays as it is
     * @throws NullPointerException if {@code effect} is {@code null}
     */
    @NotNull
    public WorldMoment apply(@NotNull final Effect effect) {
        final Draft draft = new Draft(this);
        if (!Objects.requireNonNull(effect, "effect").isKnown()) {
            draft.unresolved.add(effect);
        }
        effect.as(Effect.FLAG).ifPresent(flag -> draft.flags.put(flag.flag().flag(), flag.value()));
        effect.as(Effect.INPUT).ifPresent(input -> draft.inputs.put(input.input(), input.value()));
        effect.as(Effect.TIME).ifPresent(time -> draft.minute = time.minute());
        effect.as(Effect.FACT).ifPresent(fact -> draft.facts.put(fact.fact(), fact.change() == Effect.Change.SET
                ? FactValue.of(fact.value()) : this.fact(fact.fact()).plus(fact.fact(), fact.value())));
        effect.as(Effect.VARIABLE).ifPresent(variable -> {
            final String id = variable.variable().variable();
            final Optional<VariableValue> value = variable.change() == Effect.Change.SET
                    ? Optional.of(variable.value())
                    : Optional.ofNullable(this.situation.variables().get(id))
                            .flatMap(now -> FactValue.sum(now, variable.value()));
            if (value.isPresent()) {
                draft.variable(id, value.get());
            } else {
                draft.variables.remove(id);
                draft.unresolved.add(effect);
            }
        });
        return draft.build();
    }

    /**
     * Returns this moment with some things set, and all else as it is.
     *
     * @param override what is set
     * @return the moment under the override
     * @throws NullPointerException if {@code override} is {@code null}
     */
    @NotNull
    public WorldMoment under(@NotNull final WorldOverride override) {
        Objects.requireNonNull(override, "override");
        final Draft draft = new Draft(this);
        draft.minute = override.minute().orElse(draft.minute);
        draft.weekday = override.weekday().orElse(draft.weekday);
        draft.period = override.period().or(this.situation::period);
        draft.dayOfPeriod = override.dayOfPeriod().orElse(draft.dayOfPeriod);
        override.flags().forEach((flag, value) -> draft.flags.put(flag.flag(), value));
        draft.inputs.putAll(override.inputs());
        override.variables().forEach((variable, value) -> draft.variable(variable.variable(), value));
        override.facts().forEach((key, value) -> draft.facts.put(key, FactValue.of(value)));
        return draft.build();
    }

    /**
     * Compares by what is true.
     *
     * @param other the other object
     * @return {@code true} if the same is true, and the same is not known, in both
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final WorldMoment that && this.time.equals(that.time)
                && this.situation.equals(that.situation) && this.facts.equals(that.facts)
                && this.unresolved.equals(that.unresolved);
    }

    /**
     * Returns the hash code of what is true.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.time, this.situation, this.facts, this.unresolved);
    }

    /**
     * Returns the moment for messages.
     *
     * @return the time, the situation, the facts and what is not known
     */
    @NotNull
    @Override
    public String toString() {
        return "WorldMoment[" + this.time + ", " + this.situation + ", facts=" + this.facts + ", unresolved="
                + this.unresolved + "]";
    }

    /**
     * The next moment while it is worked out.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Draft {

        /**
         * The game day, which no change moves.
         */
        private final long day;

        /**
         * The minute.
         */
        private int minute;

        /**
         * The key of the weekday.
         */
        @NotNull
        private String weekday;

        /**
         * The key of the period.
         */
        @NotNull
        private Optional<String> period;

        /**
         * The day of the period.
         */
        private int dayOfPeriod;

        /**
         * The flags by id.
         */
        @NotNull
        private final Map<String, Boolean> flags;

        /**
         * The variables by id.
         */
        @NotNull
        private final Map<String, VariableValue> variables;

        /**
         * The inputs by id.
         */
        @NotNull
        private final Map<String, String> inputs;

        /**
         * The facts.
         */
        @NotNull
        private final Map<FactKey, FactValue> facts;

        /**
         * The changes whose outcome is not known.
         */
        @NotNull
        private final Set<Effect> unresolved;

        /**
         * Starts from a moment.
         *
         * @param moment the moment, of which everything is copied
         */
        private Draft(@NotNull final WorldMoment moment) {
            final Situation now = moment.situation;
            this.day = moment.time.day();
            this.minute = now.minute();
            this.weekday = now.weekday();
            this.period = now.period();
            this.dayOfPeriod = now.dayOfPeriod();
            this.flags = new LinkedHashMap<>(now.flags());
            this.variables = new LinkedHashMap<>(now.variables());
            this.inputs = new LinkedHashMap<>(now.inputs());
            this.facts = new LinkedHashMap<>(moment.facts);
            this.unresolved = new LinkedHashSet<>(moment.unresolved);
        }

        /**
         * Gives a variable a value, which settles every change that left it unknown.
         *
         * @param id    the variable's stable id
         * @param value the value
         */
        private void variable(@NotNull final String id, @NotNull final VariableValue value) {
            this.variables.put(id, value);
            this.unresolved.removeIf(effect -> adds(effect, id));
        }

        /**
         * Returns the moment.
         *
         * @return the moment
         */
        @NotNull
        private WorldMoment build() {
            return new WorldMoment(new GameTime(this.day, this.minute), new Situation(this.minute, this.weekday,
                    this.period, this.dayOfPeriod, this.flags, this.variables, this.inputs), this.facts,
                    this.unresolved);
        }
    }
}
