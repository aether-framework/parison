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

package de.splatgames.parison.server.identity.agent.grant;

import java.util.List;
import java.util.Objects;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Checks and sorts the ids and names a grant holds, so equal grants have equal JSON.
 *
 * <p>Ids are stored as text because the grant's codec is derived from its records, and the derivation reads text, not
 * {@link UUID}; this class keeps that text in the one form {@link UUID#toString()} writes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GrantIds {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private GrantIds() {
    }

    /**
     * Checks that a text is an id in canonical form.
     *
     * @param text the text
     * @param what what the id is, for the message
     * @return the text
     * @throws NullPointerException     if {@code text} is {@code null}
     * @throws IllegalArgumentException if the text is not a UUID in lower-case canonical form
     */
    @NotNull
    static String id(@NotNull final String text, @NotNull final String what) {
        Objects.requireNonNull(text, what);
        final String canonical;
        try {
            canonical = UUID.fromString(text).toString();
        } catch (final IllegalArgumentException exception) {
            throw new IllegalArgumentException("The " + what + " \"" + text + "\" is not an id", exception);
        }
        if (!canonical.equals(text)) {
            throw new IllegalArgumentException("The " + what + " \"" + text + "\" is not written as " + canonical);
        }
        return text;
    }

    /**
     * Checks a list of ids and returns them sorted, each once.
     *
     * @param ids  the ids
     * @param what what the ids are, for the message
     * @return the sorted ids
     * @throws NullPointerException     if {@code ids} or one of them is {@code null}
     * @throws IllegalArgumentException if one is not an id in canonical form
     */
    @NotNull
    @Unmodifiable
    static List<String> ids(@NotNull final List<String> ids, @NotNull final String what) {
        final TreeSet<String> sorted = new TreeSet<>();
        for (final String id : Objects.requireNonNull(ids, what)) {
            sorted.add(id(id, what));
        }
        return List.copyOf(sorted);
    }

    /**
     * Returns names sorted, each once.
     *
     * @param names the names
     * @param what  what the names are, for the message
     * @return the sorted names
     * @throws NullPointerException if {@code names} or one of them is {@code null}
     */
    @NotNull
    @Unmodifiable
    static List<String> names(@NotNull final List<String> names, @NotNull final String what) {
        final TreeSet<String> sorted = new TreeSet<>();
        for (final String name : Objects.requireNonNull(names, what)) {
            sorted.add(Objects.requireNonNull(name, what));
        }
        return List.copyOf(sorted);
    }
}
