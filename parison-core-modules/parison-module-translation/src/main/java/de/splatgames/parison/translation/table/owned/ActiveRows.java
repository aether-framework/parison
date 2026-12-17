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

import de.splatgames.parison.translation.table.TranslationTable;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The rows of a table that are in use, without the rows that were set aside.
 *
 * <p>A row is set aside when its line was deleted, or when the document it belongs to is in the trash or gone: the
 * table keeps the row with its key and all its texts, so bringing the line or the document back brings its translations
 * back, but until then nothing uses the text. A row set aside therefore reaches no game, no translator's list, no count
 * and no agent. {@link de.splatgames.parison.translation.api.owned.AsideReason} names the reasons.
 *
 * <p>This class alone decides which rows those are. Code that reads the rows of a table to show, count, export or
 * search them asks it instead of {@link TranslationTable#entries()}; code that has to see every row, such as the
 * stored form, the uniqueness of keys and the reading of files, uses the table itself and is listed with its reason in
 * the test of the readers.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ActiveRows {

    /**
     * Not instantiable.
     */
    private ActiveRows() {
        throw new AssertionError("No instances");
    }

    /**
     * Tells whether a row is in use.
     *
     * @param entry the row
     * @return {@code false} if the row was set aside, {@code true} for every other row, owned or not
     * @throws NullPointerException if {@code entry} is {@code null}
     */
    public static boolean isActive(@NotNull final TranslationTable.Entry entry) {
        Objects.requireNonNull(entry, "entry");
        return entry.owner().filter(TranslationTable.Owner::retired).isEmpty();
    }

    /**
     * Returns the rows of a table that are in use.
     *
     * @param table the table
     * @return the rows, in the order of the table
     * @throws NullPointerException if {@code table} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<TranslationTable.Entry> of(@NotNull final TranslationTable table) {
        Objects.requireNonNull(table, "table");
        return table.entries().stream().filter(ActiveRows::isActive).toList();
    }

    /**
     * Returns a table as it looks without the rows set aside, for counting and showing.
     *
     * <p>The result must never be stored: the rows it leaves out, with their translations, would be lost.
     *
     * @param table the table
     * @return the table with its rows in use, or {@code table} itself if no row was set aside
     * @throws NullPointerException if {@code table} is {@code null}
     */
    @NotNull
    public static TranslationTable only(@NotNull final TranslationTable table) {
        final List<TranslationTable.Entry> active = of(table);
        return active.size() == table.entries().size() ? table : table.withEntries(active);
    }
}
