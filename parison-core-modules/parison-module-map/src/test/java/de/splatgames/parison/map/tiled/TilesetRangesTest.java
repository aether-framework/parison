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

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatFixture;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of the ranges of gids a map takes from its tilesets: the tile counts a map takes when brought in, and moving a
 * tileset to another first gid.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TilesetRangesTest {

    @Test
    @DisplayName("a map brought in takes the tile counts of the tileset documents it names")
    void takesTileCounts() throws IOException {
        final FormatFixture fixture = FormatFixture.in("starely").document("ground", "starely/ground.tsx").build();
        final TileMap read = new TmxFormat(Target.CURRENT).readNew(files(), TileMap.empty(), fixture.context())
                .result().orElseThrow();
        final Tileset ground = new Tileset(Tileset.empty().version(), Tileset.empty().tiledVersion(), "ground", "",
                16, 16, 0, 0, 256, 16, Tileset.empty().objectAlignment(), Tileset.empty().tileRenderSize(),
                Tileset.empty().fillMode(), Tileset.empty().backgroundColor(), Tileset.empty().image(),
                Tileset.empty().tileOffset(), Tileset.empty().grid(), List.of(), List.of(),
                Tileset.empty().transformations(), List.of(), Tileset.empty().form(), Tileset.empty().file());
        final TileMap linked = new TmxFormat(Target.CURRENT).link(read, fixture.context(ProjectDocuments.of(List.of(
                new ProjectDocument<>(MapApi.TILESET, "ground", "ground", ground))))).result().orElseThrow();

        assertThat(linked.head().tilesets()).extracting(TilesetUse::tileCount).containsExactly(256, 0, 0);
        assertThat(linked.head().tilesetOf(256)).isZero();
        assertThat(linked.head().tilesetOf(257)).isEqualTo(-1);
    }

    @Test
    @DisplayName("moving a tileset renumbers its cells and tile objects, flips kept, and the map exports the move")
    void movesATileset() throws IOException {
        final TileMap read = new TmxFormat(Target.CURRENT).readNew(files(), TileMap.empty(), FormatContext.empty())
                .result().orElseThrow();
        final List<TilesetUse> uses = read.head().tilesets();
        final TileMap counted = new TileMap(CorpusSupport.withTilesets(read.head(), List.of(
                uses.get(0).withTileCount(256), uses.get(1).withTileCount(11), uses.get(2).withTileCount(30))),
                read.tiles(), read.objects(), read.data());

        final TileMap moved = counted.withFirstGid(1, 300);

        final String text = new String(Objects.requireNonNull(new TmxFormat(Target.CURRENT).write(moved)
                .bytes(TmxFormat.FILE)), StandardCharsets.UTF_8);
        assertThat(text).contains("<tileset firstgid=\"300\" source=\"alpine50.tsx\"/>", "3,300,0,1,",
                "gid=\"300\" x=\"16\"", "gid=\"2147483948\"", "gid=\"301\"");
        assertThat(read.tilesOf(read.head().layers().get(0).id()).orElseThrow().get(1, 1)).isEqualTo(9601);
        final MapHead head = moved.head();
        assertThat(head.tilesetOf(300)).isEqualTo(1);
        assertThat(head.tilesetOf(9601)).isEqualTo(-1);
    }

    @Test
    @DisplayName("a tileset cannot move into its neighbors' ranges, and first gids must rise")
    void refusesOverlaps() throws IOException {
        final TileMap read = new TmxFormat(Target.CURRENT).readNew(files(), TileMap.empty(), FormatContext.empty())
                .result().orElseThrow();

        assertThatThrownBy(() -> read.withFirstGid(1, 100)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> read.withFirstGid(1, 9700)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> CorpusSupport.withTilesets(read.head(), List.of(read.head().tilesets().get(1),
                read.head().tilesets().get(0)))).isInstanceOf(IllegalArgumentException.class);
    }

    /**
     * Returns the files of the excerpt of Starely's master.
     *
     * @return the one file
     * @throws IOException if it cannot be read
     */
    @NotNull
    private static FileSet files() throws IOException {
        try (InputStream in = Objects.requireNonNull(TilesetRangesTest.class.getResourceAsStream(
                "/corpus/starely/excerpt.tmx"), "the excerpt")) {
            return FileSet.builder().add(TmxFormat.FILE, in.readAllBytes()).build();
        }
    }
}
