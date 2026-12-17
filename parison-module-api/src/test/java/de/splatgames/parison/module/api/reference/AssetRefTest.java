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

package de.splatgames.parison.module.api.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link AssetRef}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class AssetRefTest {

    /**
     * Parses the JSON of the cases.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * A file id.
     */
    private static final UUID FILE = UUID.fromString("0193f0c4-1111-7000-8000-00000000000a");

    @Test
    @DisplayName("a reference that follows the current revision encodes as a map with the file's id only")
    void encodesFollowing() {
        final JsonNode json = AssetRef.CODEC.encodeStart(JsonNodeOps.INSTANCE, AssetRef.of(FILE)).result()
                .orElseThrow();

        assertThat(json.toString()).isEqualTo("{\"asset\":\"0193f0c4-1111-7000-8000-00000000000a\"}");
        assertThat(AssetRef.of(FILE).isPinned()).isFalse();
    }

    @Test
    @DisplayName("a pinned reference encodes its revision and decodes back to the same value")
    void roundTripsPinned() {
        final AssetRef pinned = AssetRef.pinned(FILE, 3);
        final JsonNode json = AssetRef.CODEC.encodeStart(JsonNodeOps.INSTANCE, pinned).result().orElseThrow();

        assertThat(json.toString()).isEqualTo("{\"asset\":\"0193f0c4-1111-7000-8000-00000000000a\",\"revision\":3}");
        assertThat(AssetRef.CODEC.parse(JsonNodeOps.INSTANCE, json).result()).contains(pinned);
        assertThat(pinned.isPinned()).isTrue();
    }

    @Test
    @DisplayName("decoding ignores fields it does not know")
    void ignoresUnknownFields() {
        final DataResult<AssetRef> decoded = AssetRef.CODEC.parse(JsonNodeOps.INSTANCE,
                MAPPER.readTree("{\"asset\":\"0193f0c4-1111-7000-8000-00000000000a\",\"note\":\"x\"}"));

        assertThat(decoded.result()).contains(AssetRef.of(FILE));
    }

    @ParameterizedTest
    @ValueSource(strings = {"\"text\"", "{}", "{\"asset\":3}", "{\"asset\":\"not-an-id\"}",
        "{\"asset\":\"0193f0c4-1111-7000-8000-00000000000a\",\"revision\":0}",
        "{\"asset\":\"0193f0c4-1111-7000-8000-00000000000a\",\"revision\":\"2\"}"})
    @DisplayName("decoding refuses a missing or malformed id and a revision below 1 or not a number")
    void refusesMalformed(@NotNull final String json) {
        assertThat(AssetRef.CODEC.parse(JsonNodeOps.INSTANCE, MAPPER.readTree(json)).isError()).isTrue();
    }

    @Test
    @DisplayName("the constructor refuses a missing file and a revision below 1")
    void validates() {
        assertThatThrownBy(() -> new AssetRef(null, null)).isInstanceOf(NullPointerException.class)
                .hasMessage("asset");
        assertThatThrownBy(() -> AssetRef.pinned(FILE, 0)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least 1");
        assertThatThrownBy(() -> AssetRef.of(null)).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("the codec is marked as references to files")
    void isMarked() {
        final JsonNode json = MAPPER.readTree("{\"asset\":\"0193f0c4-1111-7000-8000-00000000000a\",\"revision\":2}");

        assertThat(References.find(AssetRef.CODEC, json).result()).hasValueSatisfying(found -> assertThat(found)
                .containsExactly(new FoundReference("asset", FILE.toString(), 2, "")));
        assertThat(AssetRef.CODEC.toString()).isEqualTo("MarkedCodec[asset]");
    }
}
