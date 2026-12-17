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

package de.splatgames.parison.server.workspace.project.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Runs the migrations and a project with a document against a real PostgreSQL database.
 *
 * <p>The test needs a database it may change, given by the environment variables {@code PARISON_TEST_POSTGRES_URL}
 * (for example {@code jdbc:postgresql://localhost:5432/parison_test}), {@code PARISON_TEST_POSTGRES_USER} and
 * {@code PARISON_TEST_POSTGRES_PASSWORD}. Without the URL it is skipped, unless the tests run on PostgreSQL throughout
 * (the build's second test run); then it uses the database every test gets. Flyway creates the schema on the first run;
 * later runs reuse it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Tag("postgres")
@EnabledIf(value = "de.splatgames.parison.server.testing.TestPostgres#available",
        disabledReason = "needs PostgreSQL: runs in the build's PostgreSQL run, or set PARISON_TEST_POSTGRES_URL, "
                + "_USER and _PASSWORD")
final class PostgresProjectTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Points the server at the PostgreSQL database the environment names, if any.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void database(@NotNull final DynamicPropertyRegistry registry) {
        if (System.getenv("PARISON_TEST_POSTGRES_URL") == null) {
            // The tests run on PostgreSQL throughout, and the test database replaces the H2 one.
            return;
        }
        registry.add("spring.datasource.url", () -> System.getenv("PARISON_TEST_POSTGRES_URL"));
        registry.add("spring.datasource.username", () -> System.getenv().getOrDefault("PARISON_TEST_POSTGRES_USER",
                "parison"));
        registry.add("spring.datasource.password", () -> System.getenv().getOrDefault(
                "PARISON_TEST_POSTGRES_PASSWORD", ""));
    }

    @Test
    @DisplayName("stores and reads a project with a translation document on PostgreSQL")
    void storesProjectsOnPostgres() {
        final HttpTestClient http = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient.Answer project = http.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Postgres")));
        assertThat(project.status()).as(project.body()).isEqualTo(201);
        final String projectPath = project.location();
        assertThat(http.send("PUT", projectPath + "/modules/core.translation", null).status()).isEqualTo(200);
        final HttpTestClient.Answer document = http.send("POST", projectPath + "/documents",
                HttpTestClient.json(Map.of("module", "core.translation", "type", "table", "name", "T")));
        assertThat(document.status()).as(document.body()).isEqualTo(201);

        assertThat(http.send("GET", document.location(), null).tree().get("content").toString())
                .isEqualTo("{\"sourceLocale\":\"en\",\"locales\":[\"en\"],\"entries\":[]}");
        assertThat(http.send("DELETE", projectPath, null).status()).isEqualTo(204);
    }

    @Test
    @DisplayName("stores descriptions, logs exports and counts changes per day on PostgreSQL")
    void runsDashboardQueriesOnPostgres() {
        final HttpTestClient http = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient.Answer project = http.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Postgres", "description", "Dashboard data")));
        assertThat(project.status()).as(project.body()).isEqualTo(201);
        final String projectPath = project.location();
        final String projectId = project.tree().get("id").stringValue();
        assertThat(project.tree().get("description").stringValue()).isEqualTo("Dashboard data");
        http.send("PUT", projectPath + "/modules/core.translation", null);
        http.send("POST", projectPath + "/documents", HttpTestClient.json(Map.of("module", "core.translation",
                "type", "table", "name", "T")));
        assertThat(http.download("POST", projectPath + "/export", null).status()).isEqualTo(200);

        final HttpTestClient.Answer exports = http.send("GET", "/api/v1/exports?projectId=" + projectId, null);
        assertThat(exports.status()).as(exports.body()).isEqualTo(200);
        assertThat(exports.tree().get(0).get("formats").toString()).isEqualTo("{\"core.translation:table\":\"csv\"}");
        for (final String group : new String[] {"MODULE", "PROJECT", "USER", "KIND"}) {
            final HttpTestClient.Answer daily = http.send("GET", "/api/v1/activity/daily?days=366&zone=Europe/Berlin"
                    + "&group=" + group + "&projectId=" + projectId, null);
            assertThat(daily.status()).as(daily.body()).isEqualTo(200);
            assertThat(daily.tree().get("series").get(0).get("counts").values().stream()
                    .mapToLong(count -> count.longValue()).sum()).as(group).isEqualTo(1);
        }
        assertThat(http.send("DELETE", projectPath, null).status()).isEqualTo(204);
    }
}
