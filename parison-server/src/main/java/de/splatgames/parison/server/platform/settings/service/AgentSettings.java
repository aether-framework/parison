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

package de.splatgames.parison.server.platform.settings.service;

import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The installation's settings for agents, which an administrator changes.
 *
 * @param agentsEnabled         whether people may connect agents at all; off after installation
 * @param connectionKeysAllowed whether connection keys may be issued and used
 * @param dynamicRegistration   whether clients may register themselves
 * @param redirectAllowlist     the addresses a self-registering client may return to; an entry ending in {@code /*}
 *                              admits every path, and the loopback entries {@code http://127.0.0.1/*} and
 *                              {@code http://localhost/*} admit every port
 * @param callsPerMinute        the most calls of one connection per minute
 * @param writesPerHour         the most stored or suggested edits of one connection per hour
 * @param resultCharacters      the most characters one tool result or resource read sends an agent; a larger one is
 *                              refused with a sentence that asks the agent to narrow its request
 * @param keyLifetime           how long a connection key works by default
 * @param unusedExpiry          after how long without a call a connection expires, after a notice to its person
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServerSettings#agents()
 */
public record AgentSettings(boolean agentsEnabled,
                            boolean connectionKeysAllowed,
                            boolean dynamicRegistration,
                            @NotNull @Unmodifiable List<String> redirectAllowlist,
                            int callsPerMinute,
                            int writesPerHour,
                            int resultCharacters,
                            @NotNull Duration keyLifetime,
                            @NotNull Duration unusedExpiry) {

    /**
     * The settings while an administrator set none.
     */
    @NotNull
    public static final AgentSettings DEFAULTS = new AgentSettings(false, true, true,
            List.of("https://claude.ai/api/mcp/auth_callback",
                    "https://chatgpt.com/connector_platform_oauth_redirect",
                    "https://www.cursor.com/agents/mcp/oauth/callback",
                    "http://127.0.0.1/*",
                    "http://localhost/*"),
            120, 2000, 100_000, Duration.ofDays(90), Duration.ofDays(90));

    /**
     * Validates the components and copies the allowlist.
     *
     * @throws NullPointerException     if a component or an entry is {@code null}
     * @throws IllegalArgumentException if a limit or a duration is not positive
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AgentSettings {
        redirectAllowlist = List.copyOf(redirectAllowlist);
        Objects.requireNonNull(keyLifetime, "keyLifetime");
        Objects.requireNonNull(unusedExpiry, "unusedExpiry");
        if (callsPerMinute < 1 || writesPerHour < 1 || resultCharacters < 1 || keyLifetime.isNegative()
                || keyLifetime.isZero() || unusedExpiry.isNegative() || unusedExpiry.isZero()) {
            throw new IllegalArgumentException("Agent limits and durations are positive");
        }
    }
}
