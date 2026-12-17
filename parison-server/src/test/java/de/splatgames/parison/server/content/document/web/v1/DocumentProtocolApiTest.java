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

package de.splatgames.parison.server.content.document.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Checks over real HTTP the document protocol the browser's document store relies on: entity tags and 304, reads that
 * do not count as opening, the typed 409 problems, the data version on every save, and the stateless migrations.
 *
 * <p>The module {@code acme.notes} has data version 2; its fix from version 1 fails on purpose for the text
 * {@code explode}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "parison.http.max-body-bytes=" + DocumentProtocolApiTest.BODY_LIMIT)
@ActiveProfiles("test")
final class DocumentProtocolApiTest {

    /**
     * The directory with the notes module jar.
     */
    private static final Path MODULES = DocumentMigrationTest.buildModules("protocol-modules");

    /**
     * The problem type prefix.
     */
    private static final String PROBLEM = "urn:parison:problem:";

    /**
     * The request body limit of the server under test, smaller than the default so the test sends little.
     */
    static final int BODY_LIMIT = 65_536;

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
     * Stores documents, to put documents of other data versions and modules in place.
     */
    @Autowired
    private DocumentRepository documents;

    /**
     * The administrator, owner of the project under test.
     */
    private HttpTestClient http;

    /**
     * The id of the project under test.
     */
    private UUID projectId;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * Points the server at the directory with the notes module.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void createProject() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
        final HttpTestClient.Answer created = this.http.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Protocol " + RUN.incrementAndGet())));
        this.projectId = UUID.fromString(created.tree().get("id").stringValue());
        this.project = created.location();
        assertThat(this.http.send("PUT", this.project + "/modules/acme.notes", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("every read and save carries ETag W/\"v<version>\", and a matching If-None-Match gets 304")
    void answersConditionalReads() {
        final String document = this.notes("Tagged");

        final HttpResponse<String> read = this.http.exchange("GET", document, Map.of());
        final HttpResponse<String> unchanged = this.http.exchange("GET", document + "?open=false",
                Map.of("If-None-Match", "\"v0\""));
        final HttpTestClient.Answer saved = this.save(document, "{\"lines\":[\"a\"]}", 2, 0);
        final HttpResponse<String> changed = this.http.exchange("GET", document + "?open=false",
                Map.of("If-None-Match", "\"v0\""));

        assertThat(read.headers().firstValue("ETag")).hasValue("W/\"v0\"");
        assertThat(unchanged.statusCode()).isEqualTo(304);
        assertThat(unchanged.body()).isEmpty();
        assertThat(unchanged.headers().firstValue("ETag")).hasValue("W/\"v0\"");
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        assertThat(changed.statusCode()).isEqualTo(200);
        assertThat(changed.headers().firstValue("ETag")).hasValue("W/\"v1\"");
        assertThat(changed.body()).contains("\"lines\":[\"a\"]").contains("\"dataVersion\":2");
        assertThat(this.http.exchange("GET", document, Map.of("If-None-Match", "W/\"v1\"")).statusCode())
                .isEqualTo(304);
    }

    @Test
    @DisplayName("a read with open=false does not count as opening the document")
    void backgroundReadsOpenNothing() {
        final String document = this.notes("Watched");
        final String name = "viewer" + RUN.incrementAndGet();
        final HttpTestClient viewer = this.http.createUser(this.port, name);
        assertThat(this.http.send("PUT", this.project + "/members/" + name, HttpTestClient.json(Map.of("role",
                "VIEWER"))).status()).isEqualTo(200);

        assertThat(viewer.send("GET", document + "?open=false", null).status()).isEqualTo(200);
        assertThat(viewer.send("GET", "/api/v1/me/recent-documents", null).tree().isEmpty()).isTrue();

        assertThat(viewer.send("GET", document, null).status()).isEqualTo(200);
        assertThat(viewer.send("GET", "/api/v1/me/recent-documents", null).tree().get(0).get("document")
                .get("name").stringValue()).isEqualTo("Watched");
    }

    @Test
    @DisplayName("an outdated version is a typed version-conflict")
    void typesVersionConflicts() {
        final String document = this.notes("Raced");
        assertThat(this.save(document, "{\"lines\":[\"mine\"]}", 2, 0).status()).isEqualTo(200);

        final HttpTestClient.Answer outdated = this.save(document, "{\"lines\":[\"theirs\"]}", 2, 0);

        assertThat(outdated.status()).isEqualTo(409);
        assertThat(outdated.contentType()).isEqualTo("application/problem+json");
        assertThat(outdated.tree().get("type").stringValue()).isEqualTo(PROBLEM + "version-conflict");
        assertThat(outdated.tree().get("title").stringValue()).isEqualTo("Version conflict");
        assertThat(outdated.tree().get("status").intValue()).isEqualTo(409);
        assertThat(outdated.tree().get("instance").stringValue()).isEqualTo(document + "/content");
        assertThat(outdated.detail()).isEqualTo("The document was changed in the meantime (version 1, expected 0); "
                + "reload it and try again");
    }

    @Test
    @DisplayName("content in another data version is a typed data-version, checked before the version")
    void typesDataVersionOnSave() {
        final String document = this.notes("Old editor");

        final HttpTestClient.Answer older = this.save(document, "{\"text\":\"a\"}", 1, 0);
        final HttpTestClient.Answer both = this.save(document, "{\"text\":\"a\"}", 1, 7);

        assertThat(older.status()).isEqualTo(409);
        assertThat(older.tree().get("type").stringValue()).isEqualTo(PROBLEM + "data-version");
        assertThat(older.tree().get("title").stringValue()).isEqualTo("Data version mismatch");
        assertThat(older.detail()).isEqualTo("The content is in data version 1, but the installed module acme.notes "
                + "has data version 2; reload the editor, and migrate unsaved content before saving it");
        assertThat(both.tree().get("type").stringValue()).isEqualTo(PROBLEM + "data-version");
        assertThat(this.http.send("GET", document, null).tree().get("summary").get("version").longValue())
                .as("nothing was stored").isZero();
    }

    @Test
    @DisplayName("a save without a data version is refused with 422")
    void requiresDataVersion() {
        final String document = this.notes("Unversioned");

        final HttpTestClient.Answer missing = this.http.send("PUT", document + "/content",
                "{\"content\":{\"lines\":[]},\"version\":0}");

        assertThat(missing.status()).isEqualTo(422);
        assertThat(missing.tree().has("type")).as("an untyped problem").isFalse();
        assertThat(missing.detail()).isEqualTo("The data version is missing; send the data version of the content, "
                + "so content written for another version of the module is not stored");
    }

    @Test
    @DisplayName("a stored document newer than the module is a typed data-version on read")
    void typesNewerDocuments() {
        final DocumentEntity stored = this.store("acme.notes", "notes", "Future", 3, "{\"lines\":[]}");

        final HttpTestClient.Answer read = this.http.send("GET", this.path(stored), null);

        assertThat(read.status()).isEqualTo(409);
        assertThat(read.tree().get("type").stringValue()).isEqualTo(PROBLEM + "data-version");
    }

    @Test
    @DisplayName("a failing fix is a typed migration-failed on read, and the document stays as stored")
    void typesFailedMigrations() {
        final DocumentEntity stored = this.store("acme.notes", "notes", "Broken", 1, "{\"text\":\"explode\"}");

        final HttpTestClient.Answer read = this.http.send("GET", this.path(stored), null);

        assertThat(read.status()).isEqualTo(409);
        assertThat(read.tree().get("type").stringValue()).isEqualTo(PROBLEM + "migration-failed");
        assertThat(read.tree().get("title").stringValue()).isEqualTo("Migration failed");
        assertThat(read.detail()).isEqualTo("Migrating the document from data version 1 to 2 failed in the module "
                + "acme.notes; the server log has the details");
        assertThat(this.documents.findById(stored.id()).orElseThrow().dataVersion()).isEqualTo(1);
    }

    @Test
    @DisplayName("a document of a module that is not installed is a typed module-missing on read, save and migration")
    void typesMissingModules() {
        final DocumentEntity stored = this.store("acme.gone", "sheet", "Orphan", 1, "{}");

        final HttpTestClient.Answer read = this.http.send("GET", this.path(stored), null);
        final HttpTestClient.Answer save = this.save(this.path(stored), "{}", 1, 0);
        final HttpTestClient.Answer migrate = this.http.send("POST", this.path(stored) + "/migrations",
                "{\"content\":{},\"dataVersion\":1}");

        assertThat(read.status()).isEqualTo(409);
        assertThat(read.tree().get("type").stringValue()).isEqualTo(PROBLEM + "module-missing");
        assertThat(read.tree().get("title").stringValue()).isEqualTo("Module missing");
        assertThat(read.detail()).isEqualTo("The document belongs to acme.gone:sheet, which is not installed on this "
                + "server; install the module to open it");
        assertThat(save.tree().get("type").stringValue()).isEqualTo(PROBLEM + "module-missing");
        assertThat(migrate.tree().get("type").stringValue()).isEqualTo(PROBLEM + "module-missing");
    }

    @Test
    @DisplayName("migrations bring older content forward without storing anything")
    void migratesContent() {
        final String document = this.notes("Target");

        final HttpTestClient.Answer migrated = this.http.send("POST", document + "/migrations",
                "{\"content\":{\"text\":\"a\\nb\"},\"dataVersion\":1}");
        final HttpTestClient.Answer current = this.http.send("POST", document + "/migrations",
                "{\"content\":{\"lines\":[\"x\"]},\"dataVersion\":2}");

        assertThat(migrated.status()).as(migrated.body()).isEqualTo(200);
        assertThat(migrated.body()).isEqualTo("{\"content\":{\"lines\":[\"a\",\"b\"]},\"dataVersion\":2}");
        assertThat(current.body()).isEqualTo("{\"content\":{\"lines\":[\"x\"]},\"dataVersion\":2}");
        final JsonNode summary = this.http.send("GET", document, null).tree().get("summary");
        assertThat(summary.get("version").longValue()).isZero();
        assertThat(this.http.send("GET", document, null).tree().get("content").toString())
                .isEqualTo("{\"lines\":[]}");
    }

    @Test
    @DisplayName("migrations refuse newer content, report failing fixes and check their input")
    void refusesInvalidMigrations() {
        final String document = this.notes("Checked");

        final HttpTestClient.Answer newer = this.http.send("POST", document + "/migrations",
                "{\"content\":{},\"dataVersion\":3}");
        final HttpTestClient.Answer failing = this.http.send("POST", document + "/migrations",
                "{\"content\":{\"text\":\"explode\"},\"dataVersion\":1}");
        final HttpTestClient.Answer missing = this.http.send("POST", document + "/migrations",
                "{\"content\":{}}");
        final HttpTestClient.Answer zero = this.http.send("POST", document + "/migrations",
                "{\"content\":{},\"dataVersion\":0}");
        final HttpTestClient.Answer rejected = this.http.send("POST", document + "/migrations",
                "{\"content\":{\"lines\":7},\"dataVersion\":2}");

        assertThat(newer.status()).isEqualTo(409);
        assertThat(newer.tree().get("type").stringValue()).isEqualTo(PROBLEM + "data-version");
        assertThat(newer.detail()).isEqualTo("The content has data version 3, but the installed module acme.notes "
                + "knows versions up to 2; install a newer version of the module");
        assertThat(failing.status()).isEqualTo(409);
        assertThat(failing.tree().get("type").stringValue()).isEqualTo(PROBLEM + "migration-failed");
        assertThat(failing.detail()).as("no exception of the module reaches the client").isEqualTo("Migrating the "
                + "content from data version 1 to 2 failed in the module acme.notes; the server log has the details");
        assertThat(missing.status()).isEqualTo(422);
        assertThat(missing.detail()).isEqualTo("The data version is missing; send the data version the content is in");
        assertThat(zero.status()).isEqualTo(422);
        assertThat(zero.detail()).isEqualTo("The data version must be positive; it is 0");
        assertThat(rejected.status()).isEqualTo(422);
    }

    @Test
    @DisplayName("migrations follow the project access rules")
    void migrationsNeedMembership() {
        final String document = this.notes("Private");
        final HttpTestClient stranger = this.http.createUser(this.port, "stranger" + RUN.incrementAndGet());

        assertThat(stranger.send("POST", document + "/migrations", "{\"content\":{},\"dataVersion\":2}").status())
                .isEqualTo(404);
    }

    @Test
    @DisplayName("a viewer may migrate, and a document of another project is not found under this project")
    void migrationsNeedOnlyReading() {
        final String document = this.notes("Shared");
        final String name = "reader" + RUN.incrementAndGet();
        final HttpTestClient viewer = this.http.createUser(this.port, name);
        assertThat(this.http.send("PUT", this.project + "/members/" + name, HttpTestClient.json(Map.of("role",
                "VIEWER"))).status()).isEqualTo(200);
        final String other = this.http.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Other " + RUN.incrementAndGet()))).location();
        assertThat(this.http.send("PUT", other + "/modules/acme.notes", null).status()).isEqualTo(200);
        final String foreign = this.http.send("POST", other + "/documents", HttpTestClient.json(Map.of("module",
                "acme.notes", "type", "notes", "name", "Foreign"))).location();
        final String foreignId = foreign.substring(foreign.lastIndexOf('/') + 1);

        final HttpTestClient.Answer migrated = viewer.send("POST", document + "/migrations",
                "{\"content\":{\"text\":\"a\"},\"dataVersion\":1}");
        final HttpTestClient.Answer crossed = this.http.send("POST", this.project + "/documents/" + foreignId
                + "/migrations", "{\"content\":{\"text\":\"a\"},\"dataVersion\":1}");

        assertThat(migrated.status()).as(migrated.body()).isEqualTo(200);
        assertThat(migrated.body()).isEqualTo("{\"content\":{\"lines\":[\"a\"]},\"dataVersion\":2}");
        assertThat(crossed.status()).isEqualTo(404);
        assertThat(this.http.send("POST", foreign + "/migrations", "{\"content\":{\"text\":\"a\"},"
                + "\"dataVersion\":1}").status()).as("under its own project").isEqualTo(200);
    }

    @Test
    @DisplayName("bodies are checked strictly: null content is missing, and numbers are never converted")
    void checksBodiesStrictly() {
        final String document = this.notes("Strict");

        final HttpTestClient.Answer nullSave = this.http.send("PUT", document + "/content",
                "{\"content\":null,\"dataVersion\":2,\"version\":0}");
        final HttpTestClient.Answer nullMigration = this.http.send("POST", document + "/migrations",
                "{\"content\":null,\"dataVersion\":2}");

        assertThat(nullSave.status()).isEqualTo(422);
        assertThat(nullSave.detail()).isEqualTo("The content is missing");
        assertThat(nullMigration.status()).isEqualTo(422);
        assertThat(nullMigration.detail()).isEqualTo("The content is missing");
        for (final String dataVersion : List.of("1.5", "2.0", "\"2\"", "99999999999", "true", "[2]")) {
            final HttpTestClient.Answer save = this.http.send("PUT", document + "/content",
                    "{\"content\":{\"lines\":[]},\"dataVersion\":" + dataVersion + ",\"version\":0}");
            final HttpTestClient.Answer migration = this.http.send("POST", document + "/migrations",
                    "{\"content\":{\"lines\":[]},\"dataVersion\":" + dataVersion + "}");
            assertThat(save.status()).as(dataVersion).isEqualTo(422);
            assertThat(save.detail()).as(dataVersion).startsWith("The data version must be a whole number");
            assertThat(migration.status()).as(dataVersion).isEqualTo(422);
        }
        final HttpTestClient.Answer version = this.http.send("PUT", document + "/content",
                "{\"content\":{\"lines\":[]},\"dataVersion\":2,\"version\":\"0\"}");
        assertThat(version.status()).isEqualTo(422);
        assertThat(version.detail()).isEqualTo("The version must be a whole number; it is \"0\"");
        assertThat(this.http.send("GET", document, null).tree().get("summary").get("version").longValue())
                .as("nothing was stored").isZero();
    }

    @Test
    @DisplayName("a body that is no JSON is a 400 problem document")
    void answersUnreadableBodies() {
        final String document = this.notes("Garbled");

        final HttpTestClient.Answer garbled = this.http.send("POST", document + "/migrations", "{\"content\":");

        assertThat(garbled.status()).isEqualTo(400);
        assertThat(garbled.contentType()).isEqualTo("application/problem+json");
        assertThat(garbled.detail()).isEqualTo("The request body is missing, is not valid JSON, or has a value of the "
                + "wrong type for this endpoint");
    }

    @Test
    @DisplayName("a body above the limit is a 413 problem document, announced or not")
    void limitsBodies() {
        final String document = this.notes("Big");
        final String text = "x".repeat(BODY_LIMIT);
        final String big = "{\"content\":{\"lines\":[\"" + text + "\"]},\"dataVersion\":2}";
        final String fits = "{\"content\":{\"lines\":[\"" + text.substring(100) + "\"]},\"dataVersion\":2}";

        final HttpTestClient.Answer announced = this.http.send("POST", document + "/migrations", big);
        final HttpTestClient.Answer unsized = this.http.sendUnsized("POST", document + "/migrations",
                big.getBytes(StandardCharsets.UTF_8));
        final HttpTestClient.Answer small = this.http.sendUnsized("POST", document + "/migrations",
                fits.getBytes(StandardCharsets.UTF_8));

        assertThat(announced.status()).isEqualTo(413);
        assertThat(announced.contentType()).isEqualTo("application/problem+json");
        assertThat(announced.detail()).isEqualTo("The request body is larger than " + BODY_LIMIT + " bytes; send "
                + "less at once");
        assertThat(unsized.status()).isEqualTo(413);
        assertThat(unsized.contentType()).isEqualTo("application/problem+json");
        assertThat(unsized.detail()).isEqualTo(announced.detail());
        assertThat(small.status()).as(small.body()).isEqualTo(200);
    }

    @Test
    @DisplayName("the OpenAPI document describes the migrations endpoint and the conditional read")
    void openApiDescribesProtocol() {
        assertThat(this.http.send("GET", "/v3/api-docs", null).body())
                .contains("\"/api/v1/projects/{projectId}/documents/{documentId}/migrations\"")
                .contains("\"summary\":\"Migrates content to the current data version\"")
                .contains("\"MigrationRequest\"")
                .contains("\"MigrationResponse\"")
                .contains("If-None-Match")
                .contains("urn:parison:problem:version-conflict");
        final JsonNode schemas = this.http.send("GET", "/v3/api-docs", null).tree().get("components")
                .get("schemas");
        assertThat(schemas.get("MigrationRequest").get("properties").get("dataVersion").get("type").stringValue())
                .as("documented as a number although it is read as a JSON value").isEqualTo("integer");
        assertThat(schemas.get("ReplaceContent").get("properties").get("version").get("type").stringValue())
                .isEqualTo("integer");
    }

    /**
     * Creates a notes document in the project under test.
     *
     * @param name the document name
     * @return the path of the document
     */
    @NotNull
    private String notes(@NotNull final String name) {
        final HttpTestClient.Answer created = this.http.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "acme.notes", "type", "notes", "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Saves content.
     *
     * @param document    the path of the document
     * @param content     the content as JSON text
     * @param dataVersion the data version to send
     * @param version     the version to send
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer save(@NotNull final String document,
                                       @NotNull final String content,
                                       final int dataVersion,
                                       final long version) {
        return this.http.send("PUT", document + "/content", "{\"content\":" + content + ",\"dataVersion\":"
                + dataVersion + ",\"version\":" + version + "}");
    }

    /**
     * Stores a document directly, bypassing the module's checks.
     *
     * @param module      the module id
     * @param type        the document type
     * @param name        the document name
     * @param dataVersion the data version
     * @param content     the stored JSON text
     * @return the stored document
     */
    @NotNull
    private DocumentEntity store(@NotNull final String module,
                                 @NotNull final String type,
                                 @NotNull final String name,
                                 final int dataVersion,
                                 @NotNull final String content) {
        return this.documents.save(new DocumentEntity(UUID.fromString(StableIds.next()), this.projectId, module, type,
                name, dataVersion, content, Instant.now()));
    }

    /**
     * Returns the path of a stored document.
     *
     * @param document the document
     * @return its path
     */
    @NotNull
    private String path(@NotNull final DocumentEntity document) {
        return this.project + "/documents/" + document.id();
    }
}
