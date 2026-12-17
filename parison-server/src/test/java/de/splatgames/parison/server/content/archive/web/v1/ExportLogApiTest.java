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

package de.splatgames.parison.server.content.archive.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks over real HTTP that every project export is recorded and listed with its user, token and formats.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:exports;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class ExportLogApiTest {

    /**
     * Makes the user names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The server administrator.
     */
    private HttpTestClient admin;

    /**
     * The prefix of this test's user names.
     */
    private String prefix;

    /**
     * The owner of the project under test.
     */
    private HttpTestClient owner;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * The id of the project under test.
     */
    private String projectId;

    @BeforeEach
    void createProject() {
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.prefix = "e" + RUN.incrementAndGet();
        this.owner = this.admin.createUser(this.port, this.prefix + "owner");
        final HttpTestClient.Answer created = this.owner.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Exports " + this.prefix)));
        this.project = created.location();
        this.projectId = created.tree().get("id").stringValue();
        this.owner.send("PUT", this.project + "/modules/core.translation", null);
        this.owner.send("POST", this.project + "/documents", HttpTestClient.json(Map.of("module", "core.translation",
                "type", "table", "name", "Main")));
    }

    @Test
    @DisplayName("records a browser export with its user and the format used per document type")
    void recordsSessionExport() {
        final Instant before = Instant.now();
        assertThat(this.owner.download("POST", this.project + "/export", null).status()).isEqualTo(200);

        final JsonNode exports = this.exports(this.owner, "?projectId=" + this.projectId);

        assertThat(exports.size()).isEqualTo(1);
        final JsonNode export = exports.get(0);
        assertThat(export.get("id").stringValue()).hasSize(36);
        assertThat(Instant.parse(export.get("at").stringValue())).isAfterOrEqualTo(before.minusSeconds(1))
                .isBeforeOrEqualTo(Instant.now().plusSeconds(1));
        assertThat(export.get("project").toString()).isEqualTo("{\"id\":\"" + this.projectId + "\",\"name\":"
                + "\"Exports " + this.prefix + "\"}");
        assertThat(export.get("user").toString()).isEqualTo("{\"username\":\"" + this.prefix + "owner\","
                + "\"displayName\":\"" + this.prefix + "owner\"}");
        assertThat(export.get("viaToken").booleanValue()).isFalse();
        assertThat(export.get("tokenName").isNull()).isTrue();
        assertThat(export.get("formats").toString()).isEqualTo("{\"core.translation:table\":\"csv\"}");
        assertThat(fieldNames(export)).containsExactly("id", "at", "project", "user", "viaToken", "tokenName",
                "formats");
    }

    @Test
    @DisplayName("records the chosen format and none, newest first, and nothing for a refused export")
    void recordsChosenFormats() {
        this.owner.download("POST", this.project + "/export", "{\"formats\":{\"core.translation:table\":"
                + "\"yaml-per-locale\"}}");
        this.owner.download("POST", this.project + "/export", "{\"formats\":{\"core.translation:table\":"
                + "\"none\"}}");
        assertThat(this.owner.download("POST", this.project + "/export", "{\"formats\":{\"core.translation:table\":"
                + "\"xml\"}}").status()).isEqualTo(422);

        final JsonNode exports = this.exports(this.owner, "?projectId=" + this.projectId);

        assertThat(exports.size()).isEqualTo(2);
        assertThat(exports.get(0).get("formats").toString()).isEqualTo("{\"core.translation:table\":\"none\"}");
        assertThat(exports.get(1).get("formats").toString())
                .isEqualTo("{\"core.translation:table\":\"yaml-per-locale\"}");
        assertThat(this.exports(this.owner, "?limit=1&projectId=" + this.projectId).get(0).get("id"))
                .isEqualTo(exports.get(0).get("id"));
    }

    @Test
    @DisplayName("records an export with an API token under the token's user and name, also after revoking it")
    void recordsTokenExport() {
        final JsonNode created = this.owner.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name",
                "CI nightly"))).tree();
        final HttpTestClient pipeline = HttpTestClient.withToken(this.port, created.get("text").stringValue());

        assertThat(pipeline.download("POST", this.project + "/export", null).status()).isEqualTo(200);
        this.owner.download("POST", this.project + "/export", null);
        assertThat(this.owner.send("DELETE", "/api/v1/me/tokens/" + created.get("token").get("id").stringValue(),
                null).status()).isEqualTo(204);

        final JsonNode exports = this.exports(this.owner, "?projectId=" + this.projectId);
        assertThat(exports.size()).isEqualTo(2);
        assertThat(exports.get(0).get("viaToken").booleanValue()).as("the browser export").isFalse();
        final JsonNode viaToken = exports.get(1);
        assertThat(viaToken.get("viaToken").booleanValue()).isTrue();
        assertThat(viaToken.get("tokenName").stringValue()).isEqualTo("CI nightly");
        assertThat(viaToken.get("user").get("username").stringValue()).isEqualTo(this.prefix + "owner");
    }

    @Test
    @DisplayName("lists only visible projects, checks its parameters and forgets deleted projects")
    void checksAccessAndParameters() {
        this.owner.download("POST", this.project + "/export", null);
        final HttpTestClient stranger = this.admin.createUser(this.port, this.prefix + "stranger");
        final HttpTestClient viewer = this.admin.createUser(this.port, this.prefix + "viewer");
        this.owner.send("PUT", this.project + "/members/" + this.prefix + "viewer",
                HttpTestClient.json(Map.of("role", "VIEWER")));
        final String other = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Other"))).location();
        this.owner.download("POST", other + "/export", null);

        assertThat(this.exports(stranger, "").isEmpty()).isTrue();
        assertThat(stranger.send("GET", "/api/v1/exports?projectId=" + this.projectId, null).status())
                .isEqualTo(404);
        assertThat(projectIds(this.exports(viewer, ""))).containsExactly(this.projectId);
        assertThat(this.exports(this.owner, "").size()).isEqualTo(2);
        assertThat(projectIds(this.exports(this.admin, "?limit=200"))).contains(this.projectId);
        assertThat(this.owner.send("GET", "/api/v1/exports?limit=0", null).detail())
                .isEqualTo("The limit must be between 1 and 200; it is 0");
        assertThat(this.owner.send("GET", "/api/v1/exports?limit=201", null).status()).isEqualTo(422);
        assertThat(this.owner.send("GET", "/api/v1/exports?projectId=019a0000-0000-7000-8000-000000000009", null)
                .status()).isEqualTo(404);

        assertThat(this.owner.send("DELETE", other, null).status()).isEqualTo(204);
        assertThat(projectIds(this.exports(this.owner, ""))).containsExactly(this.projectId);
    }

    @Test
    @DisplayName("the OpenAPI document describes the export log")
    void openApiDescribesExportLog() {
        assertThat(this.admin.send("GET", "/v3/api-docs", null).body())
                .contains("\"/api/v1/exports\"")
                .contains("\"summary\":\"Lists recent project exports\"")
                .contains("\"ProjectExport\"");
    }

    /**
     * Lists exports.
     *
     * @param client the client asking
     * @param query  the query string, empty or starting with {@code ?}
     * @return the exports
     */
    @NotNull
    private JsonNode exports(@NotNull final HttpTestClient client, @NotNull final String query) {
        final HttpTestClient.Answer answer = client.send("GET", "/api/v1/exports" + query, null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Returns the project ids of exports.
     *
     * @param exports the exports
     * @return the project id of each, in order
     */
    @NotNull
    private static List<String> projectIds(@NotNull final JsonNode exports) {
        return exports.values().stream().map(export -> export.get("project").get("id").stringValue()).toList();
    }

    /**
     * Returns the field names of an object.
     *
     * @param object the object
     * @return the names in order
     */
    @NotNull
    private static List<String> fieldNames(@NotNull final JsonNode object) {
        return object.properties().stream().map(Map.Entry::getKey).toList();
    }
}
