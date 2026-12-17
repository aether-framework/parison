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

package de.splatgames.parison.server.platform.mcp.protocol;

import de.splatgames.parison.server.common.actor.Actor;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;

/**
 * What {@link McpEndpoint} checks and records for every request before an adapter sees it.
 *
 * <ul>
 *   <li>{@code origins} decides a request that carries an {@code Origin} header: a browser page of one of the
 *       server's own origins (its public address, or a local address of this machine) is admitted, any other is
 *       answered {@code 403}, so a page on a foreign site (or one that rebound a name to this server) never reaches a
 *       tool. A request without the header, as every agent client sends it, is not asked.</li>
 *   <li>{@code budget} takes one call of the connection's per-minute budget and answers why it cannot, empty when it
 *       could; the endpoint asks it once for every request that does work, so reading resources, rendering prompts,
 *       completing and listing count as tool calls do.</li>
 *   <li>{@code log} writes a request into the connection's call log, whose method no later layer records itself.</li>
 * </ul>
 *
 * @param origins tells whether the {@code Origin} header of a request that carries one is admitted
 * @param budget  takes one call of a connection's budget; the reason it cannot, or empty when it took one
 * @param log     writes a request into the call log
 * @param clock   tells when a request started
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record McpGuards(@NotNull Predicate<HttpServletRequest> origins,
                        @NotNull Function<UUID, Optional<String>> budget,
                        @NotNull RequestLog log,
                        @NotNull Clock clock) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public McpGuards {
        Objects.requireNonNull(origins, "origins");
        Objects.requireNonNull(budget, "budget");
        Objects.requireNonNull(log, "log");
        Objects.requireNonNull(clock, "clock");
    }

    /**
     * Writes one request of an agent into its connection's call log.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface RequestLog {

        /**
         * Records a request; a log that cannot be written never fails the request.
         *
         * @param agent   the agent and its person
         * @param method  the protocol method, such as {@code resources/list}
         * @param name    what the request named, or the empty string
         * @param outcome {@code ok}, {@code limited} or {@code failed}
         * @param started when the request started
         */
        void record(@NotNull final Actor agent,
                    @NotNull final String method,
                    @NotNull final String name,
                    @NotNull final String outcome,
                    @NotNull final Instant started);
    }
}
