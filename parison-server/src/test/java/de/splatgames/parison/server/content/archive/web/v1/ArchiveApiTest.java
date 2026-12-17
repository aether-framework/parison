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
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Exports a project with a translation table over real HTTP, checks the archive, and imports it again.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ArchiveApiTest {

    /**
     * The content of the table under test.
     */
    private static final String TABLE = "{\"sourceLocale\":\"en\",\"locales\":[\"en\",\"de\"],\"entries\":["
            + "{\"id\":\"019a0000-0000-7000-8000-000000000001\",\"key\":\"menu.start\",\"texts\":"
            + "{\"en\":{\"text\":\"Start\"},\"de\":{\"text\":\"Los\"}},\"note\":\"Button\"},"
            + "{\"id\":\"019a0000-0000-7000-8000-000000000002\",\"key\":\"menu.quit\",\"texts\":"
            + "{\"en\":{\"text\":\"Quit\"}}}]}";

    /**
     * Parses JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner of the project.
     */
    private HttpTestClient http;

    /**
     * The path of the project.
     */
    private String project;

    @BeforeEach
    void createProject() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
        this.project = this.http.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Starely Game"))).location();
        this.http.send("PUT", this.project + "/modules/core.translation", null);
        final String document = this.http.send("POST", this.project + "/documents", HttpTestClient.json(Map.of(
                "module", "core.translation", "type", "table", "name", "Main Table"))).location();
        final HttpTestClient.Answer filled = this.http.send("PUT", document + "/content",
                "{\"dataVersion\":5,\"content\":" + TABLE + ",\"version\":0}");
        assertThat(filled.status()).as(filled.body()).isEqualTo(200);
    }

    @Test
    @DisplayName("exports Parison's data and the first format, named after project and date")
    void exportsWithDefaultFormat() {
        final HttpTestClient.Download download = this.http.download("POST", this.project + "/export", null);

        assertThat(download.status()).isEqualTo(200);
        assertThat(download.contentType()).isEqualTo("application/zip");
        assertThat(download.contentDisposition()).isEqualTo("attachment; filename=\"starely-game-"
                + LocalDate.now(ZoneOffset.UTC) + ".zip\"");
        final Map<String, String> entries = unzip(download.body());
        assertThat(entries.keySet()).hasSize(3).first().isEqualTo("project.json");
        assertThat(entries.get("Main Table.csv")).isEqualTo(
                "key,en,de,note,speaker,max_length\r\nmenu.start,Start,Los,Button,,\r\nmenu.quit,Quit,,,,\r\n");
        final JsonNode manifest = MAPPER.readTree(entries.get("project.json"));
        assertThat(manifest.get("formatVersion").intValue()).isEqualTo(3);
        assertThat(manifest.get("projectName").stringValue()).isEqualTo("Starely Game");
        assertThat(manifest.get("modules").toString()).isEqualTo("[{\"id\":\"core.translation\",\"version\":"
                + "\"0.1.0\"}]");
        final JsonNode document = manifest.get("documents").get(0);
        assertThat(document.get("format").stringValue()).isEqualTo("csv");
        assertThat(document.get("files").toString())
                .isEqualTo("[\"Main Table.csv\"]");
        final String data = entries.get(".parison/documents/" + document.get("id").stringValue() + ".json");
        assertThat(MAPPER.readTree(data).toString()).isEqualTo(TABLE);
    }

    @Test
    @DisplayName("gives the same bytes for the same project")
    void exportsDeterministically() {
        final byte[] first = this.http.download("POST", this.project + "/export", null).body();
        final byte[] second = this.http.download("POST", this.project + "/export", null).body();

        assertThat(second).isEqualTo(first);
    }

    @Test
    @DisplayName("exports the chosen format, or only Parison's data with none")
    void exportsChosenFormats() {
        final Map<String, String> yaml = unzip(this.http.download("POST", this.project + "/export",
                "{\"formats\":{\"core.translation:table\":\"yaml-per-locale\"}}").body());
        assertThat(yaml.get("Main Table/en.yaml"))
                .isEqualTo("menu.start: \"Start\"\nmenu.quit: \"Quit\"\n");
        assertThat(yaml.get("Main Table/de.yaml")).isEqualTo("menu.start: \"Los\"\n");

        final Map<String, String> none = unzip(this.http.download("POST", this.project + "/export",
                "{\"formats\":{\"core.translation:table\":\"none\"}}").body());
        assertThat(none.keySet()).hasSize(2).allMatch(path -> path.endsWith(".json"));
    }

    @Test
    @DisplayName("refuses unknown document types and formats with the valid choices")
    void refusesUnknownChoices() {
        final HttpTestClient.Download unknownType = this.http.download("POST", this.project + "/export",
                "{\"formats\":{\"core.translation:map\":\"csv\"}}");
        assertThat(unknownType.status()).isEqualTo(422);
        assertThat(unknownType.contentType()).isEqualTo("application/problem+json");
        assertThat(detail(unknownType)).isEqualTo("The project has no document type core.translation:map; use "
                + "<module>:<type>, for example core.translation:table");
        assertThat(detail(this.http.download("POST", this.project + "/export",
                "{\"formats\":{\"core.translation:table\":\"xml\"}}")))
                .isEqualTo("The document type core.translation:table has no format \"xml\"; choose one of csv, "
                        + "yaml-per-locale or none");
    }

    @Test
    @DisplayName("imports an exported archive as a new project with the same content")
    void importsExportedArchive() {
        final byte[] archive = this.http.download("POST", this.project + "/export", null).body();

        final HttpTestClient.Answer imported = this.http.upload("/api/v1/projects/import?name=Copy",
                "application/zip", archive);

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        assertThat(imported.tree().get("name").stringValue()).isEqualTo("Copy");
        assertThat(imported.tree().get("documents").intValue()).isEqualTo(1);
        final String copy = imported.location();
        assertThat(this.http.send("GET", copy, null).tree().get("modules").toString())
                .isEqualTo("[\"core.translation\"]");
        final JsonNode documents = this.http.send("GET", copy + "/documents", null).tree();
        assertThat(documents.get(0).get("name").stringValue()).isEqualTo("Main Table");
        assertThat(this.http.send("GET", copy + "/documents/" + documents.get(0).get("id").stringValue(), null)
                .tree().get("content").toString()).isEqualTo(TABLE);
    }

    @Test
    @DisplayName("carries the documents of a module the project turned off through export and import, still off")
    void carriesDocumentsOfAModuleTurnedOff() {
        assertThat(this.http.send("DELETE", this.project + "/modules/core.translation", null).status())
                .isEqualTo(204);
        final byte[] archive = this.http.download("POST", this.project + "/export", null).body();

        final HttpTestClient.Answer imported = this.http.upload("/api/v1/projects/import?name=Kept",
                "application/zip", archive);

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        assertThat(imported.tree().get("documents").intValue()).isEqualTo(1);
        final String copy = imported.location();
        assertThat(this.http.send("GET", copy, null).tree().get("modules").toString()).isEqualTo("[]");
        final JsonNode documents = this.http.send("GET", copy + "/documents", null).tree();
        assertThat(this.http.send("GET", copy + "/documents/" + documents.get(0).get("id").stringValue(), null)
                .tree().get("content").toString()).isEqualTo(TABLE);
    }

    @Test
    @DisplayName("imports an archive with a version 1 table and migrates it, taking its translations as current")
    void importsAndMigratesVersionOneTables() {
        final Map<String, String> entries = new LinkedHashMap<>(unzip(this.http.download("POST",
                this.project + "/export", null).body()));
        final ObjectNode manifest = (ObjectNode) MAPPER.readTree(entries.get("project.json"));
        ((ObjectNode) manifest.get("documents").get(0)).put("dataVersion", 1);
        entries.put("project.json", MAPPER.writeValueAsString(manifest));
        entries.replaceAll((path, text) -> path.startsWith(".parison/documents/")
                ? "{\"sourceLocale\":\"en\",\"locales\":[\"en\",\"de\"],\"entries\":[{\"id\":"
                        + "\"019a0000-0000-7000-8000-000000000001\",\"key\":\"menu.start\",\"texts\":{\"en\":\"Start\","
                        + "\"de\":\"Los\"},\"note\":\"Button\"},{\"id\":\"019a0000-0000-7000-8000-000000000002\","
                        + "\"key\":\"menu.quit\",\"texts\":{\"en\":\"Quit\"}}]}"
                : text);

        final HttpTestClient.Answer imported = this.http.upload("/api/v1/projects/import?name=Old", "application/zip",
                zip(entries));

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final JsonNode documents = this.http.send("GET", imported.location() + "/documents", null).tree();
        assertThat(documents.get(0).get("progress").toString()).isEqualTo("[{\"kind\":\"LANGUAGE\",\"id\":\"de\","
                + "\"done\":1,\"total\":2,\"breakdown\":{\"MISSING\":1,\"DONE\":1}}]");
        final JsonNode document = this.http.send("GET", imported.location() + "/documents/"
                + documents.get(0).get("id").stringValue(), null).tree();
        assertThat(document.get("summary").get("dataVersion").intValue()).isEqualTo(5);
        assertThat(document.get("content").toString()).isEqualTo(TABLE.replace("{\"text\":\"Los\"}",
                "{\"text\":\"Los\",\"basis\":\"e4bb9f1ece9af926\"}"));
    }

    @Test
    @DisplayName("carries the project description through export and import, and leaves out an absent one")
    void carriesDescription() {
        final byte[] plainArchive = this.http.download("POST", this.project + "/export", null).body();
        assertThat(MAPPER.readTree(unzip(plainArchive).get("project.json")).has("projectDescription")).isFalse();
        final long version = this.http.send("GET", this.project, null).tree().get("version").longValue();
        assertThat(this.http.send("PATCH", this.project, HttpTestClient.json(Map.of("description",
                "Strings of the game", "version", version))).status()).isEqualTo(200);

        final byte[] archive = this.http.download("POST", this.project + "/export", null).body();
        final JsonNode manifest = MAPPER.readTree(unzip(archive).get("project.json"));
        assertThat(manifest.get("projectName").stringValue()).isEqualTo("Starely Game");
        assertThat(manifest.get("projectDescription").stringValue()).isEqualTo("Strings of the game");
        final HttpTestClient.Answer imported = this.http.upload("/api/v1/projects/import", "application/zip",
                archive);

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final JsonNode copy = this.http.send("GET", imported.location(), null).tree();
        assertThat(copy.get("name").stringValue()).isEqualTo("Starely Game");
        assertThat(copy.get("description").stringValue()).isEqualTo("Strings of the game");
        final HttpTestClient.Answer plainCopy = this.http.upload("/api/v1/projects/import", "application/zip",
                plainArchive);
        assertThat(plainCopy.status()).as(plainCopy.body()).isEqualTo(201);
        assertThat(this.http.send("GET", plainCopy.location(), null).tree().get("description").isNull()).isTrue();
    }

    @Test
    @DisplayName("refuses archives that are not ZIP files, have unsafe names, need missing modules or bad data")
    void refusesInvalidArchives() {
        final int before = this.projectCount();

        assertThat(this.http.upload("/api/v1/projects/import", "application/zip",
                "not a zip".getBytes(StandardCharsets.UTF_8)).detail())
                .isEqualTo("The archive is empty or not a ZIP file");
        assertThat(this.http.upload("/api/v1/projects/import", "application/zip", zip(Map.of("../evil", "x")))
                .detail()).isEqualTo("The archive has an unsafe entry name: ../evil");
        final HttpTestClient.Answer foreign = this.http.upload("/api/v1/projects/import", "application/zip",
                zip(Map.of("readme.txt", "x")));
        assertThat(foreign.detail()).isEqualTo("The archive has no project.json; it is not a Parison archive");
        assertThat(foreign.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:not-parison-archive");
        assertThat(this.http.upload("/api/v1/projects/import", "application/zip", zip(Map.of("project.json",
                "{\"formatVersion\":1,\"parisonVersion\":\"0.1.0\",\"projectName\":\"X\",\"modules\":[{\"id\":"
                + "\"acme.missing\",\"version\":\"1.0.0\"}],\"documents\":[]}"))).detail())
                .isEqualTo("The archive needs the modules acme.missing, which are not installed on this server or "
                        + "failed to load");
        assertThat(this.http.upload("/api/v1/projects/import", "application/zip", zip(Map.of("project.json",
                "{\"formatVersion\":4}"))).detail()).isEqualTo("The archive has format version 4, but this Parison "
                + "reads format versions up to 3; update Parison");

        final Map<String, String> broken = new LinkedHashMap<>(unzip(this.http.download("POST",
                this.project + "/export", null).body()));
        broken.replaceAll((path, text) -> path.startsWith(".parison/")
                ? text.replace("\"sourceLocale\" : \"en\"", "\"sourceLocale\" : \"fr\"")
                : text);
        assertThat(broken.values()).anyMatch(text -> text.contains("\"sourceLocale\" : \"fr\""));
        final HttpTestClient.Answer invalid = this.http.upload("/api/v1/projects/import", "application/zip",
                zip(broken));
        assertThat(invalid.status()).isEqualTo(422);
        assertThat(invalid.detail()).startsWith("The document \"Main Table\" is not a valid core.translation:table: ");
        assertThat(this.projectCount()).isEqualTo(before);
    }

    @Test
    @DisplayName("lets viewers export and hides the project from non-members")
    void checksAccess() {
        final HttpTestClient viewer = this.http.createUser(this.port, "vik");
        final HttpTestClient stranger = this.http.createUser(this.port, "stan");
        this.http.send("PUT", this.project + "/members/vik", HttpTestClient.json(Map.of("role", "VIEWER")));

        assertThat(viewer.download("POST", this.project + "/export", null).status()).isEqualTo(200);
        assertThat(stranger.download("POST", this.project + "/export", null).status()).isEqualTo(404);
    }

    /**
     * Returns the detail of a problem document that came back instead of a download.
     *
     * @param download the answer
     * @return the detail text
     */
    @NotNull
    private static String detail(@NotNull final HttpTestClient.Download download) {
        return MAPPER.readTree(new String(download.body(), StandardCharsets.UTF_8)).get("detail").stringValue();
    }

    /**
     * Counts the projects the administrator sees.
     *
     * @return the number of projects
     */
    private int projectCount() {
        return this.http.send("GET", "/api/v1/projects", null).tree().size();
    }

    /**
     * Reads every entry of an archive as UTF-8 text.
     *
     * @param archive the archive
     * @return the entries by name, in archive order
     */
    @NotNull
    private static Map<String, String> unzip(@NotNull final byte[] archive) {
        final Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            ZipEntry entry = zip.getNextEntry();
            while (entry != null) {
                entries.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
                entry = zip.getNextEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return entries;
    }

    /**
     * Writes text entries into an archive.
     *
     * @param entries the entries by name, in order
     * @return the archive
     */
    @NotNull
    private static byte[] zip(@NotNull final Map<String, String> entries) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (final Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return bytes.toByteArray();
    }
}
