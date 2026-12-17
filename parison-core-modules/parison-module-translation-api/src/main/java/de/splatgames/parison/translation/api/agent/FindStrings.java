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

package de.splatgames.parison.translation.api.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.translation.api.StringStatus;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The input of {@link TranslationAgents#STRINGS_READ}: which strings to find, and which of their texts to return.
 *
 * <p>The asked languages are {@code languages}, or every language of a table except its source language when the
 * list is empty; a table that has none of the asked languages is left out. A string is found when it matches
 * {@code text} and, if {@code states} is not empty, its text has one of the states in at least one asked language.
 * The strings come in the order of their tables (by name) and, within a table, in the table's order, at most
 * {@code limit} at a time; {@code after} goes on where the previous page ended.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param table     the id of one table, or empty for every table
 * @param languages the language codes whose texts to return, or empty for every language but the source
 * @param states    the states a found string has in one asked language, or empty for any
 * @param text      a text the key, the source text, the note or an asked text contains, ignoring case, or empty
 * @param limit     the most strings to return
 * @param after     the {@link FoundStrings#next()} of the previous page, or empty for the first page
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FindStrings(
        @ToolField("Id of one translation table, as strings_read lists it under tables; leave out to search every "
                + "table")
        @NotNull Optional<String> table,
        @ToolField(value = "Language codes whose texts to return besides the source text, for example ja; empty for "
                + "every language of the table except its source language", maxItems = 100)
        @NotNull @Unmodifiable List<String> languages,
        @ToolField(value = "Return only strings whose text in one of the asked languages has one of these states; "
                + "empty for any. MISSING and OUTDATED are what is left to translate, REVIEW what waits for approval",
                maxItems = 6)
        @NotNull @Unmodifiable List<StringStatus> states,
        @ToolField(value = "Text the key, the source text, the note or a text of the asked languages contains, "
                + "ignoring case; leave out for every string", maxLength = 200)
        @NotNull Optional<String> text,
        @ToolField(value = "The most strings to return", min = 1, max = 100, example = "50")
        @Range(from = 1, to = 100) int limit,
        @ToolField("The next of the previous answer, to read the following page; leave out for the first page")
        @NotNull Optional<String> after) {

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FindStrings {
        Objects.requireNonNull(table, "table");
        languages = List.copyOf(languages);
        states = List.copyOf(states);
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(after, "after");
    }
}
