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

package de.splatgames.parison.story.api.internal;

import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * The checks the records of the Story API share: texts, names, ids and the size of lists.
 *
 * <p>The limits only stop runaway data. A value past one is refused with a message and never shortened, so no text a
 * person wrote is cut.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class Checks {

    /**
     * The most characters of one text a person writes.
     */
    public static final int MAX_TEXT_LENGTH = 100_000;

    /**
     * The most characters of an id, a key or a name of a kind.
     */
    public static final int MAX_KEY_LENGTH = 128;

    /**
     * The most elements of one list or map.
     */
    public static final int MAX_ELEMENTS = 10_000;

    /**
     * Prevents instantiation; the class only offers static helpers.
     */
    private Checks() {
    }

    /**
     * Checks a text a person writes; it may be empty and have any characters.
     *
     * @param text the text
     * @param what what the text is, for the message
     * @return the text, unchanged
     * @throws NullPointerException     if {@code text} is {@code null}
     * @throws IllegalArgumentException if it is longer than {@value #MAX_TEXT_LENGTH} characters
     */
    @NotNull
    public static String text(@NotNull final String text, @NotNull final String what) {
        return bounded(text, what, MAX_TEXT_LENGTH);
    }

    /**
     * Checks a key that may be empty for "none chosen". Its form is not checked, because a newer version may know
     * keys this one does not.
     *
     * @param key  the key, or an empty text
     * @param what what the key names, for the message
     * @return the key, unchanged
     * @throws NullPointerException     if {@code key} is {@code null}
     * @throws IllegalArgumentException if it is longer than {@value #MAX_KEY_LENGTH} characters
     */
    @NotNull
    public static String optionalKey(@NotNull final String key, @NotNull final String what) {
        return bounded(key, what, MAX_KEY_LENGTH);
    }

    /**
     * Checks an id or key that names something.
     *
     * @param key  the id or key
     * @param what what it names, for the message
     * @return the id or key, unchanged
     * @throws NullPointerException     if {@code key} is {@code null}
     * @throws IllegalArgumentException if it is blank or longer than {@value #MAX_KEY_LENGTH} characters
     */
    @NotNull
    public static String key(@NotNull final String key, @NotNull final String what) {
        if (bounded(key, what, MAX_KEY_LENGTH).isBlank()) {
            throw new IllegalArgumentException("The " + what + " is not blank");
        }
        return key;
    }

    /**
     * Checks the size of a list or map.
     *
     * @param size the number of elements
     * @param what what the elements are, for the message
     * @throws IllegalArgumentException if there are more than {@value #MAX_ELEMENTS}
     */
    public static void size(final int size, @NotNull final String what) {
        if (size > MAX_ELEMENTS) {
            throw new IllegalArgumentException("There are at most " + MAX_ELEMENTS + " " + what + ", not " + size);
        }
    }

    /**
     * Checks that a list is not too long and that its elements have distinct ids.
     *
     * @param <T>      the element type
     * @param elements the elements
     * @param id       gives an element's id
     * @param what     what the elements are, for the message
     * @throws IllegalArgumentException if there are more than {@value #MAX_ELEMENTS} or two share an id
     */
    public static <T> void elements(@NotNull final Collection<T> elements,
                                    @NotNull final Function<? super T, String> id,
                                    @NotNull final String what) {
        size(elements.size(), what);
        final Set<String> seen = new HashSet<>();
        for (final T element : elements) {
            if (!seen.add(id.apply(element))) {
                throw new IllegalArgumentException("Two " + what + " share the id " + id.apply(element));
            }
        }
    }

    /**
     * Checks the length of a text.
     *
     * @param text the text
     * @param what what the text is, for the message
     * @param most the most characters
     * @return the text, unchanged
     * @throws NullPointerException     if {@code text} is {@code null}
     * @throws IllegalArgumentException if it is longer
     */
    @NotNull
    private static String bounded(@NotNull final String text, @NotNull final String what, final int most) {
        if (Objects.requireNonNull(text, what).length() > most) {
            throw new IllegalArgumentException("The " + what + " has at most " + most + " characters, not "
                    + text.length());
        }
        return text;
    }
}
