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

package de.splatgames.parison.translation.table;

import java.util.AbstractList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.RandomAccess;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The entries of a table in display order, which finds an entry by its id without walking the list.
 *
 * <p>The server asks a table about every single value a write changes, so a write of many rows into a long table asks
 * for many ids. The list is told apart from no other list of the same entries.
 *
 * <p>Instances are immutable and thread-safe. The ids are looked up from the first question on; two threads that ask at
 * the same time may both prepare them, with the same result.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EntryList extends AbstractList<TranslationTable.Entry> implements RandomAccess {

    /**
     * The entries.
     */
    @NotNull
    private final List<TranslationTable.Entry> entries;

    /**
     * The entries by their id, or {@code null} until an id is asked for.
     */
    @Nullable
    private volatile Map<String, TranslationTable.Entry> byId;

    /**
     * Creates a list.
     *
     * @param entries the entries, which are copied
     * @throws NullPointerException if {@code entries} is or contains {@code null}
     */
    EntryList(@NotNull final List<TranslationTable.Entry> entries) {
        this.entries = List.copyOf(Objects.requireNonNull(entries, "entries"));
    }

    /**
     * Returns the entry at a place.
     *
     * @param index the place, from 0
     * @return the entry
     * @throws IndexOutOfBoundsException if there is no such place
     */
    @NotNull
    @Override
    public TranslationTable.Entry get(final int index) {
        return this.entries.get(index);
    }

    /**
     * Returns the number of entries.
     *
     * @return the number of entries
     */
    @Override
    public int size() {
        return this.entries.size();
    }

    /**
     * Returns the entry with an id.
     *
     * @param id the id
     * @return the first entry with the id, or empty if none has it
     */
    @NotNull
    Optional<TranslationTable.Entry> withId(@NotNull final String id) {
        Map<String, TranslationTable.Entry> known = this.byId;
        if (known == null) {
            known = HashMap.newHashMap(this.entries.size());
            for (final TranslationTable.Entry entry : this.entries) {
                known.putIfAbsent(entry.id(), entry);
            }
            this.byId = known;
        }
        return Optional.ofNullable(known.get(id));
    }
}
