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

package de.splatgames.parison.server.content.live.service;

import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Validates and applies the operations of one kind that clients send on the live channel.
 *
 * <p>Every Spring bean of this type handles the kind it names; two beans of one kind fail the start. The hub calls
 * {@link #handle(LiveOp)} with the document's operations serialized, but not under the stream's monitor, so the
 * operations of one document reach their handler one at a time, in the order of the sequence numbers they receive
 * when accepted, while presence and joins go on. A handler should still be quick, since the document's next
 * operations wait for it; one
 * that throws rejects the operation with the reason {@code failed}. Before the call the hub has checked that the
 * sender may change the document and that the payload is within the size limit.
 *
 * <p>A handler may also take part in a {@link LiveBatch}, where an agent's call stores several operations in one
 * transaction of the caller and the hub broadcasts them only once that transaction committed: it then implements
 * {@link #store(LiveOp, Map)}, which writes in the caller's transaction and answers nobody, and keeps whatever it holds
 * in memory for the stored operation out of sight until {@link Stored#committed()}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiveVerdict
 */
public interface LiveOpHandler {

    /**
     * Returns the kind of operation handled.
     *
     * @return the kind: lower-case letters, digits, dots and hyphens, starting with a letter, at most 64 characters
     */
    @NotNull
    String kind();

    /**
     * Validates and applies one operation.
     *
     * @param op the operation
     * @return the verdict
     */
    @NotNull
    LiveVerdict handle(@NotNull final LiveOp op);

    /**
     * Answers an operation the hub knows to have landed, which its sender sends again because the answer was lost.
     *
     * <p>The answer tells the sender what holds now: where others may have changed since what the first answer
     * carried, it carries the current state. The default knows nothing, and the sender gets the first answer as far as
     * the stream still keeps it. Called like {@link #handle}, with the document's operations serialized.
     *
     * @param op the operation
     * @return a {@linkplain LiveVerdict#repeated repeat}, a refusal for an answer that cannot be told now, or
     *     {@code null} if the handler keeps no answers
     */
    @Nullable
    default LiveVerdict landed(@NotNull final LiveOp op) {
        return null;
    }

    /**
     * Stores one operation in the caller's transaction, without answering or telling anyone.
     *
     * <p>The caller holds the document's apply lock and runs a transaction that may store more operations, on this
     * document and others, and may still roll back. The handler therefore writes only through that transaction and
     * changes nothing it keeps in memory that others read; what it would change is done by
     * {@link Stored#committed()}, which the hub calls once the transaction committed and before it broadcasts the
     * operation. State the handler builds while it stores, such as an index read inside the transaction, belongs to
     * the call: it goes into {@code call}, which the hub keeps for the call's operations of every kind and drops with
     * it.
     *
     * <p>The default refuses, for kinds that are not stored this way.
     *
     * @param op   the operation
     * @param call what the handlers keep for the call, by a key each handler chooses
     * @return the stored operation, to be published after the commit
     * @throws LiveRefused                   if the operation is refused; the caller rolls its transaction back
     * @throws UnsupportedOperationException if the kind is not stored in a caller's transaction
     */
    @NotNull
    default Stored store(@NotNull final LiveOp op, @NotNull final Map<Object, Object> call) {
        throw new UnsupportedOperationException("Operations of the kind " + this.kind() + " are not stored in a "
                + "caller's transaction");
    }

    /**
     * Tells the handler that the hub dropped a document's stream because nobody had it open for a while, so the
     * handler can drop what it keeps in memory for it. Called without any lock; does nothing by default.
     *
     * @param documentId the document
     */
    default void retired(@NotNull final UUID documentId) {
        // Handlers that keep nothing per document need not react.
    }

    /**
     * An operation stored in a caller's transaction, not yet broadcast.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    interface Stored {

        /**
         * Returns what the sender's acknowledgment would carry, known as soon as the operation is stored.
         *
         * @return the echo, or {@code null} for none
         */
        @Nullable
        JsonNode echo();

        /**
         * Brings what the handler keeps in memory up to the stored operation, once the caller's transaction
         * committed, and returns the verdict the hub broadcasts.
         *
         * @return the verdict; always accepted
         */
        @NotNull
        LiveVerdict committed();
    }
}
