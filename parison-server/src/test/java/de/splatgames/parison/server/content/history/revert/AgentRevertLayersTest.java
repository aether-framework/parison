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

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.parts.PartedDocument;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.loading.MapContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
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
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that undoing an agent's work on a map never takes away a place another document still refers to, and names
 * that document instead.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(RevertAgents.Beans.class)
final class AgentRevertLayersTest {

    /**
     * The modules directory with the map contributor.
     */
    private static final Path MODULES = MapContributorFixture.modulesDirectory();

    /**
     * Reads JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Makes user names unique across the tests of the class.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The layer the agent adds.
     */
    private static final String LAYER = "019a0000-0000-7000-8000-0000000000e1";

    /**
     * The place the agent puts on it.
     */
    private static final String CAMP = "019a0000-0000-7000-8000-0000000000e2";

    /**
     * A place a person adds to the agent's layer.
     */
    private static final String WELL = "019a0000-0000-7000-8000-0000000000e3";

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * Undoes the agent's work.
     */
    @Autowired
    private AgentRevert reverts;

    /**
     * Reads and writes documents.
     */
    @Autowired
    private DocumentService documents;

    /**
     * Finds the test's person.
     */
    @Autowired
    private UserRepository users;

    /**
     * Switches agents on and off.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * Keeps the agent's connection.
     */
    @Autowired
    private InMemoryAgentConnections connections;

    /**
     * The person behind the agent.
     */
    private UserEntity olga;

    /**
     * The person's client.
     */
    private HttpTestClient client;

    /**
     * The project's path.
     */
    private String path;

    /**
     * The project.
     */
    private UUID project;

    /**
     * The map.
     */
    private UUID map;

    /**
     * The agent.
     */
    private AgentRef agent;

    /**
     * Points the server at the test modules.
     *
     * @param registry receives the property
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    /**
     * Creates a project with an empty map, and an agent of its owner that adds a layer with the place Camp.
     */
    @BeforeEach
    void setUp() {
        final String run = "l" + RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.client = new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port, "olga" + run);
        this.olga = this.users.findByUsername("olga" + run).orElseThrow();
        this.path = this.client.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Layers "
                + run))).location();
        this.project = UUID.fromString(this.path.substring(this.path.lastIndexOf('/') + 1));
        for (final String module : List.of("core.map", MapContributorFixture.ID)) {
            assertThat(this.client.send("PUT", this.path + "/modules/" + module, null).status()).isEqualTo(200);
        }
        this.map = this.create("core.map", "map", "Village");
        RevertAgents.switchAgents(this.jdbc, true);
        this.agent = RevertAgents.connect(this.connections, this.olga, this.project.toString(),
                Set.of("core.map", MapContributorFixture.ID), "Surveyor " + run);
        this.save(new Actor(this.olga, this.agent), true, CAMP, "Camp", 0L);
    }

    /**
     * Switches agents off again.
     */
    @AfterEach
    void switchAgentsOff() {
        RevertAgents.switchAgents(this.jdbc, false);
    }

    @Test
    @DisplayName("an undo leaves a map alone while someone's schedule names a place on the agent's layer, and says so")
    void keepsWhatOthersReferTo() {
        final UUID schedule = this.schedule(Actor.of(this.olga));

        final RevertPreview preview = this.preview();

        assertThat(preview.documents()).singleElement().satisfies(document -> {
            assertThat(document.documentId()).isEqualTo(this.map);
            assertThat(document.refused()).contains("“Day” still refers to");
        });
        final RevertResult result = this.run(preview);
        assertThat(result.ran()).isTrue();
        assertThat(result.documents()).singleElement().satisfies(document ->
                assertThat(document.refused()).contains("“Day”"));
        assertThat(this.layers()).hasSize(1);
        assertThat(this.bucket().has(CAMP)).isTrue();

        this.replace(Actor.of(this.olga), schedule, "{\"name\":\"Day\",\"places\":[]}");
        final RevertPreview again = this.preview();
        assertThat(again.documents()).singleElement().satisfies(document ->
                assertThat(document.refused()).isNull());
        assertThat(this.run(again).ran()).isTrue();
        assertThat(this.layers()).isEmpty();
    }

    @Test
    @DisplayName("a place the agent added to a layer that stays is kept as well while a schedule names it")
    void keepsObjects() {
        this.save(Actor.of(this.olga), false, WELL, "Well", this.revision());
        this.rename();
        this.schedule(Actor.of(this.olga));

        final RevertPreview preview = this.preview();

        assertThat(preview.documents()).singleElement().satisfies(document ->
                assertThat(document.refused()).contains("“Day” still refers to"));
        assertThat(this.run(preview).ran()).isTrue();
        assertThat(this.bucket().has(CAMP)).isTrue();
        assertThat(this.bucket().has(WELL)).isTrue();
    }

    @Test
    @DisplayName("a schedule the agent made goes in the same undo, so it keeps nothing")
    void ownDocumentsGoAlong() {
        final UUID schedule = this.schedule(new Actor(this.olga, this.agent));

        final RevertPreview preview = this.preview();

        assertThat(preview.documents()).allSatisfy(document -> assertThat(document.refused()).isNull());
        assertThat(this.run(preview).ran()).isTrue();
        assertThat(this.layers()).isEmpty();
        assertThat(this.client.send("GET", this.path + "/documents/" + schedule, null).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("a place someone else put on the agent's layer is never lost with the layer")
    void keepsObjectsOfOthers() {
        this.save(Actor.of(this.olga), false, WELL, "Well", this.revision());

        final RevertPreview preview = this.preview();
        assertThat(this.run(preview).ran()).isTrue();

        assertThat(preview.documents()).singleElement().satisfies(document -> {
            assertThat(document.refused()).isNull();
            assertThat(document.undone()).isEqualTo(1);
            assertThat(document.left()).isNotEmpty();
        });
        assertThat(this.bucket().has(CAMP)).isFalse();

        assertThat(this.bucket().path(WELL).path("name").asString()).as(preview.toString()).isEqualTo("Well");
        assertThat(this.layers()).as(preview.toString()).hasSize(1);
    }

    @Test
    @DisplayName("cells someone else painted on the agent's layer keep the layer as well")
    void keepsCellsOfOthers() {
        final int[] cells = new int[GridChunk.CELLS];
        cells[3] = 7;
        final JsonNode chunk = GridChunk.CODEC.encodeStart(JsonNodeOps.INSTANCE, GridChunk.of(cells))
                .getOrThrow(AssertionError::new);
        final DocumentContent read = this.documents.read(this.project, this.map, this.olga);
        ActingAs.call(Actor.of(this.olga), () -> this.documents.saveParts(this.project, this.map,
                new PartedDocument.Save(read.document().dataVersion(), null, List.of(new PartedDocument.PartChange(
                        "data/" + LAYER + "/0,0", chunk, 0L)), null), ContentChangeKind.EDIT, this.olga));

        assertThat(this.run(this.preview()).ran()).isTrue();

        assertThat(this.layers()).hasSize(1);
        assertThat(this.bucket().has(CAMP)).isFalse();
    }

    @Test
    @DisplayName("a group the agent added goes with the layers in it")
    void removesNestedLayers() {
        final DocumentContent read = this.documents.read(this.project, this.map, this.olga);
        final ObjectNode head = (ObjectNode) read.content().path(DocumentParts.HEAD).deepCopy();
        final ArrayNode layers = (ArrayNode) head.path("layers");
        final ObjectNode group = (ObjectNode) layers.get(0).deepCopy();
        group.put("id", "019a0000-0000-7000-8000-0000000000e4").put("tmxId", 2).put("kind", "GROUP")
                .put("name", "Group");
        final ObjectNode inner = (ObjectNode) layers.get(0).deepCopy();
        inner.put("id", "019a0000-0000-7000-8000-0000000000e5").put("tmxId", 3).put("name", "Inner");
        ((ArrayNode) group.path("layers")).add(inner);
        layers.add(group);
        ActingAs.call(new Actor(this.olga, this.agent), () -> this.documents.saveParts(this.project, this.map,
                new PartedDocument.Save(read.document().dataVersion(), new PartedDocument.HeadChange(head,
                        read.document().headRevision()), List.of(), null), ContentChangeKind.EDIT, this.olga));

        final RevertResult result = this.run(this.preview());

        assertThat(result.documents()).allSatisfy(document -> assertThat(document.refused()).isNull());
        assertThat(this.layers()).isEmpty();
    }

    /**
     * Previews the undo of everything the agent did.
     *
     * @return the preview
     */
    @NotNull
    private RevertPreview preview() {
        return this.reverts.preview(Actor.of(this.olga), new RevertScope(this.agent.connectionId(), RevertWindow.ALL,
                null));
    }

    /**
     * Runs the undo a preview shows.
     *
     * @param preview the preview
     * @return the result
     */
    @NotNull
    private RevertResult run(@NotNull final RevertPreview preview) {
        return this.reverts.run(Actor.of(this.olga), new RevertScope(this.agent.connectionId(), RevertWindow.ALL,
                null), preview.token());
    }

    /**
     * Puts a place into the first bucket of the agent's layer.
     *
     * @param actor    who does it
     * @param layer    whether the layer is added in the same save
     * @param id       the place's id
     * @param name     its name
     * @param revision the bucket's revision, 0 if it does not exist
     */
    private void save(@NotNull final Actor actor,
                      final boolean layer,
                      @NotNull final String id,
                      @NotNull final String name,
                      final long revision) {
        final DocumentContent read = this.documents.read(this.project, this.map, this.olga);
        final ObjectNode head = (ObjectNode) read.content().path(DocumentParts.HEAD).deepCopy();
        ((ArrayNode) head.path("layers")).add(MAPPER.readTree("{\"id\":\"" + LAYER + "\",\"tmxId\":1,\"kind\":"
                + "\"OBJECTS\",\"name\":\"Places\",\"className\":\"\",\"width\":0,\"height\":0,\"visible\":true,"
                + "\"locked\":false,\"opacity\":1.0,\"offsetX\":0.0,\"offsetY\":0.0,\"parallaxX\":1.0,"
                + "\"parallaxY\":1.0,\"properties\":[],\"repeatX\":false,\"repeatY\":false,\"layers\":[]}"));
        final ObjectNode bucket = (ObjectNode) this.bucket().deepCopy();
        bucket.set(id, MAPPER.readTree("{\"x\":" + (100 + bucket.size()) + ".0,\"y\":100.0,\"tmxId\":" + (bucket.size()
                + 1) + ",\"order\":\"0000" + bucket.size() + "\",\"name\":\"" + name + "\",\"shape\":\"point\"}"));
        ActingAs.call(actor, () -> this.documents.saveParts(this.project, this.map, new PartedDocument.Save(
                read.document().dataVersion(), layer ? new PartedDocument.HeadChange(head,
                read.document().headRevision()) : null, List.of(new PartedDocument.PartChange(key(), bucket,
                revision)), null), ContentChangeKind.EDIT, this.olga));
    }

    /**
     * Renames the agent's layer as the person, so an undo leaves the layer.
     */
    private void rename() {
        final DocumentContent read = this.documents.read(this.project, this.map, this.olga);
        final ObjectNode head = (ObjectNode) read.content().path(DocumentParts.HEAD).deepCopy();
        ((ObjectNode) head.path("layers").get(0)).put("name", "Olga's places");
        ActingAs.call(Actor.of(this.olga), () -> this.documents.saveParts(this.project, this.map,
                new PartedDocument.Save(read.document().dataVersion(), new PartedDocument.HeadChange(head,
                        read.document().headRevision()), List.of(), null), ContentChangeKind.EDIT, this.olga));
    }

    /**
     * Creates the schedule Day, which names Camp as its place.
     *
     * @param actor who creates it
     * @return the schedule
     */
    @NotNull
    private UUID schedule(@NotNull final Actor actor) {
        final JsonNode content = MAPPER.readTree("{\"name\":\"Day\",\"places\":[{\"map\":{\"document\":\"" + this.map
                + "\"},\"object\":\"" + CAMP + "\"}]}");
        return ActingAs.call(actor, () -> this.documents.createWithContent(this.project, null, null,
                MapContributorFixture.ID, "schedule", "Day", 1, content, this.olga).id());
    }

    /**
     * Replaces a whole document.
     *
     * @param actor   who does it
     * @param id      the document
     * @param content the new content
     */
    private void replace(@NotNull final Actor actor, @NotNull final UUID id, @NotNull final String content) {
        ActingAs.call(actor, () -> {
            final DocumentContent read = this.documents.read(this.project, id, this.olga);
            return this.documents.replace(this.project, id, MAPPER.readTree(content), read.document().dataVersion(),
                    read.document().version(), ContentChangeKind.EDIT, false, null, null, this.olga);
        });
    }

    /**
     * Creates an empty document through the API.
     *
     * @param module the module
     * @param type   the document type
     * @param name   the name
     * @return the document
     */
    @NotNull
    private UUID create(@NotNull final String module, @NotNull final String type, @NotNull final String name) {
        final HttpTestClient.Answer created = this.client.send("POST", this.path + "/documents", HttpTestClient.json(
                Map.of("module", module, "type", type, "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return UUID.fromString(created.location().substring(created.location().lastIndexOf('/') + 1));
    }

    /**
     * Reads the map's layers.
     *
     * @return the layers
     */
    @NotNull
    private JsonNode layers() {
        return this.documents.read(this.project, this.map, this.olga).content().path(DocumentParts.HEAD)
                .path("layers");
    }

    /**
     * Reads the first bucket of the agent's layer as stored.
     *
     * @return the bucket, empty if it does not exist
     */
    @NotNull
    private JsonNode bucket() {
        return this.jdbc.queryForList("select content from document_part where document_id = ? and part_key = ?",
                String.class, this.map, key()).stream().findFirst().map(MAPPER::readTree)
                .orElseGet(MAPPER::createObjectNode);
    }

    /**
     * Reads the revision of the first bucket of the agent's layer.
     *
     * @return the revision
     */
    private long revision() {
        return this.jdbc.queryForObject("select revision from document_part where document_id = ? and part_key = ?",
                Long.class, this.map, key());
    }

    /**
     * Returns the key of the first bucket of the agent's layer.
     *
     * @return the key
     */
    @NotNull
    private static String key() {
        return "objects/" + LAYER + "/0,0";
    }
}
