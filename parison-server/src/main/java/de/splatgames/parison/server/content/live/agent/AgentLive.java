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

package de.splatgames.parison.server.content.live.agent;

import de.splatgames.parison.server.common.actor.Actor;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Submits an agent's operations on a document as a live participant.
 *
 * <p>The agent joins the document's session if it is not in it yet, and shows in its presence for two minutes after
 * its last operation (see {@link AgentPresence}); each operation passes the checks a person's would, for the agent's
 * access, and is broadcast to the other participants naming the agent.
 *
 * <h2>Order and refusals</h2>
 *
 * <p>The operations apply one after the other, each on its own and each atomic: an object operation whose
 * {@code base} no longer matches is refused with {@code conflict} as a person's would be, and painted tiles are the
 * last writer's as between people, with the participant painted over told so. The first refused operation stops the
 * rest, which come back refused with the reason {@code skipped}, so an agent never builds on a step that failed.
 * What applied before the refusal stays applied: a caller that needs several changes as one unit sends them as one
 * operation, such as one {@code grid.set} with every cell. A document the agent cannot read, or that does not exist,
 * refuses every operation with {@code not-found}; one it may only read with {@code read-only}.
 *
 * <h2>One call as one unit</h2>
 *
 * <p>{@link #together} stores a call's operations on several documents in the call's own transaction instead: the
 * operations are checked and written as {@link #submit} would, but nobody hears of them until the transaction
 * committed, and then all of them are broadcast in the order stored. A call that rolls back leaves neither a stored
 * nor a broadcast operation.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SubmittedOp
 */
public interface AgentLive {

    /**
     * Submits operations on a document.
     *
     * @param actor      the agent and its person
     * @param documentId the document
     * @param ops        the operations, applied in order
     * @return what became of each operation
     * @throws IllegalArgumentException if {@code actor} has no agent
     */
    @NotNull
    LiveSubmitResult submit(@NotNull final Actor actor,
                            @NotNull final UUID documentId,
                            @NotNull final List<SubmittedOp> ops);

    /**
     * Runs a call whose operations on some documents are stored in the call's own transaction and broadcast only once
     * it committed.
     *
     * <p>The agent joins every document first, as {@link #submit} does. Then the documents' live operations are held
     * back for the whole call, so no person's operation on them lands between the call's, and {@code work} runs: it
     * opens the transaction, stores operations through the {@link Staging} it is given and commits or rolls back. If
     * the transaction committed, every stored operation is broadcast to the documents' other participants in the
     * order stored, naming the agent; if it rolled back, none is. Call it outside any transaction.
     *
     * @param <T>         what the work returns
     * @param actor       the agent and its person
     * @param documentIds the documents whose operations the call stores
     * @param work        the call
     * @return what the work returned
     * @throws IllegalArgumentException if {@code actor} has no agent
     */
    @Nullable
    <T> T together(@NotNull final Actor actor,
                   @NotNull final Collection<UUID> documentIds,
                   @NotNull final Function<Staging, T> work);

    /**
     * Stores the operations of a call run by {@link #together}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Staging {

        /**
         * Stores one operation in the transaction active on this thread, without broadcasting it.
         *
         * @param documentId the document, one of the call's
         * @param op         the operation
         * @return what the sender's acknowledgment would carry, such as the cells a set left, or {@code null}
         * @throws de.splatgames.parison.server.content.live.service.LiveRefused if the operation is refused, with
         *                                                                       the reason a nack would name; the
         *                                                                       caller rolls the transaction back
         * @throws IllegalStateException                                         if no transaction is active
         */
        @Nullable
        JsonNode store(@NotNull final UUID documentId, @NotNull final SubmittedOp op);
    }
}
