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
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks over real HTTP that a new translation table starts in the project's languages and nothing else.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:tablelanguages;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class TranslationLanguagesApiTest {

    /**
     * Numbers the projects of the tests, so their names differ.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    @Test
    @DisplayName("a new table in a project with German as source and Japanese has exactly those languages")
    void startsInTheProjectsLanguages() {
        final HttpTestClient http = new HttpTestClient(this.port).loginAsAdministrator();
        final String project = this.project(http);
        final HttpTestClient.Answer set = http.send("PUT", project + "/languages",
                "{\"source\":\"de\",\"languages\":" + HttpTestClient.json(List.of("de", "ja")) + ",\"version\":0}");
        assertThat(set.status()).as(set.body()).isEqualTo(200);

        final String table = this.create(http, project, "Menu");

        final JsonNode content = http.send("GET", table, null).tree().get("content");
        assertThat(content.get("locales").toString()).isEqualTo("[\"de\",\"ja\"]");
        assertThat(content.get("sourceLocale").stringValue()).isEqualTo("de");
        final JsonNode overview = http.send("GET", project + "/languages", null).tree();
        assertThat(overview.get("documents")).hasSize(1);
        final JsonNode document = overview.get("documents").get(0);
        assertThat(document.get("languages").toString()).isEqualTo("[\"de\",\"ja\"]");
        assertThat(document.get("missing").toString()).isEqualTo("[]");
        assertThat(document.get("extra").toString()).isEqualTo("[]");
    }

    @Test
    @DisplayName("a new table in a project without languages starts in English")
    void startsInEnglishWithoutLanguages() {
        final HttpTestClient http = new HttpTestClient(this.port).loginAsAdministrator();
        final String project = this.project(http);

        final String table = this.create(http, project, "Menu");

        final JsonNode content = http.send("GET", table, null).tree().get("content");
        assertThat(content.get("locales").toString()).isEqualTo("[\"en\"]");
        assertThat(content.get("sourceLocale").stringValue()).isEqualTo("en");
    }

    /**
     * Creates a project with the Translation module.
     *
     * @param http the administrator's browser
     * @return the project's path
     */
    @NotNull
    private String project(@NotNull final HttpTestClient http) {
        final HttpTestClient.Answer created = http.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Tables " + RUN.incrementAndGet())));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(http.send("PUT", created.location() + "/modules/core.translation", null).status()).isEqualTo(200);
        return created.location();
    }

    /**
     * Creates a translation table.
     *
     * @param http    the browser
     * @param project the project's path
     * @param name    the table's name
     * @return the table's path
     */
    @NotNull
    private String create(@NotNull final HttpTestClient http, @NotNull final String project,
                          @NotNull final String name) {
        final HttpTestClient.Answer created = http.send("POST", project + "/documents",
                HttpTestClient.json(Map.of("module", "core.translation", "type", "table", "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }
}
