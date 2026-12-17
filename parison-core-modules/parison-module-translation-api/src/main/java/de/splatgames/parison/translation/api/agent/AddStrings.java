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
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The input of {@link TranslationAgents#STRINGS_ADD}: new strings for a table, each with its source text.
 *
 * <p>A new string gets a new id and goes to the end of the table; its translations count as written from its source
 * text. A key the table already has is left alone and reported. Adding a string touches every language of the
 * {@linkplain TranslationAgents#LANGUAGE language scope}, so a person or an agent narrowed to some languages cannot
 * add strings.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param table   the id of the table
 * @param strings the strings to add
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AddStrings(
        @ToolField("Id of the translation table, as strings_read returned it") @NotNull String table,
        @ToolField(value = "The strings to add, at most 50 per call", maxItems = 50)
        @NotNull @Unmodifiable List<NewString> strings) {

    /**
     * Validates the components and copies the strings.
     *
     * @throws NullPointerException if a component or a string is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AddStrings {
        Objects.requireNonNull(table, "table");
        strings = List.copyOf(strings);
    }

    /**
     * One string to add.
     *
     * @param key          the key the game looks the string up by, unique in the table
     * @param source       the text in the table's source language
     * @param note         a note for translators, or empty
     * @param speaker      who says the text, or empty
     * @param speakerRef   the id of the document that says the text, such as a character, or empty; the string
     *                     keeps {@code speaker} beside it as the name shown when no module names that document
     * @param maxLength    the most characters a text of the string may have, or empty for no limit
     * @param translations texts in other languages of the table, by language code, written from {@code source}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record NewString(
            @ToolField(value = "The key the game looks the string up by, unique in the table: 1 to 200 ASCII "
                    + "letters, digits and . _ - : /", maxLength = 200, example = "dialog.fire")
            @NotNull String key,
            @ToolField(value = "The text in the table's source language", maxLength = 10_000) @NotNull String source,
            @ToolField(value = "A note for translators about what the string means or where it appears",
                    maxLength = 10_000)
            @NotNull Optional<String> note,
            @ToolField(value = "Who says the text in the game", maxLength = 100) @NotNull Optional<String> speaker,
            @ToolField(value = "Id of the document that says the text, such as a character; give the speaker's "
                    + "name in speaker too", maxLength = 255)
            @NotNull Optional<String> speakerRef,
            @ToolField(value = "The most characters a text of the string may have", min = 1, max = 10_000)
            @NotNull Optional<Integer> maxLength,
            @ToolField(value = "Texts in other languages of the table, by language code, written from the source "
                    + "text", maxItems = 100, maxLength = 10_000)
            @NotNull @Unmodifiable Map<String, String> translations) {

        /**
         * Validates the components and copies the translations in their order.
         *
         * @throws NullPointerException if a component, a language or a text is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public NewString {
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(note, "note");
            Objects.requireNonNull(speaker, "speaker");
            Objects.requireNonNull(speakerRef, "speakerRef");
            Objects.requireNonNull(maxLength, "maxLength");
            final Map<String, String> copy = new LinkedHashMap<>();
            for (final Map.Entry<String, String> each : Objects.requireNonNull(translations, "translations")
                    .entrySet()) {
                copy.put(Objects.requireNonNull(each.getKey(), "language"), Objects.requireNonNull(each.getValue(),
                        "text"));
            }
            translations = Collections.unmodifiableMap(copy);
        }

        /**
         * Creates a string without a speaker document.
         *
         * @param key          the key the game looks the string up by, unique in the table
         * @param source       the text in the table's source language
         * @param note         a note for translators, or empty
         * @param speaker      who says the text, or empty
         * @param maxLength    the most characters a text of the string may have, or empty for no limit
         * @param translations texts in other languages of the table, by language code, written from {@code source}
         * @throws NullPointerException if an argument, a language or a text is {@code null}
         */
        public NewString(@NotNull final String key,
                         @NotNull final String source,
                         @NotNull final Optional<String> note,
                         @NotNull final Optional<String> speaker,
                         @NotNull final Optional<Integer> maxLength,
                         @NotNull final Map<String, String> translations) {
            this(key, source, note, speaker, Optional.empty(), maxLength, translations);
        }
    }
}
