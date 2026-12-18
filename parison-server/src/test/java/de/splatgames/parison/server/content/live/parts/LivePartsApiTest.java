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
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks live operations on grids and object sets over a real server and real WebSockets, with the canvas of
 * {@code test.contributor}: two people painting the same and different cells, the notice to the person painted over,
 * undoing one's own stroke, fills and clears, objects across bucket lines, the stroke journal, and who is refused.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class LivePartsApiTest {

    /**
     * The directory with the jars of Translation and the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Numbers the runs, for unique names.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The id of a pin.
     */
    private static final String PIN = "019a0000-0000-7000-8000-0000000000a1";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner.
     */
    private HttpTestClient olga;

    /**
     * An editor.
     */
    private HttpTestClient mira;

    /**
     * An editor whom the secret folder does not name.
     */
    private HttpTestClient lina;

    /**
     * A viewer.
     */
    private HttpTestClient vic;

    /**
     * The owner's login name.
     */
    private String olgaName;

    /**
     * The project path.
     */
    private String project;

    /**
     * The project id.
     */
    private String projectId;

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
        final String run = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.olgaName = "olga" + run;
        this.olga = admin.createUser(this.port, this.olgaName);
        this.mira = admin.createUser(this.port, "mira" + run);
        this.lina = admin.createUser(this.port, "lina" + run);
        this.vic = admin.createUser(this.port, "vic" + run);
        this.project = this.olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Canvas " + run))).location();
        this.projectId = this.project.substring(this.project.lastIndexOf('/') + 1);
        assertThat(this.olga.send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        for (final String editor : List.of("mira" + run, "lina" + run)) {
            assertThat(this.olga.send("PUT", this.project + "/members/" + editor, HttpTestClient.json(Map.of("role",
                    "EDITOR"))).status()).isEqualTo(200);
        }
        assertThat(this.olga.send("PUT", this.project + "/members/vic" + run, HttpTestClient.json(Map.of("role",
                "VIEWER"))).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("two people paint different and the same cells: the later write wins per cell and both see it")
    void twoPainters() throws Exception {
        final String canvas = this.canvas(null, "Village");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port);
             LiveSocket vics = LiveSocket.open(this.vic, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            miras.subscribe(this.projectId, canvas, null, null);
            vics.subscribe(this.projectId, canvas, null, null);

            assertThat(olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"o1\","
                    + "\"cells\":[1,1,5, 2,1,5, 40,1,4294967295]}").path("t").asString()).isEqualTo("ack");
            final JsonNode seen = miras.nextOp(canvas);
            assertThat(seen.path("kind").asString()).isEqualTo("grid.set");
            assertThat(seen.path("data").path("cells").toString()).isEqualTo("[1,1,5,2,1,5,40,1,4294967295]");
            assertThat(seen.path("data").path("stroke").asString()).isEqualTo("o1");
            assertThat(seen.path("data").has("over")).isFalse();
            assertThat(seen.path("data").path("rev").longValue()).isPositive();

            assertThat(miras.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"m1\","
                    + "\"cells\":[2,1,7, 3,1,7]}").path("t").asString()).isEqualTo("ack");
            final List<JsonNode> toOlga = olgas.collect(message -> message.path("t").asString().equals("notice"));
            final JsonNode over = toOlga.stream().filter(message -> message.path("t").asString().equals("op"))
                    .findFirst().orElseThrow();
            assertThat(over.path("data").has("over")).as("the notice is no part of the operation").isFalse();
            assertThat(over.path("data").path("rev").longValue()).isGreaterThan(seen.path("data").path("rev")
                    .longValue());
            final JsonNode notice = toOlga.getLast();
            assertThat(notice.path("data").toString()).isEqualTo("{\"part\":\"tiles\",\"layer\":\"ground\","
                    + "\"stroke\":\"m1\",\"cells\":1,\"x\":2,\"y\":1,\"width\":1,\"height\":1}");
            assertThat(notice.path("by").path("username").asString()).startsWith("mira");

            final List<JsonNode> toVic = vics.collect(message -> message.path("t").asString().equals("op")
                    && message.path("data").path("stroke").asString().equals("m1"));
            assertThat(toVic.getLast().path("data").has("over")).isFalse();
            vics.send("{\"t\":\"sub\",\"project\":\"" + this.projectId + "\",\"doc\":\"" + canvas + "\"}");
            assertThat(vics.collect(message -> message.path("t").asString().equals("subscribed")))
                    .as("a third person hears of nobody's painted-over cells")
                    .noneMatch(message -> message.path("t").asString().equals("notice"));

            final JsonNode parts = this.read(canvas, List.of("tiles/ground/0,0", "tiles/ground/1,0"));
            final int[] near = cells(parts, "tiles/ground/0,0");
            assertThat(near[32 + 1]).isEqualTo(5);
            assertThat(near[32 + 2]).isEqualTo(7);
            assertThat(near[32 + 3]).isEqualTo(7);
            assertThat(Integer.toUnsignedLong(cells(parts, "tiles/ground/1,0")[32 + 8])).isEqualTo(4_294_967_295L);
        }
    }

    @Test
    @DisplayName("undoing a stroke writes back only the cells that still hold it; another person's cells stay")
    void undoPerPerson() throws Exception {
        final String canvas = this.canvas(null, "Undo");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            miras.subscribe(this.projectId, canvas, null, null);
            olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"cells\":[5,5,1, 6,5,1]}");
            miras.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"cells\":[6,5,2]}");
            final JsonNode painted = this.read(canvas, List.of("tiles/ground/0,0"));
            final int[] before = cells(painted, "tiles/ground/0,0");
            assertThat(before[5 * 32 + 5]).isEqualTo(1);
            assertThat(before[5 * 32 + 6]).isEqualTo(2);

            assertThat(olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"undo-1\","
                    + "\"cells\":[5,5,0]}").path("t").asString()).isEqualTo("ack");

            final JsonNode after = this.read(canvas, List.of("tiles/ground/0,0"));
            final int[] undone = cells(after, "tiles/ground/0,0");
            assertThat(undone[5 * 32 + 5]).isZero();
            assertThat(undone[5 * 32 + 6]).isEqualTo(2);
        }
    }

    @Test
    @DisplayName("a grid edit's acknowledgment names what each cell held before; a late stroke names its age")
    void acknowledgmentsNameTheCellsBefore() throws Exception {
        final String canvas = this.canvas(null, "Before");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            miras.subscribe(this.projectId, canvas, null, null);
            final JsonNode first = olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                    + "\"cells\":[5,5,1, 6,5,1]}");
            assertThat(first.path("data").path("was").toString()).isEqualTo("[5,5,0,6,5,0]");
            final JsonNode late = miras.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                    + "\"stroke\":\"m9\",\"age\":3600000,\"cells\":[6,5,4294967295, 7,5,0, 6,5,3]}");
            assertThat(late.path("t").asString()).isEqualTo("ack");
            assertThat(late.path("data").path("was").toString())
                    .as("every cell named, unchanged ones too, in order, a cell named twice with its value between")
                    .isEqualTo("[6,5,1,7,5,0,6,5,4294967295]");
            final List<JsonNode> toOlga = olgas.collect(message -> message.path("t").asString().equals("notice"));
            assertThat(toOlga.getLast().path("data").path("stroke").asString()).isEqualTo("m9");
            final JsonNode seen = toOlga.stream().filter(message -> message.path("t").asString().equals("op"))
                    .findFirst().orElseThrow();
            assertThat(seen.path("data").has("age")).as("the age is no part of the operation").isFalse();
            assertThat(seen.path("data").has("was")).as("nor what the cells held").isFalse();

            final JsonNode undo = olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                    + "\"stroke\":\"undo-o\",\"cells\":[5,5,0, 6,5,0],\"expect\":[1, 1]}");
            assertThat(undo.path("data").path("was").toString()).isEqualTo("[5,5,1,6,5,3]");
            assertThat(undo.path("data").path("kept").toString())
                    .as("the cell Mira painted since is left").isEqualTo("[6,5]");
            final JsonNode undone = miras.nextOp(canvas);
            assertThat(undone.path("data").path("cells").toString()).as("the others apply only what was written")
                    .isEqualTo("[5,5,0]");
            final int[] stored = cells(this.read(canvas, List.of("tiles/ground/0,0")), "tiles/ground/0,0");
            assertThat(stored[5 * 32 + 5]).isZero();
            assertThat(stored[5 * 32 + 6]).isEqualTo(3);
            assertThat(miras.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                    + "\"cells\":[1,1,1],\"expect\":[1, 2]}").path("reason").asString())
                    .as("one expected value per cell").isEqualTo("invalid");
        }
    }

    @Test
    @DisplayName("an undo that names its stroke leaves a cell painted since with the very same value")
    void undoTakesBackItsOwnStroke() throws Exception {
        final String canvas = this.canvas(null, "Marks");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            miras.subscribe(this.projectId, canvas, null, null);
            olgas.op(canvas, "grid.set", grid("o1", "[1,1,5, 2,1,5, 3,1,5]", ""));
            miras.op(canvas, "grid.set", grid("m1", "[2,1,5]", ""));

            final JsonNode undo = olgas.op(canvas, "grid.set", grid("undo-1",
                    "[1,1,0, 2,1,0, 3,1,0, 4,1,0, 5,1,0]", ",\"undoes\":\"o1\",\"expect\":[5,5,-6,-1,0]"));
            assertThat(undo.path("data").path("kept").toString())
                    .as("Mira's equal tile, and a cell nobody knows of only where the undo asks to be sure")
                    .isEqualTo("[2,1,4,1]");
            assertThat(this.row(canvas)).startsWith(0, 0, 5, 0, 0);

            final JsonNode redo = olgas.op(canvas, "grid.set", grid("redo-1", "[1,1,5, 3,1,5]",
                    ",\"undoes\":\"undo-1\",\"redo\":true,\"expect\":[-1,-1]"));
            assertThat(redo.path("data").has("kept")).as("the undo's own cells are painted again").isFalse();
            final JsonNode painted = olgas.op(canvas, "grid.set", grid("o2", "[1,1,7, 2,1,7, 6,1,7]",
                    ",\"own\":[\"redo-1\"]"));
            assertThat(painted.path("data").path("own").toString())
                    .as("what the redo painted, not Mira's, and the cell of nobody").isEqualTo("[1,1,1,6,1,0]");
            final JsonNode again = olgas.op(canvas, "grid.set", grid("o2", "[1,1,7, 2,1,7, 6,1,7]",
                    ",\"own\":[\"o2\",\"redo-1\",\"o2\"]"));
            assertThat(again.path("data").path("own").toString()).as("sent again, the last place it is named at")
                    .isEqualTo("[1,1,3,2,1,3,6,1,3]");
            final JsonNode late = olgas.op(canvas, "grid.set", grid("undo-2", "[1,1,0, 3,1,0]",
                    ",\"undoes\":\"redo-1\",\"expect\":[-6,-6]"));
            assertThat(late.path("data").path("kept").toString()).isEqualTo("[1,1]");
            assertThat(this.row(canvas)).startsWith(0, 7, 7, 0);

            final JsonNode older = miras.op(canvas, "grid.set", grid("undo-3", "[2,1,0]", ",\"expect\":[7]"));
            assertThat(older.path("data").has("kept")).as("without a stroke the value alone decides").isFalse();
            for (final String malformed : List.of(",\"expect\":[-8]", ",\"own\":\"o1\"", ",\"own\":[\"a b\"]",
                    ",\"undoes\":\"a b\",\"expect\":[7]")) {
                assertThat(reason(olgas.op(canvas, "grid.set", grid("x1", "[1,1,0]", malformed))))
                        .as(malformed).isEqualTo("invalid");
            }
        }
    }

    @Test
    @DisplayName("the undo of an upper stroke gives a colleague's equal tile back to her, and the one below leaves it")
    void undoGivesBackToThePainterBeneath() throws Exception {
        final String canvas = this.canvas(null, "Beneath");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            miras.subscribe(this.projectId, canvas, null, null);
            olgas.op(canvas, "grid.set", grid("o1", "[1,1,5, 2,1,5]", ""));
            miras.op(canvas, "grid.set", grid("m1", "[1,1,5]", ""));
            olgas.op(canvas, "grid.set", grid("o2", "[1,1,7, 2,1,7]", ""));
            olgas.op(canvas, "grid.set", grid("u2", "[1,1,5, 2,1,5]", ",\"undoes\":\"o2\",\"expect\":[7,7]"));
            final JsonNode undo = olgas.op(canvas, "grid.set", grid("u1", "[1,1,0, 2,1,0]",
                    ",\"undoes\":\"o1\",\"expect\":[5,-6]"));
            assertThat(undo.path("data").path("kept").toString())
                    .as("Mira's tile; the other is known to be Olga's own again").isEqualTo("[1,1]");
            assertThat(this.row(canvas)).startsWith(0, 5, 0);

            olgas.op(canvas, "grid.set", grid("o4", "[4,1,5]", ""));
            olgas.op(canvas, "grid.set", grid("o5", "[4,1,5]", ""));
            olgas.op(canvas, "grid.set", grid("o6", "[4,1,5]", ",\"own\":[\"o5\"]"));
            olgas.op(canvas, "grid.set", grid("u6", "[4,1,5]", ",\"undoes\":\"o6\",\"expect\":[5]"));
            assertThat(olgas.op(canvas, "grid.set", grid("u4", "[4,1,0]", ",\"undoes\":\"o4\",\"expect\":[-6]"))
                    .path("data").has("kept")).as("a stroke taken back before does not lie beneath").isFalse();
        }
    }

    @Test
    @DisplayName("a cell an undo put back is told apart from one nobody knows, in every message that names writers")
    void tellsWhatAnUndoPutBack() throws Exception {
        final String canvas = this.canvas(null, "Put back");
        final String told = "[1,1,-1,2,1,1,3,1,0]";
        final String stroke = grid("o2", "[1,1,5, 2,1,6, 3,1,5, 4,1,5]", ",\"own\":[\"o1\"]");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            final JsonNode start = olgas.subscribe(this.projectId, canvas, null, null);
            miras.subscribe(this.projectId, canvas, null, null);
            miras.op(canvas, "grid.set", grid("m1", "[1,1,5]", ""));
            miras.op(canvas, "grid.set", grid("m2", "[1,1,7, 4,1,7]", ""));
            olgas.op(canvas, "grid.set", grid("o1", "[2,1,5]", ""));
            assertThat(miras.op(canvas, "grid.set", grid("u1", "[1,1,5]", ",\"undoes\":\"m2\",\"expect\":[7]"))
                    .path("data").has("kept")).as("Mira takes her own back").isFalse();

            olgas.send("{\"t\":\"op\",\"doc\":\"" + canvas + "\",\"id\":\"put-back\",\"kind\":\"grid.set\",\"data\":"
                    + stroke + "}");
            final JsonNode ack = olgas.await(message -> message.path("id").asString().equals("put-back"));
            assertThat(ack.path("data").path("own").toString())
                    .as("put back, Olga's own, nobody known, and nothing for Mira's").isEqualTo(told);

            olgas.send("{\"t\":\"op\",\"doc\":\"" + canvas + "\",\"id\":\"put-back\",\"kind\":\"grid.set\",\"data\":"
                    + stroke + "}");
            assertThat(olgas.await(message -> message.path("id").asString().equals("put-back")).path("data")
                    .path("own").toString()).as("the repeated answer").isEqualTo(told);
            try (LiveSocket later = LiveSocket.open(this.olga, this.port)) {
                later.subscribe(this.projectId, canvas, 0L, start.path("epoch").asString());
                assertThat(later.await(message -> message.path("echo").has("own")
                        && message.path("echo").path("own").size() == 9).path("echo").path("own").toString())
                        .as("the catch-up").isEqualTo(told);
            }
        }
    }

    @Test
    @DisplayName("a mark opens nothing: who may only read is refused with it as without")
    void marksGrantNothing() throws Exception {
        final String canvas = this.canvas(null, "Rights");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket vics = LiveSocket.open(this.vic, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            vics.subscribe(this.projectId, canvas, null, null);
            olgas.op(canvas, "grid.set", grid("o1", "[1,1,5]", ""));
            assertThat(reason(vics.op(canvas, "grid.set", grid("undo-v", "[1,1,0]",
                    ",\"undoes\":\"o1\",\"expect\":[-6]")))).isEqualTo("read-only");
            assertThat(reason(vics.op(canvas, "grid.set", grid("v1", "[1,1,9]", ",\"own\":[\"o1\"]"))))
                    .isEqualTo("read-only");
            assertThat(this.row(canvas)).startsWith(0, 5, 0);
        }
    }

    @Test
    @DisplayName("an undo racing another person's repaint of the same value never takes the repaint back")
    void undoRacesAnEqualRepaint() throws Exception {
        final String canvas = this.canvas(null, "Race");
        int first = 0;
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port);
             ExecutorService threads = Executors.newFixedThreadPool(2)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            miras.subscribe(this.projectId, canvas, null, null);
            for (int round = 0; round < 60 || ((first == 0 || first == round) && round < 600); round++) {
                final String at = round + ",1,";
                assertThat(olgas.op(canvas, "grid.set", grid("o" + round, "[" + at + "5]", "")).path("t").asString())
                        .isEqualTo("ack");
                final CyclicBarrier start = new CyclicBarrier(2);
                final String undoes = ",\"undoes\":\"o" + round + "\",\"expect\":[5]";
                final Future<JsonNode> undo = this.together(threads, start, olgas, canvas,
                        grid("undo-" + round, "[" + at + "0]", undoes));
                final Future<JsonNode> paint = this.together(threads, start, miras, canvas,
                        grid("m" + round, "[" + at + "5]", ""));
                final JsonNode undone = undo.get(Patience.seconds(20), TimeUnit.SECONDS);
                final JsonNode painted = paint.get(Patience.seconds(20), TimeUnit.SECONDS);
                assertThat(undone.path("t").asString()).isEqualTo("ack");
                assertThat(painted.path("t").asString()).isEqualTo("ack");
                final boolean undoFirst = undone.path("seq").longValue() < painted.path("seq").longValue();
                first += undoFirst ? 1 : 0;
                assertThat(undone.path("data").has("kept")).as("round %d: left exactly when Mira was first", round)
                        .isEqualTo(!undoFirst);
                assertThat(cells(this.read(canvas, List.of("tiles/ground/" + round / 32 + ",0")), "tiles/ground/"
                        + round / 32 + ",0")[32 + round % 32]).as("round %d: Mira's tile stands", round).isEqualTo(5);
            }
        }
        assertThat(first).as("both orders came up").isPositive();
    }

    /**
     * Sends an operation on a thread once the other one is ready as well.
     *
     * @param threads the threads
     * @param start   what both wait for
     * @param socket  the sender
     * @param canvas  the document
     * @param data    the payload of a {@code grid.set}
     * @return the answer to come
     */
    @NotNull
    private Future<JsonNode> together(@NotNull final ExecutorService threads,
                                      @NotNull final CyclicBarrier start,
                                      @NotNull final LiveSocket socket,
                                      @NotNull final String canvas,
                                      @NotNull final String data) {
        return threads.submit(() -> {
            start.await(Patience.seconds(10), TimeUnit.SECONDS);
            return socket.op(canvas, "grid.set", data);
        });
    }

    /**
     * Returns the first cells of the ground's second row as stored.
     *
     * @param canvas the document
     * @return the 32 values of the row in the first chunk
     */
    @NotNull
    private int[] row(@NotNull final String canvas) {
        final String key = "tiles/ground/0,0";
        return Arrays.copyOfRange(cells(this.read(canvas, List.of(key)), key), 32, 64);
    }

    /**
     * Returns the payload of a {@code grid.set} on the ground.
     *
     * @param stroke the stroke id
     * @param cells  the cells as JSON
     * @param more   further properties, each after a comma
     * @return the payload as JSON
     */
    @NotNull
    private static String grid(@NotNull final String stroke, @NotNull final String cells, @NotNull final String more) {
        return "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"" + stroke + "\",\"cells\":"
                + cells + more + "}";
    }

    @Test
    @DisplayName("a fill and a clear write rectangles, an emptied chunk disappears, and bad edits are refused")
    void fillsAndRefusals() throws Exception {
        final String canvas = this.canvas(null, "Fill");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            assertThat(olgas.op(canvas, "grid.fill", "{\"part\":\"tiles\",\"layer\":\"roof\",\"x\":30,\"y\":0,"
                    + "\"width\":4,\"height\":2,\"value\":3}").path("t").asString()).isEqualTo("ack");
            final JsonNode filled = this.read(canvas, List.of("tiles/roof/0,0", "tiles/roof/1,0"));
            assertThat(cells(filled, "tiles/roof/0,0")[32 + 31]).isEqualTo(3);
            assertThat(cells(filled, "tiles/roof/1,0")[32 + 1]).isEqualTo(3);

            assertThat(olgas.op(canvas, "grid.clear", "{\"part\":\"tiles\",\"layer\":\"roof\",\"x\":32,\"y\":0,"
                    + "\"width\":2,\"height\":2}").path("t").asString()).isEqualTo("ack");
            final JsonNode cleared = this.read(canvas, List.of("tiles/roof/0,0", "tiles/roof/1,0"));
            assertThat(cleared.path("absent").toString()).isEqualTo("[\"tiles/roof/1,0\"]");

            assertThat(reason(olgas.op(canvas, "grid.fill", "{\"part\":\"tiles\",\"layer\":\"ground\",\"x\":719,"
                    + "\"y\":0,\"width\":2,\"height\":1,\"value\":1}"))).isEqualTo("out-of-bounds");
            assertThat(reason(olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"cellar\","
                    + "\"cells\":[0,0,1]}"))).isEqualTo("unknown-layer");
            assertThat(reason(olgas.op(canvas, "grid.set", "{\"part\":\"pins\",\"layer\":\"ground\","
                    + "\"cells\":[0,0,1]}"))).isEqualTo("unknown-part");
            assertThat(reason(olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                    + "\"cells\":[0,0,4294967296]}"))).isEqualTo("invalid");
            assertThat(reason(olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                    + "\"cells\":[0,0]}"))).isEqualTo("invalid");
            assertThat(reason(olgas.op(canvas, "grid.fill", "{\"part\":\"tiles\",\"layer\":\"ground\",\"x\":0,"
                    + "\"y\":0,\"width\":513,\"height\":1,\"value\":1}"))).isEqualTo("invalid");
            assertThat(reason(olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                    + "\"stroke\":\"no spaces\",\"cells\":[0,0,1]}"))).isEqualTo("invalid");
        }
    }

    @Test
    @DisplayName("objects are created, moved across a bucket line as one change, updated and deleted")
    void objects() throws Exception {
        final String canvas = this.canvas(null, "Pins");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            miras.subscribe(this.projectId, canvas, null, null);

            assertThat(olgas.op(canvas, "objects.create", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\""
                    + PIN + "\",\"object\":{\"name\":\"Well\",\"x\":100,\"y\":100}}").path("t").asString())
                    .isEqualTo("ack");
            assertThat(miras.nextOp(canvas).path("data").path("object").toString())
                    .isEqualTo("{\"name\":\"Well\",\"x\":100.0,\"y\":100.0}");
            assertThat(this.read(canvas, List.of("pins/markers/0,0")).path("parts").get(0).path("content")
                    .toString()).isEqualTo("{\"" + PIN + "\":{\"name\":\"Well\",\"x\":100.0,\"y\":100.0}}");
            assertThat(this.found(canvas, "well").toString()).as("a live create is in the name index")
                    .contains("\"x\":100.0");

            final JsonNode created = miras.op(canvas, "objects.create", "{\"part\":\"pins\",\"layer\":\"markers\","
                    + "\"id\":\"" + PIN + "\",\"object\":{\"name\":\"Twin\",\"x\":100,\"y\":100}}");
            assertThat(reason(created)).isEqualTo("exists");

            final long before = this.version(canvas);
            assertThat(miras.op(canvas, "objects.move", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + PIN
                    + "\",\"x\":600,\"y\":100}").path("t").asString()).isEqualTo("ack");
            assertThat(this.version(canvas)).as("a move across a bucket line is one change").isEqualTo(before + 1);
            final JsonNode moved = this.read(canvas, List.of("pins/markers/0,0", "pins/markers/1,0"));
            assertThat(moved.path("absent").toString()).isEqualTo("[\"pins/markers/0,0\"]");
            assertThat(moved.path("parts").get(0).path("content").path(PIN).path("x").doubleValue()).isEqualTo(600.0);

            assertThat(olgas.op(canvas, "objects.update", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + PIN
                    + "\",\"changes\":{\"name\":\"Old well\"}}").path("t").asString()).isEqualTo("ack");
            assertThat(reason(olgas.op(canvas, "objects.update", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\""
                    + PIN + "\",\"changes\":{\"name\":\"" + "x".repeat(33) + "\"}}"))).isEqualTo("name-too-long");
            assertThat(reason(olgas.op(canvas, "objects.update", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\""
                    + PIN + "\",\"changes\":{\"x\":\"far\"}}"))).isEqualTo("invalid");
            assertThat(this.read(canvas, List.of("pins/markers/1,0")).path("parts").get(0).path("content").path(PIN)
                    .path("name").asString()).isEqualTo("Old well");
            assertThat(this.found(canvas, "old well").toString()).as("a live move and update follow in the index")
                    .contains("\"name\":\"Old well\"").contains("\"x\":600.0");

            assertThat(olgas.op(canvas, "objects.delete", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + PIN
                    + "\"}").path("t").asString()).isEqualTo("ack");
            assertThat(reason(olgas.op(canvas, "objects.delete", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\""
                    + PIN + "\"}"))).isEqualTo("gone");
            assertThat(this.read(canvas, List.of("pins/markers/1,0")).path("absent").size()).isEqualTo(1);
            assertThat(this.found(canvas, "well").size()).as("a live delete leaves the index").isZero();
        }
    }

    /**
     * An edit that names what its author saw is refused when someone else changed it meanwhile.
     *
     * @throws Exception on failure
     */
    @Test
    @DisplayName("an edit or a deletion with a base is refused as a conflict when the object changed since")
    void editsWithABaseAreRefusedOverAnotherPersonsChange() throws Exception {
        final String canvas = this.canvas(null, "Bases");
        final String head = "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + PIN + "\"";
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            miras.subscribe(this.projectId, canvas, null, null);
            assertThat(olgas.op(canvas, "objects.create", head + ",\"object\":{\"name\":\"Well\",\"x\":100,\"y\":100}}")
                    .path("t").asString()).isEqualTo("ack");

            assertThat(olgas.op(canvas, "objects.update", head + ",\"changes\":{\"name\":\"Olga's\"},"
                    + "\"base\":{\"name\":\"Well\"}}").path("t").asString()).isEqualTo("ack");
            assertThat(reason(miras.op(canvas, "objects.update", head + ",\"changes\":{\"name\":\"Mira's\"},"
                    + "\"base\":{\"name\":\"Well\"}}"))).as("Mira never saw Olga's name").isEqualTo("conflict");
            assertThat(this.stored(canvas).path("name").asString()).isEqualTo("Olga's");
            assertThat(miras.op(canvas, "objects.update", head + ",\"changes\":{\"name\":\"Olga's\"},"
                    + "\"base\":{\"name\":\"Well\"}}").path("t").asString()).as("the same value is no conflict")
                    .isEqualTo("ack");
            assertThat(miras.op(canvas, "objects.update", head + ",\"changes\":{\"type\":\"well\"},"
                    + "\"base\":{\"type\":null}}").path("t").asString()).as("another field, never set before")
                    .isEqualTo("ack");
            assertThat(miras.op(canvas, "objects.update", head + ",\"changes\":{\"name\":\"Mira's\"},"
                    + "\"base\":{\"name\":\"Olga's\"}}").path("t").asString()).as("decided over the value seen")
                    .isEqualTo("ack");

            assertThat(olgas.op(canvas, "objects.move", head + ",\"x\":120,\"y\":100,\"base\":{\"x\":100,\"y\":100}}")
                    .path("t").asString()).as("100 matches the stored 100.0").isEqualTo("ack");
            assertThat(reason(miras.op(canvas, "objects.move", head + ",\"x\":140,\"y\":100,"
                    + "\"base\":{\"x\":100,\"y\":100}}"))).isEqualTo("conflict");

            final ObjectNode seen = (ObjectNode) this.stored(canvas).deepCopy();
            assertThat(seen.path("name").asString()).isEqualTo("Mira's");
            final ObjectNode stale = seen.deepCopy().put("name", "Olga's");
            assertThat(reason(olgas.op(canvas, "objects.delete", head + ",\"base\":" + stale + "}")))
                    .as("Olga never saw Mira's name").isEqualTo("conflict");
            assertThat(this.stored(canvas).path("name").asString()).isEqualTo("Mira's");
            assertThat(reason(olgas.op(canvas, "objects.update", head + ",\"changes\":{\"name\":\"x\"},\"base\":[]}")))
                    .isEqualTo("invalid");
            final ObjectNode asSent = seen.deepCopy().put("x", 120).put("y", 100);
            assertThat(olgas.op(canvas, "objects.delete", head + ",\"base\":" + asSent + "}").path("t").asString())
                    .as("the object as seen, its numbers written as a browser writes them: " + seen).isEqualTo("ack");
            assertThat(this.read(canvas, List.of("pins/markers/0,0")).path("absent").size()).isEqualTo(1);
        }
    }

    /**
     * Reads the test's pin as stored.
     *
     * @param canvas the canvas
     * @return the pin
     * @throws Exception on failure
     */
    @NotNull
    private JsonNode stored(@NotNull final String canvas) throws Exception {
        return this.read(canvas, List.of("pins/markers/0,0")).path("parts").get(0).path("content").path(PIN);
    }

    @Test
    @DisplayName("the slices of one stroke are one journal entry with their cells counted")
    void strokeJournal() throws Exception {
        final String canvas = this.canvas(null, "Journal");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"brush-1\","
                    + "\"cells\":[10,10,1, 11,10,1]}");
            olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"brush-1\","
                    + "\"cells\":[12,10,1, 13,12,1, 13,12,1]}");
            olgas.op(canvas, "grid.fill", "{\"part\":\"tiles\",\"layer\":\"roof\",\"stroke\":\"fill-1\",\"x\":0,"
                    + "\"y\":0,\"width\":3,\"height\":3,\"value\":9}");

            final JsonNode strokes = this.olga.send("GET", this.project + "/documents/" + canvas
                    + "/history/strokes", null).tree();

            assertThat(strokes.size()).isEqualTo(2);
            assertThat(strokes.get(0).path("stroke").asString()).isEqualTo("fill-1");
            assertThat(strokes.get(0).path("kind").asString()).isEqualTo("fill");
            assertThat(strokes.get(0).path("count").intValue()).isEqualTo(9);
            final JsonNode brush = strokes.get(1);
            assertThat(brush.path("kind").asString()).isEqualTo("paint");
            assertThat(brush.path("target").asString()).isEqualTo("tiles/ground");
            assertThat(brush.path("count").intValue()).as("a cell set twice to the same value changes once")
                    .isEqualTo(4);
            assertThat(brush.path("box").toString()).isEqualTo("{\"x\":10,\"y\":10,\"width\":4,\"height\":3}");
            assertThat(brush.path("user").path("username").asString()).startsWith("olga");
            assertThat(this.olga.send("GET", this.project + "/documents/" + canvas + "/history/strokes?limit=1&before="
                    + strokes.get(0).path("id").asString(), null).tree().get(0).path("stroke").asString())
                    .isEqualTo("brush-1");
        }
    }

    @Test
    @DisplayName("a stroke's cells are read by its own revisions, before its first slice and after its last")
    void strokeCells() throws Exception {
        final String canvas = this.canvas(null, "Cells");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket linas = LiveSocket.open(this.lina, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            linas.subscribe(this.projectId, canvas, null, null);
            olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"before-1\","
                    + "\"cells\":[10,10,3]}");
            olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"brush-2\","
                    + "\"cells\":[10,10,1, 11,10,1]}");
            linas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"between-4\","
                    + "\"cells\":[20,20,9, 15,10,8]}");
            olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"brush-2\","
                    + "\"cells\":[40,10,1]}");
            linas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"later-3\","
                    + "\"cells\":[11,10,5, 12,10,7]}");

            final JsonNode strokes = this.olga.send("GET", this.project + "/documents/" + canvas
                    + "/history/strokes", null).tree();
            String brush = null;
            for (final JsonNode stroke : strokes) {
                if ("brush-2".equals(stroke.path("stroke").asString())) {
                    brush = stroke.path("id").asString();
                }
            }
            assertThat(brush).isNotNull();
            final HttpTestClient.Answer cells = this.olga.send("GET", this.project + "/documents/" + canvas
                    + "/history/strokes/" + brush + "/cells", null);
            assertThat(cells.status()).as(cells.body()).isEqualTo(200);
            assertThat(cells.tree().path("target").asString()).isEqualTo("tiles/ground");
            assertThat(cells.tree().path("cells").toString()).as("the earlier stroke's value is the before, the "
                    + "later edit is not in it, nor Lina's cells between its slices, in its chunk and its box; "
                    + "both chunks are read").isEqualTo("[10,10,3,1,11,10,0,1,40,10,0,1]");
            int refused = 0;
            for (int request = 0; request < 40; request++) {
                if (this.vic.send("GET", this.project + "/documents/" + canvas + "/history/strokes/" + brush
                        + "/cells", null).status() == 429) {
                    refused++;
                }
            }
            assertThat(refused).as("reading a stroke's cells is bounded per person").isPositive();
            assertThat(this.olga.send("GET", this.project + "/documents/" + canvas + "/history/strokes/" + brush
                    + "/cells", null).status()).as("another person's budget is their own").isEqualTo(200);
        }
    }

    @Test
    @DisplayName("a document in a hidden folder is refused, and a viewer's operations are refused as read only")
    void refusals() throws Exception {
        final HttpTestClient.Answer folder = this.olga.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", "Secret")));
        final String folderId = folder.tree().get("id").stringValue();
        final String access = this.project + "/folders/" + folderId + "/access";
        final long version = this.olga.send("GET", access, null).tree().get("folder").get("version").longValue();
        assertThat(this.olga.send("PUT", access, HttpTestClient.json(Map.of("view", Map.of("restricted", true,
                "people", List.of(this.olgaName)), "version", version))).status()).isEqualTo(200);
        final String hidden = this.canvas(folderId, "Hidden");
        final String open = this.canvas(null, "Open");

        try (LiveSocket linas = LiveSocket.open(this.lina, this.port);
             LiveSocket vics = LiveSocket.open(this.vic, this.port)) {
            final JsonNode refused = linas.subscribe(this.projectId, hidden, null, null);
            assertThat(refused.path("t").asString()).isEqualTo("refused");
            assertThat(refused.path("reason").asString()).isEqualTo("not-found");
            assertThat(reason(linas.op(hidden, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                    + "\"cells\":[0,0,1]}"))).isEqualTo("not-subscribed");

            assertThat(vics.subscribe(this.projectId, open, null, null).path("t").asString()).isEqualTo("subscribed");
            assertThat(reason(vics.op(open, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                    + "\"cells\":[0,0,1]}"))).isEqualTo("read-only");
            assertThat(this.read(open, List.of("tiles/ground/0,0")).path("absent").size()).isEqualTo(1);
            assertThat(this.lina.send("GET", this.project + "/documents/" + hidden + "/history/strokes", null)
                    .status()).as("the strokes of a hidden document read like a missing one").isEqualTo(404);
        }
    }

    @Test
    @DisplayName("a save of parts over REST, a restore and a deletion tell live subscribers to read again")
    void changesOutsideTheChannelResync() throws Exception {
        final String canvas = this.canvas(null, "Rest");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            final long seq = olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                    + "\"cells\":[5,5,9]}").path("seq").longValue();
            final String epoch = olgas.subscribe(this.projectId, canvas, null, null).path("epoch").asString();
            final JsonNode stored = this.read(canvas, List.of("tiles/ground/0,0")).path("parts").get(0);
            final int[] values = new GridChunk(stored.path("content").path("cells").asString()).values();
            values[5 * 32 + 5] = 7;
            final HttpTestClient.Answer saved = this.mira.send("PATCH", this.project + "/documents/" + canvas
                    + "/parts", HttpTestClient.json(Map.of("dataVersion", 1, "parts", List.of(Map.of("key",
                    "tiles/ground/0,0", "content", Map.of("cells", GridChunk.of(values).cells()), "baseRevision",
                    stored.path("revision").longValue())))));
            assertThat(saved.status()).as(saved.body()).isEqualTo(200);

            final JsonNode resync = olgas.await(message -> message.path("t").asString().equals("resync"));
            assertThat(resync.path("doc").asString()).isEqualTo(canvas);
            assertThat(resync.path("keys").toString()).isEqualTo("[\"tiles/ground/0,0\",\"@head\"]");

            try (LiveSocket late = LiveSocket.open(this.olga, this.port)) {
                late.send("{\"t\":\"sub\",\"project\":\"" + this.projectId + "\",\"doc\":\"" + canvas
                        + "\",\"since\":" + seq + ",\"epoch\":\"" + epoch + "\"}");
                assertThat(late.collect(message -> message.path("t").asString().equals("resync")))
                        .as("a client catching up hears the resync too")
                        .anySatisfy(message -> assertThat(message.path("t").asString()).isEqualTo("subscribed"));
            }

            final long read = this.olga.send("GET", this.project + "/documents/" + canvas + "?open=false", null)
                    .tree().get("summary").get("version").longValue();
            assertThat(this.olga.send("DELETE", this.project + "/documents/" + canvas + "?version=" + read, null)
                    .status()).isEqualTo(200);
            final JsonNode gone = olgas.await(message -> message.path("t").asString().equals("resync"));
            assertThat(gone.has("keys")).as("after a deletion anything may have changed").isFalse();
        }
    }

    @Test
    @DisplayName("a whole save tells the people who have the document open to read it again")
    void wholeSavesResync() throws Exception {
        final HttpTestClient.Answer created = this.olga.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", ContributorFixture.ID, "type", "roster", "name", "Cast")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String roster = created.location().substring(created.location().lastIndexOf('/') + 1);
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port)) {
            assertThat(olgas.subscribe(this.projectId, roster, null, null).path("t").asString())
                    .isEqualTo("subscribed");
            final HttpTestClient.Answer saved = this.mira.send("PUT", this.project + "/documents/" + roster
                    + "/content", "{\"content\":{\"members\":[{\"name\":\"Ada\",\"speaker\":\"ada\"}]},"
                    + "\"dataVersion\":1,\"version\":0}");
            assertThat(saved.status()).as(saved.body()).isEqualTo(200);

            final JsonNode resync = olgas.await(message -> message.path("t").asString().equals("resync"));
            assertThat(resync.path("doc").asString()).isEqualTo(roster);
            assertThat(resync.has("keys")).as("a whole save may have changed anything").isFalse();
        }
    }

    @Test
    @DisplayName("the stroke journal keeps kinds and layers apart, pages stably, and goes to the trash and back")
    void strokeJournalDetails() throws Exception {
        final HttpTestClient.Answer folder = this.olga.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", "Maps")));
        final String folderId = folder.tree().get("id").stringValue();
        final String canvas = this.canvas(folderId, "Journal");
        final String strokes = this.project + "/documents/" + canvas + "/history/strokes";
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"s1\","
                    + "\"cells\":[1,1,1]}");
            olgas.op(canvas, "grid.fill", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"s1\",\"x\":0,"
                    + "\"y\":0,\"width\":2,\"height\":2,\"value\":4}");
            olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"roof\",\"stroke\":\"s1\","
                    + "\"cells\":[1,1,1]}");
            olgas.op(canvas, "objects.create", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + PIN
                    + "\",\"object\":{\"name\":\"Well\",\"x\":1,\"y\":1}}");
            assertThat(olgas.op(canvas, "objects.update", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\""
                    + PIN + "\",\"changes\":{\"name\":\"Well\"}}").path("t").asString()).isEqualTo("ack");
            final JsonNode all = this.olga.send("GET", strokes, null).tree();
            assertThat(all).as("an update that changes nothing is no stroke").extracting(entry ->
                    entry.path("kind").asString() + " " + entry.path("target").asString()).containsExactly(
                    "create pins/markers", "paint tiles/roof", "fill tiles/ground", "paint tiles/ground");

            final JsonNode first = this.olga.send("GET", strokes + "?limit=2", null).tree();
            olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"s1\","
                    + "\"cells\":[5,5,1]}");
            final JsonNode rest = this.olga.send("GET", strokes + "?limit=2&before=" + first.get(1).path("id")
                    .asString(), null).tree();
            assertThat(rest).extracting(entry -> entry.path("kind").asString()).as("an extended stroke keeps its "
                    + "place").containsExactly("fill", "paint");
            assertThat(rest.get(1).path("count").intValue()).isEqualTo(2);
        }

        final long version = folder.tree().get("version").longValue();
        final HttpTestClient.Answer deleted = this.olga.send("DELETE", this.project + "/folders/" + folderId
                + "?mode=EVERYTHING&version=" + version, null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        assertThat(this.olga.send("GET", strokes, null).status()).isEqualTo(404);
        final HttpTestClient.Answer undone = this.olga.send("POST", this.project + "/folders/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(this.olga.send("GET", strokes, null).tree()).as("the strokes came back with the document")
                .hasSize(4);
    }

    @Test
    @DisplayName("an id is unique in its layer: creating it again in another bucket is refused")
    void idsAreUniqueInTheLayer() throws Exception {
        final String canvas = this.canvas(null, "Unique");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            assertThat(olgas.op(canvas, "objects.create", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + PIN
                    + "\",\"object\":{\"name\":\"Well\",\"x\":100,\"y\":100}}").path("t").asString())
                    .isEqualTo("ack");

            assertThat(reason(olgas.op(canvas, "objects.create", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\""
                    + PIN + "\",\"object\":{\"name\":\"Twin\",\"x\":1000,\"y\":100}}"))).isEqualTo("exists");
            assertThat(reason(olgas.op(canvas, "objects.update", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":"
                    + "\"019a0000-0000-7000-8000-0000000000ff\",\"changes\":{\"name\":\"x\"}}"))).isEqualTo("gone");
            assertThat(this.read(canvas, List.of("pins/markers/1,0")).path("absent").size()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("a stamp numbers created objects from the head under the lock: two people creating at once never "
            + "share a number, the head counts on, and the acknowledgment and the broadcast carry the number")
    void stampsNumberCreatedObjects() throws Exception {
        final String canvas = this.canvas(null, "Numbers");
        final int rounds = 6;
        final List<Integer> numbers = new ArrayList<>();
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            miras.subscribe(this.projectId, canvas, null, null);
            final long before = this.version(canvas);

            for (int round = 0; round < rounds; round++) {
                olgas.send(create(canvas, "oc" + round, pinId(2 * round), 40 + round));
                miras.send(create(canvas, "mc" + round, pinId(2 * round + 1), 900 + round));
            }
            for (int round = 0; round < rounds; round++) {
                final String own = "oc" + round;
                final String theirs = "mc" + round;
                final JsonNode olgasAck = olgas.await(message -> message.path("id").asString().equals(own)
                        && message.path("t").asString().matches("ack|nack"));
                final JsonNode mirasAck = miras.await(message -> message.path("id").asString().equals(theirs)
                        && message.path("t").asString().matches("ack|nack"));
                assertThat(olgasAck.path("t").asString()).as(olgasAck.toString()).isEqualTo("ack");
                assertThat(mirasAck.path("t").asString()).as(mirasAck.toString()).isEqualTo("ack");
                numbers.add(olgasAck.path("data").path("object").path("number").intValue());
                numbers.add(mirasAck.path("data").path("object").path("number").intValue());
            }

            assertThat(numbers).as("every creation got a number of its own").doesNotHaveDuplicates()
                    .containsExactlyInAnyOrder(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
            assertThat(this.version(canvas)).as("each creation is one version step, head and bucket together")
                    .isEqualTo(before + 2 * rounds);
            assertThat(this.head(canvas).path("content").path("nextPin").intValue()).isEqualTo(13);
            miras.send(create(canvas, "late", pinId(99), 300));
            final JsonNode broadcast = olgas.await(message -> message.path("t").asString().equals("op")
                    && message.path("data").path("id").asString().equals(pinId(99)));
            assertThat(broadcast.path("data").path("object").path("number").intValue())
                    .as("the others see the object as stored").isEqualTo(13);

            assertThat(olgas.op(canvas, "objects.create", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\""
                    + PIN + "\",\"object\":{\"name\":\"Plain\",\"x\":10,\"y\":10}}").path("data").path("object")
                    .toString()).as("other layers are left as sent").isEqualTo(
                    "{\"name\":\"Plain\",\"x\":10.0,\"y\":10.0}");
        }
    }

    @Test
    @DisplayName("a head saved from a read older than a stamp's head conflicts instead of lowering the counter")
    void staleHeadSavesConflict() throws Exception {
        final String canvas = this.canvas(null, "Stale head");
        final JsonNode read = this.olga.send("POST", this.project + "/documents/" + canvas + "/parts/read",
                HttpTestClient.json(Map.of("keys", List.of("pins/numbered/0,0"), "head", true))).tree();
        final long baseRevision = read.path("head").path("revision").longValue();
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            assertThat(olgas.op(canvas, "objects.create", "{\"part\":\"pins\",\"layer\":\"numbered\",\"id\":\""
                    + PIN + "\",\"object\":{\"name\":\"First\",\"x\":10,\"y\":10}}").path("t").asString())
                    .isEqualTo("ack");
        }

        final HttpTestClient.Answer stale = this.mira.send("PATCH", this.project + "/documents/" + canvas + "/parts",
                HttpTestClient.json(Map.of("dataVersion", read.path("dataVersion").intValue(), "head", Map.of(
                        "baseRevision", baseRevision, "content", Map.of("width", 800, "height", 480, "nextPin", 1)),
                        "parts", List.of())));

        assertThat(stale.status()).as(stale.body()).isEqualTo(409);
        assertThat(stale.tree().path("conflicts").toString()).isEqualTo("[\"@head\"]");
        final JsonNode after = this.head(canvas);
        assertThat(after.path("content").path("nextPin").intValue()).isEqualTo(2);
        assertThat(after.path("revision").longValue()).isGreaterThan(baseRevision);
    }

    @Test
    @DisplayName("two people moving one object at once leave it in exactly one bucket")
    void concurrentMoves() throws Exception {
        final String canvas = this.canvas(null, "Moves");
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            miras.subscribe(this.projectId, canvas, null, null);
            olgas.op(canvas, "objects.create", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + PIN
                    + "\",\"object\":{\"name\":\"Well\",\"x\":100,\"y\":100}}");

            for (int round = 0; round < 5; round++) {
                olgas.send("{\"t\":\"op\",\"doc\":\"" + canvas + "\",\"id\":\"om" + round + "\",\"kind\":"
                        + "\"objects.move\",\"data\":{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + PIN
                        + "\",\"x\":" + (600 + round) + ",\"y\":100}}");
                miras.send("{\"t\":\"op\",\"doc\":\"" + canvas + "\",\"id\":\"mm" + round + "\",\"kind\":"
                        + "\"objects.move\",\"data\":{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + PIN
                        + "\",\"x\":" + (1100 + round) + ",\"y\":100}}");
                final String own = "om" + round;
                final String theirs = "mm" + round;
                assertThat(olgas.await(message -> message.path("id").asString().equals(own)
                        && message.path("t").asString().equals("ack")).path("t").asString()).isEqualTo("ack");
                assertThat(miras.await(message -> message.path("id").asString().equals(theirs)
                        && message.path("t").asString().equals("ack")).path("t").asString()).isEqualTo("ack");
            }

            final JsonNode read = this.read(canvas, List.of("pins/markers/0,0", "pins/markers/1,0",
                    "pins/markers/2,0"));
            assertThat(read.path("parts").size()).as("one bucket holds the object").isEqualTo(1);
            assertThat(read.path("parts").get(0).path("content").has(PIN)).isTrue();
        }
    }

    @Test
    @DisplayName("a slice spread over more chunks than a 512 by 512 fill touches is refused before any work")
    void spreadSlicesAreRefused() throws Exception {
        final String canvas = this.canvas(null, "Spread");
        final StringBuilder cells = new StringBuilder();
        for (int index = 0; index < 290; index++) {
            if (index > 0) {
                cells.append(',');
            }
            cells.append(index % 23 * 32).append(',').append(index / 23 * 32).append(",1");
        }
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port)) {
            olgas.subscribe(this.projectId, canvas, null, null);
            assertThat(reason(olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"cells\":["
                    + cells + "]}"))).isEqualTo("too-large");
            assertThat(this.version(canvas)).as("nothing was written").isZero();
        }
    }

    /**
     * Creates a canvas.
     *
     * @param folder the folder id, or {@code null} for the top
     * @param name   the name
     * @return the document id
     */
    @NotNull
    private String canvas(@Nullable final String folder, @NotNull final String name) {
        final Map<String, Object> body = new HashMap<>(Map.of("module", ContributorFixture.ID, "type", "canvas",
                "name", name));
        if (folder != null) {
            body.put("folder", folder);
        }
        final HttpTestClient.Answer created = this.olga.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location().substring(created.location().lastIndexOf('/') + 1);
    }

    /**
     * Reads parts of a canvas as the owner.
     *
     * @param canvas the document id
     * @param keys   the keys
     * @return the answer
     */
    @NotNull
    private JsonNode read(@NotNull final String canvas, @NotNull final List<String> keys) {
        final HttpTestClient.Answer read = this.olga.send("POST", this.project + "/documents/" + canvas
                + "/parts/read", HttpTestClient.json(Map.of("keys", keys, "head", false)));
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree();
    }

    /**
     * Reads the head of a canvas as the owner.
     *
     * @param canvas the document id
     * @return the head with its content and revision
     */
    @NotNull
    private JsonNode head(@NotNull final String canvas) {
        final HttpTestClient.Answer read = this.olga.send("POST", this.project + "/documents/" + canvas
                + "/parts/read", HttpTestClient.json(Map.of("keys", List.of("pins/numbered/0,0"), "head", true)));
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree().path("head");
    }

    /**
     * Returns the message of a live creation of a pin on the layer {@code numbered}.
     *
     * @param canvas the document id
     * @param op     the operation's id
     * @param pin    the pin's id
     * @param x      the pin's horizontal position
     * @return the message
     */
    @NotNull
    private static String create(@NotNull final String canvas,
                                 @NotNull final String op,
                                 @NotNull final String pin,
                                 final int x) {
        return "{\"t\":\"op\",\"doc\":\"" + canvas + "\",\"id\":\"" + op + "\",\"kind\":\"objects.create\","
                + "\"data\":{\"part\":\"pins\",\"layer\":\"numbered\",\"id\":\"" + pin + "\",\"object\":"
                + "{\"name\":\"Spot\",\"x\":" + x + ",\"y\":20}}}";
    }

    /**
     * Returns the stable id of a numbered test pin.
     *
     * @param index the pin's index, 0 to 255
     * @return the id
     */
    @NotNull
    private static String pinId(final int index) {
        return "019a0000-0000-7000-8000-0000000001" + String.format(Locale.ROOT, "%02x", index);
    }

    /**
     * Searches the pins of a canvas by name as Olga.
     *
     * @param canvas the document id
     * @param query  the query
     * @return the results
     */
    @NotNull
    private JsonNode found(@NotNull final String canvas, @NotNull final String query) {
        final HttpTestClient.Answer found = this.olga.send("POST", this.project + "/documents/" + canvas
                + "/parts/objects/search", HttpTestClient.json(Map.of("kind", "pins", "query", query)));
        assertThat(found.status()).as(found.body()).isEqualTo(200);
        return found.tree().path("results");
    }

    /**
     * Returns a canvas's version.
     *
     * @param canvas the document id
     * @return the version
     */
    private long version(@NotNull final String canvas) {
        return this.olga.send("GET", this.project + "/documents/" + canvas + "/parts?limit=1", null).tree()
                .path("summary").path("version").longValue();
    }

    /**
     * Decodes the cells of one chunk of a read.
     *
     * @param read the answer of a read
     * @param key  the chunk's key
     * @return the cells
     */
    @NotNull
    private static int[] cells(@NotNull final JsonNode read, @NotNull final String key) {
        for (final JsonNode part : read.path("parts")) {
            if (part.path("key").asString().equals(key)) {
                return new GridChunk(part.path("content").path("cells").asString()).values();
            }
        }
        throw new AssertionError("The read has no part " + key + ": " + read);
    }

    /**
     * Returns the reason of a refused operation.
     *
     * @param answer the answer
     * @return the reason
     */
    @NotNull
    private static String reason(@NotNull final JsonNode answer) {
        assertThat(answer.path("t").asString()).as(answer.toString()).isEqualTo("nack");
        return answer.path("reason").asString();
    }
}
