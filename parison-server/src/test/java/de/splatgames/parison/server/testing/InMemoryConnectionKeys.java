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

package de.splatgames.parison.server.testing;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.AgentKey;
import de.splatgames.parison.server.identity.agent.service.ConnectionKeys;
import de.splatgames.parison.server.identity.agent.service.IssuedKey;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Keeps connection keys in memory, for tests of the agents' endpoint that need keys without their storage.
 *
 * <p>Secrets start with {@code mcp_key_}. A key works while it is neither revoked nor expired, its connection exists
 * and is not revoked, and keys are switched on ({@link #switchOff()} turns them off). Secrets are kept in plain text,
 * which only a test may do.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class InMemoryConnectionKeys implements ConnectionKeys {

    /**
     * Makes the secrets.
     */
    @NotNull
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * The connections keys belong to.
     */
    @NotNull
    private final AgentConnections connections;

    /**
     * The keys by secret.
     */
    @NotNull
    private final Map<String, AgentKey> keys = new ConcurrentHashMap<>();

    /**
     * Whether keys work.
     */
    private volatile boolean switchedOn = true;

    /**
     * Creates an empty store.
     *
     * @param connections the connections keys belong to
     */
    public InMemoryConnectionKeys(@NotNull final AgentConnections connections) {
        this.connections = Objects.requireNonNull(connections, "connections");
    }

    /**
     * Issues a key.
     *
     * @param by           ignored
     * @param connectionId the connection
     * @param lifetime     how long it works
     * @return the key with its secret
     */
    @NotNull
    @Override
    public IssuedKey issue(@NotNull final Actor by,
                           @NotNull final UUID connectionId,
                           @NotNull final Duration lifetime) {
        final byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        final String secret = "mcp_key_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        final Instant now = Instant.now();
        final AgentKey key = new AgentKey(UUID.randomUUID(), connectionId, secret.substring(0, 12), now,
                now.plus(lifetime), null, null);
        this.keys.put(secret, key);
        return new IssuedKey(key.id(), secret, key.expires());
    }

    /**
     * Returns a connection's keys.
     *
     * @param connectionId the connection
     * @return its keys
     */
    @NotNull
    @Override
    @Unmodifiable
    public List<AgentKey> of(@NotNull final UUID connectionId) {
        return this.keys.values().stream().filter(key -> key.connectionId().equals(connectionId)).toList();
    }

    /**
     * Revokes a key.
     *
     * @param by    ignored
     * @param keyId the key
     */
    @Override
    public void revoke(@NotNull final Actor by, @NotNull final UUID keyId) {
        this.keys.replaceAll((secret, key) -> key.id().equals(keyId) ? new AgentKey(key.id(), key.connectionId(),
                key.hint(), key.created(), key.expires(), key.lastUsed(), Instant.now()) : key);
    }

    /**
     * Switches every key off, as an administrator can.
     */
    public void switchOff() {
        this.switchedOn = false;
    }

    /**
     * Finds the connection of a secret.
     *
     * @param secret the secret
     * @return the connection, or empty when the key does not work
     */
    @NotNull
    @Override
    public Optional<AgentConnection> authenticate(@NotNull final String secret) {
        final AgentKey key = this.keys.get(secret);
        if (!this.switchedOn || key == null || key.revoked() != null || !key.expires().isAfter(Instant.now())) {
            return Optional.empty();
        }
        return this.connections.find(key.connectionId()).filter(connection -> !connection.isRevoked());
    }
}
