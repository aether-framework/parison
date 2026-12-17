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
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import javax.imageio.ImageIO;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Tests files in formats and archives end to end with the sheets of {@code test.contributor}, whose manifest format
 * names its image and sprites by relative paths and its roster by the roster file's path: exports with files at their
 * places, archive round trips with pinned revisions, imports of files from elsewhere that resolve, list and later heal
 * paths, hidden files, and archives of the previous format version.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class FilesInFormatsApiTest {

    /**
     * The directory with the jars of Translation and the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Numbers the projects and people of the tests.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The path of an import of files from elsewhere.
     */
    private static final String IMPORT_FILES = "/api/v1/projects/import-files";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads the tables the answers do not show.
     */
    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    /**
     * The owner of the test project.
     */
    private HttpTestClient owner;

    /**
     * An editor of the test project.
     */
    private HttpTestClient editor;

    /**
     * A name part unique to the test.
     */
    private String suffix;

    /**
     * The path of the test project.
     */
    private String project;

    /**
     * Points the server at the directory with the module jars.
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
        this.suffix = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.owner = admin.createUser(this.port, "fif" + this.suffix);
        this.editor = admin.createUser(this.port, "fie" + this.suffix);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Files " + this.suffix))).location();
        assertThat(this.owner.send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/members/fie" + this.suffix, HttpTestClient.json(Map.of(
                "role", "EDITOR"))).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("an export puts files at their places and formats name them and other documents by relative paths")
    void exportsRelativePaths() {
        final String images = this.folder("Images", null);
        final String sheets = this.folder("Sheets", null);
        final String rosters = this.folder("Rosters", null);
        final byte[] forestBytes = png(8, 4);
        final JsonNode forest = this.upload(this.owner, this.project, "forest.png", forestBytes, images);
        final String cast = this.create("roster", "Cast", rosters);
        final String sheet = this.create("sheet", "Harbor", sheets);
        this.saveSheet(sheet, ref(forest), List.of(ref(forest)), id(cast));

        final Map<String, byte[]> archive = unzip(this.owner.download("POST", this.project + "/export", null)
                .body());

        assertThat(archive).containsKeys("Images/forest.png", "Rosters/Cast.csv", "Sheets/Harbor.manifest");
        assertThat(archive.get("Images/forest.png")).isEqualTo(forestBytes);
        assertThat(text(archive.get("Sheets/Harbor.manifest"))).isEqualTo("""
                title t
                image ../Images/forest.png 8x4
                sprite s0 ../Images/forest.png
                roster ../Rosters/Cast.csv
                """);
        final JsonNode manifest = new HttpTestClient.Answer(200, "", "", text(archive.get("project.json"))).tree();
        assertThat(manifest.get("formatVersion").intValue()).isEqualTo(3);
        assertThat(manifest.has("keptFiles")).isFalse();
        final JsonNode file = manifest.get("files").get(0);
        assertThat(file.get("path").stringValue()).isEqualTo("Images/forest.png");
        assertThat(file.get("sha256").stringValue()).isEqualTo(sha256(forestBytes));
        assertThat(file.get("mediaType").stringValue()).isEqualTo("image/png");
        assertThat(file.get("revision").intValue()).isEqualTo(1);

        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import?name=Copy"
                + RUN.incrementAndGet(), "application/zip", this.owner.download("POST", this.project + "/export",
                null).body());
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final String copy = imported.location();
        final JsonNode copied = this.content(this.owner, copy, "Harbor");
        final String copiedForest = this.files(this.owner, copy).get("forest.png").get("id").stringValue();
        assertThat(copied.get("image").get("asset").stringValue()).isEqualTo(copiedForest);
        assertThat(text(unzip(this.owner.download("POST", copy + "/export", null).body())
                .get("Sheets/Harbor.manifest"))).startsWith("title t\nimage ../Images/forest.png 8x4\n");
    }

    @Test
    @DisplayName("an archive import refuses a file whose bytes are not those its manifest names")
    void checksHashes() {
        this.upload(this.owner, this.project, "logo.png", png(4, 4), null);
        final Map<String, byte[]> archive = unzip(this.owner.download("POST", this.project + "/export", null)
                .body());
        archive.put("logo.png", png(5, 5));

        final HttpTestClient.Answer refused = this.owner.upload("/api/v1/projects/import", "application/zip",
                LayoutImportApiTest.zip(archive));

        assertThat(refused.status()).as(refused.body()).isEqualTo(422);
        assertThat(refused.detail()).contains("logo.png").contains("does not hold the bytes");
    }

    @Test
    @DisplayName("a reference that pins an older revision keeps it through an export and an import")
    void pinsSurvive() {
        final JsonNode image = this.upload(this.owner, this.project, "image.png", png(8, 8), null);
        this.replace(image, png(16, 16));
        final String sheet = this.create("sheet", "Frozen", null);
        this.saveSheet(sheet, pinned(image, 1), List.of(ref(image)), null);

        final Map<String, byte[]> archive = unzip(this.owner.download("POST", this.project + "/export", null)
                .body());
        assertThat(archive).containsKey(".parison/files/" + id(image) + "/1");
        assertThat(text(archive.get("Frozen.manifest"))).startsWith("title t\nimage image.png 8x8\n");
        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import?name=Pins"
                + RUN.incrementAndGet(), "application/zip", LayoutImportApiTest.zip(archive));

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        assertThat(imported.tree().get("notes").toString()).doesNotContain("pin-dropped");
        final String copy = imported.location();
        final JsonNode file = this.files(this.owner, copy).get("image.png");
        assertThat(file.get("revisions").intValue()).isEqualTo(2);
        final JsonNode content = this.content(this.owner, copy, "Frozen");
        assertThat(content.get("image").get("asset").stringValue()).isEqualTo(file.get("id").stringValue());
        assertThat(content.get("image").get("revision").intValue()).isEqualTo(1);
        assertThat(content.get("sprites").get(0).get("image").has("revision")).isFalse();
        final JsonNode revisions = this.owner.send("GET", copy + "/assets/" + file.get("id").stringValue()
                + "/revisions", null).tree();
        assertThat(revisions.toString()).contains("\"width\":8").contains("\"width\":16");
        assertThat(this.owner.send("GET", copy + "/references/unavailable", null).tree().size()).isZero();
    }

    @Test
    @DisplayName("a file in a folder the exporting person does not see is missing for the format")
    void hidesHiddenFiles() {
        final String secret = this.folder("Secret", null);
        this.restrictView(secret);
        final JsonNode hidden = this.upload(this.owner, this.project, "secret.png", png(8, 8), secret);
        final String sheet = this.create("sheet", "Open", null);
        this.saveSheet(sheet, ref(hidden), List.of(), null);

        final Map<String, byte[]> seen = unzip(this.editor.download("POST", this.project + "/export", null).body());
        final Map<String, byte[]> all = unzip(this.owner.download("POST", this.project + "/export", null).body());

        assertThat(text(seen.get("Open.manifest"))).isEqualTo("title t\nimage -\n");
        assertThat(seen.keySet()).noneMatch(path -> path.startsWith("Secret"));
        assertThat(text(all.get("Open.manifest"))).isEqualTo("title t\nimage Secret/secret.png 8x8\n");
    }

    @Test
    @DisplayName("files a document names are brought in first, the paths files name resolve, and the rest are listed")
    void importsAndLists() {
        final HttpTestClient.Answer imported = this.importHarbor();

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final JsonNode note = note(imported.tree(), "paths-unresolved");
        assertThat(note.get("name").stringValue()).isEqualTo("harbor");
        assertThat(note.get("path").stringValue()).isEqualTo("Sheets");
        assertThat(texts(note.get("paths"))).containsExactly("Images/hero.png", "../../outside.png");
        final String copy = imported.location();
        final JsonNode content = this.content(this.owner, copy, "harbor");
        final Map<String, JsonNode> files = this.files(this.owner, copy);
        assertThat(files.keySet()).as("a file no document names stays left out by default").containsExactly(
                "forest.png");
        assertThat(content.get("image").get("asset").stringValue()).isEqualTo(files.get("forest.png").get("id")
                .stringValue());
        assertThat(content.get("sprites").size()).as("a path that leaves the upload names nothing").isEqualTo(1);
        assertThat(content.get("roster").get("document").stringValue()).isEqualTo(this.documentId(this.owner, copy,
                "cast"));
        assertThat(content.get("lead").get("name").stringValue()).as("the linking pass read the roster")
                .isEqualTo("Mia");
        final JsonNode unavailable = this.owner.send("GET", copy + "/references/unavailable", null).tree();
        assertThat(unavailable.toString()).contains(content.get("sprites").get(0).get("image").get("asset")
                .stringValue());
    }

    @Test
    @DisplayName("a file uploaded to a place a document waits for becomes the file the document shows")
    void healsByUpload() {
        final String copy = this.importHarbor().location();
        final String waiting = this.content(this.owner, copy, "harbor").get("sprites").get(0).get("image")
                .get("asset").stringValue();

        final JsonNode hero = this.upload(this.owner, copy, "hero.png", png(4, 4), this.folderId(copy, "Images"));

        assertThat(id(hero)).isEqualTo(waiting);
        assertThat(this.owner.send("GET", copy + "/references/unavailable", null).tree().size()).isZero();
        final JsonNode uses = this.owner.send("GET", copy + "/assets/" + id(hero) + "/uses", null).tree();
        assertThat(uses.get("documents").toString()).contains("\"name\":\"harbor\"");
        assertThat(text(unzip(this.owner.download("POST", copy + "/export", null).body())
                .get("Sheets/harbor.manifest"))).contains("sprite hero ../Images/hero.png\n");
    }

    @Test
    @DisplayName("a file moved and renamed to a place a document waits for becomes the file the document shows")
    void healsByMove() {
        final String copy = this.importHarbor().location();
        final JsonNode other = this.upload(this.owner, copy, "other.png", png(4, 4), null);
        final long before = this.summary(this.owner, copy, "harbor").get("version").longValue();

        final HttpTestClient.Answer moved = this.owner.send("PATCH", copy + "/assets/" + id(other),
                HttpTestClient.json(Map.of("name", "hero.png", "folder", this.folderId(copy, "Images"),
                        "version", other.get("version").longValue())));

        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        final JsonNode content = this.content(this.owner, copy, "harbor");
        assertThat(content.get("sprites").get(0).get("image").get("asset").stringValue()).isEqualTo(id(other));
        assertThat(this.summary(this.owner, copy, "harbor").get("version").longValue()).isGreaterThan(before);
        assertThat(this.owner.send("GET", copy + "/references/unavailable", null).tree().size()).isZero();
        final JsonNode uses = this.owner.send("GET", copy + "/assets/" + id(other) + "/uses", null).tree();
        assertThat(uses.get("documents").toString()).contains("\"name\":\"harbor\"");
    }

    @Test
    @DisplayName("an exported place a document waits for survives an archive round trip and heals there")
    void pendingSurvivesArchives() {
        final String copy = this.importHarbor().location();
        final byte[] archive = this.owner.download("POST", copy + "/export", null).body();
        assertThat(text(unzip(archive).get("Sheets/harbor.manifest"))).contains("sprite hero ../Images/hero.png\n");

        final HttpTestClient.Answer again = this.owner.upload("/api/v1/projects/import?name=Again"
                + RUN.incrementAndGet(), "application/zip", archive);

        assertThat(again.status()).as(again.body()).isEqualTo(201);
        final String waiting = this.content(this.owner, again.location(), "harbor").get("sprites").get(0)
                .get("image").get("asset").stringValue();
        final JsonNode hero = this.upload(this.owner, again.location(), "hero.png", png(4, 4),
                this.folderId(again.location(), "Images"));
        assertThat(id(hero)).isEqualTo(waiting);
    }

    @Test
    @DisplayName("an archive of the previous format version imports its kept files as files and drops their pins")
    void importsOldArchives() {
        final String folder = "019a0000-0000-7000-8000-00000000f001";
        final String document = "019a0000-0000-7000-8000-00000000d001";
        final String kept = "019a0000-0000-7000-8000-00000000a001";
        final Map<String, byte[]> archive = new LinkedHashMap<>();
        archive.put("project.json", HttpTestClient.json(Map.of("formatVersion", 2, "parisonVersion", "0.1.0",
                "projectName", "Old", "pathLimitsLifted", false,
                "modules", List.of(Map.of("id", ContributorFixture.ID, "version", "1.0.0")),
                "folders", List.of(Map.of("id", folder, "name", "Art", "path", "Art")),
                "documents", List.of(Map.of("id", document, "module", ContributorFixture.ID, "type", "sheet",
                        "name", "Cover", "folder", folder, "dataVersion", 1, "files", List.of())),
                "keptFiles", List.of(Map.of("id", kept, "name", "logo.png", "folder", folder,
                        "path", "Art/logo.png")))).getBytes(StandardCharsets.UTF_8));
        archive.put(".parison/documents/" + document + ".json", HttpTestClient.json(Map.of("title", "c",
                "image", Map.of("asset", kept, "revision", 3), "sprites", List.of(), "languages", List.of()))
                .getBytes(StandardCharsets.UTF_8));
        archive.put("Art/logo.png", png(4, 4));

        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import?name=Old"
                + RUN.incrementAndGet(), "application/zip", LayoutImportApiTest.zip(archive));

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        assertThat(note(imported.tree(), "pin-dropped").get("name").stringValue()).isEqualTo("Cover");
        final JsonNode logo = this.files(this.owner, imported.location()).get("logo.png");
        assertThat(logo).isNotNull();
        final JsonNode content = this.content(this.owner, imported.location(), "Cover");
        assertThat(content.get("image").get("asset").stringValue()).isEqualTo(logo.get("id").stringValue());
        assertThat(content.get("image").has("revision")).isFalse();
    }

    @Test
    @DisplayName("a heal by someone who cannot see the document changes it as the server, attributed to nobody")
    void healsWithoutAttribution() {
        final String copy = this.importHarbor().location();
        assertThat(this.owner.send("PUT", copy + "/members/fie" + this.suffix, HttpTestClient.json(Map.of(
                "role", "EDITOR"))).status()).isEqualTo(200);
        this.restrictView(copy, this.folderId(copy, "Sheets"));
        final String sheet = this.documentId(this.owner, copy, "harbor");
        final JsonNode other = this.upload(this.editor, copy, "other.png", png(4, 4), null);

        final HttpTestClient.Answer moved = this.editor.send("PATCH", copy + "/assets/" + id(other),
                HttpTestClient.json(Map.of("name", "hero.png", "folder", this.folderId(copy, "Images"),
                        "version", other.get("version").longValue())));

        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(moved.body()).doesNotContain("harbor");
        assertThat(this.content(this.owner, copy, "harbor").get("sprites").get(0).get("image").get("asset")
                .stringValue()).isEqualTo(id(other));
        final UUID editorId = Objects.requireNonNull(this.jdbc.queryForObject("select id from app_user where "
                + "username = :name", new MapSqlParameterSource("name", "fie" + this.suffix), UUID.class));
        final MapSqlParameterSource document = new MapSqlParameterSource("document", UUID.fromString(sheet))
                .addValue("user", editorId);
        assertThat(this.jdbc.queryForObject("select count(*) from content_change where document_id = :document and "
                + "user_id = :user", document, Integer.class)).isZero();
        assertThat(this.jdbc.queryForObject("select count(*) from document_change where document_id = :document "
                + "and user_id = :user", document, Integer.class)).isZero();
        assertThat(this.jdbc.queryForObject("select count(*) from document where id = :document and updated_by = "
                + ":user", document, Integer.class)).isZero();
        assertThat(this.jdbc.queryForObject("select count(*) from content_change where document_id = :document and "
                + "user_id is null", document, Integer.class)).isPositive();
    }

    @Test
    @DisplayName("paths in an upload match files whose names differ only in case, and reserve no place a file holds")
    void matchesAsTheTreeDoes() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("Images/Forest.png", png(8, 8));
        files.put("Sheets/harbor.manifest", "title Harbor\nimage ../images/forest.PNG\n"
                .getBytes(StandardCharsets.UTF_8));

        final HttpTestClient.Answer imported = this.importFiles(files);

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        assertThat(imported.tree().get("notes").toString()).doesNotContain("paths-unresolved");
        final String copy = imported.location();
        assertThat(this.content(this.owner, copy, "harbor").get("image").get("asset").stringValue())
                .isEqualTo(this.files(this.owner, copy).get("Forest.png").get("id").stringValue());
        assertThat(this.pendingRows(copy)).isZero();
    }

    @Test
    @DisplayName("renaming a folder that brings a file to a place a document waits for heals the document")
    void healsByFolderRename() {
        final String copy = this.importHarbor().location();
        final HttpTestClient.Answer created = this.owner.send("POST", copy + "/folders", HttpTestClient.json(Map.of(
                "name", "Old")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String old = created.tree().get("id").stringValue();
        final JsonNode hero = this.upload(this.owner, copy, "hero.png", png(4, 4), old);
        final HttpTestClient.Answer images = this.owner.send("DELETE", copy + "/folders/" + this.folderId(copy,
                "Images") + "?mode=keep&version=0", null);
        assertThat(images.status()).as(images.body()).isIn(200, 204);

        final HttpTestClient.Answer renamed = this.owner.send("PATCH", copy + "/folders/" + old,
                HttpTestClient.json(Map.of("name", "Images", "version", created.tree().get("version").longValue())));

        assertThat(renamed.status()).as(renamed.body()).isEqualTo(200);
        assertThat(this.content(this.owner, copy, "harbor").get("sprites").get(0).get("image").get("asset")
                .stringValue()).isEqualTo(id(hero));
        assertThat(this.pendingRows(copy)).isZero();
    }

    @Test
    @DisplayName("a document in the trash keeps its place reserved, and is healed when its undo brings it back")
    void healsAfterUndo() {
        final String copy = this.importHarbor().location();
        final String sheet = this.documentId(this.owner, copy, "harbor");
        final long version = this.summary(this.owner, copy, "harbor").get("version").longValue();
        final HttpTestClient.Answer deleted = this.owner.send("POST", copy + "/entries/deletions",
                HttpTestClient.json(Map.of("entries", List.of(Map.of("entry", "document", "id", sheet, "version",
                        version)), "force", false)));
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final JsonNode other = this.upload(this.owner, copy, "other.png", png(4, 4), null);
        assertThat(this.owner.send("PATCH", copy + "/assets/" + id(other), HttpTestClient.json(Map.of("name",
                "hero.png", "folder", this.folderId(copy, "Images"), "version", other.get("version").longValue())))
                .status()).isEqualTo(200);
        assertThat(this.pendingRows(copy)).as("the document in the trash still waits").isEqualTo(1);

        assertThat(this.owner.send("POST", copy + "/entries/deletions/" + deleted.tree().get("deletion")
                .stringValue() + "/undo", null).status()).isEqualTo(200);

        assertThat(this.content(this.owner, copy, "harbor").get("sprites").get(0).get("image").get("asset")
                .stringValue()).isEqualTo(id(other));
        assertThat(this.pendingRows(copy)).isZero();
    }

    @Test
    @DisplayName("a reservation nothing refers to is dropped, and an upload to its place gets an id of its own")
    void dropsUnusedReservations() {
        final String copy = this.importHarbor().location();
        final String waiting = this.content(this.owner, copy, "harbor").get("sprites").get(0).get("image")
                .get("asset").stringValue();
        final String sheet = copy + "/documents/" + this.documentId(this.owner, copy, "harbor");
        final long version = this.owner.send("GET", sheet, null).tree().get("summary").get("version").longValue();
        assertThat(this.owner.send("PUT", sheet + "/content", HttpTestClient.json(Map.of("content", Map.of("title",
                "t", "sprites", List.of(), "languages", List.of()), "dataVersion", 1, "version", version))).status())
                .isEqualTo(200);

        final JsonNode hero = this.upload(this.owner, copy, "hero.png", png(4, 4), this.folderId(copy, "Images"));

        assertThat(id(hero)).isNotEqualTo(waiting);
        assertThat(this.pendingRows(copy)).isZero();
    }

    @Test
    @DisplayName("a document link survives an archive import on the same server that gives the documents new ids")
    void documentLinksSurviveReimport() {
        final String rosters = this.folder("Rosters", null);
        final String cast = this.create("roster", "Cast", rosters);
        final JsonNode image = this.upload(this.owner, this.project, "image.png", png(4, 4), null);
        final String sheet = this.create("sheet", "Harbor", null);
        this.saveSheet(sheet, ref(image), List.of(), id(cast));

        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import?name=Links"
                + RUN.incrementAndGet(), "application/zip", this.owner.download("POST", this.project + "/export",
                null).body());

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final String copy = imported.location();
        final String copiedCast = this.documentId(this.owner, copy, "Cast");
        assertThat(copiedCast).as("the ids are taken on this server").isNotEqualTo(id(cast));
        assertThat(this.content(this.owner, copy, "Harbor").get("roster").get("document").stringValue())
                .isEqualTo(copiedCast);
        assertThat(text(unzip(this.owner.download("POST", copy + "/export", null).body()).get("Harbor.manifest")))
                .contains("roster Rosters/Cast.csv\n");
    }

    @Test
    @DisplayName("an export by someone who cannot see a folder leaves out the places below it that wait for a file")
    void hidesPendingPlacesInHiddenFolders() {
        final String copy = this.importHarbor().location();
        assertThat(this.owner.send("PUT", copy + "/members/fie" + this.suffix, HttpTestClient.json(Map.of(
                "role", "EDITOR"))).status()).isEqualTo(200);
        this.restrictView(copy, this.folderId(copy, "Images"));

        final Map<String, byte[]> archive = unzip(this.editor.download("POST", copy + "/export", null).body());

        assertThat(text(archive.get("project.json"))).doesNotContain("Images").doesNotContain("hero.png");
        assertThat(text(archive.get("Sheets/harbor.manifest"))).contains("image -\n").contains("sprite hero -\n");
    }

    @Test
    @DisplayName("an archive whose hashes do not match stores nothing, and a version 3 manifest needs every hash")
    void refusesBeforeStoring() {
        this.upload(this.owner, this.project, "logo.png", png(4, 4), null);
        final Map<String, byte[]> archive = unzip(this.owner.download("POST", this.project + "/export", null)
                .body());
        archive.put("logo.png", png(6, 6));
        final Integer before = this.jdbc.queryForObject("select count(*) from blob", new MapSqlParameterSource(),
                Integer.class);

        final HttpTestClient.Answer refused = this.owner.upload("/api/v1/projects/import", "application/zip",
                LayoutImportApiTest.zip(archive));

        assertThat(refused.status()).as(refused.body()).isEqualTo(422);
        assertThat(this.jdbc.queryForObject("select count(*) from blob", new MapSqlParameterSource(),
                Integer.class)).isEqualTo(before);
        archive.put("project.json", text(archive.get("project.json"))
                .replaceAll("\"sha256\"\\s*:\\s*\"[0-9a-f]+\"\\s*,", "")
                .getBytes(StandardCharsets.UTF_8));
        final HttpTestClient.Answer unhashed = this.owner.upload("/api/v1/projects/import", "application/zip",
                LayoutImportApiTest.zip(archive));
        assertThat(unhashed.status()).as(unhashed.body()).isEqualTo(422);
        assertThat(unhashed.detail()).contains("without the sha256");
    }

    /**
     * Counts the reservations of a project.
     *
     * @param project the project's path
     * @return how many places wait for a file
     */
    private int pendingRows(@NotNull final String project) {
        return Objects.requireNonNull(this.jdbc.queryForObject("select count(*) from pending_file where project_id = "
                + ":project", new MapSqlParameterSource("project", UUID.fromString(project.substring(
                project.lastIndexOf('/') + 1))), Integer.class));
    }

    /**
     * Imports files from elsewhere into a new project.
     *
     * @param files the files by path
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer importFiles(@NotNull final Map<String, byte[]> files) {
        final String boundary = "fif-" + UUID.randomUUID();
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"files\"; filename=\"up.zip\""
                + "\r\nContent-Type: application/zip\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(LayoutImportApiTest.zip(files));
        body.writeBytes(("\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"name\"\r\n\r\nUpload "
                + RUN.incrementAndGet() + "\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return this.owner.upload(IMPORT_FILES, "multipart/form-data; boundary=" + boundary, body.toByteArray());
    }

    /**
     * Imports an upload of a sheet manifest, its image, a roster, and paths to a file the upload lacks and to one
     * outside it.
     *
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer importHarbor() {
        final Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("Images/forest.png", png(8, 8));
        files.put("Images/unused.png", png(2, 2));
        files.put("Rosters/cast.csv", "name,speaker\nMia,mia\n".getBytes(StandardCharsets.UTF_8));
        files.put("Sheets/harbor.manifest", ("title Harbor\nimage ../Images/forest.png\nsprite hero "
                + "../Images/hero.png\nsprite far ../../outside.png\nroster ../Rosters/cast.csv\n")
                .getBytes(StandardCharsets.UTF_8));
        return this.importFiles(files);
    }

    /**
     * Creates a folder.
     *
     * @param name   its name
     * @param parent the parent folder's id, or {@code null} for the top
     * @return its id
     */
    @NotNull
    private String folder(@NotNull final String name, @Nullable final String parent) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("name", name);
        if (parent != null) {
            body.put("parent", parent);
        }
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("id").stringValue();
    }

    /**
     * Finds a folder of a project by name.
     *
     * @param project the project's path
     * @param name    the folder's name
     * @return its id
     */
    @NotNull
    private String folderId(@NotNull final String project, @NotNull final String name) {
        final JsonNode folders = this.owner.send("GET", project + "/folders", null).tree();
        final List<String> found = new ArrayList<>();
        (folders.isArray() ? folders : folders.get("folders")).forEach(folder -> {
            if (folder.get("name").stringValue().equals(name)) {
                found.add(folder.get("id").stringValue());
            }
        });
        assertThat(found).as("folder " + name).hasSize(1);
        return found.getFirst();
    }

    /**
     * Restricts who sees a folder to the project's owners and administrators.
     *
     * @param folder the folder's id
     */
    private void restrictView(@NotNull final String folder) {
        this.restrictView(this.project, folder);
    }

    /**
     * Restricts who sees a folder of a project to the project's owners and administrators.
     *
     * @param project the project's path
     * @param folder  the folder's id
     */
    private void restrictView(@NotNull final String project, @NotNull final String folder) {
        final String path = project + "/folders/" + folder + "/access";
        final long version = this.owner.send("GET", path, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("view", Map.of("restricted", true, "people", List.of()));
        body.put("change", null);
        body.put("version", version);
        final HttpTestClient.Answer set = this.owner.send("PUT", path, HttpTestClient.json(body));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    /**
     * Uploads a file.
     *
     * @param who     the browser
     * @param project the project's path
     * @param name    the file's name
     * @param bytes   its bytes
     * @param folder  the folder's id, or {@code null} for the top
     * @return the file as the server answered
     */
    @NotNull
    private JsonNode upload(@NotNull final HttpTestClient who,
                            @NotNull final String project,
                            @NotNull final String name,
                            @NotNull final byte[] bytes,
                            @Nullable final String folder) {
        final String boundary = "fu" + this.suffix;
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        if (folder != null) {
            body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"folder\"\r\n\r\n" + folder
                    + "\r\n").getBytes(StandardCharsets.UTF_8));
        }
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(bytes);
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        final HttpTestClient.Answer added = who.upload(project + "/assets", "multipart/form-data; boundary="
                + boundary, body.toByteArray());
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        return added.tree();
    }

    /**
     * Replaces a file of the test project with new bytes.
     *
     * @param file  the file
     * @param bytes the new bytes
     */
    private void replace(@NotNull final JsonNode file, @NotNull final byte[] bytes) {
        final String boundary = "fr" + this.suffix;
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"new.png\""
                + "\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(bytes);
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        final HttpTestClient.Answer replaced = this.owner.upload(this.project + "/assets/" + id(file)
                + "/revisions?version=" + file.get("version").longValue(), "multipart/form-data; boundary="
                + boundary, body.toByteArray());
        assertThat(replaced.status()).as(replaced.body()).isEqualTo(201);
    }

    /**
     * Creates a document of the fixture module in the test project.
     *
     * @param type   the type
     * @param name   its name
     * @param folder the folder's id, or {@code null} for the top
     * @return its path
     */
    @NotNull
    private String create(@NotNull final String type, @NotNull final String name, @Nullable final String folder) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", ContributorFixture.ID);
        body.put("type", type);
        body.put("name", name);
        body.put("folder", folder);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Saves a sheet's whole content.
     *
     * @param sheet   the sheet's path
     * @param image   its image reference
     * @param sprites the images of its sprites
     * @param roster  the id of its roster, or {@code null}
     */
    private void saveSheet(@NotNull final String sheet,
                           @NotNull final Map<String, Object> image,
                           @NotNull final List<Map<String, Object>> sprites,
                           @Nullable final String roster) {
        final long version = this.owner.send("GET", sheet, null).tree().get("summary").get("version").longValue();
        final Map<String, Object> content = new LinkedHashMap<>();
        content.put("title", "t");
        content.put("image", image);
        final List<Map<String, Object>> listed = new ArrayList<>();
        for (int index = 0; index < sprites.size(); index++) {
            listed.add(Map.of("name", "s" + index, "image", sprites.get(index)));
        }
        content.put("sprites", listed);
        if (roster != null) {
            content.put("roster", Map.of("document", roster));
        }
        final HttpTestClient.Answer saved = this.owner.send("PUT", sheet + "/content", HttpTestClient.json(Map.of(
                "content", content, "dataVersion", 1, "version", version)));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Finds a document of a project by name.
     *
     * @param who     the browser
     * @param project the project's path
     * @param name    the document's name
     * @return its id
     */
    @NotNull
    private String documentId(@NotNull final HttpTestClient who,
                              @NotNull final String project,
                              @NotNull final String name) {
        final List<String> found = new ArrayList<>();
        who.send("GET", project + "/documents", null).tree().forEach(document -> {
            if (document.get("name").stringValue().equals(name)) {
                found.add(document.get("id").stringValue());
            }
        });
        assertThat(found).as("document " + name).hasSize(1);
        return found.getFirst();
    }

    /**
     * Reads a document's content.
     *
     * @param who     the browser
     * @param project the project's path
     * @param name    the document's name
     * @return the content
     */
    @NotNull
    private JsonNode content(@NotNull final HttpTestClient who,
                             @NotNull final String project,
                             @NotNull final String name) {
        return who.send("GET", project + "/documents/" + this.documentId(who, project, name), null).tree()
                .get("content");
    }

    /**
     * Reads a document's summary.
     *
     * @param who     the browser
     * @param project the project's path
     * @param name    the document's name
     * @return the summary
     */
    @NotNull
    private JsonNode summary(@NotNull final HttpTestClient who,
                             @NotNull final String project,
                             @NotNull final String name) {
        return who.send("GET", project + "/documents/" + this.documentId(who, project, name), null).tree()
                .get("summary");
    }

    /**
     * Lists the files a person sees by name.
     *
     * @param who     the browser
     * @param project the project's path
     * @return the files
     */
    @NotNull
    private Map<String, JsonNode> files(@NotNull final HttpTestClient who, @NotNull final String project) {
        final Map<String, JsonNode> files = new LinkedHashMap<>();
        who.send("GET", project + "/assets", null).tree().forEach(file -> files.put(file.get("name")
                .stringValue(), file));
        return files;
    }

    /**
     * Finds the one note of a kind in an import's answer.
     *
     * @param answer the answer
     * @param kind   the note's kind
     * @return the note
     */
    @NotNull
    private static JsonNode note(@NotNull final JsonNode answer, @NotNull final String kind) {
        final List<JsonNode> found = new ArrayList<>();
        answer.get("notes").forEach(note -> {
            if (note.get("kind").stringValue().equals(kind)) {
                found.add(note);
            }
        });
        assertThat(found).as("notes of kind " + kind + " in " + answer).hasSize(1);
        return found.getFirst();
    }

    /**
     * Encodes a reference that follows a file's current revision.
     *
     * @param file the file
     * @return the reference
     */
    @NotNull
    private static Map<String, Object> ref(@NotNull final JsonNode file) {
        return Map.of("asset", id(file));
    }

    /**
     * Encodes a reference that pins a revision of a file.
     *
     * @param file     the file
     * @param revision the revision
     * @return the reference
     */
    @NotNull
    private static Map<String, Object> pinned(@NotNull final JsonNode file, final int revision) {
        return Map.of("asset", id(file), "revision", revision);
    }

    /**
     * Returns an entry's id.
     *
     * @param entry the entry as the server sent it, or a document's path
     * @return its id
     */
    @NotNull
    private static String id(@NotNull final Object entry) {
        if (entry instanceof final JsonNode node) {
            return node.get("id").stringValue();
        }
        final String path = entry.toString();
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /**
     * Lists the texts of a JSON array.
     *
     * @param array the array
     * @return the texts
     */
    @NotNull
    private static List<String> texts(@NotNull final JsonNode array) {
        final List<String> texts = new ArrayList<>();
        array.forEach(value -> texts.add(value.stringValue()));
        return texts;
    }

    /**
     * Decodes UTF-8.
     *
     * @param bytes the bytes
     * @return the text
     */
    @NotNull
    private static String text(@Nullable final byte[] bytes) {
        assertThat(bytes).isNotNull();
        return new String(bytes, StandardCharsets.UTF_8);
    }

    /**
     * Reads the entries of a ZIP.
     *
     * @param zip the ZIP's bytes
     * @return the files by path, in archive order; directories are left out
     */
    @NotNull
    private static Map<String, byte[]> unzip(@NotNull final byte[] zip) {
        final Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream input = new ZipInputStream(new ByteArrayInputStream(zip), StandardCharsets.UTF_8)) {
            for (ZipEntry entry = input.getNextEntry(); entry != null; entry = input.getNextEntry()) {
                if (!entry.isDirectory()) {
                    entries.put(entry.getName(), input.readAllBytes());
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return entries;
    }

    /**
     * Returns the SHA-256 of bytes in lower-case hex.
     *
     * @param bytes the bytes
     * @return the hash
     */
    @NotNull
    private static String sha256(@NotNull final byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException(exception);
        }
    }

    /**
     * Writes a PNG.
     *
     * @param width  the width
     * @param height the height
     * @return the PNG
     */
    @NotNull
    private static byte[] png(final int width, final int height) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, 0xff000000 | ((x * 16) << 16) | ((y * 16) << 8) | (width + height));
            }
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return out.toByteArray();
    }
}
