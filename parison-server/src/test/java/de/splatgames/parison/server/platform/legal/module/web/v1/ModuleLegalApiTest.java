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

package de.splatgames.parison.server.platform.legal.module.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.legal.module.bard.BardJar;
import de.splatgames.parison.server.platform.legal.module.service.ModuleLegalNotices;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.time.Duration;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Starts the whole server on a random port and reads the module legal declarations over real HTTP without signing in.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ModuleLegalApiTest {

    /**
     * The bound of every connection attempt and request.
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
     * The directory with the module whose texts the tests read.
     */
    private static final Path MODULES = BardJar.build();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The service behind the endpoint.
     */
    @Autowired
    private ModuleLegalNotices notices;

    /**
     * Points the server to the test module.
     *
     * @param registry the property registry
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @Test
    @DisplayName("the module declarations are readable without signing in")
    void isPublic() throws IOException, InterruptedException {
        final HttpResponse<String> response = this.get("/api/v1/legal/modules");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(JSON.readTree(response.body()).isArray()).isTrue();
    }

    @Test
    @DisplayName("the OpenAPI document describes the endpoint and its entry")
    void openApiDescribesTheEndpoint() throws IOException, InterruptedException {
        final JsonNode docs = JSON.readTree(this.get("/v3/api-docs").body());

        assertThat(docs.path("paths").path("/api/v1/legal/modules").path("get").path("summary").asString())
                .isEqualTo("Lists what the installed modules declare about their licenses");
        assertThat(docs.path("components").path("schemas").path("ModuleLegalInfo").path("properties").has("license"))
                .isTrue();
        final JsonNode text = docs.path("paths").path("/api/v1/legal/modules/{module}/texts/{key}").path("get");
        assertThat(text.path("summary").asString()).isEqualTo("Returns one license text a module ships");
        assertThat(text.path("responses").has("404")).isTrue();
    }

    @Test
    @DisplayName("the list names a text for the module and for each library it brings along")
    void listNamesTheTexts() throws IOException, InterruptedException {
        final JsonNode module = JSON.readTree(this.get("/api/v1/legal/modules").body()).path(0);

        assertThat(module.path("id").asString()).isEqualTo("acme.bard");
        assertThat(module.path("textKey").asString()).isEqualTo("license");
        assertThat(module.path("thirdParty").path(0).path("textKey").asString()).isEqualTo("library-1");
        assertThat(module.path("thirdParty").path(1).path("textKey").asString()).isEqualTo("library-2");
    }

    @Test
    @DisplayName("the module's own license text is readable without signing in, word for word")
    void servesTheModuleText() throws IOException, InterruptedException {
        final HttpResponse<String> response = this.get("/api/v1/legal/modules/acme.bard/texts/license");

        assertThat(response.statusCode()).isEqualTo(200);
        final JsonNode text = JSON.readTree(response.body());
        assertThat(text.path("text").asString()).isEqualTo(BardJar.LICENSE_TEXT);
        assertThat(text.path("module").asString()).isEqualTo("Bard");
        assertThat(text.path("name").asString()).isEqualTo("Bard");
        assertThat(text.path("version").asString()).isEqualTo("2.0.0");
        assertThat(text.path("license").asString()).isEqualTo("MIT");
    }

    @Test
    @DisplayName("a library's license text is served in whichever of the usual encodings it was written")
    void servesTheLibraryTexts() throws IOException, InterruptedException {
        final JsonNode lute = JSON.readTree(this.get("/api/v1/legal/modules/acme.bard/texts/library-1").body());
        final JsonNode harp = JSON.readTree(this.get("/api/v1/legal/modules/acme.bard/texts/library-2").body());

        assertThat(lute.path("text").asString()).isEqualTo(BardJar.LUTE_TEXT);
        assertThat(lute.path("module").asString()).isEqualTo("Bard");
        assertThat(lute.path("name").asString()).isEqualTo("Lute");
        assertThat(lute.path("version").asString()).isEqualTo("1.4");
        assertThat(lute.path("license").asString()).isEqualTo("BSD-3-Clause");
        assertThat(harp.path("text").asString()).isEqualTo(BardJar.HARP_TEXT);
    }

    @Test
    @DisplayName("a text is read from the module's jar once, however often anybody asks for it")
    void readsATextOnce() {
        final String first = this.notices.text("acme.bard", "library-1").orElseThrow().text();
        final String again = this.notices.text("acme.bard", "library-1").orElseThrow().text();

        assertThat(first).isEqualTo(BardJar.LUTE_TEXT);
        assertThat(again).isSameAs(first);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "acme.bard/texts/library-0", "acme.bard/texts/library-3", "acme.bard/texts/library-4",
        "acme.bard/texts/library-99999999999", "acme.bard/texts/library-", "acme.bard/texts/secret.txt",
        "acme.bard/texts/META-INF%2Fsecret.txt", "acme.nobody/texts/license", "NOT%20AN%20ID/texts/license"})
    @DisplayName("nothing but a declared text can be read, and a missing file is not found")
    void servesNothingElse(@NotNull final String path) throws IOException, InterruptedException {
        final HttpResponse<String> response = this.get("/api/v1/legal/modules/" + path);

        assertThat(response.statusCode()).isIn(400, 404);
        assertThat(response.body()).doesNotContain("not a license");
    }

    /**
     * Sends a GET request without credentials to the server under test.
     *
     * @param path the absolute path of the request
     * @return the response with its body as text
     * @throws IOException if the request cannot be sent
     * @throws InterruptedException if the thread is interrupted while waiting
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
