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


package de.splatgames.parison.server.platform.mcp.tool;

import static org.assertj.core.api.Assertions.assertThat;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link FormatCharacters}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FormatCharactersTest {

    /**
     * Reads and writes JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    @DisplayName("format characters are found in values and names, at any depth; ordinary text has none")
    void finds() {
        assertThat(FormatCharacters.in(JSON.readTree("{\"a\":[\"x\",{\"b\":\"y\u200dz\"}]}"))).isTrue();
        assertThat(FormatCharacters.in(JSON.readTree("{\"k" + (char) 0x2066 + "\":1}"))).isTrue();
        assertThat(FormatCharacters.in(JSON.readTree("[\"\udb40\udc41\"]"))).as("a tag character").isTrue();
        assertThat(FormatCharacters.in(JSON.readTree("{\"a\":\"Gr\u00fc\u00dfe \ud83d\ude00 e\u0301\","
                + "\"n\":1,\"t\":true}")))
                .as("emoji, umlauts and combining marks are no format characters").isFalse();
    }

    @Test
    @DisplayName("escaping keeps the JSON value and makes every format character visible")
    void escapes() {
        final String json = JSON.writeValueAsString(JSON.readTree("{\"t\":\"a\u200db\udb40\udc41c\"}"));
        final String escaped = FormatCharacters.escaped(json);

        assertThat(escaped).isEqualTo("{\"t\":\"a\\u200db\\udb40\\udc41c\"}");
        assertThat(JSON.readTree(escaped)).isEqualTo(JSON.readTree(json));
        assertThat(FormatCharacters.escaped("{\"t\":\"plain\"}")).isEqualTo("{\"t\":\"plain\"}");
    }
}
