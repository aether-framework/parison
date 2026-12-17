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
import de.splatgames.parison.server.content.history.service.HistoryPruner;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Tests that a stroke's cells are only answered while the part states they are read from are exact: once the nightly
 * pruning may have thinned them, the answer is "too old", never cells computed from the wrong states.
 *
 * <p>The server runs on a {@link SettableClock}, so a day passes in a moment.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:strokeage;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1", "parison.history.prune-cron=-"})
@ActiveProfiles("test")
@Import(StrokeCellsAgeTest.Clocks.class)
final class StrokeCellsAgeTest {

    /**
     * The directory with the jars of the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The clock of the server.
     */
    @Autowired
    private SettableClock clock;

    /**
     * Prunes the history.
     */
    @Autowired
    private HistoryPruner pruner;

    /**
     * Registers the directory of the fixture modules.
     *
     * @param registry the registry
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @Test
    @DisplayName("a stroke's cells are exact while its states are, and refused as too old across a prune")
    void tooOld() throws Exception {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient olga = admin.createUser(this.port, "olga" + run);
        final String project = olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Old " + run))).location();
        final String projectId = project.substring(project.lastIndexOf('/') + 1);
        assertThat(olga.send("PUT", project + "/modules/" + ContributorFixture.ID, null).status()).isEqualTo(200);
        final HttpTestClient.Answer created = olga.send("POST", project + "/documents", HttpTestClient.json(Map.of(
                "module", ContributorFixture.ID, "type", "canvas", "name", "Old")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String canvas = created.location().substring(created.location().lastIndexOf('/') + 1);

        try (LiveSocket olgas = LiveSocket.open(olga, this.port)) {
            olgas.subscribe(projectId, canvas, null, null);
            this.clock.advance(Duration.ofSeconds(1));
            assertThat(olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":"
                    + "\"first-1\",\"cells\":[1,1,3]}").path("t").asString()).isEqualTo("ack");
            this.clock.advance(Duration.ofMinutes(1));
            olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"brush-2\","
                    + "\"cells\":[1,1,4]}");
            this.clock.advance(Duration.ofMinutes(1));
            olgas.op(canvas, "grid.set", "{\"part\":\"tiles\",\"layer\":\"ground\",\"stroke\":\"later-3\","
                    + "\"cells\":[1,1,5]}");
        }
        final String strokes = project + "/documents/" + canvas + "/history/strokes";
        String brush = null;
        for (final JsonNode stroke : olga.send("GET", strokes, null).tree()) {
            if ("brush-2".equals(stroke.path("stroke").asString())) {
                brush = stroke.path("id").asString();
            }
        }
        assertThat(brush).isNotNull();
        final HttpTestClient.Answer fresh = olga.send("GET", strokes + "/" + brush + "/cells", null);
        assertThat(fresh.status()).as(fresh.body()).isEqualTo(200);
        assertThat(fresh.tree().path("cells").toString()).isEqualTo("[1,1,3,4]");

        this.clock.advance(Duration.ofDays(1));
        this.pruner.prune();
        final HttpTestClient.Answer old = olga.send("GET", strokes + "/" + brush + "/cells", null);
        assertThat(old.status()).as("thinned states would give wrong cells, so the stroke is too old: " + old.body())
                .isEqualTo(410);
    }

    /**
     * Runs the server on a {@link SettableClock}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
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
