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

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;

/**
 * Sends a person who is not signed in from the authorization endpoint to the shell's login, which returns to the
 * authorization request afterwards.
 *
 * <p>The answer is {@code 302} to {@code /login?next=<path and query, URL-encoded>}. The address is relative, so the
 * browser stays on the origin it came from, and {@code next} is always a path on this server, which the login opens
 * as a whole page after signing in. The client's parameters travel unchanged inside {@code next}; the authorization
 * endpoint checks them again when the browser returns.
 *
 * <p>The entry point is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LoginRedirect implements AuthenticationEntryPoint {

    /**
     * Creates the entry point.
     */
    public LoginRedirect() {
        // Stateless.
    }

    /**
     * Sends the browser to the login.
     *
     * @param request   the refused request
     * @param response  the response
     * @param exception why the request was refused
     */
    @Override
    public void commence(@NotNull final HttpServletRequest request,
                         @NotNull final HttpServletResponse response,
                         @NotNull final AuthenticationException exception) {
        final String query = request.getQueryString();
        final String next = request.getRequestURI() + (query == null ? "" : "?" + query);
        response.setStatus(HttpStatus.FOUND.value());
        response.setHeader(HttpHeaders.LOCATION, AgentEndpoints.LOGIN_PAGE + "?next="
                + URLEncoder.encode(next, StandardCharsets.UTF_8));
    }
}
