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

import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.module.api.format.AssetInfo;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatFixture;
import de.splatgames.parison.module.api.format.ProjectPaths;
import de.splatgames.parison.module.api.reference.AssetRef;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The round trip of Starely's whole map directory: every TMX and TSX file read and written again, byte for byte.
 *
 * <p>The directory is 66 MB and lives in the Starely repository beside Parison's, so it is not copied into the test
 * resources; without it the test is skipped with a message. {@code CorpusTest} covers the same features with a small
 * committed corpus.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("corpus")
public class StarelyCorpusTest {

    /**
     * Where Starely's map directory lies: where the property {@code starely.map} says, or {@code starely/map} in the
     * nearest directory above the working directory that has one.
     */
    @NotNull
    public static final Path MAP = locate();

    @Test
    @DisplayName("every TMX and TSX file and the world of Starely's map come back byte for byte")
    void everyFileRoundTrips() throws IOException {
        Assumptions.assumeTrue(Files.isDirectory(MAP), "Starely's map directory is not at " + MAP.toAbsolutePath()
                + "; set -Dstarely.map to run the corpus");
        final List<String> failures = new ArrayList<>();
        int maps = 0;
        int tilesets = 0;
        int worlds = 0;
        try (Stream<Path> files = Files.walk(MAP)) {
            for (final Path file : files.filter(Files::isRegularFile).sorted().toList()) {
                final String name = file.getFileName().toString();
                final byte[] bytes = Files.readAllBytes(file);
                final String problem;
                if (name.endsWith(".tmx")) {
                    maps++;
                    problem = RoundTrip.check(new TmxFormat(Target.CURRENT), TileMap.empty(), bytes,
                            FormatContext.empty());
                } else if (name.endsWith(".tsx")) {
                    tilesets++;
                    problem = RoundTrip.check(new TsxFormat(Target.CURRENT), Tileset.empty(), bytes,
                            FormatContext.empty());
                } else if (name.endsWith(".world")) {
                    worlds++;
                    problem = RoundTrip.check(new WorldFormat(), World.empty(), bytes, FormatContext.empty());
                } else {
                    continue;
                }
                if (problem != null) {
                    failures.add(MAP.relativize(file) + ": " + problem);
                }
            }
        }
        assertThat(maps).as("TMX files").isEqualTo(87);
        assertThat(tilesets).as("TSX files").isEqualTo(124);
        assertThat(worlds).as("world files").isEqualTo(1);
        assertThat(failures).as(failures.size() + " files differ").isEmpty();
    }

    @Test
    @DisplayName("brought in with the folder of images beside it, every path resolves and every file comes back")
    void withTheImagesEveryPathResolves() throws IOException {
        Assumptions.assumeTrue(Files.isDirectory(MAP), "Starely's map directory is not at " + MAP.toAbsolutePath());
        final Path root = MAP.getParent();
        final Path assets = root.resolve("map-assets");
        Assumptions.assumeTrue(Files.isDirectory(assets), "Starely's map-assets directory is not beside its map");
        final List<String> files = new ArrayList<>();
        final List<String> documents = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root.resolve("map"))) {
            walk.filter(Files::isRegularFile).map(file -> root.relativize(file).toString().replace('\\', '/'))
                    .filter(path -> path.endsWith(".tmx") || path.endsWith(".tsx") || path.endsWith(".world"))
                    .sorted().forEach(documents::add);
        }
        try (Stream<Path> walk = Files.walk(assets)) {
            walk.filter(Files::isRegularFile).map(file -> root.relativize(file).toString().replace('\\', '/'))
                    .sorted().forEach(files::add);
        }
        final List<String> failures = new ArrayList<>();
        final List<String> unresolved = new ArrayList<>();
        int linked = 0;
        for (final String path : documents) {
            final FormatFixture.Builder builder = FormatFixture.in(ProjectPaths.parent(path));
            for (final String file : files) {
                builder.file(AssetRef.of(UUID.nameUUIDFromBytes(file.getBytes(StandardCharsets.UTF_8))), file,
                        AssetInfo.file(file.substring(file.lastIndexOf('/') + 1), "image/png", 1));
            }
            for (final String document : documents) {
                builder.document(UUID.nameUUIDFromBytes(document.getBytes(StandardCharsets.UTF_8)).toString(),
                        document);
            }
            final FormatFixture fixture = builder.build();
            final byte[] bytes = Files.readAllBytes(root.resolve(path));
            final String problem = path.endsWith(".tmx")
                    ? RoundTrip.check(new TmxFormat(Target.CURRENT), TileMap.empty(), bytes, fixture.context())
                    : path.endsWith(".tsx")
                    ? RoundTrip.check(new TsxFormat(Target.CURRENT), Tileset.empty(), bytes, fixture.context())
                    : RoundTrip.check(new WorldFormat(), World.empty(), bytes, fixture.context());
            if (problem != null) {
                failures.add(path + ": " + problem);
            }
            unresolved.addAll(fixture.unresolved().stream().map(missing -> path + " -> " + missing).toList());
            if (path.endsWith(".tmx")) {
                final TileMap map = new TmxFormat(Target.CURRENT).readNew(FileSet.builder().add(TmxFormat.FILE, bytes)
                        .build(), TileMap.empty(), fixture.context()).result().orElseThrow();
                linked += (int) map.head().tilesets().stream().filter(use -> use.tileset().isPresent()).count();
            } else if (path.endsWith(".world")) {
                final World world = new WorldFormat().readNew(FileSet.builder().add(WorldFormat.FILE, bytes).build(),
                        World.empty(), fixture.context()).result().orElseThrow();
                assertThat(world.maps()).hasSize(81).allMatch(map -> map.map().isPresent());
            }
        }
        assertThat(failures).as(failures.size() + " files differ").isEmpty();
        assertThat(unresolved).as("paths that name nothing").isEmpty();
        assertThat(linked).as("tilesets of maps linked to their documents").isGreaterThan(6000);
    }

    @Test
    @DisplayName("brought in without the folder of images, image paths stay pending and every file comes back")
    void withoutTheImagesPathsStayPending() throws IOException {
        Assumptions.assumeTrue(Files.isDirectory(MAP), "Starely's map directory is not at " + MAP.toAbsolutePath());
        final Path tileset = MAP.resolve("ground.tsx");
        final FormatFixture fixture = FormatFixture.in("map").build();
        final byte[] bytes = Files.readAllBytes(tileset);

        assertThat(RoundTrip.check(new TsxFormat(Target.CURRENT), Tileset.empty(), bytes, fixture.context()))
                .isNull();
        assertThat(fixture.unresolved()).isNotEmpty().allMatch(path -> path.startsWith("map-assets/"));
    }

    /**
     * Finds Starely's map directory.
     *
     * @return the directory, which may not exist
     */
    @NotNull
    private static Path locate() {
        final String property = System.getProperty("starely.map");
        if (property != null) {
            return Path.of(property);
        }
        for (Path directory = Path.of("").toAbsolutePath(); directory != null; directory = directory.getParent()) {
            final Path candidate = directory.resolve("starely").resolve("map");
            if (Files.isDirectory(candidate)) {
                return candidate;
            }
        }
        return Path.of("starely", "map");
    }
}
