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

package de.splatgames.parison.map.tiled;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.Base64;
import java.util.Optional;
import java.util.zip.DeflaterOutputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of {@link Cells}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class CellsTest {

    @Test
    @DisplayName("CSV is laid out as Tiled writes it and read back, flip bits included")
    void csv() {
        final int[] cells = {1, 0, 0x8000_0002, 3};

        assertThat(Cells.csv(cells, 2)).isEqualTo("\n1,0,\n2147483650,3\n");
        assertThat(Cells.parseCsv("\n1,0,\n2147483650,3\n", 4)).containsExactly(cells);
        assertThat(Cells.csv(new int[] {5}, 1)).isEqualTo("\n5\n");
    }

    @Test
    @DisplayName("CSV with the wrong count, a number above 32 bits, an empty value or another character is refused")
    void refusesBrokenCsv() {
        assertThatThrownBy(() -> Cells.parseCsv("1,2,3", 2)).isInstanceOf(TiledException.class)
                .hasMessageContaining("more than the 2 cells");
        assertThatThrownBy(() -> Cells.parseCsv("1", 2)).isInstanceOf(TiledException.class)
                .hasMessageContaining("holds 1 cells, but its layer has 2");
        assertThatThrownBy(() -> Cells.parseCsv("4294967296", 1)).isInstanceOf(TiledException.class);
        assertThatThrownBy(() -> Cells.parseCsv("1,,2", 3)).isInstanceOf(TiledException.class);
        assertThatThrownBy(() -> Cells.parseCsv("1;2", 2)).isInstanceOf(TiledException.class);
    }

    @Test
    @DisplayName("base64 is written as Tiled lays it out, uncompressed, with zlib and with gzip, and read back")
    void base64() {
        final int[] cells = {1, 0x8000_0002};

        assertThat(Cells.base64(cells, Optional.empty(), -1)).isEqualTo("\n   AQAAAAIAAIA=\n  ");
        assertThat(Cells.base64(cells, Optional.of("zlib"), -1)).isEqualTo("\n   eJxjZGBgYGJgaAAAAJgAhA==\n  ");
        assertThat(Cells.parseBase64(Cells.base64(cells, Optional.of("gzip"), 9), Optional.of("gzip"), 2))
                .containsExactly(cells);
        assertThat(Cells.parseBase64("eJxjZGBgYGJgaAAAAJgAhA==", Optional.of("zlib"), 2)).containsExactly(cells);
    }

    @Test
    @DisplayName("zstd, broken streams and streams that expand beyond the layer are refused")
    void refusesBrokenBase64() {
        assertThatThrownBy(() -> Cells.parseBase64("AAAA", Optional.of("zstd"), 1)).isInstanceOf(TiledException.class)
                .hasMessageContaining("zstd").hasMessageContaining("save the map in Tiled");
        assertThatThrownBy(() -> Cells.parseBase64("!!!", Optional.empty(), 1)).isInstanceOf(TiledException.class);
        assertThatThrownBy(() -> Cells.parseBase64("AQAA", Optional.of("zlib"), 1))
                .isInstanceOf(TiledException.class);
        assertThatThrownBy(() -> Cells.parseBase64("AQAAAA==", Optional.of("gzip"), 1))
                .isInstanceOf(TiledException.class);
        assertThatThrownBy(() -> Cells.parseBase64(bomb(), Optional.of("zlib"), 4)).isInstanceOf(TiledException.class)
                .hasMessageContaining("expands to more");
        assertThatThrownBy(() -> Cells.parseBase64("AQAAAA==", Optional.empty(), 2)).isInstanceOf(TiledException.class);
    }

    @Test
    @DisplayName("the hash of cells is the SHA-256 of their little-endian bytes")
    void hash() {
        assertThat(Cells.hash(new int[] {1, 0x8000_0002}))
                .isEqualTo("4e02900a39612d2db7f092b59bc88c0b1d31767efc9a6d758b21bb09b09b8710");
    }

    /**
     * Returns a zlib stream that expands to a megabyte of zeros, in base64.
     *
     * @return the text
     */
    @NotNull
    private static String bomb() {
        try {
            final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            try (DeflaterOutputStream out = new DeflaterOutputStream(bytes)) {
                out.write(new byte[1 << 20]);
            }
            return Base64.getEncoder().encodeToString(bytes.toByteArray());
        } catch (final IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
