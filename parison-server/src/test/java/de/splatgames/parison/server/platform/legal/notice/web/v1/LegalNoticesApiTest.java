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
package de.splatgames.parison.server.platform.legal.notice.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Locale;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Starts the whole server on a random port and reads the legal notices over real HTTP without signing in.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class LegalNoticesApiTest {

    /**
     * The bound of every connection attempt and request, so a hanging server fails the test instead of the build.
     */
    private static final Duration TIMEOUT = Patience.of(Duration.ofSeconds(10));

    /**
     * The bound of a request for the OpenAPI document, which the first request builds from every controller.
     */
    private static final Duration API_DOCS_TIMEOUT = Patience.of(Duration.ofSeconds(60));

    /**
     * The reader of the answers.
     */
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    @Test
    @DisplayName("the notices, a license text and a notice text are readable without signing in")
    void noticesArePublic() throws IOException, InterruptedException {
        final HttpResponse<String> overview = this.get("/api/v1/legal/notices");
        assertThat(overview.statusCode()).isEqualTo(200);
        final JsonNode body = JSON.readTree(overview.body());
        assertThat(body.path("components").size()).isPositive();
        assertThat(body.path("licenses").get(0).has("text")).as("the overview carries no texts").isFalse();

        final String licenseKey = body.path("licenses").get(0).path("key").asString();
        final HttpResponse<String> license = this.get("/api/v1/legal/notices/licenses/" + licenseKey);
        assertThat(license.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(license.body()).path("text").asString()).isNotBlank();

        final String noticeKey = body.path("notices").get(0).path("key").asString();
        final HttpResponse<String> notice = this.get("/api/v1/legal/notices/notices/" + noticeKey);
        assertThat(notice.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(notice.body()).path("text").asString()).isNotBlank();
    }

    @Test
    @DisplayName("an unknown text key answers 404 as a problem")
    void unknownKeyIsNotFound() throws IOException, InterruptedException {
        final HttpResponse<String> license = this.get("/api/v1/legal/notices/licenses/license-0000000000000000");
        assertThat(license.statusCode()).isEqualTo(404);
        assertThat(license.headers().firstValue("Content-Type")).hasValue("application/problem+json");
        assertThat(this.get("/api/v1/legal/notices/notices/notice-0000000000000000").statusCode()).isEqualTo(404);
    }

    @Test
    @DisplayName("Parison's notices and the security information are public and localized")
    void parisonNoticesArePublic() throws IOException, InterruptedException {
        final HttpResponse<String> parison = this.get("/api/v1/legal/parison?language=de-DE");
        assertThat(parison.statusCode()).isEqualTo(200);
        final JsonNode own = JSON.readTree(parison.body());
        assertThat(own.path("language").asString()).isEqualTo("de");
        assertThat(own.path("publisher").asString()).isEqualTo("Splatgames.de Software");
        assertThat(own.path("version").asString()).isEqualTo("0.1.0");
        assertThat(own.path("scope").asString()).contains("Splatgames.de Software");
        assertThat(own.path("licenseText").asString()).contains("Apache License");

        final HttpResponse<String> security = this.get("/api/v1/legal/security");
        assertThat(security.statusCode()).isEqualTo(200);
        final JsonNode info = JSON.readTree(security.body());
        assertThat(info.path("language").asString()).isEqualTo("en");
        assertThat(info.path("contact").asString()).isEqualTo("security@splatgames.de");
        assertThat(info.path("text").asString()).contains("security@splatgames.de");
    }

    @Test
    @DisplayName("/.well-known/security.txt is served as UTF-8 text without signing in")
    void securityTxtIsServed() throws IOException, InterruptedException {
        final HttpResponse<String> response = this.get("/.well-known/security.txt");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                (type) -> assertThat(type.toLowerCase(Locale.ROOT)).startsWith("text/plain")
                        .contains("charset=utf-8"));
        assertThat(response.body()).contains("Contact: mailto:security@splatgames.de\n")
                .containsPattern("Expires: \\d{4}-\\d{2}-\\d{2}T00:00:00Z\n")
                .contains("Splatgames.de Software");
    }

    @Test
    @DisplayName("the OpenAPI document describes the legal endpoints")
    void openApiDescribesTheEndpoints() throws IOException, InterruptedException {
        final JsonNode paths = JSON.readTree(this.get("/v3/api-docs").body()).path("paths");

        assertThat(paths.has("/api/v1/legal/notices")).isTrue();
        assertThat(paths.path("/api/v1/legal/notices/licenses/{key}").path("get").path("summary").asString())
                .isEqualTo("Returns one license text");
        assertThat(paths.has("/api/v1/legal/parison")).isTrue();
        assertThat(paths.has("/api/v1/legal/security")).isTrue();
        assertThat(paths.has("/.well-known/security.txt")).isTrue();
    }

    /**
     * Sends a GET request without credentials to the server under test.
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
