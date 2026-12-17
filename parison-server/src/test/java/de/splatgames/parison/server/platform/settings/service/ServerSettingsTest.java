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

import de.splatgames.parison.server.common.web.ApiException;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Checks how a public address is checked and normalized.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ServerSettingsTest {

    @Test
    @DisplayName("a public address becomes a lower-case origin without a trailing slash")
    void normalizes() {
        assertThat(ServerSettings.normalizePublicUrl("https://Parison.Example.com/")).isEqualTo(
                "https://parison.example.com");
        assertThat(ServerSettings.normalizePublicUrl(" HTTP://localhost:8080 ")).isEqualTo("http://localhost:8080");
        assertThat(ServerSettings.normalizePublicUrl("https://[::1]:8443")).isEqualTo("https://[::1]:8443");
    }

    @ParameterizedTest
    @ValueSource(strings = {"parison.example.com", "ftp://example.com", "https://user@example.com",
        "https://example.com/parison", "https://example.com/?a=1", "https://example.com/#top", "https://",
        "https://exa mple.com", ""})
    @DisplayName("anything but an http(s) origin is refused")
    void refusesOthers(@NotNull final String text) {
        assertThatThrownBy(() -> ServerSettings.normalizePublicUrl(text)).isInstanceOf(ApiException.class)
                .hasMessage("The public address must be http:// or https:// with a host and an optional port, and "
                        + "nothing after it, such as https://parison.example.com");
    }
}
