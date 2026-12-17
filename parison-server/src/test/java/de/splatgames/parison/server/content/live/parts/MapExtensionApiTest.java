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
import de.splatgames.parison.server.platform.modules.loading.MapContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks over real HTTP and the live channel what other modules do with maps: the browser reads the object kinds
 * they contribute, their records keep locations that "used in" lists and that a live delete keeps, their formats read
 * maps through the {@code Maps} service, and their payloads on map objects migrate with their own fixes or pass
 * through untouched.
 *
 * <p>The server loads the Map module and the test-only module {@code test.mapper} of {@link MapContributorFixture}.
 * The village is a map with one object layer {@code Places} holding the object {@code Camp} of the kind
 * {@code npc-spot}, at 100,100 pixels, which is cell 6,6 on its 16-pixel grid, with the property {@code face} set to a
 * value the kind's schema does not name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class MapExtensionApiTest {

    /**
     * The directory with the jars of the Map module and the mapper fixture.
     */
    private static final Path MODULES = MapContributorFixture.modulesDirectory();

    /**
     * Reads and writes JSON texts.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Numbers the runs, so names stay unique.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The stable id of the village's object layer.
     */
    private static final String LAYER = "019a0000-0000-7000-8000-0000000000c1";

    /**
     * The stable id of the object Camp.
     */
    private static final String CAMP = "019a0000-0000-7000-8000-0000000000c2";

    /**
     * The stable id of the object Sign, which points at Camp.
     */
    private static final String SIGN = "019a0000-0000-7000-8000-0000000000c3";

    /**
     * The stable id of the road's object layer.
     */
    private static final String ROAD_LAYER = "019a0000-0000-7000-8000-0000000000d1";

    /**
     * The stable id of the road's object Walker.
     */
    private static final String WALKER = "019a0000-0000-7000-8000-0000000000d2";

    /**
     * The fixture's payload as its data version 1 wrote it.
     */
    private static final String SPOT_V1 = "{\"$payload\":\"" + MapContributorFixture.SPOT + "\",\"version\":1,"
            + "\"data\":{\"who\":\"Bram\"}}";

    /**
     * The same payload in the fixture's current data version 2.
     */
    private static final String SPOT_V2 = "{\"$payload\":\"" + MapContributorFixture.SPOT + "\",\"version\":2,"
            + "\"data\":{\"character\":\"Bram\"}}";

    /**
     * A payload of a module that is not installed.
     */
    private static final String GONE = "{\"$payload\":\"gone.module:thing\",\"version\":3,\"data\":[1,2]}";

    /**
     * The project service, watched to count how often a read asks which modules a project uses.
     */
    @MockitoSpyBean
    private ProjectService projects;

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
     * A viewer.
     */
    private HttpTestClient vic;

    /**
     * The project path.
     */
    private String project;

    /**
     * The project id.
     */
    private String projectId;

    /**
     * Points the server at the directory with the two module jars.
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
        this.mira = admin.createUser(this.port, "mira" + run);
        this.vic = admin.createUser(this.port, "vic" + run);
        this.project = this.olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Village " + run))).location();
        this.projectId = this.project.substring(this.project.lastIndexOf('/') + 1);
        for (final String module : List.of("core.map", MapContributorFixture.ID)) {
            final HttpTestClient.Answer enabled = this.olga.send("PUT", this.project + "/modules/" + module, null);
            assertThat(enabled.status()).as(enabled.body()).isEqualTo(200);
        }
        assertThat(this.olga.send("PUT", this.project + "/members/mira" + run, HttpTestClient.json(Map.of("role",
                "EDITOR"))).status()).isEqualTo(200);
        assertThat(this.olga.send("PUT", this.project + "/members/vic" + run, HttpTestClient.json(Map.of("role",
                "VIEWER"))).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("every member reads the described object kinds; a point not described or unknown answers 404")
    void describesObjectKinds() {
        final HttpTestClient.Answer kinds = this.vic.send("GET", this.project
                + "/extensions/core.map/object-kinds@1", null);

        assertThat(kinds.status()).as(kinds.body()).isEqualTo(200);
        assertThat(kinds.tree().path("point").asString()).isEqualTo("core.map/object-kinds@1");
        final JsonNode item = kinds.tree().path("items").get(0);
        assertThat(item.path("contributor").asString()).isEqualTo(MapContributorFixture.ID);
        assertThat(item.path("data").path("name").asString()).isEqualTo("npc-spot");
        assertThat(item.path("data").path("tmxType").asString()).isEqualTo("npc_spot");
        assertThat(item.path("data").path("location").asBoolean()).isTrue();
        assertThat(item.path("data").path("payload").asString()).isEqualTo(MapContributorFixture.SPOT);
        assertThat(item.path("data").path("schema").path("fields").get(0).toString()).isEqualTo("{\"name\":\"face\","
                + "\"type\":\"enum\",\"values\":[\"down\",\"up\"],\"storage\":\"string\"}");
        assertThat(this.vic.send("GET", this.project + "/extensions/core.map/layer-roles@1", null).tree()
                .path("items").size()).isZero();
        assertThat(this.vic.send("GET", this.project + "/extensions/core.map/checks@1", null).status())
                .isEqualTo(404);
        assertThat(this.vic.send("GET", this.project + "/extensions/core.map/nothing@1", null).status())
                .isEqualTo(404);
        assertThat(this.vic.send("GET", this.project + "/extensions/core.map/object-kinds@0", null).status())
                .isEqualTo(404);

        assertThat(this.olga.send("DELETE", this.project + "/modules/" + MapContributorFixture.ID, null).status())
                .isEqualTo(204);
        assertThat(this.vic.send("GET", this.project + "/extensions/core.map/object-kinds@1", null).tree()
                .path("items").size()).as("a module turned off contributes nothing").isZero();
    }

    @Test
    @DisplayName("a stored location shows in \"used in\" and keeps its object from a live delete while it is used")
    void guardsUsedLocations() throws Exception {
        final String map = this.village(List.of());
        final String schedule = this.schedule(null, map);
        final String target = map + "#" + CAMP;

        final JsonNode uses = this.vic.send("GET", this.project + "/references/uses?kind=core.map/location&target="
                + map + "%23" + CAMP, null).tree();
        assertThat(uses.path("inUse").asBoolean()).isTrue();
        assertThat(uses.path("documents").get(0).path("id").asString()).isEqualTo(schedule);
        assertThat(this.olga.send("GET", this.project + "/documents/" + schedule + "/references", null).tree()
                .toString()).contains(target);

        try (LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            miras.subscribe(this.projectId, map, null, null);
            final JsonNode refused = miras.op(map, "objects.delete", "{\"part\":\"objects\",\"layer\":\"" + LAYER
                    + "\",\"id\":\"" + CAMP + "\"}");
            assertThat(refused.path("t").asString()).as(refused.toString()).isEqualTo("nack");
            assertThat(refused.path("reason").asString()).isEqualTo("in-use");

            this.replace(schedule, "{\"name\":\"Day\",\"places\":[]}", 1);
            final JsonNode deleted = miras.op(map, "objects.delete", "{\"part\":\"objects\",\"layer\":\"" + LAYER
                    + "\",\"id\":\"" + CAMP + "\"}");
            assertThat(deleted.path("t").asString()).as(deleted.toString()).isEqualTo("ack");
        }
    }

    @Test
    @DisplayName("a place only a default value of the project types names can be deleted")
    void defaultValuesKeepNoPlace() throws Exception {
        final String map = this.village(List.of());
        final String target = map + "#" + CAMP;
        final String types = this.types(target);

        assertThat(this.olga.send("GET", this.project + "/documents/" + types + "/references", null).body())
                .as("the index knows the default value").contains(target);
        assertThat(this.mira.send("GET", this.project + "/references/uses?kind=core.map/location&target=" + map
                + "%23" + CAMP, null).tree().path("inUse").asBoolean()).as("used in").isFalse();
        try (LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            miras.subscribe(this.projectId, map, null, null);
            final JsonNode deleted = this.delete(miras, map, CAMP, List.of());
            assertThat(deleted.path("t").asString()).as(deleted.toString()).isEqualTo("ack");
        }
    }

    @Test
    @DisplayName("a layer whose place only a default value of the project types names can be deleted")
    void defaultValuesKeepNoLayer() {
        final String map = this.village(List.of());
        this.types(map + "#" + CAMP);

        final HttpTestClient.Answer dropped = this.dropLayers(map);

        assertThat(dropped.status()).as(dropped.body()).isEqualTo(200);
        assertThat(this.layers(map)).isEmpty();
    }

    /**
     * Creates project types whose class {@code door} names a place as a default value.
     *
     * @param target the place
     * @return the document's id
     */
    @NotNull
    private String types(@NotNull final String target) {
        final HttpTestClient.Answer created = this.olga.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "core.map", "type", "types", "name", "Types")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String types = created.tree().get("summary").get("id").stringValue();
        final ObjectNode content = (ObjectNode) this.olga.send("GET", this.project + "/documents/" + types, null)
                .tree().get("content").deepCopy();
        content.set("types", MAPPER.readTree("[{\"id\":1,\"name\":\"door\",\"type\":\"class\",\"useAs\":"
                + "[\"object\"],\"members\":[{\"name\":\"opens\",\"type\":\"string\",\"value\":{\"kind\":\"string\","
                + "\"text\":\"" + target + "\",\"members\":[],\"items\":[]},\"unknown\":[]}],\"values\":[],"
                + "\"unknown\":[]}]"));
        this.replace(types, content.toString(), 1);
        return types;
    }

    @Test
    @DisplayName("an object of another map whose property names a place keeps the place from a live delete")
    void guardsPlacesOtherMapsName() throws Exception {
        final String village = this.village(List.of());
        final String target = village + "#" + CAMP;
        final String road = this.road(null, "{\"name\":\"walks\",\"value\":\"" + target + "\"}");

        final JsonNode uses = this.mira.send("GET", this.project + "/references/uses?kind=core.map/location&target="
                + village + "%23" + CAMP, null).tree();
        assertThat(uses.path("inUse").asBoolean()).as(uses.toString()).isTrue();
        assertThat(uses.path("documents").get(0).path("id").asString()).isEqualTo(road);
        try (LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            miras.subscribe(this.projectId, village, null, null);
            final JsonNode refused = miras.op(village, "objects.delete", "{\"part\":\"objects\",\"layer\":\""
                    + LAYER + "\",\"id\":\"" + CAMP + "\"}");
            assertThat(refused.path("t").asString()).as(refused.toString()).isEqualTo("nack");
            assertThat(refused.path("reason").asString()).isEqualTo("in-use");
        }
    }

    @Test
    @DisplayName("an object whose property, nested or not, names a place on its own map keeps it until it lets go")
    void guardsPlacesTheSameMapNames() throws Exception {
        final String map = this.village(List.of());
        final String target = map + "#" + CAMP;
        try (LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            miras.subscribe(this.projectId, map, null, null);
            final JsonNode created = miras.op(map, "objects.create", "{\"part\":\"objects\",\"layer\":\"" + LAYER
                    + "\",\"id\":\"" + SIGN + "\",\"object\":{\"x\":10.0,\"y\":10.0,\"order\":\"00001\","
                    + "\"shape\":\"point\",\"properties\":[{\"name\":\"route\",\"type\":\"class\","
                    + "\"propertyType\":\"Route\",\"members\":[{\"name\":\"end\",\"value\":\"" + target
                    + "\"}]}]}}");
            assertThat(created.path("t").asString()).as(created.toString()).isEqualTo("ack");

            assertThat(this.mira.send("GET", this.project + "/references/uses?kind=core.map/location&target=" + map
                    + "%23" + CAMP, null).tree().path("documents").get(0).path("id").asString()).isEqualTo(map);
            final JsonNode refused = miras.op(map, "objects.delete", "{\"part\":\"objects\",\"layer\":\""
                    + LAYER + "\",\"id\":\"" + CAMP + "\"}");
            assertThat(refused.path("reason").asString()).as(refused.toString()).isEqualTo("in-use");

            final JsonNode released = miras.op(map, "objects.update", "{\"part\":\"objects\",\"layer\":\""
                    + LAYER + "\",\"id\":\"" + SIGN + "\",\"changes\":{\"properties\":[]}}");
            assertThat(released.path("t").asString()).as(released.toString()).isEqualTo("ack");
            final JsonNode deleted = miras.op(map, "objects.delete", "{\"part\":\"objects\",\"layer\":\""
                    + LAYER + "\",\"id\":\"" + CAMP + "\"}");
            assertThat(deleted.path("t").asString()).as(deleted.toString()).isEqualTo("ack");
        }
    }

    @Test
    @DisplayName("a selection deleted together deletes places it names itself: itself, one way or both ways round")
    void deletesPlacesNamedWithinTheDeletion() throws Exception {
        final String map = this.village(List.of());
        final String self = "019a0000-0000-7000-8000-0000000000a1";
        final String first = "019a0000-0000-7000-8000-0000000000a2";
        final String second = "019a0000-0000-7000-8000-0000000000a3";
        try (LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            miras.subscribe(this.projectId, map, null, null);
            this.pointing(miras, map, self, map + "#" + self);
            this.pointing(miras, map, first, map + "#" + second);
            this.pointing(miras, map, second, map + "#" + first);

            assertThat(this.delete(miras, map, self, List.of()).path("t").asString()).as("names only itself")
                    .isEqualTo("ack");
            assertThat(this.delete(miras, map, second, List.of()).path("reason").asString())
                    .as("the first still names it and stays").isEqualTo("in-use");
            assertThat(this.delete(miras, map, second, List.of(first)).path("t").asString())
                    .as("the first leaves with it").isEqualTo("ack");
            assertThat(this.delete(miras, map, first, List.of(second)).path("t").asString()).isEqualTo("ack");

            this.pointing(miras, map, first, map + "#" + CAMP);
            assertThat(this.delete(miras, map, CAMP, List.of(first, second)).path("t").asString())
                    .as("a referrer named as leaving counts as gone").isEqualTo("ack");
        }
    }

    /**
     * Creates a point on the village's layer whose property {@code goes} names a place.
     *
     * @param socket the live socket
     * @param map    the village's id
     * @param id     the point's stable id
     * @param target the place, {@code <map>#<object>}
     * @throws Exception if the socket fails
     */
    private void pointing(@NotNull final LiveSocket socket,
                          @NotNull final String map,
                          @NotNull final String id,
                          @NotNull final String target) throws Exception {
        final JsonNode created = socket.op(map, "objects.create", "{\"part\":\"objects\",\"layer\":\"" + LAYER
                + "\",\"id\":\"" + id + "\",\"object\":{\"x\":10.0,\"y\":10.0,\"order\":\"00001\","
                + "\"shape\":\"point\",\"properties\":[{\"name\":\"goes\",\"value\":\"" + target + "\"}]}}");
        assertThat(created.path("t").asString()).as(created.toString()).isEqualTo("ack");
    }

    /**
     * Deletes an object of the village's layer live.
     *
     * @param socket  the live socket
     * @param map     the village's id
     * @param id      the object's stable id
     * @param leaving the other objects the same deletion removes
     * @return the answer
     * @throws Exception if the socket fails
     */
    @NotNull
    private JsonNode delete(@NotNull final LiveSocket socket,
                            @NotNull final String map,
                            @NotNull final String id,
                            @NotNull final List<String> leaving) throws Exception {
        return socket.op(map, "objects.delete", "{\"part\":\"objects\",\"layer\":\"" + LAYER + "\",\"id\":\""
                + id + "\",\"with\":" + MAPPER.writeValueAsString(leaving) + "}");
    }

    @Test
    @DisplayName("a layer whose objects a visible document uses stays, names the document, and goes once let go of")
    void guardsLayersWithUsedLocations() throws Exception {
        final String map = this.village(List.of());
        final String schedule = this.schedule(null, map);
        final String uses = this.project + "/documents/" + map + "/parts/layer-uses?kind=objects&layer=" + LAYER;

        final JsonNode used = this.vic.send("GET", uses, null).tree();
        assertThat(used.path("inUse").asBoolean()).as(used.toString()).isTrue();
        assertThat(used.path("documents")).hasSize(1);
        assertThat(used.path("documents").get(0).path("id").asString()).isEqualTo(schedule);

        final HttpTestClient.Answer refused = this.dropLayers(map);
        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.tree().path("type").asString()).isEqualTo("urn:parison:problem:edit-refused");
        assertThat(refused.tree().path("documents").get(0).path("id").asString()).isEqualTo(schedule);
        assertThat(this.layers(map)).as("nothing is stored").hasSize(1);

        this.replace(schedule, "{\"name\":\"Day\",\"places\":[]}", 1);
        assertThat(this.mira.send("GET", uses, null).tree().path("inUse").asBoolean()).isFalse();
        final HttpTestClient.Answer dropped = this.dropLayers(map);
        assertThat(dropped.status()).as(dropped.body()).isEqualTo(200);
        assertThat(this.layers(map)).isEmpty();
    }

    @Test
    @DisplayName("a refused head names every layer that has to stay, with who uses it, and no layer that may go")
    void namesTheLayersThatStay() throws Exception {
        final String map = this.village(List.of());
        final String schedule = this.schedule(null, map);
        final ObjectNode content = (ObjectNode) this.olga.send("GET", this.project + "/documents/" + map, null)
                .tree().get("content").deepCopy();
        final ArrayNode layers = (ArrayNode) content.path("head").path("layers");
        final ObjectNode signs = (ObjectNode) layers.get(0).deepCopy();
        layers.add(signs.put("id", ROAD_LAYER).put("tmxId", 2).put("name", "Signs"));
        layers.add(signs.deepCopy().put("id", WALKER).put("tmxId", 3).put("name", "Unused"));
        ((ObjectNode) content.get("head")).put("nextLayerId", 4).put("nextObjectId", 3);
        final ObjectNode parts = (ObjectNode) content.get("parts");
        // The sign is named by Camp alone, on the layer that the schedule keeps.
        ((ArrayNode) parts.path("objects/" + LAYER + "/0,0").path(CAMP).path("properties")).add(MAPPER.readTree(
                "{\"name\":\"goes\",\"value\":\"" + map + "#" + SIGN + "\"}"));
        parts.putObject("objects/" + ROAD_LAYER + "/0,0").set(SIGN, MAPPER.readTree("{\"x\":1.0,\"y\":1.0,\"tmxId\":2,"
                + "\"order\":\"00000\",\"name\":\"Sign\",\"shape\":\"point\",\"properties\":[]}"));
        this.replace(map, content.toString(), 1);

        final JsonNode refused = this.dropLayers(map).tree();

        assertThat(refused.path("type").asString()).isEqualTo("urn:parison:problem:edit-refused");
        assertThat(refused.path("detail").asString()).contains("Day");
        final Map<String, List<String>> users = new LinkedHashMap<>();
        refused.path("usedLayers").forEach(layer -> {
            assertThat(layer.path("kind").asString()).isEqualTo("objects");
            final List<String> documents = new ArrayList<>();
            layer.path("documents").forEach(document -> documents.add(document.path("id").asString()));
            users.put(layer.path("layer").asString(), documents);
        });
        assertThat(users).as(refused.toString()).containsOnly(Map.entry(LAYER, List.of(schedule)),
                Map.entry(ROAD_LAYER, List.of(map)));
        assertThat(this.layers(map)).as("nothing is stored").hasSize(3);
    }

    @Test
    @DisplayName("references within a layer, from hidden documents and from the trash do not keep the layer")
    void layersGoWithReferencesOfTheirOwnOrUnseen() throws Exception {
        final String map = this.village(List.of());
        try (LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            miras.subscribe(this.projectId, map, null, null);
            this.pointing(miras, map, SIGN, map + "#" + CAMP);
        }
        final String folder = this.olga.send("POST", this.project + "/folders", HttpTestClient.json(Map.of(
                "name", "Secret"))).tree().get("id").stringValue();
        this.schedule(folder, map);
        this.restrict(folder);
        final String trashed = this.schedule(null, map);
        assertThat(this.olga.send("DELETE", this.project + "/documents/" + trashed + "?version="
                + this.version(trashed), null).status()).isBetween(200, 204);

        assertThat(this.mira.send("GET", this.project + "/documents/" + map + "/parts/layer-uses?kind=objects&layer="
                + LAYER, null).tree().path("inUse").asBoolean()).isFalse();
        final HttpTestClient.Answer dropped = this.dropLayers(map);
        assertThat(dropped.status()).as(dropped.body()).isEqualTo(200);
        assertThat(this.layers(map)).isEmpty();
    }

    @Test
    @DisplayName("the uses of layers are asked by members, for a known object kind and one layer or more")
    void layerUsesRefuseWhatTheyCannotAnswer() {
        final String map = this.village(List.of());
        final String path = this.project + "/documents/" + map + "/parts/layer-uses";

        assertThat(this.vic.send("GET", path + "?kind=nothing&layer=" + LAYER, null).status()).isEqualTo(422);
        assertThat(this.vic.send("GET", path + "?kind=objects", null).status()).isBetween(400, 422);
        assertThat(this.vic.send("GET", this.project + "/documents/" + UUID.randomUUID()
                + "/parts/layer-uses?kind=objects&layer=" + LAYER, null).status()).isEqualTo(404);
    }

    /**
     * Saves the village's head without any layer, as Mira.
     *
     * @param map the village's id
     * @return the server's answer
     */
    @NotNull
    private HttpTestClient.Answer dropLayers(@NotNull final String map) {
        final JsonNode read = this.head(map);
        final ObjectNode head = (ObjectNode) read.path("head").path("content").deepCopy();
        head.putArray("layers");
        return this.mira.send("PATCH", this.project + "/documents/" + map + "/parts", HttpTestClient.json(Map.of(
                "dataVersion", read.path("dataVersion").intValue(), "head", Map.of("baseRevision", read.path("head")
                        .path("revision").longValue(), "content", head), "parts", List.of())));
    }

    /**
     * Reads the village's layers as stored.
     *
     * @param map the village's id
     * @return the layers
     */
    @NotNull
    private JsonNode layers(@NotNull final String map) {
        return this.head(map).path("head").path("content").path("layers");
    }

    /**
     * Reads the village's head with its revision and data version.
     *
     * @param map the village's id
     * @return the server's answer
     */
    @NotNull
    private JsonNode head(@NotNull final String map) {
        final HttpTestClient.Answer read = this.mira.send("POST", this.project + "/documents/" + map + "/parts/read",
                HttpTestClient.json(Map.of("keys", List.of("objects/" + LAYER + "/0,0"), "head", true)));
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree();
    }

    @Test
    @DisplayName("a location only a document in the trash refers to is deleted like any other object")
    void trashedUsesDoNotGuard() throws Exception {
        final String map = this.village(List.of());
        final String folder = this.olga.send("POST", this.project + "/folders", HttpTestClient.json(Map.of(
                "name", "Old"))).tree().get("id").stringValue();
        this.schedule(folder, map);
        final HttpTestClient.Answer trashed = this.olga.send("DELETE", this.project + "/folders/" + folder
                + "?mode=EVERYTHING&version=0", null);
        assertThat(trashed.status()).as(trashed.body()).isEqualTo(200);

        try (LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            miras.subscribe(this.projectId, map, null, null);
            final JsonNode deleted = miras.op(map, "objects.delete", "{\"part\":\"objects\",\"layer\":\"" + LAYER
                    + "\",\"id\":\"" + CAMP + "\"}");
            assertThat(deleted.path("t").asString()).as(deleted.toString()).isEqualTo("ack");
        }
    }

    @Test
    @DisplayName("a person outside the project reads no described contributions")
    void outsidersReadNoContributions() {
        final String run = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient stranger = new HttpTestClient(this.port).loginAsAdministrator()
                .createUser(this.port, "sam" + run);

        assertThat(stranger.send("GET", this.project + "/extensions/core.map/object-kinds@1", null).status())
                .isEqualTo(404);
    }

    @Test
    @DisplayName("a format run by a person who cannot see the map reads its places as missing through the service")
    void formatsSeeOnlyWhatThePersonSees() {
        final String folder = this.olga.send("POST", this.project + "/folders", HttpTestClient.json(Map.of(
                "name", "Secret"))).tree().get("id").stringValue();
        final String map = this.village(folder, List.of());
        this.schedule(null, map);
        this.restrict(folder);
        final String body = "{\"profile\":{\"" + MapContributorFixture.ID + ":schedule\":[\"places\"]}}";

        final Map<String, byte[]> olgas = unzip(this.olga.download("POST", this.project + "/export", body).body());
        final Map<String, byte[]> miras = unzip(this.mira.download("POST", this.project + "/export", body).body());

        assertThat(text(olgas.get("Day.places"))).isEqualTo(map + "#" + CAMP + "\tCamp\t6,6\tproblems:1\n");
        assertThat(text(miras.get("Day.places"))).isEqualTo(map + "#" + CAMP + "\tmissing\t-\tproblems:0\n");
    }

    @Test
    @DisplayName("a location only a document hidden from the person refers to is deleted like any other object")
    void hiddenUsesDoNotGuard() throws Exception {
        final String map = this.village(List.of());
        final String folder = this.olga.send("POST", this.project + "/folders", HttpTestClient.json(Map.of(
                "name", "Secret"))).tree().get("id").stringValue();
        this.schedule(folder, map);
        this.restrict(folder);

        assertThat(this.mira.send("GET", this.project + "/references/uses?kind=core.map/location&target=" + map
                + "%23" + CAMP, null).tree().path("inUse").asBoolean()).isFalse();
        try (LiveSocket miras = LiveSocket.open(this.mira, this.port)) {
            miras.subscribe(this.projectId, map, null, null);
            final JsonNode deleted = miras.op(map, "objects.delete", "{\"part\":\"objects\",\"layer\":\"" + LAYER
                    + "\",\"id\":\"" + CAMP + "\"}");
            assertThat(deleted.path("t").asString()).as(deleted.toString()).isEqualTo("ack");
        }
    }

    @Test
    @DisplayName("a format reads locations and problems through the Maps service; a deleted map leaves them missing")
    void formatsReadMapsThroughTheService() {
        final String map = this.village(List.of());
        this.schedule(null, map);
        final String body = "{\"profile\":{\"" + MapContributorFixture.ID + ":schedule\":[\"places\"]}}";

        final Map<String, byte[]> exported = unzip(this.olga.download("POST",
                this.project + "/export", body).body());
        assertThat(text(exported.get("Day.places"))).isEqualTo(map + "#" + CAMP + "\tCamp\t6,6\tproblems:1\n");

        final long read = this.olga.send("GET", this.project + "/documents/" + map + "?open=false", null).tree()
                .get("summary").get("version").longValue();
        assertThat(this.olga.send("DELETE", this.project + "/documents/" + map + "?version=" + read, null).status())
                .isEqualTo(200);

        assertThat(this.olga.send("GET", this.project + "/references/uses?kind=core.map/location&target=" + map
                + "%23" + CAMP, null).tree().path("inUse").asBoolean()).as("the schedule still names the place")
                .isTrue();
        final Map<String, byte[]> after = unzip(this.olga.download("POST",
                this.project + "/export", body).body());
        assertThat(text(after.get("Day.places"))).isEqualTo(map + "#" + CAMP + "\tmissing\t-\tproblems:0\n");
    }

    @Test
    @DisplayName("a payload on a map object migrates for reads with its contributor's fixes and passes through alone")
    void migratesAndKeepsPayloads() {
        assertThat(this.olga.send("DELETE", this.project + "/modules/" + MapContributorFixture.ID, null).status())
                .isEqualTo(204);
        final String map = this.village(List.of(SPOT_V1, GONE));
        final long stored = this.version(map);

        assertThat(this.payloads(map)).as("kept untouched while the contributor is off")
                .isEqualTo("[" + SPOT_V1 + "," + GONE + "]");
        assertThat(this.partPayloads(map)).isEqualTo("[" + SPOT_V1 + "," + GONE + "]");

        assertThat(this.olga.send("PUT", this.project + "/modules/" + MapContributorFixture.ID, null).status())
                .isEqualTo(200);

        assertThat(this.payloads(map)).isEqualTo("[" + SPOT_V2 + "," + GONE + "]");
        assertThat(this.partPayloads(map)).isEqualTo("[" + SPOT_V2 + "," + GONE + "]");
        assertThat(this.version(map)).as("a read never writes").isEqualTo(stored);
        final Map<String, byte[]> tmx = unzip(this.olga.download("POST", this.project + "/export",
                "{\"profile\":{\"core.map:map\":[\"tmx\"]}}").body());
        assertThat(text(tmx.get("Village.tmx"))).as("Tiled's file carries no payloads").contains("name=\"Camp\"")
                .doesNotContain("$payload");
    }

    @Test
    @DisplayName("a read of many parts with payloads asks once per module whether the project uses it")
    void readsPayloadPartsWithOneQuestionPerModule() {
        assertThat(this.olga.send("DELETE", this.project + "/modules/" + MapContributorFixture.ID, null).status())
                .isEqualTo(204);
        final String map = this.village(List.of(SPOT_V1, GONE));
        final ObjectNode content = (ObjectNode) this.olga.send("GET", this.project + "/documents/" + map, null)
                .tree().get("content").deepCopy();
        final ObjectNode parts = (ObjectNode) content.get("parts");
        final JsonNode camp = parts.path("objects/" + LAYER + "/0,0").path(CAMP);
        final List<String> keys = new java.util.ArrayList<>(List.of("objects/" + LAYER + "/0,0"));
        for (int bucket = 1; bucket <= 4; bucket++) {
            final ObjectNode copy = (ObjectNode) camp.deepCopy();
            copy.put("x", 100.0 + 512 * bucket);
            copy.put("order", "0000" + bucket);
            parts.putObject("objects/" + LAYER + "/" + bucket + ",0").set("019a0000-0000-7000-8000-0000000000f"
                    + bucket, copy);
            keys.add("objects/" + LAYER + "/" + bucket + ",0");
        }
        this.replace(map, content.toString(), 1);
        assertThat(this.olga.send("PUT", this.project + "/modules/" + MapContributorFixture.ID, null).status())
                .isEqualTo(200);
        Mockito.clearInvocations(this.projects);

        final HttpTestClient.Answer read = this.olga.send("POST", this.project + "/documents/" + map + "/parts/read",
                HttpTestClient.json(Map.of("keys", keys, "head", false)));

        assertThat(read.status()).as(read.body()).isEqualTo(200);
        assertThat(read.tree().path("parts").size()).isEqualTo(5);
        assertThat(read.tree().path("parts").get(4).toString()).as("migrated for the answer").contains(SPOT_V2);
        Mockito.verify(this.projects, Mockito.atMost(2)).uses(Mockito.any(), Mockito.anyString());
    }

    /**
     * Creates the village with the object Camp.
     *
     * @param payloads the payloads Camp keeps, as stored JSON
     * @return the map's id
     */
    @NotNull
    private String village(@NotNull final List<String> payloads) {
        return this.village(null, payloads);
    }

    /**
     * Creates the village with the object Camp in a folder.
     *
     * @param folder   the folder, or {@code null} for the top
     * @param payloads the payloads Camp keeps, as stored JSON
     * @return the map's id
     */
    @NotNull
    private String village(@Nullable final String folder, @NotNull final List<String> payloads) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", "core.map");
        body.put("type", "map");
        body.put("name", "Village");
        body.put("folder", folder);
        final HttpTestClient.Answer created = this.olga.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String map = created.tree().get("summary").get("id").stringValue();
        final ObjectNode content = (ObjectNode) this.olga.send("GET", this.project + "/documents/" + map, null)
                .tree().get("content").deepCopy();
        final ObjectNode head = (ObjectNode) content.get("head");
        head.set("layers", MAPPER.readTree("[{\"id\":\"" + LAYER + "\",\"tmxId\":1,\"kind\":\"OBJECTS\",\"name\":"
                + "\"Places\",\"className\":\"\",\"width\":0,\"height\":0,\"visible\":true,\"locked\":false,"
                + "\"opacity\":1.0,\"offsetX\":0.0,\"offsetY\":0.0,\"parallaxX\":1.0,\"parallaxY\":1.0,"
                + "\"properties\":[],\"repeatX\":false,\"repeatY\":false,\"layers\":[]}]"));
        head.put("nextLayerId", 2);
        head.put("nextObjectId", 2);
        final ObjectNode camp = (ObjectNode) MAPPER.readTree("{\"x\":100.0,\"y\":100.0,\"tmxId\":1,\"order\":"
                + "\"00000\",\"name\":\"Camp\",\"type\":\"npc_spot\",\"shape\":\"point\",\"properties\":[{\"name\":"
                + "\"face\",\"value\":\"sideways\"}]}");
        if (!payloads.isEmpty()) {
            final ArrayNode list = camp.putArray("payloads");
            payloads.forEach(payload -> list.add(MAPPER.readTree(payload)));
        }
        final ObjectNode parts = content.putObject("parts");
        parts.putObject("objects/" + LAYER + "/0,0").set(CAMP, camp);
        this.replace(map, content.toString(), 1);
        return map;
    }

    /**
     * Creates the map Road with one object layer and the object Walker, which keeps one property.
     *
     * @param folder   the folder, or {@code null} for the top
     * @param property Walker's property as stored JSON
     * @return the road's id
     */
    @NotNull
    private String road(@Nullable final String folder, @NotNull final String property) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", "core.map");
        body.put("type", "map");
        body.put("name", "Road");
        body.put("folder", folder);
        final HttpTestClient.Answer created = this.olga.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String road = created.tree().get("summary").get("id").stringValue();
        final ObjectNode content = (ObjectNode) this.olga.send("GET", this.project + "/documents/" + road, null)
                .tree().get("content").deepCopy();
        final ObjectNode head = (ObjectNode) content.get("head");
        head.set("layers", MAPPER.readTree("[{\"id\":\"" + ROAD_LAYER + "\",\"tmxId\":1,\"kind\":\"OBJECTS\","
                + "\"name\":\"Walkers\",\"className\":\"\",\"width\":0,\"height\":0,\"visible\":true,"
                + "\"locked\":false,\"opacity\":1.0,\"offsetX\":0.0,\"offsetY\":0.0,\"parallaxX\":1.0,"
                + "\"parallaxY\":1.0,\"properties\":[],\"repeatX\":false,\"repeatY\":false,\"layers\":[]}]"));
        head.put("nextLayerId", 2);
        head.put("nextObjectId", 2);
        content.putObject("parts").putObject("objects/" + ROAD_LAYER + "/0,0").set(WALKER, MAPPER.readTree(
                "{\"x\":10.0,\"y\":10.0,\"tmxId\":1,\"order\":\"00000\",\"name\":\"Walker\",\"shape\":"
                + "\"point\",\"properties\":[" + property + "]}"));
        this.replace(road, content.toString(), 1);
        return road;
    }

    /**
     * Creates the schedule Day, which names Camp as its place.
     *
     * @param folder the folder, or {@code null} for the top
     * @param map    the village's id
     * @return the schedule's id
     */
    @NotNull
    private String schedule(@Nullable final String folder, @NotNull final String map) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", MapContributorFixture.ID);
        body.put("type", "schedule");
        body.put("name", "Day");
        body.put("folder", folder);
        final HttpTestClient.Answer created = this.olga.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String schedule = created.tree().get("summary").get("id").stringValue();
        this.replace(schedule, "{\"name\":\"Day\",\"places\":[{\"map\":{\"document\":\"" + map + "\"},\"object\":\""
                + CAMP + "\"}]}", 1);
        return schedule;
    }

    /**
     * Replaces the content of a document.
     *
     * @param document    the document's id
     * @param content     the new content
     * @param dataVersion the data version of the content
     */
    private void replace(@NotNull final String document, @NotNull final String content, final int dataVersion) {
        final String path = this.project + "/documents/" + document;
        final long version = this.version(document);
        final HttpTestClient.Answer saved = this.olga.send("PUT", path + "/content", "{\"dataVersion\":"
                + dataVersion + ",\"content\":" + content + ",\"version\":" + version + "}");
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Restricts who sees a folder to its owner.
     *
     * @param folder the folder's id
     */
    private void restrict(@NotNull final String folder) {
        final String path = this.project + "/folders/" + folder + "/access";
        final long version = this.olga.send("GET", path, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> access = new LinkedHashMap<>();
        access.put("view", Map.of("restricted", true, "people", List.of()));
        access.put("change", null);
        access.put("version", version);
        assertThat(this.olga.send("PUT", path, HttpTestClient.json(access)).status()).isEqualTo(200);
    }

    /**
     * Returns a document's version.
     *
     * @param document the document's id
     * @return the version
     */
    private long version(@NotNull final String document) {
        return this.olga.send("GET", this.project + "/documents/" + document, null).tree().get("summary")
                .get("version").longValue();
    }

    /**
     * Returns Camp's payloads as the whole read answers them.
     *
     * @param map the village's id
     * @return the payloads as JSON text
     */
    @NotNull
    private String payloads(@NotNull final String map) {
        return this.olga.send("GET", this.project + "/documents/" + map, null).tree().path("content").path("parts")
                .path("objects/" + LAYER + "/0,0").path(CAMP).path("payloads").toString();
    }

    /**
     * Returns Camp's payloads as a read of its part answers them.
     *
     * @param map the village's id
     * @return the payloads as JSON text
     */
    @NotNull
    private String partPayloads(@NotNull final String map) {
        final HttpTestClient.Answer read = this.olga.send("POST", this.project + "/documents/" + map + "/parts/read",
                HttpTestClient.json(Map.of("keys", List.of("objects/" + LAYER + "/0,0"), "head", false)));
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree().path("parts").get(0).path("content").path(CAMP).path("payloads").toString();
    }

    /**
     * Reads UTF-8 text.
     *
     * @param bytes the bytes, or {@code null}
     * @return the text
     */
    @NotNull
    private static String text(@Nullable final byte[] bytes) {
        assertThat(bytes).as("the file is in the archive").isNotNull();
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /**
     * Reads a ZIP.
     *
     * @param archive the ZIP bytes
     * @return the files by path
     */
    @NotNull
    private static Map<String, byte[]> unzip(@NotNull final byte[] archive) {
        final Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
            ZipEntry entry = zip.getNextEntry();
            while (entry != null) {
                entries.put(entry.getName(), entry.isDirectory() ? null : zip.readAllBytes());
                entry = zip.getNextEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return entries;
    }
}
