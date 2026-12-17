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

package de.splatgames.parison.server.content.suggestion;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.live.parts.PartOps;
import de.splatgames.parison.server.content.live.service.LiveOp;
import de.splatgames.parison.server.content.live.service.access.LivePerson;
import de.splatgames.parison.server.content.suggestion.service.AcceptOutcome;
import de.splatgames.parison.server.content.suggestion.service.AcceptResult;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionDraft;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import de.splatgames.parison.server.content.suggestion.service.SuggestionStatus;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Seeded model-based run of painted-tile suggestions on a canvas: an agent suggests areas across chunk borders, one
 * suggestion per 32 by 32 chunk and call, while two people paint live over the same cells, and people accept chunks
 * one by one or a whole call at once.
 *
 * <p>A model keeps every cell and every chunk suggestion, merging a connection's new cells into its open suggestion
 * of the same chunk as the server does. After every step the canvas must hold exactly the model's cells, so a chunk
 * lands only when accepted and then exactly; every chunk must be open while each of its cells still holds its base or
 * its proposal, and stale from the first time it is read after one does not, for ever after; accepting a stale chunk
 * changes no cell. Half of the steps nobody reads, so accepting also meets chunks that went stale unnoticed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(SuggestionRig.Beans.class)
final class CellSuggestionChaosTest {

    /**
     * The modules the canvas comes from.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Makes the names of every run unique.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * Reads JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Builds JSON.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * The columns painted: across the border of the chunks 0 and 1.
     */
    private static final int FIRST_COLUMN = 28;

    /**
     * How many columns are painted.
     */
    private static final int COLUMNS = 8;

    /**
     * How many rows are painted.
     */
    private static final int ROWS = 2;

    /**
     * The port the server listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Keeps and decides suggestions.
     */
    @Autowired
    private Suggestions suggestions;

    /**
     * Applies the people's painting as the live channel does.
     */
    @Autowired
    private PartOps ops;

    /**
     * Finds the people.
     */
    @Autowired
    private UserRepository users;

    /**
     * Reads parts and switches agents on.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The agent connections the server knows.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * The owner, behind the agent.
     */
    private UserEntity olga;

    /**
     * Another painter.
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
     * Creates the people, the project, the canvas and the agent.
     */
    @BeforeEach
    void setUp() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = "cs" + RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient owner = admin.createUser(this.port, "olga" + run);
        admin.createUser(this.port, "mira" + run);
        final String created = owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Cell suggestions " + run))).location();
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
        SuggestionRig.switchAgents(this.jdbc, true);
        this.agent = SuggestionRig.connect(this.connections, this.olga, this.project.toString(), ContributorFixture.ID,
                "Gärtner " + run, AgentMode.SUGGEST_FIRST, false);
    }

    /**
     * Switches agents off again.
     */
    @AfterEach
    void switchAgentsOff() {
        SuggestionRig.switchAgents(this.jdbc, false);
    }

    /**
     * Returns the seeds: three in the gate, all in the long run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(3, 21, 22, 23, 24, 25, 26, 27, 28, 29, 30);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a chunk lands exactly or not at all, only when accepted, and a stale chunk is never applied")
    void chunksMatchTheModel(final long seed) {
        final ChaosRun run = new ChaosRun("tile suggestions", seed);
        final Map<Integer, Long> cells = new HashMap<>();
        final List<Chunk> chunks = new ArrayList<>();
        for (int step = 0; step < 40; step++) {
            final int choice = run.below(10);
            if (choice < 3) {
                final UserEntity person = run.chance(0.5) ? this.olga : this.mira;
                final Map<Integer, Long> painted = this.randomCells(run, 3);
                run.step(person.username() + " paints " + painted);
                this.paint(person, "s" + step, painted);
                cells.putAll(painted);
            } else if (choice < 6) {
                final Map<Integer, Long> proposed = this.randomCells(run, 6);
                final UUID call = UUID.randomUUID();
                final Map<Integer, Map<Integer, long[]>> byChunk = new TreeMap<>();
                for (final Map.Entry<Integer, Long> cell : proposed.entrySet()) {
                    final long base = run.chance(0.9) ? cells.getOrDefault(cell.getKey(), 0L) : 99L;
                    byChunk.computeIfAbsent(x(cell.getKey()) / GridChunk.SIZE, ignored -> new LinkedHashMap<>())
                            .put(cell.getKey(), new long[]{base, cell.getValue()});
                }
                run.step("agent suggests " + proposed + " in call " + call);
                for (final Map.Entry<Integer, Map<Integer, long[]>> chunk : byChunk.entrySet()) {
                    this.propose(run, chunks, call, chunk.getKey(), chunk.getValue(), cells);
                }
            } else if (choice < 8) {
                final List<Chunk> pending = chunks.stream().filter(chunk -> chunk.state == SuggestionStatus.OPEN
                        || chunk.state == SuggestionStatus.STALE).toList();
                if (!pending.isEmpty()) {
                    final Chunk chunk = run.pick(pending);
                    final UserEntity person = run.chance(0.5) ? this.olga : this.mira;
                    run.step(person.username() + " accepts " + chunk);
                    this.expectAccept(run, chunk, this.suggestions.accept(Actor.of(person), chunk.id), cells);
                }
            } else {
                final List<Chunk> pending = chunks.stream().filter(chunk -> chunk.state == SuggestionStatus.OPEN)
                        .toList();
                if (!pending.isEmpty()) {
                    final UUID call = run.pick(pending).call;
                    run.step("mira accepts the whole call " + call);
                    final List<AcceptResult> results = this.suggestions.acceptAll(Actor.of(this.mira), call,
                            this.canvas);
                    // Its stale chunks are answered as stale, whether or not anyone noticed them going stale.
                    final List<Chunk> ofCall = chunks.stream().filter(chunk -> chunk.call.equals(call)
                            && (chunk.state == SuggestionStatus.OPEN || chunk.state == SuggestionStatus.STALE))
                            .toList();
                    run.require(results.size() == ofCall.size(), () -> "accepting a call answered "
                            + results.size() + " chunks, the model has " + ofCall.size());
                    for (final AcceptResult result : results) {
                        final Chunk chunk = ofCall.stream().filter(candidate -> candidate.id.equals(
                                result.suggestion().id())).findFirst().orElseThrow(() -> run.failure("accepting a "
                                + "call answered a chunk the model does not have open: " + result.suggestion()));
                        this.expectAccept(run, chunk, result, cells);
                    }
                }
            }
            this.check(run, chunks, cells);
        }
    }

    /**
     * Proposes one chunk of a call and records it in the model, merging into the agent's open suggestion of the chunk.
     *
     * @param run    the run
     * @param chunks the model's chunks
     * @param call   the call
     * @param chunkX the chunk's column
     * @param named  base and proposed value per cell index
     * @param cells  the model's cells
     */
    private void propose(@NotNull final ChaosRun run,
                         @NotNull final List<Chunk> chunks,
                         @NotNull final UUID call,
                         final int chunkX,
                         @NotNull final Map<Integer, long[]> named,
                         @NotNull final Map<Integer, Long> cells) {
        final ArrayNode base = NODES.arrayNode();
        final ArrayNode proposed = NODES.arrayNode();
        for (final Map.Entry<Integer, long[]> cell : named.entrySet()) {
            final int localX = x(cell.getKey()) - chunkX * GridChunk.SIZE;
            base.add(localX).add(y(cell.getKey())).add(cell.getValue()[0]);
            proposed.add(localX).add(y(cell.getKey())).add(cell.getValue()[1]);
        }
        final Suggestion stored = this.suggestions.propose(new Actor(this.olga, this.agent.withCall(call)),
                new SuggestionDraft(this.project, this.canvas, SuggestionKind.CELLS, NODES.objectNode()
                        .put("part", "tiles").put("layer", "ground").put("x", chunkX).put("y", 0), base, proposed,
                        null));
        // Suggesting marks the agent's outdated chunks stale first, so a new chunk never folds into an outdated one.
        for (final Chunk chunk : chunks) {
            if (chunk.state == SuggestionStatus.OPEN && !chunk.fits(cells)) {
                chunk.state = SuggestionStatus.STALE;
            }
        }
        final Map<Integer, long[]> merged = new LinkedHashMap<>();
        for (final Chunk chunk : chunks) {
            if (chunk.x == chunkX && chunk.state == SuggestionStatus.OPEN) {
                merged.putAll(chunk.cells);
                chunk.state = null;
            }
        }
        for (final Map.Entry<Integer, long[]> cell : named.entrySet()) {
            merged.remove(cell.getKey());
            merged.put(cell.getKey(), cell.getValue());
        }
        final Chunk chunk = new Chunk(stored.id(), call, chunkX, merged);
        chunk.state = chunk.fits(cells) ? SuggestionStatus.OPEN : SuggestionStatus.STALE;
        chunks.add(chunk);
        run.require(stored.status() == chunk.state, () -> "a new chunk is " + stored.status() + ", the model says "
                + chunk);
        run.require(stored.base() != null && stored.base().size() == merged.size() * 3, () -> "the chunk holds "
                + Objects.requireNonNull(stored.base()).size() / 3 + " cells, the model merged " + merged.size());
    }

    /**
     * Checks what accepting a chunk did against the model, and applies it to the model.
     *
     * @param run    the run
     * @param chunk  the chunk
     * @param result what accepting did
     * @param cells  the model's cells
     */
    private void expectAccept(@NotNull final ChaosRun run,
                              @NotNull final Chunk chunk,
                              @NotNull final AcceptResult result,
                              @NotNull final Map<Integer, Long> cells) {
        if (chunk.state == SuggestionStatus.OPEN && chunk.fits(cells)) {
            run.require(result.outcome() == AcceptOutcome.ACCEPTED, () -> "a fitting chunk was " + result);
            chunk.cells.forEach((cell, values) -> cells.put(cell, values[1]));
            chunk.state = SuggestionStatus.ACCEPTED;
        } else {
            run.require(result.outcome() == AcceptOutcome.STALE, () -> "a chunk that no longer fits was " + result);
            chunk.state = SuggestionStatus.STALE;
        }
    }

    /**
     * Checks the canvas and every chunk against the model.
     *
     * @param run    the run
     * @param chunks the model's chunks
     * @param cells  the model's cells
     */
    private void check(@NotNull final ChaosRun run,
                       @NotNull final List<Chunk> chunks,
                       @NotNull final Map<Integer, Long> cells) {
        for (int x = FIRST_COLUMN; x < FIRST_COLUMN + COLUMNS; x++) {
            for (int y = 0; y < ROWS; y++) {
                final int cell = index(x, y);
                final long held = this.cell(x, y);
                final long expected = cells.getOrDefault(cell, 0L);
                final int column = x;
                final int row = y;
                run.require(held == expected, () -> "cell " + column + "," + row + " holds " + held
                        + ", the model says " + expected);
            }
        }
        // Half of the steps nobody reads the suggestions, so accepting meets chunks that went stale unnoticed and
        // must refuse them itself, under the document's lock.
        if (run.chance(0.5)) {
            return;
        }
        for (final Chunk chunk : chunks) {
            if (chunk.state == SuggestionStatus.OPEN && !chunk.fits(cells)) {
                chunk.state = SuggestionStatus.STALE;
            }
        }
        final Map<UUID, SuggestionStatus> listed = new HashMap<>();
        for (final Suggestion suggestion : this.suggestions.open(Actor.of(this.mira), this.project, this.canvas)) {
            listed.put(suggestion.id(), suggestion.status());
        }
        for (final Chunk chunk : chunks) {
            final SuggestionStatus expected = chunk.state == SuggestionStatus.OPEN
                    || chunk.state == SuggestionStatus.STALE ? chunk.state : null;
            run.require(Objects.equals(listed.get(chunk.id), expected), () -> chunk + " is listed as "
                    + listed.get(chunk.id));
        }
    }

    /**
     * Picks random cells of the painted area with random values.
     *
     * @param run  the run
     * @param most the most cells
     * @return the values by cell index
     */
    @NotNull
    private Map<Integer, Long> randomCells(@NotNull final ChaosRun run, final int most) {
        final Map<Integer, Long> picked = new LinkedHashMap<>();
        final int count = 1 + run.below(most);
        for (int index = 0; index < count; index++) {
            picked.put(index(FIRST_COLUMN + run.below(COLUMNS), run.below(ROWS)), (long) run.below(4));
        }
        return picked;
    }

    /**
     * Paints cells of the ground layer as a person, through the live path.
     *
     * @param person the person
     * @param stroke the stroke id
     * @param cells  the values by cell index
     */
    private void paint(@NotNull final UserEntity person,
                       @NotNull final String stroke,
                       @NotNull final Map<Integer, Long> cells) {
        final StringBuilder list = new StringBuilder();
        cells.forEach((cell, value) -> list.append(list.isEmpty() ? "" : ",").append(x(cell)).append(',')
                .append(y(cell)).append(',').append(value));
        this.ops.apply(new LiveOp(this.project, this.canvas, new LivePerson(person.id(), person.username(),
                person.displayName()), "grid.set", MAPPER.readTree("{\"part\":\"tiles\",\"layer\":\"ground\","
                + "\"stroke\":\"" + stroke + "\",\"cells\":[" + list + "]}")));
    }

    /**
     * Reads one cell of the ground layer as stored.
     *
     * @param x the column
     * @param y the row
     * @return its value, 0 where nothing is painted
     */
    private long cell(final int x, final int y) {
        final List<String> found = this.jdbc.queryForList("select content from document_part where document_id = ? "
                + "and part_key = ?", String.class, this.canvas, "tiles/ground/" + Math.floorDiv(x, GridChunk.SIZE)
                + "," + Math.floorDiv(y, GridChunk.SIZE));
        if (found.isEmpty()) {
            return 0L;
        }
        final JsonNode chunk = MAPPER.readTree(found.getFirst());
        final int[] values = GridChunk.valuesOf(chunk.path("cells").asString());
        return Integer.toUnsignedLong(values[Math.floorMod(y, GridChunk.SIZE) * GridChunk.SIZE
                + Math.floorMod(x, GridChunk.SIZE)]);
    }

    /**
     * Returns the index of a cell.
     *
     * @param x the column
     * @param y the row
     * @return the index
     */
    private static int index(final int x, final int y) {
        return y * 1000 + x;
    }

    /**
     * Returns the column of a cell index.
     *
     * @param index the index
     * @return the column
     */
    private static int x(final int index) {
        return index % 1000;
    }

    /**
     * Returns the row of a cell index.
     *
     * @param index the index
     * @return the row
     */
    private static int y(final int index) {
        return index / 1000;
    }

    /**
     * A chunk suggestion as the model knows it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Chunk {

        /**
         * Its id.
         */
        @NotNull
        private final UUID id;

        /**
         * Its call.
         */
        @NotNull
        private final UUID call;

        /**
         * The chunk's column.
         */
        private final int x;

        /**
         * Base and proposed value per cell index.
         */
        @NotNull
        private final Map<Integer, long[]> cells;

        /**
         * Where it stands; {@code null} once merged into a newer suggestion of the chunk.
         */
        @Nullable
        private SuggestionStatus state;

        /**
         * Creates a model chunk.
         *
         * @param id    its id
         * @param call  its call
         * @param x     the chunk's column
         * @param cells base and proposed value per cell index
         */
        Chunk(@NotNull final UUID id,
              @NotNull final UUID call,
              final int x,
              @NotNull final Map<Integer, long[]> cells) {
            this.id = id;
            this.call = call;
            this.x = x;
            this.cells = cells;
        }

        /**
         * Tells whether every cell holds its base or already its proposal.
         *
         * @param values the model's cells
         * @return {@code true} if the chunk fits
         */
        boolean fits(@NotNull final Map<Integer, Long> values) {
            for (final Map.Entry<Integer, long[]> cell : this.cells.entrySet()) {
                final long now = values.getOrDefault(cell.getKey(), 0L);
                if (now != cell.getValue()[0] && now != cell.getValue()[1]) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Describes the chunk for failure messages.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            final StringBuilder text = new StringBuilder("chunk " + this.x + " (" + this.state + ")");
            this.cells.forEach((cell, values) -> text.append(' ').append(x(cell)).append(',').append(y(cell))
                    .append(':').append(values[0]).append("->").append(values[1]));
            return text.toString();
        }
    }
}
