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

package de.splatgames.parison.server.content.document.service.parts;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.util.Base64;
import java.util.zip.Adler32;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests how a save decides whether a part changed: grid chunks by their cells, everything else by its text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PartContentTest {

    /**
     * The canonical text of a chunk whose first cell is 1, as the JDK compresses it.
     */
    private static final String FIRST_IS_ONE = "eJztwQEJAAAAAqD6f7ofoTYAAADAuwEgAAAC";

    @Test
    @DisplayName("the same cells compressed differently are the same content; other cells and other parts are not")
    void comparesChunksByCells() {
        final byte[] raw = new byte[4096];
        raw[0] = 1;
        final String stored = "{\"cells\":\"" + Base64.getEncoder().encodeToString(storedZlib(raw)) + "\"}";
        final String canonical = "{\"cells\":\"" + FIRST_IS_ONE + "\"}";

        assertThat(PartedStorage.sameContent(stored, canonical)).isTrue();
        raw[4] = 2;
        assertThat(PartedStorage.sameContent("{\"cells\":\"" + Base64.getEncoder().encodeToString(storedZlib(raw))
                + "\"}", canonical)).isFalse();
        assertThat(PartedStorage.sameContent("{\"cells\":\"x\"}", "{\"cells\":\"y\"}")).isFalse();
        assertThat(PartedStorage.sameContent("{\"values\":[1]}", "{\"values\":[1]}")).isTrue();
        assertThat(PartedStorage.sameContent("{\"values\":[1]}", "{\"values\":[2]}")).isFalse();
        assertThat(PartedStorage.sameContent("{\"cells\":\"" + FIRST_IS_ONE + "\",\"extra\":1}", canonical))
                .isFalse();
    }

    /**
     * Wraps bytes into zlib's format with one stored, uncompressed deflate block.
     *
     * @param raw the bytes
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
}
