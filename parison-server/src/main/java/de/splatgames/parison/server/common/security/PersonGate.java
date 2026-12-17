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

import de.splatgames.parison.server.common.web.ProblemType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Refuses a request that names another person than the one its session belongs to.
 *
 * <p>All tabs of a browser share one session cookie. After a sign-out and a sign-in as somebody else, a tab that
 * still shows the first person's work sends it with the second person's session, and only the request itself can tell
 * whose work it is. The shell therefore names the person in the header {@value #HEADER}, and a request under another
 * person's session is answered {@code 401} with {@link ProblemType#OTHER_PERSON}, for reads and writes alike, before
 * anything is read or stored. The answer stays the same until the named person signs in again.
 *
 * <p>A browser cannot give a WebSocket handshake a header, so the live channel at {@value #LIVE_PATH} names the person
 * in the query parameter {@value #PARAMETER} instead. It is read for that path only.
 *
 * <p>The header protects the person from a mix-up and grants nothing: a request without it, without a login or with a
 * bearer token passes on to the usual checks. The filter runs right after the session's login is loaded. It is
 * stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProblemType#OTHER_PERSON
 */
final class PersonGate extends OncePerRequestFilter {

    /**
     * The header that names the person a request is made for: the login name, percent-encoded as UTF-8.
     */
    static final String HEADER = "X-Parison-Person";

    /**
     * The path of the live channel's handshake.
     */
    static final String LIVE_PATH = "/api/v1/live";

    /**
     * The query parameter that names the person of a live channel's handshake.
     */
    static final String PARAMETER = "person";

    /**
     * The detail of the refusal. It names nobody, because the reader may be either of the two.
     */
    static final String DETAIL = "This request was made for somebody else than the person who is signed in now. "
            + "Nothing was read or changed; sign in again as the person it was made for";

    /**
     * Creates the filter.
     */
    PersonGate() {
    }

    /**
     * Refuses a request made for somebody else and passes every other request on.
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
        final Authentication session = SecurityContextHolder.getContext().getAuthentication();
        if (session != null && session.isAuthenticated() && !(session instanceof AnonymousAuthenticationToken)
                && !ApiTokenFilter.hasBearerToken(request) && !isFor(request, session.getName())) {
            ProblemResponses.write(request, response, HttpStatus.UNAUTHORIZED, ProblemType.OTHER_PERSON, DETAIL);
            return;
        }
        chain.doFilter(request, response);
    }

    /**
     * Tells whether a request is made for a person.
     *
     * @param request  the request
     * @param username the login name of the session's person
     * @return {@code true} if everybody the request names is that person, also when it names nobody
     */
    private static boolean isFor(@NotNull final HttpServletRequest request, @NotNull final String username) {
        final String header = request.getHeader(HEADER);
        final String parameter = LIVE_PATH.equals(request.getServletPath()) ? request.getParameter(PARAMETER) : null;
        return (header == null || names(header, username)) && (parameter == null || parameter.equals(username));
    }

    /**
     * Tells whether a header value names a person.
     *
     * @param value    the header's value
     * @param username the login name
     * @return {@code true} if the decoded value is the login name; {@code false} also for a value that cannot be
     *         decoded
     */
    private static boolean names(@NotNull final String value, @NotNull final String username) {
        try {
            return Objects.equals(URLDecoder.decode(value, StandardCharsets.UTF_8), username);
        } catch (final IllegalArgumentException malformed) {
            return false;
        }
    }
}
