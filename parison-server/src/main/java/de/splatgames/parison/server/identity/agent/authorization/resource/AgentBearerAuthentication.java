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

import de.splatgames.parison.server.identity.agent.authorization.AgentEndpoints;
import de.splatgames.parison.server.identity.agent.authorization.ConnectionLiveness;
import de.splatgames.parison.server.identity.agent.authorization.PublicOrigin;
import de.splatgames.parison.server.identity.agent.authorization.SignInEvents;
import de.splatgames.parison.server.identity.agent.authorization.token.ResourceIndicators;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenClaimNames;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;

/**
 * Checks the bearer credential of a request at the agents' endpoint, in the same process as the authorization
 * server, on every request.
 *
 * <h2>What is accepted</h2>
 * <ul>
 *   <li>An access token ({@value AgentEndpoints#ACCESS_TOKEN_PREFIX}) that the authorization server issued, that is
 *       its authorization's current access token, not expired, not revoked, whose audience is the agents' endpoint
 *       under one of the server's own origins for this request ({@link PublicOrigin#own}: the public address, the
 *       origin the request came through, or a local address of this machine on the port it arrived at), and whose
 *       authorization names a connection that may act ({@link ConnectionLiveness}) for the person the token was
 *       issued to. A token issued over the public address thus works on the same server reached locally, and one
 *       issued locally works over the public address; a token bound to any other origin is refused.</li>
 *   <li>A connection key (any other credential starting with {@value AgentEndpoints#PREFIX}) that the connection keys
 *       accept, whose connection may act. A key carries both scopes; what it may do is its connection's grant.</li>
 * </ul>
 * Everything else, a personal API token above all, is refused with {@code invalid_token} before any lookup that
 * could tell one refusal from another. The answer never says which check failed. A refusal is recorded in the
 * security log ({@link SignInEvents}), at most once per address in a window, never with the credential.
 *
 * <p>The tokens of the authorization server are looked up by value, so a refresh token, an authorization code or a
 * made-up value never passes as an access token.
 *
 * <p>Instances are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentBearerAuthentication implements AuthenticationManagerResolver<HttpServletRequest> {

    /**
     * The description of every refusal.
     */
    @NotNull
    static final String REFUSED = "The token is unknown, expired or revoked, belongs to another server, or its "
            + "connection cannot act; connect the agent again";

    /**
     * Finds tokens.
     */
    @NotNull
    private final OAuth2AuthorizationService authorizations;

    /**
     * Tells whether a connection may act.
     */
    @NotNull
    private final ConnectionLiveness liveness;

    /**
     * Knows the public address.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Records refused credentials.
     */
    @NotNull
    private final SignInEvents events;

    /**
     * Creates the check.
     *
     * @param authorizations finds tokens
     * @param liveness       tells whether a connection may act
     * @param settings       knows the public address
     * @param events         records refused credentials
     */
    public AgentBearerAuthentication(@NotNull final OAuth2AuthorizationService authorizations,
                                     @NotNull final ConnectionLiveness liveness,
                                     @NotNull final ServerSettings settings,
                                     @NotNull final SignInEvents events) {
        this.authorizations = Objects.requireNonNull(authorizations, "authorizations");
        this.liveness = Objects.requireNonNull(liveness, "liveness");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Returns the check of one request's credential.
     *
     * @param request the request
     * @return the authentication manager, which answers an {@link AgentAuthentication} or throws
     *         {@link InvalidBearerTokenException}
     */
    @NotNull
    @Override
    public AuthenticationManager resolve(@NotNull final HttpServletRequest request) {
        final Predicate<String> resource = audience -> ResourceIndicators.origin(audience)
                .filter(origin -> PublicOrigin.own(this.settings, request, origin)).isPresent();
        return authentication -> {
            if (!(authentication instanceof final BearerTokenAuthenticationToken bearer)) {
                throw new InvalidBearerTokenException(REFUSED);
            }
            try {
                return this.authenticate(bearer.getToken(), resource);
            } catch (final InvalidBearerTokenException refused) {
                this.events.refused(SecurityEventKind.AGENT_TOKEN_REFUSED, "refused", "invalid_token");
                throw refused;
            }
        };
    }

    /**
     * Checks a credential.
     *
     * @param token    the credential
     * @param resource tells whether an audience names the agents' endpoint under one of the server's own origins
     * @return the authentication
     * @throws InvalidBearerTokenException if the credential is refused
     */
    @NotNull
    AgentAuthentication authenticate(@NotNull final String token, @NotNull final Predicate<String> resource) {
        if (!token.startsWith(AgentEndpoints.PREFIX)) {
            throw new InvalidBearerTokenException(REFUSED);
        }
        if (!token.startsWith(AgentEndpoints.ACCESS_TOKEN_PREFIX)) {
            final ConnectionLiveness.Live live = this.liveness.checkKey(token)
                    .orElseThrow(() -> new InvalidBearerTokenException(REFUSED));
            return new AgentAuthentication(live.connection(), live.person().username(), AgentEndpoints.SCOPES);
        }
        final OAuth2Authorization authorization = this.authorizations.findByToken(token,
                OAuth2TokenType.ACCESS_TOKEN);
        final OAuth2Authorization.Token<OAuth2AccessToken> access = authorization == null ? null
                : authorization.getAccessToken();
        if (authorization == null || access == null || !access.getToken().getTokenValue().equals(token)
                || !active(access) || !boundTo(access.getClaims(), resource)) {
            throw new InvalidBearerTokenException(REFUSED);
        }
        final Optional<ConnectionLiveness.Live> live = authorization.getAttribute(
                AgentEndpoints.CONNECTION_ATTRIBUTE) instanceof final String connection
                ? this.liveness.check(connection, authorization.getPrincipalName()) : Optional.empty();
        return live.map(found -> new AgentAuthentication(found.connection(), found.person().username(),
                access.getToken().getScopes())).orElseThrow(() -> new InvalidBearerTokenException(REFUSED));
    }

    /**
     * Tells whether a token is active now: not invalidated and not expired.
     *
     * <p>The time the token was issued is not compared with the clock. A token found here was issued by this server
     * for use at once; it lies ahead of the clock only when the clock was set back since, which is no reason to refuse
     * the agent.
     *
     * @param access the token
     * @return {@code true} if active
     */
    private static boolean active(@NotNull final OAuth2Authorization.Token<OAuth2AccessToken> access) {
        final Instant now = Instant.now();
        final Instant expires = access.getToken().getExpiresAt();
        return !access.isInvalidated() && expires != null && now.isBefore(expires);
    }

    /**
     * Tells whether a token's audience names the agents' endpoint under one of the server's own origins.
     *
     * @param claims   the token's stored claims, or {@code null}
     * @param resource tells whether an audience names the endpoint under one of the server's own origins
     * @return {@code true} if one of the audience's values does
     */
    private static boolean boundTo(@Nullable final Map<String, Object> claims,
                                   @NotNull final Predicate<String> resource) {
        final Object audience = claims == null ? null : claims.get(OAuth2TokenClaimNames.AUD);
        if (audience instanceof final Collection<?> values) {
            return values.stream().anyMatch(value -> value instanceof final String text && resource.test(text));
        }
        return audience instanceof final String text && resource.test(text);
    }
}
