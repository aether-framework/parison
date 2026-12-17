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

package de.splatgames.parison.server.platform.modules.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.modules.loading.ModuleIcon;
import de.splatgames.parison.server.platform.modules.loading.UiJars;
import de.splatgames.parison.server.platform.modules.ui.UiBundle;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Starts the server with a Translation module that has a browser UI and checks over real HTTP how its files are
 * served: exact lookup, headers, conditional requests, authentication and refused paths.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ModuleAssetApiTest {

    /**
     * The module's own icon in its jar.
     */
    private static final byte[] ICON = ("<svg xmlns=\"http://www.w3.org/2000/svg\" viewBox=\"0 0 24 24\">"
            + "<path d=\"M4 4h16v16H4z\"/></svg>").getBytes(StandardCharsets.UTF_8);

    /**
     * The directory with the module jar.
     */
    private static final Path MODULES = buildModules();

    /**
     * The stamp of the bundle: the module version and the fingerprint of its files.
     */
    private static final String STAMP = UiBundle.jarStamp(SemanticVersion.parse("0.1.0"),
            UiJars.ui(UiJars.standardFiles()));

    /**
     * The URL path of the bundle.
     */
    private static final String BASE = "/modules/core.translation/" + STAMP + "/";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * A browser logged in as the administrator.
     */
    private HttpTestClient http;

    /**
     * Points the server at the directory with the module.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void connect() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
    }

    @Test
    @DisplayName("serves a script with its type, an immutable cache policy, its hash as ETag and no sandbox")
    void servesScripts() {
        final HttpResponse<String> response = this.get(BASE + UiJars.ENTRY, Map.of());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).startsWith("import { jsx } from \"react/jsx-runtime\";")
                .endsWith("export default { id: \"core.translation\" };\n");
        assertThat(header(response, "Content-Type")).isEqualTo("text/javascript;charset=utf-8");
        assertThat(header(response, "Cache-Control")).isEqualTo("private, max-age=31536000, immutable");
        assertThat(header(response, "ETag")).isEqualTo("\"" + ModuleManifest.Ui.hashOf(UiJars.standardFiles()
                .get(UiJars.ENTRY)) + "\"");
        assertThat(header(response, "X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(header(response, "Cross-Origin-Resource-Policy")).isEqualTo("same-origin");
        assertThat(response.headers().firstValue("Content-Security-Policy")).isEmpty();
        assertThat(header(response, "Content-Disposition")).as("no download name guessed from the URL")
                .isEqualTo("inline");
        assertThat(this.get(BASE + UiJars.CHUNK, Map.of()).body()).isEqualTo("export const Table = () => null;\n");
    }

    @Test
    @DisplayName("answers a byte range with 206 and exactly those bytes")
    void answersRanges() {
        final HttpResponse<String> range = this.get(BASE + UiJars.ENTRY, Map.of("Range", "bytes=0-5"));
        final HttpResponse<String> beyond = this.get(BASE + UiJars.ENTRY, Map.of("Range", "bytes=100000-"));

        assertThat(range.statusCode()).isEqualTo(206);
        assertThat(range.body()).isEqualTo("import");
        assertThat(header(range, "Content-Range")).isEqualTo("bytes 0-5/" + UiJars.standardFiles()
                .get(UiJars.ENTRY).length);
        assertThat(beyond.statusCode()).isEqualTo(416);
        assertThat(header(beyond, "Content-Range")).isEqualTo("bytes */" + UiJars.standardFiles()
                .get(UiJars.ENTRY).length);
    }

    @Test
    @DisplayName("serves stylesheets and images with a sandbox policy, so an SVG cannot run script")
    void sandboxesOtherFiles() {
        final HttpResponse<String> style = this.get(BASE + UiJars.STYLE, Map.of());
        final HttpResponse<String> icon = this.get(BASE + UiJars.ICON, Map.of());

        assertThat(header(style, "Content-Type")).isEqualTo("text/css;charset=utf-8");
        assertThat(header(style, "Content-Security-Policy"))
                .isEqualTo("sandbox; default-src 'none'; style-src 'unsafe-inline'");
        assertThat(header(icon, "Content-Type")).isEqualTo("image/svg+xml");
        assertThat(header(icon, "Content-Security-Policy"))
                .isEqualTo("sandbox; default-src 'none'; style-src 'unsafe-inline'");
    }

    @Test
    @DisplayName("answers a matching If-None-Match with 304 and no body, and HEAD without a body")
    void answersConditionalAndHeadRequests() {
        final String tag = header(this.get(BASE + UiJars.ENTRY, Map.of()), "ETag");

        final HttpResponse<String> unchanged = this.get(BASE + UiJars.ENTRY, Map.of("If-None-Match", tag));
        final HttpResponse<String> weak = this.get(BASE + UiJars.ENTRY, Map.of("If-None-Match", "\"x\", W/" + tag));
        final HttpResponse<String> other = this.get(BASE + UiJars.ENTRY, Map.of("If-None-Match", "\"x\""));
        final HttpResponse<String> head = this.http.exchange("HEAD", BASE + UiJars.ENTRY, Map.of());

        assertThat(unchanged.statusCode()).isEqualTo(304);
        assertThat(unchanged.body()).isEmpty();
        assertThat(header(unchanged, "ETag")).isEqualTo(tag);
        assertThat(weak.statusCode()).isEqualTo(304);
        assertThat(other.statusCode()).isEqualTo(200);
        assertThat(head.statusCode()).isEqualTo(200);
        assertThat(head.body()).isEmpty();
        assertThat(header(head, "Content-Length")).isEqualTo(String.valueOf(UiJars.standardFiles()
                .get(UiJars.ENTRY).length));
    }

    @Test
    @DisplayName("requires authentication")
    void requiresAuthentication() {
        final HttpResponse<String> anonymous = new HttpTestClient(this.port).exchange("GET", BASE + UiJars.ENTRY,
                Map.of());

        assertThat(anonymous.statusCode()).isEqualTo(401);
        assertThat(anonymous.body()).doesNotContain("core.translation\" }");
    }

    @Test
    @DisplayName("answers 404 for another version, an unknown file, a directory and an unknown module")
    void findsExactKeysOnly() {
        assertThat(this.get("/modules/core.translation/0.0.9/" + UiJars.ENTRY, Map.of()).statusCode()).isEqualTo(404);
        assertThat(this.get("/modules/core.translation/0.1.0/" + UiJars.ENTRY, Map.of()).statusCode())
                .as("the version alone is no stamp").isEqualTo(404);
        assertThat(this.get("/modules/core.translation/0.1.0-00000000/" + UiJars.ENTRY, Map.of()).statusCode())
                .as("another build of the same version").isEqualTo(404);
        assertThat(this.get(BASE + "missing.js", Map.of()).statusCode()).isEqualTo(404);
        assertThat(this.get(BASE + "chunks", Map.of()).statusCode()).isEqualTo(404);
        assertThat(this.get(BASE + "chunks/", Map.of()).statusCode()).isEqualTo(404);
        assertThat(this.get(BASE, Map.of()).statusCode()).isEqualTo(404);
        assertThat(this.get("/modules/acme.none/0.1.0/" + UiJars.ENTRY, Map.of()).statusCode()).isEqualTo(404);
        assertThat(this.get("/modules/core.translation", Map.of()).statusCode()).as("reserved, never the shell")
                .isEqualTo(404);
        final HttpResponse<String> missing = this.get(BASE + "missing.js", Map.of());
        assertThat(header(missing, "Content-Type")).isEqualTo("application/problem+json");
        assertThat(missing.body()).contains("No UI file missing.js of module core.translation " + STAMP
                + " is served");
    }

    @Test
    @DisplayName("never serves anything outside the index, whatever form of traversal the path takes")
    void refusesTraversal() {
        final List<String> attempts = List.of(
                BASE + "../../../../META-INF/parison/module.json",
                BASE + "chunks/../" + UiJars.ENTRY,
                BASE + "%2e%2e/%2e%2e/module.json",
                BASE + "chunks%2fTable-9c0d1e2f.js",
                BASE + "chunks%2FTable-9c0d1e2f.js",
                BASE + "chunks%5cTable-9c0d1e2f.js",
                BASE + "%2e/" + UiJars.ENTRY,
                BASE + UiJars.ENTRY + "%00.png",
                BASE + "./" + UiJars.ENTRY,
                BASE + "/" + UiJars.ENTRY,
                BASE + "../" + STAMP + "/" + UiJars.ENTRY,
                "/modules/core.translation/%2e%2e/" + STAMP + "/" + UiJars.ENTRY,
                BASE + "de/splatgames/parison/translation/TranslationModule.class");
        for (final String attempt : attempts) {
            final HttpResponse<String> response = this.get(attempt, Map.of());
            assertThat(response.statusCode()).as(attempt).isIn(400, 404);
            assertThat(response.body()).as(attempt).doesNotContain("export default").doesNotContain("\"entryPoint\"");
        }
    }

    @Test
    @DisplayName("the module list describes the UI with absolute URLs, the SDK and data versions, and provenance")
    void describesUiInModuleList() {
        final JsonNode module = this.http.send("GET", "/api/v1/modules", null).tree().get(0);

        assertThat(module.get("state").stringValue()).isEqualTo("ACTIVE");
        assertThat(module.get("ui").toString()).isEqualTo("{\"entry\":\"" + BASE + "entry-1a2b3c4d.js\","
                + "\"styles\":[\"" + BASE + "style-5e6f7a8b.css\"],\"sdk\":\"0.1.0\",\"development\":false,"
                + "\"documents\":{\"table\":5}}");
        assertThat(module.get("warnings").isEmpty()).isTrue();
        assertThat(module.get("sha256").stringValue()).matches("[0-9a-f]{64}");
        assertThat(module.get("installedAt").isString()).isTrue();
    }

    @Test
    @DisplayName("the OpenAPI document describes the asset endpoint under its own tag")
    void openApiDescribesAssets() {
        assertThat(this.http.send("GET", "/v3/api-docs", null).body())
                .contains("\"Module assets\"")
                .contains("\"summary\":\"Returns a file of a module's UI\"")
                .contains("\"ModuleUi\"");
    }

    /**
     * Sends a GET request as the administrator.
     *
     * @param path    the absolute path, still encoded
     * @param headers further request headers
     * @return the response
     */
    @NotNull
    private HttpResponse<String> get(@NotNull final String path, @NotNull final Map<String, String> headers) {
        return this.http.exchange("GET", path, headers);
    }

    @Test
    @DisplayName("lists the module's own icon and serves it immutable, sandboxed, with its hash as ETag")
    void servesModuleIcons() {
        final String path = this.http.send("GET", "/api/v1/modules", null).tree().get(0).get("iconUrl").asString();
        final String stamp = ModuleIcon.check(ICON).stamp();

        assertThat(path).isEqualTo("/modules/core.translation/icon/" + stamp + ".svg");
        final HttpResponse<String> icon = this.get(path, Map.of());
        assertThat(icon.statusCode()).isEqualTo(200);
        assertThat(icon.body()).isEqualTo(new String(ICON, StandardCharsets.UTF_8));
        assertThat(header(icon, "Content-Type")).isEqualTo("image/svg+xml");
        assertThat(header(icon, "Cache-Control")).isEqualTo("private, max-age=31536000, immutable");
        assertThat(header(icon, "Content-Security-Policy")).startsWith("sandbox;");
        assertThat(header(icon, "X-Content-Type-Options")).isEqualTo("nosniff");
        final String tag = header(icon, "ETag");
        assertThat(tag).isEqualTo("\"" + ModuleManifest.Ui.hashOf(ICON) + "\"");
        assertThat(this.get(path, Map.of("If-None-Match", tag)).statusCode()).isEqualTo(304);
        assertThat(this.get("/modules/core.translation/icon/00000000.svg", Map.of()).statusCode()).isEqualTo(404);
        assertThat(this.get("/modules/acme.none/icon/" + stamp + ".svg", Map.of()).statusCode()).isEqualTo(404);
        assertThat(new HttpTestClient(this.port).exchange("GET", path, Map.of()).statusCode()).isEqualTo(401);
    }

    /**
     * Returns a response header that must be present.
     *
     * @param response the response
     * @param name     the header name
     * @return the value
     */
    @NotNull
    private static String header(@NotNull final HttpResponse<String> response, @NotNull final String name) {
        return response.headers().firstValue(name).orElseThrow(() -> new AssertionError("No header " + name
                + " in " + response.headers().map()));
    }

    /**
     * Writes the Translation module with the standard UI into a directory of its own.
     *
     * @return the directory that holds the jar
     */
    @NotNull
    private static Path buildModules() {
        try {
            final Path directory = Files.createDirectories(Path.of("target", "asset-modules"));
            final Map<String, byte[]> files = UiJars.standardFiles();
            UiJars.write(directory.resolve("parison-module-translation.jar"), UiJars.ui(files), files,
                    List.of(Map.entry(ModuleIcon.ENTRY, ICON)));
            return directory;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
