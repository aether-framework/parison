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

package de.splatgames.parison.examples.format;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.examples.tiles.TiledMap;
import de.splatgames.parison.examples.tiles.Tileset;
import de.splatgames.parison.examples.tiles.TilesetModule;
import de.splatgames.parison.module.api.format.AssetInfo;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatFixture;
import de.splatgames.parison.module.api.format.ProjectPaths;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Runs the example tile editor's formats against fake files and documents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FormatFixtureExamplesTest {

    /**
     * The image of the tests.
     */
    private static final AssetRef IMAGE = AssetRef.of(UUID.fromString("019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9f"));

    @Test
    @DisplayName("a tileset writes its image's path relative to its own file and reads it back as the same file")
    void roundTrip() {
        final ModuleTester tester = ModuleTester.of(TilesetModule.class);
        final Tileset read = FormatFixtureExamples.roundTrip(tester, new Tileset("Forest", IMAGE, ""));

        assertThat(read.image()).isEqualTo(IMAGE);
        assertThat(read.imagePath()).isEqualTo("../Images/forest.png");
    }

    @Test
    @DisplayName("a path to a place without a file reads as a pending reference, which writes that path again")
    void pendingPaths() {
        final ModuleTester tester = ModuleTester.of(TilesetModule.class);
        final FormatFixture fixture = FormatFixture.in("Tilesets").build();

        final Tileset read = tester.importFile(TilesetModule.TILESET, "Tilesets/forest.tsx",
                "<tileset name=\"x\">\n <image source=\"../Art/forest.png\"/>\n</tileset>\n"
                        .getBytes(StandardCharsets.UTF_8), fixture.context());
        final FileSet written = tester.export(TilesetModule.TILESET, "tsx", read, fixture.context());

        assertThat(fixture.unresolved()).containsExactly("Art/forest.png");
        assertThat(fixture.context().assets().info(read.image())).isEmpty();
        assertThat(written.text("tileset.tsx")).contains("source=\"../Art/forest.png\"");
        assertThatThrownBy(() -> tester.importFile(TilesetModule.TILESET, "forest.tsx",
                "<tileset name=\"x\">\n <image source=\"../../forest.png\"/>\n</tileset>\n"
                        .getBytes(StandardCharsets.UTF_8), FormatFixture.in("").build().context()))
                .isInstanceOf(AssertionError.class).hasMessageContaining("leaves the project");
    }

    @Test
    @DisplayName("a map names its tileset by the tileset file's path and reads it back as the tileset's id")
    void documentLinks() {
        final ModuleTester tester = ModuleTester.of(TilesetModule.class);
        final FormatFixture fixture = FormatFixture.in("Maps/Harbor")
                .document("tileset-1", "Tilesets/forest.tsx").build();

        final FileSet written = tester.export(TilesetModule.MAP, "tmx", new TiledMap(
                Optional.of(DocumentRef.of("tileset-1")), ""),
                fixture.context());
        final TiledMap read = tester.importFile(TilesetModule.MAP, "Maps/Harbor/harbor.tmx",
                written.bytes("map.tmx"), fixture.context());
        final TiledMap lost = tester.importFile(TilesetModule.MAP, "Maps/Harbor/harbor.tmx",
                "<map>\n <tileset source=\"gone.tsx\"/>\n</map>\n".getBytes(StandardCharsets.UTF_8),
                fixture.context());

        assertThat(written.text("map.tmx")).contains("source=\"../../Tilesets/forest.tsx\"");
        assertThat(read).isEqualTo(new TiledMap(Optional.of(DocumentRef.of("tileset-1")),
                "../../Tilesets/forest.tsx"));
        assertThat(lost).isEqualTo(new TiledMap(Optional.empty(), "gone.tsx"));
        assertThat(fixture.unresolved()).containsExactly("Maps/Harbor/gone.tsx");
    }

    @Test
    @DisplayName("facts and bytes answer for the revision the fixture holds, and paths start at the file named")
    void factsBytesAndPaths() throws IOException {
        final FormatFixture fixture = FormatFixture.in("Tilesets")
                .file(IMAGE, "Images/forest.png", AssetInfo.image("forest.png", "image/png", 3, 2, 1),
                        new byte[] {1, 2, 3})
                .build();

        assertThat(fixture.context().assets().info(IMAGE)).map(AssetInfo::width).contains(2);
        assertThat(fixture.context().assets().info(AssetRef.pinned(IMAGE.asset(), 2))).isEmpty();
        assertThat(fixture.context().assets().relativePath(AssetRef.pinned(IMAGE.asset(), 2)))
                .contains("../Images/forest.png");
        assertThat(fixture.context().assets().relativePath(IMAGE, "deep/inside/file.tsx"))
                .contains("../../../Images/forest.png");
        final Optional<InputStream> bytes = fixture.context().assets().open(IMAGE);
        assertThat(bytes).isPresent();
        try (InputStream input = bytes.orElseThrow()) {
            assertThat(input.readAllBytes()).containsExactly(1, 2, 3);
        }
        assertThat(fixture.context().assets().byPath("../Images/forest.png")).contains(IMAGE);
        assertThat(ProjectPaths.resolve("a/b", "./../c//d")).contains("a/c/d");
        assertThat(ProjectPaths.resolve("a", "https://example.com/x.png")).isEmpty();
        assertThat(ProjectPaths.resolve("a", "C:\\x.png")).isEmpty();
        assertThat(ProjectPaths.resolve("a", "/x.png")).isEmpty();
        assertThat(ProjectPaths.relativize("a/b", "a/b/c.png")).isEqualTo("c.png");
        assertThat(ProjectPaths.relativize("a/b", "a/c.png")).isEqualTo("../c.png");
    }
}
