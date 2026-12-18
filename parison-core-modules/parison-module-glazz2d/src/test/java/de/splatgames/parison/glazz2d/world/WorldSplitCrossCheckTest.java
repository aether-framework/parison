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

import de.splatgames.parison.glazz2d.fixture.Starely;
import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.testing.Patience;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * Every map of Starely's checkout that the world export takes, exported by the module and split by Starely's own
 * {@code chunk.py} in a scratch folder, gives the same files byte for byte. Starely keeps a world only for its master;
 * this covers the other maps, test maps without the contract's properties included.
 *
 * <p>The test runs Starely's tool, read only, with Python 3; it is skipped with a message when either is absent.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("corpus")
class WorldSplitCrossCheckTest {

    /**
     * The master, whose world {@code WorldExportCorpusTest} compares with the world Starely keeps.
     */
    @NotNull
    private static final String MASTER = "Map - Sonnenbach.tmx";

    @Test
    @DisplayName("every finite orthogonal map of Starely exports as chunk.py splits it, byte for byte")
    void everyMapMatchesChunkPy() throws IOException, InterruptedException {
        final Path tool = Starely.MAP.getParent().resolve("tools").resolve("chunk.py");
        Assumptions.assumeTrue(Files.isRegularFile(tool), "Starely's chunk.py is not at " + tool);
        final List<Path> maps = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(Starely.MAP)) {
            walk.filter(path -> path.toString().endsWith(".tmx") && !path.startsWith(Starely.MAP.resolve("world")))
                    .sorted().forEach(maps::add);
        }
        final ModuleTester tester = ModuleTester.of(MapModule.class);
        final List<String> compared = new ArrayList<>();
        final List<String> differing = new ArrayList<>();
        for (final Path source : maps) {
            final String file = source.getFileName().toString();
            final String name = file.substring(0, file.length() - ".tmx".length());
            final TileMap map = tester.importFile(MapApi.MAP, file, Files.readAllBytes(source));
            if (map.head().infinite() || !"orthogonal".equals(map.head().orientation()) || file.equals(MASTER)) {
                continue;
            }
            final String stem = WorldExport.stemOf(name);
            final Path scratch = Files.createTempDirectory("glazz2d-split");
            try {
                final Path copy = scratch.resolve("map").resolve(file);
                Files.createDirectories(copy.getParent());
                Files.copy(source, copy);
                if (!split(tool, copy, scratch.resolve("map").resolve(stem + ".world"))) {
                    return;
                }
                final FileSet ours = Starely.format(TileMap.class, WorldExport.NAME).write(map, Starely.project(
                        List.of(new ProjectDocument<>(MapApi.MAP, "m", name, map))));
                final TreeSet<String> theirs = new TreeSet<>();
                theirs.add(stem + ".world");
                final Path folder = scratch.resolve("map").resolve(WorldExport.CHUNKS);
                try (Stream<Path> walk = Files.walk(folder)) {
                    walk.filter(Files::isRegularFile).forEach(path -> theirs.add(WorldExport.CHUNKS + "/"
                            + folder.relativize(path).toString().replace('\\', '/')));
                }
                if (!new TreeSet<>(ours.paths()).equals(theirs)) {
                    differing.add(file + ": paths " + ours.paths() + " vs " + theirs);
                }
                for (final String path : ours.paths()) {
                    final Path other = scratch.resolve("map").resolve(path);
                    if (!Files.isRegularFile(other) || !Arrays.equals(ours.bytes(path), Files.readAllBytes(other))) {
                        differing.add(file + ": " + path);
                    }
                }
                compared.add(file);
            } finally {
                try (Stream<Path> walk = Files.walk(scratch)) {
                    walk.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
                }
            }
        }
        System.out.printf("chunk.py cross-check: %s; %d differ%n", compared, differing.size());

        assertThat(compared).contains("main.tmx");
        assertThat(differing).isEmpty();
    }

    /**
     * Runs Starely's splitter on a map in a scratch folder, within a bounded time.
     *
     * @param tool   the splitter
     * @param master the map's copy
     * @param world  the world file to write
     * @return {@code true} if it ran; {@code false} after skipping the test because Python is absent
     * @throws IOException if the process cannot be started for another reason than a missing Python
     * @throws InterruptedException if the wait is interrupted
     */
    private static boolean split(@NotNull final Path tool,
                                 @NotNull final Path master,
                                 @NotNull final Path world) throws IOException, InterruptedException {
        final Process process;
        try {
            process = new ProcessBuilder("python3", "-I", tool.toString(), "split", master.toString(),
                    world.toString()).redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.DISCARD)
                    .start();
        } catch (final IOException exception) {
            Assumptions.abort("Python 3 is not on the path, so chunk.py cannot be compared");
            return false;
        }
        process.getOutputStream().close();
        final boolean ended = process.waitFor(Patience.seconds(120), TimeUnit.SECONDS);
        if (!ended) {
            process.destroyForcibly();
        }
        assertThat(ended).as("chunk.py ends within two minutes").isTrue();
        assertThat(process.exitValue()).as("chunk.py's exit value").isZero();
        return true;
    }
}
