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
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.live.agent.AgentLive;
import de.splatgames.parison.server.content.live.agent.LiveSubmitResult;
import de.splatgames.parison.server.content.live.agent.SubmittedOp;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Two people and an agent paint one chunk of a grid and edit one object over the live channel while a third person
 * saves the chunk over REST from what she last read, in random order and at the same moment; after every step every
 * invariant of the people's own live suite holds with the agent in it.
 *
 * <p>A model holds the cells of the chunk and the object's name. A painted cell the server acknowledged stays until
 * someone paints or saves over it, whoever painted it, the agent included. A save over REST is accepted exactly when
 * the chunk still has the revision the saver read. An object edit names the name its sender last saw; it is accepted
 * exactly when that is the stored name or the edit sets the stored name again, and is refused as a conflict otherwise,
 * leaving the object as it was. Whoever paints over a cell another participant painted since the last save outside
 * the live channel is reported to that participant naming the painter, the agent and its person counting as two;
 * nobody is told of their own painting.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(LiveAgents.Beans.class)
final class LiveAgentChaosTest {

    /**
     * The directory with the fixture module, whose canvas has a grid and pins.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Makes the names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * Reads payloads.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The chunk everyone works on.
     */
    private static final String KEY = "tiles/ground/0,0";

    /**
     * The object everyone edits.
     */
    private static final String PIN = "019a0000-0000-7000-8000-0000000000c1";

    /**
     * The start of every object operation's payload.
     */
    private static final String HEAD = "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + PIN + "\"";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The agents' live participation.
     */
    @Autowired
    private AgentLive agents;

    /**
     * Switches agents on and off for the installation.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The agent connections the server knows, in memory.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * Finds the account the agent acts for.
     */
    @Autowired
    private UserRepository users;

    /**
     * The owner, who paints and whose agent paints.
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
     * Olga's agent.
     */
    private Actor gardener;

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
        LiveAgents.switchAgents(this.jdbc, true);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.olga = admin.createUser(this.port, "olga" + run);
        this.lina = admin.createUser(this.port, "lina" + run);
        this.mira = admin.createUser(this.port, "mira" + run);
        final String project = this.olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Agent chaos " + run))).location();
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
        this.gardener = LiveAgents.connect(this.connections, this.users.findByUsername("olga" + run).orElseThrow(),
                this.projectId, "Gärtner", false);
    }

    @AfterEach
    void switchAgentsOff() {
        LiveAgents.switchAgents(this.jdbc, false);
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
    @DisplayName("with an agent among the painters and editors, no cell, save or name is lost and every notice is told")
    void sequentialInterleavings(final long seed) throws Exception {
        final ChaosRun run = new ChaosRun("an agent among two painters, a REST saver and object editors", seed);
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket linas = LiveSocket.open(this.lina, this.port)) {
            olgas.subscribe(this.projectId, this.canvas, null, null);
            linas.subscribe(this.projectId, this.canvas, null, null);
            run.require(olgas.op(this.canvas, "objects.create", HEAD + ",\"object\":{\"name\":\"n0\",\"x\":10,"
                    + "\"y\":10}}").path("t").asString().equals("ack"), () -> "the pin was not created");
            final Map<String, LiveSocket> byName = Map.of("olga", olgas, "lina", linas);
            String name = "n0";
            final Map<String, String> seenName = new HashMap<>(Map.of("olga", "n0", "lina", "n0", "agent", "n0"));
            int[] model = new int[GridChunk.CELLS];
            final String[] painter = new String[GridChunk.CELLS];
            Chunk view = this.read(run);

            for (int step = 0; step < 60; step++) {
                final Chunk before = this.read(run);
                final int roll = run.below(100);
                final int cell = run.below(4) * GridChunk.SIZE + run.below(4);
                final int value = 1 + run.next();
                if (roll < 36) {
                    final String who = run.pick(List.of("olga", "lina", "agent"));
                    final String stroke = "s" + step;
                    final boolean applied = this.paint(who, byName, cell, value, stroke);
                    run.step(who + " paints cell " + cell + " = " + value + " -> " + applied);
                    run.require(applied, () -> "the cell was refused");
                    final String over = painter[cell];
                    model = model.clone();
                    model[cell] = value;
                    painter[cell] = who;
                    for (final Map.Entry<String, LiveSocket> watcher : byName.entrySet()) {
                        final List<JsonNode> heard = ping(watcher.getValue());
                        final List<JsonNode> notices = heard.stream().filter(message -> message.path("t")
                                .asString().equals("notice") && message.path("data").path("stroke").asString()
                                .equals(stroke)).toList();
                        final boolean told = watcher.getKey().equals(over) && !watcher.getKey().equals(who);
                        run.require(notices.size() == (told ? 1 : 0), () -> watcher.getKey() + " heard "
                                + notices.size() + " notices of stroke " + stroke + ", the cell was last painted by "
                                + over + ": " + notices);
                        if (told) {
                            final JsonNode by = notices.getFirst().path("by");
                            run.require(by.path("agent").has("name") == who.equals("agent"), () -> "the notice "
                                    + "names " + by + " for " + who);
                        }
                        final List<JsonNode> ops = heard.stream().filter(message -> message.path("t").asString()
                                .equals("op") && message.path("data").path("stroke").asString().equals(stroke))
                                .toList();
                        run.require(ops.size() == (watcher.getKey().equals(who) ? 0 : 1), () -> watcher.getKey()
                                + " received " + ops.size() + " copies of stroke " + stroke + " by " + who);
                    }
                } else if (roll < 50) {
                    view = before;
                    run.step("mira reads revision " + view.revision());
                } else if (roll < 70) {
                    final int[] sent = view.cells();
                    sent[cell] = value;
                    final HttpTestClient.Answer answer = run.send(this.mira, "PATCH", this.parts, body(sent,
                            view.revision()), Map.of());
                    run.step("mira saves cell " + cell + " = " + value + " on revision " + view.revision() + " -> "
                            + answer.status());
                    final boolean current = view.revision() == before.revision();
                    run.require(answer.status() == (current ? 200 : 409), () -> "the chunk has revision "
                            + before.revision() + ", so the save must answer " + (current ? 200 : 409) + ": "
                            + answer.body());
                    if (current) {
                        // A save outside the live channel makes the server forget who painted the document's cells.
                        Arrays.fill(painter, null);
                        model = sent;
                        view = new Chunk(answer.tree().get("parts").get(0).get("revision").longValue(), sent);
                    }
                } else if (roll < 90) {
                    final String who = run.pick(List.of("olga", "lina", "agent"));
                    final String wanted = run.chance(0.2) ? name : "n" + (step + 1);
                    final String seen = seenName.get(who);
                    final String answer = this.rename(who, byName, seen, wanted);
                    final boolean accepted = seen.equals(name) || wanted.equals(name);
                    final String stored = name;
                    run.step(who + " renames the pin from " + seen + " to " + wanted + " -> " + answer);
                    run.require(answer.equals(accepted ? "ack" : "conflict"), () -> "the pin is named " + stored
                            + ", so renaming it from " + seen + " must " + (accepted ? "pass" : "be refused"));
                    if (accepted) {
                        name = wanted;
                        seenName.put(who, wanted);
                    }
                } else {
                    final String who = run.pick(List.of("olga", "lina", "agent"));
                    seenName.put(who, name);
                    run.step(who + " sees the pin named " + name);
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
                final String named = name;
                final String storedName = this.pinName(run);
                run.require(named.equals(storedName), () -> "the pin is named " + storedName + " but must be "
                        + named);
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
    @DisplayName("cells painted by two people and an agent while a save over REST arrives are never lost")
    void concurrentBursts(final long seed) throws Exception {
        final ChaosRun run = new ChaosRun("an agent and two people painting against REST saves, at once", seed);
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket linas = LiveSocket.open(this.lina, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            olgas.subscribe(this.projectId, this.canvas, null, null);
            linas.subscribe(this.projectId, this.canvas, null, null);
            miras.subscribe(this.projectId, this.canvas, null, null);
            run.require(olgas.op(this.canvas, "objects.create", HEAD + ",\"object\":{\"name\":\"n0\",\"x\":10,"
                    + "\"y\":10}}").path("t").asString().equals("ack"), () -> "the pin was not created");

            for (int round = 0; round < 10; round++) {
                final Chunk before = this.read(run);
                final int first = run.below(4);
                final int second = GridChunk.SIZE + run.below(4);
                final int third = 2 * GridChunk.SIZE + run.below(4);
                final int fourth = 3 * GridChunk.SIZE + run.below(4);
                final int value = 1 + run.next();
                final int[] sent = before.cells();
                sent[third] = value;
                final int at = round;
                final String miraName = "m" + round;
                final String agentName = "g" + round;
                final String current = this.pinName(run);
                final Callable<String> olgaPaints = () -> olgas.op(this.canvas, "grid.set", paint(first, value,
                        "o" + at)).path("t").asString();
                final Callable<String> linaPaints = () -> linas.op(this.canvas, "grid.set", paint(second, value,
                        "l" + at)).path("t").asString();
                final Callable<String> agentPaints = () -> this.submit("grid.set", paint(fourth, value, "g" + at))
                        .applied() ? "ack" : "nack";
                final Callable<String> miraSaves = () -> {
                    final HttpTestClient.Answer answer = this.mira.send("PATCH", this.parts, body(sent,
                            before.revision()));
                    return answer.status() + " " + answer.body();
                };
                final Callable<String> miraRenames = () -> this.rename("mira", Map.of("mira", miras), current,
                        miraName);
                final Callable<String> agentRenames = () -> this.rename("agent", Map.of(), current, agentName);
                final List<String> answers = run.burst(List.of(olgaPaints, linaPaints, agentPaints, miraSaves,
                        miraRenames, agentRenames));
                run.step("round " + round + ": olga paints " + first + ", lina " + second + ", the agent " + fourth
                        + ", mira saves " + third + " on revision " + before.revision() + "; mira and the agent "
                        + "rename the pin from " + current + " -> " + answers.get(0) + ", " + answers.get(1) + ", "
                        + answers.get(2) + ", " + answers.get(3).substring(0, 3) + ", " + answers.get(4) + ", "
                        + answers.get(5));
                run.require(answers.subList(0, 3).stream().allMatch("ack"::equals), () -> "a painted cell was "
                        + "refused");
                final boolean saved = answers.get(3).startsWith("200");
                run.require(saved || answers.get(3).startsWith("409"), () -> "the save answered " + answers.get(3));
                final int[] expected = saved ? sent.clone() : before.cells();
                expected[first] = value;
                expected[second] = value;
                expected[fourth] = value;
                final Chunk after = this.read(run);
                run.require(Arrays.equals(expected, after.cells()), () -> "the chunk holds " + shown(after.cells())
                        + " but must hold " + shown(expected));
                final List<String> renames = answers.subList(4, 6);
                run.require(renames.stream().filter("ack"::equals).count() == 1
                        && renames.stream().filter("conflict"::equals).count() == 1, () -> "of two renames from "
                        + "the same name exactly one passes and the other is a conflict: " + renames);
                final String winner = answers.get(4).equals("ack") ? miraName : agentName;
                final String stored = this.pinName(run);
                run.require(stored.equals(winner), () -> "the pin is named " + stored + " but the rename to "
                        + winner + " passed");
            }
        }
    }

    /**
     * Paints one cell as a person over the live channel or as the agent from inside the server.
     *
     * @param who    {@code olga}, {@code lina} or {@code agent}
     * @param byName the people's sockets
     * @param cell   the cell's index in the chunk
     * @param value  the tile
     * @param stroke the stroke id
     * @return whether the cell was applied
     * @throws Exception on failure
     */
    private boolean paint(@NotNull final String who,
                          @NotNull final Map<String, LiveSocket> byName,
                          final int cell,
                          final int value,
                          @NotNull final String stroke) throws Exception {
        if (who.equals("agent")) {
            return this.submit("grid.set", paint(cell, value, stroke)).applied();
        }
        return byName.get(who).op(this.canvas, "grid.set", paint(cell, value, stroke)).path("t").asString()
                .equals("ack");
    }

    /**
     * Renames the pin as a person over the live channel or as the agent, naming the name the sender saw.
     *
     * @param who    a person with a socket in {@code byName}, or {@code agent}
     * @param byName the people's sockets
     * @param seen   the name the sender last saw
     * @param wanted the new name
     * @return {@code ack}, or the reason of the refusal
     * @throws Exception on failure
     */
    @NotNull
    private String rename(@NotNull final String who,
                          @NotNull final Map<String, LiveSocket> byName,
                          @NotNull final String seen,
                          @NotNull final String wanted) throws Exception {
        final String data = HEAD + ",\"changes\":{\"name\":\"" + wanted + "\"},\"base\":{\"name\":\"" + seen + "\"}}";
        if (who.equals("agent")) {
            final LiveSubmitResult.Outcome outcome = this.submit("objects.update", data).outcomes().getFirst();
            return outcome.applied() ? "ack" : String.valueOf(outcome.reason());
        }
        final JsonNode answer = byName.get(who).op(this.canvas, "objects.update", data);
        return answer.path("t").asString().equals("ack") ? "ack" : answer.path("reason").asString();
    }

    /**
     * Submits one operation as the agent.
     *
     * @param kind the kind
     * @param data the payload as JSON text
     * @return the result
     */
    @NotNull
    private LiveSubmitResult submit(@NotNull final String kind, @NotNull final String data) {
        return this.agents.submit(this.gardener, UUID.fromString(this.canvas), List.of(new SubmittedOp(kind,
                MAPPER.readTree(data))));
    }

    /**
     * Sends a ping and collects what arrives until the pong, so everything sent to the socket before is in.
     *
     * @param socket the socket
     * @return the messages before the pong
     * @throws Exception on failure
     */
    @NotNull
    private static List<JsonNode> ping(@NotNull final LiveSocket socket) throws Exception {
        socket.send("{\"t\":\"ping\"}");
        return new ArrayList<>(socket.collect(message -> message.path("t").asString().equals("pong")));
    }

    /**
     * Returns the payload that paints one cell of the chunk.
     *
     * @param cell   the cell's index in the chunk
     * @param value  the tile to paint
     * @param stroke the stroke id
     * @return the payload
     */
    @NotNull
    private static String paint(final int cell, final int value, @NotNull final String stroke) {
        return "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"" + stroke + "\",\"cells\":["
                + cell % GridChunk.SIZE + "," + cell / GridChunk.SIZE + "," + Integer.toUnsignedString(value) + "]}";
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
     * Reads the chunk as the server holds it.
     *
     * @param run the run
     * @return the chunk; one that does not exist has revision zero and empty cells
     */
    @NotNull
    private Chunk read(@NotNull final ChaosRun run) {
        final JsonNode stored = this.readParts(run, KEY);
        if (stored.isEmpty()) {
            return new Chunk(0, new int[GridChunk.CELLS]);
        }
        return new Chunk(stored.get(0).get("revision").longValue(), new GridChunk(stored.get(0).get("content")
                .get("cells").asString()).values());
    }

    /**
     * Reads the pin's name as the server holds it.
     *
     * @param run the run
     * @return the name
     */
    @NotNull
    private String pinName(@NotNull final ChaosRun run) {
        final JsonNode stored = this.readParts(run, "pins/markers/0,0");
        run.require(!stored.isEmpty(), () -> "the pin's bucket is missing");
        return stored.get(0).path("content").path(PIN).path("name").asString();
    }

    /**
     * Reads one part as the editor who saves over REST.
     *
     * @param run the run
     * @param key the part key
     * @return the parts read, empty when the part does not exist
     */
    @NotNull
    private JsonNode readParts(@NotNull final ChaosRun run, @NotNull final String key) {
        final HttpTestClient.Answer read = run.send(this.mira, "POST", this.parts + "/read", HttpTestClient.json(
                Map.of("keys", List.of(key), "head", false)), Map.of());
        run.require(read.status() == 200, () -> "the part reads as " + read.status() + ": " + read.body());
        return read.tree().get("parts");
    }

    /**
     * Describes the cells the tests touch, the first four of the first four rows.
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

    /**
     * The chunk as someone read it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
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
}
