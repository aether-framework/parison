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

package de.splatgames.parison.module.api.parts;

import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Names one part of a document stored in parts, such as {@code grid/ground/3,-2} or {@code objects/12,4}.
 *
 * <h2>Form</h2>
 * A key is one or more segments separated by {@code /}. The first segment is the name of the part's
 * {@linkplain PartKind kind}; the module chooses the rest, typically a layer and a position. A segment is not empty,
 * is neither {@code .} nor {@code ..}, and consists of the ASCII letters, digits and the characters {@code . _ , : -}.
 * The whole key has at most {@value #MAX_LENGTH} characters. Keys are compared as text, character by character, which
 * is also the order in which Parison lists and stores parts.
 *
 * <p>The key is the identity of a part in storage, in the history and on the wire: a part keeps its key for its
 * whole life, and a module that moves content to another key removes one part and adds another.
 *
 * <h2>Equality and thread safety</h2>
 * Two keys are equal when their text is equal. Instances are immutable and thread-safe.
 *
 * @param value the key text
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PartKind#key(String...)
 */
public record PartKey(@NotNull String value) implements Comparable<PartKey> {

    /**
     * The maximum number of characters of a key.
     */
    public static final int MAX_LENGTH = 128;

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} breaks the rules described on {@link PartKey}; the message
     *                                  names the rule
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PartKey {
        Objects.requireNonNull(value, "value");
        final String problem = problem(value);
        if (problem != null) {
            throw new IllegalArgumentException("Invalid part key \"" + value + "\": " + problem);
        }
    }

    /**
     * Returns the key with the given text.
     *
     * @param value the key text
     * @return the key
     * @throws NullPointerException     if {@code value} is {@code null}
     * @throws IllegalArgumentException if {@code value} breaks the rules described on {@link PartKey}
     */
    @NotNull
    @Contract("_ -> new")
    public static PartKey of(@NotNull final String value) {
        return new PartKey(value);
    }

    /**
     * Tells whether a text is a valid key.
     *
     * @param value the text
     * @return {@code true} if {@link #of(String)} accepts it
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isValid(@NotNull final String value) {
        return problem(Objects.requireNonNull(value, "value")) == null;
    }

    /**
     * Describes the first rule a text breaks as a key.
     *
     * @param value the text
     * @return the problem as a phrase, or {@code null} if the text is a valid key
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @Nullable
    @Contract(pure = true)
    public static String problem(@NotNull final String value) {
        Objects.requireNonNull(value, "value");
        if (value.isEmpty()) {
            return "a key is not empty";
        }
        if (value.length() > MAX_LENGTH) {
            return "a key has at most " + MAX_LENGTH + " characters; this one has " + value.length();
        }
        final int slash = value.indexOf('/');
        final String kind = slash < 0 ? value : value.substring(0, slash);
        final String kindProblem = PartKind.nameProblem(kind);
        if (kindProblem != null) {
            return "the first segment names the part's kind, and " + kindProblem;
        }
        int start = 0;
        for (int index = 0; index <= value.length(); index++) {
            if (index == value.length() || value.charAt(index) == '/') {
                final String segment = value.substring(start, index);
                if (segment.isEmpty()) {
                    return "a segment is empty at position " + index;
                }
                if (".".equals(segment) || "..".equals(segment)) {
                    return "a segment is \"" + segment + "\" at position " + start;
                }
                start = index + 1;
            } else if (!allowed(value.charAt(index))) {
                return "the character '" + value.charAt(index) + "' at position " + index + " is not allowed; use "
                        + "ASCII letters, digits and . _ , : -";
            }
        }
        return null;
    }

    /**
     * Returns the name of the part's kind, the first segment.
     *
     * @return the kind name, for example {@code grid} for {@code grid/ground/3,-2}
     */
    @NotNull
    @Contract(pure = true)
    public String kind() {
        final int slash = this.value.indexOf('/');
        return slash < 0 ? this.value : this.value.substring(0, slash);
    }

    /**
     * Compares the key texts character by character.
     *
     * @param other the other key
     * @return a negative number, zero or a positive number as this key sorts before, with or after {@code other}
     * @throws NullPointerException if {@code other} is {@code null}
     */
    @Override
    public int compareTo(@NotNull final PartKey other) {
        return this.value.compareTo(other.value);
    }

    /**
     * Returns the key text.
     *
     * @return the same text as {@link #value()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.value;
    }

    /**
     * Tells whether a character may appear in a segment.
     *
     * @param character the character
     * @return {@code true} for ASCII letters, digits and {@code . _ , : -}
     */
    private static boolean allowed(final char character) {
        return (character >= 'a' && character <= 'z') || (character >= 'A' && character <= 'Z')
                || (character >= '0' && character <= '9') || character == '.' || character == '_' || character == ','
                || character == ':' || character == '-';
    }
}
