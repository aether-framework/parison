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

import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.translation.api.StringRef;
import de.splatgames.parison.translation.table.TextHash;
import de.splatgames.parison.translation.table.TranslationTable;
import de.splatgames.parison.translation.table.owned.OwnedRows;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Brings the translations of a copied string along to where its text was pasted.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PastedTexts {

    /**
     * Not instantiable.
     */
    private PastedTexts() {
        throw new AssertionError("No instances");
    }

    /**
     * Returns a row with the translations of the string its text was copied from, where it has none.
     *
     * <p>Nothing is taken from a string that is gone, that the person may not read, or whose source text is another
     * one by now: its translations would say something else. A translation keeps what it was written from, so one that
     * was outdated is outdated here too.
     *
     * @param table  the table of the row
     * @param entry  the row with its pasted source text
     * @param source the string it was copied from, or empty if it was not pasted
     * @param tables the project's tables as the person may read them
     * @return the row, {@code entry} itself if there is nothing to bring along
     */
    @NotNull
    static TranslationTable.Entry into(@NotNull final TranslationTable table,
                                       @NotNull final TranslationTable.Entry entry,
                                       @NotNull final Optional<StringRef> source,
                                       @NotNull final List<ProjectDocument<TranslationTable>> tables) {
        final String text = OwnedRows.source(table, entry);
        if (source.isEmpty() || text.isEmpty()) {
            return entry;
        }
        for (final ProjectDocument<TranslationTable> from : tables) {
            if (!from.id().equals(source.get().table().id())
                    || !from.content().sourceLocale().equals(table.sourceLocale())) {
                continue;
            }
            for (final TranslationTable.Entry copied : from.content().entries()) {
                if (copied.id().equals(source.get().entry()) && OwnedRows.source(from.content(), copied)
                        .equals(text)) {
                    return with(table, entry, copied, TextHash.of(text));
                }
            }
        }
        return entry;
    }

    /**
     * Returns a row with the translations of another one, where it has none.
     *
     * @param table  the table of the row
     * @param entry  the row
     * @param copied the other row, with the same source text
     * @param basis  the hash of the source text, for a translation that does not say what it was written from
     * @return the row
     */
    @NotNull
    private static TranslationTable.Entry with(@NotNull final TranslationTable table,
                                               @NotNull final TranslationTable.Entry entry,
                                               @NotNull final TranslationTable.Entry copied,
                                               @NotNull final String basis) {
        final Map<String, TranslationTable.Text> texts = new LinkedHashMap<>(entry.texts());
        final Map<String, String> earlier = new LinkedHashMap<>(entry.earlierSources());
        for (final Map.Entry<String, TranslationTable.Text> each : copied.texts().entrySet()) {
            final TranslationTable.Text text = each.getValue();
            if (texts.containsKey(each.getKey()) || !table.locales().contains(each.getKey())) {
                continue;
            }
            texts.put(each.getKey(), new TranslationTable.Text(text.text(), text.basis().or(() -> Optional.of(basis)),
                    text.draft(), text.approved(), text.dismissed(), text.returned(), text.unknownFields()));
            text.basis().filter(copied.earlierSources()::containsKey)
                    .ifPresent(hash -> earlier.putIfAbsent(hash, copied.earlierSources().get(hash)));
        }
        return texts.size() == entry.texts().size() ? entry : entry.withTexts(texts).withEarlierSources(earlier);
    }
}
