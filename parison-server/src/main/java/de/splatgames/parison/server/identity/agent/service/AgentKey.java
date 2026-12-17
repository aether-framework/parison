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

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A connection key as lists show it, without its secret.
 *
 * @param id           the key's id
 * @param connectionId the connection it belongs to
 * @param hint         the first characters of the secret, so a person recognizes it
 * @param created      when it was issued
 * @param expires      when it stops working
 * @param lastUsed     when it was last used, or {@code null} if never
 * @param revoked      when it was revoked, or {@code null} while it works
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConnectionKeys
 */
public record AgentKey(@NotNull UUID id,
                       @NotNull UUID connectionId,
                       @NotNull String hint,
                       @NotNull Instant created,
                       @NotNull Instant expires,
                       @Nullable Instant lastUsed,
                       @Nullable Instant revoked) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component other than {@code lastUsed} and {@code revoked} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AgentKey {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(connectionId, "connectionId");
        Objects.requireNonNull(hint, "hint");
        Objects.requireNonNull(created, "created");
        Objects.requireNonNull(expires, "expires");
    }
}
