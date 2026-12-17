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
import org.jetbrains.annotations.Unmodifiable;

/**
 * The output of {@link TranslationAgents#STRINGS_READ}: the tables searched, one page of strings found, and where the
 * next page starts.
 *
 * <p>Every text is returned exactly as stored, so an agent can pass it back as the text a change replaces, or as the
 * source text a translation was written from.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param tables  the tables searched, with their languages
 * @param strings the strings found, in the order of their tables
 * @param next    the {@link FindStrings#after()} of the next page, or empty on the last page
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FoundStrings(
        @ToolField("The tables searched, with their languages")
        @NotNull @Unmodifiable List<Table> tables,
        @ToolField("The strings found, in the order of their tables")
        @NotNull @Unmodifiable List<FoundString> strings,
        @ToolField("Pass as after to read the next page; absent on the last page")
        @NotNull Optional<String> next) {

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FoundStrings {
        tables = List.copyOf(tables);
        strings = List.copyOf(strings);
        Objects.requireNonNull(next, "next");
    }

    /**
     * One translation table that was searched.
     *
     * @param id             the table's id, which the writing tools name
     * @param name           the table's name as people see it
     * @param sourceLanguage the language texts are written in first
     * @param languages      every language of the table, in its column order
     * @param review         whether a translation counts as done only once approved
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Table(
            @ToolField("Id of the table, which the writing tools name") @NotNull String id,
            @ToolField("Name of the table as people see it") @NotNull String name,
            @ToolField("The language texts are written in first; its texts are the source texts")
            @NotNull String sourceLanguage,
            @ToolField("Every language of the table, in its column order")
            @NotNull @Unmodifiable List<String> languages,
            @ToolField("Whether a translation counts as done only once it is approved") boolean review) {

        /**
         * Validates the components and copies the languages.
         *
         * @throws NullPointerException if a component or a language is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Table {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(sourceLanguage, "sourceLanguage");
            languages = List.copyOf(languages);
        }
    }

    /**
     * One string found, with its source text and its texts in the asked languages.
     *
     * @param table     the id of the table the string is in
     * @param entry     the string's id, which the writing tools name
     * @param key       the key the game looks the string up by
     * @param source    the source text, or empty while nobody has written it
     * @param note      the note for translators, or empty
     * @param speaker    who says the text, or empty
     * @param speakerRef the id of the document that says the text, such as a character, or empty
     * @param maxLength  the most characters a text of the string may have, or empty for no limit
     * @param texts      the texts of the asked languages the table has, in the table's order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record FoundString(
            @ToolField("Id of the table the string is in") @NotNull String table,
            @ToolField("Id of the string, which the writing tools name as entry") @NotNull String entry,
            @ToolField("The key the game looks the string up by") @NotNull String key,
            @ToolField("The text in the table's source language; absent while nobody has written it")
            @NotNull Optional<String> source,
            @ToolField("A note for translators about what the string means or where it appears")
            @NotNull Optional<String> note,
            @ToolField("Who says the text in the game") @NotNull Optional<String> speaker,
            @ToolField("Id of the document that says the text, such as a character")
            @NotNull Optional<String> speakerRef,
            @ToolField("The most characters a text of the string may have") @NotNull Optional<Integer> maxLength,
            @ToolField("The texts of the asked languages, in the table's order")
            @NotNull @Unmodifiable List<Text> texts) {

        /**
         * Validates the components and copies the texts.
         *
         * @throws NullPointerException if a component or a text is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public FoundString {
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(entry, "entry");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(note, "note");
            Objects.requireNonNull(speaker, "speaker");
            Objects.requireNonNull(speakerRef, "speakerRef");
            Objects.requireNonNull(maxLength, "maxLength");
            texts = List.copyOf(texts);
        }

        /**
         * Creates a found string without a speaker document.
         *
         * @param table     the id of the table the string is in
         * @param entry     the string's id, which the writing tools name
         * @param key       the key the game looks the string up by
         * @param source    the source text, or empty while nobody has written it
         * @param note      the note for translators, or empty
         * @param speaker   who says the text, or empty
         * @param maxLength the most characters a text of the string may have, or empty for no limit
         * @param texts     the texts of the asked languages the table has, in the table's order
         * @throws NullPointerException if an argument or a text is {@code null}
         */
        public FoundString(@NotNull final String table,
                           @NotNull final String entry,
                           @NotNull final String key,
                           @NotNull final Optional<String> source,
                           @NotNull final Optional<String> note,
                           @NotNull final Optional<String> speaker,
                           @NotNull final Optional<Integer> maxLength,
                           @NotNull final List<Text> texts) {
            this(table, entry, key, source, note, speaker, Optional.empty(), maxLength, texts);
        }
    }

    /**
     * The text of a string in one language, with its state.
     *
     * @param language    the language code
     * @param text        the text exactly as stored, or empty when it is missing
     * @param state       the text's state
     * @param writtenFrom the source text an outdated translation was written from, when the table still knows it
     * @param returned    the reason a reviewer gave when sending the text back, or empty
     * @param problems    the checks the text fails, by id, such as {@code maxLength}; dismissed warnings left out
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Text(
            @ToolField("Language code of the text") @NotNull String language,
            @ToolField("The text exactly as stored; absent when it is missing") @NotNull Optional<String> text,
            @ToolField("The state of the text") @NotNull StringStatus state,
            @ToolField("For an OUTDATED translation, the earlier source text it was written from")
            @NotNull Optional<String> writtenFrom,
            @ToolField("The reason a reviewer gave when sending the text back") @NotNull Optional<String> returned,
            @ToolField("Ids of the checks the text fails, such as maxLength or placeholderMissing")
            @NotNull @Unmodifiable List<String> problems) {

        /**
         * Validates the components and copies the problems.
         *
         * @throws NullPointerException if a component or a problem is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Text {
            Objects.requireNonNull(language, "language");
            Objects.requireNonNull(text, "text");
            Objects.requireNonNull(state, "state");
            Objects.requireNonNull(writtenFrom, "writtenFrom");
            Objects.requireNonNull(returned, "returned");
            problems = List.copyOf(problems);
        }
    }
}
