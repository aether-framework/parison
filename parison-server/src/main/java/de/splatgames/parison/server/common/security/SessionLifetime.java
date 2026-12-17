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

package de.splatgames.parison.server.common.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Ends a browser session once it is older than the absolute lifetime, however busy it was.
 *
 * <p>The idle timeout ends a session that is left alone; a session that keeps being used would otherwise live
 * forever, and with it a stolen session cookie. This filter runs after the session store and before the security
 * filters: a session created longer than the lifetime ago is invalidated, so the request goes on as one without a
 * session and has to sign in again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SessionLifetime extends OncePerRequestFilter {

    /**
     * The property that holds the lifetime.
     */
    static final String PROPERTY = "parison.session.max-lifetime";

    /**
     * The longest a session lives.
     */
    @NotNull
    private final Duration lifetime;

    /**
     * The source of time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the filter.
     *
     * @param lifetime the longest a session lives; positive
     * @param clock    the source of time
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the lifetime is not positive
     */
    SessionLifetime(@NotNull final Duration lifetime, @NotNull final Clock clock) {
        this.lifetime = Objects.requireNonNull(lifetime, "lifetime");
        this.clock = Objects.requireNonNull(clock, "clock");
        if (lifetime.isNegative() || lifetime.isZero()) {
            throw new IllegalArgumentException(PROPERTY + " must be positive; it is " + lifetime);
        }
    }

    /**
     * Invalidates a session that outlived the lifetime, then lets the request go on.
     *
     * @param request  the request
     * @param response the response
     * @param chain    the rest of the filters
     * @throws ServletException if a later filter fails
     * @throws IOException      if a later filter fails
     */
    @Override
    protected void doFilterInternal(@NotNull final HttpServletRequest request,
                                    @NotNull final HttpServletResponse response,
                                    @NotNull final FilterChain chain) throws ServletException, IOException {
        final HttpSession session = request.getSession(false);
        if (session != null && Instant.ofEpochMilli(session.getCreationTime()).plus(this.lifetime)
                .isBefore(this.clock.instant())) {
            session.invalidate();
        }
        chain.doFilter(request, response);
    }
}
