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

package de.splatgames.parison.server.identity.agent.authorization.resource;

import de.splatgames.parison.server.common.actor.AgentCarrier;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.identity.agent.authorization.AgentEndpoints;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import java.io.Serial;
import java.util.Collection;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

/**
 * The authentication of a request at the agents' endpoint: the person, through one of their agent connections.
 *
 * <p>{@link #getName()} is the person's login name, so code that asks the security context for the signed-in person
 * finds the agent's person; {@link #agent()} names the connection, which marks the request as an agent's. As an
 * {@link AgentCarrier} it is what {@link de.splatgames.parison.server.common.actor.Actors} and every write read the
 * agent from, so whatever a call at the agents' endpoint writes is recorded with its connection. The
 * authorities are the token's scopes as {@code SCOPE_parison:read} and {@code SCOPE_parison:write}, never the person's
 * roles: an agent never acts as an administrator, and its rights are computed per call from its person's. A token
 * without {@code parison:write} makes the agent {@linkplain AgentRef#readOnly() read-only}: it reads at most, whatever
 * its grant allows.
 *
 * <p>The credential is not kept. Instances are immutable after creation and are never stored in a session.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentAuthentication extends AbstractAuthenticationToken implements AgentCarrier {

    /**
     * The version of the serialized form.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * The person's id.
     */
    @NotNull
    private final UUID personId;

    /**
     * The person's login name.
     */
    @NotNull
    private final String username;

    /**
     * The connection's id.
     */
    @NotNull
    private final UUID connectionId;

    /**
     * The name the person gave the agent.
     */
    @NotNull
    private final String agentName;

    /**
     * Whether the agent appears as a participant of its own.
     */
    private final boolean ownParticipant;

    /**
     * The OAuth client of the connection.
     */
    @NotNull
    private final String clientId;

    /**
     * Whether the credential lacks the scope of changing.
     */
    private final boolean readOnly;

    /**
     * Creates the authenticated token.
     *
     * @param connection the connection the request came through
     * @param username   its person's login name
     * @param scopes     the scopes of the credential
     */
    public AgentAuthentication(@NotNull final AgentConnection connection,
                               @NotNull final String username,
                               @NotNull final Collection<String> scopes) {
        super(authorities(scopes));
        this.personId = connection.personId();
        this.username = Objects.requireNonNull(username, "username");
        this.connectionId = connection.id();
        this.agentName = connection.name();
        this.ownParticipant = connection.ownParticipant();
        this.clientId = connection.clientId();
        this.readOnly = !scopes.contains(AgentEndpoints.WRITE_SCOPE);
        this.setAuthenticated(true);
    }

    /**
     * Returns the person's id.
     *
     * @return the id
     */
    @NotNull
    @Override
    public UUID personId() {
        return this.personId;
    }

    /**
     * Returns the agent the request acts as, without a call.
     *
     * @return the agent
     */
    @NotNull
    @Override
    public AgentRef agent() {
        return new AgentRef(this.connectionId, this.agentName, this.ownParticipant, this.clientId, null,
                this.readOnly);
    }

    /**
     * Returns the person's login name.
     *
     * @return the login name
     */
    @NotNull
    @Override
    public String getName() {
        return this.username;
    }

    /**
     * Returns the person's login name.
     *
     * @return the login name
     */
    @NotNull
    @Override
    public Object getPrincipal() {
        return this.username;
    }

    /**
     * Returns nothing: the credential is not kept.
     *
     * @return {@code null}
     */
    @Nullable
    @Override
    public Object getCredentials() {
        return null;
    }

    /**
     * Compares by person, connection and authorities.
     *
     * @param other the other object
     * @return {@code true} if equal
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final AgentAuthentication that && super.equals(that)
                && this.personId.equals(that.personId) && this.connectionId.equals(that.connectionId);
    }

    /**
     * Returns a hash of person and connection.
     *
     * @return the hash
     */
    @Override
    public int hashCode() {
        return Objects.hash(super.hashCode(), this.personId, this.connectionId);
    }

    /**
     * Turns scopes into authorities.
     *
     * @param scopes the scopes
     * @return the authorities
     */
    @NotNull
    @Unmodifiable
    private static Set<GrantedAuthority> authorities(@NotNull final Collection<String> scopes) {
        return scopes.stream().map(scope -> (GrantedAuthority) new SimpleGrantedAuthority("SCOPE_" + scope))
                .collect(Collectors.toUnmodifiableSet());
    }
}
