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

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.identity.agent.service.ConnectionChange;
import de.splatgames.parison.server.platform.modules.loading.MapContributorFixture;
import de.splatgames.parison.server.testing.AgentSignIn;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Suggestions on a map made the way an agent makes them, through the Map module's tools over MCP with a signed-in
 * connection and its grant, and decided by a person over the REST API: accepting applies them, and a refusal is a
 * sentence for people.
 *
 * <p>The server loads the real Map module of {@link MapContributorFixture}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class MapSuggestionAcceptApiTest {

    /**
     * The protocol generation the calls speak.
     */
    @NotNull
    private static final String VERSION = "2026-07-28";

    /**
     * The directory with the Map module's jar.
     */
    private static final Path MODULES = MapContributorFixture.modulesDirectory();

    /**
     * Reads and writes JSON.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The tile layer.
     */
    @NotNull
    private static final String GROUND = "ground";

    /**
     * The object layer.
     */
    @NotNull
    private static final String PROPS = "props";

    /**
     * The crate on the object layer.
     */
    @NotNull
    private static final String CRATE = "019a0000-0000-7000-8000-00000000c7a7";

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads and writes rows directly.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The agent connections.
     */
    @Autowired
    private AgentConnections connections;

    /**
     * The people.
     */
    @Autowired
    private UserRepository users;

    /**
     * The administrator's browser session, the owner of the project and the person behind the agent.
     */
    private HttpTestClient owner;

    /**
     * An editor of the project, signed in in a browser of her own.
     */
    private HttpTestClient editor;

    /**
     * The agent's access token.
     */
    private String token;

    /**
     * The project's address.
     */
    private String project;

    /**
     * The map's id.
     */
    private String map;

    /**
     * Points the server at the Map module.
     *
     * @param registry the properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Creates the project with a map holding a tile layer and a crate, connects an agent that suggests first, and
     * grants it the Map module.
     */
    @BeforeEach
    void connect() {
        AgentSignIn.agents(this.jdbc, true, true);
        this.owner = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = UUID.randomUUID().toString().substring(0, 8);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Harbor " + run))).location();
        assertThat(this.owner.send("PUT", this.project + "/modules/core.map", null).status()).isEqualTo(200);
        this.editor = this.owner.createUser(this.port, "mira" + run);
        assertThat(this.owner.send("PUT", this.project + "/members/mira" + run, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);
        this.map = this.createMap();
        this.token = new AgentSignIn(this.port).connect(this.owner).access();
        final UserEntity admin = this.users.findByUsername("admin").orElseThrow();
        final AgentConnection newest = this.connections.of(admin.id()).stream()
                .filter(found -> !found.isRevoked()).reduce((first, second) ->
                        first.created().isAfter(second.created()) ? first : second).orElseThrow();
        final String projectId = this.project.substring(this.project.lastIndexOf('/') + 1);
        this.connections.change(Actor.of(admin), newest.id(), new ConnectionChange(null, null,
                AgentMode.SUGGEST_FIRST, new ConnectionGrant(List.of(new ProjectGrant(projectId, Optional.empty(),
                Optional.empty(), Map.of("core.map", new ModuleGrant(List.of(), List.of(Action.READ, Action.ADD,
                Action.CHANGE, Action.DELETE), Map.of(), false)), false)))));
    }

    @Test
    @DisplayName("cells the agent paints wait as a suggestion, and the person behind it accepts them over REST")
    void cellsAccepted() {
        final JsonNode painted = this.call("map__cells_paint", Map.of("map", this.map, "layer", GROUND, "cells",
                List.of(Map.of("x", 1, "y", 1, "was", 0, "value", 5), Map.of("x", 2, "y", 1, "was", 0, "value",
                        6))));
        assertThat(painted.path("isError").asBoolean(false)).as(painted.toString()).isFalse();
        assertThat(this.cells()).as("a suggestion paints nothing yet").isNull();
        final JsonNode suggestion = this.onlySuggestion("CELLS");

        final JsonNode accepted = this.accept(this.owner, suggestion);
        assertThat(accepted.path("status").asString()).as(accepted.toString()).isEqualTo("accepted");
        assertThat(this.cells()).as("the accepted cells are painted").isNotNull();
    }

    @Test
    @DisplayName("an object the agent moves waits as a suggestion, and an editor accepts the move over REST")
    void objectMoveAccepted() {
        final JsonNode read = this.call("map__objects_read", Map.of("map", this.map, "layer", PROPS, "limit", 50));
        assertThat(read.path("isError").asBoolean(false)).as(read.toString()).isFalse();
        final String seen = read.path("structuredContent").path("objects").get(0).path("seen").asString();
        final JsonNode moved = this.call("map__objects_change", Map.of("map", this.map, "changes", List.of(Map.of(
                "layer", PROPS, "id", CRATE, "seen", seen, "x", 64.0, "y", 48.0))));
        assertThat(moved.path("isError").asBoolean(false)).as(moved.toString()).isFalse();
        assertThat(this.crate().path("x").asDouble()).as("a suggestion moves nothing yet").isEqualTo(16.0);
        final JsonNode suggestion = this.onlySuggestion("OBJECT");

        final JsonNode accepted = this.accept(this.editor, suggestion);
        assertThat(accepted.path("status").asString()).as(accepted.toString()).isEqualTo("accepted");
        assertThat(this.crate().path("x").asDouble()).isEqualTo(64.0);
        assertThat(this.crate().path("y").asDouble()).isEqualTo(48.0);
    }

    @Test
    @DisplayName("an object move that can no longer apply is refused or stale with a sentence, never a code")
    void refusalIsASentence() {
        final JsonNode read = this.call("map__objects_read", Map.of("map", this.map, "layer", PROPS, "limit", 50));
        final String seen = read.path("structuredContent").path("objects").get(0).path("seen").asString();
        assertThat(this.call("map__objects_change", Map.of("map", this.map, "changes", List.of(Map.of("layer", PROPS,
                "id", CRATE, "seen", seen, "x", 80.0))))).isNotNull();
        final JsonNode suggestion = this.onlySuggestion("OBJECT");
        this.jdbc.sql("delete from document_part where document_id = ? and part_key like 'objects/%'")
                .param(UUID.fromString(this.map)).update();

        final JsonNode answer = this.accept(this.owner, suggestion);
        assertThat(answer.path("status").asString()).isIn("stale", "refused");
        final String reason = answer.path("reason").asString();
        assertThat(reason).as(answer.toString()).isNotBlank().doesNotContain("(").doesNotContain("not-found")
                .endsWith(".");
    }

    /**
     * Creates the map: eight by eight cells of sixteen pixels, one tileset of 64 tiles, the tile layer and the object
     * layer with the crate.
     *
     * @return the map's id
     */
    @NotNull
    private String createMap() {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "core.map", "type", "map", "name", "Harbor")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String id = created.tree().get("summary").get("id").stringValue();
        final HttpTestClient.Answer read = this.owner.send("GET", this.project + "/documents/" + id, null);
        final ObjectNode content = (ObjectNode) read.tree().get("content").deepCopy();
        final ObjectNode head = (ObjectNode) content.get("head");
        head.put("width", 8).put("height", 8).put("tileWidth", 16).put("tileHeight", 16).put("infinite", false);
        head.set("tilesets", JSON.readTree("[{\"firstGid\":1,\"source\":\"terrain.tsx\",\"tileCount\":64}]"));
        head.set("layers", JSON.readTree("[" + layer(GROUND, 1, "TILES", "Ground", 8) + ","
                + layer(PROPS, 2, "OBJECTS", "Props", 0) + "]"));
        head.put("nextLayerId", 3);
        head.put("nextObjectId", 2);
        final ObjectNode parts = content.putObject("parts");
        parts.putObject("objects/" + PROPS + "/0,0").set(CRATE, JSON.readTree("{\"x\":16.0,\"y\":16.0,\"tmxId\":1,"
                + "\"order\":\"00000\",\"name\":\"Crate\",\"type\":\"\",\"shape\":\"point\",\"properties\":[]}"));
        final HttpTestClient.Answer saved = this.owner.send("PUT", this.project + "/documents/" + id + "/content",
                "{\"dataVersion\":" + read.tree().get("summary").path("dataVersion").asInt(1) + ",\"content\":"
                        + content + ",\"version\":" + read.tree().get("summary").get("version").asLong() + "}");
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        return id;
    }

    /**
     * Writes a layer of the map's head as JSON.
     *
     * @param id     the layer's id
     * @param tmxId  the id Tiled shows
     * @param kind   the kind
     * @param name   the name
     * @param size   the width and height in cells, 0 for an object layer
     * @return the layer
     */
    @NotNull
    private static String layer(@NotNull final String id, final int tmxId, @NotNull final String kind,
                                @NotNull final String name, final int size) {
        return "{\"id\":\"" + id + "\",\"tmxId\":" + tmxId + ",\"kind\":\"" + kind + "\",\"name\":\"" + name
                + "\",\"className\":\"\",\"width\":" + size + ",\"height\":" + size + ",\"visible\":true,"
                + "\"locked\":false,\"opacity\":1.0,\"offsetX\":0.0,\"offsetY\":0.0,\"parallaxX\":1.0,"
                + "\"parallaxY\":1.0,\"properties\":[],\"repeatX\":false,\"repeatY\":false,\"layers\":[]}";
    }

    /**
     * Calls one of the agent's tools in the map's project.
     *
     * @param tool      the published name
     * @param arguments the arguments, without the project
     * @return the call's result
     */
    @NotNull
    private JsonNode call(@NotNull final String tool, @NotNull final Map<String, Object> arguments) {
        final Map<String, Object> all = new LinkedHashMap<>(arguments);
        all.put("project", this.project.substring(this.project.lastIndexOf('/') + 1));
        final Map<String, Object> params = new LinkedHashMap<>();
        params.put("name", tool);
        params.put("arguments", all);
        params.put("_meta", Map.of("io.modelcontextprotocol/protocolVersion", VERSION,
                "io.modelcontextprotocol/clientCapabilities", Map.of(),
                "io.modelcontextprotocol/clientInfo", Map.of("name", "test", "version", "1")));
        final Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authorization", "Bearer " + this.token);
        headers.put("Accept", "application/json, text/event-stream");
        headers.put("MCP-Protocol-Version", VERSION);
        headers.put("Mcp-Method", "tools/call");
        headers.put("Mcp-Name", tool);
        final HttpTestClient.Answer answer = new HttpTestClient(this.port).send("POST", "/mcp",
                JSON.writeValueAsString(Map.of("jsonrpc", "2.0", "id", 1, "method", "tools/call", "params", params)),
                headers);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.tree().path("result");
    }

    /**
     * Lists the map's suggestions as the owner sees them and returns the only one, of a kind.
     *
     * @param kind the kind it must have
     * @return the suggestion as the REST API shows it
     */
    @NotNull
    private JsonNode onlySuggestion(@NotNull final String kind) {
        final HttpTestClient.Answer listed = this.owner.send("GET", this.project + "/documents/" + this.map
                + "/suggestions", null);
        assertThat(listed.status()).as(listed.body()).isEqualTo(200);
        final JsonNode list = listed.tree();
        assertThat(list.size()).as(listed.body()).isEqualTo(1);
        assertThat(list.get(0).path("kind").asString()).isEqualTo(kind);
        assertThat(list.get(0).path("status").asString()).isEqualTo("OPEN");
        return list.get(0);
    }

    /**
     * Accepts a suggestion over REST.
     *
     * @param person     the person's browser
     * @param suggestion the suggestion as listed
     * @return what became of it
     */
    @NotNull
    private JsonNode accept(@NotNull final HttpTestClient person, @NotNull final JsonNode suggestion) {
        final HttpTestClient.Answer answer = person.send("POST", this.project + "/suggestions/"
                + suggestion.path("id").asString() + "/accept", null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Reads the stored chunk of the tile layer.
     *
     * @return its content, or {@code null} while nothing is painted
     */
    @Nullable
    private String cells() {
        return this.jdbc.sql("select content from document_part where document_id = ? and part_key like ?")
                .param(UUID.fromString(this.map)).param("tiles/" + GROUND + "/%").query(String.class).optional()
                .orElse(null);
    }

    /**
     * Reads the crate as stored.
     *
     * @return the crate
     */
    @NotNull
    private JsonNode crate() {
        for (final String content : this.jdbc.sql("select content from document_part where document_id = ? and "
                + "part_key like ?").param(UUID.fromString(this.map)).param("objects/" + PROPS + "/%")
                .query(String.class).list()) {
            final JsonNode bucket = JSON.readTree(content);
            if (bucket.has(CRATE)) {
                return bucket.get(CRATE);
            }
        }
        throw new AssertionError("the crate is gone");
    }
}
