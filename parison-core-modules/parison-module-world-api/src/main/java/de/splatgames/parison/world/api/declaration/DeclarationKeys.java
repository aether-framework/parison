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

package de.splatgames.parison.world.api.declaration;

import de.splatgames.parison.module.api.StableIds;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The rules of the ids and keys of flags and variables.
 *
 * <p>An id is a stable id ({@link StableIds#isValid(String)}): references hold it and it never changes. A key is what
 * the game reads, a lower-case letter followed by lower-case letters, digits and underscores, at most
 * {@value #MAX_KEY_LENGTH} characters, such as {@code met_mayor}; it may be renamed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DeclarationKeys {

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
    private DeclarationKeys() {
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
     * Checks the id and key of a declaration.
     *
     * @param id   the id
     * @param key  the key
     * @param what what is declared, for the message
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the id or the key is not valid
     */
    static void require(@NotNull final String id, @NotNull final String key, @NotNull final String what) {
        if (!StableIds.isValid(Objects.requireNonNull(id, "id"))) {
            throw new IllegalArgumentException("A " + what + " is named by a stable id, unlike \"" + id + "\"");
        }
        if (!isValidKey(Objects.requireNonNull(key, "key"))) {
            throw new IllegalArgumentException("The key of a " + what + " is a lower-case letter followed by "
                    + "lower-case letters, digits and underscores, at most " + MAX_KEY_LENGTH + " characters, unlike \""
                    + key + "\"");
        }
    }
}
