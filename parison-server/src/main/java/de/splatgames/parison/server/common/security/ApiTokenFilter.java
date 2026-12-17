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

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.account.service.signin.AccountUserDetailsService;
import de.splatgames.parison.server.identity.account.service.signin.TokenService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Logs in requests that carry a personal API token in {@code Authorization: Bearer ...}.
 *
 * <p>A request with a valid token of an enabled user acts for that user, for this request only: the token's login
 * replaces whatever login the request's session holds, and no session is created or changed. A request with a token
 * that is unknown, revoked or of a disabled account is answered with {@code 401} at once, on every path, with the
 * same detail for each of these cases, so the answer does not reveal whether a token ever existed. It never falls
 * back to the session: such requests skip the CSRF check, because no browser sends the header on its own, so a
 * session cookie must never authorize them. Requests without the header pass unchanged. The filter is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ApiTokenFilter extends OncePerRequestFilter {

    /**
     * The scheme of the Authorization header, matched without regard to case.
     */
    static final String BEARER = "Bearer";

    /**
     * The detail of the answer to an invalid token.
     */
    static final String INVALID_TOKEN_DETAIL = "The API token is unknown, revoked or belongs to a disabled account; "
            + "create a new token";

    /**
     * Checks tokens.
     */
    @NotNull
    private final TokenService tokens;

    /**
     * Creates the filter.
     *
     * @param tokens checks tokens
     */
    ApiTokenFilter(@NotNull final TokenService tokens) {
        this.tokens = Objects.requireNonNull(tokens, "tokens");
    }

    /**
     * Tells whether a request carries a bearer token.
     *
     * @param request the request
     * @return {@code true} if its Authorization header uses the Bearer scheme in any case, with or without a token
     *         after it; an empty token is an invalid one
     */
    static boolean hasBearerToken(@NotNull final HttpServletRequest request) {
        final String header = request.getHeader("Authorization");
        return header != null && header.regionMatches(true, 0, BEARER, 0, BEARER.length())
                && (header.length() == BEARER.length() || Character.isWhitespace(header.charAt(BEARER.length())));
    }

    /**
     * Logs the request in if it carries a valid token, marked with {@link CurrentUser.ApiTokenDetails} that name the
     * token, and answers {@code 401} if it carries an invalid one.
     *
     * @param request  the request
     * @param response the response
     * @param chain    the rest of the filter chain
     * @throws ServletException if a later filter fails
     * @throws IOException if a later filter fails
     */
    @Override
    protected void doFilterInternal(@NotNull final HttpServletRequest request,
                                    @NotNull final HttpServletResponse response,
                                    @NotNull final FilterChain chain) throws ServletException, IOException {
        if (hasBearerToken(request)) {
            final String token = Objects.requireNonNull(request.getHeader("Authorization")).substring(
                    BEARER.length()).strip();
            final Optional<TokenService.Authenticated> authenticated = this.tokens.authenticate(token);
            if (authenticated.isPresent()) {
                final SecurityContext context = SecurityContextHolder.createEmptyContext();
                final UsernamePasswordAuthenticationToken authentication =
                        UsernamePasswordAuthenticationToken.authenticated(authenticated.get().user().username(), null,
                                AccountUserDetailsService.authorities(authenticated.get().user()));
                authentication.setDetails(new CurrentUser.ApiTokenDetails(authenticated.get().tokenName()));
                context.setAuthentication(authentication);
                SecurityContextHolder.setContext(context);
            } else {
                SecurityContextHolder.clearContext();
                response.setHeader("WWW-Authenticate", "Bearer error=\"invalid_token\"");
                ProblemResponses.write(request, response, HttpStatus.UNAUTHORIZED, INVALID_TOKEN_DETAIL);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
