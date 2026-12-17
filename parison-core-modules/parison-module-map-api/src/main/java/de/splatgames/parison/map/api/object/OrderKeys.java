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

package de.splatgames.parison.map.api.object;

import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;

/**
 * Keys that order the objects of a layer, compared as text: fractional indexes, so an object can be put between two
 * others without renumbering any.
 *
 * <p>A key is a non-empty text of the digits {@code 0-9}, {@code A-Z} and {@code a-z}, which compare in that order as
 * plain text does. {@link #at(int)} gives the keys of a read file, five digits each: {@code at(0)} is {@code 00000},
 * {@code at(1)} is {@code 00001}. {@link #between(String, String)} gives a key for a new place: between those two it
 * is {@code 00000V}, and {@code between("00001", "")} is a key after both.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see MapObject#order()
 */
public final class OrderKeys {

    /**
     * The digits, in the order they compare.
     */
    @NotNull
    private static final String DIGITS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz";

    /**
     * The number of digits of a key {@link #at(int)} returns.
     */
    private static final int WIDTH = 5;

    /**
     * The most keys {@link #at(int)} gives: 62 to the fifth.
     */
    public static final int MAX_INDEX = 916_132_831;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private OrderKeys() {
    }

    /**
     * Returns the key of a position counted from 0, five digits wide, so that the keys of consecutive positions
     * compare in their order.
     *
     * @param index the position
     * @return the key
     * @throws IllegalArgumentException if the index is negative or above {@link #MAX_INDEX}
     */
    @NotNull
    @Contract(pure = true)
    public static String at(@Range(from = 0, to = MAX_INDEX) final int index) {
        if (index < 0 || index > MAX_INDEX) {
            throw new IllegalArgumentException("An order index lies from 0 to " + MAX_INDEX + ", not " + index);
        }
        final char[] digits = new char[WIDTH];
        int rest = index;
        for (int position = WIDTH - 1; position >= 0; position--) {
            digits[position] = DIGITS.charAt(rest % DIGITS.length());
            rest /= DIGITS.length();
        }
        return new String(digits);
    }

    /**
     * Returns a key that compares after one key and before another.
     *
     * @param before the key to come after; empty for the start
     * @param after  the key to come before; empty for the end
     * @return a new key strictly between the two
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if a key holds a character that is not a digit, or {@code before} does not
     *                                  compare before {@code after}, or no key lies between them because
     *                                  {@code after} is {@code before} followed by zeros only
     */
    @NotNull
    @Contract(pure = true)
    public static String between(@NotNull final String before, @NotNull final String after) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        requireDigits(before);
        requireDigits(after);
        if (!after.isEmpty() && before.compareTo(after) >= 0) {
            throw new IllegalArgumentException("The key \"" + before + "\" does not compare before \"" + after + "\"");
        }
        if (!after.isEmpty() && after.substring(Math.min(before.length(), after.length())).chars()
                .allMatch(character -> character == '0') && after.startsWith(before)) {
            throw new IllegalArgumentException("No key lies between \"" + before + "\" and \"" + after + "\"");
        }
        return middle(before, after.isEmpty() ? null : after);
    }

    /**
     * Returns a key between two, digit by digit.
     *
     * @param low  the lower key, possibly empty
     * @param high the higher key, or {@code null} for no bound
     * @return the key between
     */
    @NotNull
    private static String middle(@NotNull final String low, @Nullable final String high) {
        if (high != null) {
            int common = 0;
            while (common < high.length() && digitAt(low, common) == DIGITS.indexOf(high.charAt(common))) {
                common++;
            }
            if (common > 0) {
                return high.substring(0, common) + middle(low.length() > common ? low.substring(common) : "",
                        high.substring(common));
            }
        }
        final int lowDigit = digitAt(low, 0);
        final int highDigit = high == null ? DIGITS.length() : DIGITS.indexOf(high.charAt(0));
        if (highDigit - lowDigit > 1) {
            return String.valueOf(DIGITS.charAt((lowDigit + highDigit) / 2));
        }
        if (high != null && high.length() > 1) {
            return high.substring(0, 1);
        }
        return DIGITS.charAt(lowDigit) + middle(low.length() > 1 ? low.substring(1) : "", null);
    }

    /**
     * Returns the value of the digit at a position, or 0 beyond the key's end.
     *
     * @param key      the key
     * @param position the position
     * @return the digit's value
     */
    private static int digitAt(@NotNull final String key, final int position) {
        return position < key.length() ? DIGITS.indexOf(key.charAt(position)) : 0;
    }

    /**
     * Checks that a key holds digits only.
     *
     * @param key the key
     * @throws IllegalArgumentException if it holds another character
     */
    private static void requireDigits(@NotNull final String key) {
        for (int index = 0; index < key.length(); index++) {
            if (DIGITS.indexOf(key.charAt(index)) < 0) {
                throw new IllegalArgumentException("\"" + key + "\" is no order key; use the digits 0-9, A-Z and a-z");
            }
        }
    }
}
