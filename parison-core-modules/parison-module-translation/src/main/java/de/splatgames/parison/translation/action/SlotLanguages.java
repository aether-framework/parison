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
package de.splatgames.parison.translation.action;

import de.splatgames.parison.translation.api.owned.OwnedText;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.OwnedRows;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Places the texts a slot brings in more languages into a table: the one in the table's source language as the
 * source, the others as translations of it, each only in a language the table has.
 *
 * <p>A language matches a locale by tag without regard to case; a tag without a region also matches the locales of
 * its language, such as {@code de} for {@code de-AT}, while an exact match wins. The class is stateless and
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SlotLanguages {

    /**
     * Not instantiable.
     */
    private SlotLanguages() {
    }

    /**
     * Returns the source text a slot brings for a table: its text in the table's source language, else its text.
     *
     * @param table the table
     * @param slot  the slot
     * @return the source text, or empty if the slot has none
     */
    @NotNull
    static Optional<String> source(@NotNull final TranslationTable table, @NotNull final OwnedText.Slot slot) {
        final String inSource = in(slot.languages(), table.sourceLocale());
        return inSource != null ? Optional.of(inSource) : slot.text();
    }

    /**
     * Returns a row with the translations a slot brings, written against the row's source text; a row without a
     * source text, or a slot without languages, is returned as it is.
     *
     * @param table the table that holds the row
     * @param entry the row
     * @param slot  the slot
     * @return the row with the translations
     */
    @NotNull
    static TranslationTable.Entry translated(@NotNull final TranslationTable table,
                                             @NotNull final TranslationTable.Entry entry,
                                             @NotNull final OwnedText.Slot slot) {
        final String source = OwnedRows.source(table, entry);
        if (slot.languages().isEmpty() || source.isEmpty()) {
            return entry;
        }
        final Optional<String> basis = Optional.of(TextHash.of(source));
        final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>(entry.texts());
        for (final String locale : table.locales()) {
            final String text = in(slot.languages(), locale);
            final TranslationTable.Text current = texts.get(locale);
            if (locale.equals(table.sourceLocale()) || text == null
                    || (current != null && current.text().equals(text) && current.basis().equals(basis))) {
                continue;
            }
            texts.put(locale, (current == null ? TranslationTable.Text.of(text) : current)
                    .edited(text, basis, false));
        }
        return texts.equals(entry.texts()) ? entry : entry.withTexts(texts);
    }

    /**
     * Returns a table a request makes, still without rows, with the languages its slots bring that it has no locale
     * for added.
     *
     * @param table the table as it would be made
     * @param slots the slots of the request
     * @return the table with the languages
     */
    @NotNull
    static TranslationTable withLanguagesOf(@NotNull final TranslationTable table,
                                            @NotNull final List<OwnedText.Slot> slots) {
        final List<String> locales = new ArrayList<>(table.locales());
        for (final OwnedText.Slot slot : slots) {
            for (final String tag : slot.languages().keySet()) {
                final boolean held = locales.stream().anyMatch(locale -> matches(tag, locale));
                if (!held && TranslationTable.isValidLocale(tag)) {
                    locales.add(tag);
                }
            }
        }
        return locales.equals(table.locales()) ? table
                : new TranslationTable(table.sourceLocale(), locales, List.of());
    }

    /**
     * Returns the text for one locale.
     *
     * @param languages the texts by language tag
     * @param locale    the locale of the table
     * @return the text of the exact tag, else of the tag of its language, else {@code null}
     */
    @Nullable
    private static String in(@NotNull final Map<String, String> languages, @NotNull final String locale) {
        String loose = null;
        for (final Map.Entry<String, String> language : languages.entrySet()) {
            if (language.getKey().equalsIgnoreCase(locale)) {
                return language.getValue();
            }
            if (matches(language.getKey(), locale)) {
                loose = language.getValue();
            }
        }
        return loose;
    }

    /**
     * Tells whether a language tag names a locale.
     *
     * @param tag    the tag a slot brings
     * @param locale the locale of a table
     * @return whether they are the same tag, or the tag is the locale's language without a region
     */
    private static boolean matches(@NotNull final String tag, @NotNull final String locale) {
        return tag.equalsIgnoreCase(locale) || (tag.indexOf('-') < 0
                && locale.toLowerCase(Locale.ROOT).startsWith(tag.toLowerCase(Locale.ROOT) + "-"));
    }
}
