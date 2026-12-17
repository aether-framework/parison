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

package de.splatgames.parison.server.common.actor.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * An agent, as a response names it next to the person it acted for.
 *
 * <p>The connection id tells agents apart: one person may connect several, and each one's work stays its own. The
 * name is the one the row kept when the agent acted, so a later rename or a revoked connection does not rewrite who
 * did what.
 *
 * @param connectionId   the id of the agent's connection
 * @param name           the agent's name when it acted
 * @param ownParticipant whether the agent appears as a participant of its own rather than as a badge on its person;
 *                       {@code false} when the connection no longer exists
 * @param personId       the account id of the person the agent acted for
 * @param personName     the name people see for that person
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Schema(name = "AgentReference", description = "An agent that acted for a person: a program the person connected to "
        + "Parison, which never has more rights than the person.")
public record AgentView(
        @Schema(description = "The id of the agent's connection; the key that tells agents apart.")
        @NotNull UUID connectionId,
        @Schema(description = "The agent's name when it acted, as the person chose it or as the client called "
                + "itself.", example = "Claude") @NotNull String name,
        @Schema(description = "Whether the agent appears as a participant of its own rather than as a badge on its "
                + "person.") boolean ownParticipant,
        @Schema(description = "The account id of the person the agent acted for.") @NotNull UUID personId,
        @Schema(description = "The name people see for the person the agent acted for.", example = "Aiko Tanaka")
        @NotNull String personName) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AgentView {
        Objects.requireNonNull(connectionId, "connectionId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(personId, "personId");
        Objects.requireNonNull(personName, "personName");
    }
}
