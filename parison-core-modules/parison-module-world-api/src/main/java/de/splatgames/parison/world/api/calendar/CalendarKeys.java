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

package de.splatgames.parison.world.api.calendar;

import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The rules of the keys of weekdays and periods, which conditions and exports name them by.
 *
 * <p>A key is a lower-case letter followed by lower-case letters, digits and hyphens, at most
 * {@value #MAX_LENGTH} characters, such as {@code monday} or {@code early-spring}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CalendarKeys {

    /**
     * The longest key.
     */
    public static final int MAX_LENGTH = 32;

    /**
     * The form of a key.
     */
    @NotNull
    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9-]*");

    /**
     * Prevents instantiation; the class only offers static helpers.
     */
    private CalendarKeys() {
    }

    /**
     * Tells whether a text is a valid key.
     *
     * @param key the text
     * @return {@code true} if it is a valid key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isValid(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        return key.length() <= MAX_LENGTH && KEY.matcher(key).matches();
    }

    /**
     * Checks a key.
     *
     * @param key  the key
     * @param what what the key names, for the message
     * @return the key
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the key is not valid
     */
    @NotNull
    static String require(@NotNull final String key, @NotNull final String what) {
        if (!isValid(key)) {
            throw new IllegalArgumentException("The key of a " + what + " is a lower-case letter followed by "
                    + "lower-case letters, digits and hyphens, at most " + MAX_LENGTH + " characters, unlike \""
                    + key + "\"");
        }
        return key;
    }

    /**
     * Checks that the elements of a collection have distinct keys.
     *
     * @param <T>      the element type
     * @param elements the elements
     * @param key      gives an element's key
     * @param what     what the elements are, for the message
     * @throws IllegalArgumentException if two elements have the same key
     */
    static <T> void requireDistinct(@NotNull final Collection<T> elements,
                                    @NotNull final Function<? super T, String> key,
                                    @NotNull final String what) {
        final Set<String> seen = new HashSet<>();
        for (final T element : elements) {
            if (!seen.add(key.apply(element))) {
                throw new IllegalArgumentException("Two " + what + " have the key " + key.apply(element));
            }
        }
    }
}
