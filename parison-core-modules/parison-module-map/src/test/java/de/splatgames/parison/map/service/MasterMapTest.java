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

package de.splatgames.parison.map.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.tiled.StarelyCorpusTest;
import de.splatgames.parison.map.tiled.Target;
import de.splatgames.parison.map.tiled.TmxFormat;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.testing.ModuleTester;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Iterator;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

/**
 * Starely's largest map, 29.8 MB with 186,000 objects, brought in as an import does: how long it takes, how much
 * memory it holds, and whether its parts fit the bounds the server sets for one part and for a document handled whole.
 *
 * <p>The figures are printed for the record; the assertions hold the bounds. Without Starely's repository beside this
 * one the test is skipped.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag("corpus")
class MasterMapTest {

    /**
     * The most bytes one part may have on every path that writes one: 1 MiB.
     */
    private static final long MAX_PART = 1L << 20;

    /**
     * The most bytes of part content a document handled whole may have by default: 48 MB as the server counts it.
     */
    private static final long MAX_WHOLE = 48L * 1024 * 1024;

    @Test
    @DisplayName("the master map imports, fits the bounds of parts and of whole documents, and comes back")
    void importsWithinTheBounds() throws IOException {
        final Path master = StarelyCorpusTest.MAP.resolve("Map - Sonnenbach.tmx");
        Assumptions.assumeTrue(Files.isRegularFile(master), "Starely's master map is not at " + master);
        final byte[] bytes = Files.readAllBytes(master);
        final Runtime runtime = Runtime.getRuntime();
        System.gc();
        final long before = runtime.totalMemory() - runtime.freeMemory();

        final long readStart = System.nanoTime();
        final TileMap map = ModuleTester.of(MapModule.class).importFile(MapApi.MAP, "Map - Sonnenbach.tmx", bytes,
                FormatContext.empty());
        final long readMillis = (System.nanoTime() - readStart) / 1_000_000;
        System.gc();
        final long held = runtime.totalMemory() - runtime.freeMemory() - before;

        final DocumentParts<TileMap, ?> parts = cast(ModuleTester.of(MapModule.class).definition().documents().get(0)
                .requireParts());
        final long splitStart = System.nanoTime();
        final JsonNode whole = parts.toJson(map).result().orElseThrow();
        final long splitMillis = (System.nanoTime() - splitStart) / 1_000_000;
        long total = whole.get(DocumentParts.HEAD).toString().getBytes(StandardCharsets.UTF_8).length;
        final long head = total;
        long largest = 0;
        int tiles = 0;
        int objects = 0;
        final Iterator<Map.Entry<String, JsonNode>> entries = whole.get(DocumentParts.PARTS).properties().iterator();
        while (entries.hasNext()) {
            final Map.Entry<String, JsonNode> entry = entries.next();
            final long size = entry.getValue().toString().getBytes(StandardCharsets.UTF_8).length;
            total += size;
            largest = Math.max(largest, size);
            if (entry.getKey().startsWith("tiles/")) {
                tiles++;
            } else {
                objects++;
            }
        }
        final int objectCount = map.objects().values().stream().mapToInt(set -> set.size()).sum();

        final long writeStart = System.nanoTime();
        final FileSet written = new TmxFormat(Target.CURRENT).write(map);
        final long writeMillis = (System.nanoTime() - writeStart) / 1_000_000;

        System.out.printf("Master map: read %d ms, holds about %d MB, split and encoded %d ms, written %d ms%n",
                readMillis, held / (1024 * 1024), splitMillis, writeMillis);
        System.out.printf("Master map: %d objects, %d tile chunks, %d object buckets, head %d bytes, largest part %d "
                + "bytes, all parts %d bytes%n", objectCount, tiles, objects, head, largest, total);
        assertThat(written.bytes(TmxFormat.FILE)).isEqualTo(bytes);
        assertThat(objectCount).isEqualTo(186_065);
        assertThat(largest).as("the largest part").isLessThanOrEqualTo(MAX_PART);
        assertThat(total).as("the whole document's parts").isLessThanOrEqualTo(MAX_WHOLE);
    }

    /**
     * Casts a declaration of parts to the map's.
     *
     * @param parts the declaration
     * @return the same declaration, typed
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static DocumentParts<TileMap, ?> cast(@NotNull final DocumentParts<?, ?> parts) {
        return (DocumentParts<TileMap, ?>) parts;
    }
}
