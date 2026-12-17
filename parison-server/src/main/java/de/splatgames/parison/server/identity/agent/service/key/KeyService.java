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

package de.splatgames.parison.server.identity.agent.service.key;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.authorization.token.TokenHashes;
import de.splatgames.parison.server.identity.agent.persistence.ConnectionRows;
import de.splatgames.parison.server.identity.agent.persistence.KeyRows;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentKey;
import de.splatgames.parison.server.identity.agent.service.ConnectionKeys;
import de.splatgames.parison.server.identity.agent.service.IssuedKey;
import de.splatgames.parison.server.identity.agent.service.connection.Callers;
import de.splatgames.parison.server.identity.agent.service.signal.LiveSignals;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.service.AgentSettings;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Issues, lists, revokes and checks connection keys.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>Only a connection's person issues a key for it, while agents and keys are switched on for the installation
 *       and the connection is not revoked. A key lives from {@link #SHORTEST} to {@link #LONGEST}.</li>
 *   <li>The secret is returned once and stored only as its hash ({@link KeySecrets}); it never reaches a log.</li>
 *   <li>A key's person and administrators revoke it; revoking twice changes nothing.</li>
 *   <li>{@link #authenticate} finds a connection only for a known secret whose key is neither revoked nor expired,
 *       whose connection is not revoked and whose person is active, while agents and keys are switched on. It records
 *       the use of the key and of the connection, at most once a minute each.</li>
 *   <li>Someone else's connection or key is answered as missing. An agent never issues or revokes keys.</li>
 *   <li>Issuing and revoking write the security log.</li>
 * </ul>
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class KeyService implements ConnectionKeys {

    /**
     * The shortest life of a key.
     */
    @NotNull
    public static final Duration SHORTEST = Duration.ofDays(1);

    /**
     * The longest life of a key.
     */
    @NotNull
    public static final Duration LONGEST = Duration.ofDays(365);

    /**
     * How long a recorded use stands for later ones.
     */
    @NotNull
    private static final Duration USE_GAP = Duration.ofMinutes(1);

    /**
     * Stores the keys.
     */
    @NotNull
    private final KeyRows keys;

    /**
     * Reads and touches the connections.
     */
    @NotNull
    private final ConnectionRows connections;

    /**
     * Finds the persons.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Reads the switches.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Takes agents out of presence.
     */
    @NotNull
    private final LiveSignals signals;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param keys        stores the keys
     * @param connections reads and touches the connections
     * @param users       finds the persons
     * @param settings    reads the switches
     * @param events      writes the security log
     * @param signals     takes agents out of presence
     * @param clock       tells the time
     */
    public KeyService(@NotNull final KeyRows keys,
                      @NotNull final ConnectionRows connections,
                      @NotNull final UserRepository users,
                      @NotNull final ServerSettings settings,
                      @NotNull final SecurityEvents events,
                      @NotNull final LiveSignals signals,
                      @NotNull final Clock clock) {
        this.keys = Objects.requireNonNull(keys, "keys");
        this.connections = Objects.requireNonNull(connections, "connections");
        this.users = Objects.requireNonNull(users, "users");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.events = Objects.requireNonNull(events, "events");
        this.signals = Objects.requireNonNull(signals, "signals");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Issues a key for a connection.
     *
     * @param by           who issues it; the connection's person
     * @param connectionId the connection
     * @param lifetime     how long the key works
     * @return the key with its secret, shown once
     * @throws ApiException with status 403 if {@code by} is an agent or agents or keys are switched off, 404 if the
     *                      connection is not {@code by}'s, 409 if it is revoked, 422 if the lifetime is shorter than
     *                      {@link #SHORTEST} or longer than {@link #LONGEST}
     */
    @NotNull
    @Override
    @Transactional
    public IssuedKey issue(@NotNull final Actor by,
                           @NotNull final UUID connectionId,
                           @NotNull final Duration lifetime) {
        Callers.requirePerson(by);
        final AgentSettings agents = this.settings.agents();
        if (!agents.agentsEnabled()) {
            throw ApiException.forbidden("Agents are switched off on this server");
        }
        if (!agents.connectionKeysAllowed()) {
            throw ApiException.forbidden("Connection keys are switched off on this server");
        }
        if (lifetime.compareTo(SHORTEST) < 0 || lifetime.compareTo(LONGEST) > 0) {
            throw ApiException.invalid("A key lives from 1 to 365 days");
        }
        final AgentConnection connection = this.connections.lock(connectionId).map(ConnectionRows.Stored::connection)
                .filter(found -> Callers.isOwner(by, found)).orElseThrow(() -> Callers.missing(connectionId));
        if (connection.isRevoked()) {
            throw ApiException.conflict("The agent " + connection.name() + " is revoked; connect it again");
        }
        final String secret = KeySecrets.create();
        final Instant now = this.clock.instant();
        final AgentKey key = new AgentKey(UUID.fromString(OrderedIds.next(this.clock)), connectionId,
                KeySecrets.hint(secret), now, now.plus(lifetime), null, null);
        this.keys.insert(key, TokenHashes.hash(secret), by.person().id());
        this.events.event(SecurityEventKind.AGENT_KEY_ISSUED).self(by.person()).detail("connection", connectionId)
                .detail("key", key.id()).detail("expires", key.expires()).record();
        return new IssuedKey(key.id(), secret, key.expires());
    }

    /**
     * Returns a connection's keys, without checking who asks.
     *
     * @param connectionId the connection
     * @return the keys, newest first, revoked and expired ones included
     */
    @NotNull
    @Override
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<AgentKey> of(@NotNull final UUID connectionId) {
        return this.keys.of(connectionId);
    }

    /**
     * Returns the keys of a connection someone may see.
     *
     * @param by           who asks; the connection's person or an administrator
     * @param connectionId the connection
     * @return the keys, newest first
     * @throws ApiException with status 403 if {@code by} is an agent, 404 if {@code by} may not see the connection
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<AgentKey> of(@NotNull final Actor by, @NotNull final UUID connectionId) {
        Callers.requirePerson(by);
        final boolean visible = this.connections.find(connectionId).map(ConnectionRows.Stored::connection)
                .filter(found -> Callers.isOwner(by, found) || Callers.isAdministrator(by)).isPresent();
        if (!visible) {
            throw Callers.missing(connectionId);
        }
        return this.keys.of(connectionId);
    }

    /**
     * Revokes a key.
     *
     * @param by    who revokes it; the connection's person or an administrator
     * @param keyId the key
     * @throws ApiException with status 403 if {@code by} is an agent, 404 if the key is neither of {@code by}'s
     *                      connections nor {@code by} an administrator
     */
    @Override
    @Transactional
    public void revoke(@NotNull final Actor by, @NotNull final UUID keyId) {
        Callers.requirePerson(by);
        final AgentKey key = this.keys.find(keyId).orElseThrow(() -> ApiException.notFound("There is no key "
                + keyId));
        final AgentConnection connection = this.connections.find(key.connectionId())
                .map(ConnectionRows.Stored::connection)
                .filter(found -> Callers.isOwner(by, found) || Callers.isAdministrator(by))
                .orElseThrow(() -> ApiException.notFound("There is no key " + keyId));
        if (this.keys.revoke(keyId, this.clock.instant())) {
            this.events.event(SecurityEventKind.AGENT_KEY_REVOKED).actor(by.person())
                    .subject(this.users.findById(connection.personId()).orElse(null))
                    .detail("connection", connection.id()).detail("key", keyId).record();
            this.signals.gone(List.of(connection.id()));
        }
    }

    /**
     * Finds the connection of a key's secret and records the use.
     *
     * @param secret the secret a client sent
     * @return the connection, or empty if the secret is unknown, expired or revoked, its connection is revoked, its
     *         person is not active, or agents or keys are switched off
     */
    @NotNull
    @Override
    @Transactional
    public Optional<AgentConnection> authenticate(@NotNull final String secret) {
        if (!KeySecrets.looksLikeKey(secret)) {
            return Optional.empty();
        }
        final AgentSettings agents = this.settings.agents();
        if (!agents.agentsEnabled() || !agents.connectionKeysAllowed()) {
            return Optional.empty();
        }
        final Instant now = this.clock.instant();
        final Optional<AgentKey> key = this.keys.byHash(TokenHashes.hash(secret))
                .filter(found -> found.revoked() == null && found.expires().isAfter(now));
        if (key.isEmpty()) {
            return Optional.empty();
        }
        final Optional<AgentConnection> connection = this.connections.find(key.get().connectionId())
                .map(ConnectionRows.Stored::connection).filter(found -> !found.isRevoked())
                .filter(found -> this.users.findById(found.personId()).filter(UserEntity::active).isPresent());
        if (connection.isPresent()) {
            this.keys.touch(key.get().id(), now, now.minus(USE_GAP));
            this.connections.touch(connection.get().id(), now, now.minus(USE_GAP));
        }
        return connection;
    }
}
