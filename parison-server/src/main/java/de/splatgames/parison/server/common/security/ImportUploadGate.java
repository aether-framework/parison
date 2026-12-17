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

import de.splatgames.parison.server.common.web.RequestBodyLimit;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses a large multipart upload from somebody who is not signed in before anything reads its parts.
 *
 * <p>The import of files accepts multipart bodies far above the general body limit
 * ({@link RequestBodyLimit#isLargeUpload(HttpServletRequest)}), and the servlet container spools their parts to disk
 * as soon as anything asks for a parameter, which the CSRF check does for a request without the CSRF header. This
 * filter runs right after the session's login is loaded and before the CSRF check, and answers {@code 401} to such a
 * request unless it comes from a signed-in session or carries an API token, which the token filter checks later.
 *
 * <p>The filter is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RequestBodyLimit
 */
final class ImportUploadGate extends OncePerRequestFilter {

    /**
     * Writes the refusal.
     */
    @NotNull
    private final ProblemResponses problems;

    /**
     * Creates the filter.
     *
     * @param problems writes the refusal
     * @throws NullPointerException if {@code problems} is {@code null}
     */
    ImportUploadGate(@NotNull final ProblemResponses problems) {
        this.problems = Objects.requireNonNull(problems, "problems");
    }

    /**
     * Refuses a large upload without a login and passes every other request on.
     *
     * @param request  the request
     * @param response the response
     * @param chain    the rest of the filter chain
     * @throws ServletException if a later filter fails
     * @throws IOException      if a later filter fails or the refusal cannot be written
     */
    @Override
    protected void doFilterInternal(@NotNull final HttpServletRequest request,
                                    @NotNull final HttpServletResponse response,
                                    @NotNull final FilterChain chain) throws ServletException, IOException {
        if (RequestBodyLimit.isLargeUpload(request) && !signedIn() && !ApiTokenFilter.hasBearerToken(request)) {
            response.setHeader("Connection", "close");
            this.problems.commence(request, response, new InsufficientAuthenticationException("An upload of files "
                    + "needs a login"));
            return;
        }
        chain.doFilter(request, response);
    }

    /**
     * Tells whether the request's session is signed in.
     *
     * @return {@code true} if the security context holds a login that is not anonymous
     */
    private static boolean signedIn() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        return authentication != null && authentication.isAuthenticated()
                && !(authentication instanceof AnonymousAuthenticationToken);
    }
}
