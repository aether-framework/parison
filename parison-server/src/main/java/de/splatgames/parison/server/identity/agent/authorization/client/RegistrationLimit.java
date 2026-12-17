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

package de.splatgames.parison.server.identity.agent.authorization.client;

import de.splatgames.parison.server.common.web.EndpointPaths;
import de.splatgames.parison.server.identity.agent.authorization.AgentEndpoints;
import de.splatgames.parison.server.identity.agent.authorization.SignInEvents;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limits how many clients one network address may register in an hour.
 *
 * <p>Registration is open to anyone who can reach the server, so without a limit anyone could fill the table of
 * clients. Each address may register {@code parison.agents.registrations-per-hour} clients (30 by default) in any
 * hour; beyond that the registration endpoint answers {@code 429} with {@code Retry-After} and the OAuth error
 * {@code too_many_requests}, and the refusal goes to the security log through {@link SignInEvents}. The counts of at
 * most {@value #MAX_ADDRESSES} addresses are kept, the longest unused forgotten first. Behind a proxy that hides the
 * clients' addresses, the limit applies to all clients together.
 *
 * <p>The filter is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class RegistrationLimit extends OncePerRequestFilter {

    /**
     * The most addresses whose registrations are counted.
     */
    public static final int MAX_ADDRESSES = 10_000;

    /**
     * The registration endpoint, however its path is written.
     */
    @NotNull
    private static final EndpointPaths REGISTER = EndpointPaths.of(AgentEndpoints.REGISTER);

    /**
     * The window a count covers.
     */
    @NotNull
    private static final Duration HOUR = Duration.ofHours(1);

    /**
     * The most registrations of one address in an hour.
     */
    private final int perHour;

    /**
     * Records refusals.
     */
    @NotNull
    private final SignInEvents events;

    /**
     * The times of each address's registrations in the last hour, longest unused first.
     */
    @NotNull
    private final Map<String, Deque<Instant>> recent = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Creates the filter.
     *
     * @param perHour the most registrations of one address in an hour, at least one
     * @param events  records refusals
     * @throws IllegalArgumentException if {@code perHour} is below one
     */
    public RegistrationLimit(final int perHour, @NotNull final SignInEvents events) {
        if (perHour < 1) {
            throw new IllegalArgumentException("At least one registration per hour");
        }
        this.perHour = perHour;
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Applies only to registrations.
     *
     * @param request the request
     * @return {@code true} for anything but a {@code POST} to the registration endpoint
     */
    @Override
    protected boolean shouldNotFilter(@NotNull final HttpServletRequest request) {
        return !("POST".equals(request.getMethod()) && REGISTER.contains(request));
    }

    /**
     * Counts a registration, or refuses it when its address registered too many.
     *
     * @param request  the request
     * @param response the response
     * @param chain    the rest of the chain
     * @throws ServletException if a later filter fails
     * @throws IOException      if a later filter fails or the answer cannot be written
     */
    @Override
    protected void doFilterInternal(@NotNull final HttpServletRequest request,
                                    @NotNull final HttpServletResponse response,
                                    @NotNull final FilterChain chain) throws ServletException, IOException {
        final Duration wait = this.count(Objects.requireNonNullElse(request.getRemoteAddr(), ""), Instant.now());
        if (wait.isZero()) {
            chain.doFilter(request, response);
            return;
        }
        this.events.refused(SecurityEventKind.AGENT_REGISTRATION_REFUSED, "too many registrations",
                "too_many_requests");
        response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
        response.setHeader("Retry-After", Long.toString(Math.max(1, wait.toSeconds())));
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getWriter().write("{\"error\":\"too_many_requests\",\"error_description\":\"Too many clients "
                + "registered from this address; try again later\"}");
    }

    /**
     * Counts a registration of an address unless it reached the limit.
     *
     * @param address the address
     * @param now     the current time
     * @return {@link Duration#ZERO} if counted, otherwise how long until the address may register again
     */
    @NotNull
    synchronized Duration count(@NotNull final String address, @NotNull final Instant now) {
        final Deque<Instant> times = this.recent.computeIfAbsent(address, key -> new ArrayDeque<>());
        while (!times.isEmpty() && !times.peekFirst().plus(HOUR).isAfter(now)) {
            times.removeFirst();
        }
        if (times.size() >= this.perHour) {
            return Duration.between(now, times.peekFirst().plus(HOUR));
        }
        times.addLast(now);
        if (this.recent.size() > MAX_ADDRESSES) {
            this.recent.remove(this.recent.keySet().iterator().next());
        }
        return Duration.ZERO;
    }
}
