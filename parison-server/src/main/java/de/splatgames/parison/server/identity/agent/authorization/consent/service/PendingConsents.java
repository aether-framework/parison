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

package de.splatgames.parison.server.identity.agent.authorization.consent.service;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.agent.authorization.AgentEndpoints;
import de.splatgames.parison.server.identity.agent.authorization.client.RedirectAllowlist;
import de.splatgames.parison.server.identity.agent.authorization.consent.dto.ConsentViews;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionChange;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.workspace.project.service.ProjectAccess;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.oauth2.core.endpoint.OAuth2AuthorizationRequest;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.stereotype.Service;

/**
 * Shows a waiting sign-in to its person and records the person's consent as a new connection.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>A waiting sign-in is found by the server's state, which the authorization endpoint put into the consent
 *       page's address. It belongs to the person the endpoint saw signed in; for anybody else, and once the sign-in
 *       ended (a code was issued, or it was denied), it does not exist ({@code 404}).</li>
 *   <li>Consenting needs agents to be switched on ({@code 403}). The caller checks the fresh proof first.</li>
 *   <li>A grant names only projects the person reaches through a role of their own ({@code 422} otherwise, naming
 *       the project by id only, so the answer tells nothing about a project the person cannot see). What the
 *       person reaches later is checked on every call by the permissions, which cap a connection by its person.</li>
 *   <li>A sign-in is consented once ({@code 409} after that). Consenting creates the connection right away, with the
 *       name, appearance, mode and grant the person chose, the client's id and claimed name and the host the code
 *       goes to, and keeps the connection's id on the waiting sign-in; the code is issued when the page posts the
 *       form it gets back.</li>
 * </ul>
 * The answer never contains a secret: the form only repeats the client's id, the state and the scopes.
 *
 * <p>The service is thread-safe; consenting is serialized, so one sign-in never makes two connections.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class PendingConsents {

    /**
     * The longest agent name.
     */
    public static final int LONGEST_NAME = 128;

    /**
     * The kind of token the server's state is stored as.
     */
    @NotNull
    private static final OAuth2TokenType STATE = new OAuth2TokenType(OAuth2ParameterNames.STATE);

    /**
     * Keeps waiting sign-ins.
     */
    @NotNull
    private final OAuth2AuthorizationService authorizations;

    /**
     * Knows the clients.
     */
    @NotNull
    private final RegisteredClientRepository clients;

    /**
     * Keeps connections, when the server has them.
     */
    @NotNull
    private final ObjectProvider<AgentConnections> connections;

    /**
     * Knows whether agents are switched on.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Knows which projects a person reaches.
     */
    @NotNull
    private final ProjectAccess projects;

    /**
     * Serializes consenting.
     */
    @NotNull
    private final Object consenting = new Object();

    /**
     * Creates the service.
     *
     * @param authorizations keeps waiting sign-ins
     * @param clients        knows the clients
     * @param connections    keeps connections, when the server has them
     * @param settings       knows whether agents are switched on
     * @param projects       knows which projects a person reaches
     */
    public PendingConsents(@NotNull final OAuth2AuthorizationService authorizations,
                           @NotNull final RegisteredClientRepository clients,
                           @NotNull final ObjectProvider<AgentConnections> connections,
                           @NotNull final ServerSettings settings,
                           @NotNull final ProjectAccess projects) {
        this.authorizations = Objects.requireNonNull(authorizations, "authorizations");
        this.clients = Objects.requireNonNull(clients, "clients");
        this.connections = Objects.requireNonNull(connections, "connections");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.projects = Objects.requireNonNull(projects, "projects");
    }

    /**
     * Describes a waiting sign-in to its person.
     *
     * @param person the signed-in person
     * @param state  the server's state
     * @return the request
     * @throws ApiException with status 404 if there is no such waiting sign-in of the person, and 403 while agents are
     *                      switched off
     */
    @NotNull
    public ConsentViews.Request describe(@NotNull final UserEntity person, @NotNull final String state) {
        final Pending pending = this.find(person, state);
        final List<ConsentViews.Field> deny = List.of(
                new ConsentViews.Field(OAuth2ParameterNames.CLIENT_ID, pending.client().getClientId()),
                new ConsentViews.Field(OAuth2ParameterNames.STATE, state));
        return new ConsentViews.Request(state, new ConsentViews.Client(pending.client().getClientId(),
                pending.client().getClientName(), pending.redirect(), RedirectAllowlist.host(pending.redirect()),
                RedirectAllowlist.isLoopback(pending.redirect())), List.copyOf(pending.request().getScopes()),
                new ConsentViews.Form(AgentEndpoints.AUTHORIZE, deny));
    }

    /**
     * Records a person's consent as a new connection, or as the update of the working connection the same client
     * already has for the person.
     *
     * @param person the signed-in person, whose fresh proof the caller checked
     * @param answer the answer
     * @return the form the page posts to finish the sign-in
     * @throws ApiException with status 404 if there is no such waiting sign-in of the person, 403 while agents are
     *                      switched off, 409 if it was consented already, 422 for a bad name, mode or grant or a grant
     *                      of a project the person cannot reach, and 503
     *                      while the server keeps no connections
     */
    @NotNull
    public ConsentViews.Form consent(@NotNull final UserEntity person, @NotNull final ConsentViews.Answer answer) {
        final String name = answer.name() == null ? "" : answer.name().strip();
        if (name.isEmpty() || name.length() > LONGEST_NAME) {
            throw ApiException.invalid("An agent's name has 1 to " + LONGEST_NAME + " characters");
        }
        if (answer.mode() == null) {
            throw ApiException.invalid("Choose how the agent stores its changes");
        }
        final ConnectionGrant grant = grant(answer);
        for (final ProjectGrant project : grant.projects()) {
            if (this.projects.roleOf(UUID.fromString(project.projectId()), person).isEmpty()) {
                throw ApiException.invalid("The grant names a project you cannot reach: " + project.projectId());
            }
        }
        final AgentConnections store = this.connections.getIfAvailable();
        if (store == null) {
            throw ApiException.unavailable("Agents cannot connect to this server yet", Duration.ofMinutes(5));
        }
        synchronized (this.consenting) {
            final Pending pending = this.find(person, Objects.requireNonNullElse(answer.state(), ""));
            if (pending.authorization().getAttribute(AgentEndpoints.CONNECTION_ATTRIBUTE) != null) {
                throw ApiException.conflict("This sign-in was answered already");
            }
            // A client the person connected before, still working, has its connection updated rather than a second
            // one added: the same registered client signs in again, so the answer replaces what it may do.
            final Optional<AgentConnection> earlier = store.of(person.id()).stream()
                    .filter(known -> known.revoked() == null
                            && known.clientId().equals(pending.client().getClientId()))
                    .findFirst();
            final AgentConnection connection = earlier.isPresent()
                    ? store.change(Actor.of(person), earlier.get().id(), new ConnectionChange(name,
                            answer.ownParticipant(), answer.mode(), grant))
                    : store.connect(new ConnectionRequest(person.id(), pending.client().getClientId(),
                            pending.client().getClientName(), RedirectAllowlist.host(pending.redirect()), name,
                            answer.ownParticipant(), answer.mode(), grant));
            this.authorizations.save(OAuth2Authorization.from(pending.authorization())
                    .attribute(AgentEndpoints.CONNECTION_ATTRIBUTE, connection.id().toString()).build());
            final List<ConsentViews.Field> fields = new ArrayList<>();
            fields.add(new ConsentViews.Field(OAuth2ParameterNames.CLIENT_ID, pending.client().getClientId()));
            fields.add(new ConsentViews.Field(OAuth2ParameterNames.STATE, pending.state()));
            for (final String scope : pending.request().getScopes()) {
                fields.add(new ConsentViews.Field(OAuth2ParameterNames.SCOPE, scope));
            }
            return new ConsentViews.Form(AgentEndpoints.AUTHORIZE, List.copyOf(fields));
        }
    }

    /**
     * Decodes the grant of an answer.
     *
     * @param answer the answer
     * @return the grant
     * @throws ApiException with status 422 if it is missing or not a grant
     */
    @NotNull
    private static ConnectionGrant grant(@NotNull final ConsentViews.Answer answer) {
        if (answer.grant() == null) {
            throw ApiException.invalid("Choose what the agent may reach");
        }
        try {
            return ConnectionGrant.CODEC.parse(JsonNodeOps.INSTANCE, answer.grant())
                    .getOrThrow(problem -> ApiException.invalid("The grant is not valid: " + problem));
        } catch (final ApiException exception) {
            throw exception;
        } catch (final RuntimeException exception) {
            // The grant's records refuse ids that are not canonical and projects granted twice.
            throw ApiException.invalid("The grant is not valid: " + exception.getMessage());
        }
    }

    /**
     * Finds a waiting sign-in of a person.
     *
     * @param person the person
     * @param state  the server's state
     * @return the sign-in
     * @throws ApiException with status 404 if there is none, and 403 while agents are switched off
     */
    @NotNull
    private Pending find(@NotNull final UserEntity person, @NotNull final String state) {
        if (!this.settings.agents().agentsEnabled()) {
            throw ApiException.forbidden("Agents are switched off on this server");
        }
        final OAuth2Authorization authorization = state.isBlank() ? null
                : this.authorizations.findByToken(state, STATE);
        if (authorization == null || !state.equals(authorization.getAttribute(OAuth2ParameterNames.STATE))
                || !person.username().equals(authorization.getPrincipalName())
                || authorization.getToken(OAuth2AuthorizationCode.class) != null) {
            throw ApiException.notFound("No sign-in of an agent is waiting for this answer");
        }
        final OAuth2AuthorizationRequest request = authorization.getAttribute(
                OAuth2AuthorizationRequest.class.getName());
        final RegisteredClient client = this.clients.findById(authorization.getRegisteredClientId());
        if (request == null || client == null) {
            throw ApiException.notFound("No sign-in of an agent is waiting for this answer");
        }
        final String redirect = request.getRedirectUri() != null ? request.getRedirectUri()
                : client.getRedirectUris().stream().findFirst().orElse("");
        return new Pending(authorization, request, client, redirect, state);
    }

    /**
     * A waiting sign-in.
     *
     * @param authorization the authorization that waits
     * @param request       the client's request
     * @param client        the client
     * @param redirect      where the code goes
     * @param state         the server's state
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Pending(@NotNull OAuth2Authorization authorization,
                           @NotNull OAuth2AuthorizationRequest request,
                           @NotNull RegisteredClient client,
                           @NotNull String redirect,
                           @NotNull String state) {
    }
}
