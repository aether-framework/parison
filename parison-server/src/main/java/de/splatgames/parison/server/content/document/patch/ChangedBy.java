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

package de.splatgames.parison.server.content.document.patch;

import de.splatgames.parison.server.common.actor.AgentRef;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Who last changed a value, as a refusal or an undo that left something alone names them.
 *
 * @param personId    the person, or the person behind the agent
 * @param displayName the person's name as shown
 * @param agent       the agent that made the change, or {@code null} if the person made it themselves
 * @param at          when the change was stored
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LeafOutcome
 */
public record ChangedBy(@NotNull UUID personId,
                        @NotNull String displayName,
                        @Nullable AgentRef agent,
                        @NotNull Instant at) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component other than {@code agent} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ChangedBy {
        Objects.requireNonNull(personId, "personId");
        Objects.requireNonNull(displayName, "displayName");
        Objects.requireNonNull(at, "at");
    }
}
