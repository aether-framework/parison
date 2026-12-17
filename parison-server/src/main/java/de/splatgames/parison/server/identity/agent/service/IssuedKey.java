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

/**
 * A connection key just issued, with its secret: the only time the secret is seen.
 *
 * @param keyId   the key's id
 * @param secret  the secret the client sends; stored only as a hash
 * @param expires when the key stops working
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ConnectionKeys#issue(de.splatgames.parison.server.common.actor.Actor, UUID, java.time.Duration)
 */
public record IssuedKey(@NotNull UUID keyId, @NotNull String secret, @NotNull Instant expires) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public IssuedKey {
        Objects.requireNonNull(keyId, "keyId");
        Objects.requireNonNull(secret, "secret");
        Objects.requireNonNull(expires, "expires");
    }

    /**
     * Describes the key without its secret.
     *
     * @return the description
     */
    @NotNull
    @Override
    public String toString() {
        return "IssuedKey[keyId=" + this.keyId + ", expires=" + this.expires + "]";
    }
}
