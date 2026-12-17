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

package de.splatgames.parison.server.content.live.parts;

import de.splatgames.parison.server.common.actor.AcceptedSuggestion;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.parts.LivePartsEdit;
import de.splatgames.parison.server.content.document.service.parts.PartedDocument;
import de.splatgames.parison.server.content.document.service.parts.PartedStorage;
import de.splatgames.parison.server.content.history.service.StrokeJournal;
import de.splatgames.parison.server.content.live.persistence.LandedOperations;
import de.splatgames.parison.server.content.live.service.LiveOp;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import java.time.Clock;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.NullNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Applies the live operations on grids and object sets to the stored parts of a document, durably, in one transaction
 * with their stroke journal entry.
 *
 * <p>Each operation is one save under the document's row lock: its parts are read in the current data version,
 * changed, checked with the kinds' codecs and the module's rule, and written; the document's version rises by one.
 * The transaction commits before {@link #apply} returns, so the live channel acknowledges an operation only once it is
 * stored, and a restart loses nothing that was acknowledged. Access is checked again for every operation, as for a
 * save.
 *
 * <p>The same transaction notes that the operation landed ({@link LandedOperations}), also where it changed nothing.
 * One sent again therefore changes nothing and is answered as the first time, whatever happened to its cells since.
 *
 * <p>The class is thread-safe; the live channel calls it for one document at a time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PartOpHandler
 */
@Service
public class PartOps {

    /**
     * Sets cells of a grid layer: a slice of a stroke.
     */
    public static final String GRID_SET = "grid.set";

    /**
     * Fills a rectangle of a grid layer with one value.
     */
    public static final String GRID_FILL = "grid.fill";

    /**
     * Clears a rectangle of a grid layer.
     */
    public static final String GRID_CLEAR = "grid.clear";

    /**
     * Creates an object.
     */
    public static final String OBJECTS_CREATE = "objects.create";

    /**
     * Changes properties of an object.
     */
    public static final String OBJECTS_UPDATE = "objects.update";

    /**
     * Moves an object's anchor.
     */
    public static final String OBJECTS_MOVE = "objects.move";

    /**
     * Deletes an object. The payload's optional {@code with} lists the stable ids of the other objects of the document
     * the same group deletes, such as a selection or a cut; their own references to the object do not keep it.
     */
    public static final String OBJECTS_DELETE = "objects.delete";

    /**
     * Every kind handled.
     */
    public static final List<String> KINDS = List.of(GRID_SET, GRID_FILL, GRID_CLEAR, OBJECTS_CREATE, OBJECTS_UPDATE,
            OBJECTS_MOVE, OBJECTS_DELETE);

    /**
     * Applies the edits.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Finds the acting account.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Records the strokes.
     */
    @NotNull
    private final StrokeJournal journal;

    /**
     * Where objects were found last.
     */
    @NotNull
    private final ObjectPlaces places;

    /**
     * Remembers which stroke wrote each cell.
     */
    @NotNull
    private final CellWriters writers;

    /**
     * Remembers which operations landed.
     */
    @NotNull
    private final LandedOperations landed;

    /**
     * The source of the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param documents applies the edits
     * @param users     finds the acting account
     * @param journal   records the strokes
     * @param places    where objects were found last
     * @param writers   remembers which stroke wrote each cell
     * @param landed    remembers which operations landed
     * @param clock     the source of the time
     * @throws NullPointerException if an argument is {@code null}
     */
    public PartOps(@NotNull final DocumentService documents,
                   @NotNull final UserRepository users,
                   @NotNull final StrokeJournal journal,
                   @NotNull final ObjectPlaces places,
                   @NotNull final CellWriters writers,
                   @NotNull final LandedOperations landed,
                   @NotNull final Clock clock) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.users = Objects.requireNonNull(users, "users");
        this.journal = Objects.requireNonNull(journal, "journal");
        this.places = Objects.requireNonNull(places, "places");
        this.writers = Objects.requireNonNull(writers, "writers");
        this.landed = Objects.requireNonNull(landed, "landed");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Applies one operation and records its stroke, in one transaction.
     *
     * @param op the operation, of one of the {@link #KINDS}
     * @return what was applied: the payload for the other subscribers and what the in-memory trackers need
     * @throws LivePartsEdit.Rejection with the reason the client receives, if the operation is refused
     * @throws ApiException if the access rules or the document refuse it
     * @throws NullPointerException     if {@code op} is {@code null}
     */
    @NotNull
    @Transactional
    public Applied apply(@NotNull final LiveOp op) {
        final Applied applied = this.apply(op, this.places);
        if (applied.target() != null) {
            // The commit may report a failure although it went through; the next edit then finds out.
            this.writers.unconfirmed(op, applied);
        }
        return applied;
    }

    /**
     * Records the writers of an earlier grid edit whose commit was not confirmed, if it landed, within an edit of the
     * document, whose row lock decides every commit under way.
     *
     * @param documentId the document
     * @param version    the document's version now
     */
    private void confirm(@NotNull final UUID documentId, final long version) {
        final CellWriters.Unconfirmed edit = this.writers.unconfirmed(documentId);
        if (edit == null) {
            return;
        }
        final LiveOp op = edit.op();
        if (op.id() == null ? version > edit.applied().before()
                : this.landed.find(documentId, op.participant(), op.id()).isPresent()) {
            this.writers.landed(op, edit.applied());
        } else {
            this.writers.confirm(documentId);
        }
    }

    /**
     * Applies one operation and records its stroke, in the current transaction or one of its own, with the index of
     * object places to use: an {@linkplain ObjectPlaces#overlay() overlay} when the transaction stores more and may
     * still roll back.
     *
     * @param op     the operation, of one of the {@link #KINDS}
     * @param places the index of object places
     * @return what was applied: the payload for the other subscribers and what the in-memory trackers need
     * @throws LivePartsEdit.Rejection with the reason the client receives, if the operation is refused
     * @throws ApiException            if the access rules or the document refuse it
     * @throws NullPointerException    if an argument is {@code null}
     */
    @NotNull
    @Transactional
    public Applied apply(@NotNull final LiveOp op, @NotNull final ObjectPlaces places) {
        Objects.requireNonNull(op, "op");
        Objects.requireNonNull(places, "places");
        final UserEntity user = this.users.findById(op.by().id()).orElseThrow(() ->
                new LivePartsEdit.Rejection("not-found"));
        final String defaultStroke = UUID.randomUUID().toString();
        final long[] before = {-1};
        final Applied[] earlier = {null};
        if (op.kind().startsWith("grid.")) {
            final GridOp grid = GridOp.parse(op.kind(), op.data(), defaultStroke);
            final PartedDocument.Saved saved = this.documents.applyLive(op.projectId(), op.documentId(), user,
                    context -> {
                        before[0] = context.version();
                        this.confirm(op.documentId(), before[0]);
                        earlier[0] = this.repeat(op, context, places);
                        return earlier[0] != null ? Map.of() : grid.apply(context,
                                named -> this.writers.strokes(op.documentId(), grid.target(), named),
                                named -> this.writers.painters(op.documentId(), grid.target(), named), op.late());
                    });
            if (earlier[0] != null) {
                return earlier[0];
            }
            final int[] cells = grid.changedCells();
            if (saved.document().version() != before[0]) {
                this.journal.record(saved.document(), user, grid.slice(), this.clock.instant());
            }
            final ObjectNode data = grid.payload();
            data.put("rev", saved.document().version());
            final Applied applied = new Applied(data, grid.echo(), grid.target(), cells, null, null, null, before[0],
                    saved.document().version());
            applied.written = grid.writtenCells();
            applied.undone = grid.undone();
            applied.mark = grid.mark();
            this.remember(op, applied.echo());
            return applied;
        }
        final ObjectOp object = ObjectOp.parse(op.kind(), op.data(), defaultStroke);
        if (op.agent() != null || AcceptedSuggestion.current() != null
                || ActingAs.bound().map(Actor::isAgent).orElse(false)) {
            object.requireNamedBase();
        }
        final PartedDocument.Saved saved = this.documents.applyLive(op.projectId(), op.documentId(), user,
                context -> {
                    before[0] = context.version();
                    // Once this edit raises the version, it no longer tells whether an earlier grid edit landed.
                    this.confirm(op.documentId(), before[0]);
                    earlier[0] = this.repeat(op, context, places);
                    return earlier[0] != null ? Map.of() : object.apply(context, places, op.documentId());
                });
        if (earlier[0] != null) {
            return earlier[0];
        }
        if (saved.document().version() != before[0]) {
            this.journal.record(saved.document(), user, object.slice(), this.clock.instant());
        }
        final ObjectNode data = object.payload();
        data.put("rev", saved.document().version());
        final String to = object.to();
        JsonNode stored = NullNode.getInstance();
        if (to != null) {
            for (final PartedDocument.Part part : saved.parts()) {
                if (part.key().equals(to) && part.content() != null) {
                    stored = PartedStorage.parse(part.content()).path(object.id());
                }
            }
            data.set("object", stored);
        }
        final ObjectNode echo = JsonNodeFactory.instance.objectNode();
        echo.set("object", stored);
        // Whoever repeats an object edit is told the object as it is then; only cells need the first answer.
        this.remember(op, null);
        return new Applied(data, echo, null, new int[0], object.id(), object.prefix(), to, before[0],
                saved.document().version());
    }

    /**
     * Finds an operation that landed before, under the document's row lock, so one whose commit is still under way is
     * decided.
     *
     * @param op the operation
     * @return the outcome with what its sender is told again: what it was told then for cells, the object as it is now
     *     for an object edit; {@code null} if it did not land or cannot be repeated
     * @throws LivePartsEdit.Rejection if the operation is not valid or its sender is gone
     * @throws ApiException            if the access rules refuse it
     */
    @Nullable
    @Transactional
    public Applied landed(@NotNull final LiveOp op) {
        if (op.id() == null) {
            return null;
        }
        final UserEntity user = this.users.findById(op.by().id()).orElseThrow(() ->
                new LivePartsEdit.Rejection("not-found"));
        final Applied[] earlier = {null};
        this.documents.applyLive(op.projectId(), op.documentId(), user, context -> {
            this.confirm(op.documentId(), context.version());
            earlier[0] = this.repeat(op, context, this.places);
            return Map.of();
        });
        return earlier[0];
    }

    /**
     * Finds an operation that landed before, within an edit of the document.
     *
     * @param op      the operation
     * @param context the document
     * @param places  the index of object places
     * @return the outcome as {@link #landed} gives it, or {@code null}
     */
    @Nullable
    private Applied repeat(@NotNull final LiveOp op,
                           @NotNull final LivePartsEdit.Context context,
                           @NotNull final ObjectPlaces places) {
        final String answer = op.id() == null ? null : this.landed.find(op.documentId(), op.participant(), op.id())
                .orElse(null);
        if (answer == null) {
            return null;
        }
        if (op.kind().startsWith("grid.")) {
            return Applied.repeated(PartedStorage.parse(answer) instanceof final ObjectNode echo ? echo : null);
        }
        // Others may have changed or deleted the object since: what it was then would hide that from the sender.
        final ObjectNode echo = JsonNodeFactory.instance.objectNode();
        echo.set("object", ObjectOp.parse(op.kind(), op.data(), UUID.randomUUID().toString())
                .current(context, places, op.documentId()));
        return Applied.repeated(echo);
    }

    /**
     * Remembers that an operation landed, in the transaction that stored it.
     *
     * @param op   the operation
     * @param echo what its sender is told when it repeats it, or {@code null}
     */
    private void remember(@NotNull final LiveOp op, @Nullable final ObjectNode echo) {
        if (op.id() != null) {
            this.landed.insert(op.documentId(), op.participant(), op.id(), this.clock.instant(),
                    echo == null ? "null" : echo.toString());
        }
    }

    /**
     * Reads a text property of a payload.
     *
     * @param data the payload
     * @param name the property
     * @return the text, or {@code null} if it is missing or no text
     */
    @Nullable
    static String text(@NotNull final JsonNode data, @NotNull final String name) {
        final JsonNode node = data.get(name);
        return node == null || !node.isString() ? null : node.stringValue();
    }

    /**
     * Reads the stroke id of a payload.
     *
     * @param data          the payload
     * @param defaultStroke the stroke id when the payload names none
     * @return the stroke id
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if the payload names an invalid one
     */
    @NotNull
    static String stroke(@NotNull final JsonNode data, @NotNull final String defaultStroke) {
        final JsonNode node = data.get("stroke");
        if (node == null || node.isNull()) {
            return defaultStroke;
        }
        final String stroke = node.isString() ? node.stringValue() : null;
        if (!StrokeJournal.isStrokeId(stroke)) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        return Objects.requireNonNull(stroke);
    }

    /**
     * Reads a bounded integer of a payload.
     *
     * @param node    the JSON value
     * @param minimum the smallest valid value
     * @param maximum the largest valid value
     * @return the value
     * @throws LivePartsEdit.Rejection with the reason {@code invalid} if it is no integer in range
     */
    static int integer(@Nullable final JsonNode node, final int minimum, final int maximum) {
        if (node == null || !node.isIntegralNumber() || !node.canConvertToLong() || node.longValue() < minimum
                || node.longValue() > maximum) {
            throw new LivePartsEdit.Rejection("invalid");
        }
        return (int) node.longValue();
    }

    /**
     * What one operation applied.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Applied {

        /**
         * The payload the other subscribers receive.
         */
        @NotNull
        private final ObjectNode data;

        /**
         * What only the sender's acknowledgment carries, or {@code null}.
         */
        @Nullable
        private final ObjectNode echo;

        /**
         * The key prefix of the object's layer, or {@code null} for a grid edit.
         */
        @Nullable
        private final String prefix;

        /**
         * The document's version before the edit.
         */
        private final long before;

        /**
         * The document's version after the edit; equal to {@link #before} when nothing changed.
         */
        private final long after;

        /**
         * The grid kind and layer written, or {@code null} for an object edit.
         */
        @Nullable
        private final String target;

        /**
         * The grid cells whose value changed, two ints each.
         */
        @NotNull
        private final int[] cells;

        /**
         * The grid cells written, also those whose value stayed the same, as {@link GridOp#writtenCells} gives them.
         */
        @NotNull
        private int[] written = new int[0];

        /**
         * The marks of the strokes taken back, as {@link GridOp#undone} gives them.
         */
        @NotNull
        private int[] undone = new int[0];

        /**
         * The mark the written cells carry from now on; set for a grid edit.
         */
        private int mark;

        /**
         * Whether the operation had landed before and changed nothing now.
         */
        private boolean repeated;

        /**
         * The object edited, or {@code null} for a grid edit.
         */
        @Nullable
        private final String objectId;

        /**
         * The bucket the object is stored in now.
         */
        @Nullable
        private final String bucket;

        /**
         * Creates the outcome.
         *
         * @param data     the payload the other subscribers receive, with the document's version as {@code rev}
         * @param echo     what only the sender's acknowledgment carries, or {@code null}
         * @param target   the grid kind and layer written, or {@code null} for an object edit
         * @param cells    the grid cells whose value changed, two ints each; taken over, not copied
         * @param objectId the object edited, or {@code null} for a grid edit
         * @param prefix   the key prefix of the object's layer, or {@code null} for a grid edit
         * @param bucket   the bucket the object is stored in now, or {@code null} after a deletion or for a grid edit
         * @param before   the document's version before the edit
         * @param after    the document's version after the edit
         */
        Applied(@NotNull final ObjectNode data,
                @Nullable final ObjectNode echo,
                @Nullable final String target,
                @NotNull final int[] cells,
                @Nullable final String objectId,
                @Nullable final String prefix,
                @Nullable final String bucket,
                final long before,
                final long after) {
            this.data = data;
            this.echo = echo;
            this.prefix = prefix;
            this.before = before;
            this.after = after;
            this.target = target;
            this.cells = cells;
            this.objectId = objectId;
            this.bucket = bucket;
        }

        /**
         * Creates the outcome of an operation that had landed before.
         *
         * @param echo what its sender is told again, or {@code null}
         * @return the outcome, which changed nothing
         */
        @NotNull
        static Applied repeated(@Nullable final ObjectNode echo) {
            final Applied applied = new Applied(JsonNodeFactory.instance.objectNode(), echo, null, new int[0], null,
                    null, null, 0, 0);
            applied.repeated = true;
            return applied;
        }

        /**
         * Tells whether the operation had landed before and changed nothing now.
         *
         * @return {@code true} for a repeat, which only its sender is answered
         */
        boolean isRepeated() {
            return this.repeated;
        }

        /**
         * Returns the payload the other subscribers receive.
         *
         * @return the payload, which the caller may extend
         */
        @NotNull
        public ObjectNode data() {
            return this.data;
        }

        /**
         * Returns what only the sender's acknowledgment carries.
         *
         * @return the echo, or {@code null}
         */
        @Nullable
        public ObjectNode echo() {
            return this.echo;
        }

        /**
         * Returns the key prefix of the object's layer.
         *
         * @return the prefix, or {@code null} for a grid edit
         */
        @Nullable
        public String prefix() {
            return this.prefix;
        }

        /**
         * Returns the document's version before the edit.
         *
         * @return the version
         */
        public long before() {
            return this.before;
        }

        /**
         * Returns the document's version after the edit.
         *
         * @return the version; equal to {@link #before()} when nothing changed
         */
        public long after() {
            return this.after;
        }

        /**
         * Returns the grid kind and layer written.
         *
         * @return the target, or {@code null} for an object edit
         */
        @Nullable
        public String target() {
            return this.target;
        }

        /**
         * Returns the grid cells whose value changed.
         *
         * @return the cells, two ints each: column and row; the array is shared, not copied
         */
        @NotNull
        public int[] cells() {
            return this.cells;
        }

        /**
         * Returns the marks of the strokes taken back.
         *
         * @return the marks, as {@link GridOp#undone} gives them; the array is shared, not copied
         */
        @NotNull
        int[] undone() {
            return this.undone;
        }

        /**
         * Returns the grid cells written, also those whose value stayed the same.
         *
         * @return the cells, as {@link GridOp#writtenCells} gives them; the array is shared, not copied
         */
        @NotNull
        int[] written() {
            return this.written;
        }

        /**
         * Returns the mark the written cells carry from now on.
         *
         * @return the mark, as {@link CellWriters#stamp} takes it
         */
        int mark() {
            return this.mark;
        }

        /**
         * Returns the object edited.
         *
         * @return the object's id, or {@code null} for a grid edit
         */
        @Nullable
        public String objectId() {
            return this.objectId;
        }

        /**
         * Returns the bucket the object is stored in now.
         *
         * @return the bucket's key, or {@code null} after a deletion or for a grid edit
         */
        @Nullable
        public String bucket() {
            return this.bucket;
        }
    }
}
