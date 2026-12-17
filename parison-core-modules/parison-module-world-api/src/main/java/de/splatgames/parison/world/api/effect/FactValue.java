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

import de.splatgames.parison.world.api.condition.Truth;
import de.splatgames.parison.world.api.declaration.VariableValue;
import de.splatgames.parison.world.api.declaration.VariableValue.DecimalValue;
import de.splatgames.parison.world.api.declaration.VariableValue.IntegerValue;
import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * What is known about a fact: its value, or only that a count is at least some number, or nothing.
 *
 * <p>{@link #is(VariableValue)} and {@link #atLeast(long)} answer with a {@link Truth}, so "not known" never turns
 * into "no".
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FactValue {

    /**
     * What is known of a fact without a value that is no count: nothing.
     */
    @NotNull
    private static final FactValue NOTHING = new FactValue(null, null);

    /**
     * The value, or {@code null} if it is not known.
     */
    @Nullable
    private final VariableValue value;

    /**
     * What a count without a known value is at least, or {@code null} for everything else.
     */
    @Nullable
    private final Long floor;

    /**
     * Creates what is known.
     *
     * @param value the value, or {@code null}
     * @param floor what a count is at least, or {@code null}
     */
    private FactValue(@Nullable final VariableValue value, @Nullable final Long floor) {
        this.value = value;
        this.floor = floor;
    }

    /**
     * Returns a known value.
     *
     * @param value the value
     * @return what is known
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static FactValue of(@NotNull final VariableValue value) {
        return new FactValue(Objects.requireNonNull(value, "value"), null);
    }

    /**
     * Returns what is known about a fact nobody told a value of: nothing, or for a count that it is not below zero.
     *
     * @param key the fact
     * @return what is known
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @NotNull
    public static FactValue notKnown(@NotNull final FactKey key) {
        return Objects.requireNonNull(key, "key").counted() ? new FactValue(null, 0L) : NOTHING;
    }

    /**
     * Returns the value.
     *
     * @return the value, or empty if it is not known
     */
    @NotNull
    public Optional<VariableValue> value() {
        return Optional.ofNullable(this.value);
    }

    /**
     * Returns the number the fact is never below, for showing "at least 2".
     *
     * @return the whole number itself if it is known, what a count is at least, or empty
     */
    @NotNull
    public OptionalLong minimum() {
        if (this.value instanceof IntegerValue(final long number)) {
            return OptionalLong.of(number);
        }
        return this.floor == null ? OptionalLong.empty() : OptionalLong.of(this.floor);
    }

    /**
     * Tells whether the fact has a value. Numbers compare by size, so 3 is 3.0; a text is never a number.
     *
     * @param expected the value to compare to
     * @return whether it has the value; unknown if that is not known
     * @throws NullPointerException if {@code expected} is {@code null}
     */
    @NotNull
    public Truth is(@NotNull final VariableValue expected) {
        final Optional<BigDecimal> number = number(Objects.requireNonNull(expected, "expected"));
        if (this.value != null) {
            final Optional<BigDecimal> own = number(this.value);
            return Truth.of((own.isPresent() && number.isPresent()) ? own.get().compareTo(number.get()) == 0
                    : this.value.equals(expected));
        }
        final boolean below = this.floor != null && number.isPresent()
                && number.get().compareTo(BigDecimal.valueOf(this.floor)) < 0;
        return below ? Truth.FALSE : Truth.UNKNOWN;
    }

    /**
     * Tells whether the fact is a number of at least some size.
     *
     * @param number the size
     * @return whether it is; unknown if that is not known, and for a text, which has no size
     */
    @NotNull
    public Truth atLeast(final long number) {
        if (this.value != null) {
            return number(this.value).map(own -> Truth.of(own.compareTo(BigDecimal.valueOf(number)) >= 0))
                    .orElse(Truth.UNKNOWN);
        }
        return this.floor != null && this.floor >= number ? Truth.TRUE : Truth.UNKNOWN;
    }

    /**
     * Returns what is known after an amount was added.
     *
     * @param key    the fact this is known about
     * @param amount the amount, which may be negative
     * @return what is known then; a count stops at zero, and a sum that does not exist is not known
     */
    @NotNull
    FactValue plus(@NotNull final FactKey key, @NotNull final VariableValue amount) {
        if (this.value != null) {
            final Optional<VariableValue> sum = sum(this.value, amount);
            if (sum.isPresent()) {
                return of(key.counted() && sum.get() instanceof IntegerValue(final long number) && number < 0
                        ? new IntegerValue(0) : sum.get());
            }
        }
        final OptionalLong least = this.minimum();
        if (!key.counted() || least.isEmpty() || !(amount instanceof IntegerValue(final long added))) {
            return notKnown(key);
        }
        // A sum too large to be held is still at least the largest number, so the bound stops there.
        final long bound = least.getAsLong();
        final long raised = bound > Long.MAX_VALUE - Math.max(0, added) ? Long.MAX_VALUE : bound + added;
        return new FactValue(null, Math.max(0, raised));
    }

    /**
     * Adds two values of one type.
     *
     * @param left  the one
     * @param right the other
     * @return the sum, or empty for texts, for two types and for a sum that does not fit
     */
    @NotNull
    static Optional<VariableValue> sum(@NotNull final VariableValue left, @NotNull final VariableValue right) {
        if (left instanceof IntegerValue(final long one) && right instanceof IntegerValue(final long two)) {
            final long sum = one + two;
            return ((one ^ sum) & (two ^ sum)) < 0 ? Optional.empty() : Optional.of(new IntegerValue(sum));
        }
        if (left instanceof DecimalValue(final double one) && right instanceof DecimalValue(final double two)) {
            return Double.isFinite(one + two) ? Optional.of(new DecimalValue(one + two)) : Optional.empty();
        }
        return Optional.empty();
    }

    /**
     * Returns a value as an exact number.
     *
     * @param value the value
     * @return the number, or empty for a text
     */
    @NotNull
    private static Optional<BigDecimal> number(@NotNull final VariableValue value) {
        return switch (value) {
            case IntegerValue(final long number) -> Optional.of(BigDecimal.valueOf(number));
            case DecimalValue(final double number) -> Optional.of(new BigDecimal(number));
            case VariableValue.TextValue ignored -> Optional.empty();
        };
    }

    /**
     * Compares by what is known.
     *
     * @param other the other object
     * @return {@code true} if both know the same
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final FactValue that && Objects.equals(this.value, that.value)
                && Objects.equals(this.floor, that.floor);
    }

    /**
     * Returns the hash code of what is known.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hash(this.value, this.floor);
    }

    /**
     * Returns what is known, for messages.
     *
     * @return the value, {@code at least <n>} or {@code not known}
     */
    @NotNull
    @Override
    public String toString() {
        if (this.value != null) {
            return this.value.toString();
        }
        return this.floor == null ? "not known" : "at least " + this.floor;
    }
}
