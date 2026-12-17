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

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.format.DecodeBudget;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.DocumentLinks;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatAssets;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.service.Services;
import java.util.Arrays;
import org.jetbrains.annotations.NotNull;

/**
 * Fuzzes the readers of TMX, TSX, world and project files: reading never throws, and what a file reads into writes a
 * file that reads into content that writes the same file again. Every invocation has a small decode budget, so the
 * checks of sizes, chunks and nesting are reached by inputs of a few kilobytes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FormatsFuzzTest {

    /**
     * The largest input one invocation looks at.
     */
    private static final int MAX_BYTES = 65_536;

    /**
     * The decode budget of one invocation: 8 MiB, a million cells.
     */
    private static final long SMALL_BUDGET = 8L << 20;

    @FuzzTest(maxDuration = "2m")
    void mapsNeverThrowAndWriteStably(@NotNull final byte[] data) {
        check(new TmxFormat(Target.CURRENT), TileMap.empty(), data);
    }

    @FuzzTest(maxDuration = "2m")
    void tilesetsNeverThrowAndWriteStably(@NotNull final byte[] data) {
        check(new TsxFormat(Target.CURRENT), Tileset.empty(), data);
    }

    @FuzzTest(maxDuration = "2m")
    void worldsNeverThrowAndWriteStably(@NotNull final byte[] data) {
        check(new WorldFormat(), World.empty(), data);
    }

    @FuzzTest(maxDuration = "2m")
    void projectsNeverThrowAndWriteStably(@NotNull final byte[] data) {
        check(new ProjectFormat(), ProjectTypes.empty(), data);
    }

    /**
     * Returns a context whose decode budget is small, so that files claiming many cells reach the budget's checks
     * quickly instead of spending the fuzzer's time decoding.
     *
     * @return the context, with a budget of 8 MiB
     */
    @NotNull
    private static FormatContext context() {
        return FormatContext.of(Extensions.none(), ProjectDocuments.none(), Services.none(), FormatAssets.none(),
                DocumentLinks.none(), DecodeBudget.of(SMALL_BUDGET));
    }

    /**
     * Reads a fuzzed file, and if it reads, writes it, reads that and writes it again.
     *
     * @param <T>     the content type
     * @param format  the format
     * @param initial the content of a new document
     * @param data    the file
     */
    private static <T> void check(@NotNull final DocumentFormat<T> format,
                                  @NotNull final T initial,
                                  @NotNull final byte[] data) {
        final byte[] bounded = data.length <= MAX_BYTES ? data : Arrays.copyOf(data, MAX_BYTES);
        final String path = format.shape().path().orElseThrow();
        final DataResult<T> read = format.readNew(FileSet.builder().add(path, bounded).build(), initial, context());
        if (read.isError()) {
            assertThat(read.error().orElseThrow()).startsWith(path);
            return;
        }
        final byte[] once = format.write(read.result().orElseThrow()).bytes(path);
        assertThat(once).isNotNull();
        final DataResult<T> again = format.readNew(FileSet.builder().add(path, once).build(), initial, context());
        assertThat(again.error()).isEmpty();
        assertThat(format.write(again.result().orElseThrow()).bytes(path)).isEqualTo(once);
    }
}
