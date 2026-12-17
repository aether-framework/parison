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

package de.splatgames.parison.server.content.document.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.document.persistence.ObjectNameStore;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the search over the objects of a document stored in parts: what matches, the layer filter, the limit, the
 * order, who may search and which kinds, the name index it reads and how every write keeps it, and its bounds.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ObjectSearchApiTest {

    /**
     * The directory with the jars of Translation and the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Numbers the runs, for unique names.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads and writes the database directly.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The name index's store, for its statement timeout.
     */
    @Autowired
    private ObjectNameStore names;

    /**
     * The owner of the test project.
     */
    private HttpTestClient owner;

    /**
     * A viewer of the test project.
     */
    private HttpTestClient viewer;

    /**
     * The path of the test project.
     */
    private String project;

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
        this.owner = admin.createUser(this.port, "seek" + run);
        this.viewer = admin.createUser(this.port, "look" + run);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Search " + run))).location();
        assertThat(this.owner.send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/members/look" + run, HttpTestClient.json(Map.of("role",
                "VIEWER"))).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a viewer finds objects by name in any bucket, folded, by layer and id, with what a list shows")
    void matchesNames() {
        final String canvas = this.canvas(null);
        this.store(canvas, "pins/markers/0,0", Map.of(id(2), pin("Old Well", 10, 12, null), id(1),
                pin("Gate", 20, 20, null)));
        this.store(canvas, "pins/markers/3,1", Map.of(id(3), pin("WELLSPRING", 1600, 600, null)));
        this.store(canvas, "pins/markers/1,0", Map.of(id(4), pin("Wishing well", 600, 10, null)));

        final HttpTestClient.Answer found = this.search(this.viewer, canvas, request("pins", "well", null, null));

        assertThat(found.status()).as(found.body()).isEqualTo(200);
        assertThat(ids(found.tree())).containsExactly(id(2), id(3), id(4));
        assertThat(found.tree().get("truncated").booleanValue()).isFalse();
        assertThat(found.tree().get("skipped").intValue()).isZero();
        assertThat(found.tree().get("results").get(0).toString()).isEqualTo("{\"layer\":\"markers\",\"id\":\""
                + id(2) + "\",\"name\":\"Old Well\",\"type\":null,\"displayName\":null,\"x\":10.0,\"y\":12.0}");
    }

    @Test
    @DisplayName("a display name property matches and is answered; other property values and numbers do not match")
    void matchesDisplayNames() {
        final String canvas = this.canvas(null);
        this.store(canvas, "pins/markers/0,0", Map.of(id(1), pin("chest_1", 10, 10, Map.of("title", "Golden Chest")),
                id(2), pin("Barrel", 20, 20, Map.of("loot", "golden coin")), id(3), pin("Crate 512", 30, 30,
                        Map.of("label", " ", "display_name", "Hidden crate"))));

        final JsonNode golden = this.search(this.owner, canvas, request("pins", "golden c", null, null)).tree();

        assertThat(ids(golden)).containsExactly(id(1));
        assertThat(golden.get("results").get(0).get("displayName").stringValue()).isEqualTo("Golden Chest");
        assertThat(ids(this.search(this.owner, canvas, request("pins", "hidden", null, null)).tree()))
                .containsExactly(id(3));
        assertThat(ids(this.search(this.owner, canvas, request("pins", "512", null, null)).tree()))
                .containsExactly(id(3));
        assertThat(ids(this.search(this.owner, canvas, request("pins", "10", null, null)).tree())).isEmpty();
        assertThat(ids(this.search(this.owner, canvas, request("pins", "chest 1", null, null)).tree()))
                .as("a name written for machines also matches in words").containsExactly(id(1));
    }

    @Test
    @DisplayName("quotes, umlauts, sharp s and Japanese match folded; LIKE's wildcards match only themselves")
    void matchesBeyondAscii() {
        final String canvas = this.canvas(null);
        this.store(canvas, "pins/markers/0,0", Map.of(id(1), pin("Brücke \"Nord\"", 10, 10, null),
                id(2), pin("King's 100% hall_1", 20, 20, null), id(3), pin("GROSSE STRASSE", 30, 30, null),
                id(4), pin("東京駅の出口", 40, 40, null)));
        final UUID id = UUID.fromString(canvas.substring(canvas.lastIndexOf('/') + 1));
        final long version = this.version(id);

        assertThat(ids(this.search(this.owner, canvas, request("pins", "\"nord\"", null, null)).tree()))
                .containsExactly(id(1));
        assertThat(ids(this.search(this.owner, canvas, request("pins", "BRÜ", null, null)).tree()))
                .containsExactly(id(1));
        assertThat(ids(this.search(this.owner, canvas, request("pins", "100% hall_", null, null)).tree()))
                .containsExactly(id(2));
        assertThat(ids(this.search(this.owner, canvas, request("pins", "100%%", null, null)).tree())).isEmpty();
        assertThat(ids(this.search(this.owner, canvas, request("pins", "Straße", null, null)).tree()))
                .containsExactly(id(3));
        assertThat(ids(this.search(this.owner, canvas, request("pins", "東京駅", null, null)).tree()))
                .containsExactly(id(4));
        assertThat(this.version(id)).as("a search writes nothing").isEqualTo(version);
    }

    @Test
    @DisplayName("layers limit the search, an empty list searches none, and results come layer by layer")
    void layerFilter() {
        final String canvas = this.canvas(null);
        this.store(canvas, "pins/markers/0,0", Map.of(id(1), pin("Tree", 10, 10, null)));
        this.store(canvas, "pins/forest/0,0", Map.of(id(2), pin("Tree", 10, 10, null)));
        this.store(canvas, "pins/forest.edge/0,0", Map.of(id(3), pin("Tree", 10, 10, null)));

        assertThat(ids(this.search(this.owner, canvas, request("pins", "tree", null, null)).tree()))
                .as("by layer id: forest, forest.edge, markers").containsExactly(id(2), id(3), id(1));
        assertThat(ids(this.search(this.owner, canvas, request("pins", "tree", List.of("markers", "forest",
                "forest.edge"), null)).tree())).containsExactly(id(2), id(3), id(1));
        assertThat(ids(this.search(this.owner, canvas, request("pins", "tree", List.of("markers", "forest"), null))
                .tree())).containsExactly(id(2), id(1));
        assertThat(ids(this.search(this.owner, canvas, request("pins", "tree", List.of("forest"), null)).tree()))
                .containsExactly(id(2));
        assertThat(ids(this.search(this.owner, canvas, request("pins", "tree", List.of(), null)).tree())).isEmpty();
        assertThat(this.search(this.owner, canvas, request("pins", "tree", List.of("no/layer"), null)).status())
                .isEqualTo(422);
    }

    @Test
    @DisplayName("a map of more layers than a search may name is searched whole by leaving the layers out")
    void manyLayers() {
        final String canvas = this.canvas(null);
        final List<Map<String, Object>> changes = new ArrayList<>();
        final List<String> layers = new ArrayList<>();
        for (int index = 0; index < 300; index++) {
            layers.add("l" + index);
            changes.add(change("pins/l" + index + "/0,0", Map.of(id(1), pin(index == 299 ? "Far beacon" : "Rock",
                    10, 10, null)), 0));
        }
        this.save(canvas, changes);

        final JsonNode all = this.search(this.owner, canvas, request("pins", "beacon", null, null)).tree();

        assertThat(ids(all)).containsExactly(id(1));
        assertThat(all.get("results").get(0).get("layer").stringValue()).isEqualTo("l299");
        assertThat(this.search(this.owner, canvas, request("pins", "beacon", layers.subList(0, 257), null))
                .status()).isEqualTo(422);
        assertThat(ids(this.search(this.owner, canvas, request("pins", "beacon", layers.subList(44, 300), null))
                .tree())).containsExactly(id(1));
    }

    @Test
    @DisplayName("the limit cuts the results and says so; the limit's bounds are checked")
    void limitAndTruncated() {
        final String canvas = this.canvas(null);
        final Map<String, Object> many = new LinkedHashMap<>();
        for (int index = 1; index <= 5; index++) {
            many.put(id(index), pin("Rock " + index, 10 * index, 10, null));
        }
        this.store(canvas, "pins/markers/0,0", many);

        final JsonNode three = this.search(this.owner, canvas, request("pins", "rock", null, 3)).tree();
        final JsonNode five = this.search(this.owner, canvas, request("pins", "rock", null, 5)).tree();

        assertThat(ids(three)).containsExactly(id(1), id(2), id(3));
        assertThat(three.get("truncated").booleanValue()).isTrue();
        assertThat(ids(five)).hasSize(5);
        assertThat(five.get("truncated").booleanValue()).isFalse();
        assertThat(this.search(this.owner, canvas, request("pins", "rock", null, 0)).status()).isEqualTo(422);
        assertThat(this.search(this.owner, canvas, request("pins", "rock", null, 201)).status()).isEqualTo(422);
        assertThat(this.search(this.owner, canvas, "{\"kind\":\"pins\",\"query\":\"rock\",\"limit\":\"3\"}")
                .status()).isEqualTo(422);
        assertThat(this.search(this.owner, canvas, request("pins", "r".repeat(101), null, null)).status())
                .isEqualTo(422);
        assertThat(this.search(this.owner, canvas, request("pins", "r".repeat(100), null, null)).status())
                .isEqualTo(200);
        assertThat(this.search(this.owner, canvas, request("pins", "  ", null, null)).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("a grid kind, an unknown kind and a type stored whole are refused with 422")
    void wrongKind() {
        final String canvas = this.canvas(null);

        assertThat(this.search(this.owner, canvas, request("tiles", "x", null, null)).status()).isEqualTo(422);
        assertThat(this.search(this.owner, canvas, request("nothing", "x", null, null)).status()).isEqualTo(422);
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", ContributorFixture.ID);
        body.put("type", "roster");
        body.put("name", "Whole");
        final HttpTestClient.Answer roster = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(roster.status()).as(roster.body()).isEqualTo(201);
        assertThat(this.search(this.owner, roster.location(), request("pins", "x", null, null)).status())
                .isEqualTo(422);
    }

    @Test
    @DisplayName("a canvas in a folder the person may not see is 404 for the search")
    void hiddenFolder() {
        final HttpTestClient.Answer folder = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", "Secret")));
        assertThat(folder.status()).as(folder.body()).isEqualTo(201);
        final String folderId = folder.tree().get("id").stringValue();
        final String canvas = this.canvas(folderId);
        this.store(canvas, "pins/markers/0,0", Map.of(id(1), pin("Hidden", 10, 10, null)));
        final String access = this.project + "/folders/" + folderId + "/access";
        final long version = this.owner.send("GET", access, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> restriction = new LinkedHashMap<>();
        restriction.put("view", Map.of("restricted", true, "people", List.of()));
        restriction.put("change", null);
        restriction.put("version", version);
        assertThat(this.owner.send("PUT", access, HttpTestClient.json(restriction)).status()).isEqualTo(200);

        assertThat(this.search(this.viewer, canvas, request("pins", "hidden", null, null)).status()).isEqualTo(404);
        assertThat(ids(this.search(this.owner, canvas, request("pins", "hidden", null, null)).tree()))
                .containsExactly(id(1));
    }

    @Test
    @DisplayName("the answer names the document version it was computed at, and follows every save")
    void answersVersion() {
        final String canvas = this.canvas(null);
        final JsonNode first = this.store(canvas, "pins/markers/0,0", Map.of(id(1), pin("Anvil", 10, 10, null)));
        final long revision = first.get("parts").get(0).get("revision").longValue();

        final JsonNode before = this.search(this.owner, canvas, request("pins", "anvil", null, null)).tree();
        this.save(canvas, List.of(change("pins/markers/0,0", Map.of(id(1), pin("Bellows", 10, 10, null)), revision)));
        final JsonNode after = this.search(this.owner, canvas, request("pins", "anvil", null, null)).tree();
        final JsonNode renamed = this.search(this.owner, canvas, request("pins", "bellows", null, null)).tree();

        assertThat(before.get("version").longValue()).isEqualTo(this.version(idOf(canvas)) - 1);
        assertThat(ids(after)).isEmpty();
        assertThat(ids(renamed)).containsExactly(id(1));
        assertThat(after.get("version").longValue()).isEqualTo(this.version(idOf(canvas)));
    }

    @Test
    @DisplayName("a search reads the name index alone: a bucket that no longer parses does not change the answer")
    void neverReadsBuckets() {
        final String canvas = this.canvas(null);
        this.store(canvas, "pins/markers/0,0", Map.of(id(1), pin("Lantern", 10, 10, null)));
        assertThat(ids(this.search(this.owner, canvas, request("pins", "lantern", null, null)).tree()))
                .containsExactly(id(1));

        this.jdbc.update("update document_part set content = 'no json' where document_id = ?", idOf(canvas));
        final JsonNode again = this.search(this.owner, canvas, request("pins", "lantern", null, null)).tree();

        assertThat(ids(again)).containsExactly(id(1));
        assertThat(again.get("skipped").intValue()).isZero();
    }

    @Test
    @DisplayName("a document stored before the index is indexed at its first search, skipping what it cannot read")
    void indexesEarlierDocuments() {
        final String canvas = this.canvas(null);
        this.store(canvas, "pins/markers/0,0", Map.of(id(1), pin("Signpost", 10, 10, null)));
        this.store(canvas, "pins/markers/1,0", Map.of(id(2), pin("Signal fire", 600, 10, null)));
        this.store(canvas, "pins/roads/0,0", Map.of(id(3), pin("Sign", 10, 10, null)));
        final UUID id = idOf(canvas);
        this.jdbc.update("delete from object_name where document_id = ?", id);
        this.jdbc.update("delete from object_name_indexed where document_id = ?", id);
        this.jdbc.update("update document_part set content = '[1]' where document_id = ? and part_key = ?", id,
                "pins/markers/1,0");

        final JsonNode found = this.search(this.viewer, canvas, request("pins", "sign", null, null)).tree();
        final JsonNode roads = this.search(this.viewer, canvas, request("pins", "sign", List.of("roads"), null))
                .tree();

        assertThat(ids(found)).containsExactly(id(1), id(3));
        assertThat(found.get("skipped").intValue()).isEqualTo(1);
        assertThat(roads.get("skipped").intValue()).isZero();
        assertThat(this.jdbc.queryForObject("select mark from object_name_indexed where document_id = ?",
                String.class, id)).isNotBlank();
    }

    @Test
    @DisplayName("a canvas moved to the trash takes its index along, and the undo brings it back")
    void trashAndUndo() {
        final String canvas = this.canvas(null);
        this.store(canvas, "pins/markers/0,0", Map.of(id(1), pin("Bell tower", 10, 10, null)));
        final JsonNode summary = this.owner.send("GET", canvas + "?parts=head&open=false", null).tree()
                .get("summary");

        final HttpTestClient.Answer deleted = this.owner.send("POST", this.project + "/entries/deletions",
                HttpTestClient.json(Map.of("entries", List.of(Map.of("entry", "document", "id", summary.get("id")
                        .stringValue(), "version", summary.get("version").longValue())), "force", false)));
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final UUID deletion = UUID.fromString(deleted.tree().get("deletion").stringValue());
        assertThat(this.rows("select count(*) from object_name where document_id = ?", idOf(canvas))).isZero();
        assertThat(this.rows("select count(*) from trashed_object_name where deletion_id = ?", deletion))
                .isEqualTo(1);
        assertThat(this.owner.send("POST", this.project + "/entries/deletions/" + deletion + "/undo", null).status())
                .isEqualTo(200);

        assertThat(ids(this.search(this.owner, canvas, request("pins", "bell", null, null)).tree()))
                .containsExactly(id(1));
        assertThat(this.rows("select count(*) from trashed_object_name where deletion_id = ?", deletion)).isZero();
        assertThat(this.rows("select count(*) from object_name_indexed where document_id = ?", idOf(canvas)))
                .isEqualTo(1);
    }

    @Test
    @DisplayName("a restore and a whole replace update the index like any save")
    void restoreAndReplace() {
        final String canvas = this.canvas(null);
        final JsonNode first = this.store(canvas, "pins/markers/0,0", Map.of(id(1), pin("Mill", 10, 10, null)));
        final Instant at = Instant.now();
        this.save(canvas, List.of(change("pins/markers/0,0", Map.of(id(1), pin("Bakery", 10, 10, null)),
                first.get("parts").get(0).get("revision").longValue())));

        final HttpTestClient.Answer restored = this.owner.send("POST", canvas + "/parts/restore",
                HttpTestClient.json(Map.of("at", at.toString())));
        assertThat(restored.status()).as(restored.body()).isEqualTo(200);
        assertThat(ids(this.search(this.owner, canvas, request("pins", "mill", null, null)).tree()))
                .containsExactly(id(1));

        final JsonNode whole = this.owner.send("GET", canvas, null).tree();
        final ObjectNode content = (ObjectNode) whole.get("content");
        ((ObjectNode) content.get("parts")).remove("pins/markers/0,0");
        final HttpTestClient.Answer replaced = this.owner.send("PUT", canvas + "/content?parts=replace",
                HttpTestClient.json(Map.of("content", content, "version", whole.get("summary").get("version")
                        .longValue(), "dataVersion", whole.get("summary").get("dataVersion").intValue())),
                Map.of("If-Match", "W/\"v" + whole.get("summary").get("version").longValue() + "\""));
        assertThat(replaced.status()).as(replaced.body()).isEqualTo(200);
        assertThat(ids(this.search(this.owner, canvas, request("pins", "mill", null, null)).tree())).isEmpty();
    }

    @Test
    @DisplayName("a person who searches too often is refused with 429 before any work; searches are bounded in time")
    void boundsSearches() {
        final String canvas = this.canvas(null);
        int refusedAt = -1;
        HttpTestClient.Answer refused = null;
        for (int index = 0; index < 200 && refused == null; index++) {
            final HttpTestClient.Answer answer = this.search(this.viewer, canvas, request("pins", "x", null, null));
            if (answer.status() == 429) {
                refused = answer;
                refusedAt = index;
            } else {
                assertThat(answer.status()).as(answer.body()).isEqualTo(200);
            }
        }

        assertThat(refused).as("200 searches in a row exceed 5 a second with bursts of 10").isNotNull();
        assertThat(refusedAt).isGreaterThanOrEqualTo(10);
        assertThat(refused.tree().get("detail").stringValue()).contains("searched very often");
        assertThat(this.search(this.owner, canvas, request("pins", "x", null, null)).status())
                .as("the budget is per person").isEqualTo(200);
        assertThat(this.names.searchTimeoutSeconds()).isEqualTo(ObjectNameStore.SEARCH_TIMEOUT_SECONDS);
    }

    /**
     * Counts rows.
     *
     * @param sql the count query, with one parameter
     * @param id  the parameter
     * @return the count
     */
    private int rows(@NotNull final String sql, @NotNull final UUID id) {
        final Integer count = this.jdbc.queryForObject(sql, Integer.class, id);
        return count == null ? 0 : count;
    }

    /**
     * Returns the id of a canvas from its path.
     *
     * @param canvas the canvas's path
     * @return its id
     */
    @NotNull
    private static UUID idOf(@NotNull final String canvas) {
        return UUID.fromString(canvas.substring(canvas.lastIndexOf('/') + 1));
    }

    /**
     * Describes one part of a save.
     *
     * @param key      the bucket's key
     * @param objects  the objects by id
     * @param revision the revision the change is based on
     * @return the change
     */
    @NotNull
    private static Map<String, Object> change(@NotNull final String key,
                                              @NotNull final Map<String, Object> objects,
                                              final long revision) {
        final Map<String, Object> change = new LinkedHashMap<>();
        change.put("key", key);
        change.put("content", objects);
        change.put("baseRevision", revision);
        return change;
    }

    /**
     * Saves parts of a canvas as the owner.
     *
     * @param canvas  the canvas's path
     * @param changes the changes
     * @return the answer's body
     */
    @NotNull
    private JsonNode save(@NotNull final String canvas, @NotNull final List<Map<String, Object>> changes) {
        final int dataVersion = this.owner.send("GET", canvas + "?parts=head&open=false", null).tree()
                .get("summary").get("dataVersion").intValue();
        final HttpTestClient.Answer saved = this.owner.send("PATCH", canvas + "/parts", HttpTestClient.json(Map.of(
                "dataVersion", dataVersion, "parts", changes)));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        return saved.tree();
    }

    /**
     * Creates a canvas in the test project.
     *
     * @param folder the folder's id, or {@code null} for the top
     * @return the canvas's path
     */
    @NotNull
    private String canvas(@Nullable final String folder) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", ContributorFixture.ID);
        body.put("type", "canvas");
        body.put("name", "Canvas " + RUN.incrementAndGet());
        body.put("folder", folder);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Saves one bucket of a canvas as the owner, as a new part.
     *
     * @param canvas  the canvas's path
     * @param key     the bucket's key
     * @param objects the objects by id
     * @return the answer's body
     */
    @NotNull
    private JsonNode store(@NotNull final String canvas,
                           @NotNull final String key,
                           @NotNull final Map<String, Object> objects) {
        return this.save(canvas, List.of(change(key, objects, 0)));
    }

    /**
     * Searches a canvas.
     *
     * @param client the person who searches
     * @param canvas the canvas's path
     * @param body   the request body
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer search(@NotNull final HttpTestClient client,
                                         @NotNull final String canvas,
                                         @NotNull final String body) {
        return client.send("POST", canvas + "/parts/objects/search", body);
    }

    /**
     * Returns a document's version from the database.
     *
     * @param id the document
     * @return the version
     */
    private long version(@NotNull final UUID id) {
        final Long version = this.jdbc.queryForObject("select version from document where id = ?", Long.class, id);
        assertThat(version).isNotNull();
        return version;
    }

    /**
     * Describes a search request.
     *
     * @param kind   the kind
     * @param query  the query
     * @param layers the layers, or {@code null} for every layer
     * @param limit  the limit, or {@code null} for the default
     * @return the body
     */
    @NotNull
    private static String request(@NotNull final String kind,
                                  @NotNull final String query,
                                  @Nullable final List<String> layers,
                                  @Nullable final Integer limit) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("kind", kind);
        body.put("query", query);
        if (layers != null) {
            body.put("layers", layers);
        }
        if (limit != null) {
            body.put("limit", limit);
        }
        return HttpTestClient.json(body);
    }

    /**
     * Describes a pin.
     *
     * @param name       the name
     * @param x          the anchor's x
     * @param y          the anchor's y
     * @param properties the properties, or {@code null} for none
     * @return the pin
     */
    @NotNull
    private static Map<String, Object> pin(@NotNull final String name,
                                           final int x,
                                           final int y,
                                           @Nullable final Map<String, String> properties) {
        final Map<String, Object> pin = new LinkedHashMap<>();
        pin.put("name", name);
        pin.put("x", x);
        pin.put("y", y);
        if (properties != null) {
            pin.put("properties", properties);
        }
        return pin;
    }

    /**
     * Returns the id of a numbered object.
     *
     * @param number the number, 1 to 255
     * @return the id
     */
    @NotNull
    private static String id(final int number) {
        return "019a0000-0000-7000-8000-0000000000" + String.format("%02x", number);
    }

    /**
     * Returns the ids of a search's results, in order.
     *
     * @param answer the answer
     * @return the ids
     */
    @NotNull
    private static List<String> ids(@NotNull final JsonNode answer) {
        final List<String> ids = new ArrayList<>();
        answer.get("results").forEach(result -> ids.add(result.get("id").stringValue()));
        return ids;
    }
}
