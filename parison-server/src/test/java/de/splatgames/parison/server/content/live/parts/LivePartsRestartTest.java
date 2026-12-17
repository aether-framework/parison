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
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import tools.jackson.databind.JsonNode;

/**
 * Restarts a server in the middle of a live session: what was acknowledged before the restart is stored, a client that
 * comes back with the old epoch is told to read the document again, and painting goes on.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LivePartsRestartTest {

    @Test
    @DisplayName("acknowledged strokes survive a restart, a client with the old epoch is told to resync, "
            + "and an undo that waited takes no cell a colleague changed")
    void survivesRestart() throws Exception {
        final String database = "jdbc:h2:mem:restart-" + UUID.randomUUID() + ";MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1";
        final String data = "target/test-data/restart-" + UUID.randomUUID();
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final String projectId;
        final String canvas;
        final String epoch;
        final long seq;
        final ConfigurableApplicationContext first = start(database, data);
        try {
            final int port = port(first);
            final HttpTestClient admin = new HttpTestClient(port).loginAsAdministrator();
            final HttpTestClient olga = admin.createUser(port, "olga" + run);
            admin.createUser(port, "mira" + run);
            final String project = olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                    "Restart"))).location();
            projectId = project.substring(project.lastIndexOf('/') + 1);
            olga.send("PUT", project + "/modules/" + ContributorFixture.ID, null);
            olga.send("PUT", project + "/members/mira" + run, HttpTestClient.json(Map.of("role", "EDITOR")));
            final HttpTestClient.Answer created = olga.send("POST", project + "/documents", HttpTestClient.json(
                    Map.of("module", ContributorFixture.ID, "type", "canvas", "name", "Map")));
            assertThat(created.status()).as(created.body()).isEqualTo(201);
            canvas = created.location().substring(created.location().lastIndexOf('/') + 1);
            final HttpTestClient mira = new HttpTestClient(port).login("mira" + run);
            final LiveSocket olgas = LiveSocket.open(olga, port);
            final LiveSocket miras = LiveSocket.open(mira, port);
            olgas.subscribe(projectId, canvas, null, null);
            epoch = miras.subscribe(projectId, canvas, null, null).path("epoch").asString();

            assertThat(olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"s1\","
                    + "\"cells\":[3,3,11, 70,40,12]}").path("t").asString()).isEqualTo("ack");
            assertThat(olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"s2\","
                    + "\"cells\":[5,5,20, 6,5,20, 7,5,20, 8,5,20]}").path("t").asString()).isEqualTo("ack");
            miras.nextOp(canvas);
            assertThat(miras.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"m1\","
                    + "\"cells\":[6,5,30, 7,5,0]}").path("t").asString()).isEqualTo("ack");
            assertThat(olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"cells\":[1,9,1]}")
                    .path("t").asString()).isEqualTo("ack");
            seq = miras.nextOp(canvas).path("seq").longValue();

            first.close();
            assertThat(miras.awaitClose()).isNotZero();
            olgas.awaitClose();
        } finally {
            first.close();
        }

        try (ConfigurableApplicationContext second = start(database, data)) {
            final int port = port(second);
            final HttpTestClient olga = new HttpTestClient(port).login("olga" + run);
            final HttpTestClient mira = new HttpTestClient(port).login("mira" + run);
            try (LiveSocket miras = LiveSocket.open(mira, port);
                 LiveSocket olgas = LiveSocket.open(olga, port)) {
                final JsonNode back = miras.subscribe(projectId, canvas, seq, epoch);
                assertThat(back.path("t").asString()).isEqualTo("subscribed");
                assertThat(back.path("resync").booleanValue()).as("the new server has a new epoch").isTrue();
                assertThat(back.path("epoch").asString()).isNotEqualTo(epoch);

                final JsonNode read = mira.send("POST", "/api/v1/projects/" + projectId + "/documents/" + canvas
                        + "/parts/read", HttpTestClient.json(Map.of("keys", List.of("tiles/ground/0,0",
                        "tiles/ground/2,1"), "head", true))).tree();
                assertThat(read.path("parts").size()).isEqualTo(2);
                assertThat(cell(read, "tiles/ground/0,0", 3 * 32 + 3)).isEqualTo(11);
                assertThat(cell(read, "tiles/ground/2,1", 8 * 32 + 6)).isEqualTo(12);

                olgas.subscribe(projectId, canvas, null, null);
                assertThat(olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                        + "\"cells\":[3,3,13]}").path("t").asString()).isEqualTo("ack");
                assertThat(miras.nextOp(canvas).path("data").path("cells").toString()).isEqualTo("[3,3,13]");

                // Nobody knows the writers any more: values decide, and a cell asked for as the stroke's own stays.
                final JsonNode undone = olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\","
                        + "\"stroke\":\"u2\",\"undoes\":\"s2\",\"own\":[\"s2\"],\"cells\":[5,5,0, 6,5,0, 7,5,4, 8,5,0],"
                        + "\"expect\":[20,20,20,-21]}");
                assertThat(undone.path("t").asString()).isEqualTo("ack");
                assertThat(undone.path("data").path("kept").toString()).isEqualTo("[6,5,7,5,8,5]");
                assertThat(undone.path("data").path("own").toString()).as("nobody knows")
                        .isEqualTo("[5,5,0,6,5,0,7,5,0,8,5,0]");
                final JsonNode after = mira.send("POST", "/api/v1/projects/" + projectId + "/documents/" + canvas
                        + "/parts/read", HttpTestClient.json(Map.of("keys", List.of("tiles/ground/0,0"),
                        "head", true))).tree();
                assertThat(List.of(5, 6, 7, 8)).extracting(x -> cell(after, "tiles/ground/0,0", 5 * 32 + x))
                        .containsExactly(0, 30, 0, 20);
            }
        }
    }

    /**
     * Starts a server on a free port with a named in-memory database that outlives the server.
     *
     * @param database the database URL
     * @param data     the data directory
     * @return the running server
     */
    @NotNull
    private static ConfigurableApplicationContext start(@NotNull final String database, @NotNull final String data) {
        return new SpringApplicationBuilder(ParisonServerApplication.class).profiles("test")
                .run("--server.port=0", "--spring.datasource.url=" + database, "--parison.data-directory=" + data,
                        "--parison.modules.directory=" + ContributorFixture.modulesDirectory());
    }

    /**
     * Returns the port a server listens on.
     *
     * @param context the server
     * @return the port
     */
    private static int port(@NotNull final ConfigurableApplicationContext context) {
        return Objects.requireNonNull(context.getEnvironment().getProperty("local.server.port", Integer.class));
    }

    /**
     * Returns one cell of a chunk of a read.
     *
     * @param read  the answer of a read
     * @param key   the chunk's key
     * @param index the cell's index in the chunk
     * @return the cell
     */
    private static int cell(@NotNull final JsonNode read, @NotNull final String key, final int index) {
        for (final JsonNode part : read.path("parts")) {
            if (part.path("key").asString().equals(key)) {
                return new GridChunk(part.path("content").path("cells").asString()).values()[index];
            }
        }
        throw new AssertionError("The read has no part " + key);
    }
}
