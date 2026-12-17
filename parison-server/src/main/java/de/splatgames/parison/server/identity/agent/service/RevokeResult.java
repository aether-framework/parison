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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * What revoking a connection did.
 *
 * @param connection          the connection, now revoked
 * @param undone              how many of the agent's changes were undone; 0 unless undoing was asked for
 * @param leftAlone           how many of its changes were left because someone built on them since
 * @param rejectedSuggestions how many of its open suggestions were rejected; 0 unless rejecting was asked for
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AgentConnections#revoke(de.splatgames.parison.server.common.actor.Actor, java.util.UUID, boolean, boolean)
 */
public record RevokeResult(@NotNull AgentConnection connection, int undone, int leftAlone, int rejectedSuggestions) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code connection} is {@code null}
     * @throws IllegalArgumentException if a count is negative
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RevokeResult {
        Objects.requireNonNull(connection, "connection");
        if (undone < 0 || leftAlone < 0 || rejectedSuggestions < 0) {
            throw new IllegalArgumentException("Counts are not negative");
        }
    }
}
