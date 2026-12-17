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

import de.splatgames.parison.server.identity.agent.authorization.AgentEndpoints;
import de.splatgames.parison.server.identity.agent.authorization.SignInEvents;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.platform.settings.service.AgentSettings;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.core.convert.converter.Converter;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.OAuth2ClientRegistration;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientRegistrationAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientRegistrationAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2ClientRegistrationAuthenticationValidator;
import org.springframework.security.oauth2.server.authorization.client.RegisteredClient;
import org.springframework.security.oauth2.server.authorization.converter.OAuth2ClientRegistrationRegisteredClientConverter;
import org.springframework.security.oauth2.server.authorization.settings.ClientSettings;
import org.springframework.security.oauth2.server.authorization.settings.OAuth2TokenFormat;
import org.springframework.security.oauth2.server.authorization.settings.TokenSettings;

/**
 * Decides which clients may register themselves (RFC 7591) and what a registered client may do.
 *
 * <h2>What a registration must be</h2>
 * <ul>
 *   <li>Agents and self-registration are switched on ({@link AgentSettings#agentsEnabled()},
 *       {@link AgentSettings#dynamicRegistration()}); otherwise the registration is refused with
 *       {@code access_denied}.</li>
 *   <li>Every redirect address is on the installation's allowlist ({@link RedirectAllowlist}); one address off it
 *       refuses the whole registration with {@code invalid_redirect_uri}. At least one address is required, at most
 *       {@value #MOST_REDIRECTS}.</li>
 *   <li>Grant types are {@code authorization_code}, optionally with {@code refresh_token}; response types
 *       {@code code}; scopes, if any, among {@link AgentEndpoints#SCOPES}; the client authenticates with
 *       {@code none} (a public client), {@code client_secret_basic} or {@code client_secret_post}. Anything else is
 *       {@code invalid_client_metadata}.</li>
 *   <li>The client's name, which the consent page shows only as the client's claim, has at most
 *       {@value #LONGEST_NAME} characters.</li>
 * </ul>
 *
 * <h2>What a registered client gets</h2>
 * Whatever it asked for: the code flow with refresh, PKCE required, the consent asked on every sign-in, both scopes,
 * reference (opaque) access tokens that live {@link #ACCESS_TOKEN_LIFETIME}, refresh tokens that live
 * {@link #REFRESH_TOKEN_LIFETIME} and are replaced on every use.
 *
 * <p>Instances are thread-safe; the settings are read on every registration.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ClientRegistrationPolicy {

    /**
     * The most redirect addresses one client registers.
     */
    public static final int MOST_REDIRECTS = 10;

    /**
     * The longest client name.
     */
    public static final int LONGEST_NAME = 128;

    /**
     * How long an access token works.
     */
    @NotNull
    public static final Duration ACCESS_TOKEN_LIFETIME = Duration.ofHours(1);

    /**
     * How long a refresh token works, unless it is used first.
     */
    @NotNull
    public static final Duration REFRESH_TOKEN_LIFETIME = Duration.ofDays(30);

    /**
     * Where registration errors are explained.
     */
    @NotNull
    private static final String ERROR_URI = "https://datatracker.ietf.org/doc/html/rfc7591#section-3.2.2";

    /**
     * The ways a client may authenticate at the token endpoint.
     */
    @NotNull
    private static final Set<String> AUTH_METHODS = Set.of("none", "client_secret_basic", "client_secret_post");

    /**
     * Knows the agent settings.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Records refused registrations.
     */
    @NotNull
    private final SignInEvents events;

    /**
     * Creates the policy.
     *
     * @param settings knows the agent settings
     * @param events   records refused registrations
     */
    public ClientRegistrationPolicy(@NotNull final ServerSettings settings, @NotNull final SignInEvents events) {
        this.settings = Objects.requireNonNull(settings, "settings");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Returns the token settings every client registered here gets.
     *
     * @return the settings
     */
    @NotNull
    public static TokenSettings tokenSettings() {
        return TokenSettings.builder().accessTokenFormat(OAuth2TokenFormat.REFERENCE)
                .accessTokenTimeToLive(ACCESS_TOKEN_LIFETIME).refreshTokenTimeToLive(REFRESH_TOKEN_LIFETIME)
                .reuseRefreshTokens(false).authorizationCodeTimeToLive(Duration.ofMinutes(5)).build();
    }

    /**
     * Returns the check of a registration request: the switches, then Spring's checks of addresses, then the rules
     * of this class.
     *
     * <p>A refusal is recorded in the security log ({@link SignInEvents}), at most once per address and error code
     * in a window.
     *
     * @return the check, which throws an {@link OAuth2AuthenticationException} with the RFC 7591 error code
     */
    @NotNull
    public Consumer<OAuth2ClientRegistrationAuthenticationContext> validator() {
        final Consumer<OAuth2ClientRegistrationAuthenticationContext> switches = context -> {
            final AgentSettings agents = this.settings.agents();
            if (!agents.agentsEnabled() || !agents.dynamicRegistration()) {
                throw error(OAuth2ErrorCodes.ACCESS_DENIED, "Clients cannot register themselves on this server");
            }
        };
        final Consumer<OAuth2ClientRegistrationAuthenticationContext> checks = switches
                .andThen(OAuth2ClientRegistrationAuthenticationValidator.DEFAULT_REDIRECT_URI_VALIDATOR)
                .andThen(OAuth2ClientRegistrationAuthenticationValidator.DEFAULT_JWK_SET_URI_VALIDATOR)
                .andThen(context -> this.check(context.<OAuth2ClientRegistrationAuthenticationToken>getAuthentication()
                        .getClientRegistration()));
        return context -> {
            try {
                checks.accept(context);
            } catch (final OAuth2AuthenticationException refused) {
                this.events.refused(SecurityEventKind.AGENT_REGISTRATION_REFUSED, refused.getError().getErrorCode(),
                        refused.getError().getErrorCode());
                throw refused;
            }
        };
    }

    /**
     * Returns the conversion of an accepted registration into the client that is stored.
     *
     * @return the conversion
     */
    @NotNull
    public static Converter<OAuth2ClientRegistration, RegisteredClient> converter() {
        final OAuth2ClientRegistrationRegisteredClientConverter spring =
                new OAuth2ClientRegistrationRegisteredClientConverter();
        return registration -> RegisteredClient.from(Objects.requireNonNull(spring.convert(registration),
                        "registered client"))
                .authorizationGrantTypes(types -> {
                    types.clear();
                    types.add(AuthorizationGrantType.AUTHORIZATION_CODE);
                    types.add(AuthorizationGrantType.REFRESH_TOKEN);
                })
                .scopes(scopes -> {
                    scopes.clear();
                    scopes.addAll(AgentEndpoints.SCOPES);
                })
                .clientSettings(ClientSettings.builder().requireProofKey(true).requireAuthorizationConsent(true)
                        .build())
                .tokenSettings(tokenSettings())
                .build();
    }

    /**
     * Checks a registration against the rules of this class.
     *
     * @param registration the registration
     * @throws OAuth2AuthenticationException if it breaks one
     */
    private void check(@NotNull final OAuth2ClientRegistration registration) {
        final List<String> redirects = registration.getRedirectUris();
        if (redirects == null || redirects.isEmpty() || redirects.size() > MOST_REDIRECTS) {
            throw error(OAuth2ErrorCodes.INVALID_REDIRECT_URI, "Register between 1 and " + MOST_REDIRECTS
                    + " redirect addresses");
        }
        final RedirectAllowlist allowlist = new RedirectAllowlist(this.settings.agents().redirectAllowlist());
        for (final String redirect : redirects) {
            if (!allowlist.admits(redirect)) {
                throw error(OAuth2ErrorCodes.INVALID_REDIRECT_URI, "The redirect address " + redirect
                        + " is not on this server's allowlist; an administrator can add it");
            }
        }
        final List<String> grants = registration.getGrantTypes();
        if (grants != null && !grants.isEmpty() && (!grants.contains("authorization_code")
                || !Set.of("authorization_code", "refresh_token").containsAll(grants))) {
            throw error("invalid_client_metadata", "Only authorization_code with refresh_token is offered");
        }
        final List<String> responses = registration.getResponseTypes();
        if (responses != null && !responses.isEmpty() && !List.of("code").containsAll(responses)) {
            throw error("invalid_client_metadata", "Only the response type code is offered");
        }
        final List<String> scopes = registration.getScopes();
        if (scopes != null && !AgentEndpoints.SCOPES.containsAll(scopes)) {
            throw error(OAuth2ErrorCodes.INVALID_SCOPE, "The scopes offered are " + String.join(" ",
                    AgentEndpoints.SCOPES));
        }
        final String method = registration.getTokenEndpointAuthenticationMethod();
        if (method != null && !AUTH_METHODS.contains(method)) {
            throw error("invalid_client_metadata", "A client authenticates with none, client_secret_basic or "
                    + "client_secret_post");
        }
        final String name = registration.getClientName();
        if (name != null && (name.isBlank() || name.length() > LONGEST_NAME)) {
            throw error("invalid_client_metadata", "A client name has 1 to " + LONGEST_NAME + " characters");
        }
    }

    /**
     * Creates a registration error.
     *
     * @param code        the RFC 7591 error code
     * @param description what is wrong, for the client's developer
     * @return the exception
     */
    @NotNull
    private static OAuth2AuthenticationException error(@NotNull final String code,
                                                       @Nullable final String description) {
        return new OAuth2AuthenticationException(new OAuth2Error(code, description, ERROR_URI));
    }
}
