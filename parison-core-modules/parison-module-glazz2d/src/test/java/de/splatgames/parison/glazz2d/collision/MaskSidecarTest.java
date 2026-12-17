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
package de.splatgames.parison.glazz2d.collision;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.glazz2d.fixture.Starely;
import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tileset.Image;
import de.splatgames.parison.map.api.tileset.Tile;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Tests the collision masks of tilesets: the payload, the sidecar file, and that Tiled's files stay untouched.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class MaskSidecarTest {

    /**
     * A tileset of 2 by 2 pixel tiles; tile 1 has a property, the others nothing.
     */
    @NotNull
    private static final Tileset TINY = tiny();

    @Test
    @DisplayName("the sidecar writes the masks of a tileset in the engine's layout, tiles by id")
    void writesTheLayout() {
        final Tileset masked = MaskSidecar.withMasks(TINY, Map.of(
                3, new TileMask("water", List.of("#.", "##")),
                1, new TileMask("deck", List.of("..", ".#"))));

        assertThat(MaskSidecar.text("tiny", masked)).isEqualTo("""
                {
                 "about": "Per tile kind, which pixels of a tile are solid.",
                 "tile": 2,
                 "solid": "#",
                 "tilesets": {
                  "tiny": {
                   "1": {"kind": "deck", "rows": [
                    "..",
                    ".#"]},
                   "3": {"kind": "water", "rows": [
                    "#.",
                    "##"]}
                  }
                 }
                }
                """);
        assertThat(MaskSidecar.text("tiny", TINY)).endsWith("""
                 "tilesets": {
                  "tiny": {
                  }
                 }
                }
                """);
    }

    @Test
    @DisplayName("reading puts the masks on their tiles, adds tiles only for a mask and keeps everything else")
    void readsMasksOntoTiles() {
        final Tileset masked = MaskSidecar.withMasks(TINY, Map.of(1, new TileMask("deck", List.of("..", ".#")),
                3, new TileMask("water", List.of("#.", "##"))));
        final FileSet file = FileSet.builder().text(MaskSidecar.FILE, MaskSidecar.text("tiny", masked)).build();

        final Tileset read = MaskSidecar.read(file, TINY, "tiny").result().orElseThrow();

        assertThat(read).isEqualTo(masked);
        assertThat(read.tile(1).orElseThrow().properties()).containsExactly(Property.string("note", "keep"));
        assertThat(TileMask.of(read.tile(3).orElseThrow())).contains(new TileMask("water", List.of("#.", "##")));
        assertThat(read.tiles()).extracting(Tile::id).containsExactly(1, 3);
    }

    @Test
    @DisplayName("reading a file without a tile's mask removes the mask, and the tile when nothing else is left")
    void readingRemovesMasks() {
        final Tileset masked = MaskSidecar.withMasks(TINY, Map.of(1, new TileMask("deck", List.of("..", ".#")),
                3, new TileMask("water", List.of("#.", "##"))));
        final FileSet empty = FileSet.builder().text(MaskSidecar.FILE, MaskSidecar.text("tiny", TINY)).build();

        final Tileset read = MaskSidecar.read(empty, masked, "tiny").result().orElseThrow();

        assertThat(read).isEqualTo(TINY);
    }

    @Test
    @DisplayName("a file that is no mask file, or whose masks do not fit the tiles, is an error naming the problem")
    void refusesBadFiles() {
        assertThat(error("not json")).contains("is not JSON");
        assertThat(error("{\"tilesets\": 3}")).contains("has no object \"tilesets\"");
        assertThat(error("{\"tilesets\": {\"a\": {}, \"b\": {}}}")).contains("no masks of the tileset \"tiny\"");
        assertThat(error("{\"tilesets\": {\"tiny\": []}}")).contains("are no object");
        assertThat(error("{\"tilesets\": {\"tiny\": {\"x\": {\"kind\": \"a\", \"rows\": [\"..\", \"..\"]}}}}"))
                .contains("\"x\" is no tile id");
        assertThat(error("{\"tilesets\": {\"tiny\": {\"1\": {\"kind\": \"a\", \"rows\": [\"..\", \"x.\"]}}}}"))
                .contains("the mask of tile 1 is not");
        assertThat(error("{\"tilesets\": {\"tiny\": {\"1\": {\"kind\": \"a\", \"rows\": [\"...\"]}}}}"))
                .contains("is 3 by 1 pixels, the tiles 2 by 2");
        assertThat(MaskSidecar.read(FileSet.empty(), TINY, "tiny").error()).isPresent();
        assertThat(error("{\"tilesets\": {\"other\": {}}}")).contains("no masks of the tileset \"tiny\"");
        assertThat(error("{\"tilesets\": {\"tiny\": {\"01\": {\"kind\": \"a\", \"rows\": [\"..\", \"..\"]}}}}"))
                .contains("\"01\" is no tile id; write it as 1");
        final Tileset sheet = withImage(TINY);
        assertThat(MaskSidecar.read(FileSet.builder().text(MaskSidecar.FILE, "{\"tilesets\": {\"tiny\": {\"4\": "
                + "{\"kind\": \"a\", \"rows\": [\"..\", \"..\"]}}}}").build(), sheet, "tiny").error().orElseThrow())
                .contains("the tileset has 4 tiles, so there is no tile 4");
        assertThat(MaskSidecar.read(FileSet.builder().text(MaskSidecar.FILE, "{\"tilesets\": {\"tiny\": {\"3\": "
                + "{\"kind\": \"a\", \"rows\": [\"..\", \"..\"]}}}}").build(), sheet, "tiny").result()).isPresent();
    }

    @Test
    @DisplayName("a mask whose size is not the tiles' size is left out of the file, so the file always reads back")
    void wrongSizesAreLeftOut() {
        final Tileset masked = MaskSidecar.withMasks(TINY, Map.of(1, new TileMask("deck", List.of("..", ".#")),
                3, new TileMask("water", List.of("###", "###", "###"))));

        final String text = MaskSidecar.text("tiny", masked);

        assertThat(text).contains("\"1\": {").doesNotContain("\"3\": {");
        assertThat(MaskSidecar.read(FileSet.builder().text(MaskSidecar.FILE, text).build(), TINY, "tiny").result())
                .isPresent();
    }

    @Test
    @DisplayName("a mask has a word as kind and rows of # and . of one length, at most 256 by 256")
    void validatesMasks() {
        assertThat(new TileMask("fall", List.of("#.#", "...")).solidCount()).isEqualTo(2);
        assertThat(new TileMask("fall", List.of("#.#", "...")).solid(2, 0)).isTrue();
        assertThat(new TileMask("fall", List.of("#.#", "...")).solid(3, 0)).isFalse();
        assertThatThrownBy(() -> new TileMask("Fall", List.of("#"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TileMask("fall", List.of())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TileMask("fall", List.of("#", "##"))).isInstanceOf(
                IllegalArgumentException.class);
        assertThatThrownBy(() -> new TileMask("fall", List.of("#o"))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new TileMask("fall", List.of("#".repeat(257))))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new TileMask("fall", List.of("#".repeat(256))).width()).isEqualTo(256);
    }

    @Test
    @DisplayName("a tile that is in the tileset only for its mask is not written to the TSX file")
    void tsxLeavesMasksOut() {
        final ModuleTester maps = ModuleTester.of(MapModule.class);
        final FileSet before = maps.export(MapApi.TILESET, "tsx", TINY);
        final Tileset masked = MaskSidecar.withMasks(TINY, Map.of(1, new TileMask("deck", List.of("..", ".#")),
                3, new TileMask("water", List.of("#.", "##"))));

        assertThat(maps.export(MapApi.TILESET, "tsx", masked)).isEqualTo(before);
    }

    @Test
    @DisplayName("the format names the tileset by its document and reads it back through the project")
    void formatUsesTheDocumentName() {
        final Tileset masked = MaskSidecar.withMasks(TINY, Map.of(3, new TileMask("water", List.of("#.", "##"))));
        final FormatContext context = Starely.project(List.of(new ProjectDocument<>(MapApi.TILESET, "t1",
                "coast_water", masked)));
        final var format = Starely.format(Tileset.class, MaskSidecar.NAME);

        final FileSet files = format.write(masked, context);

        assertThat(files.paths()).containsExactly(MaskSidecar.FILE);
        assertThat(files.text(MaskSidecar.FILE)).contains("  \"coast_water\": {\n");
        assertThat(format.canRead()).isTrue();
        assertThat(format.read(files, TINY, Starely.project(List.of(new ProjectDocument<>(MapApi.TILESET, "t1",
                "coast_water", TINY)))).result()).contains(masked);
    }

    @Test
    @Tag("corpus")
    @DisplayName("every tileset of Starely's mask file writes its own block of that file, and its TSX file unchanged")
    void starelysMasks() throws IOException {
        final Path masks = Starely.MAP.getParent().resolve("tools").resolve("collision_masks.json");
        Starely.require("Map - Sonnenbach.tmx");
        final String whole = Files.readString(Starely.MAP.getParent().resolve("tools")
                .resolve("collision_masks.json"), StandardCharsets.UTF_8);
        final Map<String, String> blocks = blocks(whole);
        final ModuleTester maps = ModuleTester.of(MapModule.class);
        final List<String> differing = new ArrayList<>();
        int tiles = 0;
        for (final Map.Entry<String, String> block : blocks.entrySet()) {
            final Path tsx = Starely.MAP.resolve(block.getKey() + ".tsx");
            final byte[] original = Files.readAllBytes(tsx);
            final Tileset tileset = maps.importFile(MapApi.TILESET, tsx.getFileName().toString(), original);
            final Tileset masked = MaskSidecar.read(FileSet.builder().add(MaskSidecar.FILE, Files.readAllBytes(masks))
                    .build(), tileset, block.getKey()).result().orElseThrow();
            tiles += (int) masked.tiles().stream().filter(tile -> TileMask.of(tile).isPresent()).count();
            final String expected = "{\n \"about\": \"" + MaskSidecar.ABOUT + "\",\n \"tile\": 16,\n"
                    + " \"solid\": \"#\",\n \"tilesets\": {\n" + block.getValue() + " }\n}\n";
            if (!MaskSidecar.text(block.getKey(), masked).equals(expected)
                    || !java.util.Arrays.equals(maps.export(MapApi.TILESET, "tsx", masked).bytes("tileset.tsx"),
                    original)) {
                differing.add(block.getKey());
            }
        }
        System.out.printf("Starely's masks: %d tilesets, %d masks%n", blocks.size(), tiles);
        assertThat(blocks).hasSize(25);
        assertThat(tiles).isEqualTo(4993);
        assertThat(differing).isEmpty();
    }

    @FuzzTest(maxDuration = "20s")
    void readingNeverThrows(@NotNull final byte[] data) {
        final FileSet file = FileSet.builder().add(MaskSidecar.FILE, data).build();
        final DataResult<Tileset> read = MaskSidecar.read(file, TINY, "tiny");
        read.result().ifPresent(tileset -> {
            final FileSet again = FileSet.builder().text(MaskSidecar.FILE, MaskSidecar.text("tiny", tileset)).build();
            assertThat(MaskSidecar.read(again, TINY, "tiny").result()).contains(tileset);
        });
    }

    /**
     * Splits Starely's mask file into each tileset's block, from its name line to its closing brace line.
     *
     * @param whole the file
     * @return the blocks by tileset, each with a final line break and without a comma after its brace
     */
    @NotNull
    private static Map<String, String> blocks(@NotNull final String whole) {
        final Map<String, String> blocks = new LinkedHashMap<>();
        final String[] lines = whole.split("\n", -1);
        String name = null;
        StringBuilder block = new StringBuilder();
        for (final String line : lines) {
            if (line.startsWith("  \"") && line.endsWith("\": {")) {
                name = line.substring(3, line.length() - 4);
                block = new StringBuilder();
            }
            if (name != null) {
                block.append(line.equals("  },") ? "  }" : line).append('\n');
                if (line.equals("  }") || line.equals("  },")) {
                    blocks.put(name, block.toString());
                    name = null;
                }
            }
        }
        return blocks;
    }

    /**
     * Reads a text as the sidecar and returns the error.
     *
     * @param text the file's text
     * @return the error message
     */
    @NotNull
    private static String error(@NotNull final String text) {
        return MaskSidecar.read(FileSet.builder().text(MaskSidecar.FILE, text).build(), TINY, "tiny").error()
                .orElseThrow();
    }

    /**
     * Gives a tileset one image, as a sheet of its tiles.
     *
     * @param tileset the tileset
     * @return the copy with an image
     */
    @NotNull
    private static Tileset withImage(@NotNull final Tileset tileset) {
        return new Tileset(tileset.version(), tileset.tiledVersion(), tileset.name(), tileset.className(),
                tileset.tileWidth(), tileset.tileHeight(), tileset.spacing(), tileset.margin(), tileset.tileCount(),
                tileset.columns(), tileset.objectAlignment(), tileset.tileRenderSize(), tileset.fillMode(),
                tileset.backgroundColor(), Optional.of(new Image("tiny.png", Optional.empty(), Optional.empty(),
                Optional.empty(), 4, 4, List.of(), Optional.empty())), tileset.tileOffset(), tileset.grid(),
                tileset.properties(), tileset.wangSets(), tileset.transformations(), tileset.tiles(),
                tileset.form(), tileset.file());
    }

    /**
     * Makes a tileset of 2 by 2 pixel tiles whose tile 1 has a property.
     *
     * @return the tileset
     */
    @NotNull
    private static Tileset tiny() {
        final Tileset empty = Tileset.empty();
        final Tile one = new Tile(1, "", 1.0, Optional.empty(), List.of(Property.string("note", "keep")),
                Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty());
        return new Tileset(empty.version(), empty.tiledVersion(), "tiny", "", 2, 2, 0, 0, 4, 2,
                empty.objectAlignment(), empty.tileRenderSize(), empty.fillMode(), empty.backgroundColor(),
                empty.image(), empty.tileOffset(), empty.grid(), empty.properties(), empty.wangSets(),
                empty.transformations(), new ArrayList<>(new TreeMap<>(Map.of(1, one)).values()), empty.form(),
                empty.file());
    }
}
