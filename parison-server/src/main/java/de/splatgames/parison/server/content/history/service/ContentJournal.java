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

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.server.common.actor.AcceptedSuggestion;
import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.history.persistence.ContentChangeRow;
import de.splatgames.parison.server.content.history.persistence.ContentChangeStore;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Writes the content history of a save: one row per leaf property the save changed.
 *
 * <h2>Contract</h2>
 * {@link #record} runs in the transaction of the save, after the document row is written, so the rows commit or roll
 * back with the content. A save whose document write lost a race fails before it gets here; and because the
 * document row stays locked by the winning save until it commits, two saves of one document never write history at
 * the same time. Each save compares the content it replaced, read in its own transaction, with the content it
 * stored, so it records exactly what its writer changed; what a writer merged in from someone else's earlier save was
 * recorded with that save already.
 *
 * <h2>Merging</h2>
 * Editors save after every pause, so an {@link ContentChangeKind#EDIT} continues the latest row of the same path
 * instead of adding one when that row is also an edit by the same author, in the same data version, at most
 * {@link #COALESCE_WINDOW} earlier: the row keeps its first old value and takes the new value, time and revision. The
 * window is measured from the row's latest save, so a person who keeps typing keeps one row. A row by someone else
 * in between ends the run. The author is the person together with the agent acting for them, if any, and the agent's
 * tool call: a person's edit never continues their agent's row or the reverse, and one tool call never continues
 * another, so undoing an agent's work never undoes the person's, and a call stays one unit. When the merged row's
 * old and new value are equal again, the person changed the property and changed it back, and the row is removed.
 * It stays, and the change back is a row of its own, if an agent began to write in the document in between (for an
 * agent's row: anyone else): what the agent wrote then stood beside the value the row tells of.
 * Restores and imports are never merged, so each stays visible as what it was.
 *
 * <h2>Bounds</h2>
 * A value whose JSON text is longer than {@value #MAX_VALUE_BYTES} UTF-8 bytes is stored as its length only. A leaf
 * whose path is longer than {@value #MAX_PATH_LENGTH} characters is not recorded; the server log says so.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContentDiff
 * @see ContentChangeStore
 */
@Component
public class ContentJournal {

    /**
     * How long after a person's change of a property another change of theirs still continues the same row.
     */
    public static final Duration COALESCE_WINDOW = Duration.ofMinutes(10);

    /**
     * The longest value, as UTF-8 bytes of its JSON text, that is kept; a longer one is stored as its length.
     */
    public static final int MAX_VALUE_BYTES = 16 * 1024;

    /**
     * The longest path that is recorded, the width of the path column.
     */
    public static final int MAX_PATH_LENGTH = 512;

    /**
     * Writes values as compact JSON text and reads stored text back for comparison.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Logs leaves that are not recorded.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ContentJournal.class);

    /**
     * Stores the rows.
     */
    @NotNull
    private final ContentChangeStore store;

    /**
     * The source of row ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the journal.
     *
     * @param store stores the rows
     * @param clock the source of row ids
     * @throws NullPointerException if an argument is {@code null}
     */
    public ContentJournal(@NotNull final ContentChangeStore store, @NotNull final Clock clock) {
        this.store = Objects.requireNonNull(store, "store");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Records the leaves a save changed.
     *
     * @param document the document as stored by the save: its id, project, version and data version are recorded
     * @param before   the content the save replaced, or {@code null} for a document the save created
     * @param after    the content the save stored
     * @param kind     why the content changed
     * @param user     the person who saved, or {@code null} for a change the server made itself, which no person's
     *                 edit continues and no person undoes as their own
     * @param at       the time of the save, the time the document stores
     * @return the number of leaves recorded, whether as new rows, merged into a row or removing a reverted row
     * @throws NullPointerException if an argument other than {@code before} is {@code null}
     */
    public int record(@NotNull final DocumentEntity document,
                      @Nullable final JsonNode before,
                      @NotNull final JsonNode after,
                      @NotNull final ContentChangeKind kind,
                      @Nullable final UserEntity user,
                      @NotNull final Instant at) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(after, "after");
        return this.write(document, ContentDiff.between(before, after), kind, user, at);
    }

    /**
     * Records the leaves a save of a document stored in parts changed, part by part.
     *
     * <p>Each piece is the head or one part the save wrote, with its place in the document's whole form (for example
     * {@code /head} or {@code /parts/grid~1a~10,0}) and its content before and after. A piece whose content changed is
     * compared leaf by leaf below its place, as {@link #record} compares a whole document; a piece that was added or
     * removed as a whole is one row at its place, with the whole part as its value, so adding a thousand parts writes a
     * thousand rows, not one per leaf. Parts the save did not write are never read or compared. Merging, bounds and the
     * transaction are those of {@link #record}.
     *
     * @param document the document as stored by the save
     * @param pieces   the head and the parts the save wrote
     * @param kind     why the content changed
     * @param user     the person who saved, or {@code null} for a change the server made itself, which no person's
     *                 edit continues and no person undoes as their own
     * @param at       the time of the save
     * @return the number of leaves recorded, whether as new rows, merged into a row or removing a reverted row
     * @throws NullPointerException if an argument is {@code null}
     */
    public int recordPieces(@NotNull final DocumentEntity document,
                            @NotNull final List<Piece> pieces,
                            @NotNull final ContentChangeKind kind,
                            @Nullable final UserEntity user,
                            @NotNull final Instant at) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(pieces, "pieces");
        final List<ContentDiff.Change> changes = new ArrayList<>();
        for (final Piece piece : pieces) {
            if (piece.before() == null || piece.after() == null) {
                if (!Objects.equals(piece.before(), piece.after())) {
                    changes.add(new ContentDiff.Change(piece.path(), piece.before(), piece.after()));
                }
                continue;
            }
            for (final ContentDiff.Change change : ContentDiff.between(piece.before(), piece.after())) {
                changes.add(new ContentDiff.Change(piece.path() + change.path(), change.before(), change.after()));
            }
        }
        return this.write(document, changes, kind, user, at);
    }

    /**
     * Writes the rows of changed leaves, merging them into a person's recent rows where they continue them.
     *
     * @param document the document as stored by the save
     * @param found    the changed leaves with their full paths
     * @param kind     why the content changed
     * @param user     the person who saved, or {@code null} for a change the server made itself, which no person's
     *                 edit continues and no person undoes as their own
     * @param at       the time of the save
     * @return the number of leaves recorded
     * @throws NullPointerException if {@code kind}, {@code user} or {@code at} is {@code null}
     */
    private int write(@NotNull final DocumentEntity document,
                      @NotNull final List<ContentDiff.Change> found,
                      @NotNull final ContentChangeKind kind,
                      @Nullable final UserEntity user,
                      @NotNull final Instant at) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(at, "at");
        final List<ContentDiff.Change> changes = new ArrayList<>();
        for (final ContentDiff.Change change : found) {
            if (change.path().length() <= MAX_PATH_LENGTH) {
                changes.add(change);
            } else {
                LOG.warn("Document {}: the change of a property whose path has {} characters is not kept in the "
                        + "history, which keeps paths of up to {}", document.id(), change.path().length(),
                        MAX_PATH_LENGTH);
            }
        }
        if (changes.isEmpty()) {
            return 0;
        }
        final Attribution attribution = Attribution.forPerson(user == null ? null : user.id());
        final UUID suggestion = AcceptedSuggestion.current();
        final Map<String, ContentChangeRow> continuable = kind == ContentChangeKind.EDIT
                ? this.continuable(document.id(), changes, at) : Map.of();
        final List<ContentChangeRow> added = new ArrayList<>();
        String others = null;
        for (final ContentDiff.Change change : changes) {
            final Stored old = stored(change.before());
            final Stored current = stored(change.after());
            final ContentChangeRow previous = continuable.get(change.path());
            if (previous != null && continues(previous, document, user, attribution, at)
                    && Objects.equals(suggestion, previous.suggestionId())) {
                if (!reverted(previous, current)) {
                    this.store.continueRow(previous.id(), current.text(), current.size(), document.version(), at);
                    continue;
                }
                if (others == null) {
                    others = this.newestOfOthers(document.id(), attribution, continuable.values());
                }
                if (others.compareTo(previous.id().toString()) < 0) {
                    this.store.delete(previous.id());
                    continue;
                }
            }
            added.add(new ContentChangeRow(UUID.fromString(OrderedIds.next(this.clock)), document.projectId(),
                    document.id(), document.version(), document.dataVersion(), change.path(), old.text(),
                    old.size(), current.text(), current.size(), user == null ? null : user.id(), at, kind,
                    attribution, suggestion));
        }
        this.store.insert(added);
        return changes.size();
    }

    /**
     * Returns the value the history last recorded at a place of a document, whether or not the place still exists:
     * what its last change left, or, if that change removed it, what it had before.
     *
     * @param documentId the document
     * @param place      the place
     * @return the value; empty if nothing was recorded at exactly this place, it was pruned, or its value was too large
     *         to be kept
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<JsonNode> recorded(@NotNull final UUID documentId, @NotNull final DocumentPath place) {
        Objects.requireNonNull(documentId, "documentId");
        String path = ContentPaths.ROOT;
        for (final DocumentPath.Segment segment : Objects.requireNonNull(place, "place").segments()) {
            path = segment.element() ? ContentPaths.element(path, segment.name())
                    : ContentPaths.property(path, segment.name());
        }
        return this.store.newestAt(documentId, path).map(row -> row.newValue() != null ? row.newValue()
                : row.oldValue()).map(MAPPER::readTree);
    }

    /**
     * Returns the id of the row another writer began last in a document.
     *
     * @param documentId  the document
     * @param attribution the agent acting in the save, or {@link Attribution#NONE}
     * @param rows        the rows the save might continue; nothing is looked for that began before all of them
     * @return the id's text, which orders rows by when they began; empty if there is none
     */
    @NotNull
    private String newestOfOthers(@NotNull final UUID documentId,
                                  @NotNull final Attribution attribution,
                                  @NotNull final Collection<ContentChangeRow> rows) {
        // A save takes its time a moment before its row takes its id, so look a little further back.
        final Instant since = rows.stream().map(row -> ContentChangeRow.startedAt(row.id(), row.changedAt()))
                .min(Comparator.naturalOrder()).orElseThrow().minus(COALESCE_WINDOW);
        return this.store.newestOfOthers(documentId, attribution, since).map(UUID::toString).orElse("");
    }

    /**
     * Returns, per changed path, the latest row a save might continue: the newest row of the path within the window.
     *
     * @param documentId the document
     * @param changes    the changes of the save
     * @param at         the time of the save
     * @return the newest recent row per path; paths without one are missing
     */
    @NotNull
    private Map<String, ContentChangeRow> continuable(@NotNull final UUID documentId,
                                                      @NotNull final List<ContentDiff.Change> changes,
                                                      @NotNull final Instant at) {
        final Set<String> paths = new LinkedHashSet<>();
        for (final ContentDiff.Change change : changes) {
            paths.add(change.path());
        }
        final Map<String, ContentChangeRow> newest = new HashMap<>();
        for (final ContentChangeRow row : this.store.recent(documentId, paths, at.minus(COALESCE_WINDOW))) {
            newest.putIfAbsent(row.path(), row);
        }
        return newest;
    }

    /**
     * Tells whether a save continues a row.
     *
     * @param previous the newest row of the path
     * @param document the document as stored by the save
     * @param user        the person who saved, or {@code null} for a change the server made itself, which no
     *                    person's edit continues and no person undoes as their own
     * @param attribution the agent acting for the person in this save, or {@link Attribution#NONE}
     * @param at          the time of the save
     * @return {@code true} if the row is an edit by the same author in the same data version, at most
     *         {@link #COALESCE_WINDOW} before the save and not after it
     */
    private static boolean continues(@NotNull final ContentChangeRow previous,
                                     @NotNull final DocumentEntity document,
                                     @Nullable final UserEntity user,
                                     @NotNull final Attribution attribution,
                                     @NotNull final Instant at) {
        return previous.kind() == ContentChangeKind.EDIT && user != null && user.id().equals(previous.userId())
                && attribution.sameAuthor(previous.attribution())
                && previous.dataVersion() == document.dataVersion() && !at.isBefore(previous.changedAt())
                && !at.isAfter(previous.changedAt().plus(COALESCE_WINDOW));
    }

    /**
     * Tells whether a merged row would end where it started.
     *
     * @param previous the row
     * @param current  the new value
     * @return {@code true} if the row's old value and the new value are both absent or equal kept values
     */
    private static boolean reverted(@NotNull final ContentChangeRow previous, @NotNull final Stored current) {
        if (previous.oldValue() == null || current.text() == null) {
            return previous.oldValue() == null && previous.oldSize() == null && current.text() == null
                    && current.size() == null;
        }
        return MAPPER.readTree(previous.oldValue()).equals(MAPPER.readTree(current.text()));
    }

    /**
     * Converts a value to its stored form.
     *
     * @param value the value, or {@code null} if absent
     * @return the stored form: absent, kept as JSON text, or omitted with its length
     */
    @NotNull
    private static Stored stored(@Nullable final JsonNode value) {
        if (value == null) {
            return Stored.ABSENT;
        }
        final String text = MAPPER.writeValueAsString(value);
        if (text.length() * 3L <= MAX_VALUE_BYTES) {
            return new Stored(text, null);
        }
        final int bytes = text.getBytes(StandardCharsets.UTF_8).length;
        return bytes <= MAX_VALUE_BYTES ? new Stored(text, null) : new Stored(null, bytes);
    }

    /**
     * The head or one part of a document stored in parts, as one save wrote it.
     *
     * @param path   the piece's place in the document's whole form: {@code /head}, or {@code /parts/} and the escaped
     *               key
     * @param before the content before the save, or {@code null} if the part did not exist
     * @param after  the content after the save, or {@code null} if the save removed the part
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Piece(@NotNull String path, @Nullable JsonNode before, @Nullable JsonNode after) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Piece {
            Objects.requireNonNull(path, "path");
        }
    }

    /**
     * One side of a row as stored.
     *
     * @param text the JSON text, or {@code null} if absent or omitted
     * @param size the UTF-8 length of an omitted value, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Stored(@Nullable String text, @Nullable Integer size) {

        /**
         * An absent value.
         */
        static final Stored ABSENT = new Stored(null, null);
    }
}
