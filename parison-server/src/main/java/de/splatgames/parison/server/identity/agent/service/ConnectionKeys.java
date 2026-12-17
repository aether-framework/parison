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

import de.splatgames.parison.server.common.actor.Actor;
import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Issues, lists, revokes and checks connection keys.
 *
 * <p>Implementations are thread-safe, refuse to issue while an administrator has switched keys off, and record
 * issuing and revoking in the security log.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IssuedKey
 */
public interface ConnectionKeys {

    /**
     * Issues a key for a connection.
     *
     * @param by           who issues it; the connection's person
     * @param connectionId the connection
     * @param lifetime     how long the key works
     * @return the key with its secret, shown once
     */
    @NotNull
    IssuedKey issue(@NotNull final Actor by, @NotNull final UUID connectionId, @NotNull final Duration lifetime);

    /**
     * Returns a connection's keys.
     *
     * @param connectionId the connection
     * @return the keys, newest first, revoked and expired ones included
     */
    @NotNull
    @Unmodifiable
    List<AgentKey> of(@NotNull final UUID connectionId);

    /**
     * Revokes a key.
     *
     * @param by    who revokes it; the connection's person or an administrator
     * @param keyId the key
     */
    void revoke(@NotNull final Actor by, @NotNull final UUID keyId);

    /**
     * Finds the connection of a key's secret.
     *
     * @param secret the secret a client sent
     * @return the connection, or empty if the secret is unknown, expired or revoked, its connection is revoked, or
     *         keys are switched off
     */
    @NotNull
    Optional<AgentConnection> authenticate(@NotNull final String secret);
}
