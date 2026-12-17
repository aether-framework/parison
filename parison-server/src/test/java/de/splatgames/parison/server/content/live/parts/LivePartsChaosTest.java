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
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Lets two people paint one chunk of a grid over the live channel while a third saves the same chunk over REST from
 * what they last read, in random order and at the same moment, and checks after every step that no painted cell and
 * no saved chunk disappears.
 *
 * <p>A model holds the cells of the chunk. A painted cell the server acknowledged is in the chunk until someone who
 * read it paints or saves over it. A save over REST is accepted exactly when the chunk still has the revision the
 * saver read, so a save from before a painted cell is refused, names the chunk, and leaves it as it was.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class LivePartsChaosTest {

    /**
     * The directory with the fixture module, whose canvas has a grid.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Makes the names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The chunk everyone works on.
     */
    private static final String KEY = "tiles/ground/0,0";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner of the project, who paints.
     */
    private HttpTestClient olga;

    /**
     * An editor who paints.
     */
    private HttpTestClient lina;

    /**
     * An editor who saves the chunk over REST.
     */
    private HttpTestClient mira;

    /**
     * The id of the project under test.
     */
    private String projectId;

    /**
     * The id of the canvas under test.
     */
    private String canvas;

    /**
     * The path of the parts of the canvas under test.
     */
    private String parts;

    /**
     * The chunk as someone read it.
     */
    private static final class Chunk {

        /**
         * The chunk's revision, zero while it does not exist.
         */
        private final long revision;

        /**
         * The chunk's cells, row by row.
         */
        @NotNull
        private final int[] cells;

        /**
         * Creates a chunk.
         *
         * @param revision the chunk's revision
         * @param cells    its cells
         */
        Chunk(final long revision, @NotNull final int[] cells) {
            this.revision = revision;
            this.cells = cells.clone();
        }

        /**
         * Returns the chunk's revision.
         *
         * @return the revision, zero while the chunk does not exist
         */
        long revision() {
            return this.revision;
        }

        /**
         * Returns the chunk's cells.
         *
         * @return a copy of the cells, row by row
         */
        @NotNull
        int[] cells() {
            return this.cells.clone();
        }
    }

    /**
     * Points the server at the directory with the fixture module.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void setUp() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.olga = admin.createUser(this.port, "olga" + run);
        this.lina = admin.createUser(this.port, "lina" + run);
        this.mira = admin.createUser(this.port, "mira" + run);
        final String project = this.olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Live chaos " + run))).location();
        this.projectId = project.substring(project.lastIndexOf('/') + 1);
        assertThat(this.olga.send("PUT", project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        for (final String editor : List.of("lina" + run, "mira" + run)) {
            assertThat(this.olga.send("PUT", project + "/members/" + editor, HttpTestClient.json(Map.of("role",
                    "EDITOR"))).status()).isEqualTo(200);
        }
        final HttpTestClient.Answer created = this.olga.send("POST", project + "/documents", HttpTestClient.json(
                Map.of("module", ContributorFixture.ID, "type", "canvas", "name", "Village")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.canvas = created.location().substring(created.location().lastIndexOf('/') + 1);
        this.parts = created.location() + "/parts";
    }

    /**
     * Returns the seeds of {@link #sequentialInterleavings}: 1, 2, 3, 5, 8 in the long run, 1, 2 in the gate.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream sequentialInterleavingsSeeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("sequentialInterleavingsSeeds")
    @DisplayName("a save over REST from before a painted cell is refused, and every painted cell stays")
    void sequentialInterleavings(final long seed) throws Exception {
        final ChaosRun run = new ChaosRun("live cells against REST saves, one after the other", seed);
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket linas = LiveSocket.open(this.lina, this.port)) {
            olgas.subscribe(this.projectId, this.canvas, null, null);
            linas.subscribe(this.projectId, this.canvas, null, null);
            int[] model = new int[GridChunk.CELLS];
            Chunk view = this.read(run);

            for (int step = 0; step < 50; step++) {
                final Chunk before = this.read(run);
                final int roll = run.below(100);
                final int cell = run.below(4) * GridChunk.SIZE + run.below(4);
                final int value = 1 + run.next();
                if (roll < 35) {
                    final boolean first = run.chance(0.5);
                    final JsonNode answer = (first ? olgas : linas).op(this.canvas, "grid.set", paint(cell, value));
                    run.step((first ? "olga" : "lina") + " paints cell " + cell + " = " + value + " -> "
                            + answer.path("t").asString());
                    run.require(answer.path("t").asString().equals("ack"), () -> "the cell was refused: " + answer);
                    model = model.clone();
                    model[cell] = value;
                } else if (roll < 55) {
                    view = before;
                    run.step("mira reads revision " + view.revision());
                } else {
                    final int[] sent = view.cells().clone();
                    sent[cell] = value;
                    final HttpTestClient.Answer answer = this.save(run, sent, view.revision());
                    run.step("mira saves cell " + cell + " = " + value + " on revision " + view.revision() + " -> "
                            + answer.status());
                    final boolean current = view.revision() == before.revision();
                    run.require(answer.status() == (current ? 200 : 409), () -> "the chunk has revision "
                            + before.revision() + ", so the save must answer " + (current ? 200 : 409) + ": "
                            + answer.body());
                    if (current) {
                        model = sent;
                        view = new Chunk(answer.tree().get("parts").get(0).get("revision").longValue(), sent);
                    } else {
                        run.require(answer.tree().get("conflicts").toString().equals("[\"" + KEY + "\"]"),
                                () -> "the refusal names " + answer.tree().get("conflicts"));
                    }
                }
                final Chunk after = this.read(run);
                final int[] expected = model;
                run.require(Arrays.equals(expected, after.cells()), () -> "the chunk holds "
                        + shown(after.cells()) + " but must hold " + shown(expected));
                run.require(after.revision() >= before.revision(), () -> "the revision fell from "
                        + before.revision() + " to " + after.revision());
                run.require(Arrays.equals(before.cells(), after.cells()) == (after.revision()
                        == before.revision()), () -> "revision " + before.revision() + " stood for "
                        + shown(before.cells()) + " and revision " + after.revision() + " stands for "
                        + shown(after.cells()));
            }
        }
    }

    /**
     * Returns the seeds of {@link #concurrentBursts}: 4, 7, 11 in the long run, 4 in the gate.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream concurrentBurstsSeeds() {
        return ChaosRun.seeds(1, 4, 7, 11);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("concurrentBurstsSeeds")
    @DisplayName("cells painted while a save over REST arrives are never lost, whichever comes first")
    void concurrentBursts(final long seed) throws Exception {
        final ChaosRun run = new ChaosRun("live cells against REST saves, at the same moment", seed);
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket linas = LiveSocket.open(this.lina, this.port)) {
            olgas.subscribe(this.projectId, this.canvas, null, null);
            linas.subscribe(this.projectId, this.canvas, null, null);

            for (int round = 0; round < 12; round++) {
                final Chunk before = this.read(run);
                final int first = run.below(4);
                final int second = GridChunk.SIZE + run.below(4);
                final int third = 2 * GridChunk.SIZE + run.below(4);
                final int value = 1 + run.next();
                final int[] sent = before.cells().clone();
                sent[third] = value;
                final Callable<String> olgaPaints = () -> olgas.op(this.canvas, "grid.set", paint(first, value))
                        .path("t").asString();
                final Callable<String> linaPaints = () -> linas.op(this.canvas, "grid.set", paint(second, value))
                        .path("t").asString();
                final Callable<String> miraSaves = () -> {
                    final HttpTestClient.Answer answer = this.mira.send("PATCH", this.parts, body(sent,
                            before.revision()));
                    return answer.status() + " " + answer.body();
                };
                final List<String> answers = run.burst(List.of(olgaPaints, linaPaints, miraSaves));
                run.step("round " + round + ": olga paints cell " + first + ", lina paints cell " + second
                        + ", mira saves cell " + third + " on revision " + before.revision() + ", all = " + value
                        + " -> " + answers.get(0) + ", " + answers.get(1) + ", " + answers.get(2).substring(0, 3));
                run.require(answers.get(0).equals("ack") && answers.get(1).equals("ack"), () -> "a painted cell "
                        + "was refused");
                final boolean saved = answers.get(2).startsWith("200");
                run.require(saved || answers.get(2).startsWith("409"), () -> "the save answered "
                        + answers.get(2));
                final int[] expected = saved ? sent.clone() : before.cells().clone();
                expected[first] = value;
                expected[second] = value;
                final Chunk after = this.read(run);
                run.require(Arrays.equals(expected, after.cells()), () -> "the chunk holds " + shown(after.cells())
                        + " but must hold " + shown(expected) + (saved ? "; the save was accepted, so it came first "
                        + "and both cells were painted over it" : "; the save was refused, so only the two cells "
                        + "changed"));
            }
        }
    }

    /**
     * Returns the payload that paints one cell of the chunk.
     *
     * @param cell  the cell's index in the chunk
     * @param value the tile to paint
     * @return the payload
     */
    @NotNull
    private static String paint(final int cell, final int value) {
        return "{\"part\":\"tiles\",\"layer\":\"ground\",\"cells\":[" + cell % GridChunk.SIZE + ","
                + cell / GridChunk.SIZE + "," + value + "]}";
    }

    /**
     * Returns the body of a save of the chunk.
     *
     * @param cells the cells to store
     * @param base  the revision the save is based on
     * @return the body
     */
    @NotNull
    private static String body(@NotNull final int[] cells, final long base) {
        return HttpTestClient.json(Map.of("dataVersion", 1, "parts", List.of(Map.of("key", KEY, "content",
                Map.of("cells", GridChunk.of(cells).cells()), "baseRevision", base))));
    }

    /**
     * Saves the chunk over REST as the editor.
     *
     * @param run   the run
     * @param cells the cells to store
     * @param base  the revision the save is based on
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer save(@NotNull final ChaosRun run, @NotNull final int[] cells, final long base) {
        return run.send(this.mira, "PATCH", this.parts, body(cells, base), Map.of());
    }

    /**
     * Reads the chunk as the server holds it.
     *
     * @param run the run
     * @return the chunk; one that does not exist has revision zero and empty cells
     */
    @NotNull
    private Chunk read(@NotNull final ChaosRun run) {
        final HttpTestClient.Answer read = run.send(this.mira, "POST", this.parts + "/read", HttpTestClient.json(
                Map.of("keys", List.of(KEY), "head", false)), Map.of());
        run.require(read.status() == 200, () -> "the chunk reads as " + read.status() + ": " + read.body());
        final JsonNode stored = read.tree().get("parts");
        if (stored.isEmpty()) {
            return new Chunk(0, new int[GridChunk.CELLS]);
        }
        return new Chunk(stored.get(0).get("revision").longValue(), new GridChunk(stored.get(0).get("content")
                .get("cells").asString()).values());
    }

    /**
     * Describes the cells the tests touch, the first four of the first three rows.
     *
     * @param cells the cells of the chunk
     * @return the description
     */
    @NotNull
    private static String shown(@NotNull final int[] cells) {
        final StringBuilder text = new StringBuilder();
        for (int row = 0; row < 4; row++) {
            text.append(Arrays.toString(Arrays.copyOfRange(cells, row * GridChunk.SIZE, row * GridChunk.SIZE + 4)));
        }
        return text.toString();
    }
}
