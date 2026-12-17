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

package de.splatgames.parison.server.identity.secondfactor.service;

import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.service.signin.AccountUserDetailsService;
import de.splatgames.parison.server.identity.account.service.signin.OwnSessions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;

/**
 * Signs a browser in, and keeps what a ceremony needs between its two requests in the browser's session.
 *
 * <h2>Signing in</h2>
 * {@link #signIn(UserEntity, List, HttpServletRequest, HttpServletResponse)} gives the browser a new session id (so
 * an id known before is worthless after), drops a waiting second step, stores an authentication with the account's
 * roles and the factors it was proven with, and notes the browser and system for the account's session list. Every
 * way of signing in a browser (password, password and second factor, passkey, invitation) ends here.
 *
 * <h2>Factors</h2>
 * Each proven factor is a {@link FactorGrantedAuthority} with the time it was proven: {@code FACTOR_PASSWORD},
 * {@link #TOTP}, {@link #RECOVERY_CODE} and {@code FACTOR_WEBAUTHN}. {@link #confirm(FactorGrantedAuthority,
 * HttpServletRequest, HttpServletResponse)} adds a freshly proven one to the current sign-in, which is how a person
 * confirms it is them before changing how they sign in.
 *
 * <h2>Ceremony state</h2>
 * {@link #keep(HttpServletRequest, String, Serializable)} and {@link #take(HttpServletRequest, String, Class)}
 * store a value under a name in the session and take it out again; a value is used once. The component is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class BrowserSignIn {

    /**
     * The factor of an authenticator code; Spring Security has no constant of its own for it.
     */
    public static final String TOTP = "FACTOR_TOTP";

    /**
     * The factor of a recovery code, which stands in for the authenticator code or passkey.
     */
    public static final String RECOVERY_CODE = "FACTOR_RECOVERY_CODE";

    /**
     * The session attribute of a waiting second step.
     */
    static final String PENDING = "parison.signIn.pending";

    /**
     * Stores the security context in the session.
     */
    @NotNull
    private final SecurityContextRepository contexts;

    /**
     * Creates the component.
     *
     * @param contexts stores the security context in the session
     * @throws NullPointerException if {@code contexts} is {@code null}
     */
    public BrowserSignIn(@NotNull final SecurityContextRepository contexts) {
        this.contexts = Objects.requireNonNull(contexts, "contexts");
    }

    /**
     * Builds a factor proven at a time.
     *
     * @param authority the factor's authority, such as {@code FACTOR_PASSWORD}
     * @param at        when it was proven
     * @return the factor
     */
    @NotNull
    public static FactorGrantedAuthority factor(@NotNull final String authority, @NotNull final Instant at) {
        return FactorGrantedAuthority.withAuthority(authority).issuedAt(at).build();
    }

    /**
     * Signs the browser of a request in.
     *
     * <p>The session gets a new id and loses everything it held before: a pending step, a provider's sign-in
     * marker with its ID token, a test result, an authorization request or passkey options left from earlier. A
     * browser that signed in as one person and then as another must never carry the first one's provider session
     * into the second's sign-out.
     *
     * @param user     the account
     * @param factors  the factors the sign-in was proven with
     * @param request  the request, whose session receives the sign-in
     * @param response the response, which receives the session cookie
     */
    public void signIn(@NotNull final UserEntity user,
                       @NotNull final List<FactorGrantedAuthority> factors,
                       @NotNull final HttpServletRequest request,
                       @NotNull final HttpServletResponse response) {
        final HttpSession existing = request.getSession(false);
        if (existing != null) {
            request.changeSessionId();
            final HttpSession session = Objects.requireNonNull(request.getSession(false));
            for (final String name : Collections.list(session.getAttributeNames())) {
                session.removeAttribute(name);
            }
        }
        final List<GrantedAuthority> authorities = new ArrayList<>(AccountUserDetailsService.authorities(user));
        authorities.addAll(factors);
        this.store(UsernamePasswordAuthenticationToken.authenticated(user.username(), null, authorities), request,
                response);
        OwnSessions.remember(request);
    }

    /**
     * Adds a freshly proven factor to the current sign-in, replacing an older proof of the same factor.
     *
     * @param factor   the factor
     * @param request  the request
     * @param response the response
     * @throws IllegalStateException if the request is not signed in
     */
    public void confirm(@NotNull final FactorGrantedAuthority factor,
                        @NotNull final HttpServletRequest request,
                        @NotNull final HttpServletResponse response) {
        final Authentication current = SecurityContextHolder.getContext().getAuthentication();
        if (current == null || !current.isAuthenticated()) {
            throw new IllegalStateException("Nobody is signed in");
        }
        final Collection<? extends GrantedAuthority> held = current.getAuthorities();
        final List<GrantedAuthority> authorities = new ArrayList<>(held.size() + 1);
        for (final GrantedAuthority authority : held) {
            if (!factor.getAuthority().equals(authority.getAuthority())) {
                authorities.add(authority);
            }
        }
        authorities.add(factor);
        this.store(UsernamePasswordAuthenticationToken.authenticated(current.getName(), null, authorities), request,
                response);
    }

    /**
     * Starts waiting for a second step: the browser gets a new session id and stays signed out.
     *
     * @param pending the step
     * @param request the request
     */
    public void startPending(@NotNull final PendingSignIn pending, @NotNull final HttpServletRequest request) {
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        request.getSession(true).setAttribute(PENDING, pending);
    }

    /**
     * Returns the waiting second step of a request's browser.
     *
     * @param request the request
     * @return the step, or empty if none waits
     */
    @NotNull
    public Optional<PendingSignIn> pending(@NotNull final HttpServletRequest request) {
        final HttpSession session = request.getSession(false);
        return session != null && session.getAttribute(PENDING) instanceof PendingSignIn pending ? Optional.of(pending)
                : Optional.empty();
    }

    /**
     * Replaces the waiting second step, such as after a wrong code.
     *
     * @param pending the new state, or {@code null} to drop the step
     * @param request the request
     */
    public void updatePending(@Nullable final PendingSignIn pending, @NotNull final HttpServletRequest request) {
        final HttpSession session = request.getSession(false);
        if (session == null) {
            return;
        }
        if (pending == null) {
            session.removeAttribute(PENDING);
        } else {
            session.setAttribute(PENDING, pending);
        }
    }

    /**
     * Keeps a value of a ceremony in the session until {@link #take(HttpServletRequest, String, Class)}.
     *
     * @param request the request
     * @param name    the name of the value
     * @param value   the value
     */
    public void keep(@NotNull final HttpServletRequest request,
                     @NotNull final String name,
                     @NotNull final Serializable value) {
        request.getSession(true).setAttribute(name, value);
    }

    /**
     * Takes a kept value out of the session.
     *
     * @param request the request
     * @param name    the name of the value
     * @param type    the type of the value
     * @param <T>     the type of the value
     * @return the value, or empty if none of the type is kept under the name
     */
    @NotNull
    public <T> Optional<T> take(@NotNull final HttpServletRequest request,
                                @NotNull final String name,
                                @NotNull final Class<T> type) {
        final HttpSession session = request.getSession(false);
        if (session == null) {
            return Optional.empty();
        }
        final Object value = session.getAttribute(name);
        session.removeAttribute(name);
        return type.isInstance(value) ? Optional.of(type.cast(value)) : Optional.empty();
    }

    /**
     * Stores an authentication as the request's and the session's security context.
     *
     * @param authentication the authentication
     * @param request        the request
     * @param response       the response
     */
    private void store(@NotNull final Authentication authentication,
                       @NotNull final HttpServletRequest request,
                       @NotNull final HttpServletResponse response) {
        final SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(authentication);
        SecurityContextHolder.setContext(context);
        this.contexts.saveContext(context, request, response);
    }
}
