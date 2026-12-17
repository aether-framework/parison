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

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.live.agent.AgentLive;
import de.splatgames.parison.server.content.live.agent.AgentPresence;
import de.splatgames.parison.server.content.live.agent.LiveSubmitResult;
import de.splatgames.parison.server.content.live.agent.SubmittedOp;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * An agent paints and edits objects on a canvas from inside the server while people have it open in browsers: its
 * operations reach everyone naming it, it is never its person's second tab, painting over each other's tiles is told
 * as between two people, and an object edit from a stale view is refused as a person's would be.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(LiveAgents.Beans.class)
final class LiveAgentParticipantTest {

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
     * The pin the object tests edit.
     */
    private static final String PIN = "019a0000-0000-7000-8000-0000000000b1";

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
     * Shows agents in presence.
     */
    @Autowired
    private AgentPresence presence;

    /**
     * Reads what was stored, with the columns that name the agent.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The agent connections the server knows, in memory.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * Finds the accounts the agents act for.
     */
    @Autowired
    private UserRepository users;

    /**
     * The owner, whose agent works.
     */
    private HttpTestClient olga;

    /**
     * An editor.
     */
    private HttpTestClient mira;

    /**
     * The run's suffix of the names.
     */
    private String run;

    /**
     * The id of the project under test.
     */
    private String projectId;

    /**
     * The id of the canvas under test.
     */
    private String canvas;

    /**
     * Olga's agent, acting for her.
     */
    private Actor gardener;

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
        this.run = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.olga = admin.createUser(this.port, "olga" + this.run);
        this.mira = admin.createUser(this.port, "mira" + this.run);
        admin.createUser(this.port, "vic" + this.run);
        final String project = this.olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Agent live " + this.run))).location();
        this.projectId = project.substring(project.lastIndexOf('/') + 1);
        assertThat(this.olga.send("PUT", project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        assertThat(this.olga.send("PUT", project + "/members/mira" + this.run, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);
        assertThat(this.olga.send("PUT", project + "/members/vic" + this.run, HttpTestClient.json(Map.of("role",
                "VIEWER"))).status()).isEqualTo(200);
        final HttpTestClient.Answer created = this.olga.send("POST", project + "/documents", HttpTestClient.json(
                Map.of("module", ContributorFixture.ID, "type", "canvas", "name", "Garden")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.canvas = created.location().substring(created.location().lastIndexOf('/') + 1);
        this.gardener = this.actor("olga", "Gärtner", false);
    }

    @AfterEach
    void switchAgentsOff() {
        LiveAgents.switchAgents(this.jdbc, false);
    }

    @Test
    @DisplayName("the agent's tiles reach every viewer naming it, and its person is told it painted over her tiles")
    void agentPaintsOverItsPerson() throws Exception {
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port);
             LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            olgas.subscribe(this.projectId, this.canvas, null, null);
            miras.subscribe(this.projectId, this.canvas, null, null);
            assertThat(olgas.op(this.canvas, "grid.set", paint("o1", "[1,1,5, 2,1,5]")).path("t").asString())
                    .isEqualTo("ack");

            final LiveSubmitResult result = this.submit(this.gardener, "grid.set", paint("g1", "[2,1,9, 3,1,9]"));
            assertThat(result.applied()).as(result.toString()).isTrue();

            final List<JsonNode> toOlga = olgas.collect(message -> message.path("t").asString().equals("notice"));
            final JsonNode op = toOlga.stream().filter(message -> message.path("t").asString().equals("op")
                    && message.path("data").path("stroke").asString().equals("g1")).findFirst().orElseThrow();
            assertThat(op.path("by").path("agent").path("name").asString())
                    .as("Olga's tab takes her agent's tiles as another participant's").isEqualTo("Gärtner");
            final JsonNode notice = toOlga.getLast();
            assertThat(notice.path("data").path("cells").intValue()).isEqualTo(1);
            assertThat(notice.path("data").path("x").intValue()).isEqualTo(2);
            assertThat(notice.path("by").path("agent").path("name").asString()).isEqualTo("Gärtner");
            assertThat(notice.path("by").path("agent").path("personName").asString()).startsWith("olga");

            final JsonNode toMira = miras.await(message -> message.path("t").asString().equals("op")
                    && message.path("data").path("stroke").asString().equals("g1"));
            assertThat(toMira.path("by").path("participant").asString())
                    .isEqualTo(this.gardener.agent().connectionId().toString());

            assertThat(miras.op(this.canvas, "grid.set", paint("m1", "[3,1,7]")).path("t").asString())
                    .isEqualTo("ack");
            assertThat(this.ping(olgas)).as("Mira painted over the agent's tile, not Olga's")
                    .noneMatch(message -> message.path("t").asString().equals("notice"));
            assertThat(olgas.op(this.canvas, "grid.set", paint("o2", "[2,1,4]")).path("t").asString())
                    .isEqualTo("ack");
            assertThat(this.ping(olgas)).as("Olga painted over her agent: the painter herself is never told")
                    .noneMatch(message -> message.path("t").asString().equals("notice"));
        }
    }

    @Test
    @DisplayName("an agent that is its own participant shows in presence while it works, beside its person's tabs")
    void presenceBesideThePersonsTabs() throws Exception {
        final Actor bot = this.actor("olga", "Lektor-Bot", true);
        final List<LiveSocket> tabs = new ArrayList<>();
        try (LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            miras.subscribe(this.projectId, this.canvas, null, null);
            for (int tab = 0; tab < 4; tab++) {
                final LiveSocket opened = LiveSocket.open(this.olga, this.port);
                tabs.add(opened);
                assertThat(opened.subscribe(this.projectId, this.canvas, null, null).path("t").asString())
                        .isEqualTo("subscribed");
            }
            assertThat(this.presence.working(bot, UUID.fromString(this.projectId), UUID.fromString(this.canvas)))
                    .as("Olga holds every tab she may on the canvas; her agent is no tab of hers").isTrue();
            final JsonNode shown = miras.await(message -> message.path("t").asString().equals("presence")
                    && message.path("peers").toString().contains("Lektor-Bot"));
            final JsonNode peer = shown.path("peers").valueStream().filter(candidate -> candidate.path("person")
                    .has("agent")).findFirst().orElseThrow();
            assertThat(peer.path("person").path("agent").path("ownParticipant").asBoolean()).isTrue();

            assertThat(this.submit(bot, "grid.set", paint("b1", "[5,5,1]")).applied()).isTrue();
            for (final LiveSocket tab : tabs) {
                assertThat(tab.await(message -> message.path("t").asString().equals("op")).path("by")
                        .path("agent").path("name").asString()).isEqualTo("Lektor-Bot");
            }
            this.presence.gone(bot.agent().connectionId());
            assertThat(miras.await(message -> message.path("t").asString().equals("presence")
                    && !message.path("left").isEmpty())).isNotNull();
        } finally {
            for (final LiveSocket tab : tabs) {
                tab.close();
            }
        }
    }

    @Test
    @DisplayName("an agent's object edit from a stale view is refused as a conflict and changes nothing")
    void staleObjectEditIsRefused() throws Exception {
        final String head = "{\"part\":\"pins\",\"layer\":\"markers\",\"id\":\"" + PIN + "\"";
        try (LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            miras.subscribe(this.projectId, this.canvas, null, null);
            assertThat(miras.op(this.canvas, "objects.create", head + ",\"object\":{\"name\":\"Well\",\"x\":10,"
                    + "\"y\":10}}").path("t").asString()).isEqualTo("ack");
            assertThat(miras.op(this.canvas, "objects.update", head + ",\"changes\":{\"name\":\"Mira's\"},"
                    + "\"base\":{\"name\":\"Well\"}}").path("t").asString()).isEqualTo("ack");

            final LiveSubmitResult stale = this.submit(this.gardener, "objects.update", head
                    + ",\"changes\":{\"name\":\"Gärtner's\"},\"base\":{\"name\":\"Well\"}}");
            assertThat(stale.outcomes()).singleElement().satisfies(outcome -> {
                assertThat(outcome.applied()).isFalse();
                assertThat(outcome.reason()).isEqualTo("conflict");
            });
            assertThat(this.stored().path("name").asString()).isEqualTo("Mira's");

            final LiveSubmitResult fresh = this.submit(this.gardener, "objects.update", head
                    + ",\"changes\":{\"name\":\"Gärtner's\"},\"base\":{\"name\":\"Mira's\"}}");
            assertThat(fresh.applied()).isTrue();
            assertThat(fresh.outcomes().getFirst().echo()).isNotNull();
            assertThat(this.stored().path("name").asString()).isEqualTo("Gärtner's");
            assertThat(miras.await(message -> message.path("t").asString().equals("op")
                    && message.path("kind").asString().equals("objects.update")).path("by").path("agent")
                    .path("name").asString()).isEqualTo("Gärtner");
        }
    }

    @Test
    @DisplayName("an agent never does more than its person: a viewer's agent may only read")
    void viewersAgentOnlyReads() throws Exception {
        final Actor watcher = this.actor("vic", "Watcher", false);
        final LiveSubmitResult result = this.submit(watcher, "grid.set", paint("w1", "[1,1,1]"));
        assertThat(result.outcomes()).singleElement().satisfies(outcome -> assertThat(outcome.reason())
                .isEqualTo("read-only"));
        assertThat(this.agents.submit(watcher, UUID.randomUUID(), List.of(new SubmittedOp("grid.set",
                MAPPER.readTree(paint("w2", "[1,1,1]")))))).satisfies(missing -> assertThat(missing.outcomes())
                .singleElement().satisfies(outcome -> assertThat(outcome.reason()).isEqualTo("not-found")));
    }

    @Test
    @DisplayName("what an agent's operation stores names the person, the agent's connection and name, and the call")
    void storedChangesNameTheAgent() throws Exception {
        try (LiveSocket olgas = LiveSocket.open(this.olga, this.port)) {
            olgas.subscribe(this.projectId, this.canvas, null, null);
            assertThat(olgas.op(this.canvas, "grid.set", paint("o1", "[1,1,5]")).path("t").asString())
                    .isEqualTo("ack");
        }
        final AgentRef agent = this.gardener.agent();
        assertThat(agent).isNotNull();
        assertThat(this.submit(this.gardener, "grid.set", paint("g1", "[2,1,9]")).applied()).isTrue();
        assertThat(this.submit(this.gardener, "objects.create", "{\"part\":\"pins\",\"layer\":\"markers\","
                + "\"id\":\"" + PIN + "\",\"object\":{\"name\":\"Well\",\"x\":10,\"y\":10}}").applied())
                .isTrue();

        final UUID document = UUID.fromString(this.canvas);
        final UUID olgaId = this.gardener.person().id();
        for (final String table : List.of("document_stroke", "document_part_revision")) {
            final List<Map<String, Object>> rows = this.jdbc.queryForList("SELECT user_id, agent_connection_id, "
                    + "agent_name, agent_call_id FROM " + table + " WHERE document_id = ?", document);
            assertThat(rows).as(table).isNotEmpty();
            assertThat(rows).as(table + ": the agent's rows").filteredOn(row -> row.get("agent_connection_id")
                    != null).isNotEmpty().allSatisfy(row -> {
                        assertThat(row.get("user_id")).isEqualTo(olgaId);
                        assertThat(row.get("agent_connection_id")).isEqualTo(agent.connectionId());
                        assertThat(row.get("agent_name")).isEqualTo("Gärtner");
                        assertThat(row.get("agent_call_id")).isEqualTo(agent.callId());
                    });
        }
        assertThat(this.jdbc.queryForList("SELECT agent_connection_id, agent_call_id FROM document_stroke WHERE "
                + "document_id = ? AND stroke = 'o1'", document)).as("Olga's own stroke names no agent")
                .singleElement().satisfies(row -> {
                    assertThat(row.get("agent_connection_id")).isNull();
                    assertThat(row.get("agent_call_id")).isNull();
                });
        assertThat(this.jdbc.queryForList("SELECT stroke FROM document_stroke WHERE document_id = ? AND "
                + "agent_connection_id = ?", String.class, document, agent.connectionId())).contains("g1");
    }

    /**
     * Sends a ping and collects what arrives until the pong, so everything sent before is in.
     *
     * @param socket the socket
     * @return the messages before the pong
     * @throws Exception on failure
     */
    @NotNull
    private List<JsonNode> ping(@NotNull final LiveSocket socket) throws Exception {
        socket.send("{\"t\":\"ping\"}");
        return socket.collect(message -> message.path("t").asString().equals("pong"));
    }

    /**
     * Submits one operation as an agent on the canvas.
     *
     * @param actor the agent
     * @param kind  the kind
     * @param data  the payload as JSON text
     * @return the result
     */
    @NotNull
    private LiveSubmitResult submit(@NotNull final Actor actor, @NotNull final String kind,
                                    @NotNull final String data) {
        return this.agents.submit(actor, UUID.fromString(this.canvas), List.of(new SubmittedOp(kind,
                MAPPER.readTree(data))));
    }

    /**
     * Returns an agent of a person of the run.
     *
     * @param person         the person's name without the run's suffix
     * @param name           the agent's name
     * @param ownParticipant whether it appears as its own participant
     * @return the actor
     */
    @NotNull
    private Actor actor(@NotNull final String person, @NotNull final String name, final boolean ownParticipant) {
        return LiveAgents.connect(this.connections, this.users.findByUsername(person + this.run).orElseThrow(),
                this.projectId, name, ownParticipant);
    }

    /**
     * Reads the test's pin as stored.
     *
     * @return the pin
     */
    @NotNull
    private JsonNode stored() {
        final HttpTestClient.Answer read = this.olga.send("POST", "/api/v1/projects/" + this.projectId
                + "/documents/" + this.canvas + "/parts/read", HttpTestClient.json(Map.of("keys",
                List.of("pins/markers/0,0"), "head", false)));
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree().path("parts").get(0).path("content").path(PIN);
    }

    /**
     * Returns the payload that paints cells of the ground layer.
     *
     * @param stroke the stroke id
     * @param cells  the cells as a JSON array of x, y, value
     * @return the payload
     */
    @NotNull
    private static String paint(@NotNull final String stroke, @NotNull final String cells) {
        return "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"" + stroke + "\",\"cells\":" + cells + "}";
    }
}
