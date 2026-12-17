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

package de.splatgames.parison.server.content.folder.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks the folder tree over real HTTP: creating, renaming, moving and deleting folders, documents in folders, the
 * name rules and the path limits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:folders;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class FolderApiTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads and writes rows directly.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The server administrator.
     */
    private HttpTestClient admin;

    /**
     * The owner of the project under test.
     */
    private HttpTestClient owner;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * A name part unique to the test, for users.
     */
    private String run;

    @BeforeEach
    void createProject() {
        this.run = UUID.randomUUID().toString().substring(0, 6);
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = this.admin.createUser(this.port, "olga" + this.run);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Tree")))
                .location();
        this.owner.send("PUT", this.project + "/modules/core.translation", null);
    }

    @Test
    @DisplayName("folders hold documents, which name their folder and their location")
    void placesDocuments() {
        final JsonNode sonnenbach = this.folder(null, "Sonnenbach");
        final JsonNode harbor = this.folder(id(sonnenbach), "Harbor");
        final JsonNode created = this.document(id(harbor), "Harbor lines").tree().get("summary");

        assertThat(created.get("folder").stringValue()).isEqualTo(id(harbor));
        assertThat(created.get("location").stringValue()).isEqualTo("Sonnenbach › Harbor");
        final JsonNode tree = this.owner.send("GET", this.project + "/folders", null).tree();
        assertThat(tree.get("folders").size()).isEqualTo(2);
        assertThat(tree.get("canChange").booleanValue()).isTrue();
        assertThat(tree.get("limits").get("maxDepth").intValue()).isEqualTo(12);
        final JsonNode listed = this.owner.send("GET", this.project + "/documents", null).tree().get(0);
        assertThat(listed.get("location").stringValue()).isEqualTo("Sonnenbach › Harbor");
        final JsonNode top = this.document(null, "Credits").tree().get("summary");
        assertThat(top.get("folder").isNull()).isTrue();
        assertThat(top.get("location").stringValue()).isEmpty();
    }

    @Test
    @DisplayName("names are unique per folder across folders and documents of every type, ignoring case")
    void keepsNamesUniquePerFolder() {
        final JsonNode sonnenbach = this.folder(null, "Sonnenbach");
        this.document(id(sonnenbach), "Harbor");

        final HttpTestClient.Answer folderClash = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(body("parent", id(sonnenbach), "name", "HARBOR")));
        assertThat(folderClash.status() + " " + folderClash.tree().get("type").stringValue())
                .isEqualTo("409 urn:parison:problem:name-taken");
        assertThat(this.document(id(sonnenbach), "harbor").status()).isEqualTo(409);
        assertThat(this.document(null, "Harbor").status()).as("another folder is fine").isEqualTo(201);
        assertThat(this.document(null, "sonnenbach").status()).as("a document beside a folder").isEqualTo(409);
        assertThat(this.document(null, "Dock/Pier").detail())
                .isEqualTo("The document name contains /, which separates folders; create a folder inside the "
                        + "folder instead");
        assertThat(this.owner.send("POST", this.project + "/folders", HttpTestClient.json(body("name", "..")))
                .status()).isEqualTo(422);
    }

    @Test
    @DisplayName("a folder renames and moves as one change, refuses a stale version and a move into itself")
    void renamesAndMovesFolders() {
        final JsonNode chapters = this.folder(null, "Chapters");
        final JsonNode one = this.folder(id(chapters), "01");
        final JsonNode inner = this.folder(id(one), "Inner");

        final HttpTestClient.Answer moved = this.owner.send("PATCH", this.project + "/folders/" + id(one),
                HttpTestClient.json(body("name", "One", "parent", null, "version", 0)));
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(moved.tree().get("parent").isNull()).isTrue();
        assertThat(moved.tree().get("name").stringValue()).isEqualTo("One");
        final HttpTestClient.Answer stale = this.owner.send("PATCH", this.project + "/folders/" + id(one),
                HttpTestClient.json(body("name", "Two", "version", 0)));
        assertThat(stale.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:version-conflict");
        final HttpTestClient.Answer cycle = this.owner.send("PATCH", this.project + "/folders/" + id(one),
                HttpTestClient.json(body("parent", id(inner), "version", moved.tree().get("version").longValue())));
        assertThat(cycle.status() + " " + cycle.tree().get("type").stringValue())
                .isEqualTo("409 urn:parison:problem:move-cycle");
        final HttpTestClient.Answer self = this.owner.send("PATCH", this.project + "/folders/" + id(one),
                HttpTestClient.json(body("parent", id(one), "version", moved.tree().get("version").longValue())));
        assertThat(self.status()).isEqualTo(409);
        assertThat(this.kinds()).contains("FOLDER_CREATED", "FOLDER_RENAMED", "FOLDER_MOVED");
    }

    @Test
    @DisplayName("a document moves and renames as one change, recorded in the activity and not in its history")
    void movesDocuments() {
        final JsonNode shared = this.folder(null, "Shared");
        final JsonNode created = this.document(null, "Items").tree().get("summary");
        final String path = this.project + "/documents/" + created.get("id").stringValue();

        final HttpTestClient.Answer moved = this.owner.send("PATCH", path,
                HttpTestClient.json(body("folder", id(shared), "name", "All items", "version", 0)));
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        assertThat(moved.tree().get("folder").stringValue()).isEqualTo(id(shared));
        assertThat(moved.tree().get("name").stringValue()).isEqualTo("All items");
        assertThat(moved.tree().get("version").longValue()).isEqualTo(1);
        final HttpTestClient.Answer back = this.owner.send("PATCH", path,
                HttpTestClient.json(body("folder", null, "version", 1)));
        assertThat(back.tree().get("folder").isNull()).isTrue();
        assertThat(this.owner.send("PATCH", path, HttpTestClient.json(body("folder", "nonsense", "version", 2)))
                .status()).isEqualTo(422);
        assertThat(this.owner.send("PATCH", path, HttpTestClient.json(body("folder", UUID.randomUUID().toString(),
                "version", 2))).status()).isEqualTo(404);

        final JsonNode changes = this.owner.send("GET", "/api/v1/changes?projectId=" + projectId(this.project), null)
                .tree();
        final List<String> kinds = new ArrayList<>();
        changes.values().forEach(change -> kinds.add(change.get("kind").stringValue()));
        assertThat(kinds).contains("MOVED", "RENAMED");
        final JsonNode move = changes.values().stream().filter(change -> change.get("kind").stringValue()
                .equals("MOVED")).reduce((first, second) -> second).orElseThrow();
        assertThat(move.get("from").get("folder").isNull()).isTrue();
        assertThat(move.get("to").get("location").stringValue()).isEqualTo("Shared");
        assertThat(this.owner.send("GET", path + "/history", null).tree().size())
                .as("moves are no content changes").isZero();
    }

    @Test
    @DisplayName("deleting a folder moves its contents up by default, numbers clashing names, and undoes")
    void deletesKeepingContents() {
        final JsonNode region = this.folder(null, "Region");
        this.document(null, "Map");
        final String inside = this.document(id(region), "map").tree().get("summary").get("id").stringValue();
        this.folder(id(region), "Notes");

        final JsonNode counts = this.owner.send("GET", this.project + "/folders/" + id(region) + "/contents", null)
                .tree();
        assertThat(counts.get("documents").intValue()).isEqualTo(1);
        assertThat(counts.get("folders").intValue()).isEqualTo(1);
        assertThat(counts.get("files").intValue()).isZero();
        final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/folders/" + id(region)
                + "?version=0", null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        assertThat(deleted.tree().get("mode").stringValue()).isEqualTo("KEEP");
        assertThat(deleted.tree().get("renamed").get(0).get("renamed").stringValue()).isEqualTo("map (2)");
        assertThat(this.names()).containsExactlyInAnyOrder("Map", "map (2)");
        assertThat(this.folderNames()).containsExactly("Notes");

        final HttpTestClient.Answer undone = this.owner.send("POST", this.project + "/folders/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(undone.tree().get("folder").get("id").stringValue()).isEqualTo(id(region));
        assertThat(undone.tree().get("documents").intValue()).isEqualTo(1);
        assertThat(this.names()).containsExactlyInAnyOrder("Map", "map");
        assertThat(this.owner.send("GET", this.project + "/documents/" + inside, null).tree().get("summary")
                .get("folder").stringValue()).isEqualTo(id(region));
        assertThat(this.folderNames()).containsExactlyInAnyOrder("Region", "Notes");
        assertThat(this.owner.send("POST", this.project + "/folders/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null).status()).as("only once")
                .isEqualTo(404);
    }

    @Test
    @DisplayName("undoing a deletion that kept the contents keeps a later rename and leaves what moved elsewhere, "
            + "and says so")
    void undoKeepsLaterChanges() {
        final JsonNode region = this.folder(null, "Region");
        final JsonNode notes = this.folder(null, "Notes");
        this.document(null, "Map");
        this.folder(null, "Sketches");
        final String map = this.document(id(region), "Map").tree().get("summary").get("id").stringValue();
        final String tiles = this.document(id(region), "Tiles").tree().get("summary").get("id").stringValue();
        final String sketches = id(this.folder(id(region), "Sketches"));
        final String plans = id(this.folder(id(region), "Plans"));
        final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/folders/" + id(region)
                + "?version=0", null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        assertThat(this.names()).contains("Map (2)");
        assertThat(this.folderNames()).contains("Sketches (2)", "Plans");

        // A colleague renames what the deletion numbered, moves one away, and renames one the deletion left alone.
        final HttpTestClient.Answer harbor = this.owner.send("PATCH", this.project + "/documents/" + map,
                HttpTestClient.json(body("name", "Harbor", "version", this.documentVersion(map))));
        assertThat(harbor.status()).as(harbor.body()).isEqualTo(200);
        final HttpTestClient.Answer away = this.owner.send("PATCH", this.project + "/documents/" + tiles,
                HttpTestClient.json(body("folder", id(notes), "version", this.documentVersion(tiles))));
        assertThat(away.status()).as(away.body()).isEqualTo(200);
        final HttpTestClient.Answer drafts = this.owner.send("PATCH", this.project + "/folders/" + plans,
                HttpTestClient.json(body("name", "Drafts", "version", this.folderVersion(plans))));
        assertThat(drafts.status()).as(drafts.body()).isEqualTo(200);

        final HttpTestClient.Answer undone = this.owner.send("POST", this.project + "/folders/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        final JsonNode back = this.owner.send("GET", this.project + "/documents/" + map, null).tree()
                .get("summary");
        assertThat(back.get("name").stringValue()).as("the colleague's rename stays").isEqualTo("Harbor");
        assertThat(back.get("folder").stringValue()).isEqualTo(id(region));
        assertThat(this.owner.send("GET", this.project + "/documents/" + tiles, null).tree().get("summary")
                .get("folder").stringValue()).as("what was moved elsewhere stays there").isEqualTo(id(notes));
        assertThat(this.folderNames()).as("only the name the deletion gave comes back")
                .containsExactlyInAnyOrder("Region", "Notes", "Sketches", "Sketches", "Drafts");
        assertThat(this.parentOf(sketches)).isEqualTo(id(region));
        assertThat(this.parentOf(plans)).isEqualTo(id(region));
        assertThat(undone.tree().get("documents").intValue()).isEqualTo(1);
        final Map<String, String> kept = new HashMap<>();
        undone.tree().get("kept").values().forEach(entry -> kept.put(entry.get("id").stringValue(),
                entry.get("entry").stringValue() + " " + entry.get("name").stringValue() + " "
                        + entry.get("why").stringValue()));
        assertThat(kept).containsExactlyInAnyOrderEntriesOf(Map.of(map, "document Harbor RENAMED",
                tiles, "document Tiles MOVED", plans, "folder Drafts RENAMED"));
    }

    @Test
    @DisplayName("an undo of a move row with neither a former nor a given name reports no rename and keeps the name")
    void undoOfAMoveWithoutNamesRenamesNothing() {
        final JsonNode region = this.folder(null, "Region");
        final String map = this.document(id(region), "Map").tree().get("summary").get("id").stringValue();
        final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/folders/" + id(region)
                + "?version=0", null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final String deletion = deleted.tree().get("deletion").stringValue();
        assertThat(this.jdbc.sql("UPDATE trashed_move SET former_name = NULL, given_name = NULL "
                + "WHERE deletion_id = :deletion AND subject_id = :subject")
                .param("deletion", UUID.fromString(deletion)).param("subject", UUID.fromString(map)).update())
                .as("the row exists").isEqualTo(1);

        final HttpTestClient.Answer undone = this.owner.send("POST", this.project + "/folders/deletions/"
                + deletion + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(undone.tree().get("kept").size()).as("no RENAMED entry").isZero();
        assertThat(this.nameOf(map)).isEqualTo("Map");
    }

    @Test
    @DisplayName("an undo that keeps a later name numbers it when what comes back first took that name")
    void undoNumbersAKeptNameThatClashes() {
        final JsonNode region = this.folder(null, "Region");
        final String top = this.document(null, "Map").tree().get("summary").get("id").stringValue();
        final String map = this.document(id(region), "Map").tree().get("summary").get("id").stringValue();
        final String tiles = this.document(id(region), "Tiles").tree().get("summary").get("id").stringValue();
        final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/folders/" + id(region)
                + "?version=0", null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        // The top's own Map gives up its name, and Tiles, beside "Map (2)", takes the name Map had in Region.
        assertThat(this.owner.send("PATCH", this.project + "/documents/" + top,
                HttpTestClient.json(body("name", "World", "version", this.documentVersion(top)))).status())
                .isEqualTo(200);
        assertThat(this.owner.send("PATCH", this.project + "/documents/" + tiles,
                HttpTestClient.json(body("name", "Map", "version", this.documentVersion(tiles)))).status())
                .isEqualTo(200);

        final HttpTestClient.Answer undone = this.owner.send("POST", this.project + "/folders/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(this.nameOf(map)).isEqualTo("Map");
        assertThat(this.nameOf(tiles)).isEqualTo("Map (2)");
        assertThat(undone.tree().get("kept").get(0).get("name").stringValue()).isEqualTo("Map (2)");
    }

    @Test
    @DisplayName("an undo keeps the name a file was given after the deletion and reports it, and counts what went to "
            + "the trash since")
    void undoKeepsARenamedFile() {
        final JsonNode region = this.folder(null, "Region");
        final HttpTestClient.Answer uploaded = this.owner.upload(this.project + "/assets?folder=" + id(region),
                "multipart/form-data; boundary=" + this.run, this.multipart("notes.txt", "lines"));
        assertThat(uploaded.status()).as(uploaded.body()).isEqualTo(201);
        final String file = uploaded.tree().get("id").stringValue();
        final String gone = this.document(id(region), "Gone").tree().get("summary").get("id").stringValue();
        final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/folders/" + id(region)
                + "?version=0", null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final long version = this.asset(file).get("version").longValue();
        final HttpTestClient.Answer renamed = this.owner.send("PATCH", this.project + "/assets/" + file,
                HttpTestClient.json(body("name", "lines.txt", "version", version)));
        assertThat(renamed.status()).as(renamed.body()).isEqualTo(200);
        assertThat(this.owner.send("DELETE", this.project + "/documents/" + gone + "?version="
                + this.documentVersion(gone), null).status()).isEqualTo(200);

        final HttpTestClient.Answer undone = this.owner.send("POST", this.project + "/folders/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        final JsonNode back = this.asset(file);
        assertThat(back.get("name").stringValue()).isEqualTo("lines.txt");
        assertThat(back.get("folder").stringValue()).isEqualTo(id(region));
        assertThat(undone.tree().get("kept").size()).as(undone.body()).isEqualTo(1);
        assertThat(undone.tree().get("kept").get(0).get("entry").stringValue()).isEqualTo("file");
        assertThat(undone.tree().get("kept").get(0).get("name").stringValue()).isEqualTo("lines.txt");
        assertThat(undone.tree().get("notListed").intValue()).as("the document in the trash").isEqualTo(1);
    }

    @Test
    @DisplayName("deleting everything says how much went, and the undo brings back ids, content and history")
    void deletesEverything() {
        final JsonNode region = this.folder(null, "Region");
        final JsonNode inner = this.folder(id(region), "Inner");
        final String document = this.document(id(inner), "Lines").tree().get("summary").get("id").stringValue();
        final String path = this.project + "/documents/" + document;
        final HttpTestClient.Answer saved = this.owner.send("PUT", path + "/content", "{\"dataVersion\":5,"
                + "\"content\":{\"sourceLocale\":\"en\",\"locales\":[\"en\"],\"entries\":[{\"id\":"
                + "\"019a0000-0000-7000-8000-000000000001\",\"key\":\"a\",\"texts\":{\"en\":{\"text\":\"Hi\"}}}]},"
                + "\"version\":0}");
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);

        final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/folders/" + id(region)
                + "?mode=EVERYTHING&version=0", null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        assertThat(deleted.tree().get("documents").intValue()).isEqualTo(1);
        assertThat(deleted.tree().get("folders").intValue()).isEqualTo(1);
        assertThat(this.owner.send("GET", path, null).status()).isEqualTo(404);
        assertThat(this.folderNames()).isEmpty();

        assertThat(this.owner.send("POST", this.project + "/folders/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null).status()).isEqualTo(200);
        final HttpTestClient.Answer back = this.owner.send("GET", path, null);
        assertThat(back.status()).isEqualTo(200);
        assertThat(back.tree().get("summary").get("location").stringValue()).isEqualTo("Region › Inner");
        assertThat(back.tree().get("content").get("entries").size()).isEqualTo(1);
        assertThat(this.owner.send("GET", path + "/history", null).tree().size()).isPositive();
        assertThat(this.kinds()).contains("FOLDER_DELETED", "DELETED", "FOLDER_RESTORED", "RESTORED");
    }

    @Test
    @DisplayName("the depth limit refuses a 13th level until the project lifts it with an acknowledgment")
    void keepsTheLimits() {
        String parent = null;
        for (int level = 1; level <= 12; level++) {
            parent = id(this.folder(parent, "L" + level));
        }
        final HttpTestClient.Answer deep = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(body("parent", parent, "name", "L13")));
        assertThat(deep.status() + " " + deep.tree().get("type").stringValue())
                .isEqualTo("422 urn:parison:problem:path-limit");
        assertThat(deep.tree().get("places").size()).isEqualTo(1);
        assertThat(deep.tree().get("places").get(0).get("path").stringValue())
                .isEqualTo("L1/L2/L3/L4/L5/L6/L7/L8/L9/L10/L11/L12/L13");
        assertThat(deep.tree().get("places").get(0).get("kind").stringValue()).isEqualTo("too-deep");
        assertThat(deep.tree().get("places").get(0).get("value").intValue()).isEqualTo(13);
        assertThat(deep.tree().get("places").get(0).get("limit").intValue()).isEqualTo(12);
        assertThat(deep.tree().get("more").intValue()).isZero();
        assertThat(deep.detail()).startsWith("The folder is nested 13 folders deep");
        assertThat(this.owner.send("PUT", this.project + "/path-limits",
                HttpTestClient.json(body("lifted", true))).status()).as("needs the acknowledgment").isEqualTo(422);
        final HttpTestClient.Answer lifted = this.owner.send("PUT", this.project + "/path-limits",
                HttpTestClient.json(body("lifted", true, "acknowledged", true)));
        assertThat(lifted.tree().get("lifted").booleanValue()).isTrue();
        final String thirteen = id(this.folder(parent, "L13"));

        final JsonNode violations = this.owner.send("GET", this.project + "/path-limits/violations", null).tree();
        assertThat(violations.size()).isEqualTo(1);
        assertThat(violations.get(0).get("id").stringValue()).isEqualTo(thirteen);
        assertThat(violations.get(0).get("entry").stringValue()).isEqualTo("folder");
        assertThat(violations.get(0).get("folder").booleanValue()).isTrue();
        assertThat(violations.get(0).get("kind").stringValue()).isEqualTo("too-deep");
        assertThat(violations.get(0).get("value").intValue()).isEqualTo(13);
        assertThat(violations.get(0).get("limit").intValue()).isEqualTo(12);
        final HttpTestClient.Answer back = this.owner.send("PUT", this.project + "/path-limits",
                HttpTestClient.json(body("lifted", false)));
        assertThat(back.status()).isEqualTo(409);
        assertThat(back.detail()).startsWith("1 folder, document or file breaks the limits");
        assertThat(back.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:path-limit");
        assertThat(back.tree().get("places").get(0).get("kind").stringValue()).isEqualTo("too-deep");
        this.owner.send("DELETE", this.project + "/folders/" + thirteen + "?version=0", null);
        assertThat(this.owner.send("PUT", this.project + "/path-limits", HttpTestClient.json(body("lifted", false)))
                .tree().get("lifted").booleanValue()).isFalse();
        assertThat(this.securityKinds()).contains("PATH_LIMITS_CHANGED");
    }

    /**
     * Creates a folder.
     *
     * @param parent the parent id, or {@code null} for the top
     * @param name   the name
     * @return the folder
     */
    @NotNull
    private JsonNode folder(@Nullable final String parent, @NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(body("parent", parent, "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree();
    }

    /**
     * Creates a translation table.
     *
     * @param folder the folder id, or {@code null} for the top
     * @param name   the name
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer document(@Nullable final String folder, @NotNull final String name) {
        return this.owner.send("POST", this.project + "/documents", HttpTestClient.json(body("module",
                "core.translation", "type", "table", "name", name, "folder", folder)));
    }

    /**
     * Finds one file of the project.
     *
     * @param file the file id
     * @return the file as the list shows it
     */
    @NotNull
    private JsonNode asset(@NotNull final String file) {
        return this.owner.send("GET", this.project + "/assets", null).tree().valueStream()
                .filter(node -> id(node).equals(file)).findFirst().orElseThrow();
    }

    /**
     * Builds a multipart body of one file.
     *
     * @param name the file's name
     * @param text its content
     * @return the body
     */
    @NotNull
    private byte[] multipart(@NotNull final String name, @NotNull final String text) {
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + this.run + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + "\"\r\nContent-Type: text/plain\r\n\r\n" + text + "\r\n--" + this.run + "--\r\n")
                .getBytes(StandardCharsets.UTF_8));
        return body.toByteArray();
    }

    /**
     * Reads the version of a document.
     *
     * @param document the document id
     * @return its version
     */
    private long documentVersion(@NotNull final String document) {
        return this.owner.send("GET", this.project + "/documents/" + document, null).tree().get("summary")
                .get("version").longValue();
    }

    /**
     * Reads the name of a document.
     *
     * @param document the document id
     * @return its name
     */
    @NotNull
    private String nameOf(@NotNull final String document) {
        return this.owner.send("GET", this.project + "/documents/" + document, null).tree().get("summary")
                .get("name").stringValue();
    }

    /**
     * Finds one folder of the project.
     *
     * @param folder the folder id
     * @return the folder as the tree lists it
     */
    @NotNull
    private JsonNode folderNode(@NotNull final String folder) {
        return this.owner.send("GET", this.project + "/folders", null).tree().get("folders").values().stream()
                .filter(node -> id(node).equals(folder)).findFirst().orElseThrow();
    }

    /**
     * Reads the version of a folder.
     *
     * @param folder the folder id
     * @return its version
     */
    private long folderVersion(@NotNull final String folder) {
        return this.folderNode(folder).get("version").longValue();
    }

    /**
     * Reads the parent of a folder.
     *
     * @param folder the folder id
     * @return the parent id, or {@code null} at the top
     */
    @Nullable
    private String parentOf(@NotNull final String folder) {
        final JsonNode parent = this.folderNode(folder).get("parent");
        return parent == null || parent.isNull() ? null : parent.stringValue();
    }

    /**
     * Lists the names of the project's documents.
     *
     * @return the names
     */
    @NotNull
    private List<String> names() {
        final List<String> names = new ArrayList<>();
        this.owner.send("GET", this.project + "/documents", null).tree().values()
                .forEach(document -> names.add(document.get("name").stringValue()));
        return names;
    }

    /**
     * Lists the names of the project's folders.
     *
     * @return the names
     */
    @NotNull
    private List<String> folderNames() {
        final List<String> names = new ArrayList<>();
        this.owner.send("GET", this.project + "/folders", null).tree().get("folders").values()
                .forEach(folder -> names.add(folder.get("name").stringValue()));
        return names;
    }

    /**
     * Lists the kinds of the project's recorded changes.
     *
     * @return the kinds, newest first
     */
    @NotNull
    private List<String> kinds() {
        final List<String> kinds = new ArrayList<>();
        this.owner.send("GET", "/api/v1/changes?limit=200&projectId=" + projectId(this.project), null).tree()
                .values().forEach(change -> kinds.add(change.get("kind").stringValue()));
        return kinds;
    }

    /**
     * Lists the kinds of the security log's entries.
     *
     * @return the kinds
     */
    @NotNull
    private List<String> securityKinds() {
        final List<String> kinds = new ArrayList<>();
        this.admin.send("GET", "/api/v1/security-events?limit=200", null).tree().get("events").values()
                .forEach(entry -> kinds.add(entry.get("kind").stringValue()));
        return kinds;
    }

    /**
     * Returns the id of a JSON object.
     *
     * @param node the object
     * @return its {@code id}
     */
    @NotNull
    static String id(@NotNull final JsonNode node) {
        return node.get("id").stringValue();
    }

    /**
     * Returns the id at the end of a project path.
     *
     * @param project the path
     * @return the id
     */
    @NotNull
    static String projectId(@NotNull final String project) {
        return project.substring(project.lastIndexOf('/') + 1);
    }

    /**
     * Makes a JSON body from pairs, allowing {@code null} values.
     *
     * @param pairs names and values in turn
     * @return the body
     */
    @NotNull
    static Map<String, Object> body(@NotNull final Object... pairs) {
        final Map<String, Object> body = new HashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            body.put((String) pairs[index], pairs[index + 1]);
        }
        return body;
    }
}
