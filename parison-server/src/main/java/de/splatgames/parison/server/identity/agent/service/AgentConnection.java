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

import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One agent a person connected: the stable identity its history, its suggestions and its revocation refer to.
 *
 * @param id             the connection's id
 * @param personId       the person the agent acts for
 * @param clientId       the OAuth client id of the program the agent runs in
 * @param clientName     the name the client gave itself when it registered, as claimed, never verified
 * @param redirectHost   the host the client's sign-in returned to, shown beside the claimed name
 * @param name           the name the person chose for the agent, shown to everyone
 * @param ownParticipant whether the agent appears as a participant of its own rather than as a badge on its person
 * @param mode           how freely its edits are stored
 * @param grant          what it may reach
 * @param created        when it was connected
 * @param lastUsed       when it last made a call, or {@code null} if never
 * @param revoked        when it was revoked, or {@code null} while it works
 * @param toolsApproved  when its person last approved the writing tools offered then: when it was connected, and
 *                       each time its grant changed; a writing tool first offered later waits until the person or the
 *                       project allows writing tools that modules add later
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AgentConnections
 */
public record AgentConnection(@NotNull UUID id,
                              @NotNull UUID personId,
                              @NotNull String clientId,
                              @NotNull String clientName,
                              @NotNull String redirectHost,
                              @NotNull String name,
                              boolean ownParticipant,
                              @NotNull AgentMode mode,
                              @NotNull ConnectionGrant grant,
                              @NotNull Instant created,
                              @Nullable Instant lastUsed,
                              @Nullable Instant revoked,
                              @NotNull Instant toolsApproved) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component other than {@code lastUsed} and {@code revoked} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AgentConnection {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(personId, "personId");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(clientName, "clientName");
        Objects.requireNonNull(redirectHost, "redirectHost");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(grant, "grant");
        Objects.requireNonNull(created, "created");
        Objects.requireNonNull(toolsApproved, "toolsApproved");
    }

    /**
     * Creates a connection whose person approved the writing tools when it was connected.
     *
     * @param id             the connection's id
     * @param personId       the person the agent acts for
     * @param clientId       the OAuth client id of the program the agent runs in
     * @param clientName     the name the client gave itself when it registered
     * @param redirectHost   the host the client's sign-in returned to
     * @param name           the name the person chose for the agent
     * @param ownParticipant whether the agent appears as a participant of its own
     * @param mode           how freely its edits are stored
     * @param grant          what it may reach
     * @param created        when it was connected, and when its writing tools were approved
     * @param lastUsed       when it last made a call, or {@code null} if never
     * @param revoked        when it was revoked, or {@code null} while it works
     * @throws NullPointerException if an argument other than {@code lastUsed} and {@code revoked} is {@code null}
     * @since 0.1.0
     */
    public AgentConnection(@NotNull final UUID id,
                           @NotNull final UUID personId,
                           @NotNull final String clientId,
                           @NotNull final String clientName,
                           @NotNull final String redirectHost,
                           @NotNull final String name,
                           final boolean ownParticipant,
                           @NotNull final AgentMode mode,
                           @NotNull final ConnectionGrant grant,
                           @NotNull final Instant created,
                           @Nullable final Instant lastUsed,
                           @Nullable final Instant revoked) {
        this(id, personId, clientId, clientName, redirectHost, name, ownParticipant, mode, grant, created, lastUsed,
                revoked, created);
    }

    /**
     * Tells whether the connection was revoked.
     *
     * @return {@code true} if {@link #revoked()} is set
     */
    public boolean isRevoked() {
        return this.revoked != null;
    }
}
