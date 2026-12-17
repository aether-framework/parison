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

import de.splatgames.parison.module.api.document.write.OwnerChange;
import de.splatgames.parison.module.api.document.write.OwnerFollower;
import de.splatgames.parison.module.api.document.write.RowCopy;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.owned.AsideReason;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Keeps the rows of a table in step with the documents they belong to.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OwnedRows#follow(TranslationTable, OwnerChange)
 */
public final class OwnedRowFollower implements OwnerFollower<TranslationTable> {

    /**
     * Creates the follower.
     */
    public OwnedRowFollower() {
    }

    /**
     * Sets aside or brings back the rows of documents that changed their lives.
     *
     * @param table  the stored table
     * @param change the documents that changed their lives, and how
     * @return the table with its rows following
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public TranslationTable follow(@NotNull final TranslationTable table, @NotNull final OwnerChange change) {
        return OwnedRows.follow(table, change);
    }

    /**
     * Copies rows for other owners: the texts in every language with their states, the note, the limit and what other
     * modules keep on them. Each copy gets a key of its new owner and stands at the end of the table. The copy of a
     * deleted line's row is set aside as well, whatever became of the document it is copied from.
     *
     * <p>A row the new owner already had for the same slot, a text it no longer uses, is released: it keeps its key
     * and its texts and belongs to nobody, so an owner never has two rows for one slot.
     *
     * @param table  the stored table
     * @param copies the rows to copy; a row the table does not hold is passed over
     * @return the table with the copies, or {@code table} itself if it holds none of the rows
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public TranslationTable copy(@NotNull final TranslationTable table, @NotNull final List<RowCopy> copies) {
        Objects.requireNonNull(table, "table");
        TranslationTable current = table;
        for (final RowCopy copy : copies) {
            final TranslationTable.Entry source = current.entries().stream()
                    .filter(entry -> entry.id().equals(copy.row())).findFirst().orElse(null);
            if (source == null) {
                continue;
            }
            final OwnerRef owner = new OwnerRef(copy.owner(), copy.slot(), copy.module());
            final List<TranslationTable.Entry> entries = new ArrayList<>(current.entries().size() + 1);
            for (final TranslationTable.Entry entry : current.entries()) {
                entries.add(entry.owner().filter(held -> held.ref().equals(owner)).isPresent()
                        ? entry.withOwner(Optional.empty()) : entry);
            }
            final boolean deleted = source.owner()
                    .filter(held -> held.aside().contains(AsideReason.SLOT_GONE)).isPresent();
            entries.add(new TranslationTable.Entry(copy.copy(), OwnedRows.uniqueKey(current, copy.ownerKey(),
                    copy.slot()), source.texts(), source.note(), source.speaker(), source.maxLength(),
                    source.earlierSources(), source.unknownFields(), source.contributions(),
                    Optional.of(new TranslationTable.Owner(owner).with(AsideReason.SLOT_GONE, deleted)),
                    source.speakerRef(), source.context()));
            current = current.withEntries(entries);
        }
        return current;
    }
}
