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

import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Marks every request secure while the server's public address is {@code https}.
 *
 * <p>Parison usually runs behind a proxy that ends TLS and forwards plain HTTP, so the server cannot tell from the
 * connection whether the browser used TLS. The public address says how people reach the server: when it is
 * {@code https}, every request is treated as secure. Spring Session and the CSRF protection then mark their cookies
 * {@code Secure}, so a browser never sends them over plain HTTP, and Spring Security sends
 * {@code Strict-Transport-Security}. With an {@code http} address or none, requests keep what the connection says.
 *
 * <p>The filter runs first, before the session filter. It is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SecureRequests extends OncePerRequestFilter {

    /**
     * Knows the public address.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Creates the filter.
     *
     * @param settings knows the public address
     * @throws NullPointerException if {@code settings} is {@code null}
     */
    public SecureRequests(@NotNull final ServerSettings settings) {
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Passes the request on, marked secure if the public address is {@code https}.
     *
     * @param request  the request
     * @param response the response
     * @param chain    the rest of the filter chain
     * @throws ServletException if a later filter fails
     * @throws IOException      if a later filter fails
     */
    @Override
    protected void doFilterInternal(@NotNull final HttpServletRequest request,
                                    @NotNull final HttpServletResponse response,
                                    @NotNull final FilterChain chain) throws ServletException, IOException {
        if (!request.isSecure() && this.settings.secure()) {
            chain.doFilter(new Secure(request), response);
        } else {
            chain.doFilter(request, response);
        }
    }

    /**
     * A request that says it arrived over TLS.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Secure extends HttpServletRequestWrapper {

        /**
         * Wraps a request.
         *
         * @param request the request
         */
        private Secure(@NotNull final HttpServletRequest request) {
            super(request);
        }

        /**
         * Tells that the request arrived over TLS.
         *
         * @return {@code true}
         */
        @Override
        public boolean isSecure() {
            return true;
        }
    }
}
