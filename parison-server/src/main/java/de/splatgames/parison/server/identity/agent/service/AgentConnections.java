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

package de.splatgames.parison.server.identity.agent.service;

import de.splatgames.parison.server.common.actor.Actor;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Keeps the agent connections: creates them on consent, lists, changes, revokes and expires them.
 *
 * <p>Implementations are thread-safe and record connecting, changing and revoking in the security log.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AgentConnection
 */
public interface AgentConnections {

    /**
     * Creates a connection from the person's consent.
     *
     * @param request what the person consented to
     * @return the new connection
     */
    @NotNull
    AgentConnection connect(@NotNull final ConnectionRequest request);

    /**
     * Finds a connection, revoked or not.
     *
     * @param id the connection's id
     * @return the connection, or empty if there is none
     */
    @NotNull
    Optional<AgentConnection> find(@NotNull final UUID id);

    /**
     * Returns a person's connections.
     *
     * @param personId the person
     * @return the connections, newest first, revoked ones included
     */
    @NotNull
    @Unmodifiable
    List<AgentConnection> of(@NotNull final UUID personId);

    /**
     * Returns one page of every connection, for administrators.
     *
     * @param by     who asks; an administrator
     * @param cursor the cursor of the page, or {@code null} for the first
     * @param limit  the most connections on the page
     * @return the page
     */
    @NotNull
    ConnectionPage all(@NotNull final Actor by, @Nullable final String cursor, final int limit);

    /**
     * Changes a connection.
     *
     * @param by     who changes it; its person
     * @param id     the connection
     * @param change what changes
     * @return the changed connection
     */
    @NotNull
    AgentConnection change(@NotNull final Actor by, @NotNull final UUID id, @NotNull final ConnectionChange change);

    /**
     * Revokes a connection, with its optional follow-ups.
     *
     * @param by                who revokes; its person or an administrator
     * @param id                the connection
     * @param undo              whether to undo everything the agent did, as far as nobody built on it
     * @param rejectSuggestions whether to reject the agent's open suggestions
     * @return what revoking did
     */
    @NotNull
    RevokeResult revoke(@NotNull final Actor by,
                        @NotNull final UUID id,
                        final boolean undo,
                        final boolean rejectSuggestions);

    /**
     * Records that a connection made a call.
     *
     * @param id the connection
     * @param at when
     */
    void touch(@NotNull final UUID id, @NotNull final Instant at);

    /**
     * Expires the connections unused for longer than the configured time, whose person was told before.
     *
     * @param now the current time
     * @return how many connections expired
     */
    int expireUnused(@NotNull final Instant now);
}
