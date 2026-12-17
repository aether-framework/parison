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

package de.splatgames.parison.module.api.parts.grid;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.zip.Adler32;
import java.util.zip.Deflater;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Tests {@link GridChunk}: the packed, deflated and Base64 encoded cells, their canonical form and the refusals.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class GridChunkTest {

    /**
     * Reads JSON for the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The canonical text of a chunk whose first cell is 1 and whose other cells are zero.
     */
    private static final String FIRST_IS_ONE = "eJztwQEJAAAAAqD6f7ofoTYAAADAuwEgAAAC";

    @Test
    @DisplayName("packs cells little-endian into the canonical text and reads them back as unsigned values")
    void roundTrip() {
        final int[] values = new int[GridChunk.CELLS];
        values[0] = 7;
        values[GridChunk.CELLS - 1] = -1;

        final GridChunk chunk = GridChunk.of(values);

        assertThat(chunk.cells()).isEqualTo("eJztwUERAAAIAyB/659YzbEDMgAAAECzfQeJ9gQE");
        assertThat(chunk.values()).containsExactly(values);
        assertThat(Integer.toUnsignedLong(chunk.values()[GridChunk.CELLS - 1])).isEqualTo(4_294_967_295L);
        assertThat(chunk.filled()).isEqualTo(2);
        assertThat(chunk).hasToString("GridChunk[2 filled cells, 40 characters]");
    }

    @Test
    @DisplayName("a text written without compression becomes the same canonical text as the compressed one")
    void canonicalizes() {
        final byte[] raw = new byte[GridChunk.CELLS * 4];
        raw[0] = 1;

        final GridChunk stored = new GridChunk(Base64.getEncoder().encodeToString(storedZlib(raw)));

        assertThat(stored.cells()).isEqualTo(FIRST_IS_ONE);
        assertThat(stored).isEqualTo(new GridChunk(FIRST_IS_ONE));
    }

    @Test
    @DisplayName("the codec reads and writes an object with the one property cells, and reports invalid text")
    void codec() {
        final JsonNode json = MAPPER.readTree("{\"cells\":\"" + FIRST_IS_ONE + "\"}");

        final GridChunk chunk = GridChunk.CODEC.parse(JsonNodeOps.INSTANCE, json).result().orElseThrow();

        assertThat(chunk.values()[0]).isEqualTo(1);
        assertThat(GridChunk.CODEC.encodeStart(JsonNodeOps.INSTANCE, chunk).result()).contains(json);
        assertThat(GridChunk.CODEC.parse(JsonNodeOps.INSTANCE, MAPPER.readTree("{\"cells\":\"!!\"}")).error())
                .hasValueSatisfying(message -> assertThat(message).contains("not Base64"));
    }

    @Test
    @DisplayName("refuses cells all zero, too few or too many, not Base64 or zlib, or a text too long")
    void refusesInvalidCells() {
        assertThatThrownBy(() -> GridChunk.of(new int[GridChunk.CELLS])).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("all zero");
        assertThatThrownBy(() -> GridChunk.of(new int[GridChunk.CELLS - 1]))
                .isInstanceOf(IllegalArgumentException.class).hasMessage("A grid chunk has 1024 cells, not 1023");
        assertThatThrownBy(() -> GridChunk.of(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new GridChunk(null)).isInstanceOf(NullPointerException.class);
        final byte[] short1 = new byte[4095];
        short1[0] = 1;
        assertThatThrownBy(() -> new GridChunk(Base64.getEncoder().encodeToString(storedZlib(short1))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("A grid chunk's cells hold 4095 bytes, not 4096");
        final byte[] large = new byte[1024 * 1024];
        large[0] = 1;
        assertThatThrownBy(() -> new GridChunk(Base64.getEncoder().encodeToString(deflated(large))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("more than 4096 bytes");
        assertThatThrownBy(() -> new GridChunk("not base64!")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not Base64");
        assertThatThrownBy(() -> new GridChunk(Base64.getEncoder().encodeToString(
                "plain".getBytes(StandardCharsets.UTF_8)))).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("not zlib-compressed");
        assertThatThrownBy(() -> new GridChunk("A".repeat(16 * 1024 + 1)))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("at most 16384 characters");
        final byte[] zeros = new byte[GridChunk.CELLS * 4];
        assertThatThrownBy(() -> new GridChunk(Base64.getEncoder().encodeToString(deflated(zeros))))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("all zero");
    }

    @Test
    @DisplayName("refuses bytes after the end of the compressed cells")
    void refusesTrailingBytes() {
        final byte[] raw = new byte[GridChunk.CELLS * 4];
        raw[5] = 3;
        final byte[] compressed = deflated(raw);
        final byte[] trailing = new byte[compressed.length + 2];
        System.arraycopy(compressed, 0, trailing, 0, compressed.length);

        assertThatThrownBy(() -> new GridChunk(Base64.getEncoder().encodeToString(trailing)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("hasCells tells a chunk with a value from an empty one")
    void hasCells() {
        final int[] values = new int[GridChunk.CELLS];
        assertThat(GridChunk.hasCells(values)).isFalse();
        values[512] = 9;
        assertThat(GridChunk.hasCells(values)).isTrue();
    }

    @FuzzTest(maxDuration = "10s")
    void decodingIsCanonical(@NotNull final byte[] data) {
        final String text = new String(data, StandardCharsets.ISO_8859_1);
        final GridChunk chunk;
        try {
            chunk = new GridChunk(text);
        } catch (final IllegalArgumentException refused) {
            return;
        }

        assertThat(chunk.values()).hasSize(GridChunk.CELLS);
        assertThat(new GridChunk(chunk.cells())).isEqualTo(chunk);
        assertThat(GridChunk.of(chunk.values())).isEqualTo(chunk);
    }

    /**
     * Wraps bytes into zlib's format with one stored, uncompressed deflate block, as a browser may write them.
     *
     * @param raw the bytes, at most 65535
     * @return the zlib stream
     */
    @NotNull
    private static byte[] storedZlib(@NotNull final byte[] raw) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(0x78);
        out.write(0x01);
        out.write(0x01);
        out.write(raw.length & 0xFF);
        out.write(raw.length >>> 8);
        out.write(~raw.length & 0xFF);
        out.write((~raw.length >>> 8) & 0xFF);
        out.writeBytes(raw);
        final Adler32 adler = new Adler32();
        adler.update(raw);
        final long sum = adler.getValue();
        out.write((int) (sum >>> 24) & 0xFF);
        out.write((int) (sum >>> 16) & 0xFF);
        out.write((int) (sum >>> 8) & 0xFF);
        out.write((int) sum & 0xFF);
        return out.toByteArray();
    }

    /**
     * Compresses bytes with the JDK's deflater in zlib's format.
     *
     * @param raw the bytes
     * @return the zlib stream
     */
    @NotNull
    private static byte[] deflated(@NotNull final byte[] raw) {
        final Deflater deflater = new Deflater();
        try {
            deflater.setInput(raw);
            deflater.finish();
            final ByteArrayOutputStream out = new ByteArrayOutputStream();
            final byte[] buffer = new byte[4096];
            while (!deflater.finished()) {
                out.write(buffer, 0, deflater.deflate(buffer));
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }
}
