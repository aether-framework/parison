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

package de.splatgames.parison.module.api.data;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.tool.ToolField;
import java.lang.invoke.MethodHandles;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Stored documents keep loading as they always did: the document codec converts any JSON number to the component's
 * type as {@link Number#intValue()} and its siblings do, ignores tool bounds, and writes a canonical document back
 * unchanged. Only the exact codec of tool input and output refuses such numbers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StoredNumbersTest {

    /**
     * Reads JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * A document with numbers of every kind, one of them bounded for tools.
     *
     * @param count  an int with a tool bound the stored value breaks
     * @param big    a long
     * @param tiny   a byte
     * @param ratio  a float
     * @param list   a list of ints
     * @param map    a map of shorts
     * @param option an optional int
     * @param name   a text with a tool bound the stored value breaks
     */
    record Doc(@ToolField(value = "A count", max = 10) int count, long big, byte tiny, float ratio,
               @NotNull List<Integer> list, @NotNull Map<String, Short> map, @NotNull Optional<Integer> option,
               @ToolField(value = "A name", maxLength = 2) @NotNull String name) {
    }

    /**
     * The document codec.
     */
    @NotNull
    private static final Codec<Doc> STORED = RecordCodecs.derive(MethodHandles.lookup(), Doc.class);

    /**
     * The exact codec, as for tool input.
     */
    @NotNull
    private static final Codec<Doc> EXACT = RecordCodecs.exact(MethodHandles.lookup(), Doc.class);

    @Test
    @DisplayName("an old-style document with 3.0, 1e3, fractions and out-of-range numbers loads as before")
    void loadsOldStyleNumbers() {
        final JsonNode old = JSON.readTree("""
                {"count": 3.0, "big": 1e3, "tiny": 300, "ratio": 0.1, "list": [1.5, 2e0, 3000000000],
                 "map": {"a": 7.9, "b": 70000}, "option": -2.5, "name": "long text"}""");

        final Doc decoded = STORED.parse(JsonNodeOps.INSTANCE, old).getOrThrow(AssertionError::new);

        assertThat(decoded).isEqualTo(new Doc(3, 1000L, (byte) 300, 0.1f,
                List.of(1, 2, Long.valueOf(3_000_000_000L).intValue()),
                Map.of("a", (short) 7, "b", (short) 70000), Optional.of(-2), "long text"));
        assertThat(EXACT.parse(JsonNodeOps.INSTANCE, old).isError()).as("tool input stays exact").isTrue();
    }

    @Test
    @DisplayName("a canonical document is written back unchanged")
    void keepsCanonicalDocuments() {
        final JsonNode stored = JSON.readTree("""
                {"count": 30, "big": 9007199254740993, "tiny": -5, "ratio": 0.25, "list": [1, 2],
                 "map": {"a": 7}, "option": 4, "name": "abc"}""");

        final Doc decoded = STORED.parse(JsonNodeOps.INSTANCE, stored).getOrThrow(AssertionError::new);
        final JsonNode written = STORED.encodeStart(JsonNodeOps.INSTANCE, decoded).getOrThrow(AssertionError::new);

        assertThat(JSON.readTree(written.toString())).isEqualTo(stored);
    }
}
