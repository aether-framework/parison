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
import de.splatgames.parison.world.api.calendar.DayWindow;
import de.splatgames.parison.world.api.declaration.FlagRef;
import de.splatgames.parison.world.api.declaration.VariableRef;
import de.splatgames.parison.world.api.declaration.VariableValue;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * One change of the game, such as "the flag <em>danced</em> is on" or "the player gets two carrots".
 *
 * <p>The world's own flags, variables, inputs and clock have kinds of their own; {@link #FACT} is the open one, for
 * what only another module knows. A module names its facts once, changes them and asks about them:
 *
 * {@snippet lang=java id=factOfAModule :
 * @NotNull
 * public static FactKey held(@NotNull final String item) {
 *     return FactKey.count("acme.shops:item", item);
 * }
 *
 * @NotNull
 * public static Effect give(@NotNull final String item, final int count) {
 *     return Effect.fact(held(item), Effect.Change.ADD, new VariableValue.IntegerValue(count));
 * }
 *
 * @NotNull
 * public static Truth has(@NotNull final WorldMoment moment, @NotNull final String item) {
 *     return moment.fact(held(item)).atLeast(1);
 * }
 * }
 *
 * <p>A change is asked for its kind with {@link #as(Kind)}. Later versions may add kinds, so a reader always handles
 * a change it asked for nothing of: {@link #isKnown()} is {@code false} for a kind this version does not know. Such a
 * change, and every field this version does not know, is kept and written back as it was read.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Effect {

    /**
     * A flag is switched.
     */
    @NotNull
    public static final Kind<FlagChange> FLAG = new Kind<>("flag", FlagChange.class);

    /**
     * A variable is set or added to.
     */
    @NotNull
    public static final Kind<VariableChange> VARIABLE = new Kind<>("variable", VariableChange.class);

    /**
     * An input of the situation is set.
     */
    @NotNull
    public static final Kind<InputChange> INPUT = new Kind<>("input", InputChange.class);

    /**
     * The clock shows another time of the day.
     */
    @NotNull
    public static final Kind<TimeChange> TIME = new Kind<>("time", TimeChange.class);

    /**
     * A fact of another module is set or added to.
     */
    @NotNull
    public static final Kind<FactChange> FACT = new Kind<>("fact", FactChange.class);

    /**
     * The codec, which writes the kind's name as {@code set} beside what changes:
     * {@code {"set": "flag", "flag": {...}, "value": true}}. Flags and variables count as references of the document
     * that holds the change.
     */
    @NotNull
    public static final Codec<Effect> CODEC = new JsonCodec<>("change", EffectJson::write, EffectJson::read);

    /**
     * The JSON Schema of the form {@link #CODEC} reads, for tools that send changes as JSON.
     */
    @NotNull
    public static final JsonNode SCHEMA = EffectJson.schema();

    /**
     * The name of the kind.
     */
    @NotNull
    private final String name;

    /**
     * What changes, or {@code null} for a kind this version does not know.
     */
    @Nullable
    private final Object change;

    /**
     * The fields this version does not know.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, JsonNode> unknown;

    /**
     * Creates a change.
     *
     * @param name    the name of the kind
     * @param change  what changes, or {@code null} for a kind this version does not know
     * @param unknown the fields this version does not know, which the change owns from here on
     */
    Effect(@NotNull final String name, @Nullable final Object change, @NotNull final Map<String, JsonNode> unknown) {
        this.name = name;
        this.change = change;
        this.unknown = new LinkedHashMap<>(unknown);
    }

    /**
     * Switches a flag.
     *
     * @param flag  the flag
     * @param value the value it gets
     * @return the change
     * @throws NullPointerException if {@code flag} is {@code null}
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Effect flag(@NotNull final FlagRef flag, final boolean value) {
        return new Effect(FLAG.name, new FlagChange(flag, value), Map.of());
    }

    /**
     * Sets a variable, or adds to it.
     *
     * @param variable the variable
     * @param change   whether the value is set or added
     * @param value    the value, or the amount to add, of the variable's type
     * @return the change
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if a text is added
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Effect variable(@NotNull final VariableRef variable, @NotNull final Change change,
                                  @NotNull final VariableValue value) {
        return new Effect(VARIABLE.name, new VariableChange(variable, change, value), Map.of());
    }

    /**
     * Sets an input of the situation, such as the weather.
     *
     * @param input the input, as {@code <module id>/<name>}
     * @param value the value it gets
     * @return the change
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the input has another form
     */
    @NotNull
    @Contract("_, _ -> new")
    public static Effect input(@NotNull final String input, @NotNull final String value) {
        return new Effect(INPUT.name, new InputChange(input, value), Map.of());
    }

    /**
     * Moves the clock to another time of the same game day.
     *
     * @param minute the minute after midnight of the day the game day starts on, from 0 to 2879: a day that runs past
     *               midnight goes on counting, so half past one at night is 1530
     * @return the change
     * @throws IllegalArgumentException if the minute is out of range
     * @see DayWindow
     */
    @NotNull
    @Contract("_ -> new")
    public static Effect time(final int minute) {
        return new Effect(TIME.name, new TimeChange(minute), Map.of());
    }

    /**
     * Sets a fact of a module, or adds to it.
     *
     * @param key    the fact
     * @param change whether the value is set or added
     * @param value  the value, or the amount to add, which may be negative
     * @return the change
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if a text is added, or a count gets a value it can never have
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Effect fact(@NotNull final FactKey key, @NotNull final Change change,
                              @NotNull final VariableValue value) {
        return new Effect(FACT.name, new FactChange(key, change, value), Map.of());
    }

    /**
     * Returns what changes, if the change is of a kind.
     *
     * @param <V>  what the kind holds
     * @param kind the kind
     * @return what changes, or empty for a change of another kind
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    public <V> Optional<V> as(@NotNull final Kind<V> kind) {
        return Objects.requireNonNull(kind, "kind").type.isInstance(this.change)
                ? Optional.of(kind.type.cast(this.change)) : Optional.empty();
    }

    /**
     * Returns the name of the kind, also of one this version does not know.
     *
     * @return the name, such as {@code flag}
     */
    @NotNull
    public String name() {
        return this.name;
    }

    /**
     * Tells whether this version knows the kind of the change.
     *
     * @return {@code false} for a change that is only kept, so that whoever applies it says so
     */
    public boolean isKnown() {
        return this.change != null;
    }

    /**
     * Returns the names of the fields this version does not know and only keeps.
     *
     * @return the names, in stored order; empty for a change this version understands entirely
     */
    @NotNull
    @Unmodifiable
    public Set<String> unknownFields() {
        return Set.copyOf(this.unknown.keySet());
    }

    /**
     * Returns the fields this version does not know, for writing them back.
     *
     * @return the fields, which must not be changed
     */
    @NotNull
    @Unmodifiable
    Map<String, JsonNode> unknown() {
        return this.unknown;
    }

    /**
     * Compares by kind, by what changes and by the fields this version does not know.
     *
     * @param other the other object
     * @return {@code true} if both are the same change
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final Effect that && this.name.equals(that.name)
                && Objects.equals(this.change, that.change) && this.unknown.equals(that.unknown);
    }

    /**
     * Returns the hash code of the change.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.name, this.change, this.unknown);
    }

    /**
     * Returns the change for messages.
     *
     * @return the kind and what changes
     */
    @NotNull
    @Override
    public String toString() {
        return this.name + (this.change == null ? " (not known)" : " " + this.change);
    }

    /**
     * How a value changes.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Change {

        /**
         * The value is set, whatever it was.
         */
        SET,

        /**
         * An amount is added to the value there is; a negative one is taken away.
         */
        ADD;

        /**
         * Refuses a value that cannot be changed this way.
         *
         * @param value the value
         * @return the value
         * @throws NullPointerException     if {@code value} is {@code null}
         * @throws IllegalArgumentException if a text is added
         */
        @NotNull
        VariableValue checked(@NotNull final VariableValue value) {
            if (Objects.requireNonNull(value, "value") instanceof VariableValue.TextValue && this == ADD) {
                throw new IllegalArgumentException("Only numbers are added, not the text " + value);
            }
            return value;
        }
    }

    /**
     * A kind of change, to ask a change for with {@link Effect#as(Kind)}.
     *
     * @param <V> what a change of the kind holds
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Kind<V> {

        /**
         * The name in stored changes.
         */
        @NotNull
        private final String name;

        /**
         * What a change of the kind holds.
         */
        @NotNull
        private final Class<V> type;

        /**
         * Creates a kind.
         *
         * @param name the name in stored changes
         * @param type what a change of the kind holds
         */
        private Kind(@NotNull final String name, @NotNull final Class<V> type) {
            this.name = name;
            this.type = type;
        }

        /**
         * Returns the name in stored changes.
         *
         * @return the name, such as {@code flag}
         */
        @NotNull
        public String name() {
            return this.name;
        }

        /**
         * Returns the name, for messages.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String toString() {
            return this.name;
        }
    }
}
