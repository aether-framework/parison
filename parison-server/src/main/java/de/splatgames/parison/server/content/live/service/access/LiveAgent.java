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

package de.splatgames.parison.server.content.live.service.access;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * The agent a live participant is: the connection, its name and how it appears.
 *
 * @param connectionId   the connection, which is also the participant key
 * @param name           the agent's name
 * @param ownParticipant whether it appears with its own avatar and name rather than as a badge on its person
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LivePerson
 */
public record LiveAgent(@NotNull UUID connectionId, @NotNull String name, boolean ownParticipant) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LiveAgent {
        Objects.requireNonNull(connectionId, "connectionId");
        Objects.requireNonNull(name, "name");
    }
}
