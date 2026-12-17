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

package de.splatgames.parison.translation.table.owned;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.write.ContentFollower;
import de.splatgames.parison.module.api.document.write.StoredDocument;
import de.splatgames.parison.module.api.extension.Contributed;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.owned.AsideReason;
import de.splatgames.parison.translation.api.owned.DocumentTexts;
import de.splatgames.parison.translation.api.owned.OwnedSlot;
import de.splatgames.parison.translation.api.owned.TextOwner;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;

/**
 * Keeps the rows of a table in step with the texts of the documents they belong to, as each module names them with a
 * {@link TextOwner}.
 *
 * <p>After a document is stored, its rows stand together in the order of its texts, with the speaker, the context and
 * the limit the document gives them. The row of a text the document no longer has is set aside for
 * {@link AsideReason#SLOT_GONE}, and it is in use again once the document has the text. Only that reason is touched: a
 * row of a document in the trash stays aside for it. A row of a text the document cannot judge stays as it is. No row
 * is added or removed, and no text, note or typed speaker is changed.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OwnedRowFollower
 */
public final class OwnedTextFollower implements ContentFollower<TranslationTable, OwnedTextFollower.Texts> {

    /**
     * Creates the follower.
     */
    public OwnedTextFollower() {
        // Stateless.
    }

    /**
     * Returns the texts of a document.
     *
     * <p>The contribution is asked directly: what it throws keeps every row as it is and is tried again by Parison.
     *
     * @param owner      the document
     * @param extensions the contributions of the project's modules
     * @return its texts, or empty if the module of its type names none
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Optional<Texts> part(@NotNull final StoredDocument owner, @NotNull final Extensions extensions) {
        for (final Contributed<TextOwner> contributed : extensions.of(TranslationApi.TEXT_OWNERS)) {
            final TextOwner texts = contributed.extension();
            if (texts.type().equals(owner.type()) && contributed.contributor().equals(owner.type().module())) {
                return Optional.of(new Texts(contributed.contributor(), texts.texts(owner, extensions)));
            }
        }
        return Optional.empty();
    }

    /**
     * Returns a table whose rows of a document are in step with its texts.
     *
     * @param table the stored table
     * @param owner the document
     * @param texts its texts
     * @return the table, {@code table} itself if its rows are in step already
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public TranslationTable follow(@NotNull final TranslationTable table,
                                   @NotNull final DocumentRef owner,
                                   @NotNull final Texts texts) {
        Objects.requireNonNull(owner, "owner");
        final Places places = new Places(texts.texts());
        final List<Placed> rows = new ArrayList<>();
        int first = -1;
        boolean changed = false;
        for (int index = 0; index < table.entries().size(); index++) {
            final TranslationTable.Entry entry = table.entries().get(index);
            if (!follows(entry, owner, texts.module())) {
                continue;
            }
            first = first < 0 ? index : first;
            final Placed placed = places.place(entry);
            changed |= !placed.entry().equals(entry) || index != first + rows.size();
            changed |= !rows.isEmpty() && rows.getLast().place() > placed.place();
            rows.add(placed);
        }
        if (!changed) {
            return table;
        }
        rows.sort(Comparator.comparingInt(Placed::place));
        final List<TranslationTable.Entry> entries = new ArrayList<>(table.entries().size());
        for (int index = 0; index < table.entries().size(); index++) {
            if (index == first) {
                rows.forEach(row -> entries.add(row.entry()));
            }
            final TranslationTable.Entry entry = table.entries().get(index);
            if (!follows(entry, owner, texts.module())) {
                entries.add(entry);
            }
        }
        return table.withEntries(entries);
    }

    /**
     * Tells whether a row follows a document.
     *
     * @param entry  the row
     * @param owner  the document
     * @param module the module of the document
     * @return {@code true} if the row belongs to it and is not left over
     */
    private static boolean follows(@NotNull final TranslationTable.Entry entry,
                                   @NotNull final DocumentRef owner,
                                   @NotNull final ModuleId module) {
        return entry.owner().filter(held -> held.ref().document().equals(owner)
                && held.ref().module().equals(module)).isPresent() && !OwnedRows.isLeftOver(entry);
    }

    /**
     * The texts of a document and the module that names them.
     *
     * @param module the module of the document
     * @param texts  the texts
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Texts(@NotNull ModuleId module, @NotNull DocumentTexts texts) {

        /**
         * Checks the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Texts {
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(texts, "texts");
        }
    }

    /**
     * A row with its place among the rows of its document.
     *
     * @param place the place in reading order
     * @param entry the row in step with the document
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Placed(int place, @NotNull TranslationTable.Entry entry) {
    }

    /**
     * Finds what a document says about a row without going through all its texts.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Places {

        /**
         * The slots by name.
         */
        @NotNull
        private final Map<String, OwnedSlot> slots = new HashMap<>();

        /**
         * The place of each slot by name.
         */
        @NotNull
        private final Map<String, Integer> places = new HashMap<>();

        /**
         * The place of each prefix whose texts cannot be judged.
         */
        @NotNull
        private final Map<String, Integer> kept = new HashMap<>();

        /**
         * The lengths of those prefixes, of which there are few.
         */
        @NotNull
        private final TreeSet<Integer> lengths = new TreeSet<>();

        /**
         * Indexes the texts of a document.
         *
         * @param texts the texts
         */
        Places(@NotNull final DocumentTexts texts) {
            int place = 0;
            for (final DocumentTexts.Item item : texts.items()) {
                switch (item) {
                    case final OwnedSlot slot -> {
                        this.slots.put(slot.name(), slot);
                        this.places.put(slot.name(), place);
                    }
                    case final DocumentTexts.Kept prefix -> {
                        this.kept.putIfAbsent(prefix.prefix(), place);
                        this.lengths.add(prefix.prefix().length());
                    }
                }
                place++;
            }
        }

        /**
         * Returns a row in step with the document.
         *
         * @param entry a row of the document
         * @return the row and its place; a row whose text is gone comes after all others
         */
        @NotNull
        Placed place(@NotNull final TranslationTable.Entry entry) {
            final String name = entry.owner().orElseThrow().ref().slot();
            final OwnedSlot slot = this.slots.get(name);
            if (slot != null) {
                return new Placed(this.places.get(name), following(entry, slot));
            }
            for (final int length : this.lengths) {
                final Integer place = length > name.length() ? null : this.kept.get(name.substring(0, length));
                if (place != null) {
                    return new Placed(place, entry);
                }
            }
            return new Placed(Integer.MAX_VALUE, OwnedRows.withAside(entry, AsideReason.SLOT_GONE, true));
        }

        /**
         * Returns a row in use with what its document says about it.
         *
         * @param entry the row
         * @param slot  the text in the document
         * @return the row, {@code entry} itself if it is so already
         */
        @NotNull
        private static TranslationTable.Entry following(@NotNull final TranslationTable.Entry entry,
                                                        @NotNull final OwnedSlot slot) {
            TranslationTable.Entry row = OwnedRows.withAside(entry, AsideReason.SLOT_GONE, false);
            if (!row.context().equals(slot.context())) {
                row = row.withContext(slot.context());
            }
            if (!row.speakerRef().equals(slot.speaker())) {
                row = row.withSpeakerRef(slot.speaker());
            }
            if (!row.maxLength().equals(slot.maxLength())) {
                row = row.withMaxLength(slot.maxLength());
            }
            return row;
        }
    }
}
