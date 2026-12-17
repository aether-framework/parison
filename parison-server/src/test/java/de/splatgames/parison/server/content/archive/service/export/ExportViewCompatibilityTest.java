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

package de.splatgames.parison.server.content.archive.service.export;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLDecoder;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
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

/**
 * Tests that a format written for an export view keeps working while the view grows: the format of
 * {@link ViewModulesFixture}, compiled against version 1.0 of the view and loaded beside a host that offers 1.1,
 * exports, refuses and fails exactly as it did, without being rebuilt.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ExportViewCompatibilityTest {

    /**
     * The directory with the two module jars.
     */
    private static final Path MODULES = ViewModulesFixture.modulesDirectory();

    /**
     * Numbers the test runs, for unique names.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The export body that chooses the host's own format and the view format for cards.
     */
    private static final String BOTH = "{\"profile\":{\"test.cards:card\":[\"card-text\",\"face-print\"]}}";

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
        this.project = this.olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Cards " + run))).location();
        for (final String module : List.of(ViewModulesFixture.HOST, ViewModulesFixture.PRINTER)) {
            final HttpTestClient.Answer enabled = this.olga.send("PUT", this.project + "/modules/" + module, null);
            assertThat(enabled.status()).as(enabled.body()).isEqualTo(200);
        }
    }

    @Test
    @DisplayName("a view format written against view 1.0 exports, unchanged, from a host that offers view 1.1")
    void frozenFormatExportsFromALaterMinor() {
        this.card("Ada", "ada", "Ada Lovelace");
        this.card("Bob", "bob", "");

        final HttpResponse<byte[]> export = this.olga.fetch("POST", this.project + "/export", BOTH, Map.of());

        assertThat(export.statusCode()).isEqualTo(200);
        assertThat(export.headers().allValues("Parison-Skipped-Contribution")).isEmpty();
        assertThat(export.headers().allValues("Parison-Refused-Format")).isEmpty();
        final Map<String, String> archive = unzip(export.body());
        assertThat(archive.entrySet().stream().filter(entry -> entry.getKey().endsWith(".print"))
                .map(Map.Entry::getValue).sorted().toList()).as(archive.keySet().toString())
                .containsExactly("key=ada\n", "key=bob\n");
        assertThat(archive.keySet().stream().filter(path -> path.endsWith(".txt")).count()).isEqualTo(2);
    }

    @Test
    @DisplayName("a view format refuses a card before and during the export, with its reason and what instead")
    void refusesOnTheView() {
        this.card("Ada", "ada", "Ada Lovelace");
        final String draft = this.card("Draft", "draft-1", "");

        final HttpTestClient.Answer listed = this.olga.send("GET", this.project + "/export-refusals", null);

        assertThat(listed.status()).as(listed.body()).isEqualTo(200);
        final JsonNode refusals = listed.tree();
        assertThat(refusals.size()).as(refusals.toString()).isEqualTo(1);
        assertThat(refusals.get(0).path("type").asString()).isEqualTo("test.cards:card");
        assertThat(refusals.get(0).path("format").asString()).isEqualTo("face-print");
        assertThat(refusals.get(0).path("contributor").asString()).isEqualTo(ViewModulesFixture.PRINTER);
        assertThat(refusals.get(0).path("document").asString()).isEqualTo(draft);
        assertThat(refusals.get(0).path("reason").path("text").asString()).isEqualTo("A draft card is not printed.");
        assertThat(refusals.get(0).path("instead").asString()).isEqualTo("card-text");

        final HttpResponse<byte[]> export = this.olga.fetch("POST", this.project + "/export", BOTH, Map.of());

        assertThat(export.statusCode()).isEqualTo(200);
        final List<String> refused = export.headers().allValues("Parison-Refused-Format");
        assertThat(refused).hasSize(1);
        assertThat(form(refused.get(0))).containsEntry("format", "face-print").containsEntry("documents", draft)
                .containsEntry("instead", "card-text");
        final Map<String, String> archive = unzip(export.body());
        assertThat(archive.entrySet().stream().filter(entry -> entry.getKey().endsWith(".print"))
                .map(Map.Entry::getValue).toList()).containsExactly("key=ada\n");
        assertThat(archive.keySet().stream().filter(path -> path.endsWith(".txt")).count()).isEqualTo(2);
    }

    @Test
    @DisplayName("a mapping that fails leaves out only that card's view files, names the host, and keeps the rest")
    void failedMappingSkipsOnlyItsCard() {
        this.card("Ada", "ada", "Ada Lovelace");
        this.card("Broken", "broken", "");

        final HttpResponse<byte[]> export = this.olga.fetch("POST", this.project + "/export", BOTH, Map.of());

        assertThat(export.statusCode()).isEqualTo(200);
        assertThat(export.headers().allValues("Parison-Skipped-Contribution"))
                .containsExactly("test.cards test.cards:card/face");
        final Map<String, String> archive = unzip(export.body());
        assertThat(archive.entrySet().stream().filter(entry -> entry.getKey().endsWith(".print"))
                .map(Map.Entry::getValue).toList()).containsExactly("key=ada\n");
        assertThat(archive.keySet().stream().filter(path -> path.endsWith(".txt")).count()).isEqualTo(2);
    }

    @Test
    @DisplayName("the export settings offer the view format beside the type's own format and refuse unknown ones")
    void offersTheViewFormat() {
        final HttpTestClient.Answer saved = this.olga.send("PUT", this.project + "/export-profile",
                "{\"formats\":{\"test.cards:card\":[\"card-text\",\"face-print\"]}}");
        final HttpTestClient.Answer unknown = this.olga.send("PUT", this.project + "/export-profile",
                "{\"formats\":{\"test.cards:card\":[\"face-scan\"]}}");

        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        assertThat(saved.body()).contains("\"test.cards:card\":[\"card-text\",\"face-print\"]");
        assertThat(unknown.status()).as(unknown.body()).isEqualTo(422);
    }

    /**
     * Creates a card.
     *
     * @param name  the document's name
     * @param key   the card's key
     * @param title the card's title
     * @return the document's id
     */
    @NotNull
    private String card(@NotNull final String name, @NotNull final String key, @NotNull final String title) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", ViewModulesFixture.HOST);
        body.put("type", "card");
        body.put("name", name);
        final HttpTestClient.Answer created = this.olga.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String card = created.tree().get("summary").get("id").stringValue();
        final JsonNode read = this.olga.send("GET", this.project + "/documents/" + card, null).tree();
        final long version = read.get("summary").get("version").longValue();
        final HttpTestClient.Answer saved = this.olga.send("PUT", this.project + "/documents/" + card + "/content",
                "{\"dataVersion\":1,\"content\":" + HttpTestClient.json(Map.of("key", key, "title", title))
                        + ",\"version\":" + version + "}");
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        return card;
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
