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
package de.splatgames.parison.server.platform.legal.agreement.service;

import de.splatgames.parison.server.common.actor.AgentCarrier;
import de.splatgames.parison.server.common.web.EndpointPaths;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;
import tools.jackson.databind.json.JsonMapper;

/**
 * Refuses requests of a person who still has to agree to a current version of a legal document.
 *
 * <p>The gate runs after authentication, on the API under {@code /api/} and on the agent endpoint {@code /mcp}. A
 * browser session of such a person gets status 403 with the problem type {@code legal-agreement-required} and the
 * property {@code pending}, a list of {@code {slug, label}}, everywhere but the paths a person needs to read and
 * agree: the legal endpoints, signing in and out, the session, reading the own account and the server facts. An
 * administrator always reaches the administration of the legal documents, so a wrong publish never locks the server.
 * API tokens and agents pass unless the operator switched the gate on for them; their person agrees at the next
 * sign-in in a browser.
 *
 * <p>The gate compares the decoded path, the one the controllers are matched with, so no other spelling of a path gets
 * around it. It is mapped to {@code /api/} and {@code /mcp} and refuses everything it sees there that is not named as
 * open, so an endpoint added later is gated until somebody opens it here.
 *
 * <p>The gate asks {@code pending} once per gated request; that lookup answers at once while no document needs
 * agreement, so a server without legal documents never notices the gate. The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class LegalGate extends OncePerRequestFilter {

    /**
     * The endpoints open whatever the person still has to agree to.
     */
    @NotNull
    private static final EndpointPaths OPEN = EndpointPaths.of("/api/v1/legal/**", "/api/v1/session/**",
            "/api/v1/sign-in/**", "/api/v1/sign-out/**", "/api/v1/setup/**", "/api/v1/links/**",
            "/api/v1/server/legal/**", "/api/v1/system");

    /**
     * The endpoints open to reading only.
     */
    @NotNull
    private static final EndpointPaths OPEN_TO_READ = EndpointPaths.of("/api/v1/me", "/api/v1/me/preferences");

    /**
     * Writes the problem body.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Answers which current versions a person, named by account name, still has to agree to.
     */
    @NotNull
    private final Function<String, List<PendingLabel>> pending;

    /**
     * Tells whether API tokens and agents are gated too.
     */
    @NotNull
    private final BooleanSupplier gateTokens;

    /**
     * Creates the gate.
     *
     * @param pending    answers which current versions a person, named by account name, still has to agree to
     * @param gateTokens tells whether API tokens and agents are gated too
     * @throws NullPointerException if an argument is {@code null}
     */
    public LegalGate(@NotNull final Function<String, List<PendingLabel>> pending,
                     @NotNull final BooleanSupplier gateTokens) {
        this.pending = Objects.requireNonNull(pending, "pending");
        this.gateTokens = Objects.requireNonNull(gateTokens, "gateTokens");
    }

    /**
     * Tells how a request authenticated.
     *
     * @param authentication the authentication, or {@code null}
     * @return the channel
     */
    @NotNull
    public static Channel channel(@Nullable final Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            return Channel.NONE;
        }
        if (authentication instanceof AgentCarrier) {
            return Channel.AGENT;
        }
        if (authentication.getDetails() instanceof CurrentUser.ApiTokenDetails) {
            return Channel.TOKEN;
        }
        return Channel.SESSION;
    }

    /**
     * Lets a request through or refuses it.
     *
     * @param request  the request
     * @param response the response
     * @param chain    the rest of the chain
     * @throws ServletException if the chain fails
     * @throws IOException      if the chain or writing the refusal fails
     */
    @Override
    protected void doFilterInternal(@NotNull final HttpServletRequest request,
                                    @NotNull final HttpServletResponse response,
                                    @NotNull final FilterChain chain) throws ServletException, IOException {
        if (open(request)) {
            chain.doFilter(request, response);
            return;
        }
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        final Channel channel = channel(authentication);
        if (channel == Channel.NONE || (channel != Channel.SESSION && !this.gateTokens.getAsBoolean())) {
            chain.doFilter(request, response);
            return;
        }
        final List<PendingLabel> missing = this.pending.apply(authentication.getName());
        if (missing.isEmpty()) {
            chain.doFilter(request, response);
            return;
        }
        refuse(request, response, missing);
    }

    /**
     * Tells whether a request is open whatever the person still has to agree to.
     *
     * @param request the request
     * @return {@code true} if it is open; {@code false} for everything not named as open, also for a path that cannot
     *         be decoded
     */
    private static boolean open(@NotNull final HttpServletRequest request) {
        final boolean reading = "GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod());
        return OPEN.contains(request) || (reading && OPEN_TO_READ.contains(request));
    }

    /**
     * Returns the path of a request as it was written, without the context path, for the refusal.
     *
     * @param request the request
     * @return the path
     */
    @NotNull
    private static String path(@NotNull final HttpServletRequest request) {
        final String uri = request.getRequestURI() == null ? "" : request.getRequestURI();
        final String context = request.getContextPath() == null ? "" : request.getContextPath();
        return uri.startsWith(context) ? uri.substring(context.length()) : uri;
    }

    /**
     * Writes the refusal.
     *
     * @param request  the request
     * @param response the response
     * @param missing  the versions still to agree to
     * @throws IOException if writing fails
     */
    private static void refuse(@NotNull final HttpServletRequest request, @NotNull final HttpServletResponse response,
                               @NotNull final List<PendingLabel> missing) throws IOException {
        final Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", ProblemType.LEGAL_AGREEMENT_REQUIRED.uri().toString());
        problem.put("title", ProblemType.LEGAL_AGREEMENT_REQUIRED.title());
        problem.put("status", HttpServletResponse.SC_FORBIDDEN);
        problem.put("detail", "Agree to the current legal documents of this server to go on");
        problem.put("instance", path(request));
        problem.put("pending", missing.stream().map(label -> Map.of("slug", label.slug(), "label", label.label()))
                .toList());
        response.setStatus(HttpServletResponse.SC_FORBIDDEN);
        response.setContentType("application/problem+json");
        response.getOutputStream().write(JSON.writeValueAsBytes(problem));
    }

    /**
     * How a request authenticated.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Channel {

        /**
         * Nobody signed in.
         */
        NONE,

        /**
         * A browser session.
         */
        SESSION,

        /**
         * A personal API token.
         */
        TOKEN,

        /**
         * An agent connection.
         */
        AGENT
    }

    /**
     * A current version a person still has to agree to.
     *
     * @param slug  the document's slug
     * @param label the version's label
     */
    public record PendingLabel(@NotNull String slug, @NotNull String label) {

        /**
         * Checks the values.
         *
         * @throws NullPointerException if a value is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public PendingLabel {
            Objects.requireNonNull(slug, "slug");
            Objects.requireNonNull(label, "label");
        }
    }
}
