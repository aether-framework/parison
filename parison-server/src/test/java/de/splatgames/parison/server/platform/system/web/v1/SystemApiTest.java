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

package de.splatgames.parison.server.platform.system.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.system.service.ModulesHash;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Starts the whole server on a random port and checks the system endpoint, the OpenAPI document and the shell over
 * real HTTP.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class SystemApiTest {

    /**
     * The bound of every connection attempt and request, so a hanging server fails the test instead of the build.
     */
    private static final Duration TIMEOUT = Patience.of(Duration.ofSeconds(10));

    /**
     * The bound of a request for the OpenAPI document, which the first request builds from every controller and
     * record: a second on an idle machine, above ten while the build runs both test runs beside each other.
     */
    private static final Duration API_DOCS_TIMEOUT = Patience.of(Duration.ofSeconds(60));

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The modules the server under test loaded.
     */
    @Autowired
    private ModuleRegistry registry;

    @Test
    @DisplayName("GET /api/v1/system answers 200 with the product name and the build version")
    void systemEndpointDescribesTheServer() throws IOException, InterruptedException {
        final HttpResponse<String> response = this.get("/api/v1/system");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValue("application/json");
        assertThat(response.body()).matches("\\{\"name\":\"Parison\",\"version\":\"0\\.1\\.0\","
                + "\"bootId\":\"[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\","
                + "\"modulesHash\":\"[0-9a-f]{64}\","
                + "\"history\":\\{\"retentionDays\":365,\"maxEntriesPerPath\":200}}");
    }

    @Test
    @DisplayName("the OpenAPI document describes the history bounds of the system endpoint")
    void openApiDocumentDescribesTheHistoryBounds() throws IOException, InterruptedException {
        final JsonNode schemas = JsonMapper.builder().build()
                .readTree(this.get("/v3/api-docs").body())
                .path("components").path("schemas");

        assertThat(schemas.path("SystemInfo").path("properties").path("history").path("$ref").asString())
                .isEqualTo("#/components/schemas/SystemHistory");
        final JsonNode history = schemas.path("SystemHistory").path("properties");
        assertThat(history.path("retentionDays").path("description").asString()).contains("whole days");
        assertThat(history.path("maxEntriesPerPath").path("description").asString())
                .contains("per document and property");
    }

    @Test
    @DisplayName("the module fingerprint is the one of the loaded modules")
    void modulesHashFingerprintsTheLoadedModules() throws IOException, InterruptedException {
        final String body = this.get("/api/v1/system").body();

        assertThat(body).contains("\"modulesHash\":\"" + ModulesHash.of(this.registry.modules()) + "\"");
        assertThat(this.registry.active()).as("the test server loads the Translation module").isNotEmpty();
        assertThat(ModulesHash.of(this.registry.modules())).isNotEqualTo(ModulesHash.NONE);
    }

    @Test
    @DisplayName("the boot id stays the same within a run and appears in no file of the shell")
    void bootIdIsStableAndPrivateToTheApi() throws IOException, InterruptedException {
        final String first = this.get("/api/v1/system").body();
        final int start = first.indexOf("\"bootId\":\"") + 10;
        final String bootId = first.substring(start, first.indexOf('"', start));

        assertThat(this.get("/api/v1/system").body()).isEqualTo(first);
        assertThat(this.get("/").body()).doesNotContain(bootId);
        assertThat(this.get("/parison-shell.json").body()).doesNotContain(bootId);
    }

    @Test
    @DisplayName("the shell's entry page and manifest must be revalidated, its hashed assets never")
    void shellSetsCacheHeaders() throws IOException, InterruptedException {
        final HttpResponse<String> index = this.get("/");
        final HttpResponse<String> route = this.get("/projects/01a20a21-2cc6-77fb-97e9-d8e41e2a63cc");

        assertThat(index.headers().firstValue("Cache-Control")).hasValue("no-cache");
        assertThat(route.headers().firstValue("Cache-Control")).hasValue("no-cache");
        final Matcher asset = Pattern.compile("/assets/[A-Za-z0-9._-]+\\.js")
                .matcher(index.body());
        assertThat(asset.find()).as("the shell's index.html loads a hashed script").isTrue();
        final HttpResponse<String> script = this.get(asset.group());
        assertThat(script.statusCode()).isEqualTo(200);
        assertThat(script.headers().firstValue("Cache-Control")).hasValue("max-age=31536000, public, immutable");
    }

    @Test
    @DisplayName("the OpenAPI document describes the system endpoint and the API license")
    void openApiDocumentDescribesTheApi() throws IOException, InterruptedException {
        final HttpResponse<String> response = this.get("/v3/api-docs");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body())
                .contains("\"title\":\"Parison API\"")
                .contains("\"/api/v1/system\"")
                .contains("\"summary\":\"Describes the running server\"")
                .contains("\"name\":\"Apache License 2.0\"");
    }

    @Test
    @DisplayName("GET / serves the shell from the parison-web resources")
    void rootServesTheShell() throws IOException, InterruptedException {
        final HttpResponse<String> response = this.get("/");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("<title>Parison</title>").contains("<div id=\"root\"></div>");
    }

    @Test
    @DisplayName("a route of the shell such as /projects/<id>/members serves the shell's entry page")
    void shellRoutesServeTheShell() throws IOException, InterruptedException {
        final HttpResponse<String> response = this.get("/projects/01a20a21-2cc6-77fb-97e9-d8e41e2a63cc/members");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("<div id=\"root\"></div>");
    }

    @Test
    @DisplayName("a missing asset stays a 404 instead of falling back to the shell")
    void missingAssetsAreNotFound() throws IOException, InterruptedException {
        assertThat(this.get("/assets/missing-1234.js").statusCode()).isEqualTo(404);
    }

    /**
     * Sends a GET request to the server under test.
     *
     * @param path the absolute path of the request, starting with a slash
     * @return the response with its body as text
     * @throws IOException if the request cannot be sent or the response cannot be read
     * @throws InterruptedException if the thread is interrupted while waiting for the response
     */
    @NotNull
    private HttpResponse<String> get(@NotNull final String path) throws IOException, InterruptedException {
        try (HttpClient client = HttpClient.newBuilder().connectTimeout(TIMEOUT).build()) {
            final HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + this.port + path))
                    .timeout(path.startsWith("/v3/api-docs") ? API_DOCS_TIMEOUT : TIMEOUT)
                    .GET()
                    .build();
            return client.send(request, HttpResponse.BodyHandlers.ofString());
        }
    }
}
