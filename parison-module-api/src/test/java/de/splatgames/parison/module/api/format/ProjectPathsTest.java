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

package de.splatgames.parison.module.api.format;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.reference.AssetRef;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests the paths between the files of an export or an import, and the fake files of {@link FormatFixture}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProjectPathsTest {

    @ParameterizedTest
    @CsvSource({"Tilesets,../Images/forest.png,Images/forest.png", "a/b,./../c//d,a/c/d", ",x.png,x.png",
            "a,b/../c.png,a/c.png", "'',a/./b,a/b"})
    @DisplayName("resolves relative paths against a directory")
    void resolves(@Nullable final String directory,
                  @NotNull final String relative,
                  @NotNull final String expected) {
        assertThat(ProjectPaths.resolve(directory == null ? "" : directory, relative)).contains(expected);
    }

    @ParameterizedTest
    @ValueSource(strings = {"../x.png", "a/../../x.png", "/etc/passwd", "C:/x.png", "a\\b.png", "https://x/y.png",
        " ", "", "..", "a/..", "x\u0000.png"})
    @DisplayName("names nothing for paths that leave the project, are absolute or hold unsafe characters")
    void refuses(@NotNull final String relative) {
        assertThat(ProjectPaths.resolve("", relative)).isEmpty();
    }

    @Test
    @DisplayName("refuses text longer than the bound")
    void refusesLongText() {
        assertThat(ProjectPaths.resolve("", "a/".repeat(ProjectPaths.MAX_LENGTH))).isEmpty();
    }

    @ParameterizedTest
    @CsvSource({"Tilesets,Images/forest.png,../Images/forest.png", ",Images/forest.png,Images/forest.png",
            "a/b,a/b/c.png,c.png", "a/b,a/c.png,../c.png", "a/b,x/y/z.png,../../x/y/z.png", "a,a,../a"})
    @DisplayName("relativizes a target against a directory")
    void relativizes(@Nullable final String directory,
                     @NotNull final String target,
                     @NotNull final String expected) {
        assertThat(ProjectPaths.relativize(directory == null ? "" : directory, target)).isEqualTo(expected);
        assertThat(ProjectPaths.resolve(directory == null ? "" : directory, expected)).contains(target);
    }

    @Test
    @DisplayName("refuses to relativize to the top, and joins and splits paths")
    void edges() {
        assertThatThrownBy(() -> ProjectPaths.relativize("a", "")).isInstanceOf(IllegalArgumentException.class);
        assertThat(ProjectPaths.parent("a/b/c")).isEqualTo("a/b");
        assertThat(ProjectPaths.parent("c")).isEmpty();
        assertThat(ProjectPaths.join("", "c")).isEqualTo("c");
        assertThat(ProjectPaths.join("a", "")).isEqualTo("a");
    }

    @Test
    @DisplayName("starts a file set's path in its directory and refuses a path no file set allows")
    void directories() {
        assertThat(ProjectPaths.directory("Maps", null)).isEqualTo("Maps");
        assertThat(ProjectPaths.directory("Maps", "map.tmx")).isEqualTo("Maps");
        assertThat(ProjectPaths.directory("Maps", "chunks/0-0.tmx")).isEqualTo("Maps/chunks");
        assertThatThrownBy(() -> ProjectPaths.directory("Maps", "../../x.tmx"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("../../x.tmx");
        assertThatThrownBy(() -> ProjectPaths.directory("Maps", "a//b"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("gives paths that differ in case or Unicode normalization the same key")
    void keys() {
        assertThat(ProjectPaths.key("Tiles/Grass.png")).isEqualTo(ProjectPaths.key("tiles/grass.PNG"));
        assertThat(ProjectPaths.key("Bu\u0308hne/a.png")).isEqualTo(ProjectPaths.key("B\u00fchne/A.png"));
        assertThat(ProjectPaths.key("STRASSE")).isEqualTo(ProjectPaths.key("stra\u00dfe"));
        assertThat(ProjectPaths.key("a/b")).isNotEqualTo(ProjectPaths.key("a/c"));
    }

    @Test
    @DisplayName("the fixture compares paths as the server does and hands out no pending place the tree refuses")
    void fixtureRules() {
        final AssetRef image = AssetRef.of(UUID.fromString("019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9f"));
        final FormatFixture fixture = FormatFixture.in("Maps")
                .file(image, "Tiles/Grass.png", AssetInfo.image("Grass.png", "image/png", 3, 1, 1),
                        "abc".getBytes(StandardCharsets.UTF_8))
                .document("tileset", "Tilesets/Forest.tsx").build();
        final FormatAssets assets = fixture.context().assets();

        assertThat(assets.byPath("../tiles/grass.png")).contains(image);
        assertThat(assets.byPath("../../Tiles/Grass.png", "chunks/0-0.tmx")).contains(image);
        assertThat(fixture.context().documents().byPath("../tilesets/forest.TSX")).contains("tileset");
        assertThat(assets.byPath("../" + "a/".repeat(13) + "deep.png")).isEmpty();
        assertThat(assets.byPath("../ spaced /x.png")).isEmpty();
        assertThat(assets.byPath("../Art/missing.png")).isPresent();
        assertThat(assets.byPath("../art/MISSING.png")).isEqualTo(assets.byPath("../Art/missing.png"));
        assertThat(fixture.unresolved()).contains("Art/missing.png", " spaced /x.png");
        assertThatThrownBy(() -> assets.relativePath(image, "../x.tmx"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> fixture.context().documents().byPath("x.tsx", "/abs.tmx"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
