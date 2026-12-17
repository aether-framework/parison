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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.world.api.calendar.CalendarKeys;
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.condition.Condition;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * What is different for a while: in a memory it is spring, seven in the evening, and the mill has not burned yet.
 *
 * <p>An override sets only what it names; see {@link WorldMoment#under(WorldOverride)}. The calendar is not asked, so
 * whoever sets the period sets a weekday that fits, if it matters.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorldOverride {

    /**
     * The override that sets nothing.
     */
    @NotNull
    public static final WorldOverride EMPTY = builder().build();

    /**
     * The codec, which writes only what is set: {@code {"minute": 1140, "period": "spring", "flags": [{"flag":
     * {"world": {"document": ...}, "flag": ...}, "value": false}], "variables": [{"variable": {"world": ...,
     * "variable": ...}, "value": {"integer": 3}}]}}. Every flag and every variable is a reference, so what uses it is
     * found. Fields this version does not know are kept, and a list that sets one thing twice is refused.
     */
    @NotNull
    public static final Codec<WorldOverride> CODEC = new JsonCodec<>("override", EffectJson::write,
            EffectJson::readOverride);

    /**
     * The minute of the game day, from 0 to 2879, or {@code null} to leave it.
     */
    @Nullable
    private final Integer minute;

    /**
     * The key of the weekday, or {@code null} to leave it.
     */
    @Nullable
    private final String weekday;

    /**
     * The key of the period of the year, or {@code null} to leave it.
     */
    @Nullable
    private final String period;

    /**
     * The day of the period, from 1, or {@code null} to leave it.
     */
    @Nullable
    private final Integer dayOfPeriod;

    /**
     * The flags that are set.
     */
    @NotNull
    @Unmodifiable
    private final Map<FlagRef, Boolean> flags;

    /**
     * The variables that are set.
     */
    @NotNull
    @Unmodifiable
    private final Map<VariableRef, VariableValue> variables;

    /**
     * The inputs by {@code <module id>/<name>}.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, String> inputs;

    /**
     * The facts.
     */
    @NotNull
    @Unmodifiable
    private final Map<FactKey, VariableValue> facts;

    /**
     * The fields this version does not know.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, JsonNode> unknown;

    /**
     * Creates an override.
     *
     * @param builder what it sets
     */
    private WorldOverride(@NotNull final Builder builder) {
        this.minute = builder.minute;
        this.weekday = builder.weekday;
        this.period = builder.period;
        this.dayOfPeriod = builder.dayOfPeriod;
        this.flags = Collections.unmodifiableMap(new LinkedHashMap<>(builder.flags));
        this.variables = Collections.unmodifiableMap(new LinkedHashMap<>(builder.variables));
        this.inputs = Collections.unmodifiableMap(new LinkedHashMap<>(builder.inputs));
        this.facts = Collections.unmodifiableMap(new LinkedHashMap<>(builder.facts));
        this.unknown = Collections.unmodifiableMap(new LinkedHashMap<>(builder.unknown));
    }

    /**
     * Starts an override that sets nothing yet.
     *
     * @return a new builder
     */
    @NotNull
    @Contract("-> new")
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Starts an override from this one.
     *
     * @return a new builder that sets what this override sets
     */
    @NotNull
    @Contract("-> new")
    public Builder toBuilder() {
        final Builder builder = new Builder();
        builder.minute = this.minute;
        builder.weekday = this.weekday;
        builder.period = this.period;
        builder.dayOfPeriod = this.dayOfPeriod;
        builder.flags.putAll(this.flags);
        builder.variables.putAll(this.variables);
        builder.inputs.putAll(this.inputs);
        builder.facts.putAll(this.facts);
        builder.unknown.putAll(this.unknown);
        return builder;
    }

    /**
     * Returns the minute of the game day, from 0 to 2879.
     *
     * @return the minute of the game day, from 0 to 2879, or empty to leave it
     */
    @NotNull
    public OptionalInt minute() {
        return this.minute == null ? OptionalInt.empty() : OptionalInt.of(this.minute);
    }

    /**
     * Returns the key of the weekday.
     *
     * @return the key of the weekday, or empty to leave it
     */
    @NotNull
    public Optional<String> weekday() {
        return Optional.ofNullable(this.weekday);
    }

    /**
     * Returns the key of the period of the year.
     *
     * @return the key of the period of the year, or empty to leave it
     */
    @NotNull
    public Optional<String> period() {
        return Optional.ofNullable(this.period);
    }

    /**
     * Returns the day of the period, from 1.
     *
     * @return the day of the period, from 1, or empty to leave it
     */
    @NotNull
    public OptionalInt dayOfPeriod() {
        return this.dayOfPeriod == null ? OptionalInt.empty() : OptionalInt.of(this.dayOfPeriod);
    }

    /**
     * Returns the flags that are set.
     *
     * @return the value of every flag that is set, in stored order; empty to leave all
     */
    @NotNull
    @Unmodifiable
    public Map<FlagRef, Boolean> flags() {
        return this.flags;
    }

    /**
     * Returns the variables that are set.
     *
     * @return the value of every variable that is set, in stored order; empty to leave all
     */
    @NotNull
    @Unmodifiable
    public Map<VariableRef, VariableValue> variables() {
        return this.variables;
    }

    /**
     * Returns the inputs by {@code <module id>/<name>}.
     *
     * @return the inputs by {@code <module id>/<name>}; empty to leave all
     */
    @NotNull
    @Unmodifiable
    public Map<String, String> inputs() {
        return this.inputs;
    }

    /**
     * Returns the facts.
     *
     * @return the facts; empty to leave all
     */
    @NotNull
    @Unmodifiable
    public Map<FactKey, VariableValue> facts() {
        return this.facts;
    }

    /**
     * Returns the fields this version does not know.
     *
     * @return the fields this version does not know; empty if there are none
     */
    @NotNull
    @Unmodifiable
    Map<String, JsonNode> unknown() {
        return this.unknown;
    }

    /**
     * Compares by what is set.
     *
     * @param other the other object
     * @return {@code true} if both set the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final WorldOverride that && Objects.equals(this.minute, that.minute)
                && Objects.equals(this.weekday, that.weekday)
                && Objects.equals(this.period, that.period)
                && Objects.equals(this.dayOfPeriod, that.dayOfPeriod)
                && Objects.equals(this.flags, that.flags)
                && Objects.equals(this.variables, that.variables)
                && Objects.equals(this.inputs, that.inputs)
                && Objects.equals(this.facts, that.facts)
                && Objects.equals(this.unknown, that.unknown);
    }

    /**
     * Returns the hash code of what is set.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.minute, this.weekday, this.period, this.dayOfPeriod, this.flags, this.variables,
                this.inputs, this.facts, this.unknown);
    }

    /**
     * Returns what is set, for messages.
     *
     * @return the stored form
     */
    @NotNull
    @Override
    public String toString() {
        return "WorldOverride" + EffectJson.write(this);
    }

    /**
     * Collects what an override sets. Not thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * The minute of the game day, from 0 to 2879, or {@code null} to leave it.
         */
        @Nullable
        private Integer minute;

        /**
         * The key of the weekday, or {@code null} to leave it.
         */
        @Nullable
        private String weekday;

        /**
         * The key of the period of the year, or {@code null} to leave it.
         */
        @Nullable
        private String period;

        /**
         * The day of the period, from 1, or {@code null} to leave it.
         */
        @Nullable
        private Integer dayOfPeriod;

        /**
         * The flags that are set.
         */
        @NotNull
        private final Map<FlagRef, Boolean> flags = new LinkedHashMap<>();

        /**
         * The variables that are set.
         */
        @NotNull
        private final Map<VariableRef, VariableValue> variables = new LinkedHashMap<>();

        /**
         * The inputs by {@code <module id>/<name>}.
         */
        @NotNull
        private final Map<String, String> inputs = new LinkedHashMap<>();

        /**
         * The facts.
         */
        @NotNull
        private final Map<FactKey, VariableValue> facts = new LinkedHashMap<>();

        /**
         * The fields this version does not know.
         */
        @NotNull
        private final Map<String, JsonNode> unknown = new LinkedHashMap<>();

        /**
         * Creates a builder that sets nothing.
         */
        private Builder() {
            // Everything starts unset.
        }

        /**
         * Sets the time of the game day.
         *
         * @param minute the minute of the game day, from 0 to 2879
         * @return this builder
         * @throws IllegalArgumentException if the minute is out of range
         */
        @NotNull
        public Builder minute(final int minute) {
            if (minute < 0 || minute >= 2 * DayWindow.MINUTES_PER_DAY) {
                throw new IllegalArgumentException("A time of a game day is from 0 to 2879 minutes, not " + minute);
            }
            this.minute = minute;
            return this;
        }

        /**
         * Sets the weekday.
         *
         * @param weekday the key of the weekday
         * @return this builder
         * @throws NullPointerException      if {@code weekday} is {@code null}
         * @throws IllegalArgumentException if it is no key
         */
        @NotNull
        public Builder weekday(@NotNull final String weekday) {
            this.weekday = key(weekday, "weekday");
            return this;
        }

        /**
         * Sets the period.
         *
         * @param period the key of the period of the year
         * @return this builder
         * @throws NullPointerException      if {@code period} is {@code null}
         * @throws IllegalArgumentException if it is no key
         */
        @NotNull
        public Builder period(@NotNull final String period) {
            this.period = key(period, "period");
            return this;
        }

        /**
         * Sets the day of the period.
         *
         * @param day the day of the period, from 1
         * @return this builder
         * @throws IllegalArgumentException if the day is below 1
         */
        @NotNull
        public Builder dayOfPeriod(final int day) {
            if (day < 1) {
                throw new IllegalArgumentException("The day of a period counts from 1, not " + day);
            }
            this.dayOfPeriod = day;
            return this;
        }

        /**
         * Sets a flag.
         *
         * @param flag  the flag
         * @param value its value
         * @return this builder
         * @throws NullPointerException if {@code flag} is {@code null}
         */
        @NotNull
        public Builder flag(@NotNull final FlagRef flag, final boolean value) {
            this.flags.put(Objects.requireNonNull(flag, "flag"), value);
            return this;
        }

        /**
         * Sets a variable.
         *
         * @param variable the variable
         * @param value    its value
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        public Builder variable(@NotNull final VariableRef variable, @NotNull final VariableValue value) {
            this.variables.put(Objects.requireNonNull(variable, "variable"),
                    Objects.requireNonNull(value, "value"));
            return this;
        }

        /**
         * Sets an input of the situation.
         *
         * @param input the input, as {@code <module id>/<name>}
         * @param value its value
         * @return this builder
         * @throws NullPointerException      if an argument is {@code null}
         * @throws IllegalArgumentException if the input has another form
         */
        @NotNull
        public Builder input(@NotNull final String input, @NotNull final String value) {
            if (!Condition.Term.isValidId(input)) {
                throw new IllegalArgumentException("An input is <module id>/<name>, unlike \"" + input + "\"");
            }
            this.inputs.put(input, Objects.requireNonNull(value, "value"));
            return this;
        }

        /**
         * Sets a fact.
         *
         * @param key   the fact
         * @param value its value
         * @return this builder
         * @throws NullPointerException      if an argument is {@code null}
         * @throws IllegalArgumentException if the fact is a count and the value is no whole number from zero
         */
        @NotNull
        public Builder fact(@NotNull final FactKey key, @NotNull final VariableValue value) {
            this.facts.put(key, key.checked(value));
            return this;
        }

        /**
         * Keeps fields this version does not know.
         *
         * @param fields the fields
         * @return this builder
         */
        @NotNull
        Builder unknown(@NotNull final Map<String, JsonNode> fields) {
            this.unknown.putAll(fields);
            return this;
        }

        /**
         * Builds the override.
         *
         * @return the override
         */
        @NotNull
        @Contract("-> new")
        public WorldOverride build() {
            return new WorldOverride(this);
        }

        /**
         * Refuses a text that is no calendar key.
         *
         * @param key  the text
         * @param what what it names, for the message
         * @return the key
         * @throws IllegalArgumentException if it is no key
         */
        @NotNull
        private static String key(@NotNull final String key, @NotNull final String what) {
            if (!CalendarKeys.isValid(Objects.requireNonNull(key, what))) {
                throw new IllegalArgumentException("Not a " + what + " key: \"" + key + "\"");
            }
            return key;
        }
    }
}
