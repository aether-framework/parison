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

package de.splatgames.parison.server.content.history.revert;

import de.splatgames.parison.server.content.document.patch.JsonPaths;
import de.splatgames.parison.server.content.history.service.ContentJournal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * One row of the content history with the time span it covers.
 *
 * <p>The history merges saves of one author that follow each other closely into one row, so a row can cover several:
 * before {@link #startedAt} the property held the row's value before, from the write's time on its value after, and in
 * between values the history does not keep.
 *
 * @param write     the write, with the time of the last save it covers
 * @param startedAt when the first save it covers was stored
 * @param edit      whether it is an edit whose values are known, so a later edit can take it back
 * @author Erik Pförtner
 * @since 0.1.0
 */
record RecordedWrite(@NotNull UnitWrite write, @NotNull Instant startedAt, boolean edit) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    RecordedWrite {
        Objects.requireNonNull(write, "write");
        Objects.requireNonNull(startedAt, "startedAt");
    }

    /**
     * Leaves out what its author took back at once: the history keeps such a pair when an agent wrote elsewhere in
     * the document in between, but to the property itself nothing happened.
     *
     * @param writes the property's writes, oldest first
     * @return the writes that changed it, oldest first
     */
    @NotNull
    static List<UnitWrite> lasting(@NotNull final List<RecordedWrite> writes) {
        final List<RecordedWrite> lasting = new ArrayList<>();
        for (final RecordedWrite next : writes) {
            if (!lasting.isEmpty() && next.takesBack(lasting.getLast())) {
                lasting.removeLast();
            } else {
                lasting.add(next);
            }
        }
        return lasting.stream().map(RecordedWrite::write).toList();
    }

    /**
     * Tells whether this write takes back the one before it.
     *
     * @param last the property's write before
     * @return {@code true} if the same author set the old value again within the time edits are merged
     */
    private boolean takesBack(@NotNull final RecordedWrite last) {
        return this.edit && last.edit && this.write.person() != null
                && this.write.person().equals(last.write.person())
                && this.write.attribution().sameAuthor(last.write.attribution())
                && !this.write.at().isAfter(last.write.at().plus(ContentJournal.COALESCE_WINDOW))
                && JsonPaths.same(last.write.before(), this.write.after());
    }

    /**
     * Tells whether a property held a value just before a moment.
     *
     * @param writes the property's writes, oldest first
     * @param now    what the property holds now, or {@code null} if nothing
     * @param moment the moment
     * @param value  the value, or {@code null} for none
     * @return {@code true} if it held the value; {@code false} as well where the history does not tell
     */
    static boolean held(@NotNull final List<RecordedWrite> writes,
                        @Nullable final JsonNode now,
                        @NotNull final Instant moment,
                        @Nullable final JsonNode value) {
        for (final RecordedWrite next : writes) {
            if (!next.write().at().isBefore(moment)) {
                return !next.startedAt().isBefore(moment) && !next.write().beforeUnknown()
                        && JsonPaths.same(next.write().before(), value);
            }
        }
        return JsonPaths.same(now, value);
    }
}
