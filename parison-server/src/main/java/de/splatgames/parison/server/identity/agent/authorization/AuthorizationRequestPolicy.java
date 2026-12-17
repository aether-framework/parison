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

import de.splatgames.parison.server.identity.agent.authorization.client.RedirectAllowlist;
import de.splatgames.parison.server.identity.agent.authorization.token.ResourceIndicators;
import de.splatgames.parison.server.platform.settings.service.AgentSettings;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.util.Objects;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationValidator;
import org.springframework.security.oauth2.server.authorization.context.AuthorizationServerContextHolder;

/**
 * Checks an authorization request beyond what the protocol requires, before the person is asked anything.
 *
 * <p>After Spring's own checks (a registered redirect address, registered scopes), in this order:
 * <ol>
 *   <li>The redirect address is still on the installation's allowlist. An administrator who removes an address
 *       stops every client registered with it at its next sign-in. A refusal is answered with {@code 400} and sends
 *       the browser nowhere.</li>
 *   <li>Agents are switched on; otherwise the client gets {@code access_denied}.</li>
 *   <li>The {@code resource} parameter, if present, names the agents' endpoint under one of the server's own
 *       origins ({@link ResourceIndicators}, {@link PublicOrigin#own}); otherwise the client gets
 *       {@code invalid_target}.</li>
 * </ol>
 * PKCE with {@code S256} is required by every client's settings and checked by Spring.
 *
 * <p>Instances are thread-safe; the settings are read on every request.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AuthorizationRequestPolicy implements Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> {

    /**
     * Spring's checks, which run first.
     */
    @NotNull
    private final Consumer<OAuth2AuthorizationCodeRequestAuthenticationContext> spring =
            new OAuth2AuthorizationCodeRequestAuthenticationValidator();

    /**
     * Knows the agent settings.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Creates the policy.
     *
     * @param settings knows the agent settings
     */
    public AuthorizationRequestPolicy(@NotNull final ServerSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Checks a request.
     *
     * @param context the request and its client
     * @throws OAuth2AuthorizationCodeRequestAuthenticationException if a check fails
     */
    @Override
    public void accept(@NotNull final OAuth2AuthorizationCodeRequestAuthenticationContext context) {
        this.spring.accept(context);
        final OAuth2AuthorizationCodeRequestAuthenticationToken request = context.getAuthentication();
        final String redirect = request.getRedirectUri() != null ? request.getRedirectUri()
                : context.getRegisteredClient().getRedirectUris().stream().findFirst().orElse("");
        final AgentSettings agents = this.settings.agents();
        if (!new RedirectAllowlist(agents.redirectAllowlist()).admits(redirect)) {
            throw failure(OAuth2ErrorCodes.INVALID_REQUEST, "The redirect address is not on this server's allowlist",
                    request, null);
        }
        if (!agents.agentsEnabled()) {
            throw failure(OAuth2ErrorCodes.ACCESS_DENIED, "Agents are switched off on this server", request,
                    redirect);
        }
        final String issuer = AuthorizationServerContextHolder.getContext().getIssuer();
        final String resource = ResourceIndicators.resource(issuer);
        if (!ResourceIndicators.acceptable(request.getAdditionalParameters().get(ResourceIndicators.PARAMETER),
                PublicOrigin.ownOrigins(this.settings, issuer))) {
            throw failure(ResourceIndicators.INVALID_TARGET, "This server issues tokens only for " + resource,
                    request, redirect);
        }
    }

    /**
     * Creates a refusal.
     *
     * @param code        the error code
     * @param description what is wrong
     * @param request     the request
     * @param redirect    where to send the error, or {@code null} to send it nowhere
     * @return the exception
     */
    @NotNull
    private static OAuth2AuthorizationCodeRequestAuthenticationException failure(
            @NotNull final String code,
            @NotNull final String description,
            @NotNull final OAuth2AuthorizationCodeRequestAuthenticationToken request,
            @Nullable final String redirect) {
        final OAuth2AuthorizationCodeRequestAuthenticationToken answered =
                new OAuth2AuthorizationCodeRequestAuthenticationToken(request.getAuthorizationUri(),
                        request.getClientId(), (Authentication) request.getPrincipal(), redirect, request.getState(),
                        request.getScopes(), request.getAdditionalParameters());
        return new OAuth2AuthorizationCodeRequestAuthenticationException(new OAuth2Error(code, description, null),
                answered);
    }
}
