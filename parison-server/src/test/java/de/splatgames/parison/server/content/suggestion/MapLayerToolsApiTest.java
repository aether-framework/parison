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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.patch.PathEdit;
import de.splatgames.parison.server.content.document.patch.PathPatches;
import de.splatgames.parison.server.content.history.revert.AgentReverts;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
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
import java.time.Duration;
import java.util.ArrayList;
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
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The Map module's layer tools as an agent calls them over MCP with a signed-in connection: adding, changing and
 * removing layers is stored or suggested as the connection's mode says, a removal takes the layer's objects out of the
 * map and the agent's undo brings them back, and the generic value tool cannot drop a layer behind the module's back.
 * The agent's undo of its last run takes back that run only, and a layer whose objects another document names is not
 * removed by an agent any more than by a person's save.
 *
 * <p>The server loads the real Map module of {@link MapContributorFixture}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(MapLayerToolsApiTest.Clocks.class)
final class MapLayerToolsApiTest {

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
     * Makes single JSON values.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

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
     * The server's clock, moved forward to part one run of the agent from the next.
     */
    @Autowired
    private SettableClock clock;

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
     * Applies path edits the way the generic value tool does once its checks passed.
     */
    @Autowired
    private PathPatches patches;

    /**
     * The administrator's browser session, the owner of the project and the person behind the agent.
     */
    private HttpTestClient owner;

    /**
     * The agent's access token.
     */
    private String token;

    /**
     * The agent's connection.
     */
    private AgentConnection connection;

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
     * Creates the project with a map holding a tile layer and an object layer with a crate, and connects an agent
     * whose edits are stored at once.
     */
    @BeforeEach
    void connect() {
        // The clock stands still; each connection gets its own instant, so the newest one is this test's.
        this.clock.advance(Duration.ofSeconds(1));
        AgentSignIn.agents(this.jdbc, true, true);
        this.owner = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = UUID.randomUUID().toString().substring(0, 8);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Quarry " + run))).location();
        assertThat(this.owner.send("PUT", this.project + "/modules/core.map", null).status()).isEqualTo(200);
        this.map = this.createMap();
        this.token = new AgentSignIn(this.port).connect(this.owner).access();
        final UserEntity admin = this.users.findByUsername("admin").orElseThrow();
        this.connection = this.connections.of(admin.id()).stream()
                .filter(found -> !found.isRevoked()).reduce((first, second) ->
                        first.created().isAfter(second.created()) ? first : second).orElseThrow();
        this.mode(AgentMode.ACCEPT_ALL);
    }

    @Test
    @DisplayName("an agent adds a layer above another, then renames, hides and moves it, all stored at once")
    void addsAndChanges() {
        final JsonNode added = this.call("map__layer_add", Map.of("map", this.map, "kind", "TILES", "above",
                GROUND));
        assertThat(added.path("isError").asBoolean(false)).as(added.toString()).isFalse();
        final String id = added.path("structuredContent").path("id").asString();
        assertThat(this.layerIds()).containsExactly(GROUND, id, PROPS);
        assertThat(this.head().path("nextLayerId").asInt()).isEqualTo(4);

        final JsonNode changed = this.call("map__layers_change", Map.of("map", this.map, "changes", List.of(
                Map.of("layer", id, "name", "Paths", "visible", false, "moveAbove", PROPS))));
        assertThat(changed.path("isError").asBoolean(false)).as(changed.toString()).isFalse();
        assertThat(changed.path("structuredContent").path("changed").asInt()).isEqualTo(1);
        assertThat(this.layerIds()).containsExactly(GROUND, PROPS, id);
        final JsonNode layer = this.head().path("layers").get(2);
        assertThat(layer.path("name").asString()).isEqualTo("Paths");
        assertThat(layer.path("visible").asBoolean()).isFalse();
    }

    @Test
    @DisplayName("removing an object layer takes its crate out of the map, and the agent's undo brings both back")
    void removalIsUndone() {
        final JsonNode removed = this.call("map__layer_remove", Map.of("map", this.map, "layer", PROPS));
        assertThat(removed.path("isError").asBoolean(false)).as(removed.toString()).isFalse();
        assertThat(this.layerIds()).containsExactly(GROUND);
        final JsonNode read = this.call("map__objects_read", Map.of("map", this.map, "layer", PROPS, "limit", 50));
        assertThat(read.path("isError").asBoolean(false)).as("the crate left the map with its layer").isTrue();

        final String base = "/api/v1/agents/" + this.connection.id() + "/revert";
        final HttpTestClient.Answer preview = this.owner.send("POST", base + "/preview",
                HttpTestClient.json(Map.of("window", "LAST_RUN")));
        assertThat(preview.status()).as(preview.body()).isEqualTo(200);
        final HttpTestClient.Answer done = this.owner.send("POST", base, HttpTestClient.json(Map.of("window",
                "LAST_RUN", "token", preview.tree().path("token").asString())));
        assertThat(done.status()).as(done.body()).isEqualTo(200);
        assertThat(done.tree().path("ran").asBoolean()).as(done.body()).isTrue();

        assertThat(this.layerIds()).containsExactly(GROUND, PROPS);
        final JsonNode back = this.call("map__objects_read", Map.of("map", this.map, "layer", PROPS, "limit", 50));
        assertThat(back.path("isError").asBoolean(false)).as(back.toString()).isFalse();
        assertThat(back.path("structuredContent").path("objects").get(0).path("id").asString()).isEqualTo(CRATE);
    }

    @Test
    @DisplayName("in suggestion mode a removal waits as a suggestion, and accepting it removes the layer")
    void removalSuggested() {
        this.mode(AgentMode.SUGGEST_FIRST);
        final JsonNode removed = this.call("map__layer_remove", Map.of("map", this.map, "layer", PROPS));
        assertThat(removed.path("isError").asBoolean(false)).as(removed.toString()).isFalse();
        assertThat(this.layerIds()).as("a suggestion removes nothing yet").containsExactly(GROUND, PROPS);

        final HttpTestClient.Answer listed = this.owner.send("GET", this.project + "/documents/" + this.map
                + "/suggestions", null);
        assertThat(listed.status()).as(listed.body()).isEqualTo(200);
        assertThat(listed.tree().size()).as(listed.body()).isEqualTo(1);
        final HttpTestClient.Answer accepted = this.owner.send("POST", this.project + "/suggestions/"
                + listed.tree().get(0).path("id").asString() + "/accept", null);
        assertThat(accepted.status()).as(accepted.body()).isEqualTo(200);
        assertThat(accepted.tree().path("status").asString()).as(accepted.body()).isEqualTo("accepted");
        assertThat(this.layerIds()).containsExactly(GROUND);
    }

    @Test
    @DisplayName("undoing the agent's last run takes back the removal only, not the layer an earlier run added")
    void lastRunUndoesOnlyTheRemoval() {
        final JsonNode added = this.call("map__layer_add", Map.of("map", this.map, "kind", "TILES", "above",
                GROUND));
        assertThat(added.path("isError").asBoolean(false)).as(added.toString()).isFalse();
        final String earlier = added.path("structuredContent").path("id").asString();
        this.clock.advance(AgentReverts.RUN_GAP.plus(Duration.ofMinutes(1)));

        final JsonNode removed = this.call("map__layer_remove", Map.of("map", this.map, "layer", PROPS));
        assertThat(removed.path("isError").asBoolean(false)).as(removed.toString()).isFalse();
        assertThat(this.layerIds()).containsExactly(GROUND, earlier);

        final String base = "/api/v1/agents/" + this.connection.id() + "/revert";
        final HttpTestClient.Answer preview = this.owner.send("POST", base + "/preview",
                HttpTestClient.json(Map.of("window", "LAST_RUN")));
        assertThat(preview.status()).as(preview.body()).isEqualTo(200);
        final HttpTestClient.Answer done = this.owner.send("POST", base, HttpTestClient.json(Map.of("window",
                "LAST_RUN", "token", preview.tree().path("token").asString())));
        assertThat(done.status()).as(done.body()).isEqualTo(200);
        assertThat(done.tree().path("ran").asBoolean()).as(done.body()).isTrue();

        assertThat(this.layerIds()).as("the earlier run's layer stays, the removed layer is back")
                .containsExactly(GROUND, earlier, PROPS);
        final JsonNode back = this.call("map__objects_read", Map.of("map", this.map, "layer", PROPS, "limit", 50));
        assertThat(back.path("isError").asBoolean(false)).as(back.toString()).isFalse();
        assertThat(back.path("structuredContent").path("objects").get(0).path("id").asString()).isEqualTo(CRATE);
    }

    @Test
    @DisplayName("an object layer whose crate another document names is not removed, as the person's save is not")
    void referencedLayerStays() {
        assertThat(this.owner.send("PUT", this.project + "/modules/" + MapContributorFixture.ID, null).status())
                .isEqualTo(200);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", MapContributorFixture.ID, "type", "schedule", "name", "Day")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String schedule = created.tree().get("summary").get("id").stringValue();
        final long version = this.owner.send("GET", this.project + "/documents/" + schedule, null).tree()
                .get("summary").get("version").asLong();
        final HttpTestClient.Answer saved = this.owner.send("PUT", this.project + "/documents/" + schedule
                + "/content", "{\"dataVersion\":1,\"content\":{\"name\":\"Day\",\"places\":[{\"map\":{"
                + "\"document\":\"" + this.map + "\"},\"object\":\"" + CRATE + "\"}]},\"version\":" + version + "}");
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);

        final JsonNode refused = this.call("map__layer_remove", Map.of("map", this.map, "layer", PROPS));
        assertThat(refused.path("isError").asBoolean(false)).as(refused.toString()).isTrue();
        assertThat(refused.toString()).as("the schedule lies outside the agent's grant, so it is not named")
                .contains("may not read").doesNotContain("Day");
        assertThat(this.layerIds()).as("nothing is stored").containsExactly(GROUND, PROPS);
        final JsonNode kept = this.call("map__objects_read", Map.of("map", this.map, "layer", PROPS, "limit", 50));
        assertThat(kept.path("structuredContent").path("objects").get(0).path("id").asString()).isEqualTo(CRATE);
    }

    @Test
    @DisplayName("a locked layer is not removed, and the generic value tool cannot drop a layer from the head")
    void refusals() {
        final JsonNode locked = this.call("map__layers_change", Map.of("map", this.map, "changes", List.of(
                Map.of("layer", PROPS, "locked", true))));
        assertThat(locked.path("isError").asBoolean(false)).as(locked.toString()).isFalse();
        final JsonNode refused = this.call("map__layer_remove", Map.of("map", this.map, "layer", PROPS));
        assertThat(refused.path("isError").asBoolean(false)).as(refused.toString()).isTrue();
        assertThat(refused.toString()).contains("locked");

        final JsonNode layers = this.head().path("layers");
        final ArrayNode kept = JSON.createArrayNode();
        layers.forEach(layer -> {
            if (!layer.path("id").asString().equals(GROUND)) {
                kept.add(layer);
            }
        });
        final Map<String, Object> change = new LinkedHashMap<>();
        change.put("document", this.map);
        change.put("path", "/head/layers");
        change.put("from", layers);
        change.put("to", kept);
        final JsonNode generic = this.call("document_values_change", Map.of("changes", List.of(change)));
        assertThat(generic.path("isError").asBoolean(false)).as(generic.toString()).isTrue();
        assertThat(generic.toString()).contains("removes the layer");
        assertThat(this.layerIds()).containsExactly(GROUND, PROPS);
    }

    @Test
    @DisplayName("the generic value tool keeps a person's lock: no unlock, rename or move out of a locked group")
    void genericChangesKeepLocks() {
        final JsonNode locked = this.call("map__layers_change", Map.of("map", this.map, "changes", List.of(
                Map.of("layer", PROPS, "locked", true))));
        assertThat(locked.path("isError").asBoolean(false)).as(locked.toString()).isFalse();
        final JsonNode lockedHead = this.head();

        final JsonNode unlock = this.values("/head/layers/{" + PROPS + "}/locked", NODES.booleanNode(true),
                NODES.booleanNode(false));
        assertThat(unlock.path("isError").asBoolean(false)).as(unlock.toString()).isTrue();
        assertThat(unlock.toString()).contains("only a person unlocks");
        final JsonNode rename = this.values("/head/layers/{" + PROPS + "}/name", NODES.stringNode("Props"),
                NODES.stringNode("Crates"));
        assertThat(rename.path("isError").asBoolean(false)).as(rename.toString()).isTrue();
        assertThat(rename.toString()).contains("locked");
        assertThat(this.head()).as("nothing is stored").isEqualTo(lockedHead);
        final JsonNode hide = this.values("/head/layers/{" + PROPS + "}/visible", NODES.booleanNode(true),
                NODES.booleanNode(false));
        assertThat(hide.path("isError").asBoolean(false)).as("hiding a locked layer stays allowed: " + hide)
                .isFalse();
        assertThat(this.head().path("layers").get(1).path("visible").asBoolean()).isFalse();

        final JsonNode group = this.call("map__layer_add", Map.of("map", this.map, "kind", "GROUP"));
        assertThat(group.path("isError").asBoolean(false)).as(group.toString()).isFalse();
        final String groupId = group.path("structuredContent").path("id").asString();
        final JsonNode into = this.call("map__layers_change", Map.of("map", this.map, "changes", List.of(
                Map.of("layer", GROUND, "moveInto", groupId), Map.of("layer", groupId, "locked", true))));
        assertThat(into.path("isError").asBoolean(false)).as(into.toString()).isFalse();
        final JsonNode grouped = this.head();
        final ArrayNode outside = JSON.createArrayNode();
        grouped.path("layers").forEach(layer -> {
            final ObjectNode copy = (ObjectNode) layer.deepCopy();
            if (copy.path("id").asString().equals(groupId)) {
                copy.set("layers", JSON.createArrayNode());
            }
            outside.add(copy);
        });
        outside.insert(0, grouped.path("layers").get(grouped.path("layers").size() - 1).path("layers").get(0));
        final JsonNode out = this.values("/head/layers", grouped.path("layers"), outside);
        assertThat(out.path("isError").asBoolean(false)).as(out.toString()).isTrue();
        assertThat(out.toString()).contains("locked");
        assertThat(this.head()).as("the ground stays in the locked group").isEqualTo(grouped);
    }

    @Test
    @DisplayName("the generic value tool cannot turn a layer into another kind and so take its objects off the map")
    void kindChangeRefused() {
        final JsonNode refused = this.values("/head/layers/{" + PROPS + "}/kind", NODES.stringNode("OBJECTS"),
                NODES.stringNode("IMAGE"));
        assertThat(refused.path("isError").asBoolean(false)).as(refused.toString()).isTrue();
        assertThat(refused.toString()).contains("another kind");
        assertThat(this.head().path("layers").get(1).path("kind").asString()).isEqualTo("OBJECTS");
        final JsonNode kept = this.call("map__objects_read", Map.of("map", this.map, "layer", PROPS, "limit", 50));
        assertThat(kept.path("structuredContent").path("objects").get(0).path("id").asString()).isEqualTo(CRATE);
    }

    @Test
    @DisplayName("the generic value tool cannot turn a painted tile layer into another kind and so drop its cells")
    void paintedTilesKindChangeRefused() {
        final JsonNode painted = this.call("map__cells_paint", Map.of("map", this.map, "layer", GROUND, "cells",
                List.of(Map.of("x", 1, "y", 1, "was", 0, "value", 5))));
        assertThat(painted.path("isError").asBoolean(false)).as(painted.toString()).isFalse();
        final JsonNode before = this.head();

        final JsonNode refused = this.values("/head/layers/{" + GROUND + "}/kind", NODES.stringNode("TILES"),
                NODES.stringNode("OBJECTS"));
        assertThat(refused.path("isError").asBoolean(false)).as(refused.toString()).isTrue();
        assertThat(refused.toString()).contains("another kind");
        assertThat(this.head()).as("nothing is stored").isEqualTo(before);
        assertThat(this.head().path("layers").get(0).path("kind").asString()).isEqualTo("TILES");
    }

    @Test
    @DisplayName("the generic value tool cannot rename a layer that only the group around it locks")
    void renameInLockedGroupRefused() {
        final String groupId = this.lockGroundInGroup();
        final JsonNode grouped = this.head();

        final JsonNode rename = this.values("/head/layers/{" + groupId + "}/layers/{" + GROUND + "}/name",
                NODES.stringNode("Ground"), NODES.stringNode("Dirt"));
        assertThat(rename.path("isError").asBoolean(false)).as(rename.toString()).isTrue();
        assertThat(rename.toString()).contains("locked");
        assertThat(this.head()).as("nothing is stored").isEqualTo(grouped);
    }

    @Test
    @DisplayName("a lock set after the generic value tool checked a change still holds when the change is written")
    void lockHeldAtTheWrite() {
        final String groupId = this.lockGroundInGroup();
        final JsonNode grouped = this.head();
        final UserEntity admin = this.users.findByUsername("admin").orElseThrow();
        final Actor agent = new Actor(admin, new AgentRef(this.connection.id(), "Claude", false, "test-client",
                null));
        // The edit reaches the write without the tool's check, as one does that was checked before the lock was set.
        final PathEdit rename = new PathEdit(UUID.fromString(this.map), DocumentPath.parse("/head/layers/{" + groupId
                + "}/layers/{" + GROUND + "}/name"), NODES.stringNode("Ground"), NODES.stringNode("Dirt"));

        assertThatThrownBy(() -> ActingAs.call(agent, () -> this.patches.apply(agent, List.of(rename))))
                .isInstanceOf(ApiException.class).hasMessageContaining("locked");
        assertThat(this.head()).as("nothing is stored").isEqualTo(grouped);
        final PathEdit visible = new PathEdit(UUID.fromString(this.map), DocumentPath.parse("/head/layers/{"
                + groupId + "}/layers/{" + GROUND + "}/visible"), NODES.booleanNode(true), NODES.booleanNode(false));
        assertThat(ActingAs.call(agent, () -> this.patches.apply(agent, List.of(visible))).applied())
                .as("what the lock allows is still written").isTrue();
    }

    @Test
    @DisplayName("a layer a document outside the agent's folders uses stays, and the refusal names no such document")
    void hiddenReferenceRefused() {
        assertThat(this.owner.send("PUT", this.project + "/modules/" + MapContributorFixture.ID, null).status())
                .isEqualTo(200);
        final String maps = this.folder("Maps");
        final String hidden = this.folder("Hidden");
        this.map = this.createMap(maps);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", MapContributorFixture.ID, "type", "schedule", "name",
                        "Secret Day", "folder", hidden)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String schedule = created.tree().get("summary").get("id").stringValue();
        final long version = this.owner.send("GET", this.project + "/documents/" + schedule, null).tree()
                .get("summary").get("version").asLong();
        final HttpTestClient.Answer saved = this.owner.send("PUT", this.project + "/documents/" + schedule
                + "/content", "{\"dataVersion\":1,\"content\":{\"name\":\"Secret Day\",\"places\":[{\"map\":{"
                + "\"document\":\"" + this.map + "\"},\"object\":\"" + CRATE + "\"}]},\"version\":" + version
                + "}");
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        final UserEntity admin = this.users.findByUsername("admin").orElseThrow();
        final String projectId = this.project.substring(this.project.lastIndexOf('/') + 1);
        this.connections.change(Actor.of(admin), this.connection.id(), new ConnectionChange(null, null,
                AgentMode.ACCEPT_ALL, new ConnectionGrant(List.of(new ProjectGrant(projectId,
                        Optional.of(List.of(maps)), Optional.empty(), Map.of("core.map", new ModuleGrant(List.of(),
                                List.of(Action.READ, Action.ADD, Action.CHANGE, Action.DELETE), Map.of(), false),
                                MapContributorFixture.ID, new ModuleGrant(List.of(), List.of(Action.READ), Map.of(),
                                        false)), false)))));

        final JsonNode refused = this.call("map__layer_remove", Map.of("map", this.map, "layer", PROPS));
        assertThat(refused.path("isError").asBoolean(false)).as(refused.toString()).isTrue();
        assertThat(refused.toString()).as("the schedule lies in a folder outside the agent's grant")
                .contains("may not read").doesNotContain("Secret Day").doesNotContain(schedule)
                .doesNotContain(hidden).doesNotContain("Hidden");
        assertThat(this.layerIds()).as("nothing is stored").containsExactly(GROUND, PROPS);
        final JsonNode kept = this.call("map__objects_read", Map.of("map", this.map, "layer", PROPS, "limit", 50));
        assertThat(kept.path("structuredContent").path("objects").get(0).path("id").asString()).isEqualTo(CRATE);
    }

    /**
     * Moves the tile layer into a new group and locks the group, through the map's own tools.
     *
     * @return the group's id
     */
    @NotNull
    private String lockGroundInGroup() {
        final JsonNode group = this.call("map__layer_add", Map.of("map", this.map, "kind", "GROUP"));
        assertThat(group.path("isError").asBoolean(false)).as(group.toString()).isFalse();
        final String groupId = group.path("structuredContent").path("id").asString();
        final JsonNode into = this.call("map__layers_change", Map.of("map", this.map, "changes", List.of(
                Map.of("layer", GROUND, "moveInto", groupId), Map.of("layer", groupId, "locked", true))));
        assertThat(into.path("isError").asBoolean(false)).as(into.toString()).isFalse();
        return groupId;
    }

    /**
     * Changes one value of the map through the generic value tool.
     *
     * @param path the value's path
     * @param from the value as the agent read it
     * @param to   the new value
     * @return the call's result
     */
    @NotNull
    private JsonNode values(@NotNull final String path, @NotNull final JsonNode from, @NotNull final JsonNode to) {
        final Map<String, Object> change = new LinkedHashMap<>();
        change.put("document", this.map);
        change.put("path", path);
        change.put("from", from);
        change.put("to", to);
        return this.call("document_values_change", Map.of("changes", List.of(change)));
    }

    /**
     * Creates a folder at the top of the project.
     *
     * @param name the folder's name
     * @return the folder's id
     */
    @NotNull
    private String folder(@NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("id").stringValue();
    }

    /**
     * Sets the connection's mode, granting it the Map module in the project.
     *
     * @param mode the mode
     */
    private void mode(@NotNull final AgentMode mode) {
        final UserEntity admin = this.users.findByUsername("admin").orElseThrow();
        final String projectId = this.project.substring(this.project.lastIndexOf('/') + 1);
        this.connections.change(Actor.of(admin), this.connection.id(), new ConnectionChange(null, null, mode,
                new ConnectionGrant(List.of(new ProjectGrant(projectId, Optional.empty(), Optional.empty(),
                        Map.of("core.map", new ModuleGrant(List.of(), List.of(Action.READ, Action.ADD,
                                Action.CHANGE, Action.DELETE), Map.of(), false)), false)))));
    }

    /**
     * Creates the map: eight by eight cells of sixteen pixels, one tileset of 64 tiles, the tile layer and the object
     * layer with the crate.
     *
     * @return the map's id
     */
    @NotNull
    private String createMap() {
        return this.createMap(null);
    }

    /**
     * Creates the map as {@link #createMap()} does, in a folder.
     *
     * @param folder the folder's id, or {@code null} for the top of the project
     * @return the map's id
     */
    @NotNull
    private String createMap(@Nullable final String folder) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", "core.map");
        body.put("type", "map");
        body.put("name", "Quarry");
        body.put("folder", folder);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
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
     * @param id    the layer's id
     * @param tmxId the id Tiled shows
     * @param kind  the kind
     * @param name  the name
     * @param size  the width and height in cells, 0 for an object layer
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
     * Reads the map's head as stored.
     *
     * @return the head
     */
    @NotNull
    private JsonNode head() {
        final HttpTestClient.Answer read = this.owner.send("GET", this.project + "/documents/" + this.map, null);
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree().path("content").path("head");
    }

    /**
     * Lists the ids of the map's top layers as stored, the bottom one first.
     *
     * @return the ids
     */
    @NotNull
    private List<String> layerIds() {
        final List<String> ids = new ArrayList<>();
        this.head().path("layers").forEach(layer -> ids.add(layer.path("id").asString()));
        return ids;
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
     * Gives the server a clock the tests move forward.
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {

        /**
         * Creates the configuration.
         */
        Clocks() {
        }

        /**
         * Returns the clock every component of the server uses.
         *
         * @return the clock
         */
        @NotNull
        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }
    }
}
