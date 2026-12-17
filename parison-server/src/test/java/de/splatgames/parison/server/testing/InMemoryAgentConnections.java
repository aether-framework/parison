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

package de.splatgames.parison.server.testing;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionChange;
import de.splatgames.parison.server.identity.agent.service.ConnectionPage;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.identity.agent.service.RevokeResult;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Keeps agent connections in memory, for tests of signing agents in that need connections without their storage.
 *
 * <p>Connecting, finding, changing and revoking behave as the contract of {@link AgentConnections} says; nothing is
 * recorded in the security log, nothing is undone, and expiry never expires anything. Revoking is also offered
 * directly ({@link #revokeNow(UUID)}), so a test can revoke without an actor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class InMemoryAgentConnections implements AgentConnections {

    /**
     * The connections by id.
     */
    @NotNull
    private final Map<UUID, AgentConnection> connections = new ConcurrentHashMap<>();

    /**
     * Creates an empty store.
     */
    public InMemoryAgentConnections() {
    }

    /**
     * Creates a connection with a random id, created now.
     *
     * @param request what the person consented to
     * @return the connection
     */
    @NotNull
    @Override
    public AgentConnection connect(@NotNull final ConnectionRequest request) {
        final AgentConnection connection = new AgentConnection(UUID.randomUUID(), request.personId(),
                request.clientId(), request.clientName(), request.redirectHost(), request.name(),
                request.ownParticipant(), request.mode(), request.grant(), Instant.now(), null, null);
        this.connections.put(connection.id(), connection);
        return connection;
    }

    /**
     * Finds a connection.
     *
     * @param id the connection's id
     * @return the connection, or empty
     */
    @NotNull
    @Override
    public Optional<AgentConnection> find(@NotNull final UUID id) {
        return Optional.ofNullable(this.connections.get(id));
    }

    /**
     * Returns a person's connections, newest first.
     *
     * @param personId the person
     * @return the connections
     */
    @NotNull
    @Override
    @Unmodifiable
    public List<AgentConnection> of(@NotNull final UUID personId) {
        return this.connections.values().stream().filter(connection -> connection.personId().equals(personId))
                .sorted(Comparator.comparing(AgentConnection::created).reversed()).toList();
    }

    /**
     * Returns every connection on one page.
     *
     * @param by     ignored
     * @param cursor ignored
     * @param limit  ignored
     * @return every connection
     */
    @NotNull
    @Override
    public ConnectionPage all(@NotNull final Actor by, @Nullable final String cursor, final int limit) {
        return new ConnectionPage(List.copyOf(this.connections.values()), null);
    }

    /**
     * Changes a connection.
     *
     * @param by     ignored
     * @param id     the connection
     * @param change what changes
     * @return the changed connection
     * @throws IllegalArgumentException if there is no such connection
     */
    @NotNull
    @Override
    public AgentConnection change(@NotNull final Actor by,
                                  @NotNull final UUID id,
                                  @NotNull final ConnectionChange change) {
        final AgentConnection old = this.require(id);
        final boolean regranted = change.grant() != null && !change.grant().equals(old.grant());
        final AgentConnection changed = new AgentConnection(old.id(), old.personId(), old.clientId(),
                old.clientName(), old.redirectHost(), change.name() == null ? old.name() : change.name(),
                change.ownParticipant() == null ? old.ownParticipant() : change.ownParticipant(),
                change.mode() == null ? old.mode() : change.mode(),
                change.grant() == null ? old.grant() : change.grant(), old.created(), old.lastUsed(), old.revoked(),
                regranted ? Instant.now() : old.toolsApproved());
        this.connections.put(id, changed);
        return changed;
    }

    /**
     * Revokes a connection, without follow-ups.
     *
     * @param by                ignored
     * @param id                the connection
     * @param undo              ignored
     * @param rejectSuggestions ignored
     * @return the revoked connection, nothing undone or rejected
     */
    @NotNull
    @Override
    public RevokeResult revoke(@NotNull final Actor by,
                               @NotNull final UUID id,
                               final boolean undo,
                               final boolean rejectSuggestions) {
        return new RevokeResult(this.revokeNow(id), 0, 0, 0);
    }

    /**
     * Revokes a connection now.
     *
     * @param id the connection
     * @return the revoked connection
     * @throws IllegalArgumentException if there is no such connection
     */
    @NotNull
    public AgentConnection revokeNow(@NotNull final UUID id) {
        final AgentConnection old = this.require(id);
        final AgentConnection revoked = new AgentConnection(old.id(), old.personId(), old.clientId(),
                old.clientName(), old.redirectHost(), old.name(), old.ownParticipant(), old.mode(), old.grant(),
                old.created(), old.lastUsed(), Instant.now(), old.toolsApproved());
        this.connections.put(id, revoked);
        return revoked;
    }

    /**
     * Records a call.
     *
     * @param id the connection
     * @param at when
     */
    @Override
    public void touch(@NotNull final UUID id, @NotNull final Instant at) {
        this.connections.computeIfPresent(id, (key, old) -> new AgentConnection(old.id(), old.personId(),
                old.clientId(), old.clientName(), old.redirectHost(), old.name(), old.ownParticipant(), old.mode(),
                old.grant(), old.created(), at, old.revoked(), old.toolsApproved()));
    }

    /**
     * Expires nothing.
     *
     * @param now ignored
     * @return {@code 0}
     */
    @Override
    public int expireUnused(@NotNull final Instant now) {
        return 0;
    }

    /**
     * Returns a connection or fails.
     *
     * @param id the connection
     * @return the connection
     * @throws IllegalArgumentException if there is none
     */
    @NotNull
    private AgentConnection require(@NotNull final UUID id) {
        final AgentConnection connection = this.connections.get(Objects.requireNonNull(id, "id"));
        if (connection == null) {
            throw new IllegalArgumentException("No connection " + id);
        }
        return connection;
    }
}
