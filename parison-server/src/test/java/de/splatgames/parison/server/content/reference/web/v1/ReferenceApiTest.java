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

package de.splatgames.parison.server.content.reference.web.v1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.document.service.DocumentMigrator;
import de.splatgames.parison.server.content.document.service.PayloadMigrator;
import de.splatgames.parison.server.content.document.service.parts.PartedStorage;
import de.splatgames.parison.server.content.folder.persistence.FolderTrash;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import de.splatgames.parison.server.content.reference.persistence.TrashedReferences;
import de.splatgames.parison.server.content.reference.service.ReferenceIndex;
import de.splatgames.parison.server.content.reference.service.ReferenceRebuild;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.testing.HttpTestClient;
import jakarta.persistence.EntityManager;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;
import javax.imageio.ImageIO;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.AutowireCapableBeanFactory;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Tests the index of references end to end with the sheets and boards of {@code test.contributor}: what a save
 * extracts, "used in", blocked and forced deletions on every path, documents and files a person does not see, the size
 * warning of a replacement, the rebuild and the archive round trip.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ReferenceApiTest {

    /**
     * The directory with the jars of Translation and the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Numbers the projects and people of the tests.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Indexes documents again.
     */
    @Autowired
    private ReferenceRebuild rebuild;

    /**
     * Reaches into the index.
     */
    @Autowired
    private NamedParameterJdbcTemplate jdbc;

    /**
     * Prunes the trash.
     */
    @Autowired
    private FolderTrash trash;

    /**
     * Writes rows of the index the way a save does.
     */
    @Autowired
    private ReferenceStore references;

    /**
     * Runs a save's transaction by hand.
     */
    private TransactionTemplate transactions;

    /**
     * Opens the transactions of a save by hand.
     *
     * @param manager the transaction manager
     */
    @Autowired
    void transactions(@NotNull final PlatformTransactionManager manager) {
        this.transactions = new TransactionTemplate(manager);
    }

    /**
     * The server administrator.
     */
    private HttpTestClient admin;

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
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.suffix = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.owner = this.admin.createUser(this.port, "refs" + this.suffix);
        this.editor = this.admin.createUser(this.port, "eda" + this.suffix);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Refs " + this.suffix))).location();
        assertThat(this.owner.send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/members/eda" + this.suffix, HttpTestClient.json(Map.of(
                "role", "EDITOR"))).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a save of a whole document indexes its files and members with their paths, and 'used in' finds it")
    void extractsWhole() {
        final JsonNode forest = this.upload("forest.png", 8, 8, null);
        final JsonNode hero = this.upload("hero.png", 4, 4, null);
        final String sheet = this.sheet("Harbor", null);

        this.saveSheet(sheet, ref(forest), List.of(ref(hero), pinned(forest, 1)), "mia");

        final JsonNode references = this.owner.send("GET", sheet + "/references", null).tree();
        assertThat(references.size()).isEqualTo(4);
        assertThat(paths(references)).containsExactly("/image", "/lead", "/sprites/0/image", "/sprites/1/image");
        assertThat(references.get(0).get("status").stringValue()).isEqualTo("available");
        assertThat(references.get(0).get("name").stringValue()).isEqualTo("forest.png");
        assertThat(references.get(1).get("kind").stringValue()).isEqualTo("test.contributor/member");
        assertThat(references.get(1).get("status").stringValue()).isEqualTo("unknown");
        assertThat(references.get(3).get("revision").intValue()).isEqualTo(1);
        final JsonNode uses = this.uses(this.owner, forest);
        assertThat(uses.get("inUse").booleanValue()).isTrue();
        assertThat(names(uses.get("documents"))).containsExactly("Harbor");
        final JsonNode members = this.owner.send("GET", this.project
                + "/references/uses?kind=test.contributor/member&target=mia", null).tree();
        assertThat(names(members.get("documents"))).containsExactly("Harbor");
        assertThat(this.owner.send("GET", this.project + "/references/uses?kind=test.contributor/member", null)
                .status()).isEqualTo(422);

        this.saveSheet(sheet, null, List.of(), null);

        assertThat(this.uses(this.owner, forest).get("inUse").booleanValue()).isFalse();
        assertThat(this.owner.send("GET", sheet + "/references", null).tree().size()).isZero();
    }

    @Test
    @DisplayName("a save of parts indexes the head and the parts it writes, and a removed part drops its references")
    void extractsParts() {
        final JsonNode back = this.upload("back.png", 8, 8, null);
        final JsonNode tile = this.upload("tile.png", 4, 4, null);
        final String board = this.create("board", "Board", null);

        final HttpTestClient.Answer saved = this.owner.send("PATCH", board + "/parts", HttpTestClient.json(Map.of(
                "dataVersion", 2, "head", Map.of("content", Map.of("title", "B", "background", ref(back)),
                        "baseRevision", 0),
                "parts", List.of(cells("cells/0,0", tile, 0), cells("cells/1,0", tile, 0)))));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);

        final JsonNode references = this.owner.send("GET", board + "/references", null).tree();
        assertThat(references.size()).isEqualTo(3);
        assertThat(references.get(0).get("part").stringValue()).isEqualTo("@head");
        assertThat(references.get(0).get("path").stringValue()).isEqualTo("/background");
        assertThat(references.get(1).get("part").stringValue()).isEqualTo("cells/0,0");
        assertThat(references.get(1).get("path").stringValue()).isEqualTo("/image");
        assertThat(names(this.uses(this.owner, tile).get("documents"))).containsExactly("Board");

        final long revision = saved.tree().get("parts").get(0).get("revision").longValue();
        final Map<String, Object> removal = new LinkedHashMap<>();
        removal.put("key", "cells/0,0");
        removal.put("content", null);
        removal.put("baseRevision", revision);
        assertThat(this.owner.send("PATCH", board + "/parts", HttpTestClient.json(Map.of("dataVersion", 2,
                "parts", List.of(removal)))).status()).isEqualTo(200);

        final JsonNode after = this.owner.send("GET", board + "/references", null).tree();
        assertThat(after.size()).isEqualTo(2);
        assertThat(after.get(1).get("part").stringValue()).isEqualTo("cells/1,0");
        assertThat(this.uses(this.owner, back).get("inUse").booleanValue()).isTrue();
    }

    @Test
    @DisplayName("deleting a used file is refused with the users, forced only by an owner, and leaves it unavailable")
    void blocksDeletes() {
        final JsonNode forest = this.upload("forest.png", 8, 8, null);
        final String sheet = this.sheet("Harbor", null);
        this.saveSheet(sheet, ref(forest), List.of(), null);
        final String path = this.project + "/assets/" + id(forest);

        final HttpTestClient.Answer refused = this.editor.send("DELETE", path + "?version=0", null);
        final HttpTestClient.Answer notAllowed = this.editor.send("DELETE", path + "?version=0&force=true", null);

        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:file-in-use");
        assertThat(refused.tree().get("files").get(0).get("name").stringValue()).isEqualTo("forest.png");
        assertThat(names(refused.tree().get("files").get(0).get("documents"))).containsExactly("Harbor");
        assertThat(notAllowed.status()).isEqualTo(403);
        assertThat(this.owner.send("DELETE", path + "?version=0&force=true", null).status()).isEqualTo(200);

        final JsonNode references = this.owner.send("GET", sheet + "/references", null).tree();
        assertThat(references.get(0).get("status").stringValue()).isEqualTo("not-available");
        assertThat(references.get(0).get("name").isNull()).isTrue();
        final JsonNode unavailable = this.owner.send("GET", this.project + "/references/unavailable", null).tree();
        assertThat(unavailable.size()).isEqualTo(1);
        assertThat(unavailable.get(0).get("document").get("name").stringValue()).isEqualTo("Harbor");
        assertThat(unavailable.get(0).get("target").stringValue()).isEqualTo(id(forest));
    }

    @Test
    @DisplayName("a deletion of entries or of a folder with everything is refused for files used outside it")
    void blocksDeletionsOfEntriesAndFolders() {
        final String art = this.folder("Art");
        final JsonNode inside = this.upload("inside.png", 8, 8, art);
        final JsonNode loose = this.upload("loose.png", 4, 4, null);
        final String sheet = this.sheet("Outside", null);
        this.saveSheet(sheet, ref(inside), List.of(ref(loose)), null);

        final HttpTestClient.Answer entries = this.deleteEntries(List.of(entry("file", loose)), false);
        final HttpTestClient.Answer everything = this.owner.send("DELETE", this.project + "/folders/" + art
                + "?mode=EVERYTHING&version=0", null);
        final HttpTestClient.Answer keep = this.owner.send("DELETE", this.project + "/folders/" + art
                + "?mode=KEEP&version=0", null);

        assertThat(entries.status()).isEqualTo(409);
        assertThat(entries.tree().get("files").get(0).get("name").stringValue()).isEqualTo("loose.png");
        assertThat(everything.status()).isEqualTo(409);
        assertThat(everything.tree().get("files").get(0).get("name").stringValue()).isEqualTo("inside.png");
        assertThat(keep.status()).as("keeping the contents deletes no file").isEqualTo(200);

        final JsonNode document = this.document(sheet);
        final HttpTestClient.Answer together = this.deleteEntries(List.of(entry("file", loose), entry("document",
                document)), false);
        assertThat(together.status()).as(together.body()).isEqualTo(200);
    }

    @Test
    @DisplayName("a folder deleted with everything takes its users along, and its undo indexes them again")
    void undoIndexesAgain() {
        final String art = this.folder("Art");
        final JsonNode image = this.upload("image.png", 8, 8, art);
        final String sheet = this.sheet("Inside", art);
        this.saveSheet(sheet, ref(image), List.of(), null);

        final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/folders/" + art
                + "?mode=EVERYTHING&version=0", null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        assertThat(this.owner.send("POST", this.project + "/folders/deletions/" + deleted.tree().get("deletion")
                .stringValue() + "/undo", null).status()).isEqualTo(200);

        assertThat(names(this.uses(this.owner, image).get("documents"))).containsExactly("Inside");
    }

    @Test
    @DisplayName("documents and files a person does not see are never named, and a hidden file reads as missing")
    void hidesWhatIsHidden() {
        final String secret = this.folder("Secret");
        final JsonNode open = this.upload("open.png", 8, 8, null);
        final JsonNode hidden = this.upload("hidden.png", 4, 4, secret);
        final String inSecret = this.sheet("Plans", secret);
        this.saveSheet(inSecret, ref(open), List.of(), null);
        final String visible = this.sheet("Public", null);
        this.saveSheet(visible, ref(hidden), List.of(), null);
        this.restrictView(secret);

        final JsonNode uses = this.uses(this.editor, open);
        final HttpTestClient.Answer refused = this.editor.send("DELETE", this.project + "/assets/" + id(open)
                + "?version=0", null);
        final JsonNode references = this.editor.send("GET", visible + "/references", null).tree();
        final JsonNode unavailable = this.editor.send("GET", this.project + "/references/unavailable", null).tree();

        assertThat(uses.get("inUse").booleanValue()).isTrue();
        assertThat(uses.get("documents").size()).isZero();
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.tree().get("files").get(0).get("documents").size()).isZero();
        assertThat(refused.body()).doesNotContain("Plans");
        assertThat(this.editor.send("GET", this.project + "/assets/" + id(hidden) + "/uses", null).status())
                .isEqualTo(404);
        assertThat(this.editor.send("GET", this.project + "/references/uses?kind=asset&target=" + id(hidden), null)
                .status()).isEqualTo(404);
        assertThat(references.get(0).get("status").stringValue()).isEqualTo("not-available");
        assertThat(references.get(0).get("name").isNull()).isTrue();
        assertThat(unavailable.size()).isEqualTo(1);
        assertThat(this.owner.send("GET", this.project + "/references/unavailable", null).tree().size()).isZero();
        assertThat(names(this.uses(this.owner, open).get("documents"))).containsExactly("Plans");
        assertThat(this.files(this.editor).get("open.png").get("usedBy").size()).isZero();
        assertThat(this.files(this.owner).get("open.png").get("usedBy").get(0).stringValue())
                .isEqualTo(inSecret.substring(inSecret.lastIndexOf('/') + 1));
    }

    @Test
    @DisplayName("a replacement that changes an image's size names its users; a pinned use does not count")
    void warnsOfSizeChanges() {
        final JsonNode sheetImage = this.upload("sheet.png", 8, 8, null);
        final JsonNode frozen = this.upload("frozen.png", 8, 8, null);
        final String sheet = this.sheet("Map", null);
        this.saveSheet(sheet, ref(sheetImage), List.of(pinned(frozen, 1)), null);

        final JsonNode same = this.replace(sheetImage, 8, 8, 0);
        final JsonNode larger = this.replace(sheetImage, 16, 8, 1);
        final JsonNode pinnedOnly = this.replace(frozen, 16, 16, 0);

        assertThat(same.get("sizeChange").isNull()).isTrue();
        assertThat(larger.get("sizeChange").get("width").intValue()).isEqualTo(8);
        assertThat(larger.get("sizeChange").get("newWidth").intValue()).isEqualTo(16);
        assertThat(names(larger.get("sizeChange").get("documents"))).containsExactly("Map");
        assertThat(pinnedOnly.get("sizeChange").isNull()).isTrue();
        final HttpTestClient.Answer restored = this.owner.send("POST", this.project + "/assets/" + id(sheetImage)
                + "/revisions/1/restore", HttpTestClient.json(Map.of("version", 2)));
        assertThat(restored.status()).as(restored.body()).isEqualTo(200);
        assertThat(restored.tree().get("sizeChange").get("newWidth").intValue()).isEqualTo(8);
    }

    @Test
    @DisplayName("the rebuild indexes documents the index lost and changes nothing when it runs again")
    void rebuilds() throws InterruptedException {
        final JsonNode image = this.upload("image.png", 8, 8, null);
        final String sheet = this.sheet("Lost", null);
        this.saveSheet(sheet, ref(image), List.of(), null);
        final UUID documentId = UUID.fromString(sheet.substring(sheet.lastIndexOf('/') + 1));
        this.jdbc.update("delete from reference where document_id = :document", new MapSqlParameterSource(
                "document", documentId));
        this.jdbc.update("delete from reference_indexed where document_id = :document", new MapSqlParameterSource(
                "document", documentId));
        assertThat(this.uses(this.owner, image).get("inUse").booleanValue()).isFalse();

        assertThat(this.rebuild.awaitIdle(Patience.of(Duration.ofSeconds(60)))).isTrue();
        assertThat(this.rebuild.rebuild()).isGreaterThanOrEqualTo(1);
        assertThat(this.rebuild.rebuild()).isZero();

        assertThat(names(this.uses(this.owner, image).get("documents"))).containsExactly("Lost");
    }

    @Test
    @DisplayName("a document stored in parts keeps the images of its comments when it is indexed again")
    void rebuildKeepsCommentImages() throws InterruptedException {
        assertThat(this.rebuild.awaitIdle(Patience.of(Duration.ofSeconds(60)))).isTrue();
        final JsonNode tile = this.upload("tile.png", 4, 4, null);
        final JsonNode shown = this.upload("shown.png", 4, 4, null);
        final String board = this.create("board", "Board", null);
        this.saveCells(board, "cells/0,0", tile);
        final HttpTestClient.Answer commented = this.owner.send("POST", board + "/comments", HttpTestClient.json(
                Map.of("body", "See this.", "images", List.of(Map.of("asset", shown.get("id").stringValue())))));
        assertThat(commented.status()).as(commented.body()).isBetween(200, 201);
        assertThat(this.uses(this.owner, shown).get("inUse").booleanValue()).isTrue();

        assertThat(this.jdbc.update("update reference_indexed set mark = 'old' where document_id = :document",
                new MapSqlParameterSource("document", UUID.fromString(board.substring(board.lastIndexOf('/') + 1)))))
                .isEqualTo(1);
        assertThat(this.rebuild.rebuild()).isGreaterThanOrEqualTo(1);

        assertThat(this.uses(this.owner, shown).get("inUse").booleanValue()).isTrue();
        assertThat(this.uses(this.owner, tile).get("inUse").booleanValue()).isTrue();
    }

    @Test
    @DisplayName("an exported archive imports with the references pointed at the imported files")
    void archiveRoundTrip() {
        final JsonNode image = this.upload("image.png", 8, 8, null);
        final String sheet = this.sheet("Travels", null);
        this.saveSheet(sheet, ref(image), List.of(), null);
        final String board = this.create("board", "Board", null);
        assertThat(this.owner.send("PATCH", board + "/parts", HttpTestClient.json(Map.of("dataVersion", 2,
                "parts", List.of(cells("cells/0,0", image, 0))))).status()).isEqualTo(200);

        final byte[] archive = this.owner.download("POST", this.project + "/export", null).body();
        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import?name=Copy"
                + RUN.incrementAndGet(), "application/zip", archive);

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final JsonNode copies = this.owner.send("GET", imported.location() + "/assets", null).tree();
        assertThat(copies.size()).isEqualTo(1);
        assertThat(copies.get(0).get("id").stringValue()).isNotEqualTo(id(image));
        final JsonNode uses = this.owner.send("GET", imported.location() + "/assets/" + copies.get(0).get("id")
                .stringValue() + "/uses", null).tree();
        assertThat(names(uses.get("documents"))).containsExactlyInAnyOrder("Board", "Travels");
        assertThat(this.owner.send("GET", imported.location() + "/references/unavailable", null).tree().size())
                .isZero();
    }

    @Test
    @DisplayName("a board deleted with its folder comes back with its parts, part history and references")
    void undoKeepsPartsOfFolders() {
        final String art = this.folder("Art");
        final JsonNode tile = this.upload("tile.png", 4, 4, null);
        final String board = this.create("board", "Board", art);
        this.saveCells(board, "cells/0,0", tile);
        final long headRevision = this.owner.send("GET", board + "/parts", null).tree().get("headRevision")
                .longValue();

        final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/folders/" + art
                + "?mode=EVERYTHING&version=0", null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final HttpTestClient.Answer refusedWhileTrashed = this.editor.send("DELETE", this.project + "/assets/"
                + id(tile) + "?version=0", null);
        assertThat(this.owner.send("POST", this.project + "/folders/deletions/" + deleted.tree().get("deletion")
                .stringValue() + "/undo", null).status()).isEqualTo(200);

        assertThat(refusedWhileTrashed.status()).isEqualTo(409);
        assertThat(refusedWhileTrashed.tree().get("files").get(0).get("inTrash").booleanValue()).isTrue();
        final JsonNode index = this.owner.send("GET", board + "/parts", null).tree();
        assertThat(index.get("parts").size()).isEqualTo(1);
        assertThat(index.get("headRevision").longValue()).isEqualTo(headRevision);
        assertThat(this.owner.send("GET", board + "/history?path=/parts/cells~10,0", null).tree().size())
                .isPositive();
        assertThat(this.owner.send("GET", board + "/references", null).tree().size()).isEqualTo(1);
        assertThat(names(this.uses(this.owner, tile).get("documents"))).containsExactly("Board");
        assertThat(this.editor.send("DELETE", this.project + "/assets/" + id(tile) + "?version=0", null).status())
                .isEqualTo(409);
    }

    @Test
    @DisplayName("a board deleted as an entry comes back with its parts, and pruning drops what the trash kept")
    void undoKeepsPartsOfEntriesAndPruningDropsThem() {
        final JsonNode tile = this.upload("tile.png", 4, 4, null);
        final String board = this.create("board", "Board", null);
        this.saveCells(board, "cells/0,0", tile);

        final HttpTestClient.Answer deleted = this.deleteEntries(List.of(entry("document", this.document(board))),
                false);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final UUID deletion = UUID.fromString(deleted.tree().get("deletion").stringValue());
        assertThat(this.trashedRows("trashed_document_part", deletion)).isEqualTo(1);
        assertThat(this.trashedRows("trashed_reference", deletion)).isEqualTo(1);
        assertThat(this.owner.send("POST", this.project + "/entries/deletions/" + deletion + "/undo", null).status())
                .isEqualTo(200);

        assertThat(this.owner.send("GET", board + "/parts", null).tree().get("parts").size()).isEqualTo(1);
        assertThat(names(this.uses(this.owner, tile).get("documents"))).containsExactly("Board");
        assertThat(this.trashedRows("trashed_document_part", deletion)).isZero();

        final HttpTestClient.Answer again = this.deleteEntries(List.of(entry("document", this.document(board))),
                false);
        final UUID second = UUID.fromString(again.tree().get("deletion").stringValue());
        this.trash.pruneBefore(Instant.now().plus(Duration.ofDays(2)));
        assertThat(this.trashedRows("trashed_document_part", second)).isZero();
        assertThat(this.trashedRows("trashed_document_part_revision", second)).isZero();
        assertThat(this.trashedRows("trashed_reference", second)).isZero();
        assertThat(this.uses(this.owner, tile).get("inUse").booleanValue()).isFalse();
    }

    @Test
    @DisplayName("a document in the trash keeps its files from being deleted, and its undo brings its references back")
    void trashedUsersGuardFiles() {
        final JsonNode image = this.upload("image.png", 8, 8, null);
        final String sheet = this.sheet("Gone", null);
        this.saveSheet(sheet, ref(image), List.of(), null);

        final HttpTestClient.Answer deleted = this.deleteEntries(List.of(entry("document", this.document(sheet))),
                false);
        final JsonNode uses = this.uses(this.owner, image);
        final HttpTestClient.Answer refused = this.owner.send("DELETE", this.project + "/assets/" + id(image)
                + "?version=0", null);

        assertThat(uses.get("inUse").booleanValue()).isTrue();
        assertThat(uses.get("inTrash").booleanValue()).isTrue();
        assertThat(uses.get("documents").size()).isZero();
        assertThat(refused.status()).isEqualTo(409);
        assertThat(refused.tree().get("files").get(0).get("inTrash").booleanValue()).isTrue();
        assertThat(this.owner.send("POST", this.project + "/entries/deletions/" + deleted.tree().get("deletion")
                .stringValue() + "/undo", null).status()).isEqualTo(200);
        assertThat(names(this.uses(this.owner, image).get("documents"))).containsExactly("Gone");
        assertThat(this.uses(this.owner, image).get("inTrash").booleanValue()).isFalse();
    }

    @Test
    @DisplayName("a module's kind answers only when declared, and a target only hidden documents use reads as unused")
    void answersModuleKindsCarefully() {
        final String secret = this.folder("Secret");
        final String sheet = this.sheet("Plans", secret);
        this.saveSheet(sheet, null, List.of(), "mia");
        this.restrictView(secret);
        final String path = this.project + "/references/uses?kind=test.contributor/member&target=";

        final JsonNode hidden = this.editor.send("GET", path + "mia", null).tree();
        final JsonNode unknown = this.editor.send("GET", path + "nobody", null).tree();
        final JsonNode seen = this.owner.send("GET", path + "mia", null).tree();

        assertThat(hidden).isEqualTo(unknown);
        assertThat(hidden.get("inUse").booleanValue()).isFalse();
        assertThat(names(seen.get("documents"))).containsExactly("Plans");
        assertThat(this.owner.send("GET", this.project + "/references/uses?kind=test.contributor/ghost&target=a",
                null).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("an archive import keeps pinned file references on the revisions the archive brings")
    void importKeepsPinnedReferences() {
        final JsonNode image = this.upload("image.png", 8, 8, null);
        this.replace(image, 16, 16, 0);
        final String sheet = this.sheet("Frozen", null);
        this.saveSheet(sheet, pinned(image, 1), List.of(), null);

        final byte[] archive = this.owner.download("POST", this.project + "/export", null).body();
        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import?name=Pins"
                + RUN.incrementAndGet(), "application/zip", archive);

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        assertThat(imported.tree().get("notes").toString()).doesNotContain("pin-dropped");
        final JsonNode copies = this.owner.send("GET", imported.location() + "/documents", null).tree();
        final String copy = imported.location() + "/documents/" + copies.get(0).get("id").stringValue();
        final JsonNode reference = this.owner.send("GET", copy + "/references", null).tree().get(0);
        assertThat(reference.get("revision").intValue()).isEqualTo(1);
        assertThat(reference.get("status").stringValue()).isEqualTo("available");
        assertThat(this.owner.send("GET", copy, null).tree().get("content").get("image").get("revision").intValue())
                .isEqualTo(1);
    }

    @Test
    @DisplayName("indexing a document again locks the files of all its parts in the order a save locks them")
    void rebuildLocksInOneOrder(@Autowired @NotNull final AutowireCapableBeanFactory beans)
            throws InterruptedException {
        assertThat(this.rebuild.awaitIdle(Patience.of(Duration.ofSeconds(60)))).isTrue();
        this.rebuild.rebuild();
        final List<JsonNode> files = Stream.of(this.upload("one.png", 4, 4, null), this.upload("two.png", 4, 4,
                null)).sorted(Comparator.comparing(ReferenceApiTest::id)).toList();
        final String board = this.create("board", "Board", null);
        // More parts than are read at once; those read last hold the file that comes first.
        final List<Map<String, Object>> parts = new ArrayList<>();
        for (int at = 100; at < 400; at++) {
            parts.add(cells("cells/1," + at, files.get(1), 0));
        }
        parts.add(cells("cells/2,0", files.get(0), 0));
        final HttpTestClient.Answer saved = this.owner.send("PATCH", board + "/parts", HttpTestClient.json(Map.of(
                "dataVersion", 2, "parts", parts)));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        this.forgetIndex(board);

        final LockWatch watch = new LockWatch(this.jdbc.getJdbcOperations());
        final ReferenceStore watched = new ReferenceStore(watch);
        final ReferenceRebuild again = new ReferenceRebuild(watched, beans.getBean(TrashedReferences.class),
                new ReferenceIndex(watched, beans.getBean(ModuleRegistry.class), beans.getBean(
                PayloadMigrator.class)), beans.getBean(DocumentMigrator.class), beans.getBean(PartedStorage.class),
                beans.getBean(EntityManager.class), beans.getBean(PlatformTransactionManager.class));

        assertThat(again.rebuild()).isEqualTo(1);

        assertThat(watch.locked.stream().distinct()).containsExactly(id(files.get(0)), id(files.get(1)));
        assertThat(this.uses(this.owner, files.get(0)).get("inUse").booleanValue()).isTrue();
        assertThat(this.jdbc.queryForObject("select count(*) from reference where document_id = :document",
                new MapSqlParameterSource("document", UUID.fromString(board.substring(board.lastIndexOf('/') + 1))),
                Integer.class)).isEqualTo(parts.size());
    }

    @Test
    @DisplayName("taking on the project's languages indexes the documents it changes")
    void languageAdoptionIndexes() {
        final JsonNode image = this.upload("image.png", 8, 8, null);
        final String sheet = this.sheet("Tongues", null);
        this.saveSheet(sheet, ref(image), List.of(), null);
        this.forgetIndex(sheet);
        assertThat(this.uses(this.owner, image).get("inUse").booleanValue()).isFalse();

        final HttpTestClient.Answer set = this.owner.send("PUT", this.project + "/languages", HttpTestClient.json(
                Map.of("source", "en", "languages", List.of("en", "de"), "version", 0)));

        assertThat(set.status()).as(set.body()).isEqualTo(200);
        assertThat(this.owner.send("GET", sheet, null).tree().get("content").get("languages").toString())
                .isEqualTo("[\"en\",\"de\"]");
        assertThat(names(this.uses(this.owner, image).get("documents"))).containsExactly("Tongues");
    }

    @Test
    @DisplayName("a part migrated and stored by a save that changes nothing else is indexed as stored")
    void indexesStoredMigrations() {
        final JsonNode tile = this.upload("tile.png", 4, 4, null);
        final String board = this.create("board", "Board", null);
        this.saveCells(board, "cells/0,0", tile);
        final UUID documentId = UUID.fromString(board.substring(board.lastIndexOf('/') + 1));
        this.jdbc.update("update document_part set data_version = 1, content = :content where document_id = "
                + ":document", new MapSqlParameterSource("document", documentId).addValue("content",
                "{\"value\":1,\"image\":{\"asset\":\"" + id(tile) + "\"}}"));
        this.forgetIndex(board);
        final long revision = this.owner.send("GET", board + "/parts", null).tree().get("parts").get(0)
                .get("revision").longValue();

        final HttpTestClient.Answer saved = this.owner.send("PATCH", board + "/parts", HttpTestClient.json(Map.of(
                "dataVersion", 2, "parts", List.of(cells("cells/0,0", tile, revision)))));

        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        assertThat(this.jdbc.queryForObject("select data_version from document_part where document_id = :document",
                new MapSqlParameterSource("document", documentId), Integer.class)).isEqualTo(2);
        assertThat(names(this.uses(this.owner, tile).get("documents"))).containsExactly("Board");
    }

    @Test
    @DisplayName("a deletion waits for a save that is adding a reference to the file, and then refuses")
    void deletionWaitsForSaves() throws Exception {
        final JsonNode image = this.upload("image.png", 8, 8, null);
        final String sheet = this.sheet("Racing", null);
        final UUID projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
        final UUID documentId = UUID.fromString(sheet.substring(sheet.lastIndexOf('/') + 1));
        final CountDownLatch locked = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        // On two cores the common pool has a single thread, where the deletion would wait for a thread, not the lock.
        final Executor ownThread = task -> Thread.ofPlatform().daemon().start(task);
        final CompletableFuture<Void> save = CompletableFuture.runAsync(() -> this.transactions.executeWithoutResult(
                status -> {
                    this.references.replace(projectId, documentId, null, List.of(new ReferenceStore.Row("",
                            "/image", "asset", id(image), null)), "asset", Set.of());
                    locked.countDown();
                    try {
                        assertThat(release.await(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
                    } catch (final InterruptedException exception) {
                        Thread.currentThread().interrupt();
                        throw new IllegalStateException(exception);
                    }
                }), ownThread);
        assertThat(locked.await(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();

        final CompletableFuture<HttpTestClient.Answer> deletion = CompletableFuture.supplyAsync(() -> this.owner
                .send("DELETE", this.project + "/assets/" + id(image) + "?version=0", null), ownThread);
        assertThatThrownBy(() -> deletion.get(300, TimeUnit.MILLISECONDS)).as("the deletion waits for the save's lock")
                .isInstanceOf(TimeoutException.class);
        release.countDown();
        save.get(Patience.seconds(30), TimeUnit.SECONDS);
        final HttpTestClient.Answer answer = deletion.get(Patience.seconds(30), TimeUnit.SECONDS);

        assertThat(answer.status()).as(answer.body()).isEqualTo(409);
    }

    @Test
    @DisplayName("a saved document is marked, and running the rebuild a second time indexes nothing")
    void rebuildsNothingTwice() throws InterruptedException {
        assertThat(this.rebuild.awaitIdle(Patience.of(Duration.ofSeconds(60)))).isTrue();
        final String sheet = this.sheet("Steady", null);
        this.saveSheet(sheet, null, List.of(), "mia");

        assertThat(this.rebuild.rebuild()).as("documents other tests left unindexed may be indexed once")
                .isNotNegative();
        assertThat(this.rebuild.rebuild()).isZero();
        assertThat(this.jdbc.queryForObject("select count(*) from document d left join reference_indexed i on "
                + "i.document_id = d.id where d.id = :document and i.mark is not null", new MapSqlParameterSource(
                "document", UUID.fromString(sheet.substring(sheet.lastIndexOf('/') + 1))), Integer.class))
                .isEqualTo(1);
    }

    /**
     * Saves one part of cells of a board whose image is a file.
     *
     * @param board the board's path
     * @param key   the part's key
     * @param image the file
     */
    private void saveCells(@NotNull final String board, @NotNull final String key, @NotNull final JsonNode image) {
        final HttpTestClient.Answer saved = this.owner.send("PATCH", board + "/parts", HttpTestClient.json(Map.of(
                "dataVersion", 2, "parts", List.of(cells(key, image, 0)))));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Drops a document's rows and mark from the index, as a server before the index would have left them.
     *
     * @param path the document's path
     */
    private void forgetIndex(@NotNull final String path) {
        final MapSqlParameterSource document = new MapSqlParameterSource("document", UUID.fromString(path.substring(
                path.lastIndexOf('/') + 1)));
        this.jdbc.update("delete from reference where document_id = :document", document);
        this.jdbc.update("delete from reference_indexed where document_id = :document", document);
    }

    /**
     * Counts the rows a deletion keeps in a table of the trash.
     *
     * @param table    the table
     * @param deletion the deletion
     * @return the count
     */
    private int trashedRows(@NotNull final String table, @NotNull final UUID deletion) {
        return Objects.requireNonNull(this.jdbc.queryForObject("select count(*) from " + table + " where deletion_id "
                + "= :deletion", new MapSqlParameterSource("deletion", deletion), Integer.class));
    }

    /**
     * Uploads a PNG.
     *
     * @param name   the file's name
     * @param width  its width
     * @param height its height
     * @param folder the folder's id, or {@code null} for the top
     * @return the file as the server answered
     */
    @NotNull
    private JsonNode upload(@NotNull final String name,
                            final int width,
                            final int height,
                            @Nullable final String folder) {
        final Map<String, String> fields = folder == null ? Map.of() : Map.of("folder", folder);
        final HttpTestClient.Answer added = this.owner.upload(this.project + "/assets", this.multipartType(),
                this.multipart(fields, name, png(width, height)));
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        return added.tree();
    }

    /**
     * Replaces a file with a new PNG.
     *
     * @param file    the file
     * @param width   the new width
     * @param height  the new height
     * @param version the file's version
     * @return the answer's body
     */
    @NotNull
    private JsonNode replace(@NotNull final JsonNode file, final int width, final int height, final long version) {
        final HttpTestClient.Answer replaced = this.owner.upload(this.project + "/assets/" + id(file)
                + "/revisions?version=" + version, this.multipartType(), this.multipart(Map.of(), "new.png",
                png(width, height)));
        assertThat(replaced.status()).as(replaced.body()).isEqualTo(201);
        return replaced.tree();
    }

    /**
     * Creates a sheet.
     *
     * @param name   its name
     * @param folder the folder's id, or {@code null} for the top
     * @return its path
     */
    @NotNull
    private String sheet(@NotNull final String name, @Nullable final String folder) {
        return this.create("sheet", name, folder);
    }

    /**
     * Creates a document of the fixture module.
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
     * @param image   its image reference, or {@code null}
     * @param sprites the images of its sprites
     * @param lead    the name of its lead member, or {@code null}
     */
    private void saveSheet(@NotNull final String sheet,
                           @Nullable final Map<String, Object> image,
                           @NotNull final List<Map<String, Object>> sprites,
                           @Nullable final String lead) {
        final long version = this.owner.send("GET", sheet, null).tree().get("summary").get("version")
                .longValue();
        final Map<String, Object> content = new LinkedHashMap<>();
        content.put("title", "t");
        if (image != null) {
            content.put("image", image);
        }
        final List<Map<String, Object>> listed = new ArrayList<>();
        for (int index = 0; index < sprites.size(); index++) {
            listed.add(Map.of("name", "s" + index, "image", sprites.get(index)));
        }
        content.put("sprites", listed);
        if (lead != null) {
            content.put("lead", Map.of("name", lead));
        }
        final HttpTestClient.Answer saved = this.owner.send("PUT", sheet + "/content", HttpTestClient.json(Map.of(
                "content", content, "dataVersion", 1, "version", version)));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Reads where a file is used.
     *
     * @param who  the browser
     * @param file the file
     * @return the answer's body
     */
    @NotNull
    private JsonNode uses(@NotNull final HttpTestClient who, @NotNull final JsonNode file) {
        final HttpTestClient.Answer uses = who.send("GET", this.project + "/assets/" + id(file) + "/uses", null);
        assertThat(uses.status()).as(uses.body()).isEqualTo(200);
        return uses.tree();
    }

    /**
     * Lists the files a person sees by name.
     *
     * @param who the browser
     * @return the files
     */
    @NotNull
    private Map<String, JsonNode> files(@NotNull final HttpTestClient who) {
        final Map<String, JsonNode> files = new LinkedHashMap<>();
        who.send("GET", this.project + "/assets", null).tree().forEach(file -> files.put(file.get("name")
                .stringValue(), file));
        return files;
    }

    /**
     * Reads a document's summary.
     *
     * @param path the document's path
     * @return the summary
     */
    @NotNull
    private JsonNode document(@NotNull final String path) {
        return this.owner.send("GET", path, null).tree().get("summary");
    }

    /**
     * Creates a folder at the top.
     *
     * @param name its name
     * @return its id
     */
    @NotNull
    private String folder(@NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("id").stringValue();
    }

    /**
     * Restricts who sees a folder to the project's owners and administrators.
     *
     * @param folder the folder's id
     */
    private void restrictView(@NotNull final String folder) {
        final String path = this.project + "/folders/" + folder + "/access";
        final long version = this.owner.send("GET", path, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("view", Map.of("restricted", true, "people", List.of()));
        body.put("change", null);
        body.put("version", version);
        final HttpTestClient.Answer set = this.owner.send("PUT", path, HttpTestClient.json(body));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    /**
     * Deletes entries as one deletion.
     *
     * @param entries the entries
     * @param force   whether to force it
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer deleteEntries(@NotNull final List<Map<String, Object>> entries,
                                                final boolean force) {
        return this.owner.send("POST", this.project + "/entries/deletions", HttpTestClient.json(Map.of("entries",
                entries, "force", force)));
    }

    /**
     * Returns the content type of the multipart bodies this test sends.
     *
     * @return the type with its boundary
     */
    @NotNull
    private String multipartType() {
        return "multipart/form-data; boundary=r" + this.suffix;
    }

    /**
     * Builds a multipart body of fields and one file.
     *
     * @param fields the text fields
     * @param name   the file's name
     * @param bytes  its bytes
     * @return the body
     */
    @NotNull
    private byte[] multipart(@NotNull final Map<String, String> fields,
                             @NotNull final String name,
                             @NotNull final byte[] bytes) {
        final String boundary = "r" + this.suffix;
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (final Map.Entry<String, String> field : fields.entrySet()) {
            body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + field.getKey()
                    + "\"\r\n\r\n" + field.getValue() + "\r\n").getBytes(StandardCharsets.UTF_8));
        }
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(bytes);
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return body.toByteArray();
    }

    /**
     * Describes a part of cells whose image is a file.
     *
     * @param key          the part's key
     * @param image        the file
     * @param baseRevision the revision the change is based on
     * @return the change
     */
    @NotNull
    private static Map<String, Object> cells(@NotNull final String key,
                                             @NotNull final JsonNode image,
                                             final long baseRevision) {
        return Map.of("key", key, "content", Map.of("values", List.of(1), "image", ref(image)),
                "baseRevision", baseRevision);
    }

    /**
     * Describes an entry of a deletion.
     *
     * @param kind  the entry's kind
     * @param entry the entry as the server sent it
     * @return the entry
     */
    @NotNull
    private static Map<String, Object> entry(@NotNull final String kind, @NotNull final JsonNode entry) {
        return Map.of("entry", kind, "id", id(entry), "version", entry.get("version").longValue());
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
     * @param entry the entry as the server sent it
     * @return its id
     */
    @NotNull
    private static String id(@NotNull final JsonNode entry) {
        return entry.get("id").stringValue();
    }

    /**
     * Returns the names of the documents of a list.
     *
     * @param documents the documents
     * @return their names in order
     */
    @NotNull
    private static List<String> names(@NotNull final JsonNode documents) {
        final List<String> names = new ArrayList<>();
        documents.forEach(document -> names.add(document.get("name").stringValue()));
        return names;
    }

    /**
     * Returns the paths of references.
     *
     * @param references the references
     * @return their paths in order
     */
    @NotNull
    private static List<String> paths(@NotNull final JsonNode references) {
        final List<String> paths = new ArrayList<>();
        references.forEach(reference -> paths.add(reference.get("path").stringValue()));
        return paths;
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

    /**
     * Runs statements and notes the files they lock.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class LockWatch extends NamedParameterJdbcTemplate {

        /**
         * The ids of the files locked so far, in the order they were locked.
         */
        @NotNull
        private final List<String> locked = new ArrayList<>();

        /**
         * Creates the watch.
         *
         * @param jdbc runs the statements
         */
        LockWatch(@NotNull final JdbcOperations jdbc) {
            super(jdbc);
        }

        /**
         * Runs a statement with one column and notes the files it locks.
         *
         * @param <T>        the column's type
         * @param sql        the statement
         * @param parameters its parameters
         * @param type       the column's type
         * @return the column's values
         */
        @Override
        @NotNull
        public <T> List<T> queryForList(@NotNull final String sql,
                                        @NotNull final SqlParameterSource parameters,
                                        @NotNull final Class<T> type) {
            final List<T> ids = super.queryForList(sql, parameters, type);
            if (sql.contains("from asset") && sql.contains("for update")) {
                ids.forEach(id -> this.locked.add(String.valueOf(id)));
            }
            return ids;
        }
    }
}
