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
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The output of {@link TranslationAgents#DOCUMENT_TEXTS_READ}: the translation rows a document owns, one per text
 * slot, with the source text and the texts of the asked languages.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param document the id of the document, as asked
 * @param texts    the rows, in the order of their tables and within a table in the document's order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FoundDocumentTexts(
        @ToolField("Id of the document, as asked") @NotNull String document,
        @ToolField("The texts the document owns, one row per slot; a slot nobody has written yet has no row")
        @NotNull @Unmodifiable List<OwnedRow> texts) {

    /**
     * Checks the components and copies the list.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FoundDocumentTexts {
        Objects.requireNonNull(document, "document");
        texts = List.copyOf(texts);
    }

    /**
     * One translation row a document owns.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param slot           the slot within the document, which {@code document_texts_change} names
     * @param table          the id of the translation table, which the translation tools name
     * @param entry          the id of the row, which the translation tools name as entry
     * @param key            the key the game looks the text up by
     * @param sourceLanguage the table's source language
     * @param source         the text in the source language, exactly as stored; absent while nobody has written it
     * @param trashed        whether the document is in the trash, so its texts are kept but not used
     * @param translations   the texts of the asked languages other than the source language, in the table's order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OwnedRow(
            @ToolField("The slot within the document, which document_texts_change names, such as name or n.4")
            @NotNull String slot,
            @ToolField("Id of the translation table, which translations_add and translations_change name")
            @NotNull String table,
            @ToolField("Id of the row, which translations_add and translations_change name as entry")
            @NotNull String entry,
            @ToolField("The key the game looks the text up by") @NotNull String key,
            @ToolField("The language the source text is written in") @NotNull String sourceLanguage,
            @ToolField("The source text exactly as stored, the from of document_texts_change; absent while nobody "
                    + "has written it")
            @NotNull Optional<String> source,
            @ToolField("Whether the document is in the trash, so its texts are kept but not used") boolean trashed,
            @ToolField("The texts of the asked languages other than the source language, in the table's order")
            @NotNull @Unmodifiable List<FoundStrings.Text> translations) {

        /**
         * Checks the components and copies the list.
         *
         * @throws NullPointerException if a component or an element is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public OwnedRow {
            Objects.requireNonNull(slot, "slot");
            Objects.requireNonNull(table, "table");
            Objects.requireNonNull(entry, "entry");
            Objects.requireNonNull(key, "key");
            Objects.requireNonNull(sourceLanguage, "sourceLanguage");
            Objects.requireNonNull(source, "source");
            translations = List.copyOf(translations);
        }
    }
}
