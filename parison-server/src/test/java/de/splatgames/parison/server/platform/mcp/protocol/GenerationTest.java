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

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link Generation}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GenerationTest {

    @Test
    @DisplayName("a version in _meta is modern, whatever the header and method say")
    void metaIsModern() {
        assertThat(Generation.of(null, "tools/list", "2026-07-28")).isEqualTo(Generation.MODERN);
        assertThat(Generation.of("2025-06-18", "tools/call", "2026-07-28")).isEqualTo(Generation.MODERN);
        assertThat(Generation.of(null, "initialize", "2026-07-28")).isEqualTo(Generation.MODERN);
        assertThat(Generation.of(null, "tools/list", "1999-01-01")).as("an unknown modern claim is refused by the "
                + "modern side, which names its versions").isEqualTo(Generation.MODERN);
    }

    @Test
    @DisplayName("initialize without a _meta version is legacy")
    void initializeIsLegacy() {
        assertThat(Generation.of(null, "initialize", null)).isEqualTo(Generation.LEGACY);
        assertThat(Generation.of("2026-07-28", "initialize", null)).isEqualTo(Generation.LEGACY);
        assertThat(Generation.of(null, "initialize", "  ")).isEqualTo(Generation.LEGACY);
    }

    @Test
    @DisplayName("the header decides without _meta: a modern version is modern, any other legacy")
    void headerDecides() {
        assertThat(Generation.of("2026-07-28", "tools/list", null)).isEqualTo(Generation.MODERN);
        assertThat(Generation.of("2025-11-25", "tools/list", null)).isEqualTo(Generation.LEGACY);
        assertThat(Generation.of("2025-03-26", "tools/call", null)).isEqualTo(Generation.LEGACY);
        assertThat(Generation.of("2024-11-05", "tools/call", null)).isEqualTo(Generation.LEGACY);
    }

    @Test
    @DisplayName("without any version, modern-only methods are modern and everything else legacy")
    void noVersion() {
        assertThat(Generation.of(null, "server/discover", null)).isEqualTo(Generation.MODERN);
        assertThat(Generation.of(null, "subscriptions/listen", null)).isEqualTo(Generation.MODERN);
        assertThat(Generation.of(null, "tools/list", null)).isEqualTo(Generation.LEGACY);
        assertThat(Generation.of(null, "notifications/initialized", null)).isEqualTo(Generation.LEGACY);
        assertThat(Generation.of("", "ping", null)).isEqualTo(Generation.LEGACY);
    }

    @Test
    @DisplayName("a body that is no JSON-RPC message goes to the modern side, which answers the parse error")
    void malformedIsModern() {
        assertThat(Generation.of("2025-11-25", null, null)).isEqualTo(Generation.MODERN);
        assertThat(Generation.of(null, null, null)).isEqualTo(Generation.MODERN);
    }
}
