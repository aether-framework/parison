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
import de.splatgames.parison.server.platform.modules.loading.MapContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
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
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests how a format that cannot write a document says why: before the export, in the list of refusals the export
 * settings show, and after it, in the export's header, while the archive holds everything else.
 *
 * <p>The server loads the Map module and the test-only module {@code test.mapper} of {@link MapContributorFixture},
 * whose map format {@code strict-grid} refuses a map that is not orthogonal before writing and an infinite map while
 * writing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ExportRefusalApiTest {

    /**
     * The directory with the Map module's jar and the fixture's.
     */
    private static final Path MODULES = MapContributorFixture.modulesDirectory();

    /**
     * Numbers the test runs, for unique names.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The export body that chooses the Map module's own format and the refusing one for maps.
     */
    private static final String BOTH = "{\"profile\":{\"core.map:map\":[\"tmx\",\"strict-grid\"]}}";

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * The project's owner.
     */
    private HttpTestClient olga;

    /**
     * A viewer.
     */
    private HttpTestClient vic;

    /**
     * The project path.
     */
    private String project;

    /**
     * Points the server at the directory with the two module jars.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void setUp() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String run = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.olga = admin.createUser(this.port, "olga" + run);
        this.vic = admin.createUser(this.port, "vic" + run);
        this.project = this.olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Strict " + run))).location();
        for (final String module : List.of("core.map", MapContributorFixture.ID)) {
            final HttpTestClient.Answer enabled = this.olga.send("PUT", this.project + "/modules/" + module, null);
            assertThat(enabled.status()).as(enabled.body()).isEqualTo(200);
        }
        assertThat(this.olga.send("PUT", this.project + "/members/vic" + run, HttpTestClient.json(Map.of("role",
                "VIEWER"))).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("every member reads, before exporting, which format refuses which document, why, and what instead")
    void listsRefusalsBeforeTheExport() {
        this.map("Harbor", "orthogonal", false);
        final String isle = this.map("Isle", "isometric", false);
        this.map("Endless", "orthogonal", true);

        final HttpTestClient.Answer answer = this.vic.send("GET", this.project + "/export-refusals", null);

        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        final JsonNode refusals = answer.tree();
        assertThat(refusals.size()).as(refusals.toString()).isEqualTo(1);
        final JsonNode refusal = refusals.get(0);
        assertThat(refusal.path("type").asString()).isEqualTo("core.map:map");
        assertThat(refusal.path("format").asString()).isEqualTo("strict-grid");
        assertThat(refusal.path("contributor").asString()).isEqualTo(MapContributorFixture.ID);
        assertThat(refusal.path("document").asString()).isEqualTo(isle);
        assertThat(refusal.path("name").asString()).isEqualTo("Isle");
        assertThat(refusal.path("reason").path("text").asString())
                .isEqualTo("A strict grid needs an orthogonal map; this one is isometric.");
        assertThat(refusal.path("reason").path("translations").path("de").asString())
                .isEqualTo("Ein strenges Raster braucht eine orthogonale Karte.");
        assertThat(refusal.path("instead").asString()).isEqualTo("tmx");
    }

    @Test
    @DisplayName("an export leaves a refused format's files out, names each refusal with its reason in a header, "
            + "and writes everything else")
    void namesRefusalsInTheExport() {
        this.map("Harbor", "orthogonal", false);
        final String isle = this.map("Isle", "isometric", false);
        final String endless = this.map("Endless", "orthogonal", true);

        final HttpResponse<byte[]> export = this.olga.fetch("POST", this.project + "/export", BOTH, Map.of());

        assertThat(export.statusCode()).isEqualTo(200);
        assertThat(export.headers().allValues("Parison-Skipped-Contribution")).as("a refusal is no failure")
                .isEmpty();
        assertThat(export.headers().firstValue("Parison-Refused-Format-Omitted")).isEmpty();
        final List<Map<String, String>> refused = new ArrayList<>();
        for (final String value : export.headers().allValues("Parison-Refused-Format")) {
            refused.add(form(value));
        }
        assertThat(refused).hasSize(2);
        assertThat(refused.get(0)).containsEntry("type", "core.map:map").containsEntry("format", "strict-grid")
                .containsEntry("contributor", MapContributorFixture.ID).containsEntry("count", "1")
                .containsEntry("documents", isle).containsEntry("instead", "tmx")
                .containsEntry("reason", "A strict grid needs an orthogonal map; this one is isometric.")
                .containsEntry("reason.de", "Ein strenges Raster braucht eine orthogonale Karte.")
                .containsEntry("reason.ja", "厳密なグリッドには直交マップが必要です。");
        assertThat(refused.get(1)).containsEntry("documents", endless).containsEntry("count", "1")
                .doesNotContainKey("instead")
                .containsEntry("reason", "A strict grid needs a map of fixed size, which only writing finds out, for "
                        + "this test.");
        final Map<String, String> archive = unzip(export.body());
        assertThat(archive.values().stream().filter("orthogonal\n"::equals).count()).as(archive.keySet().toString())
                .isEqualTo(1);
        assertThat(archive.keySet().stream().filter(path -> path.endsWith(".tmx")).count()).isEqualTo(3);
    }

    @Test
    @DisplayName("an export where every format writes every document names no refusal")
    void cleanExportsNameNone() {
        this.map("Harbor", "orthogonal", false);

        final HttpResponse<byte[]> export = this.olga.fetch("POST", this.project + "/export", BOTH, Map.of());

        assertThat(export.statusCode()).isEqualTo(200);
        assertThat(export.headers().allValues("Parison-Refused-Format")).isEmpty();
        assertThat(this.vic.send("GET", this.project + "/export-refusals", null).tree().size()).isZero();
    }

    /**
     * Creates a map.
     *
     * @param name        the map's name
     * @param orientation its orientation
     * @param infinite    whether it is infinite
     * @return the map's id
     */
    @NotNull
    private String map(@NotNull final String name, @NotNull final String orientation, final boolean infinite) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", "core.map");
        body.put("type", "map");
        body.put("name", name);
        final HttpTestClient.Answer created = this.olga.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String map = created.tree().get("summary").get("id").stringValue();
        final JsonNode read = this.olga.send("GET", this.project + "/documents/" + map, null).tree();
        final ObjectNode content = (ObjectNode) read.get("content").deepCopy();
        final ObjectNode head = (ObjectNode) content.get("head");
        head.put("orientation", orientation);
        head.put("infinite", infinite);
        final long version = read.get("summary").get("version").longValue();
        final HttpTestClient.Answer saved = this.olga.send("PUT", this.project + "/documents/" + map + "/content",
                "{\"dataVersion\":1,\"content\":" + content + ",\"version\":" + version + "}");
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        return map;
    }

    /**
     * Reads one form-encoded header value.
     *
     * @param value the value
     * @return its members by name
     */
    @NotNull
    private static Map<String, String> form(@NotNull final String value) {
        final Map<String, String> members = new LinkedHashMap<>();
        for (final String member : value.split("&", -1)) {
            final int equals = member.indexOf('=');
            members.put(URLDecoder.decode(member.substring(0, equals), StandardCharsets.UTF_8),
                    URLDecoder.decode(member.substring(equals + 1), StandardCharsets.UTF_8));
        }
        return members;
    }

    /**
     * Reads the files of an archive as text.
     *
     * @param archive the archive's bytes
     * @return the text of every file by path
     */
    @NotNull
    private static Map<String, String> unzip(@NotNull final byte[] archive) {
        final Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive), StandardCharsets.UTF_8)) {
            ZipEntry entry = zip.getNextEntry();
            while (entry != null) {
                if (!entry.isDirectory()) {
                    entries.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
                }
                entry = zip.getNextEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return entries;
    }
}
