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

package de.splatgames.parison.story.agent;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Keeps answers to agents within the size one answer may have, which is {@value #ANSWER} characters of JSON with room
 * to spare for the default limit of a server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AnswerRoom {

    /**
     * The room of the lists of one answer together, in characters of JSON.
     */
    static final int ANSWER = 80_000;

    /**
     * The room a text of the author gets where many of them are listed.
     */
    static final int TEXT = 2_000;

    /**
     * The signs JSON puts around and between entries.
     */
    private static final int SEPARATORS = 3;

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private AnswerRoom() {
    }

    /**
     * Returns the first entries that fit. The first one is always there, so that an answer never stands still.
     *
     * @param <S>      the type of what is described
     * @param <T>      the type of an entry
     * @param all      everything there is
     * @param skip     how many to leave out from the start
     * @param limit    the most entries
     * @param room     the room for all entries together
     * @param describe makes the entry of an element; asked only for those that are tried
     * @return the entries, and how many follow
     */
    @NotNull
    static <S, T> Page<T> page(@NotNull final List<S> all,
                               final int skip,
                               final int limit,
                               final int room,
                               @NotNull final Function<S, T> describe) {
        final int start = Math.min(skip, all.size());
        final List<T> entries = new ArrayList<>();
        int used = 0;
        for (final S element : all.subList(start, all.size())) {
            if (entries.size() == limit) {
                break;
            }
            final T entry = describe.apply(element);
            used += weight(entry.toString()) + SEPARATORS;
            if (used > room && !entries.isEmpty()) {
                break;
            }
            entries.add(entry);
        }
        return new Page<>(entries, all.size() - start - entries.size());
    }

    /**
     * Shortens a text that does not fit.
     *
     * @param text the text
     * @param room the room for the text
     * @return the text, or its beginning with an ellipsis
     */
    @NotNull
    static String clipped(@NotNull final String text, final int room) {
        if (weight(text) <= room) {
            return text;
        }
        int used = 1;
        int end = 0;
        while (end < text.length()) {
            final int next = end + Character.charCount(text.codePointAt(end));
            used += weight(text.substring(end, next));
            if (used > room) {
                break;
            }
            end = next;
        }
        return text.substring(0, end).stripTrailing() + "…";
    }

    /**
     * Returns an upper bound of the characters a value takes in JSON, from the text a record or a list makes of
     * itself: it has every name and value, and an equals sign, a comma or a bracket wherever JSON has its own signs.
     *
     * @param text the text of the value
     * @return the bound
     */
    static int weight(@NotNull final String text) {
        int weight = text.length();
        for (int at = 0; at < text.length(); at++) {
            final char sign = text.charAt(at);
            if (sign < ' ') {
                weight += 5;
            } else if (sign == '"' || sign == '\\') {
                weight++;
            } else if (sign == '=' || sign == ',' || sign == '[' || sign == ']') {
                weight += 3;
            }
        }
        return weight;
    }

    /**
     * The beginning of a list.
     *
     * @param <T>     the type of an entry
     * @param entries the entries
     * @param more    how many follow
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Page<T>(@NotNull @Unmodifiable List<T> entries, int more) {

        /**
         * Copies the entries.
         *
         * @throws NullPointerException if {@code entries} or an entry is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Page {
            entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
        }
    }
}
