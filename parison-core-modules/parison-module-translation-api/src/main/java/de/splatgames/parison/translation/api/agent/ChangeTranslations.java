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
 * The input of {@link TranslationAgents#TRANSLATIONS_CHANGE}: new texts for strings, each against the text it
 * replaces.
 *
 * <p>A changed text is no longer approved and no longer sent back, as after a person's edit. A translation is written
 * from the source text the item names; changing a source text outdates the translations written from the old one,
 * which keep it as the text they were written from. An item whose {@code replaces} is no longer the stored text is
 * refused, with the whole call, and the refusal names who changed it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param table the id of the table
 * @param items the texts to set
 * @param draft {@code true} to keep the new texts as drafts, empty or {@code false} to confirm them
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record ChangeTranslations(
        @ToolField("Id of the translation table, as strings_read returned it") @NotNull String table,
        @ToolField(value = "The texts to set, at most 50 per call", maxItems = 50)
        @NotNull @Unmodifiable List<Item> items,
        @ToolField("true keeps the new texts as drafts that still need work; absent or false confirms them")
        @NotNull Optional<Boolean> draft) {

    /**
     * Validates the components and copies the items.
     *
     * @throws NullPointerException if a component or an item is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ChangeTranslations {
        Objects.requireNonNull(table, "table");
        items = List.copyOf(items);
        Objects.requireNonNull(draft, "draft");
    }

    /**
     * One text to set.
     *
     * @param entry    the string's id
     * @param language the language code of the text
     * @param replaces the text this change replaces, exactly as read, or empty for a missing text
     * @param source   the source text the translation was written from, or empty for the table's source language
     * @param text     the new text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Item(
            @ToolField("Id of the string, the entry strings_read returned") @NotNull String entry,
            @ToolField(value = "Language code of the text", maxLength = 35, example = "ja") @NotNull String language,
            @ToolField(value = "The text this change replaces, exactly as strings_read returned it; absent for a "
                    + "missing text", maxLength = 10_000)
            @NotNull Optional<String> replaces,
            @ToolField(value = "The source text this translation was written from, exactly as strings_read returned "
                    + "it; absent only when the language is the table's source language", maxLength = 10_000)
            @NotNull Optional<String> source,
            @ToolField(value = "The new text", maxLength = 10_000) @NotNull String text) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Item {
            Objects.requireNonNull(entry, "entry");
            Objects.requireNonNull(language, "language");
            Objects.requireNonNull(replaces, "replaces");
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(text, "text");
        }
    }
}
