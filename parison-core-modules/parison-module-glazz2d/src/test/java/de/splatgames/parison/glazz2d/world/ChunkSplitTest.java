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
package de.splatgames.parison.glazz2d.world;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the split of a map into the chunks of a world: placement, clipping, numbers, paths and the world file.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ChunkSplitTest {

    @Test
    @DisplayName("tile objects go to the chunk of their foot pixel, clipped rectangles are cut with fresh ids, and "
            + "other objects go whole to the chunk of their center")
    void placesObjects() {
        final List<ChunkSplit.Chunk> chunks = split();

        assertThat(chunks).extracting(ChunkSplit.Chunk::fileName)
                .containsExactly("isle_0_0.tmx", "isle_1_0.tmx", "isle_0_1.tmx", "isle_1_1.tmx");
        assertThat(text(chunks.get(1))).contains("""
                 <objectgroup id="2" name="Collision">
                  <object id="1000000" x="0" y="60" width="6" height="4"/>
                 </objectgroup>
                 <objectgroup id="3" name="POI">
                  <object id="3" name="door" type="door" x="-4" y="0" width="10" height="4"/>
                  <object id="4" gid="1" x="-0.5" y="10" width="2" height="2"/>
                 </objectgroup>
                """);
        assertThat(text(chunks.get(0))).contains("""
                 <objectgroup id="2" name="Collision">
                  <object id="2" x="60" y="60" width="4" height="4"/>
                 </objectgroup>
                """);
        assertThat(text(chunks.get(2))).contains("<object id=\"1000001\" x=\"60\" y=\"0\" width=\"4\" height=\"6\"/>");
        assertThat(text(chunks.get(3))).contains("<object id=\"1000002\" x=\"0\" y=\"0\" width=\"6\" height=\"6\"/>");
    }

    @Test
    @DisplayName("every chunk has the map's attributes at 64 by 64 tiles, its own properties before the map's, and the "
            + "tileset one folder up")
    void writesTheChunkHead() {
        final String first = text(split().getFirst());

        assertThat(first).startsWith("""
                <?xml version="1.0" encoding="UTF-8"?>
                <map version="1.10" tiledversion="1.11.1" orientation="orthogonal" renderorder="right-down" \
                width="64" height="64" tilewidth="1" tileheight="1" infinite="0" nextlayerid="4" \
                nextobjectid="1000003">
                 <properties>
                  <property name="chunk_x" type="int" value="0"/>
                  <property name="chunk_y" type="int" value="0"/>
                  <property name="master" value="Isle.tmx"/>
                  <property name="master_width" type="int" value="100"/>
                  <property name="master_height" type="int" value="70"/>
                  <property name="split_id_base" type="int" value="1000000"/>
                  <property name="weather.kinds" value="rain &amp; snow"/>
                 </properties>
                 <tileset firstgid="1" source="../ground.tsx"/>
                 <layer id="1" name="Ground" width="64" height="64">
                  <data encoding="csv">
                """);
        assertThat(first).endsWith("</map>\n");
    }

    @Test
    @DisplayName("a layer's slice is written as CSV rows, and cells beyond the map are 0")
    void slicesLayers() {
        final String corner = text(split().get(3));
        final int start = corner.indexOf("<data encoding=\"csv\">") + "<data encoding=\"csv\">".length();
        final String[] rows = corner.substring(start, corner.indexOf("</data>")).split("\n", -1);

        assertThat(rows).hasSize(66);
        assertThat(rows[1]).doesNotContain("2");
        assertThat(rows[2]).startsWith("2,0,").endsWith(",0,");
        assertThat(rows[64]).isEqualTo(String.join(",", java.util.Collections.nCopies(64, "0")));
        assertThat(rows[65]).isEmpty();
    }

    @Test
    @DisplayName("numbers are written exactly, without trailing zeros, exponents or a sign on zero")
    void formatsNumbers() {
        assertThat(ChunkSplit.format(new BigDecimal("210.50"))).isEqualTo("210.5");
        assertThat(ChunkSplit.format(new BigDecimal("16.0"))).isEqualTo("16");
        assertThat(ChunkSplit.format(new BigDecimal("1E+3"))).isEqualTo("1000");
        assertThat(ChunkSplit.format(new BigDecimal("1E-7"))).isEqualTo("0.0000001");
        assertThat(ChunkSplit.format(new BigDecimal("-0.0"))).isEqualTo("0");
        assertThat(ChunkSplit.format(new BigDecimal("-16.25"))).isEqualTo("-16.25");
    }

    @Test
    @DisplayName("a tileset's path is seen from the chunk folder beside the map")
    void movesTilesetPaths() {
        assertThat(ChunkSplit.sourceInChunkFolder("ground.tsx")).isEqualTo("../ground.tsx");
        assertThat(ChunkSplit.sourceInChunkFolder("./animated/../animated/sea.tsx")).isEqualTo("../animated/sea.tsx");
        assertThat(ChunkSplit.sourceInChunkFolder("../assets/x.tsx")).isEqualTo("../../assets/x.tsx");
        assertThat(ChunkSplit.sourceInChunkFolder("world/inner.tsx")).isEqualTo("inner.tsx");
        assertThat(ChunkSplit.sourceInChunkFolder("/abs/x.tsx")).isEqualTo("/abs/x.tsx");
    }

    @Test
    @DisplayName("the world file places every chunk, members in the engine's order, indented by four spaces")
    void writesTheWorld() {
        final String world = ChunkSplit.world(split().subList(0, 2), "world");

        assertThat(world).isEqualTo("""
                {
                    "maps": [
                        {
                            "fileName": "world/isle_0_0.tmx",
                            "height": 64,
                            "width": 64,
                            "x": 0,
                            "y": 0
                        },
                        {
                            "fileName": "world/isle_1_0.tmx",
                            "height": 64,
                            "width": 64,
                            "x": 64,
                            "y": 0
                        }
                    ],
                    "onlyShowAdjacentMaps": false,
                    "type": "world"
                }
                """);
        assertThat(ChunkSplit.world(List.of(), "world")).startsWith("{\n    \"maps\": [],\n");
    }

    @Test
    @DisplayName("a map without a size or with an object without a position is refused")
    void refusesBrokenMaps() {
        final ChunkSplit split = new ChunkSplit(Set.of());

        assertThatThrownBy(() -> split.split(XmlTree.parse(bytes("<map tilewidth=\"1\"/>")), "m.tmx", "m",
                element -> null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("tileheight");
        assertThatThrownBy(() -> split.split(XmlTree.parse(bytes("<map tilewidth=\"1\" tileheight=\"1\" width=\"1\" "
                + "height=\"1\" nextobjectid=\"1\"><objectgroup><object id=\"1\"/></objectgroup></map>")), "m.tmx",
                "m", element -> null)).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("no x");
    }

    /**
     * Splits the fixture: a map of 100 by 70 tiles of one pixel, a tile in each chunk's corner, a rectangle of
     * collision across the four chunks, a door and a tile object near the vertical chunk line.
     *
     * @return the chunks
     */
    @NotNull
    private static List<ChunkSplit.Chunk> split() {
        final StringBuilder csv = new StringBuilder("\n");
        for (int y = 0; y < 70; y++) {
            for (int x = 0; x < 100; x++) {
                final boolean corner = x % 64 == 0 && y % 64 == 1;
                csv.append(corner ? "2" : "0").append(x < 99 ? "," : y < 69 ? ",\n" : "\n");
            }
        }
        final String tmx = "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n"
                + "<map version=\"1.10\" tiledversion=\"1.11.1\" orientation=\"orthogonal\" renderorder=\"right-down\""
                + " width=\"100\" height=\"70\" tilewidth=\"1\" tileheight=\"1\" infinite=\"0\" nextlayerid=\"4\""
                + " nextobjectid=\"5\">\n"
                + " <!-- kept out -->\n"
                + " <properties>\n  <property name=\"weather.kinds\" value=\"rain &amp; snow\"/>\n </properties>\n"
                + " <tileset firstgid=\"1\" source=\"ground.tsx\"/>\n"
                + " <layer id=\"1\" name=\"Ground\" width=\"100\" height=\"70\">\n  <data encoding=\"csv\">" + csv
                + "</data>\n </layer>\n"
                + " <objectgroup id=\"2\" name=\"Collision\">\n"
                + "  <object id=\"2\" x=\"60\" y=\"60\" width=\"10\" height=\"10\"/>\n"
                + " </objectgroup>\n"
                + " <objectgroup id=\"3\" name=\"POI\">\n"
                + "  <object id=\"3\" name=\"door\" type=\"door\" x=\"60\" y=\"0\" width=\"10\" height=\"4\"/>\n"
                + "  <object id=\"4\" gid=\"1\" x=\"63.5\" y=\"10\" width=\"2\" height=\"2\"/>\n"
                + " </objectgroup>\n"
                + "</map>\n";
        return new ChunkSplit(Set.of("Collision")).split(XmlTree.parse(bytes(tmx)), "Isle.tmx", "isle",
                element -> null);
    }

    /**
     * Writes a chunk's file as text.
     *
     * @param chunk the chunk
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final ChunkSplit.Chunk chunk) {
        return new String(XmlTree.write(chunk.root()), StandardCharsets.UTF_8);
    }

    /**
     * Encodes a text.
     *
     * @param text the text
     * @return its UTF-8 bytes
     */
    @NotNull
    private static byte[] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
