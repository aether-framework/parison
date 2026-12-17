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

package de.splatgames.parison.server.identity.agent.authorization;

import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionKeys;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

/**
 * Tells whether an agent connection may act right now, asked again on every call and every token it gets.
 *
 * <p>A connection may act while all of these hold: agents are switched on for the installation, the connection
 * exists and is not revoked, its person exists and is active, and the name the credential was issued to is still that
 * person's login name. Nothing is cached, so revoking a connection, disabling a person or switching agents off takes
 * effect on the very next call.
 *
 * <p>The connections and keys are looked up through the beans of {@link AgentConnections} and
 * {@link ConnectionKeys}; while the server has none, no connection may act.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ConnectionLiveness {

    /**
     * Knows whether agents are switched on.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Finds people.
     */
    @NotNull
    private final UserRepository users;

    /**
     * The connections, when the server has them.
     */
    @NotNull
    private final ObjectProvider<AgentConnections> connections;

    /**
     * The connection keys, when the server has them.
     */
    @NotNull
    private final ObjectProvider<ConnectionKeys> keys;

    /**
     * Creates the component.
     *
     * @param settings    knows whether agents are switched on
     * @param users       finds people
     * @param connections the connections, when the server has them
     * @param keys        the connection keys, when the server has them
     */
    public ConnectionLiveness(@NotNull final ServerSettings settings,
                              @NotNull final UserRepository users,
                              @NotNull final ObjectProvider<AgentConnections> connections,
                              @NotNull final ObjectProvider<ConnectionKeys> keys) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.users = Objects.requireNonNull(users, "users");
        this.connections = Objects.requireNonNull(connections, "connections");
        this.keys = Objects.requireNonNull(keys, "keys");
    }

    /**
     * Checks a connection named by an authorization.
     *
     * @param connectionId  the connection's id as the authorization keeps it
     * @param principalName the login name the authorization was issued to
     * @return the connection and its person, or empty if the connection may not act
     */
    @NotNull
    public Optional<Live> check(@NotNull final String connectionId, @NotNull final String principalName) {
        final UUID id;
        try {
            id = UUID.fromString(connectionId);
        } catch (final IllegalArgumentException exception) {
            return Optional.empty();
        }
        final AgentConnections store = this.connections.getIfAvailable();
        if (store == null) {
            return Optional.empty();
        }
        return store.find(id).flatMap(connection -> this.live(connection, principalName));
    }

    /**
     * Checks the connection of a connection key's secret.
     *
     * @param secret the secret a client sent
     * @return the connection and its person, or empty if the key or its connection may not act
     */
    @NotNull
    public Optional<Live> checkKey(@NotNull final String secret) {
        final ConnectionKeys store = this.keys.getIfAvailable();
        if (store == null) {
            return Optional.empty();
        }
        return store.authenticate(secret).flatMap(connection -> this.live(connection, null));
    }

    /**
     * Returns whether agents are switched on for the installation.
     *
     * @return {@code true} if they are
     */
    public boolean agentsEnabled() {
        return this.settings.agents().agentsEnabled();
    }

    /**
     * Checks a found connection.
     *
     * @param connection    the connection
     * @param principalName the login name the credential was issued to, or {@code null} for a key, which belongs to
     *                      the connection alone
     * @return the connection and its person, or empty
     */
    @NotNull
    private Optional<Live> live(@NotNull final AgentConnection connection, @Nullable final String principalName) {
        if (connection.isRevoked() || !this.agentsEnabled()) {
            return Optional.empty();
        }
        return this.users.findById(connection.personId()).filter(UserEntity::active)
                .filter(person -> principalName == null || person.username().equals(principalName))
                .map(person -> new Live(connection, person));
    }

    /**
     * A connection that may act, with its person.
     *
     * @param connection the connection
     * @param person     its person, active
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Live(@NotNull AgentConnection connection, @NotNull UserEntity person) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Live {
            Objects.requireNonNull(connection, "connection");
            Objects.requireNonNull(person, "person");
        }
    }
}
