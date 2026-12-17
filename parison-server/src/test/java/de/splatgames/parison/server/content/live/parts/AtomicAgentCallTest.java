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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import de.splatgames.parison.server.platform.mcp.tool.edit.EditApplication;
import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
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
 * An agent's tool call is stored all or nothing, on the whole stack: values of a document stored whole, cells and
 * objects of a document stored in parts, a new document and suggestions, while a person has the parted document open
 * in a browser.
 *
 * <p>A call whose last stage is refused leaves the database exactly as it was and sends the browser nothing; a call
 * that lands stores every edit and sends the browser each of its live operations once. Seeded runs mix every stage in
 * random calls of two agents, one storing everything and one suggesting changes, while a person and a second agent
 * write the same values at once over the live channel and through their own calls: after every step each call is
 * stored and broadcast whole or not at all, and what the watching browser built from the operations it received is
 * what the database holds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(LiveAgents.Beans.class)
final class AtomicAgentCallTest {

    /**
     * The directory with the fixture module.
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
     * The fixture module's sheets, documents stored whole.
     */
    private static final DocumentType<JsonNode> SHEET = DocumentType.of(ModuleId.of(ContributorFixture.ID),
            "sheet", JsonNode.class);

    /**
     * The content of an empty sheet with a title.
     */
    private static final String EMPTY_SHEET = "{\"title\":\"%s\",\"sprites\":[],\"languages\":[]}";

    /**
     * The object the calls edit.
     */
    private static final String PIN = "019a0000-0000-7000-8000-0000000000d1";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Routes and stores agents' edits.
     */
    @Autowired
    private ToolEditRouter router;

    /**
     * Computes the agent's access.
     */
    @Autowired
    private Permissions permissions;

    /**
     * Reads and creates documents.
     */
    @Autowired
    private DocumentService documents;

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
     * Finds accounts.
     */
    @Autowired
    private UserRepository users;

    /**
     * The owner, whose agent works.
     */
    private HttpTestClient olga;

    /**
     * An editor who has the canvas open.
     */
    private HttpTestClient lina;

    /**
     * An editor whose browser watches the canvas.
     */
    private HttpTestClient mira;

    /**
     * Olga's account.
     */
    private UserEntity olgaAccount;

    /**
     * Olga's agent.
     */
    private Actor agent;

    /**
     * The project.
     */
    private UUID project;

    /**
     * The canvas, stored in parts.
     */
    private UUID canvas;

    /**
     * The sheet, stored whole.
     */
    private UUID sheet;

    /**
     * What makes this test's names unique.
     */
    private String run;

    /**
     * The path of the canvas's parts.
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

    /**
     * Creates the people, the project, a canvas with a pin, a roster and the agent.
     *
     * @throws Exception on failure
     */
    @BeforeEach
    void setUp() throws Exception {
        LiveAgents.switchAgents(this.jdbc, true);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.run = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.olga = admin.createUser(this.port, "olga" + this.run);
        this.lina = admin.createUser(this.port, "lina" + this.run);
        this.mira = admin.createUser(this.port, "mira" + this.run);
        final String location = this.olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Atomic " + this.run))).location();
        this.project = UUID.fromString(location.substring(location.lastIndexOf('/') + 1));
        assertThat(this.olga.send("PUT", location + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        for (final String editor : List.of("lina" + this.run, "mira" + this.run)) {
            assertThat(this.olga.send("PUT", location + "/members/" + editor, HttpTestClient.json(Map.of("role",
                    "EDITOR"))).status()).isEqualTo(200);
        }
        final HttpTestClient.Answer created = this.olga.send("POST", location + "/documents", HttpTestClient.json(
                Map.of("module", ContributorFixture.ID, "type", "canvas", "name", "Village")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.canvas = UUID.fromString(created.location().substring(created.location().lastIndexOf('/') + 1));
        this.parts = created.location() + "/parts";
        this.olgaAccount = this.users.findByUsername("olga" + this.run).orElseThrow();
        this.sheet = this.documents.createWithContent(this.project, ContributorFixture.ID, "sheet", "Cast",
                this.documents.definition(ContributorFixture.ID, "sheet").currentVersion().getVersion(),
                MAPPER.readTree(EMPTY_SHEET.formatted("t0")), this.olgaAccount).id();
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port)) {
            olgas.subscribe(this.project.toString(), this.canvas.toString(), null, null);
            assertThat(olgas.op(this.canvas.toString(), "objects.create", "{\"part\":\"pins\",\"layer\":\"markers\","
                    + "\"id\":\"" + PIN + "\",\"object\":{\"name\":\"n0\",\"x\":10,\"y\":10}}").path("t").asString())
                    .isEqualTo("ack");
        }
        this.agent = LiveAgents.connect(this.connections, this.olgaAccount, this.project.toString(), "Gärtner",
                false);
    }

    /**
     * Switches agents off again.
     */
    @AfterEach
    void switchAgentsOff() {
        LiveAgents.switchAgents(this.jdbc, false);
    }

    @Test
    @DisplayName("a call whose object edit is refused last stores none of its values, cells or documents and sends "
            + "the browser nothing")
    void lateRefusalWritesNothing() throws Exception {
        try (LiveSocket linas = LiveSocket.open(this.lina, this.port)) {
            linas.subscribe(this.project.toString(), this.canvas.toString(), null, null);
            final EditApplication applied = this.call(List.of(this.sheetTitle("t0", "t1"), this.cell(1, 1, 0, 7),
                    this.newSheet("Fresh " + this.run), this.pinName("wrong", "n1")));

            assertThat(applied.complete()).isFalse();
            assertThat(applied.edits()).isEqualTo(new EditCount(0, 0, 4));
            assertThat(applied.sentence()).startsWith("Nothing was changed").contains("conflict");
            assertThat(this.sheetTitle()).isEqualTo("t0");
            assertThat(this.documentNames()).doesNotContain("Fresh " + this.run);
            assertThat(this.cellValue(1, 1)).isZero();
            assertThat(this.pinName()).isEqualTo("n0");
            assertThat(ops(linas)).as("the browser hears of no operation of a call that stored nothing").isEmpty();
        }
    }

    @Test
    @DisplayName("a call that lands stores every edit and sends the browser each of its live operations once")
    void wholeCallLands() throws Exception {
        try (LiveSocket linas = LiveSocket.open(this.lina, this.port)) {
            linas.subscribe(this.project.toString(), this.canvas.toString(), null, null);
            final EditApplication applied = this.call(List.of(this.sheetTitle("t0", "t1"), this.cell(1, 1, 0, 7),
                    this.newSheet("Fresh " + this.run), this.pinName("n0", "n1")));

            assertThat(applied.complete()).as(applied.sentence()).isTrue();
            assertThat(applied.edits()).isEqualTo(new EditCount(4, 0, 0));
            assertThat(this.sheetTitle()).isEqualTo("t1");
            assertThat(this.documentNames()).contains("Fresh " + this.run);
            assertThat(this.cellValue(1, 1)).isEqualTo(7);
            assertThat(this.pinName()).isEqualTo("n1");
            final List<JsonNode> ops = ops(linas);
            assertThat(ops).extracting(op -> op.path("kind").asString()).containsExactlyInAnyOrder("objects.update",
                    "grid.set");
            assertThat(ops).allSatisfy(op -> assertThat(op.path("by").path("agent").path("name").asString())
                    .isEqualTo("Gärtner"));
        }
    }

    /**
     * Returns the seeds of {@link #callsAmongWriters}: 1 to 8 in the long run, 1 and 2 in the gate.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream callsAmongWritersSeeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 4, 5, 6, 7, 8);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("callsAmongWritersSeeds")
    @DisplayName("random calls mixing values, cells, objects, new documents and suggestions, while a person and a "
            + "second agent write the same values at once, are each stored and broadcast whole or not at all")
    void callsAmongWriters(final long seed) throws Exception {
        final ChaosRun run = new ChaosRun("agent calls of every stage among a person and a second agent", seed);
        final Actor careful = LiveAgents.connect(this.connections, this.olgaAccount, this.project.toString(), "Lektor",
                false, AgentMode.SUGGEST_DELICATE);
        final Actor second = LiveAgents.connect(this.connections, this.olgaAccount, this.project.toString(),
                "Zweiter", false);
        try (LiveSocket linas = LiveSocket.open(this.lina, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            linas.subscribe(this.project.toString(), this.canvas.toString(), null, null);
            miras.subscribe(this.project.toString(), this.canvas.toString(), null, null);
            final View view = new View(this.pinName(), this.cells());
            for (int step = 0; step < 12; step++) {
                final String title = this.sheetTitle();
                final String pin = this.pinName();
                final int[] cells = this.cells();
                final Actor main = fresh(run.chance(0.5) ? this.agent : careful);
                final Call first = this.randomCall(run, main, step, "a", title, pin, cells, true);
                final Call other = run.chance(0.6) ? this.randomCall(run, fresh(second), step, "b", title, pin,
                        cells, false) : null;
                final int personCell = run.below(4);
                final int personValue = 900_000 + step;
                final boolean personPaints = run.chance(0.6);
                final boolean personRenames = run.chance(0.4);
                final int at = step;
                final List<Callable<String>> burst = new ArrayList<>();
                burst.add(() -> this.describe(first.apply(this)));
                if (other != null) {
                    burst.add(() -> this.describe(other.apply(this)));
                }
                if (personPaints || personRenames) {
                    // One task: a socket's answers are read by one thread at a time.
                    burst.add(() -> {
                        final List<String> said = new ArrayList<>();
                        if (personPaints) {
                            said.add(linas.op(this.canvas.toString(), "grid.set", "{\"part\":\"tiles\",\"layer\":"
                                    + "\"ground\",\"cells\":[" + personCell + ",0," + personValue + "],\"expect\":["
                                    + Integer.toUnsignedString(cells[personCell]) + "]}").path("t").asString());
                        }
                        if (personRenames) {
                            said.add(linas.op(this.canvas.toString(), "objects.update", "{\"part\":\"pins\","
                                    + "\"layer\":\"markers\",\"id\":\"" + PIN + "\",\"changes\":{\"name\":\"p"
                                    + at + "\"},\"base\":{\"name\":\"" + pin + "\"}}").path("t").asString());
                        }
                        return String.join("/", said);
                    });
                }
                final List<String> answers = run.burst(burst);
                run.step("step " + step + ": " + first + (other == null ? "" : " and " + other) + (personPaints
                        ? ", lina paints cell " + personCell : "") + (personRenames ? ", lina renames the pin" : "")
                        + " -> " + answers);
                final List<JsonNode> heard = ops(miras);
                this.requireWholeOrNothing(run, first, heard);
                if (other != null) {
                    this.requireWholeOrNothing(run, other, heard);
                }
                view.apply(heard);
                final String storedPin = this.pinName();
                final int[] storedCells = this.cells();
                run.require(view.pin.equals(storedPin), () -> "the browser shows the pin named " + view.pin
                        + " but it is stored as " + storedPin);
                run.require(Arrays.equals(view.cells, storedCells), () -> "the browser shows the cells "
                        + Arrays.toString(view.cells) + " but " + Arrays.toString(storedCells) + " are stored");
            }
        }
    }

    /**
     * Routes and stores a call of the agent as a core tool's.
     *
     * @param edits the edits
     * @return what became of them
     */
    @NotNull
    private EditApplication call(@NotNull final List<Edit> edits) {
        return this.call(this.agent, edits);
    }

    /**
     * Routes and stores a call of an agent as a core tool's.
     *
     * @param actor the agent
     * @param edits the edits
     * @return what became of them
     */
    @NotNull
    EditApplication call(@NotNull final Actor actor, @NotNull final List<Edit> edits) {
        return this.router.apply(actor, this.project, this.permissions.of(this.project, actor), null, edits, false,
                () -> false);
    }

    /**
     * Changes the sheet's title.
     *
     * @param from the title read
     * @param to   the new title
     * @return the edit
     */
    @NotNull
    private Edit sheetTitle(@NotNull final String from, @NotNull final String to) {
        return new Edit.PathEdit(DocumentRef.of(this.sheet.toString()), DocumentPath.parse("/title"),
                MAPPER.readTree("\"" + from + "\""), MAPPER.readTree("\"" + to + "\""));
    }

    /**
     * Paints a cell of the canvas's ground.
     *
     * @param x     the column
     * @param y     the row
     * @param base  the value read
     * @param value the new value
     * @return the edit
     */
    @NotNull
    private Edit cell(final int x, final int y, final int base, final int value) {
        return new Edit.CellEdit(DocumentRef.of(this.canvas.toString()), "tiles", "ground", x, y, base, value);
    }

    /**
     * Creates an empty sheet.
     *
     * @param name its name
     * @return the edit
     */
    @NotNull
    private Edit newSheet(@NotNull final String name) {
        return new Edit.DocumentEdit(Edit.DocumentAction.CREATE, null, 0, SHEET, null, name,
                MAPPER.readTree(EMPTY_SHEET.formatted(name)));
    }

    /**
     * Renames the pin.
     *
     * @param from the name read
     * @param to   the new name
     * @return the edit
     */
    @NotNull
    private Edit pinName(@NotNull final String from, @NotNull final String to) {
        return new Edit.ObjectEdit(DocumentRef.of(this.canvas.toString()), "pins", "markers", PIN,
                Edit.ObjectAction.UPDATE, MAPPER.readTree("{\"name\":\"" + to + "\"}"),
                MAPPER.readTree("{\"name\":\"" + from + "\"}"));
    }

    /**
     * Reads the sheet's title.
     *
     * @return the title
     */
    @NotNull
    private String sheetTitle() {
        return this.documents.read(this.project, this.sheet, this.olgaAccount).content().path("title").asString();
    }

    /**
     * Lists the names of the project's documents.
     *
     * @return the names
     */
    @NotNull
    private List<String> documentNames() {
        final List<String> names = new ArrayList<>();
        for (final DocumentEntity document : this.documents.list(this.project, this.olgaAccount)) {
            names.add(document.name());
        }
        return names;
    }

    /**
     * Reads a cell of the canvas's first ground chunk.
     *
     * @param x the column
     * @param y the row
     * @return the value, zero for a chunk not stored
     */
    private int cellValue(final int x, final int y) {
        final JsonNode parts = this.readPart("tiles/ground/0,0");
        if (parts.isEmpty()) {
            return 0;
        }
        return new GridChunk(parts.get(0).get("content").get("cells").asString()).values()[y * GridChunk.SIZE + x];
    }

    /**
     * Reads the pin's name.
     *
     * @return the name
     */
    @NotNull
    private String pinName() {
        final JsonNode parts = this.readPart("pins/markers/0,0");
        assertThat(parts).as("the pin's bucket").isNotEmpty();
        return parts.get(0).path("content").path(PIN).path("name").asString();
    }

    /**
     * Reads one part of the canvas as Olga.
     *
     * @param key the part's key
     * @return the parts read, empty when it does not exist
     */
    @NotNull
    private JsonNode readPart(@NotNull final String key) {
        final HttpTestClient.Answer read = this.olga.send("POST", this.parts + "/read", HttpTestClient.json(Map.of(
                "keys", List.of(key), "head", false)));
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree().get("parts");
    }

    /**
     * Collects the operations a socket received until now.
     *
     * @param socket the socket
     * @return the operations, in the order received
     * @throws Exception on failure
     */
    @NotNull
    private static List<JsonNode> ops(@NotNull final LiveSocket socket) throws Exception {
        socket.send("{\"t\":\"ping\"}");
        return socket.collect(message -> message.path("t").asString().equals("pong")).stream()
                .filter(message -> message.path("t").asString().equals("op")).toList();
    }

    /**
     * Builds a random call of one agent from what everyone read before the burst: some of a new title, a renamed pin,
     * painted cells and a new sheet, each with the value read or, now and then, with a stale one.
     *
     * @param run      the run
     * @param actor    the agent with a fresh call id
     * @param step     the step
     * @param label    what marks the agent's values
     * @param title    the sheet's title read
     * @param pin      the pin's name read
     * @param cells    the cells read
     * @param creates  whether the call may create a sheet
     * @return the call
     */
    @NotNull
    private Call randomCall(@NotNull final ChaosRun run,
                            @NotNull final Actor actor,
                            final int step,
                            @NotNull final String label,
                            @NotNull final String title,
                            @NotNull final String pin,
                            @NotNull final int[] cells,
                            final boolean creates) {
        final boolean careful = Objects.requireNonNull(actor.agent()).name().equals("Lektor");
        final Call call = new Call(actor, label + step);
        while (call.edits.isEmpty()) {
            if (run.chance(0.5)) {
                final boolean stale = run.chance(0.2);
                call.edits.add(this.sheetTitle(stale ? "stale" : title, call.value));
                call.title = !careful;
                call.suggested += careful ? 1 : 0;
            }
            if (run.chance(0.5)) {
                final boolean stale = run.chance(0.2);
                call.edits.add(this.pinName(stale ? "stale" : pin, call.value));
                call.pin = !careful;
                call.suggested += careful ? 1 : 0;
            }
            if (run.chance(0.6)) {
                final int count = 1 + run.below(3);
                for (int index = 0; index < count; index++) {
                    final int x = run.below(4);
                    if (call.cells.containsKey(x)) {
                        continue;
                    }
                    final int value = (label.equals("a") ? 100_000 : 200_000) + step * 10 + x;
                    final int base = run.chance(0.2) ? cells[x] + 1 : cells[x];
                    call.edits.add(this.cell(x, 0, base, value));
                    call.cells.put(x, value);
                    if (careful && base != 0) {
                        call.suggested++;
                    } else {
                        call.stored.add(x);
                    }
                }
            }
            if (creates && run.chance(0.4)) {
                call.sheet = "S" + this.run + "-" + call.value;
                call.edits.add(this.newSheet(call.sheet));
            }
        }
        return call;
    }

    /**
     * Requires that a call was stored and broadcast whole, or not at all.
     *
     * @param run   the run
     * @param call  the call, applied
     * @param heard the operations the watching browser received in the step
     */
    private void requireWholeOrNothing(@NotNull final ChaosRun run,
                                       @NotNull final Call call,
                                       @NotNull final List<JsonNode> heard) {
        final EditApplication result = Objects.requireNonNull(call.result, "result");
        final boolean landed = result.complete();
        final String name = Objects.requireNonNull(call.actor.agent()).name();
        final UUID callId = Objects.requireNonNull(Objects.requireNonNull(call.actor.agent()).callId());
        run.require(landed || (result.edits().stored() == 0 && result.edits().suggested() == 0), () -> call
                + " was refused but reports " + result.edits());
        final String title = this.sheetTitle();
        run.require((call.title && landed) == title.equals(call.value), () -> call + (landed ? " landed" : " was "
                + "refused") + ", and the sheet's title is " + title);
        final String pin = this.pinName();
        run.require((call.pin && landed) == pin.equals(call.value), () -> call + (landed ? " landed" : " was "
                + "refused") + ", and the pin is named " + pin);
        final int[] cells = this.cells();
        for (final Map.Entry<Integer, Integer> cell : call.cells.entrySet()) {
            final boolean stored = landed && call.stored.contains(cell.getKey());
            run.require(stored == (cells[cell.getKey()] == cell.getValue()), () -> call + (landed ? " landed"
                    : " was refused") + ", and cell " + cell.getKey() + " holds " + cells[cell.getKey()]);
        }
        if (call.sheet != null) {
            final boolean exists = this.documentNames().contains(call.sheet);
            run.require(exists == landed, () -> call + (landed ? " landed" : " was refused") + ", and the sheet "
                    + call.sheet + (exists ? " exists" : " does not exist"));
        }
        final Integer proposed = this.jdbc.queryForObject("select count(*) from suggestion where call_id = ?",
                Integer.class, callId);
        run.require((landed && call.suggested > 0) == (proposed != null && proposed > 0), () -> call + (landed
                ? " landed" : " was refused") + " with " + call.suggested + " edits to suggest, and " + proposed
                + " suggestions of the call are stored");
        final List<JsonNode> ops = heard.stream().filter(op -> op.path("by").path("agent").path("name").asString()
                .equals(name)).toList();
        final int expected = landed ? (call.pin ? 1 : 0) + (call.stored.isEmpty() ? 0 : 1) : 0;
        run.require(ops.size() == expected, () -> call + (landed ? " landed" : " was refused") + ", and the "
                + "browser received " + ops.size() + " of its operations instead of " + expected + ": " + ops);
        for (final JsonNode op : ops) {
            if (op.path("kind").asString().equals("grid.set")) {
                final JsonNode painted = op.path("data").path("cells");
                run.require(painted.size() == call.stored.size() * 3, () -> "the browser received the cells "
                        + painted + " of " + call);
                for (int index = 0; index + 2 < painted.size(); index += 3) {
                    final int x = painted.get(index).asInt();
                    final long value = painted.get(index + 2).asLong();
                    run.require(call.stored.contains(x) && call.cells.get(x) == value, () -> "the browser received "
                            + "the cells " + painted + " of " + call);
                }
            } else {
                run.require(op.path("data").path("object").path("name").asString().equals(call.value), () -> "the "
                        + "browser received " + op + " of " + call);
            }
        }
    }

    /**
     * Describes what became of a call, for the run's log.
     *
     * @param result what became of it
     * @return the description
     */
    @NotNull
    private String describe(@NotNull final EditApplication result) {
        return result.complete() ? "landed " + result.edits() : "refused: " + result.sentence();
    }

    /**
     * Reads the first four cells of the canvas's first row.
     *
     * @return the cells
     */
    @NotNull
    private int[] cells() {
        final int[] cells = new int[4];
        for (int x = 0; x < cells.length; x++) {
            cells[x] = this.cellValue(x, 0);
        }
        return cells;
    }

    /**
     * Returns an agent with a fresh call id, so the call's suggestions can be told apart.
     *
     * @param actor the agent
     * @return the agent for one call
     */
    @NotNull
    private static Actor fresh(@NotNull final Actor actor) {
        final AgentRef agent = Objects.requireNonNull(actor.agent());
        return new Actor(actor.person(), new AgentRef(agent.connectionId(), agent.name(), agent.ownParticipant(),
                agent.clientId(), UUID.randomUUID(), agent.readOnly()));
    }

    /**
     * One random call of an agent and what it would store.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Call {

        /**
         * The agent with the call's id.
         */
        @NotNull
        private final Actor actor;

        /**
         * The value every edit of the call writes: the title, the pin's name, the sheet's name.
         */
        @NotNull
        private final String value;

        /**
         * The edits.
         */
        @NotNull
        private final List<Edit> edits = new ArrayList<>();

        /**
         * The value each cell would hold, by column.
         */
        @NotNull
        private final Map<Integer, Integer> cells = new TreeMap<>();

        /**
         * The columns whose cells are stored rather than suggested.
         */
        @NotNull
        private final Set<Integer> stored = new TreeSet<>();

        /**
         * Whether the title is stored.
         */
        private boolean title;

        /**
         * Whether the pin's name is stored.
         */
        private boolean pin;

        /**
         * How many edits become suggestions.
         */
        private int suggested;

        /**
         * The name of the sheet the call creates, or {@code null}.
         */
        @Nullable
        private String sheet;

        /**
         * What became of the call, once applied.
         */
        @Nullable
        private volatile EditApplication result;

        /**
         * Creates a call.
         *
         * @param actor the agent
         * @param value the call's value
         */
        Call(@NotNull final Actor actor, @NotNull final String value) {
            this.actor = actor;
            this.value = value;
        }

        /**
         * Applies the call through the router.
         *
         * @param test the test
         * @return what became of it
         */
        @NotNull
        EditApplication apply(@NotNull final AtomicAgentCallTest test) {
            final EditApplication applied = test.call(this.actor, this.edits);
            this.result = applied;
            return applied;
        }

        /**
         * Describes the call.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return Objects.requireNonNull(this.actor.agent()).name() + "'s call " + this.value + " (title "
                    + this.title + ", pin " + this.pin + ", cells " + this.cells + " stored " + this.stored
                    + ", sheet " + this.sheet + ", " + this.suggested + " suggested)";
        }
    }

    /**
     * The canvas as the watching browser sees it, from the operations it received.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class View {

        /**
         * The pin's name.
         */
        @NotNull
        private String pin;

        /**
         * The first four cells of the first row.
         */
        @NotNull
        private final int[] cells;

        /**
         * Creates the view from what the browser read.
         *
         * @param pin   the pin's name
         * @param cells the cells
         */
        View(@NotNull final String pin, @NotNull final int[] cells) {
            this.pin = pin;
            this.cells = cells.clone();
        }

        /**
         * Applies operations in the order received.
         *
         * @param ops the operations
         */
        void apply(@NotNull final List<JsonNode> ops) {
            for (final JsonNode op : ops) {
                final JsonNode data = op.path("data");
                if (op.path("kind").asString().equals("grid.set")) {
                    final JsonNode painted = data.path("cells");
                    for (int index = 0; index + 2 < painted.size(); index += 3) {
                        final int x = painted.get(index).asInt();
                        if (painted.get(index + 1).asInt() == 0 && x < this.cells.length) {
                            this.cells[x] = (int) painted.get(index + 2).asLong();
                        }
                    }
                } else if (data.path("object").has("name")) {
                    this.pin = data.path("object").path("name").asString();
                }
            }
        }
    }
}
