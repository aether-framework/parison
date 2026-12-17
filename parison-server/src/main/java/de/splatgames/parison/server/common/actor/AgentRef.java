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

package de.splatgames.parison.server.common.actor;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The agent part of an {@link Actor}: the connection an agent acts through, as it is at the moment of a request.
 *
 * <p>The name is a snapshot: rows written in the request keep it after the connection is renamed or revoked, so the
 * history still says who acted.
 *
 * @param connectionId   the connection's id, the stable identity of the agent
 * @param name           the agent's name as shown to people, such as {@code Claude} or the name the person chose
 * @param ownParticipant {@code true} if the agent appears as a participant of its own ("Lektor-Bot (for Jonas)"),
 *                       {@code false} if it appears as a badge on its person ("Aiko (via Claude)")
 * @param clientId       the OAuth client id of the program the agent runs in
 * @param callId         the tool call the request belongs to, grouping its edits into one unit for history and undo;
 *                       {@code null} outside a tool call
 * @param readOnly       {@code true} if the credential the agent acts with was granted reading only (an access token
 *                       without the scope {@code parison:write}): the agent then reads at most, whatever its grant
 *                       allows; {@code false} if the grant alone decides
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Actor
 */
public record AgentRef(@NotNull UUID connectionId,
                       @NotNull String name,
                       boolean ownParticipant,
                       @NotNull String clientId,
                       @Nullable UUID callId,
                       boolean readOnly) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component other than {@code callId} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AgentRef {
        Objects.requireNonNull(connectionId, "connectionId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(clientId, "clientId");
        if (name.isBlank()) {
            throw new IllegalArgumentException("An agent has a name");
        }
    }

    /**
     * Creates a reference whose grant alone decides what the agent may do.
     *
     * @param connectionId   the connection's id
     * @param name           the agent's name as shown to people
     * @param ownParticipant whether the agent appears as a participant of its own
     * @param clientId       the OAuth client id of the program the agent runs in
     * @param callId         the tool call the request belongs to, or {@code null}
     * @throws NullPointerException     if an argument other than {@code callId} is {@code null}
     * @throws IllegalArgumentException if {@code name} is blank
     */
    public AgentRef(@NotNull final UUID connectionId,
                    @NotNull final String name,
                    final boolean ownParticipant,
                    @NotNull final String clientId,
                    @Nullable final UUID callId) {
        this(connectionId, name, ownParticipant, clientId, callId, false);
    }

    /**
     * Returns this reference inside a tool call.
     *
     * @param call the tool call's id
     * @return the reference with the call
     * @throws NullPointerException if {@code call} is {@code null}
     */
    @NotNull
    public AgentRef withCall(@NotNull final UUID call) {
        return new AgentRef(this.connectionId, this.name, this.ownParticipant, this.clientId,
                Objects.requireNonNull(call, "call"), this.readOnly);
    }
}
