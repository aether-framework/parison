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

import de.splatgames.parison.module.api.fixture.Plot;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartedContent;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link Grid}: cells across chunk lines and negative coordinates, the parts it writes and reads, and its bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class GridTest {

    @Test
    @DisplayName("sets and reads cells on both sides of a chunk line and below zero, and drops a chunk that empties")
    void cellsAndChunks() {
        final Grid grid = new Grid();

        assertThat(grid.set(31, 0, 5)).isZero();
        assertThat(grid.set(32, 0, 6)).isZero();
        assertThat(grid.set(-1, -1, -1)).isZero();

        assertThat(grid.get(31, 0)).isEqualTo(5);
        assertThat(grid.get(32, 0)).isEqualTo(6);
        assertThat(Integer.toUnsignedLong(grid.get(-1, -1))).isEqualTo(4_294_967_295L);
        assertThat(grid.get(100, 100)).isZero();
        assertThat(grid.chunkCount()).isEqualTo(3);
        assertThat(grid.set(32, 0, 0)).isEqualTo(6);
        assertThat(grid.chunkCount()).isEqualTo(2);
        assertThat(grid.chunk(1, 0)).isEmpty();
        assertThat(grid.chunk(-1, -1)).hasValueSatisfying(chunk -> assertThat(chunk.filled()).isEqualTo(1));
        assertThat(grid.set(500, 500, 0)).isZero();
        assertThat(grid.chunkCount()).isEqualTo(2);
        assertThat(grid).hasToString("Grid[2 chunks]");
    }

    @Test
    @DisplayName("writes one part per chunk under kind/layer/x,y and reads only its own layer back")
    void parts() {
        final Grid grid = new Grid();
        grid.fill(30, 0, 4, 1, 9);
        grid.set(-33, 5, 2);
        final PartedContent.Builder<Plot.Head> builder = PartedContent.builder(new Plot.Head(64, 64));
        grid.toParts(builder, Plot.TILES, "ground");
        final Grid other = new Grid();
        other.set(0, 0, 1);
        other.toParts(builder, Plot.TILES, "roof");
        final PartedContent<Plot.Head> content = builder.build();

        assertThat(content.keys()).extracting(PartKey::value).containsExactly("tiles/ground/-2,0",
                "tiles/ground/0,0", "tiles/ground/1,0", "tiles/roof/0,0");
        final Grid read = Grid.fromParts(content, Plot.TILES, "ground");
        assertThat(read).isEqualTo(grid).hasSameHashCodeAs(grid).isNotEqualTo(other);
        assertThat(read.get(33, 0)).isEqualTo(9);
        assertThat(Grid.fromParts(content, Plot.TILES, "cellar").isEmpty()).isTrue();
    }

    @Test
    @DisplayName("names and parses chunk keys, and tells keys of other layers and malformed ones apart")
    void keys() {
        assertThat(Grid.key(Plot.TILES, "ground", -3, 7).value()).isEqualTo("tiles/ground/-3,7");
        assertThat(Grid.chunkOf(PartKey.of("tiles/ground/-3,7"), Plot.TILES, "ground")).containsExactly(-3, 7);
        assertThat(Grid.chunkOf(PartKey.of("tiles/roof/0,0"), Plot.TILES, "ground")).isNull();
        assertThat(Grid.chunkOf(PartKey.of("tiles/ground/0:0"), Plot.TILES, "ground")).isNull();
        assertThat(Grid.chunkOf(PartKey.of("tiles/ground/9999999,0"), Plot.TILES, "ground")).isNull();
        assertThatThrownBy(() -> Grid.key(Plot.TILES, "ground", 1 << 19, 0))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("outside the grid");
        assertThatThrownBy(() -> Grid.key(Plot.TILES, "a/b", 0, 0)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("no layer id");
        assertThat(Grid.isLayerId("Ground_1.a:b-c")).isTrue();
        assertThat(Grid.isLayerId("")).isFalse();
        assertThat(Grid.isLayerId("x".repeat(65))).isFalse();
        assertThat(Grid.isLayerId(null)).isFalse();
        assertThat(Grid.isGridKind(Plot.TILES)).isTrue();
        assertThat(Grid.isGridKind(Plot.SPOTS)).isFalse();
    }

    @Test
    @DisplayName("refuses cells beyond the bounds and empty rectangles")
    void bounds() {
        final Grid grid = new Grid();

        assertThatThrownBy(() -> grid.set(Grid.MAX_COORDINATE, 0, 1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("outside the grid");
        assertThatThrownBy(() -> grid.get(0, -Grid.MAX_COORDINATE - 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> grid.fill(0, 0, 0, 1, 1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at least one column");
        assertThatThrownBy(() -> grid.fill(Grid.MAX_COORDINATE - 1, 0, 2, 1, 1))
                .isInstanceOf(IllegalArgumentException.class);
        grid.set(Grid.MAX_COORDINATE - 1, -Grid.MAX_COORDINATE, 3);
        assertThat(grid.get(Grid.MAX_COORDINATE - 1, -Grid.MAX_COORDINATE)).isEqualTo(3);
    }

    @Test
    @DisplayName("a copy is independent of the original")
    void copies() {
        final Grid grid = new Grid();
        grid.set(1, 1, 1);
        final Grid copy = grid.copy();

        copy.set(1, 1, 2);

        assertThat(grid.get(1, 1)).isEqualTo(1);
        assertThat(grid).isNotEqualTo(copy);
    }
}
