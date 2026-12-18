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

package de.splatgames.parison.server.content.live.parts;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Measures live painting on a canvas the size of a large tile map: 720 by 480 cells in 15 layers, 1,171 chunks that
 * hold cells. It times a stroke of 8 cells and one of 1,000 cells end to end (sent, applied, stored, acknowledged, and
 * received by a second person) and the read of a viewport, and prints the numbers. The bounds asserted are loose; they
 * catch a regression by an order of magnitude, not a slow machine.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class LivePartsPerformanceTest {

    /**
     * The directory with the jars of Translation and the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * The layers of the canvas.
     */
    private static final int LAYERS = 15;

    /**
     * The chunks that hold cells, as in the large map measured.
     */
    private static final int CHUNKS = 1171;

    /**
     * The people painting at once in the measurement of concurrent painters.
     */
    private static final int PAINTERS = 4;

    /**
     * The strokes each of them paints.
     */
    private static final int STROKES = 15;

    /**
     * The chunk columns of a 720-cell-wide canvas.
     */
    private static final int COLUMNS = 23;

    /**
     * The chunk rows of a 480-cell-high canvas.
     */
    private static final int ROWS = 15;

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Registers the directory of the fixture modules.
     *
     * @param registry the registry
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @Test
    @DisplayName("strokes of 8 and 1,000 cells and a viewport read on a canvas of 1,171 chunks")
    void measures() throws Exception {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient olga = admin.createUser(this.port, "perf" + run);
        final HttpTestClient mira = admin.createUser(this.port, "mate" + run);
        final String project = olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Perf")))
                .location();
        final String projectId = project.substring(project.lastIndexOf('/') + 1);
        olga.send("PUT", project + "/modules/" + ContributorFixture.ID, null);
        olga.send("PUT", project + "/members/mate" + run, HttpTestClient.json(Map.of("role", "EDITOR")));
        final String canvas = olga.send("POST", project + "/documents", HttpTestClient.json(Map.of("module",
                ContributorFixture.ID, "type", "canvas", "name", "Master"))).location();
        final String canvasId = canvas.substring(canvas.lastIndexOf('/') + 1);
        final long bytes = seed(olga, canvas);

        try (LiveSocket olgas = LiveSocket.open(olga, this.port);
             LiveSocket miras = LiveSocket.open(mira, this.port)) {
            olgas.subscribe(projectId, canvasId, null, null);
            miras.subscribe(projectId, canvasId, null, null);
            for (int warm = 0; warm < 10; warm++) {
                this.stroke(olgas, miras, canvasId, 8, warm);
            }
            final long[][] small = new long[30][];
            for (int index = 0; index < small.length; index++) {
                small[index] = this.stroke(olgas, miras, canvasId, 8, 100 + index);
            }
            final long[][] large = new long[20][];
            for (int index = 0; index < large.length; index++) {
                large[index] = this.stroke(olgas, miras, canvasId, 1000, 200 + index);
            }
            final long[] spread = new long[10];
            for (int index = 0; index < spread.length; index++) {
                final StringBuilder cells = new StringBuilder();
                for (int chunk = 0; chunk < GridOp.MAX_CHUNKS; chunk++) {
                    if (chunk > 0) {
                        cells.append(',');
                    }
                    cells.append(chunk % COLUMNS * 32 + index).append(',').append(chunk / COLUMNS * 32 + index)
                            .append(',').append(1 + index);
                }
                final long start = System.nanoTime();
                final JsonNode ack = olgas.op(canvasId, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                        + "\"cells\":[" + cells + "]}");
                spread[index] = System.nanoTime() - start;
                assertThat(ack.path("t").asString()).as(ack.toString()).isEqualTo("ack");
                miras.nextOp(canvasId);
            }
            final long[] concurrent = this.concurrently(admin, project, projectId, canvasId, run);
            final List<String> viewport = new ArrayList<>();
            for (int layer = 0; layer < LAYERS; layer++) {
                for (int row = 4; row < 8; row++) {
                    for (int column = 6; column < 12; column++) {
                        viewport.add("tiles/" + layerName(layer) + "/" + column + "," + row);
                    }
                }
            }
            final long[] reads = new long[10];
            int found = 0;
            for (int index = 0; index < reads.length; index++) {
                final long start = System.nanoTime();
                final JsonNode read = olga.send("POST", canvas + "/parts/read", HttpTestClient.json(Map.of("keys",
                        viewport, "head", true))).tree();
                reads[index] = System.nanoTime() - start;
                found = read.path("parts").size();
            }

            final String report = String.format("Live parts on %d chunks in %d layers, %d bytes of chunks:%n"
                    + "  stroke of 8 cells, op to ack: median %.1f ms, max %.1f ms; to the other client: median "
                    + "%.1f ms, max %.1f ms%n"
                    + "  stroke of 1000 cells, op to ack: median %.1f ms, max %.1f ms; to the other client: median "
                    + "%.1f ms, max %.1f ms%n"
                    + "  slice of %d cells spread over %d chunks, op to ack: median %.1f ms, max %.1f ms%n"
                    + "  %d painters at once, %d strokes of 8 cells each, op to ack: median %.1f ms, max %.1f ms%n"
                    + "  viewport read of %d keys (%d chunks present) with the head: median %.1f ms, max %.1f ms%n",
                    CHUNKS, LAYERS, bytes, median(small, 0), max(small, 0), median(small, 1), max(small, 1),
                    median(large, 0), max(large, 0), median(large, 1), max(large, 1), GridOp.MAX_CHUNKS,
                    GridOp.MAX_CHUNKS, median(spread), max(spread), PAINTERS, STROKES, median(concurrent),
                    max(concurrent), viewport.size(), found, median(reads), max(reads));
            System.out.print(report);
            Files.writeString(Path.of("target", "live-parts-measurements.txt"), report,
                    StandardCharsets.UTF_8);
            assertThat(median(small, 0)).isLessThan(Patience.seconds(1) * 1000.0);
            assertThat(median(large, 0)).isLessThan(Patience.seconds(2) * 1000.0);
            assertThat(found).isPositive();
        }
    }

    /**
     * Lets several people paint strokes of 8 cells at the same time, each on an area of their own.
     *
     * @param admin     the administrator
     * @param project   the project's path
     * @param projectId the project
     * @param canvasId  the document
     * @param run       makes the login names unique
     * @return the time of every stroke from send to acknowledgment, in nanoseconds
     * @throws Exception if an answer does not arrive in time
     */
    @NotNull
    private long[] concurrently(@NotNull final HttpTestClient admin,
                                @NotNull final String project,
                                @NotNull final String projectId,
                                @NotNull final String canvasId,
                                @NotNull final String run) throws Exception {
        final List<LiveSocket> sockets = new ArrayList<>();
        for (int painter = 0; painter < PAINTERS; painter++) {
            final String name = "p" + painter + run;
            final HttpTestClient person = admin.createUser(this.port, name);
            admin.send("PUT", project + "/members/" + name, HttpTestClient.json(Map.of("role", "EDITOR")));
            final LiveSocket socket = LiveSocket.open(person, this.port);
            socket.subscribe(projectId, canvasId, null, null);
            sockets.add(socket);
        }
        final ExecutorService pool = Executors.newFixedThreadPool(PAINTERS);
        try {
            final List<Future<long[]>> futures = new ArrayList<>();
            for (int painter = 0; painter < PAINTERS; painter++) {
                final LiveSocket socket = sockets.get(painter);
                final int area = painter;
                futures.add(pool.submit(() -> {
                    final long[] times = new long[STROKES];
                    for (int stroke = 0; stroke < STROKES; stroke++) {
                        final StringBuilder cells = new StringBuilder();
                        for (int cell = 0; cell < 8; cell++) {
                            if (cell > 0) {
                                cells.append(',');
                            }
                            cells.append(300 + area * 64 + cell).append(',').append(100 + stroke).append(',')
                                    .append(1 + stroke);
                        }
                        final long start = System.nanoTime();
                        final JsonNode ack = socket.op(canvasId, "grid.set", "{\"part\":\"tiles\",\"layer\":"
                                + "\"ground\",\"cells\":[" + cells + "]}");
                        times[stroke] = System.nanoTime() - start;
                        assertThat(ack.path("t").asString()).as(ack.toString()).isEqualTo("ack");
                    }
                    return times;
                }));
            }
            final long[] all = new long[PAINTERS * STROKES];
            for (int painter = 0; painter < PAINTERS; painter++) {
                System.arraycopy(futures.get(painter).get(Patience.seconds(60), TimeUnit.SECONDS),
                        0, all, painter * STROKES, STROKES);
            }
            return all;
        } finally {
            pool.shutdownNow();
            for (final LiveSocket socket : sockets) {
                socket.close();
            }
        }
    }

    /**
     * Paints one stroke and times it.
     *
     * @param sender   the painter
     * @param watcher  the other person
     * @param canvasId the document
     * @param cells    the number of cells
     * @param round    makes each stroke's values differ from the last
     * @return the milliseconds to the acknowledgment and to the other client, in nanoseconds
     * @throws Exception if an answer does not arrive in time
     */
    @NotNull
    private long[] stroke(@NotNull final LiveSocket sender,
                          @NotNull final LiveSocket watcher,
                          @NotNull final String canvasId,
                          final int cells,
                          final int round) throws Exception {
        final StringBuilder list = new StringBuilder();
        for (int index = 0; index < cells; index++) {
            if (index > 0) {
                list.append(',');
            }
            list.append(100 + index % 40).append(',').append(200 + index / 40).append(',').append(1 + round % 50);
        }
        final long start = System.nanoTime();
        final JsonNode ack = sender.op(canvasId, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"cells\":["
                + list + "]}");
        final long acked = System.nanoTime() - start;
        assertThat(ack.path("t").asString()).as(ack.toString()).isEqualTo("ack");
        watcher.nextOp(canvasId);
        final long seen = System.nanoTime() - start;
        return new long[] {acked, seen};
    }

    /**
     * Stores the chunks of the canvas: the ground full, the other layers with some chunks each.
     *
     * @param owner  the owner
     * @param canvas the canvas's path
     * @return the bytes of the chunks' text
     */
    private static long seed(@NotNull final HttpTestClient owner, @NotNull final String canvas) {
        final List<Map<String, Object>> parts = new ArrayList<>();
        long bytes = 0;
        int layer = 0;
        int position = 0;
        for (int chunk = 0; chunk < CHUNKS; chunk++) {
            if (layer == 0 && position == COLUMNS * ROWS) {
                layer = 1;
                position = 0;
            }
            if (layer > 0 && position == 59) {
                layer++;
                position = 0;
            }
            final int column = layer == 0 ? position % COLUMNS : (position * 7 + layer) % COLUMNS;
            final int row = layer == 0 ? position / COLUMNS : (position * 3 + layer * 5) % ROWS;
            final String cells = GridChunk.of(tiles(layer, column, row)).cells();
            bytes += cells.length();
            final Map<String, Object> change = new LinkedHashMap<>();
            change.put("key", "tiles/" + layerName(layer) + "/" + column + "," + row);
            change.put("content", Map.of("cells", cells));
            change.put("baseRevision", 0);
            if (parts.stream().noneMatch(existing -> existing.get("key").equals(change.get("key")))) {
                parts.add(change);
            }
            position++;
        }
        for (int from = 0; from < parts.size(); from += 1000) {
            final HttpTestClient.Answer saved = owner.send("PATCH", canvas + "/parts", HttpTestClient.json(Map.of(
                    "dataVersion", 1, "parts", parts.subList(from, Math.min(parts.size(), from + 1000)))));
            assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        }
        return bytes;
    }

    /**
     * Returns the cells of one chunk: tiles from a small palette in patches, as painted maps hold them.
     *
     * @param layer  the layer
     * @param column the chunk's column
     * @param row    the chunk's row
     * @return the cells
     */
    @NotNull
    private static int[] tiles(final int layer, final int column, final int row) {
        final int[] cells = new int[GridChunk.CELLS];
        long state = 31L * layer + 17L * column + row + 1;
        for (int index = 0; index < cells.length; index++) {
            state = state * 6364136223846793005L + 1442695040888963407L;
            final int x = index % GridChunk.SIZE;
            final int y = index / GridChunk.SIZE;
            final boolean filled = layer == 0 || ((x / 4 + y / 4 + column + row) % 3 == 0);
            cells[index] = filled ? 1 + ((x / 4 + y / 3 + layer * 7) % 24) + ((state >>> 60) == 0 ? 40 : 0) : 0;
        }
        if (!GridChunk.hasCells(cells)) {
            cells[0] = 1;
        }
        return cells;
    }

    /**
     * Returns a layer's name.
     *
     * @param layer the layer's number
     * @return {@code ground} for the first layer, {@code l1} to {@code l14} for the others
     */
    @NotNull
    private static String layerName(final int layer) {
        return layer == 0 ? "ground" : "l" + layer;
    }

    /**
     * Returns the median of one column of timings, in milliseconds.
     *
     * @param timings the timings in nanoseconds
     * @param column  the column
     * @return the median
     */
    private static double median(@NotNull final long[][] timings, final int column) {
        return median(Arrays.stream(timings).mapToLong(row -> row[column]).toArray());
    }

    /**
     * Returns the largest of one column of timings, in milliseconds.
     *
     * @param timings the timings in nanoseconds
     * @param column  the column
     * @return the largest
     */
    private static double max(@NotNull final long[][] timings, final int column) {
        return max(Arrays.stream(timings).mapToLong(row -> row[column]).toArray());
    }

    /**
     * Returns the median of timings, in milliseconds.
     *
     * @param timings the timings in nanoseconds
     * @return the median
     */
    private static double median(@NotNull final long[] timings) {
        final long[] sorted = timings.clone();
        Arrays.sort(sorted);
        return sorted[sorted.length / 2] / 1e6;
    }

    /**
     * Returns the largest of timings, in milliseconds.
     *
     * @param timings the timings in nanoseconds
     * @return the largest
     */
    private static double max(@NotNull final long[] timings) {
        return Arrays.stream(timings).max().orElse(0) / 1e6;
    }
}
