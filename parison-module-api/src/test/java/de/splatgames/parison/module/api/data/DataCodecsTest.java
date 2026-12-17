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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.codec.Codecs;
import java.time.DayOfWeek;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests the string-keyed map codec and the enum codec of {@link DataCodecs}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class DataCodecsTest {

    /**
     * Parses input JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The map codec under test.
     */
    private static final Codec<Map<String, Integer>> MAP = DataCodecs.stringMap(Codecs.INT);

    @Test
    @DisplayName("encodes a map in iteration order and decodes it in input order")
    void roundTripsInOrder() {
        final Map<String, Integer> map = new LinkedHashMap<>();
        map.put("b", 2);
        map.put("a", 1);

        assertThat(MAP.encodeStart(JsonNodeOps.INSTANCE, map).result()).hasValueSatisfying(
                encoded -> assertThat(encoded).hasToString("{\"b\":2,\"a\":1}"));
        assertThat(MAP.parse(JsonNodeOps.INSTANCE, MAPPER.readTree("{\"b\":2,\"a\":1}")).result())
                .hasValueSatisfying(decoded -> assertThat(decoded.keySet()).containsExactly("b", "a"));
    }

    @Test
    @DisplayName("names the key when encoding a null key or value or decoding a bad value")
    void namesTheOffendingKey() {
        final Map<String, Integer> nullValue = new HashMap<>();
        nullValue.put("a", null);
        final Map<String, Integer> nullKey = new HashMap<>();
        nullKey.put(null, 1);

        assertThat(MAP.encodeStart(JsonNodeOps.INSTANCE, nullValue).error())
                .hasValue("Value of map key \"a\" is null");
        assertThat(MAP.encodeStart(JsonNodeOps.INSTANCE, nullKey).error()).hasValue("Map key is null");
        assertThat(MAP.parse(JsonNodeOps.INSTANCE, MAPPER.readTree("{\"a\":\"x\"}")).error())
                .hasValueSatisfying(message -> assertThat(message).startsWith("Map key \"a\": "));
        assertThat(MAP.parse(JsonNodeOps.INSTANCE, MAPPER.readTree("[1]")).error())
                .hasValue("Not an object: array");
    }

    @Test
    @DisplayName("decodes into an unmodifiable map")
    void decodesUnmodifiableMap() {
        final Map<String, Integer> decoded = MAP.parse(JsonNodeOps.INSTANCE, MAPPER.readTree("{\"a\":1}"))
                .result().orElseThrow();

        assertThatThrownBy(() -> decoded.put("b", 2)).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("encodes enum constants by name and rejects unknown names with the valid ones")
    void encodesEnumsByName() {
        final Codec<DayOfWeek> codec = DataCodecs.enumByName(DayOfWeek.class);

        assertThat(codec.encodeStart(JsonNodeOps.INSTANCE, DayOfWeek.MONDAY).result()).hasValueSatisfying(
                encoded -> assertThat(encoded).hasToString("\"MONDAY\""));
        assertThat(codec.parse(JsonNodeOps.INSTANCE, JsonNodeOps.INSTANCE.createString("FRIDAY")).result())
                .hasValue(DayOfWeek.FRIDAY);
        assertThat(codec.parse(JsonNodeOps.INSTANCE, JsonNodeOps.INSTANCE.createString("friday")).error())
                .hasValue("Unknown DayOfWeek \"friday\"; expected one of MONDAY, TUESDAY, WEDNESDAY, THURSDAY, "
                        + "FRIDAY, SATURDAY, SUNDAY");
    }

    @Test
    @DisplayName("rejects null arguments")
    void rejectsNull() {
        assertThatThrownBy(() -> DataCodecs.stringMap(null)).hasMessage("valueCodec");
        assertThatThrownBy(() -> DataCodecs.enumByName(null)).hasMessage("type");
    }
}
