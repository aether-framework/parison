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

package de.splatgames.parison.translation;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.translation.api.OwnerRef;
import de.splatgames.parison.translation.api.owned.AsideReason;
import de.splatgames.parison.translation.table.TranslationTable;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import org.jetbrains.annotations.NotNull;

/**
 * Gives rows of test tables an owner, living or in the trash.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AsideRows {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private AsideRows() {
    }

    /**
     * Returns a table whose row of an id belongs to a character in the trash.
     *
     * @param table the table
     * @param id    the row's id
     * @return the table with that row set aside
     */
    @NotNull
    public static TranslationTable aside(@NotNull final TranslationTable table, @NotNull final String id) {
        return owned(table, id, true);
    }

    /**
     * Returns a table whose row of an id belongs to a character.
     *
     * @param table   the table
     * @param id      the row's id
     * @param trashed whether the character is in the trash
     * @return the table with that row owned
     */
    @NotNull
    public static TranslationTable owned(@NotNull final TranslationTable table,
                                         @NotNull final String id,
                                         final boolean trashed) {
        return table.withEntries(table.entries().stream()
                .map(entry -> entry.id().equals(id) ? owned(entry, trashed) : entry).toList());
    }

    /**
     * Returns a table in which some rows belong to living characters and some to characters in the trash.
     *
     * @param random the source of randomness
     * @param table  the table
     * @return the table, with at least one row set aside if it has any
     */
    @NotNull
    public static TranslationTable scattered(@NotNull final Random random, @NotNull final TranslationTable table) {
        final int certain = table.entries().isEmpty() ? 0 : random.nextInt(table.entries().size());
        final List<TranslationTable.Entry> entries = new ArrayList<>();
        for (final TranslationTable.Entry entry : table.entries()) {
            final int which = entries.size() == certain ? 0 : random.nextInt(3);
            entries.add(which == 2 ? entry : owned(entry, which == 0));
        }
        return table.withEntries(entries);
    }

    /**
     * Returns a row that belongs to the character named after it.
     *
     * @param entry   the row
     * @param trashed whether the character is in the trash
     * @return the owned row
     */
    @NotNull
    private static TranslationTable.Entry owned(@NotNull final TranslationTable.Entry entry, final boolean trashed) {
        return entry.withOwner(Optional.of(new TranslationTable.Owner(
                OwnerRef.of("character-of-" + entry.id(), "name", ModuleId.of("core.npc")),
                trashed ? Set.of(AsideReason.OWNER_TRASHED) : Set.of())));
    }
}
