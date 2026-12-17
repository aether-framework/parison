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

package de.splatgames.parison.server.content.comment.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.modules.loading.MapContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Tests comments on maps with the Map module's jar as the build made it: a region with its marks, layer and view is
 * taken, read back in one call, and refused where it breaks the module's rules.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class MapCommentApiTest {

    /**
     * The directory with the Map module's jar.
     */
    private static final Path MODULES = MapContributorFixture.modulesDirectory();

    /**
     * Numbers the projects and people of the tests.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Points the server at the directory with the module jars.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @Test
    @DisplayName("a commenter pins a region with its view to a map, and anyone who sees the map reads it in one call")
    void pinsRegions() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient owner = admin.createUser(this.port, "erik" + run);
        final HttpTestClient reviewer = admin.createUser(this.port, "rita" + run);
        final String project = owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Village " + run))).location();
        assertThat(owner.send("PUT", project + "/modules/core.map", null).status()).isEqualTo(200);
        assertThat(owner.send("PUT", project + "/members/rita" + run, HttpTestClient.json(Map.of("role",
                "COMMENTER"))).status()).isEqualTo(200);
        final Map<String, Object> document = new LinkedHashMap<>();
        document.put("module", "core.map");
        document.put("type", "map");
        document.put("name", "Sonnenbach");
        final HttpTestClient.Answer created = owner.send("POST", project + "/documents",
                HttpTestClient.json(document));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String map = created.location();
        final Map<String, Object> region = new LinkedHashMap<>();
        region.put("marks", List.of(Map.of("kind", "rect", "x", 0, "y", 180, "width", 9, "height", 24),
                Map.of("kind", "arrow", "from", List.of(810, 2887), "to", List.of(823, 2858))));
        region.put("layer", "ground");
        region.put("view", Map.of("x", 72, "y", 3072, "zoom", 2, "variants", Map.of("season", "winter"),
                "layers", List.of("ground")));
        final Map<String, Object> anchor = Map.of("$payload", "core.map:comment-region", "version", 1, "data",
                region);

        final HttpTestClient.Answer pinned = reviewer.send("POST", map + "/comments", HttpTestClient.json(Map.of(
                "body", "Not enough ground textures here.", "anchor", anchor)));
        assertThat(pinned.status()).as(pinned.body()).isEqualTo(201);
        final JsonNode open = owner.send("GET", map + "/comments", null).tree();
        final JsonNode data = open.get("threads").get(0).get("anchor").get("data");
        assertThat(data.get("marks").get(0).get("width").intValue()).isEqualTo(9);
        assertThat(data.get("marks").get(1).get("to").get(1).doubleValue()).isEqualTo(2858.0);
        assertThat(data.get("view").get("variants").get("season").stringValue()).isEqualTo("winter");
        assertThat(data.get("layer").stringValue()).isEqualTo("ground");

        final Map<String, Object> broken = new LinkedHashMap<>(region);
        broken.put("marks", List.of(Map.of("kind", "lasso", "points", List.of(List.of(0, 0), List.of(1, 1)))));
        final HttpTestClient.Answer refused = reviewer.send("POST", map + "/comments", HttpTestClient.json(Map.of(
                "body", "x", "anchor", Map.of("$payload", "core.map:comment-region", "version", 1, "data",
                        broken))));
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.detail()).contains("A lasso has at least three points");
    }
}
