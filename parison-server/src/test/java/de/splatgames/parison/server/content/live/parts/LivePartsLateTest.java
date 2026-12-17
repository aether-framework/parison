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
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.history.service.HistoryPruner;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.StringJoiner;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Sends painting that waited for a connection: the cells somebody else changed since its sender saw them stay and are
 * named to the sender, every other cell is painted, and painting that did not wait behaves as ever.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(LivePartsLateTest.Clocks.class)
final class LivePartsLateTest {

    /**
     * The log.
     */
    private static final Logger LOG = LoggerFactory.getLogger(LivePartsLateTest.class);

    /**
     * The directory with the jars of the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * How far the clock moves before every edit, as between two slices of a brush: the server tells two saves of a
     * document apart by their time, and a person's budget of edits fills up with it.
     */
    private static final Duration TICK = Duration.ofMillis(50);

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The clock of the server.
     */
    @Autowired
    private SettableClock clock;

    /**
     * Prunes the history.
     */
    @Autowired
    private HistoryPruner pruner;

    /**
     * The person whose painting arrives late.
     */
    private HttpTestClient ada;

    /**
     * The colleague.
     */
    private HttpTestClient bea;

    /**
     * The path of the project.
     */
    private String project;

    /**
     * The project's id.
     */
    private String projectId;

    /**
     * The document painted on.
     */
    private String canvas;

    /**
     * Registers the directory of the fixture modules.
     *
     * @param registry the registry
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void setUp() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = UUID.randomUUID().toString().substring(0, 8);
        this.ada = admin.createUser(this.port, "ada" + run);
        this.bea = admin.createUser(this.port, "bea" + run);
        this.project = this.ada.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Late " + run)))
                .location();
        this.projectId = this.project.substring(this.project.lastIndexOf('/') + 1);
        assertThat(this.ada.send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        assertThat(this.ada.send("PUT", this.project + "/members/bea" + run, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);
        final HttpTestClient.Answer created = this.ada.send("POST", this.project + "/documents", HttpTestClient.json(
                Map.of("module", ContributorFixture.ID, "type", "canvas", "name", "Late")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.canvas = created.location().substring(created.location().lastIndexOf('/') + 1);
    }

    @Test
    @DisplayName("late painting leaves the cells a colleague painted since, paints the others, and names the cells "
            + "left; a repeat is answered the same")
    void leavesNewerCells() throws Exception {
        try (LiveSocket adas = this.open(this.ada); LiveSocket beas = this.open(this.bea)) {
            this.paint(beas, "[0,0,3, 1,0,3, 2,0,3]");
            final long seen = this.version();
            this.paint(beas, "[1,0,9, 2,0,9]");
            adas.collect(message -> message.path("data").path("cells").toString().startsWith("[1,0,9"));

            final JsonNode ack = this.late(adas, "late-1", "grid.set", "\"cells\":[0,0,7, 1,0,7, 2,0,7, 3,0,7]", seen);
            assertThat(ack.path("data").path("covered").toString()).isEqualTo("[1,0,2]");
            assertThat(ack.path("data").path("was").toString()).isEqualTo("[0,0,3,1,0,9,2,0,9,3,0,0]");
            assertThat(this.row(0, 4)).containsExactly(7, 9, 9, 7);
            assertThat(beas.nextOp(this.canvas).path("data").path("cells").toString())
                    .as("the colleague hears of the painted cells only").isEqualTo("[0,0,7,3,0,7]");

            final JsonNode again = this.late(adas, "late-1", "grid.set", "\"cells\":[0,0,7, 1,0,7, 2,0,7, 3,0,7]",
                    seen);
            assertThat(again.path("repeated").asBoolean(false)).isTrue();
            assertThat(again.path("data")).isEqualTo(ack.path("data"));

            this.clock.advance(TICK);
            assertThat(adas.op(this.canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"seen\":"
                    + seen + ",\"cells\":[1,0,7]}").path("data").has("covered")).as("painted in time").isFalse();
            assertThat(this.row(0, 4)).containsExactly(7, 7, 9, 7);
        }
    }

    @Test
    @DisplayName("a colleague's erasing counts, also of what he painted himself since; the sender's own other tab "
            + "does not")
    void countsErasingAndNotOneself() throws Exception {
        try (LiveSocket adas = this.open(this.ada); LiveSocket tab = this.open(this.ada);
             LiveSocket beas = this.open(this.bea)) {
            this.paint(beas, "[0,0,3]");
            final long seen = this.version();
            this.paint(beas, "[0,0,0, 1,0,5]");
            this.paint(beas, "[1,0,0]");
            this.paint(tab, "[2,0,4]");

            final JsonNode ack = this.late(adas, "late-1", "grid.set", "\"cells\":[0,0,7, 1,0,7, 2,0,7]", seen);
            assertThat(ack.path("data").path("covered").toString()).isEqualTo("[0,0,2]");
            assertThat(this.row(0, 3)).containsExactly(0, 0, 7);
        }
    }

    @Test
    @DisplayName("a late fill and a late clear leave the cells changed since, and others are told which")
    void rectangles() throws Exception {
        try (LiveSocket adas = this.open(this.ada); LiveSocket beas = this.open(this.bea)) {
            final long seen = this.version();
            this.paint(beas, "[1,1,5, 2,1,5, 40,2,5]");
            final String area = "\"x\":0,\"y\":0,\"width\":64,\"height\":80";
            final JsonNode filled = this.late(adas, "late-1", "grid.fill", area + ",\"value\":7", seen);
            assertThat(filled.path("data").path("covered").toString()).isEqualTo("[1,1,2,40,2,1]");
            final JsonNode told = beas.nextOp(this.canvas);
            assertThat(told.path("data").path("except").toString()).isEqualTo("[1,1,2,40,2,1]");
            assertThat(this.row(1, 4)).containsExactly(7, 5, 5, 7);

            final JsonNode cleared = this.late(adas, "late-2", "grid.clear", area, seen);
            assertThat(cleared.path("data").path("covered").toString()).isEqualTo("[1,1,2,40,2,1]");
            assertThat(this.row(1, 4)).containsExactly(0, 5, 5, 0);
        }
    }

    @Test
    @DisplayName("late painting that names no version, or one the document has not reached, leaves everything others "
            + "painted")
    void withoutAVersion() throws Exception {
        try (LiveSocket adas = this.open(this.ada); LiveSocket beas = this.open(this.bea)) {
            this.paint(beas, "[0,0,3]");
            assertThat(this.late(adas, "late-1", "grid.set", "\"cells\":[0,0,7, 1,0,7]", null).path("data")
                    .path("covered").toString()).isEqualTo("[0,0,1]");
            assertThat(this.late(adas, "late-2", "grid.set", "\"cells\":[0,0,7, 1,0,8]", 1_000_000L).path("data")
                    .path("covered").toString()).isEqualTo("[0,0,1]");
            assertThat(this.row(0, 2)).containsExactly(3, 8);
        }
    }

    @Test
    @DisplayName("a colleague's cell stays also after the nightly pruning merged its state with a later one of the "
            + "sender")
    void afterPruning() throws Exception {
        final long first = this.version();
        try (LiveSocket adas = this.open(this.ada); LiveSocket beas = this.open(this.bea)) {
            this.clock.advance(Duration.ofMinutes(20));
            this.paint(beas, "[0,0,5]");
            this.paint(adas, "[5,0,1]");
        }
        this.clock.advance(Duration.ofDays(1).plusMinutes(30));
        this.pruner.prune();
        try (LiveSocket adas = this.open(this.ada)) {
            assertThat(this.late(adas, "late-1", "grid.set", "\"cells\":[0,0,7, 1,0,7]", first).path("data")
                    .path("covered").toString()).isEqualTo("[0,0,1]");
            assertThat(this.row(0, 2)).containsExactly(5, 7);
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @ValueSource(longs = {1, 2, 3, 4, 5, 6})
    @DisplayName("over random painting of two people, late painting leaves exactly the cells that hold what the "
            + "colleague last made of them since")
    void seeded(final long seed) throws Exception {
        final Random random = new Random(seed);
        final int width = 12;
        final int[] stored = new int[width];
        final List<long[]> changes = new ArrayList<>();
        try (LiveSocket adas = this.open(this.ada); LiveSocket beas = this.open(this.bea)) {
            final List<Long> versions = new ArrayList<>(List.of(this.version()));
            for (int step = 0; step < 60; step++) {
                final boolean byBea = random.nextBoolean();
                final boolean late = !byBea && random.nextInt(3) > 0;
                final long seen = versions.get(random.nextInt(versions.size()));
                final int from = random.nextInt(width - 1);
                final int length = 1 + random.nextInt(width - from);
                final int value = random.nextInt(4);
                final TreeSet<Integer> left = new TreeSet<>();
                for (int x = from; late && x < from + length; x++) {
                    final int column = x;
                    final List<long[]> since = changes.stream().filter(each -> each[0] > seen && each[1] == column)
                            .toList();
                    final List<long[]> theirs = since.stream().filter(each -> each[2] == 1).toList();
                    if (!theirs.isEmpty() && since.getLast()[3] == theirs.getLast()[3]) {
                        left.add(x);
                    }
                }
                final boolean fill = random.nextBoolean();
                final String shape = fill ? "\"x\":" + from + ",\"y\":0,\"width\":" + length
                        + ",\"height\":1,\"value\":" + value : "\"cells\":" + cells(from, length, value);
                final String kind = fill ? "grid.fill" : "grid.set";
                this.clock.advance(TICK);
                final JsonNode ack = late ? this.late(adas, "late-" + step, kind, shape, seen)
                        : (byBea ? beas : adas).op(this.canvas, kind, "{\"part\":\"tiles\",\"layer\":\"ground\","
                                + shape + "}");
                assertThat(ack.path("t").asString()).isEqualTo("ack");
                assertThat(covered(ack)).as("step %s", step).isEqualTo(left);
                final long version = this.version();
                for (int x = from; x < from + length; x++) {
                    if (!left.contains(x) && stored[x] != value) {
                        stored[x] = value;
                        changes.add(new long[] {version, x, byBea ? 1 : 0, value});
                    }
                }
                versions.add(version);
                assertThat(this.row(0, width)).as("step %s", step)
                        .isEqualTo(Arrays.stream(stored).boxed().toList());
            }
        }
    }

    @Test
    @DisplayName("a colleague's cell the sender painted over and gave back with an undo is the colleague's again")
    void afterAnUndo() throws Exception {
        try (LiveSocket adas = this.open(this.ada); LiveSocket tab = this.open(this.ada);
             LiveSocket beas = this.open(this.bea)) {
            final long seen = this.version();
            this.paint(beas, "[0,0,5, 1,0,5]");
            this.paint(tab, "[0,0,7, 1,0,7]");
            this.clock.advance(TICK);
            tab.op(this.canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"cells\":[0,0,5],"
                    + "\"expect\":[7]}");

            assertThat(this.late(adas, "late-1", "grid.set", "\"cells\":[0,0,9, 1,0,9]", seen).path("data")
                    .path("covered").toString()).isEqualTo("[0,0,1]");
            assertThat(this.row(0, 2)).containsExactly(5, 9);
        }
    }

    @Test
    @DisplayName("20,000 cells that arrive late over a colleague's thousand strokes are decided cell by cell")
    void manyCells() throws Exception {
        try (LiveSocket adas = this.open(this.ada)) {
            final long seen = this.version();
            for (int row = 0; row < 5; row++) {
                // The server closes a connection that sends more than its burst of 240 messages faster than it may, by
                // the real time; a machine with nothing else to do is that fast.
                try (LiveSocket beas = this.open(this.bea)) {
                    for (int x = 0; x < 200; x++) {
                        this.paint(beas, "[" + x + "," + row * 2 + "," + (row * 200 + x + 1) + "]");
                    }
                }
            }
            int left = 0;
            long slowest = 0;
            final long begin = System.nanoTime();
            for (int slice = 0; slice < 20; slice++) {
                final StringJoiner cells = new StringJoiner(",", "\"cells\":[", "]");
                for (int cell = 0; cell < 1000; cell++) {
                    cells.add(cell % 200 + "," + (slice * 5 + cell / 200) + ",7");
                }
                final long start = System.nanoTime();
                left += covered(this.late(adas, "late-" + slice, "grid.set", cells.toString(), seen)).size();
                slowest = Math.max(slowest, System.nanoTime() - start);
            }
            LOG.info("20,000 late cells over 1,000 strokes: {} ms in all, {} ms the slowest of 20 slices",
                    (System.nanoTime() - begin) / 1_000_000, slowest / 1_000_000);
            assertThat(left).isEqualTo(1000);
        }
    }

    /**
     * Opens a live connection that follows the canvas.
     *
     * @param user the person's client
     * @return the connection
     * @throws Exception if it does not open in time
     */
    @NotNull
    private LiveSocket open(@NotNull final HttpTestClient user) throws Exception {
        final LiveSocket socket = LiveSocket.open(user, this.port);
        socket.subscribe(this.projectId, this.canvas, null, null);
        return socket;
    }

    /**
     * Paints cells in time.
     *
     * @param socket the painter's connection
     * @param cells  the cells as a JSON list
     * @throws Exception if no answer arrives in time
     */
    private void paint(@NotNull final LiveSocket socket, @NotNull final String cells) throws Exception {
        this.clock.advance(TICK);
        assertThat(socket.op(this.canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"cells\":" + cells
                + "}").path("t").asString()).isEqualTo("ack");
    }

    /**
     * Sends painting that waited for a connection.
     *
     * @param socket the painter's connection
     * @param id     the operation's id
     * @param kind   the operation's kind
     * @param shape  the cells or the rectangle as JSON members
     * @param seen   the version it was painted on, or {@code null} to name none
     * @return the answer
     * @throws Exception if none arrives in time
     */
    @NotNull
    private JsonNode late(@NotNull final LiveSocket socket,
                          @NotNull final String id,
                          @NotNull final String kind,
                          @NotNull final String shape,
                          @Nullable final Long seen) throws Exception {
        this.clock.advance(TICK);
        socket.send("{\"t\":\"op\",\"late\":true,\"doc\":\"" + this.canvas + "\",\"id\":\"" + id + "\",\"kind\":\""
                + kind + "\",\"data\":{\"part\":\"tiles\",\"layer\":\"ground\","
                + (seen == null ? "" : "\"seen\":" + seen + ",") + shape + "}}");
        return socket.await(message -> message.path("id").asString().equals(id)
                && !message.path("t").asString().equals("op"));
    }

    /**
     * Lists cells of one value in the top row.
     *
     * @param from   the first column
     * @param length how many
     * @param value  the value
     * @return the cells as a JSON list
     */
    @NotNull
    private static String cells(final int from, final int length, final int value) {
        final StringJoiner cells = new StringJoiner(",", "[", "]");
        for (int x = from; x < from + length; x++) {
            cells.add(x + ",0," + value);
        }
        return cells.toString();
    }

    /**
     * Returns the cells an answer names as left.
     *
     * @param ack the answer
     * @return the cells, each as its column plus 100,000 times its row
     */
    @NotNull
    private static Set<Integer> covered(@NotNull final JsonNode ack) {
        final JsonNode runs = ack.path("data").path("covered");
        final TreeSet<Integer> cells = new TreeSet<>();
        for (int run = 0; run < runs.size(); run += 3) {
            for (int step = 0; step < runs.get(run + 2).intValue(); step++) {
                cells.add(runs.get(run).intValue() + step + 100_000 * runs.get(run + 1).intValue());
            }
        }
        return cells;
    }

    /**
     * Returns the document's version.
     *
     * @return the version
     */
    private long version() {
        return this.ada.send("GET", this.project + "/documents/" + this.canvas, null).tree().path("summary")
                .path("version").longValue();
    }

    /**
     * Returns the first cells of a row as stored.
     *
     * @param row   the row
     * @param count how many
     * @return their values
     */
    @NotNull
    private List<Integer> row(final int row, final int count) {
        final JsonNode part = this.ada.send("POST", this.project + "/documents/" + this.canvas + "/parts/read",
                HttpTestClient.json(Map.of("keys", List.of("tiles/ground/0,0"), "head", false))).tree().path("parts")
                .path(0);
        final int[] values = part.isMissingNode() ? new int[GridChunk.CELLS]
                : new GridChunk(part.path("content").path("cells").asString()).values();
        return Arrays.stream(values, row * GridChunk.SIZE, row * GridChunk.SIZE + count).boxed().toList();
    }

    /**
     * Runs the server on a {@link SettableClock}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {

        /**
         * Creates the configuration.
         */
        Clocks() {
        }

        /**
         * Returns the clock every component of the server uses.
         *
         * @return the clock
         */
        @NotNull
        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }
    }
}
