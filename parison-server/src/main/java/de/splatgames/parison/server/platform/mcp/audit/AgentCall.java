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

package de.splatgames.parison.server.platform.mcp.audit;

import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One logged call of an agent.
 *
 * @param id           the entry's id
 * @param connectionId the agent's connection
 * @param personId     the person behind it, or {@code null} once their account is gone
 * @param clientId     the client's OAuth client id
 * @param method       the protocol method, such as {@code tools/call}
 * @param name         the tool, prompt or resource called, or {@code null} for a method without one
 * @param projectId    the project the call worked in, or {@code null} if none or several
 * @param outcome      how it ended, such as {@code ok}, {@code refused}, {@code failed} or {@code cancelled}
 * @param edits        what became of its edits
 * @param took         how long it took
 * @param at           when it started
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AgentCalls
 */
public record AgentCall(@NotNull UUID id,
                        @NotNull UUID connectionId,
                        @Nullable UUID personId,
                        @NotNull String clientId,
                        @NotNull String method,
                        @Nullable String name,
                        @Nullable UUID projectId,
                        @NotNull String outcome,
                        @NotNull EditCount edits,
                        @NotNull Duration took,
                        @NotNull Instant at) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component that is not nullable is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AgentCall {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(connectionId, "connectionId");
        Objects.requireNonNull(clientId, "clientId");
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(outcome, "outcome");
        Objects.requireNonNull(edits, "edits");
        Objects.requireNonNull(took, "took");
        Objects.requireNonNull(at, "at");
    }
}
