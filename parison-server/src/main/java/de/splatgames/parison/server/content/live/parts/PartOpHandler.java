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

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.WriteRefused;
import de.splatgames.parison.server.content.document.service.parts.LivePartsEdit;
import de.splatgames.parison.server.content.live.service.LiveOp;
import de.splatgames.parison.server.content.live.service.LiveOpHandler;
import de.splatgames.parison.server.content.live.service.LiveRefused;
import de.splatgames.parison.server.content.live.service.LiveVerdict;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.dao.DataAccessException;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The live channel's handler of one kind of operation on grids or object sets.
 *
 * <p>It lets {@link PartOps} apply and store the operation, turns a refusal into a reason the client receives, and,
 * once the operation is stored, updates what the server remembers in memory: who wrote which cells, for the notice to
 * a person painted over, and the index of objects. The notice goes only to the connections of the person painted
 * over, as a {@code notice} message with the grid kind, layer, stroke, the count and the box of the cells; it is not
 * part of the operation and not kept for catch-up. A grid edit may name in {@code age} how many milliseconds ago it
 * was made, as a stroke painted offline does when it is sent after the reconnect: everyone who wrote one of its cells
 * since then is told as well, however long ago that was. An object edit's acknowledgment carries the object as
 * stored, so its sender shows what everyone else does; a grid edit's carries what each written cell held before. One
 * sent again after it landed carries the same for cells, and the object as it is now, {@code null} once it is gone.
 *
 * <p>Reasons: those of {@link GridOp} and {@link ObjectOp} and the module's rules; {@code not-found} for a document
 * that is gone or out of sight, {@code read-only} for a person who may not change it or a module the project turned
 * off, {@code data-version} and {@code migration-failed} for a document the module cannot change yet,
 * {@code too-large} for a part that would grow beyond its limit, {@code invalid} for content the codec refuses, and
 * {@code busy} for a database that did not answer.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PartOpHandler implements LiveOpHandler {

    /**
     * The kind handled.
     */
    @NotNull
    private final String kind;

    /**
     * Applies the operations.
     */
    @NotNull
    private final PartOps ops;

    /**
     * Remembers the writers of cells.
     */
    @NotNull
    private final CellWriters writers;

    /**
     * Remembers where objects are stored.
     */
    @NotNull
    private final ObjectPlaces places;

    /**
     * Bounds the operations per person.
     */
    @NotNull
    private final OpBudget budget;

    /**
     * Creates a handler.
     *
     * @param kind    the kind, one of {@link PartOps#KINDS}
     * @param ops     applies the operations
     * @param writers remembers the writers of cells
     * @param places  remembers where objects are stored
     * @param budget  bounds the operations per person
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the kind is not one of {@link PartOps#KINDS}
     */
    public PartOpHandler(@NotNull final String kind,
                         @NotNull final PartOps ops,
                         @NotNull final CellWriters writers,
                         @NotNull final ObjectPlaces places,
                         @NotNull final OpBudget budget) {
        this.budget = Objects.requireNonNull(budget, "budget");
        if (!PartOps.KINDS.contains(Objects.requireNonNull(kind, "kind"))) {
            throw new IllegalArgumentException("\"" + kind + "\" is no operation kind on parts");
        }
        this.kind = kind;
        this.ops = Objects.requireNonNull(ops, "ops");
        this.writers = Objects.requireNonNull(writers, "writers");
        this.places = Objects.requireNonNull(places, "places");
    }

    /**
     * Returns the kind handled.
     *
     * @return the kind
     */
    @NotNull
    @Override
    public String kind() {
        return this.kind;
    }

    /**
     * Applies and stores one operation, then updates the writers and places.
     *
     * @param op the operation
     * @return the payload for the others, with the document's version and any notices, the first answer to an
     *     operation that had landed before, or the reason of a refusal
     */
    @NotNull
    @Override
    public LiveVerdict handle(@NotNull final LiveOp op) {
        final PartOps.Applied applied;
        try {
            // A repeat is answered also while the budget is spent: it costs no edit, and its sender waits for it.
            applied = this.budget.take(op.participant()) ? this.ops.apply(op) : this.ops.landed(op);
        } catch (final LivePartsEdit.Rejection rejection) {
            return LiveVerdict.reject(rejection.reason());
        } catch (final ApiException exception) {
            return LiveVerdict.reject(reasonOf(exception));
        } catch (final WriteRefused refused) {
            // The writer's scopes leave out what the operation touches; the place is read-only for them.
            return LiveVerdict.reject("read-only");
        } catch (final CannotCreateTransactionException exception) {
            return LiveVerdict.reject("busy");
        } catch (final DataAccessException | TransactionException exception) {
            return this.afterFailure(op);
        }
        if (applied == null) {
            return LiveVerdict.reject("busy");
        }
        if (applied.isRepeated()) {
            return LiveVerdict.repeated(applied.echo());
        }
        // Committed: what the server keeps in memory follows only now, so a rolled-back edit never shows in it.
        return this.committed(op, applied);
    }

    /**
     * Answers an operation that landed before and is sent again.
     *
     * @param op the operation
     * @return the answer: the first one for cells, the object as it is now for an object edit, nothing for a sender who
     *     may no longer change the document; a refusal as {@code busy} while the database does not answer, or
     *     {@code null} if the operation is not known
     */
    @Nullable
    @Override
    public LiveVerdict landed(@NotNull final LiveOp op) {
        try {
            final PartOps.Applied applied = this.ops.landed(op);
            return applied == null ? null : LiveVerdict.repeated(applied.echo());
        } catch (final LivePartsEdit.Rejection | ApiException | WriteRefused refused) {
            return LiveVerdict.repeated(null);
        } catch (final DataAccessException | TransactionException exception) {
            return LiveVerdict.reject("busy");
        }
    }

    /**
     * Answers an operation whose transaction failed. A connection that breaks during the commit reports a failure
     * although the operation is stored, so the server looks it up before it says that it did not land.
     *
     * @param op the operation
     * @return the repeat of one that landed, or a refusal as {@code busy}; marked as unsure when others may miss it
     */
    @NotNull
    private LiveVerdict afterFailure(@NotNull final LiveOp op) {
        if (op.id() == null) {
            return LiveVerdict.busyUnsure();
        }
        try {
            final PartOps.Applied applied = this.ops.landed(op);
            return applied == null ? LiveVerdict.reject("busy") : LiveVerdict.repeatedUnheard(applied.echo());
        } catch (final RuntimeException stillAway) {
            return LiveVerdict.busyUnsure();
        }
    }

    /**
     * Stores one operation in the caller's transaction; see {@link LiveOpHandler#store}.
     *
     * <p>The operation is applied as {@link #handle} applies it, but its object places are looked up and built in an
     * {@linkplain ObjectPlaces#overlay() overlay} the call's operations share, and the writers of cells and the shared
     * object places follow only in {@link LiveOpHandler.Stored#committed()}. A failure of the database is not turned
     * into a refusal here: it reaches the caller, who decides whether to try the call again.
     *
     * @param op   the operation
     * @param call what the handlers keep for the call
     * @return the stored operation
     * @throws LiveRefused if the operation is refused, with the reason a nack would name
     */
    @NotNull
    @Override
    public Stored store(@NotNull final LiveOp op, @NotNull final Map<Object, Object> call) {
        if (!this.budget.take(op.participant())) {
            throw new LiveRefused("busy");
        }
        final ObjectPlaces overlay = (ObjectPlaces) call.computeIfAbsent(ObjectPlaces.class,
                key -> this.places.overlay());
        final PartOps.Applied applied;
        try {
            applied = this.ops.apply(op, overlay);
        } catch (final LivePartsEdit.Rejection rejection) {
            throw new LiveRefused(rejection.reason());
        } catch (final ApiException exception) {
            throw new LiveRefused(reasonOf(exception), exception.getMessage());
        } catch (final WriteRefused refused) {
            throw new LiveRefused("read-only", refused.getMessage());
        }
        return new StoredOp(this, op, applied);
    }

    /**
     * Brings the writers of cells and the object places up to an operation that committed, and returns its verdict.
     *
     * @param op      the operation
     * @param applied what it stored
     * @return the payload for the others, with the document's version and any notices
     */
    @NotNull
    private LiveVerdict committed(@NotNull final LiveOp op, @NotNull final PartOps.Applied applied) {
        final ObjectNode data = applied.data();
        final String target = applied.target();
        final Map<UUID, JsonNode> notices = new LinkedHashMap<>();
        if (target != null) {
            final String[] split = target.split("/", 2);
            for (final CellWriters.Overwritten overwritten : this.writers.landed(op, applied)) {
                final ObjectNode notice = JsonNodeFactory.instance.objectNode();
                notice.put("part", split[0]);
                notice.put("layer", split.length > 1 ? split[1] : "");
                notice.put("stroke", data.path("stroke").asString());
                notice.put("cells", overwritten.cells());
                notice.put("x", overwritten.minX());
                notice.put("y", overwritten.minY());
                notice.put("width", overwritten.maxX() - overwritten.minX() + 1);
                notice.put("height", overwritten.maxY() - overwritten.minY() + 1);
                notices.put(overwritten.person().participant(), notice);
            }
        }
        final String objectId = applied.objectId();
        final String prefix = applied.prefix();
        if (objectId != null && prefix != null) {
            this.places.update(op.documentId(), prefix, applied.before(), applied.after(), objectId,
                    applied.bucket());
        }
        return LiveVerdict.accept(data, applied.echo(), notices);
    }

    /**
     * Reads how many seconds ago a grid edit was made from its {@code age} in milliseconds.
     *
     * @param data the payload
     * @return the seconds, rounded up; 0 when the payload names no valid age
     */
    static int madeAgo(@NotNull final JsonNode data) {
        final JsonNode age = data.get("age");
        if (age == null || !age.isIntegralNumber() || !age.canConvertToLong() || age.longValue() <= 0) {
            return 0;
        }
        final long millis = age.longValue();
        final long seconds = millis / 1000 + (millis % 1000 == 0 ? 0 : 1);
        return (int) Math.min(CellWriters.MAX_MADE_AGO, seconds);
    }

    /**
     * Drops what the server keeps in memory for a document whose stream retired, and the writers of cells that nobody
     * painted for a day; whoever is back from a time offline by then still learns which cells are their own.
     *
     * @param documentId the document
     */
    @Override
    public void retired(@NotNull final UUID documentId) {
        this.writers.forgetOld();
        this.places.forget(documentId);
    }

    /**
     * Returns a bounded description.
     *
     * @return the kind
     */
    @NotNull
    @Override
    public String toString() {
        return "PartOpHandler[" + this.kind + "]";
    }

    /**
     * Turns a refusal of the document service into a reason.
     *
     * @param exception the refusal
     * @return the reason the client receives
     */
    @NotNull
    static String reasonOf(@NotNull final ApiException exception) {
        final ProblemType type = exception.type();
        if (type == ProblemType.MODULE_MISSING) {
            return "read-only";
        }
        if (type == ProblemType.DATA_VERSION) {
            return "data-version";
        }
        if (type == ProblemType.MIGRATION_FAILED) {
            return "migration-failed";
        }
        return switch (exception.status().value()) {
            case 404 -> "not-found";
            case 401, 403 -> "read-only";
            case 413 -> "too-large";
            case 400, 422 -> "invalid";
            default -> "failed";
        };
    }

    /**
     * An operation stored in a caller's transaction, published by the hub after the commit.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class StoredOp implements Stored {

        /**
         * The handler that stored it.
         */
        @NotNull
        private final PartOpHandler handler;

        /**
         * The operation.
         */
        @NotNull
        private final LiveOp op;

        /**
         * What it stored.
         */
        @NotNull
        private final PartOps.Applied applied;

        /**
         * Creates the stored operation.
         *
         * @param handler the handler that stored it
         * @param op      the operation
         * @param applied what it stored
         */
        StoredOp(@NotNull final PartOpHandler handler,
                 @NotNull final LiveOp op,
                 @NotNull final PartOps.Applied applied) {
            this.handler = handler;
            this.op = op;
            this.applied = applied;
        }

        /**
         * Returns what the sender's acknowledgment carries.
         *
         * @return the echo, or {@code null} for none
         */
        @Nullable
        @Override
        public JsonNode echo() {
            return this.applied.echo();
        }

        /**
         * Updates the writers of cells and the object places, after the commit.
         *
         * @return the accepting verdict
         */
        @NotNull
        @Override
        public LiveVerdict committed() {
            return this.handler.committed(this.op, this.applied);
        }
    }
}
