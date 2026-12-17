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

package de.splatgames.parison.npc.api.internal;

import de.splatgames.parison.module.api.StableIds;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The checks the records of the Characters API share: keys, stable ids, names and distinct elements.
 *
 * <p>A key is what the game reads, a lower-case letter followed by lower-case letters, digits and underscores, at
 * most {@value #MAX_KEY_LENGTH} characters, such as {@code mayor_tom}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Checks {

    /**
     * The longest key.
     */
    public static final int MAX_KEY_LENGTH = 64;

    /**
     * The form of a key.
     */
    @NotNull
    private static final Pattern KEY = Pattern.compile("[a-z][a-z0-9_]*");

    /**
     * Prevents instantiation; the class only offers static helpers.
     */
    private Checks() {
    }

    /**
     * Tells whether a text is a valid key.
     *
     * @param key the text
     * @return {@code true} if it is a valid key
     * @throws NullPointerException if {@code key} is {@code null}
     */
    @Contract(pure = true)
    public static boolean isValidKey(@NotNull final String key) {
        Objects.requireNonNull(key, "key");
        return key.length() <= MAX_KEY_LENGTH && KEY.matcher(key).matches();
    }

    /**
     * Checks a key.
     *
     * @param key  the key
     * @param what what the key names, for the message
     * @return the key
     * @throws NullPointerException     if {@code key} is {@code null}
     * @throws IllegalArgumentException if the key is not valid
     */
    @NotNull
    public static String key(@NotNull final String key, @NotNull final String what) {
        if (!isValidKey(Objects.requireNonNull(key, what))) {
            throw new IllegalArgumentException("The key of " + what + " is a lower-case letter followed by lower-case "
                    + "letters, digits and underscores, at most " + MAX_KEY_LENGTH + " characters, unlike \"" + key
                    + "\"");
        }
        return key;
    }

    /**
     * Checks a stable id.
     *
     * @param id   the id
     * @param what what the id names, for the message
     * @return the id
     * @throws NullPointerException     if {@code id} is {@code null}
     * @throws IllegalArgumentException if the id is not a stable id
     */
    @NotNull
    public static String stableId(@NotNull final String id, @NotNull final String what) {
        if (!StableIds.isValid(Objects.requireNonNull(id, what))) {
            throw new IllegalArgumentException(what + " is named by a stable id, unlike \"" + id + "\"");
        }
        return id;
    }

    /**
     * Checks a name people read.
     *
     * @param name the name
     * @param what what is named, for the message
     * @return the name
     * @throws NullPointerException     if {@code name} is {@code null}
     * @throws IllegalArgumentException if the name is blank
     */
    @NotNull
    public static String name(@NotNull final String name, @NotNull final String what) {
        if (Objects.requireNonNull(name, what).isBlank()) {
            throw new IllegalArgumentException(what + " has a name that is not blank");
        }
        return name;
    }

    /**
     * Checks that the elements of a collection have distinct keys or ids.
     *
     * @param <T>      the element type
     * @param elements the elements
     * @param key      gives an element's key or id
     * @param what     what the elements are, for the message
     * @throws IllegalArgumentException if two elements share a key or id
     */
    public static <T> void distinct(@NotNull final Collection<T> elements,
                                    @NotNull final Function<? super T, ?> key,
                                    @NotNull final String what) {
        final Set<Object> seen = new HashSet<>();
        for (final T element : elements) {
            if (!seen.add(key.apply(element))) {
                throw new IllegalArgumentException("Two " + what + " share " + key.apply(element));
            }
        }
    }
}
