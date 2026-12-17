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

package de.splatgames.parison.server.content.history.service;

import de.splatgames.parison.server.common.actor.AcceptedSuggestion;
import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.PartStore;
import de.splatgames.parison.server.content.history.persistence.StrokeRow;
import de.splatgames.parison.server.content.history.persistence.StrokeStore;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Records live edits as strokes: one journal entry per stroke, however many slices it was sent in, and marks the part
 * states each slice wrote with the entry, so a stroke's cells are read from its own states.
 *
 * <p>A brush stroke reaches the server as a slice every few dozen milliseconds while it is painted, all under the
 * client's stroke id. Each slice that does the same kind of thing to the same part kind and layer extends the same
 * row: the count grows, the bounding box widens, the revision and the time follow the latest slice; a slice of another
 * kind or layer under the same id starts a row of its own. So the history reads "Mira painted 312 cells in
 * tiles/ground" once, and the revision of the row is where a restore would find the parts as the stroke left them.
 * A slice extends only a row of the same author: the same person, and the same agent and tool call acting for them,
 * or none; a stroke an agent paints for a person stays the agent's row even under a stroke id the person used.
 *
 * <p>Called in the transaction of the live edit, so a slice and its journal entry are stored together. The class is
 * thread-safe; two slices of one stroke never run at once, because the live channel applies a document's operations
 * one at a time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class StrokeJournal {

    /**
     * What a stroke id looks like: 1 to 64 letters, digits, underscores and hyphens.
     */
    @NotNull
    private static final Pattern STROKE_ID = Pattern.compile("[A-Za-z0-9_-]{1,64}");

    /**
     * Keeps the rows.
     */
    @NotNull
    private final StrokeStore store;

    /**
     * Marks the part states each slice wrote with its stroke.
     */
    @NotNull
    private final PartStore parts;

    /**
     * The source of ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the journal.
     *
     * @param store keeps the rows
     * @param parts marks the part states each slice wrote with its stroke
     * @param clock the source of ids
     * @throws NullPointerException if an argument is {@code null}
     */
    public StrokeJournal(@NotNull final StrokeStore store, @NotNull final PartStore parts, @NotNull final Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.parts = Objects.requireNonNull(parts, "parts");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Tells whether a text is a valid stroke id.
     *
     * @param stroke the text
     * @return {@code true} for 1 to 64 letters, digits, underscores and hyphens
     */
    @Contract(value = "null -> false", pure = true)
    public static boolean isStrokeId(@Nullable final String stroke) {
        return stroke != null && STROKE_ID.matcher(stroke).matches();
    }

    /**
     * Records one slice of a stroke: starts the stroke's entry or extends it.
     *
     * @param document the document as stored by the slice's save
     * @param user     who made the stroke, or for whom the agent acting now made it
     * @param slice    what the slice did
     * @param at       when the slice was applied
     * @return the stroke's entry after the slice
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the stroke id is invalid
     */
    @NotNull
    public StrokeRow record(@NotNull final DocumentEntity document,
                            @NotNull final UserEntity user,
                            @NotNull final Slice slice,
                            @NotNull final Instant at) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(slice, "slice");
        Objects.requireNonNull(at, "at");
        if (!isStrokeId(slice.stroke())) {
            throw new IllegalArgumentException("\"" + slice.stroke() + "\" is no stroke id");
        }
        final Attribution attribution = Attribution.forPerson(user.id());
        final UUID suggestion = AcceptedSuggestion.current();
        final Optional<StrokeRow> existing = this.store.find(document.id(), slice.stroke(), user.id(), attribution,
                suggestion,
                slice.kind(), slice.target());
        if (existing.isPresent()) {
            final StrokeRow row = existing.get();
            final StrokeRow extended = new StrokeRow(row.id(), row.projectId(), row.documentId(), row.stroke(),
                    row.userId(), row.kind(), row.target(), (int) Math.min(Integer.MAX_VALUE, (long) row.count()
                    + slice.count()), Math.min(row.minX(), slice.minX()), Math.min(row.minY(), slice.minY()),
                    Math.max(row.maxX(), slice.maxX()), Math.max(row.maxY(), slice.maxY()), document.version(),
                    row.firstRevision(), row.startedAt(), at, row.attribution(), row.suggestionId());
            this.store.extend(extended);
            this.parts.markStroke(document.id(), document.version(), slice.target(), row.id());
            return extended;
        }
        final StrokeRow row = new StrokeRow(UUID.fromString(OrderedIds.next(this.clock)), document.projectId(),
                document.id(), slice.stroke(), user.id(), slice.kind(), slice.target(), slice.count(), slice.minX(),
                slice.minY(), slice.maxX(), slice.maxY(), document.version(), document.version(), at, at, attribution,
                suggestion);
        this.store.insert(row);
        this.parts.markStroke(document.id(), document.version(), slice.target(), row.id());
        return row;
    }

    /**
     * What one slice of a stroke did.
     *
     * @param stroke the client's stroke id
     * @param kind   what it did: {@code paint}, {@code fill}, {@code clear}, {@code create}, {@code update},
     *               {@code move} or {@code delete}
     * @param target the part kind and layer, as {@code tiles/ground}
     * @param count  the cells written or objects changed
     * @param minX   the leftmost column or unit touched
     * @param minY   the top row or unit touched
     * @param maxX   the rightmost column or unit touched
     * @param maxY   the bottom row or unit touched
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Slice(@NotNull String stroke,
                        @NotNull String kind,
                        @NotNull String target,
                        int count,
                        long minX,
                        long minY,
                        long maxX,
                        long maxY) {

        /**
         * Checks that no part is missing.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Slice {
            Objects.requireNonNull(stroke, "stroke");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(target, "target");
        }
    }
}
