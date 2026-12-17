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

import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.glazz2d.engine.EngineFile;
import de.splatgames.parison.glazz2d.engine.EngineFileFormat;
import de.splatgames.parison.glazz2d.fixture.Starely;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.TreeSet;
import java.util.stream.Stream;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The world export against Starely's own files: the master map read by the Map module and exported as a Glazz2D world
 * gives Starely's world file, every chunk file and every collision bitfield, byte for byte; the season and weather
 * files come in as the module's data files and go out unchanged.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("corpus")
class WorldExportCorpusTest {

    @Test
    @DisplayName("the master exports as Starely's world, chunks and bitfields, byte for byte")
    void exportsStarelysWorld() throws IOException {
        final Path worldFile = Starely.require("sonnenbach.world");
        final Path chunkFolder = Starely.require("world");
        final TileMap master = Starely.master();
        final World world = Starely.world();
        final FormatContext context = Starely.project(List.of(
                new ProjectDocument<>(MapApi.MAP, "master", "Map - Sonnenbach", master),
                new ProjectDocument<>(MapApi.WORLD, "world", "sonnenbach", world)));
        final DocumentFormat<TileMap> format = Starely.format(TileMap.class, WorldExport.NAME);

        final long start = System.nanoTime();
        final FileSet files = format.write(master, context);
        final long millis = (System.nanoTime() - start) / 1_000_000;

        final TreeSet<String> expected = new TreeSet<>();
        expected.add("sonnenbach.world");
        try (Stream<Path> walk = Files.walk(chunkFolder)) {
            walk.filter(Files::isRegularFile).forEach(path -> expected.add(WorldExport.CHUNKS + "/"
                    + chunkFolder.relativize(path).toString().replace('\\', '/')));
        }
        final List<String> differing = new ArrayList<>();
        long bytes = 0;
        for (final String path : files.paths()) {
            final Path theirs = path.equals("sonnenbach.world") ? worldFile : chunkFolder.resolve(
                    path.substring(WorldExport.CHUNKS.length() + 1));
            bytes += files.bytes(path).length;
            if (!Files.isRegularFile(theirs) || !Arrays.equals(files.bytes(path), Files.readAllBytes(theirs))) {
                differing.add(path);
            }
        }
        System.out.printf("Glazz2D world of Starely's master: %d files, %d bytes, in %d ms; %d differ%n",
                files.size(), bytes, millis, differing.size());

        assertThat(new TreeSet<>(files.paths())).isEqualTo(expected);
        assertThat(differing).as("files that differ from Starely's").isEmpty();
    }

    @Test
    @DisplayName("Starely's seasons.json and weather.json come in as data files and go out byte for byte")
    void exportsStarelysDataFiles() throws IOException {
        final ModuleTester glazz = ModuleTester.of(Glazz2dModule.class);
        for (final String name : List.of("seasons.json", "weather.json")) {
            final byte[] original = Files.readAllBytes(Starely.require(name));

            final EngineFile file = glazz.importFile(Glazz2dModule.DATA_FILE, "map/" + name, original);

            assertThat(glazz.export(Glazz2dModule.DATA_FILE, EngineFileFormat.NAME, file)
                    .bytes(EngineFileFormat.FILE)).as(name).isEqualTo(original);
        }
    }
}
