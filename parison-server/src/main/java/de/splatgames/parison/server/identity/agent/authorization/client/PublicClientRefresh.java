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

package de.splatgames.parison.server.identity.agent.authorization.client;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClientRepository;
import org.springframework.security.web.authentication.AuthenticationConverter;

/**
 * Lets a public client refresh its tokens with its client id alone.
 *
 * <p>Native and hosted agent clients register as public clients: they have no secret to keep, and PKCE protects their
 * code. Spring's authorization server authenticates a public client only together with a PKCE verifier, which a
 * refresh request has none of, so out of the box a public client could never refresh. OAuth 2.1 allows refresh tokens
 * for public clients when every refresh token works once ({@link ClientRegistrationPolicy#tokenSettings()} replaces it
 * on every use), which is what the agents' sign-in does.
 *
 * <p>The {@link Converter} takes a {@code POST} with {@code grant_type=refresh_token}, exactly one {@code client_id},
 * no {@code Authorization} header and no client secret or assertion; the {@link Provider} accepts it only for a
 * client registered with the authentication method {@code none}. A confidential client therefore still has to
 * authenticate, and the refresh token itself is checked against its client by the token endpoint as always.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class PublicClientRefresh {

    /**
     * Prevents instantiation; the class only holds the converter and the provider.
     */
    private PublicClientRefresh() {
    }

    /**
     * Reads a public client's refresh request.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Converter implements AuthenticationConverter {

        /**
         * Creates the converter.
         */
        public Converter() {
            // Stateless.
        }

        /**
         * Reads the client of a public client's refresh request.
         *
         * @param request the request
         * @return the unauthenticated client, or {@code null} for any other request
         */
        @Nullable
        @Override
        public Authentication convert(@NotNull final HttpServletRequest request) {
            final Map<String, String[]> parameters = request.getParameterMap();
            if (!HttpMethod.POST.matches(request.getMethod()) || request.getHeader(HttpHeaders.AUTHORIZATION) != null
                    || !AuthorizationGrantType.REFRESH_TOKEN.getValue().equals(request.getParameter(
                    OAuth2ParameterNames.GRANT_TYPE)) || parameters.containsKey(OAuth2ParameterNames.CLIENT_SECRET)
                    || parameters.containsKey("client_assertion")
                    || parameters.containsKey("client_assertion_type")) {
                return null;
            }
            final String[] clientIds = parameters.get(OAuth2ParameterNames.CLIENT_ID);
            if (clientIds == null || clientIds.length != 1 || clientIds[0].isBlank()) {
                return null;
            }
            return new OAuth2ClientAuthenticationToken(clientIds[0], ClientAuthenticationMethod.NONE, null,
                    Map.of(OAuth2ParameterNames.GRANT_TYPE, AuthorizationGrantType.REFRESH_TOKEN.getValue()));
        }
    }

    /**
     * Authenticates a public client's refresh request.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Provider implements AuthenticationProvider {

        /**
         * Knows the clients.
         */
        @NotNull
        private final RegisteredClientRepository clients;

        /**
         * Creates the provider.
         *
         * @param clients knows the clients
         */
        public Provider(@NotNull final RegisteredClientRepository clients) {
            this.clients = Objects.requireNonNull(clients, "clients");
        }

        /**
         * Authenticates a public client by its id, for refreshing only.
         *
         * @param authentication the client
         * @return the authenticated client, or {@code null} for anything that is not a public client's refresh
         * @throws OAuth2AuthenticationException with {@code invalid_client} for an unknown client or one that is not
         *                                       public
         */
        @Nullable
        @Override
        public Authentication authenticate(@NotNull final Authentication authentication) {
            final OAuth2ClientAuthenticationToken client = (OAuth2ClientAuthenticationToken) authentication;
            if (!ClientAuthenticationMethod.NONE.equals(client.getClientAuthenticationMethod())
                    || !AuthorizationGrantType.REFRESH_TOKEN.getValue().equals(client.getAdditionalParameters()
                    .get(OAuth2ParameterNames.GRANT_TYPE))) {
                return null;
            }
            final RegisteredClient registered = this.clients.findByClientId(String.valueOf(client.getPrincipal()));
            if (registered == null || !registered.getClientAuthenticationMethods().contains(
                    ClientAuthenticationMethod.NONE)) {
                throw new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_CLIENT);
            }
            return new OAuth2ClientAuthenticationToken(registered, ClientAuthenticationMethod.NONE, null);
        }

        /**
         * Tells which authentications this provider reads.
         *
         * @param authentication the type
         * @return {@code true} for client authentications
         */
        @Override
        public boolean supports(@NotNull final Class<?> authentication) {
            return OAuth2ClientAuthenticationToken.class.isAssignableFrom(authentication);
        }
    }
}
