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

package de.splatgames.parison.server.content.history.revert;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.live.agent.AgentLive;
import de.splatgames.parison.server.content.live.agent.LiveSubmitResult;
import de.splatgames.parison.server.content.live.agent.SubmittedOp;
import de.splatgames.parison.server.content.live.parts.PartOps;
import de.splatgames.parison.server.content.live.service.LiveOp;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
 * Checks the undo of an agent's tiles and objects on a canvas, painted through the live path beside two people.
 *
 * <p>Seeded runs let two people and the agent paint random cells across two chunks; a model replays every cell's
 * writes, and after the undo each cell must hold the value before the agent's last uninterrupted run where the agent
 * painted last, and what it held otherwise. A second undo must change nothing. A fixed case covers objects: an
 * object the agent changed and moved to another bucket comes back where and as it was, one it created goes, and one
 * a person changed after the agent stays.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(RevertAgents.Beans.class)
final class AgentRevertPartsTest {

    /**
     * The modules the canvas comes from.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Makes the names of every test unique.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * Reads and writes JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The port the server listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Submits the agent's operations.
     */
    @Autowired
    private AgentLive agents;

    /**
     * Applies the people's operations as the live channel does.
     */
    @Autowired
    private PartOps ops;

    /**
     * Undoes agents' work.
     */
    @Autowired
    private AgentRevert reverts;

    /**
     * Finds the people.
     */
    @Autowired
    private UserRepository users;

    /**
     * Reads parts.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The agent connections the server knows.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * The owner and the person behind the agent.
     */
    private UserEntity olga;

    /**
     * Another person.
     */
    private UserEntity mira;

    /**
     * The project.
     */
    private UUID project;

    /**
     * The canvas.
     */
    private UUID canvas;

    /**
     * Olga's agent.
     */
    private AgentRef agent;

    /**
     * Points the server at the test modules.
     *
     * @param registry the properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Creates the people, the project and the canvas.
     */
    @BeforeEach
    void setUp() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = "p" + RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient owner = admin.createUser(this.port, "olga" + run);
        admin.createUser(this.port, "mira" + run);
        final String created = owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Revert parts " + run))).location();
        assertThat(owner.send("PUT", created + "/modules/" + ContributorFixture.ID, null).status()).isEqualTo(200);
        assertThat(owner.send("PUT", created + "/members/mira" + run, HttpTestClient.json(Map.of("role", "EDITOR")))
                .status()).isEqualTo(200);
        final HttpTestClient.Answer canvas = owner.send("POST", created + "/documents", HttpTestClient.json(
                Map.of("module", ContributorFixture.ID, "type", "canvas", "name", "Garden")));
        assertThat(canvas.status()).as(canvas.body()).isEqualTo(201);
        this.project = UUID.fromString(created.substring(created.lastIndexOf('/') + 1));
        this.canvas = UUID.fromString(canvas.location().substring(canvas.location().lastIndexOf('/') + 1));
        this.olga = this.users.findByUsername("olga" + run).orElseThrow();
        this.mira = this.users.findByUsername("mira" + run).orElseThrow();
        RevertAgents.switchAgents(this.jdbc, true);
        this.agent = RevertAgents.connect(this.connections, this.olga, this.project.toString(), ContributorFixture.ID,
                "Gärtner " + run);
    }

    /**
     * Switches agents off again.
     */
    @AfterEach
    void switchAgentsOff() {
        RevertAgents.switchAgents(this.jdbc, false);
    }

    /**
     * Returns the seeds: three in the gate, all in the long run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(3, 1, 2, 3, 4, 5, 6, 7, 8);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("an undo puts back exactly the agent's untouched cells and never a cell someone painted later")
    void cellsMatchTheModel(final long seed) {
        final ChaosRun run = new ChaosRun("agent undo on tiles", seed);
        final Map<Integer, List<Integer>> writers = new HashMap<>();
        final Map<Integer, List<Integer>> befores = new HashMap<>();
        final Map<Integer, Integer> values = new HashMap<>();
        for (int step = 0; step < 30; step++) {
            final int who = run.below(3);
            final StringBuilder cells = new StringBuilder("[");
            final Map<Integer, Integer> painted = new HashMap<>();
            final int count = 1 + run.below(4);
            for (int index = 0; index < count; index++) {
                final int x = 29 + run.below(6);
                final int value = run.below(4);
                painted.put(x, value);
                cells.append(index == 0 ? "" : ",").append(x).append(",1,").append(value);
            }
            run.step((who == 0 ? "agent" : who == 1 ? "olga" : "mira") + " paints " + cells + "]");
            this.paint(who, "s" + step, cells.append(']').toString());
            painted.forEach((x, value) -> {
                final int before = values.getOrDefault(x, 0);
                if (before != value) {
                    writers.computeIfAbsent(x, ignored -> new ArrayList<>()).add(who);
                    befores.computeIfAbsent(x, ignored -> new ArrayList<>()).add(before);
                    values.put(x, value);
                }
            });
        }
        final RevertScope scope = new RevertScope(this.agent.connectionId(), RevertWindow.ALL, null);
        final RevertPreview preview = this.reverts.preview(Actor.of(this.olga), scope);
        run.require(this.reverts.run(Actor.of(this.olga), scope, preview.token()).ran(), () -> "the undo did not run");
        for (int x = 29; x < 35; x++) {
            final List<Integer> who = writers.getOrDefault(x, List.of());
            int expected = values.getOrDefault(x, 0);
            for (int index = who.size() - 1; index >= 0 && who.get(index) == 0; index--) {
                expected = befores.get(x).get(index);
            }
            final int cell = x;
            final int wanted = expected;
            final long actual = this.cell(x, 1);
            run.require(actual == wanted, () -> "cell " + cell + ",1 holds " + actual + ", the model says " + wanted
                    + "; writers " + who + ", before " + befores.get(cell));
        }
        final RevertPreview again = this.reverts.preview(Actor.of(this.olga), scope);
        run.require(again.documents().stream().mapToInt(DocumentRevert::undone).sum() == 0,
                () -> "a second preview still undoes " + again.documents());
    }

    @Test
    @DisplayName("cells left alone are named with who painted them, and the preview counts what is undone")
    void cellsLeftAloneAreNamed() {
        this.paint(2, "m1", "[1,1,5, 2,1,5]");
        this.paint(0, "a1", "[2,1,9, 3,1,9, 4,1,9, 40,1,9]");
        this.paint(2, "m2", "[3,1,7]");
        final RevertScope scope = new RevertScope(this.agent.connectionId(), RevertWindow.LAST_RUN, this.canvas);
        final RevertPreview preview = this.reverts.preview(Actor.of(this.olga), scope);
        assertThat(preview.documents()).singleElement().satisfies(document -> {
            assertThat(document.undone()).isEqualTo(3);
            assertThat(document.left()).singleElement().satisfies(left -> {
                assertThat(left.part()).isNotNull();
                assertThat(left.path().toString()).isEqualTo("/cells/3,1");
                assertThat(left.by().personId()).isEqualTo(this.mira.id());
            });
        });
        assertThat(this.reverts.run(Actor.of(this.olga), scope, preview.token()).ran()).isTrue();
        assertThat(List.of(this.cell(1, 1), this.cell(2, 1), this.cell(3, 1), this.cell(4, 1), this.cell(40, 1)))
                .containsExactly(5L, 5L, 7L, 0L, 0L);
    }

    @Test
    @DisplayName("objects come back where and as they were, created ones go, and one changed since stays")
    void objectsAreUndone() {
        final String well = "019a0000-0000-7000-8000-0000000000c1";
        final String bench = "019a0000-0000-7000-8000-0000000000c2";
        final String tree = "019a0000-0000-7000-8000-0000000000c3";
        this.object(2, "objects.create", well, "\"object\":{\"name\":\"Well\",\"x\":10,\"y\":10}");
        this.object(0, "objects.update", well, "\"changes\":{\"name\":\"Bot's\"},\"base\":{\"name\":\"Well\"}");
        this.object(0, "objects.move", well, "\"x\":1000,\"y\":10,\"base\":{\"x\":10,\"y\":10}");
        this.object(0, "objects.create", bench, "\"object\":{\"name\":\"Bench\",\"x\":20,\"y\":20}");
        this.object(0, "objects.create", tree, "\"object\":{\"name\":\"Tree\",\"x\":30,\"y\":30}");
        this.object(2, "objects.update", tree, "\"changes\":{\"name\":\"Mira's tree\"},\"base\":{\"name\":"
                + "\"Tree\"}");
        final RevertScope scope = new RevertScope(this.agent.connectionId(), RevertWindow.ALL, null);
        final RevertPreview preview = this.reverts.preview(Actor.of(this.olga), scope);
        assertThat(preview.documents()).singleElement().satisfies(document -> {
            assertThat(document.undone()).isEqualTo(2);
            assertThat(document.left()).singleElement().satisfies(left -> {
                assertThat(left.path().toString()).isEqualTo("/" + tree);
                assertThat(left.by().personId()).isEqualTo(this.mira.id());
            });
        });
        assertThat(this.reverts.run(Actor.of(this.olga), scope, preview.token()).ran()).isTrue();
        final JsonNode home = this.part("pins/markers/0,0");
        assertThat(home).isNotNull();
        assertThat(home.path(well).path("name").asString()).isEqualTo("Well");
        assertThat(home.path(well).path("x").asDouble()).isEqualTo(10.0);
        assertThat(home.has(bench)).isFalse();
        assertThat(home.path(tree).path("name").asString()).isEqualTo("Mira's tree");
        assertThat(this.part("pins/markers/1,0")).as("the bucket the agent moved the well to is gone").isNull();
    }

    /**
     * Paints cells of the ground layer.
     *
     * @param who    0 for the agent, 1 for Olga, 2 for Mira
     * @param stroke the stroke id
     * @param cells  the cells, {@code [x, y, value, ...]}
     */
    private void paint(final int who, @NotNull final String stroke, @NotNull final String cells) {
        this.op(who, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"" + stroke + "\",\"cells\":"
                + cells + "}");
    }

    /**
     * Edits an object of the markers layer.
     *
     * @param who  0 for the agent, 1 for Olga, 2 for Mira
     * @param kind the operation's kind
     * @param id   the object's id
     * @param rest the rest of the payload
     */
    private void object(final int who, @NotNull final String kind, @NotNull final String id,
                        @NotNull final String rest) {
        this.op(who, kind, "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + id + "\"," + rest + "}");
    }

    /**
     * Applies one operation through the live path.
     *
     * @param who  0 for the agent, 1 for Olga, 2 for Mira
     * @param kind the operation's kind
     * @param data the payload
     */
    private void op(final int who, @NotNull final String kind, @NotNull final String data) {
        final JsonNode payload = MAPPER.readTree(data);
        if (who == 0) {
            final LiveSubmitResult result = this.agents.submit(new Actor(this.olga, this.agent.withCall(
                    UUID.randomUUID())), this.canvas, List.of(new SubmittedOp(kind, payload)));
            assertThat(result.applied()).as(result.toString()).isTrue();
            return;
        }
        final UserEntity person = who == 1 ? this.olga : this.mira;
        this.ops.apply(new LiveOp(this.project, this.canvas, new LivePerson(person.id(), person.username(),
                person.displayName()), kind, payload));
    }

    /**
     * Reads one cell of the ground layer.
     *
     * @param x the column
     * @param y the row
     * @return its value, 0 where nothing is painted
     */
    private long cell(final int x, final int y) {
        final JsonNode chunk = this.part("tiles/ground/" + Math.floorDiv(x, GridChunk.SIZE) + ","
                + Math.floorDiv(y, GridChunk.SIZE));
        if (chunk == null) {
            return 0L;
        }
        final int[] values = GridChunk.valuesOf(chunk.path("cells").asString());
        return Integer.toUnsignedLong(values[Math.floorMod(y, GridChunk.SIZE) * GridChunk.SIZE
                + Math.floorMod(x, GridChunk.SIZE)]);
    }

    /**
     * Reads a part as stored.
     *
     * @param key the part's key
     * @return its content, or {@code null} if it does not exist
     */
    @Nullable
    private JsonNode part(@NotNull final String key) {
        final List<String> found = this.jdbc.queryForList("select content from document_part where document_id = ? "
                + "and part_key = ?", String.class, this.canvas, key);
        return found.isEmpty() ? null : MAPPER.readTree(found.getFirst());
    }
}
