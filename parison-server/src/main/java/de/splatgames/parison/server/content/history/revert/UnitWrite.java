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

package de.splatgames.parison.server.content.history.revert;

import de.splatgames.parison.server.common.actor.Attribution;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * One recorded write of one unit an undo looks at: a leaf of a document, a cell of a grid or an object of a layer.
 *
 * @param person        the person who wrote it, or for whom an agent wrote it; {@code null} if the record names none
 * @param attribution   the agent that wrote it, or {@link Attribution#NONE}
 * @param at            when it was stored
 * @param before        the value before, or {@code null} if there was none
 * @param after         the value after, or {@code null} if the write removed it
 * @param beforeUnknown whether the value before was too large to be kept, so it cannot be put back
 * @author Erik Pförtner
 * @since 0.1.0
 */
record UnitWrite(@Nullable UUID person,
                 @NotNull Attribution attribution,
                 @NotNull Instant at,
                 @Nullable JsonNode before,
                 @Nullable JsonNode after,
                 boolean beforeUnknown) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if {@code attribution} or {@code at} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    UnitWrite {
        Objects.requireNonNull(attribution, "attribution");
        Objects.requireNonNull(at, "at");
    }

    /**
     * Tells whether a connection wrote this for a person within a window.
     *
     * @param connectionId the connection
     * @param personId     the person behind it
     * @param since        the start of the window
     * @return {@code true} if the connection made the write for the person at or after {@code since}
     */
    boolean by(@NotNull final UUID connectionId, @NotNull final UUID personId, @NotNull final Instant since) {
        return connectionId.equals(this.attribution.connectionId()) && personId.equals(this.person)
                && !this.at.isBefore(since);
    }
}
