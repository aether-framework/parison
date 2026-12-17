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
import de.splatgames.parison.server.content.live.persistence.LandedOperations;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Sends operations again whose answer was lost, on a server that was restarted in between and so keeps nothing of them
 * in memory: one that had landed changes nothing more, whatever happened to its cells since, and is answered as the
 * first time; one that had not lands now.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LivePartsRepeatTest {

    /**
     * The database, which outlives a server.
     */
    private static final String DATABASE = "jdbc:h2:mem:repeat-" + UUID.randomUUID() + ";MODE=PostgreSQL;"
            + "DATABASE_TO_LOWER=TRUE;DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1";

    /**
     * The data directory, which outlives a server.
     */
    private static final String DATA = "target/test-data/repeat-" + UUID.randomUUID();

    /**
     * The running server.
     */
    private static ConfigurableApplicationContext server;

    /**
     * The path of the project.
     */
    private static String project;

    /**
     * The project's id.
     */
    private static String projectId;

    /**
     * The document of the test.
     */
    private String canvas;

    @BeforeAll
    static void startServer() {
        server = start();
        final HttpTestClient admin = new HttpTestClient(port()).loginAsAdministrator();
        final HttpTestClient ada = admin.createUser(port(), "ada");
        admin.createUser(port(), "bea");
        project = ada.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Repeats"))).location();
        projectId = project.substring(project.lastIndexOf('/') + 1);
        ada.send("PUT", project + "/modules/" + ContributorFixture.ID, null);
        ada.send("PUT", project + "/members/bea", HttpTestClient.json(Map.of("role", "EDITOR")));
    }

    @AfterAll
    static void stopServer() {
        server.close();
    }

    @BeforeEach
    void createDocument() {
        this.canvas = document("Map " + UUID.randomUUID());
    }

    @Test
    @DisplayName("a stroke that had landed never lands again over what a colleague painted since, and is answered as "
            + "the first time, also after a restart")
    void neverLandsTwice() throws Exception {
        final String id = UUID.randomUUID().toString();
        final JsonNode first;
        try (LiveSocket ada = this.open("ada"); LiveSocket bea = this.open("bea")) {
            assertThat(bea.op(this.canvas, "grid.set", set("[4,5,3]")).path("t").asString()).isEqualTo("ack");
            first = ada.op(this.canvas, id, "grid.set", set("[4,5,7, 5,5,7]"));
            assertThat(first.has("repeated")).isFalse();
            assertThat(bea.op(this.canvas, "grid.set", set("[4,5,9]")).path("t").asString()).isEqualTo("ack");

            final JsonNode again = ada.op(this.canvas, id, "grid.set", set("[4,5,7, 5,5,7]"));
            assertThat(again.has("repeated")).isTrue();
            assertThat(again.path("data")).isEqualTo(first.path("data"));
        }
        restart();

        final long revision = this.revision();
        try (LiveSocket ada = this.open("ada"); LiveSocket bea = this.open("bea")) {
            final JsonNode again = ada.op(this.canvas, id, "grid.set", set("[4,5,7, 5,5,7]"));
            assertThat(again.path("t").asString()).isEqualTo("ack");
            assertThat(again.has("repeated")).isTrue();
            assertThat(again.path("data")).as("the answer of the first time").isEqualTo(first.path("data"));
            assertThat(again.path("data").path("was").toString()).isEqualTo("[4,5,3,5,5,0]");
            assertThat(this.cells(4, 5)).containsExactly(9, 7);
            assertThat(this.revision()).isEqualTo(revision);

            assertThat(ada.op(this.canvas, "grid.set", set("[9,9,1]")).path("t").asString()).isEqualTo("ack");
            assertThat(bea.nextOp(this.canvas).path("data").path("cells").toString())
                    .as("nobody hears of the repeat").isEqualTo("[9,9,1]");
        }
    }

    @Test
    @DisplayName("a stroke sent again without the cells painted over since hears what all of it did, and paints "
            + "nothing where it had not landed")
    void answersAReducedRepeat() throws Exception {
        final String id = UUID.randomUUID().toString();
        final String lost = UUID.randomUUID().toString();
        try (LiveSocket ada = this.open("ada")) {
            final JsonNode first = ada.op(this.canvas, id, "grid.set", set("[4,5,7, 5,5,7]"));
            assertThat(ada.op(this.canvas, "grid.set", set("[4,5,8, 5,5,8]")).path("t").asString()).isEqualTo("ack");
            final long revision = this.revision();

            assertThat(ada.op(this.canvas, id, "grid.set", set("[]")).path("data")).isEqualTo(first.path("data"));
            final JsonNode none = ada.op(this.canvas, lost, "grid.set", set("[]"));
            assertThat(none.path("t").asString()).isEqualTo("ack");
            assertThat(none.path("data").path("was").toString()).isEqualTo("[]");
            assertThat(ada.op(this.canvas, lost, "grid.set", set("[4,5,7]")).path("data").path("was").toString())
                    .as("decided for good").isEqualTo("[]");
            assertThat(this.cells(4, 5)).containsExactly(8, 8);
            assertThat(this.revision()).isEqualTo(revision);
        }
    }

    @Test
    @DisplayName("an operation that changed nothing, an undo that left cells and an object edit are known as well")
    void knowsEveryKind() throws Exception {
        final String same = UUID.randomUUID().toString();
        final String undo = UUID.randomUUID().toString();
        final String pin = UUID.randomUUID().toString();
        final String object = "019a0000-0000-7000-8000-0000000000e1";
        final String move = "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + object
                + "\",\"x\":5,\"y\":5}";
        final String back = "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"u1\",\"undoes\":\"s1\","
                + "\"cells\":[1,5,0, 2,5,0],\"expect\":[7,7]}";
        final JsonNode undone;
        try (LiveSocket ada = this.open("ada"); LiveSocket bea = this.open("bea")) {
            ada.op(this.canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"s1\","
                    + "\"cells\":[1,5,7, 2,5,7]}");
            ada.op(this.canvas, same, "grid.set", set("[1,5,7]"));
            bea.op(this.canvas, "grid.set", set("[1,5,8]"));
            ada.op(this.canvas, "grid.set", set("[1,5,7]"));
            undone = ada.op(this.canvas, undo, "grid.set", back);
            assertThat(undone.path("data").path("kept").toString()).isEqualTo("[1,5]");
            assertThat(ada.op(this.canvas, "objects.create", "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\""
                    + object + "\",\"object\":{\"x\":1,\"y\":1,\"name\":\"Cove\"}}")
                    .path("reason").asString("")).isEmpty();
            assertThat(ada.op(this.canvas, pin, "objects.move", move).path("t").asString()).isEqualTo("ack");
            bea.op(this.canvas, "grid.set", set("[1,5,9, 2,5,7]"));
        }
        restart();

        final long revision = this.revision();
        try (LiveSocket ada = this.open("ada")) {
            assertThat(ada.op(this.canvas, same, "grid.set", set("[1,5,7]")).has("repeated")).isTrue();
            final JsonNode again = ada.op(this.canvas, undo, "grid.set", back);
            assertThat(again.has("repeated")).isTrue();
            assertThat(again.path("data")).isEqualTo(undone.path("data"));
            assertThat(ada.op(this.canvas, pin, "objects.move", move).has("repeated")).isTrue();
            assertThat(this.cells(1, 2)).containsExactly(9, 7);
            assertThat(this.revision()).isEqualTo(revision);
        }
    }

    @Test
    @DisplayName("a colleague's operation of the same id and the same id on another document are "
            + "operations of their own")
    void idsAreAPersonsOnADocument() throws Exception {
        final String id = UUID.randomUUID().toString();
        final String other = document("Other " + id);
        try (LiveSocket ada = this.open("ada"); LiveSocket bea = this.open("bea")) {
            ada.subscribe(projectId, other, null, null);
            ada.op(this.canvas, id, "grid.set", set("[1,5,7]"));
            final JsonNode beas = bea.op(this.canvas, id, "grid.set", set("[1,5,8]"));
            assertThat(beas.has("repeated")).isFalse();
            assertThat(beas.path("data").path("was").toString()).isEqualTo("[1,5,7]");
            assertThat(ada.op(other, id, "grid.set", set("[1,5,7]")).has("repeated")).isFalse();
            assertThat(this.cells(1)).containsExactly(8);
        }
    }

    @Test
    @DisplayName("two tabs that send the same stroke at once paint it once, and both hear the same answer")
    void twoTabsAtOnce() throws Exception {
        try (LiveSocket one = this.open("ada"); LiveSocket two = this.open("ada"); LiveSocket bea = this.open("bea")) {
            for (int round = 1; round <= 20; round++) {
                final String frame = "{\"t\":\"op\",\"doc\":\"" + this.canvas + "\",\"id\":\"r" + round
                        + "\",\"kind\":\"grid.set\",\"data\":" + set("[3,5," + round + "]") + "}";
                one.send(frame);
                two.send(frame);
                final JsonNode first = one.await(message -> message.path("t").asString().equals("ack"));
                final JsonNode second = two.await(message -> message.path("t").asString().equals("ack"));
                assertThat(first.path("data")).isEqualTo(second.path("data"));
                assertThat(first.has("repeated")).isNotEqualTo(second.has("repeated"));
                assertThat(bea.nextOp(this.canvas).path("data").path("cells").toString())
                        .as("once for the others").isEqualTo("[3,5," + round + "]");
            }
        }
    }

    @Test
    @DisplayName("a repeat changes nothing after the cells were saved as a whole, removed, or went to "
            + "the trash and back")
    void repeatsAfterOtherWrites() throws Exception {
        final String id = UUID.randomUUID().toString();
        try (LiveSocket ada = this.open("ada")) {
            ada.op(this.canvas, id, "grid.set", set("[1,5,7]"));
        }
        final int[] whole = new int[GridChunk.CELLS];
        whole[5 * GridChunk.SIZE + 1] = 3;
        this.save(Map.of("cells", GridChunk.of(whole).cells()));
        try (LiveSocket ada = this.open("ada")) {
            assertThat(ada.op(this.canvas, id, "grid.set", set("[1,5,7]")).has("repeated")).isTrue();
            assertThat(this.cells(1)).containsExactly(3);
        }
        this.save(null);
        final HttpTestClient ada = new HttpTestClient(port()).login("ada");
        final JsonNode deleted = ada.send("POST", project + "/entries/deletions", HttpTestClient.json(Map.of("entries",
                List.of(Map.of("entry", "document", "id", this.canvas, "version", this.version())), "force", false)))
                .tree();
        server.getBean(HistoryPruner.class).prune();
        assertThat(ada.send("POST", project + "/entries/deletions/" + deleted.path("deletion").asString() + "/undo",
                null).status()).isEqualTo(200);
        try (LiveSocket back = this.open("ada")) {
            assertThat(back.op(this.canvas, id, "grid.set", set("[1,5,7]")).has("repeated")).isTrue();
            assertThat(this.cells(1)).containsExactly(0);
        }
    }

    @Test
    @DisplayName("operations are forgotten after the retention and with their document, and not before")
    void forgetsOldOperations() throws Exception {
        final String gone = document("Gone " + UUID.randomUUID());
        try (LiveSocket ada = this.open("ada")) {
            ada.subscribe(projectId, gone, null, null);
            ada.op(gone, "gone", "grid.set", set("[1,5,7]"));
            ada.op(this.canvas, "old", "grid.set", set("[1,5,7]"));
            ada.op(this.canvas, "young", "grid.set", set("[2,5,7]"));
        }
        final JdbcTemplate jdbc = server.getBean(JdbcTemplate.class);
        final UUID document = UUID.fromString(this.canvas);
        final Instant kept = Instant.now().minus(LandedOperations.RETENTION);
        for (final Map.Entry<String, Duration> age : Map.of("old", Duration.ofMinutes(-5), "young",
                Duration.ofMinutes(5)).entrySet()) {
            assertThat(jdbc.update("update live_operation set landed_at = ? where document_id = ? and op_id = ?",
                    OffsetDateTime.ofInstant(kept.plus(age.getValue()), ZoneOffset.UTC), document, age.getKey()))
                    .isEqualTo(1);
        }
        jdbc.update("delete from document where id = ?", UUID.fromString(gone));

        server.getBean(HistoryPruner.class).prune();

        assertThat(jdbc.queryForList("select op_id from live_operation where document_id in (?, ?)", String.class,
                document, UUID.fromString(gone))).containsExactly("young");
    }

    @Test
    @DisplayName("an object edit sent again is answered with the object as it is now, also after a restart, and with "
            + "none once it is gone")
    void answersWithTheObjectAsItIsNow() throws Exception {
        final String id = UUID.randomUUID().toString();
        final String pin = "019a0000-0000-7000-8000-0000000000e2";
        final String named = "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + pin + "\"";
        final String move = named + ",\"x\":5,\"y\":5}";
        try (LiveSocket ada = this.open("ada"); LiveSocket bea = this.open("bea")) {
            ada.op(this.canvas, "objects.create", named + ",\"object\":{\"x\":1,\"y\":1,\"name\":\"Cove\"}}");
            assertThat(ada.op(this.canvas, id, "objects.move", move).path("data").path("object").path("x").asInt())
                    .isEqualTo(5);
            bea.op(this.canvas, "objects.move", named + ",\"x\":9,\"y\":9}");

            final JsonNode again = ada.op(this.canvas, id, "objects.move", move);
            assertThat(again.has("repeated")).isTrue();
            assertThat(again.path("data").path("object").path("x").asInt()).as("Bea's place").isEqualTo(9);
        }
        restart();
        try (LiveSocket ada = this.open("ada"); LiveSocket bea = this.open("bea")) {
            final JsonNode again = ada.op(this.canvas, id, "objects.move", move);
            assertThat(again.has("repeated")).isTrue();
            assertThat(again.path("data").path("object").path("x").asInt()).as("Bea's place").isEqualTo(9);

            assertThat(bea.op(this.canvas, "objects.delete", named + "}").path("t").asString()).isEqualTo("ack");
            final JsonNode gone = ada.op(this.canvas, id, "objects.move", move);
            assertThat(gone.has("repeated")).isTrue();
            assertThat(gone.path("data").has("object")).isTrue();
            assertThat(gone.path("data").path("object").isNull()).as("gone").isTrue();
        }
    }

    @Test
    @DisplayName("a repeat carries its first answer when the stream dropped it, and a catch-up asks for the repeat")
    void answersFromTheTableOnceTheStreamForgot() throws Exception {
        final String id = UUID.randomUUID().toString();
        try (LiveSocket ada = this.open("ada"); LiveSocket bea = this.open("bea")) {
            bea.op(this.canvas, "grid.set", set("[4,5,3]"));
            final JsonNode first = ada.op(this.canvas, id, "grid.set", set("[4,5,7]"));
            for (int round = 0; round < 25; round++) {
                assertThat(bea.op(this.canvas, "grid.fill", "{\"part\":\"tiles\",\"layer\":\"ground\",\"x\":100,"
                        + "\"y\":100,\"width\":64,\"height\":64,\"value\":" + (100000 + round) + "}").path("t")
                        .asString()).isEqualTo("ack");
            }
            final JsonNode again = ada.op(this.canvas, id, "grid.set", set("[4,5,7]"));
            assertThat(again.has("repeated")).isTrue();
            assertThat(again.path("data")).isEqualTo(first.path("data"));

            try (LiveSocket back = LiveSocket.open(new HttpTestClient(port()).login("ada"), port());
                 LiveSocket other = LiveSocket.open(new HttpTestClient(port()).login("bea"), port())) {
                final JsonNode now = other.subscribe(projectId, this.canvas, null, null);
                final long since = first.path("seq").longValue() - 1;
                back.subscribe(projectId, this.canvas, since, now.path("epoch").asString());
                final JsonNode missed = back.nextOp(this.canvas);
                assertThat(missed.path("id").asString()).isEqualTo(id);
                assertThat(missed.has("echo")).isFalse();
                assertThat(missed.path("again").asBoolean(false)).as("its answer is to be asked for").isTrue();
                assertThat(back.nextOp(this.canvas).has("again")).as("a colleague's").isFalse();
            }
        }
    }

    /**
     * Returns a slice of a stroke on the ground.
     *
     * @param cells the cells as a JSON list of {@code x, y, value}
     * @return the payload
     */
    @NotNull
    private static String set(@NotNull final String cells) {
        return "{\"part\":\"tiles\",\"layer\":\"ground\",\"cells\":" + cells + "}";
    }

    /**
     * Starts a server on a free port.
     *
     * @return the running server
     */
    @NotNull
    private static ConfigurableApplicationContext start() {
        return new SpringApplicationBuilder(ParisonServerApplication.class).profiles("test")
                .run("--server.port=0", "--spring.datasource.url=" + DATABASE, "--parison.data-directory=" + DATA,
                        "--parison.modules.directory=" + ContributorFixture.modulesDirectory());
    }

    /**
     * Stops the server and starts another one on the same database: what was in memory only is gone.
     */
    private static void restart() {
        server.close();
        server = start();
    }

    /**
     * Returns the port the server listens on.
     *
     * @return the port
     */
    private static int port() {
        return Objects.requireNonNull(server.getEnvironment().getProperty("local.server.port", Integer.class));
    }

    /**
     * Creates a document.
     *
     * @param name its name
     * @return its id
     */
    @NotNull
    private static String document(@NotNull final String name) {
        final HttpTestClient.Answer created = new HttpTestClient(port()).login("ada").send("POST", project
                + "/documents", HttpTestClient.json(Map.of("module", ContributorFixture.ID, "type", "canvas", "name",
                name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location().substring(created.location().lastIndexOf('/') + 1);
    }

    /**
     * Opens a live connection that follows the test's document.
     *
     * @param user the person
     * @return the connection
     * @throws Exception if it does not open in time
     */
    @NotNull
    private LiveSocket open(@NotNull final String user) throws Exception {
        final LiveSocket socket = LiveSocket.open(new HttpTestClient(port()).login(user), port());
        socket.subscribe(projectId, this.canvas, null, null);
        return socket;
    }

    /**
     * Reads the first chunk of the ground.
     *
     * @return the answer of the read
     */
    @NotNull
    private JsonNode read() {
        return new HttpTestClient(port()).login("ada").send("POST", project + "/documents/" + this.canvas
                + "/parts/read", HttpTestClient.json(Map.of("keys", List.of("tiles/ground/0,0"), "head", true)))
                .tree();
    }

    /**
     * Returns the revision of the first chunk of the ground.
     *
     * @return the revision
     */
    private long revision() {
        return this.read().path("parts").path(0).path("revision").longValue();
    }

    /**
     * Returns the document's version.
     *
     * @return the version
     */
    private long version() {
        return new HttpTestClient(port()).login("ada").send("GET", project + "/documents/" + this.canvas, null)
                .tree().path("summary").path("version").longValue();
    }

    /**
     * Returns cells of the sixth row as stored.
     *
     * @param columns the columns
     * @return their values
     */
    @NotNull
    private List<Integer> cells(@NotNull final int... columns) {
        final JsonNode part = this.read().path("parts").path(0);
        final int[] values = part.isMissingNode() ? new int[GridChunk.CELLS]
                : new GridChunk(part.path("content").path("cells").asString()).values();
        return Arrays.stream(columns).mapToObj(x -> values[5 * GridChunk.SIZE + x]).toList();
    }

    /**
     * Saves the first chunk of the ground as a whole, or removes it.
     *
     * @param content the content, or {@code null} to remove the chunk
     */
    private void save(@Nullable final Map<String, Object> content) {
        final Map<String, Object> part = new HashMap<>(Map.of("key", "tiles/ground/0,0", "baseRevision",
                this.revision()));
        part.put("content", content);
        final HttpTestClient.Answer saved = new HttpTestClient(port()).login("ada").send("PATCH", project
                + "/documents/" + this.canvas + "/parts", HttpTestClient.json(Map.of("dataVersion", 1, "parts",
                List.of(part))));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }
}
