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

package de.splatgames.parison.translation.agent.tool;

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolProvider;
import de.splatgames.parison.module.api.tool.ToolResult;
import de.splatgames.parison.translation.api.SpeakerRef;
import de.splatgames.parison.translation.api.StringStatus;
import de.splatgames.parison.translation.api.agent.FindStrings;
import de.splatgames.parison.translation.api.agent.FoundStrings;
import de.splatgames.parison.translation.table.TextState;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.ActiveRows;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * {@code strings_read}: finds strings with their source text and the texts and states of the asked languages, a page
 * at a time.
 *
 * <p>The filters are those {@link FindStrings} describes. Tables come in the order of their names, strings in their
 * table's order. A page ends after {@code limit} strings; its {@code next} names the last string returned (its table,
 * its id and its position), and the next page starts after that string, or at its position if it was removed since,
 * so strings added or removed between pages shift a page but never repeat or skip one that stays. Texts are returned
 * exactly as stored, so an agent can pass them back as what a change replaces. A string whose document is in the trash
 * is not found; the positions count it, so pages stay in step when a document is trashed or restored between them.
 *
 * <p>The tool is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FindStringsTool implements ToolProvider<FindStrings, FoundStrings> {

    /**
     * Creates the tool.
     */
    public FindStringsTool() {
        // Stateless.
    }

    /**
     * Finds one page of strings.
     *
     * @param call the input
     * @return the tables searched, the strings found and where the next page starts
     * @throws ToolFailure if the table named does not exist or lacks an asked language, or {@code after} is not a
     *                     position this tool wrote
     */
    @NotNull
    @Override
    public ToolResult<FoundStrings> call(@NotNull final ToolCall<FindStrings> call) throws ToolFailure {
        final FindStrings input = call.input();
        final List<ProjectDocument<TranslationTable>> tables = input.table().isPresent()
                ? List.of(Tables.one(call.documents(), input.table().get())) : Tables.all(call.documents());
        if (input.table().isPresent()) {
            final TranslationTable table = tables.getFirst().content();
            final List<String> unknown = input.languages().stream()
                    .filter(language -> !table.locales().contains(language)).toList();
            if (!unknown.isEmpty()) {
                throw new ToolFailure("The table " + tables.getFirst().name() + " has no language "
                        + String.join(", ", unknown) + "; its languages are " + Tables.languages(table));
            }
        }
        final Cursor after = input.after().isPresent() ? Cursor.parse(input.after().get()) : null;
        final String needle = input.text().map(text -> text.toLowerCase(Locale.ROOT)).orElse(null);
        final List<FoundStrings.Table> searched = new ArrayList<>();
        final List<FoundStrings.FoundString> found = new ArrayList<>();
        Cursor last = null;
        boolean more = false;
        boolean started = after == null;
        if (after != null && tables.stream().noneMatch(table -> table.id().equals(after.table()))) {
            throw new ToolFailure("The table this page went on from is gone; read again without after");
        }
        for (final ProjectDocument<TranslationTable> document : tables) {
            if (more) {
                break;
            }
            final TranslationTable table = document.content();
            int start = 0;
            if (!started) {
                if (!document.id().equals(after.table())) {
                    continue;
                }
                start = after.resume(table);
                started = true;
            }
            final List<String> asked = asked(table, input.languages());
            if (asked.isEmpty()) {
                continue;
            }
            searched.add(new FoundStrings.Table(document.id(), document.name(), table.sourceLocale(),
                    table.locales(), table.review()));
            for (int index = start; index < table.entries().size(); index++) {
                final TranslationTable.Entry entry = table.entries().get(index);
                if (!ActiveRows.isActive(entry) || !matches(table, entry, asked, input.states(), needle)) {
                    continue;
                }
                if (found.size() == input.limit()) {
                    more = true;
                    break;
                }
                found.add(found(document.id(), table, entry, asked));
                last = new Cursor(index, entry.id(), document.id());
            }
        }
        return ToolResult.of(new FoundStrings(searched, found,
                more && last != null ? Optional.of(last.text()) : Optional.empty()));
    }

    /**
     * Returns the languages a read asks for in a table.
     *
     * @param table     the table
     * @param languages the languages of the input, empty for every language but the source
     * @return the asked languages the table has, in the table's order
     */
    @NotNull
    @Unmodifiable
    private static List<String> asked(@NotNull final TranslationTable table, @NotNull final List<String> languages) {
        return table.locales().stream().filter(locale -> languages.isEmpty()
                ? !locale.equals(table.sourceLocale()) : languages.contains(locale)).toList();
    }

    /**
     * Tells whether a string matches the filters.
     *
     * @param table  the table
     * @param entry  the string
     * @param asked  the asked languages
     * @param states the states one asked text must have, empty for any
     * @param needle the lower-case text to look for, or {@code null} for none
     * @return {@code true} if the string is found
     */
    private static boolean matches(@NotNull final TranslationTable table,
                                   @NotNull final TranslationTable.Entry entry,
                                   @NotNull final List<String> asked,
                                   @NotNull final List<StringStatus> states,
                                   @Nullable final String needle) {
        if (!states.isEmpty() && asked.stream().noneMatch(locale -> states.contains(status(
                table.state(entry, locale))))) {
            return false;
        }
        if (needle == null) {
            return true;
        }
        if (contains(entry.key(), needle) || entry.note().filter(note -> contains(note, needle)).isPresent()) {
            return true;
        }
        final TranslationTable.Text source = entry.texts().get(table.sourceLocale());
        if (source != null && contains(source.text(), needle)) {
            return true;
        }
        return asked.stream().map(entry.texts()::get)
                .anyMatch(text -> text != null && contains(text.text(), needle));
    }

    /**
     * Tells whether a text contains a lower-case needle, ignoring case.
     *
     * @param text   the text
     * @param needle the needle, in lower case
     * @return {@code true} if it does
     */
    private static boolean contains(@NotNull final String text, @NotNull final String needle) {
        return text.toLowerCase(Locale.ROOT).contains(needle);
    }

    /**
     * Describes one string found.
     *
     * @param table  the table's id
     * @param source the table
     * @param entry  the string
     * @param asked  the asked languages
     * @return the string with its texts
     */
    @NotNull
    private static FoundStrings.FoundString found(@NotNull final String table,
                                                  @NotNull final TranslationTable source,
                                                  @NotNull final TranslationTable.Entry entry,
                                                  @NotNull final List<String> asked) {
        final List<FoundStrings.Text> texts = new ArrayList<>(asked.size());
        for (final String language : asked) {
            texts.add(text(source, entry, language));
        }
        final TranslationTable.Text sourceText = entry.texts().get(source.sourceLocale());
        return new FoundStrings.FoundString(table, entry.id(), entry.key(),
                Optional.ofNullable(sourceText).map(TranslationTable.Text::text), entry.note(), entry.speaker(),
                entry.speakerRef().map(SpeakerRef::target),
                entry.maxLength().isPresent() ? Optional.of(entry.maxLength().getAsInt()) : Optional.empty(),
                texts);
    }

    /**
     * Describes the text of a string in one language as the reading tools answer it.
     *
     * @param source   the table
     * @param entry    the string
     * @param language the language
     * @return the text with its state, the source it was written from if it is outdated, the reason it was sent
     *         back and the checks it fails
     */
    @NotNull
    static FoundStrings.Text text(@NotNull final TranslationTable source,
                                  @NotNull final TranslationTable.Entry entry,
                                  @NotNull final String language) {
        final TranslationTable.Text text = entry.texts().get(language);
        final TextState state = source.state(entry, language);
        final Optional<String> writtenFrom = state == TextState.OUTDATED && text != null
                ? text.basis().map(entry.earlierSources()::get) : Optional.empty();
        return new FoundStrings.Text(language, Optional.ofNullable(text).map(TranslationTable.Text::text),
                status(state), writtenFrom, text == null ? Optional.empty() : text.returned(),
                text == null ? List.of() : Tables.problems(source.checks(entry, language), text));
    }

    /**
     * Returns the state of a text as the API names it.
     *
     * @param state the state
     * @return the status of the same name
     */
    @NotNull
    private static StringStatus status(@NotNull final TextState state) {
        return StringStatus.valueOf(state.name());
    }

    /**
     * Where a page ended: the position and id of its last string, and its table.
     *
     * @param index the string's position in its table
     * @param entry the string's id
     * @param table the table's id
     */
    private record Cursor(int index, @NotNull String entry, @NotNull String table) {

        /**
         * Reads a cursor this tool wrote.
         *
         * @param text the cursor's text
         * @return the cursor
         * @throws ToolFailure if the text is not a cursor
         */
        @NotNull
        static Cursor parse(@NotNull final String text) throws ToolFailure {
            final String[] parts = text.split(":", 3);
            try {
                if (parts.length == 3 && !parts[1].isEmpty() && !parts[2].isEmpty()) {
                    return new Cursor(Integer.parseInt(parts[0]), parts[1], parts[2]);
                }
            } catch (final NumberFormatException exception) {
                // Answered below.
            }
            throw new ToolFailure("after is not a next this tool returned; read again without after");
        }

        /**
         * Returns the position the next page starts at in the cursor's table.
         *
         * @param table the table
         * @return the position after the cursor's string, or its position if the string was removed
         */
        int resume(@NotNull final TranslationTable table) {
            for (int index = 0; index < table.entries().size(); index++) {
                if (table.entries().get(index).id().equals(this.entry)) {
                    return index + 1;
                }
            }
            return Math.max(0, Math.min(this.index, table.entries().size()));
        }

        /**
         * Writes the cursor.
         *
         * @return its text
         */
        @NotNull
        String text() {
            return this.index + ":" + this.entry + ":" + this.table;
        }
    }
}
