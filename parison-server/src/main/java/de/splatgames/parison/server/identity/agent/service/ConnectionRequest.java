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
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * What the consent page produced: the person's answer to a client asking to connect.
 *
 * @param personId       the person who consented
 * @param clientId       the client's OAuth client id
 * @param clientName     the name the client claimed
 * @param redirectHost   the host the sign-in returns to
 * @param name           the name the person chose for the agent
 * @param ownParticipant whether the agent appears as a participant of its own
 * @param mode           the mode the person chose
 * @param grant          what the person granted
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AgentConnections#connect(ConnectionRequest)
 */
public record ConnectionRequest(@NotNull UUID personId,
                                @NotNull String clientId,
                                @NotNull String clientName,
                                @NotNull String redirectHost,
                                @NotNull String name,
                                boolean ownParticipant,
                                @NotNull AgentMode mode,
                                @NotNull ConnectionGrant grant) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ConnectionRequest {
        Objects.requireNonNull(personId, "personId");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(clientName, "clientName");
        Objects.requireNonNull(redirectHost, "redirectHost");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(mode, "mode");
        Objects.requireNonNull(grant, "grant");
    }
}
