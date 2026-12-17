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

package de.splatgames.parison.server.identity.agent.authorization.token;

import de.splatgames.parison.server.identity.agent.authorization.AgentEndpoints;
import de.splatgames.parison.server.identity.agent.authorization.ConnectionLiveness;
import de.splatgames.parison.server.identity.agent.authorization.PublicOrigin;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.io.Serial;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.oauth2.core.ClaimAccessor;
import org.springframework.security.oauth2.core.OAuth2AccessToken;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.OAuth2RefreshToken;
import org.springframework.security.oauth2.core.OAuth2Token;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationGrantAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenClaimNames;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenGenerator;

/**
 * Makes the access and refresh tokens of agents: opaque, prefixed, bound to the agents' endpoint, and only for a
 * connection that still holds.
 *
 * <h2>Tokens</h2>
 * An access token is {@value AgentEndpoints#ACCESS_TOKEN_PREFIX} followed by 43 characters of base64url over 32
 * random bytes; a refresh token is {@value AgentEndpoints#REFRESH_TOKEN_PREFIX} followed by the same. The prefixes
 * keep agent tokens out of the personal API tokens' filter, which takes only {@code pat_}, and make a leaked token
 * easy to find. Neither carries meaning: the server looks every token up, so revoking takes effect on the next call.
 *
 * <h2>Checks while issuing</h2>
 * <ul>
 *   <li>The {@code resource} parameter of the token request, if present, names the agents' endpoint under one of
 *       the server's own origins ({@link ResourceIndicators}, {@link PublicOrigin#own}); otherwise the request fails
 *       with {@code invalid_target}.</li>
 *   <li>The authorization carries a connection ({@link AgentEndpoints#CONNECTION_ATTRIBUTE}) that the
 *       {@link ConnectionLiveness} still accepts; otherwise the request fails with {@code invalid_grant}. A revoked
 *       connection, a disabled person or agents switched off thus also stop refreshing.</li>
 * </ul>
 * The access token's claims name the issuer, the person, the client, the scopes and, as its audience, the agents'
 * endpoint, under the origin the client named in {@code resource} or, without one, the origin it asked through; the
 * agents' endpoint checks that audience on every call.
 *
 * <p>Instances are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentTokenGenerator implements OAuth2TokenGenerator<OAuth2Token> {

    /**
     * Makes the random part of tokens.
     */
    @NotNull
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Where the resource error is explained.
     */
    @NotNull
    private static final String RESOURCE_ERROR_URI = "https://datatracker.ietf.org/doc/html/rfc8707#section-2";

    /**
     * Tells whether a connection still holds.
     */
    @NotNull
    private final ConnectionLiveness liveness;

    /**
     * Knows the public address, which names the server's own origins with its local addresses.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Creates the generator.
     *
     * @param liveness tells whether a connection still holds
     * @param settings knows the public address
     */
    public AgentTokenGenerator(@NotNull final ConnectionLiveness liveness, @NotNull final ServerSettings settings) {
        this.liveness = Objects.requireNonNull(liveness, "liveness");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Makes an access or a refresh token.
     *
     * @param context what the token is for
     * @return the token, or {@code null} for any other kind of token, which other generators make
     * @throws OAuth2AuthenticationException with {@code invalid_target} for another resource and
     *                                       {@code invalid_grant} for a connection that no longer holds
     */
    @Nullable
    @Override
    public OAuth2Token generate(@NotNull final OAuth2TokenContext context) {
        final boolean access = OAuth2TokenType.ACCESS_TOKEN.equals(context.getTokenType());
        if (!access && !OAuth2TokenType.REFRESH_TOKEN.equals(context.getTokenType())) {
            return null;
        }
        if (access && !OAuth2TokenFormat.REFERENCE.equals(context.getRegisteredClient().getTokenSettings()
                .getAccessTokenFormat())) {
            return null;
        }
        final String issuer = context.getAuthorizationServerContext().getIssuer();
        final String served = ResourceIndicators.resource(issuer);
        final Object requested = context.getAuthorizationGrant()
                instanceof final OAuth2AuthorizationGrantAuthenticationToken grant
                ? grant.getAdditionalParameters().get(ResourceIndicators.PARAMETER) : null;
        if (!ResourceIndicators.acceptable(requested, PublicOrigin.ownOrigins(this.settings, issuer))) {
            throw new OAuth2AuthenticationException(new OAuth2Error(ResourceIndicators.INVALID_TARGET,
                    "This server issues tokens only for " + served, RESOURCE_ERROR_URI));
        }
        final String resource = ResourceIndicators.bound(requested, served);
        this.requireLiveConnection(context.getAuthorization());
        final Instant issued = Instant.now();
        if (!access) {
            return new OAuth2RefreshToken(AgentEndpoints.REFRESH_TOKEN_PREFIX + random(), issued,
                    issued.plus(context.getRegisteredClient().getTokenSettings().getRefreshTokenTimeToLive()));
        }
        final Instant expires = issued.plus(context.getRegisteredClient().getTokenSettings()
                .getAccessTokenTimeToLive());
        // Plain JDK collections only: the authorization store writes the claims as JSON with type information and
        // reads back only the collection types Spring Security allows, which the immutable List.of and Set.of are
        // not among.
        final Set<String> scopes = Collections.unmodifiableSet(new HashSet<>(context.getAuthorizedScopes()));
        final Map<String, Object> claims = new HashMap<>();
        claims.put(OAuth2TokenClaimNames.ISS, context.getAuthorizationServerContext().getIssuer());
        claims.put(OAuth2TokenClaimNames.SUB, context.getPrincipal().getName());
        claims.put(OAuth2TokenClaimNames.AUD, Collections.singletonList(resource));
        claims.put(OAuth2TokenClaimNames.IAT, issued);
        claims.put(OAuth2TokenClaimNames.NBF, issued);
        claims.put(OAuth2TokenClaimNames.EXP, expires);
        claims.put(OAuth2TokenClaimNames.JTI, UUID.randomUUID().toString());
        claims.put("client_id", context.getRegisteredClient().getClientId());
        claims.put("scope", scopes);
        return new ClaimedAccessToken(AgentEndpoints.ACCESS_TOKEN_PREFIX + random(), issued, expires, scopes, claims);
    }

    /**
     * Refuses to issue for an authorization without a connection that still holds.
     *
     * @param authorization the authorization the token is issued from, or {@code null} for a grant without one
     * @throws OAuth2AuthenticationException with {@code invalid_grant} if there is no such connection
     */
    private void requireLiveConnection(@Nullable final OAuth2Authorization authorization) {
        final Object connection = authorization == null ? null
                : authorization.getAttribute(AgentEndpoints.CONNECTION_ATTRIBUTE);
        if (!(connection instanceof final String id) || this.liveness.check(id,
                authorization.getPrincipalName()).isEmpty()) {
            throw new OAuth2AuthenticationException(new OAuth2Error(OAuth2ErrorCodes.INVALID_GRANT,
                    "The connection was revoked, its person cannot sign in, or agents are switched off", null));
        }
    }

    /**
     * Returns 32 random bytes as base64url without padding.
     *
     * @return 43 characters
     */
    @NotNull
    private static String random() {
        final byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    /**
     * An access token with its claims, which the authorization server stores beside it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ClaimedAccessToken extends OAuth2AccessToken implements ClaimAccessor {

        /**
         * The version of the serialized form.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * The claims.
         */
        @NotNull
        private final transient Map<String, Object> claims;

        /**
         * Creates the token.
         *
         * @param value   the token's value
         * @param issued  when it was issued
         * @param expires when it expires
         * @param scopes  its scopes
         * @param claims  its claims
         */
        private ClaimedAccessToken(@NotNull final String value,
                                   @NotNull final Instant issued,
                                   @NotNull final Instant expires,
                                   @NotNull final Set<String> scopes,
                                   @NotNull final Map<String, Object> claims) {
            super(TokenType.BEARER, value, issued, expires, scopes);
            this.claims = claims;
        }

        /**
         * Returns the claims.
         *
         * @return the claims
         */
        @NotNull
        @Override
        public Map<String, Object> getClaims() {
            return this.claims;
        }
    }
}
