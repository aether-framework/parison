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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the agents' settings an installation starts with, and the limits they are held to.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class AgentSettingsTest {

    @Test
    @DisplayName("agents are off after installation; keys and self-registration are allowed for known clients")
    void defaults() {
        final AgentSettings defaults = AgentSettings.DEFAULTS;

        assertThat(defaults.agentsEnabled()).isFalse();
        assertThat(defaults.connectionKeysAllowed()).isTrue();
        assertThat(defaults.dynamicRegistration()).isTrue();
        assertThat(defaults.redirectAllowlist()).containsExactly("https://claude.ai/api/mcp/auth_callback",
                "https://chatgpt.com/connector_platform_oauth_redirect",
                "https://www.cursor.com/agents/mcp/oauth/callback", "http://127.0.0.1/*", "http://localhost/*");
        assertThat(defaults.resultCharacters()).as("about 25,000 tokens").isEqualTo(100_000);
        assertThat(defaults.keyLifetime()).isEqualTo(Duration.ofDays(90));
        assertThat(defaults.unusedExpiry()).isEqualTo(Duration.ofDays(90));
    }

    @Test
    @DisplayName("limits and durations are positive")
    void refusesNonPositive() {
        assertThatThrownBy(() -> new AgentSettings(true, true, true, List.of(), 0, 1, 1, Duration.ofDays(1),
                Duration.ofDays(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AgentSettings(true, true, true, List.of(), 1, 1, 0, Duration.ofDays(1),
                Duration.ofDays(1))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new AgentSettings(true, true, true, List.of(), 1, 1, 1, Duration.ZERO,
                Duration.ofDays(1))).isInstanceOf(IllegalArgumentException.class);
    }
}
