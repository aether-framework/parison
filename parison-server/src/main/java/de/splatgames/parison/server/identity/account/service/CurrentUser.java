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

package de.splatgames.parison.server.identity.account.service;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Returns the account of the user the current request acts for, whether it logged in with a session or a token.
 *
 * <p>The account is read from the database on every call, so a change such as revoked administration applies to the
 * next request, not only to the next login. The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class CurrentUser {

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Creates the component.
     *
     * @param users stores accounts
     * @throws NullPointerException if {@code users} is {@code null}
     */
    public CurrentUser(@NotNull final UserRepository users) {
        this.users = Objects.requireNonNull(users, "users");
    }

    /**
     * Returns the account of the current request.
     *
     * @return the enabled account
     * @throws ApiException with status 401 if the request is not logged in or the account is gone or disabled
     */
    @NotNull
    @Transactional(readOnly = true)
    public UserEntity require() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || authentication instanceof AnonymousAuthenticationToken
                || !authentication.isAuthenticated()) {
            throw ApiException.unauthorized("Log in first");
        }
        return this.users.findByUsername(authentication.getName()).filter(UserEntity::active)
                .orElseThrow(() -> ApiException.unauthorized("The account is disabled or no longer exists"));
    }

    /**
     * Tells whether the current request is authenticated with an API token rather than a browser session.
     *
     * <p>Tools and CI jobs use tokens; only what a person does in the browser counts as opening a document.
     *
     * @return {@code true} if the request carries a valid API token
     */
    public boolean viaApiToken() {
        return this.apiTokenName() != null;
    }

    /**
     * Returns the name of the API token the current request is authenticated with.
     *
     * @return the name the user gave the token, or {@code null} if the request uses a browser session or is not
     *         logged in
     */
    @Nullable
    public String apiTokenName() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.getDetails() instanceof final ApiTokenDetails details
                ? details.name() : null;
    }

    /**
     * The authentication details that mark a request authenticated with an API token rather than a browser session.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param name the name the user gave the token, copied when the request was authenticated
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ApiTokenDetails(@NotNull String name) {

        /**
         * Validates the name.
         *
         * @throws NullPointerException if {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ApiTokenDetails {
            Objects.requireNonNull(name, "name");
        }
    }
}
