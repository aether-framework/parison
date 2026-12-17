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

import de.splatgames.parison.server.common.actor.AgentRef;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;

/**
 * The live operations of one agent call, stored in the call's own transaction and broadcast only after it committed.
 *
 * <p>{@link LiveHub#together} hands a batch to the call while it holds the apply locks of the call's documents, so no
 * person's operation on those documents is validated, stored or sequenced between the call's operations. Every
 * {@link #store} runs the operation's handler inside the transaction active on the calling thread and remembers the
 * stored operation; nothing is sent to anyone yet. Once the transaction committed and the call's work returned, the
 * hub publishes the remembered operations in the order they were stored, each with its sequence number, to every
 * subscriber, as if each had come over the live channel at that moment. A transaction that rolled back publishes
 * nothing, so open browsers and the hub's memory never show an operation that is not stored.
 *
 * <p>One batch serves one transaction: every {@link #store} of a batch must run in the same transaction, and a
 * batch whose transaction ended takes no more operations. A batch is used by one thread, the one running the call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LiveHub#together
 */
public final class LiveBatch {

    /**
     * The hub that stores and publishes the operations.
     */
    @NotNull
    private final LiveHub hub;

    /**
     * The agent's connection.
     */
    @NotNull
    private final LiveConnection connection;

    /**
     * The agent with its tool call.
     */
    @NotNull
    private final AgentRef agent;

    /**
     * The stream of every document of the call whose apply lock the hub holds, by document; {@code null} for a
     * document nobody had open when the call began, whose operations are refused as not subscribed.
     */
    @NotNull
    private final Map<UUID, DocumentStream> streams;

    /**
     * What the handlers keep for the call.
     */
    @NotNull
    private final Map<Object, Object> call = new HashMap<>();

    /**
     * The stored operations in order.
     */
    @NotNull
    private final List<Pending> pending = new ArrayList<>();

    /**
     * Whether a synchronization watches the batch's transaction.
     */
    private boolean watching;

    /**
     * Whether the batch's transaction ended, committed or not.
     */
    private boolean ended;

    /**
     * Whether the batch's transaction committed.
     */
    private boolean committed;

    /**
     * Whether the hub took the batch back.
     */
    private boolean closed;

    /**
     * Creates a batch.
     *
     * @param hub        the hub
     * @param connection the agent's connection
     * @param agent      the agent
     * @param streams    the locked streams by document, {@code null} for a document without one
     */
    LiveBatch(@NotNull final LiveHub hub,
              @NotNull final LiveConnection connection,
              @NotNull final AgentRef agent,
              @NotNull final Map<UUID, DocumentStream> streams) {
        this.hub = hub;
        this.connection = connection;
        this.agent = agent;
        this.streams = streams;
    }

    /**
     * Stores one operation in the transaction active on this thread, as the agent, without broadcasting it.
     *
     * <p>The operation passes the checks a submitted one passes: the agent must have the document open with the right
     * to change it, the payload must be within the size limit and of a known kind, and the kind's handler must
     * accept it. A refused operation throws; the operations stored before stay in the transaction, which the caller
     * rolls back to keep none of them.
     *
     * @param documentId the document, one of the call's documents
     * @param kind       the operation's kind
     * @param data       the operation's payload
     * @return what the sender's acknowledgment would carry, such as the cells a set left, or {@code null} for nothing
     * @throws LiveRefused              if the operation is refused, with the reason a nack would name
     * @throws IllegalArgumentException if the document is not one of the call's documents
     * @throws IllegalStateException    if no transaction with synchronization is active, or the batch's transaction
     *                                  ended or the hub took the batch back
     * @throws NullPointerException     if an argument is {@code null}
     */
    @Nullable
    public JsonNode store(@NotNull final UUID documentId, @NotNull final String kind, @NotNull final JsonNode data) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(data, "data");
        if (this.closed || this.ended) {
            throw new IllegalStateException("The batch's transaction ended; a new call takes a new batch");
        }
        if (!this.streams.containsKey(documentId)) {
            throw new IllegalArgumentException("The document " + documentId + " is not one of the call's documents");
        }
        if (!TransactionSynchronizationManager.isSynchronizationActive()) {
            throw new IllegalStateException("A batch stores its operations inside a transaction");
        }
        if (!this.watching) {
            TransactionSynchronizationManager.registerSynchronization(new Watch(this));
            this.watching = true;
        }
        final Pending stored = this.hub.stage(this.connection, this.agent, documentId, this.streams.get(documentId),
                kind, data, this.call);
        this.pending.add(stored);
        return stored.stored().echo();
    }

    /**
     * Returns the agent's connection.
     *
     * @return the connection
     */
    @NotNull
    LiveConnection connection() {
        return this.connection;
    }

    /**
     * Returns the stored operations, to be published once committed.
     *
     * @return the operations in the order stored
     */
    @NotNull
    @Unmodifiable
    List<Pending> pending() {
        return Collections.unmodifiableList(this.pending);
    }

    /**
     * Tells whether the batch's transaction committed.
     *
     * @return {@code true} once it committed
     */
    boolean committed() {
        return this.committed;
    }

    /**
     * Takes the batch back from the call; it stores nothing more.
     */
    void close() {
        this.closed = true;
    }

    /**
     * Learns how the batch's transaction ended.
     *
     * @param status the status, as {@link TransactionSynchronization#afterCompletion(int)} names it
     */
    void ended(final int status) {
        this.ended = true;
        this.committed = status == TransactionSynchronization.STATUS_COMMITTED;
    }

    /**
     * One operation stored in the batch's transaction.
     *
     * @param documentId the document
     * @param stream     the document's stream, whose apply lock the hub holds
     * @param id         the operation's id
     * @param kind       the operation's kind
     * @param stored     the handler's stored operation
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Pending(@NotNull UUID documentId,
                   @NotNull DocumentStream stream,
                   @NotNull String id,
                   @NotNull String kind,
                   @NotNull LiveOpHandler.Stored stored) {
    }

    /**
     * Tells the batch how its transaction ended.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Watch implements TransactionSynchronization {

        /**
         * The batch.
         */
        @NotNull
        private final LiveBatch batch;

        /**
         * Creates the watch.
         *
         * @param batch the batch
         */
        Watch(@NotNull final LiveBatch batch) {
            this.batch = batch;
        }

        /**
         * Tells the batch how the transaction ended.
         *
         * @param status the status
         */
        @Override
        public void afterCompletion(final int status) {
            this.batch.ended(status);
        }
    }
}
