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

package de.splatgames.parison.server.identity.agent.authorization.consent;

import de.splatgames.parison.server.identity.agent.authorization.AgentEndpoints;
import de.splatgames.parison.server.identity.agent.authorization.ConnectionLiveness;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationConsentAuthenticationContext;

/**
 * Makes the person's consent through the consent page the only way a code is issued.
 *
 * <h2>How a sign-in is consented</h2>
 * <ol>
 *   <li>Every authorization request asks for consent ({@link #ALWAYS}): each sign-in makes a connection of its own,
 *       with its own name, mode and grant, so no earlier consent counts. Consents are therefore never stored
 *       ({@link NotStored}).</li>
 *   <li>The authorization endpoint sends the browser to the consent page with the server's state. The page shows the
 *       request through the consent API and, when the person agrees with a fresh proof, the API creates the
 *       connection and keeps its id on the pending authorization ({@link AgentEndpoints#CONNECTION_ATTRIBUTE}).</li>
 *   <li>The page then posts the consent form to the authorization endpoint. {@link #customizer(ConnectionLiveness)}
 *       lets it through only when the authorization carries a connection that may act for the person who is signed
 *       in; a form posted without the API's consent, or for a connection revoked meanwhile, ends with
 *       {@code access_denied}. A forged cross-site form cannot succeed: it would need the server's state, which only
 *       the person's own consent page sees, and the consent API, which needs the CSRF token.</li>
 * </ol>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ConsentGate {

    /**
     * Asks for consent on every authorization request.
     */
    @NotNull
    public static final Predicate<OAuth2AuthorizationCodeRequestAuthenticationContext> ALWAYS = context -> true;

    /**
     * Prevents instantiation; the class only has static members.
     */
    private ConsentGate() {
    }

    /**
     * Returns the check of a posted consent form.
     *
     * @param liveness tells whether a connection may act
     * @return the check, which removes every authority from the consent when the authorization carries no connection
     *         that may act, so the endpoint answers {@code access_denied}
     */
    @NotNull
    public static Consumer<OAuth2AuthorizationConsentAuthenticationContext> customizer(
            @NotNull final ConnectionLiveness liveness) {
        Objects.requireNonNull(liveness, "liveness");
        return context -> {
            final OAuth2Authorization authorization = context.getAuthorization();
            final Object connection = authorization.getAttribute(AgentEndpoints.CONNECTION_ATTRIBUTE);
            final boolean consented = connection instanceof final String id
                    && liveness.check(id, authorization.getPrincipalName()).isPresent();
            if (!consented) {
                context.getAuthorizationConsent().authorities(Set::clear);
            }
        };
    }

    /**
     * Keeps no consents: each sign-in is consented on its own.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class NotStored implements OAuth2AuthorizationConsentService {

        /**
         * Creates the service.
         */
        public NotStored() {
            // Nothing is kept.
        }

        /**
         * Keeps nothing.
         *
         * @param authorizationConsent ignored
         */
        @Override
        public void save(@NotNull final OAuth2AuthorizationConsent authorizationConsent) {
            // Nothing is kept: a stored consent would let a later sign-in skip the consent page.
        }

        /**
         * Removes nothing.
         *
         * @param authorizationConsent ignored
         */
        @Override
        public void remove(@NotNull final OAuth2AuthorizationConsent authorizationConsent) {
            // Nothing is kept.
        }

        /**
         * Finds nothing.
         *
         * @param registeredClientId ignored
         * @param principalName      ignored
         * @return {@code null}
         */
        @Nullable
        @Override
        public OAuth2AuthorizationConsent findById(@NotNull final String registeredClientId,
                                                   @NotNull final String principalName) {
            return null;
        }
    }
}
