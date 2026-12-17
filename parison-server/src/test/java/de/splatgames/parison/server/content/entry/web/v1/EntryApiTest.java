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

package de.splatgames.parison.server.content.entry.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Moves and deletes several folders, documents and files as one change over real HTTP: all or nothing, under
 * folder access, and undone in one step.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class EntryApiTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The server administrator.
     */
    private HttpTestClient admin;

    /**
     * The owner of the project.
     */
    private HttpTestClient owner;

    /**
     * A name part unique to the test.
     */
    private String run;

    /**
     * The path of the project.
     */
    private String project;

    @BeforeEach
    void createProject() {
        this.run = UUID.randomUUID().toString().substring(0, 6);
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = this.admin.createUser(this.port, "olga" + this.run);
        final Map<String, String> files = new LinkedHashMap<>();
        files.put("Art/logo.png", "PNG");
        files.put("Art/Deep/sketch.svg", "<svg/>");
        files.put("readme.md", "Hello");
        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import-files",
                "multipart/form-data; boundary=b" + this.run, multipart("b" + this.run, zip(files),
                        "{\"Art/logo.png\":\"keep\",\"Art/Deep/sketch.svg\":\"keep\",\"readme.md\":\"keep\"}"));
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        this.project = imported.location();
        assertThat(this.owner.send("PUT", this.project + "/modules/core.translation", null).status()).isLessThan(300);
    }

    @Test
    @DisplayName("folders, documents and files move together, and the places before undo it in one request")
    void movesTogetherAndBack() {
        final JsonNode shared = this.folder(null, "Shared");
        final JsonNode notes = this.folder(null, "Notes");
        final JsonNode lines = this.document(null, "Lines");
        final JsonNode readme = this.files().get("readme.md");

        final HttpTestClient.Answer moved = this.move(this.owner, List.of(
                move("folder", notes, id(shared)), move("document", lines, id(shared)),
                move("file", readme, id(shared))));
        assertThat(moved.status()).as(moved.body()).isEqualTo(200);
        final JsonNode entries = moved.tree().get("moved");
        assertThat(entries.size()).isEqualTo(3);
        for (final JsonNode entry : entries.values()) {
            assertThat(entry.get("folder").stringValue()).isEqualTo(id(shared));
            assertThat(entry.get("from").isNull()).isTrue();
        }
        assertThat(entries.get(1).get("version").longValue()).isEqualTo(lines.get("version").longValue() + 1);
        assertThat(this.documents().get("Lines").get("folder").stringValue()).isEqualTo(id(shared));
        assertThat(this.files().get("readme.md").get("folder").stringValue()).isEqualTo(id(shared));

        final List<Map<String, Object>> back = new ArrayList<>();
        entries.values().forEach(entry -> back.add(body("entry", entry.get("entry").stringValue(), "id",
                entry.get("id").stringValue(), "folder", null, "version", entry.get("version").longValue())));
        final HttpTestClient.Answer undone = this.move(this.owner, back);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(this.documents().get("Lines").get("folder").isNull()).isTrue();
        assertThat(this.files().get("readme.md").get("folder").isNull()).isTrue();
        assertThat(this.folderParent(id(notes))).isNull();
    }

    @Test
    @DisplayName("one refused move moves nothing, and the refusal names the entry")
    void movesAllOrNothing() {
        final JsonNode shared = this.folder(null, "Shared");
        this.document(id(shared), "Harbor");
        final JsonNode free = this.document(null, "Credits");
        final JsonNode clash = this.document(null, "harbor");

        final HttpTestClient.Answer refused = this.move(this.owner, List.of(move("document", free, id(shared)),
                move("document", clash, id(shared))));
        assertThat(refused.status() + " " + refused.tree().get("type").stringValue())
                .isEqualTo("409 urn:parison:problem:name-taken");
        assertThat(refused.tree().get("entry").stringValue()).isEqualTo("document");
        assertThat(refused.tree().get("id").stringValue()).isEqualTo(id(clash));
        assertThat(this.document(id(free)).get("folder").isNull()).as("rolled back").isTrue();

        final JsonNode other = this.folder(null, "Other");
        final JsonNode twin = this.document(id(other), "Credits");
        final HttpTestClient.Answer twins = this.move(this.owner, List.of(move("document", free, id(shared)),
                move("document", twin, id(shared))));
        assertThat(twins.tree().get("type").stringValue()).as("a name taken by an entry moved before it")
                .isEqualTo("urn:parison:problem:name-taken");
        assertThat(twins.tree().get("id").stringValue()).isEqualTo(id(twin));
        assertThat(this.document(id(free)).get("folder").isNull()).isTrue();

        final JsonNode inner = this.folder(id(other), "Inner");
        final HttpTestClient.Answer cycle = this.move(this.owner, List.of(move("document", free, id(inner)),
                move("folder", other, id(inner))));
        assertThat(cycle.status() + " " + cycle.tree().get("type").stringValue())
                .isEqualTo("409 urn:parison:problem:move-cycle");
        assertThat(this.document(id(free)).get("folder").isNull()).isTrue();
    }

    @Test
    @DisplayName("moves check access and versions for every entry, and refuse malformed lists")
    void movesCheckEveryEntry() {
        final HttpTestClient editor = this.member("eddi", "EDITOR");
        final JsonNode locked = this.folder(null, "Locked");
        this.restrict(id(locked), "change");
        final JsonNode free = this.document(null, "Credits");
        final JsonNode open = this.folder(null, "Open");

        final HttpTestClient.Answer forbidden = this.move(editor, List.of(move("document", free, id(open)),
                move("document", free, id(locked))));
        assertThat(forbidden.status()).as("an entry named twice").isEqualTo(422);
        final JsonNode lines = this.document(null, "Lines");
        final HttpTestClient.Answer locking = this.move(editor, List.of(move("document", free, id(open)),
                move("document", lines, id(locked))));
        assertThat(locking.status()).isEqualTo(403);
        assertThat(locking.tree().get("id").stringValue()).isEqualTo(id(lines));
        assertThat(this.documents().get("Credits").get("folder").isNull()).isTrue();

        final HttpTestClient.Answer stale = this.move(editor, List.of(body("entry", "document", "id", id(free),
                "folder", id(open), "version", 7)));
        assertThat(stale.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:version-conflict");
        assertThat(this.move(editor, List.of()).status()).isEqualTo(422);
        assertThat(this.move(editor, List.of(body("entry", "map", "id", id(free), "folder", null, "version", 0)))
                .status()).isEqualTo(422);
        final HttpTestClient viewer = this.member("vera", "VIEWER");
        assertThat(this.move(viewer, List.of(move("document", free, id(open)))).status()).isEqualTo(403);
    }

    @Test
    @DisplayName("folders, documents and files are deleted as one, and one undo brings all of them back")
    void deletesTogetherAndUndoes() {
        final JsonNode art = this.folders().get("Art");
        final JsonNode shared = this.folder(null, "Shared");
        final JsonNode inArt = this.document(id(art), "Palette");
        final JsonNode lines = this.document(id(shared), "Lines");
        final JsonNode readme = this.files().get("readme.md");

        final HttpTestClient.Answer deleted = this.delete(this.owner, List.of(reference("folder", art),
                reference("document", inArt), reference("document", lines), reference("file", readme)));
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        assertThat(deleted.tree().get("folders").intValue()).as("Art and Deep").isEqualTo(2);
        assertThat(deleted.tree().get("documents").intValue()).isEqualTo(2);
        assertThat(deleted.tree().get("files").intValue()).isEqualTo(3);
        assertThat(this.documents()).doesNotContainKeys("Palette", "Lines");
        assertThat(this.files()).isEmpty();
        assertThat(this.folders()).containsOnlyKeys("Shared");
        final String deletion = deleted.tree().get("deletion").stringValue();
        assertThat(this.owner.send("POST", this.project + "/folders/deletions/" + deletion + "/undo", null).status())
                .as("the deletion of one folder is undone elsewhere").isEqualTo(404);

        final HttpTestClient.Answer restored = this.owner.send("POST", this.project + "/entries/deletions/"
                + deletion + "/undo", null);
        assertThat(restored.status()).as(restored.body()).isEqualTo(200);
        assertThat(restored.tree().get("folders").intValue()).isEqualTo(2);
        assertThat(restored.tree().get("documents").intValue()).isEqualTo(2);
        assertThat(restored.tree().get("files").intValue()).isEqualTo(3);
        assertThat(restored.tree().get("renamed").intValue()).isZero();
        assertThat(id(this.documents().get("Lines"))).isEqualTo(id(lines));
        assertThat(this.documents().get("Lines").get("folder").stringValue()).isEqualTo(id(shared));
        assertThat(this.documents().get("Palette").get("folder").stringValue()).isEqualTo(id(art));
        assertThat(this.files().keySet()).containsExactlyInAnyOrder("logo.png", "sketch.svg", "readme.md");
        assertThat(id(this.files().get("readme.md"))).isEqualTo(id(readme));
        assertThat(this.folders()).containsKeys("Art", "Deep", "Shared");
        assertThat(this.owner.send("POST", this.project + "/entries/deletions/" + deletion + "/undo", null).status())
                .as("once").isEqualTo(404);
        assertThat(this.kinds()).contains("DELETED", "RESTORED", "FOLDER_DELETED", "FOLDER_RESTORED");
    }

    @Test
    @DisplayName("an undo numbers a name taken meanwhile and brings back at the top what lost its folder")
    void undoesIntoChangedPlaces() {
        final JsonNode shared = this.folder(null, "Shared");
        final JsonNode credits = this.document(null, "Credits");
        final JsonNode lines = this.document(id(shared), "Lines");
        final HttpTestClient.Answer deleted = this.delete(this.owner, List.of(reference("document", credits),
                reference("document", lines)));
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        this.document(null, "credits");
        assertThat(this.owner.send("DELETE", this.project + "/folders/" + id(shared) + "?version=0", null).status())
                .isEqualTo(200);

        final HttpTestClient.Answer restored = this.owner.send("POST", this.project + "/entries/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null);
        assertThat(restored.status()).as(restored.body()).isEqualTo(200);
        assertThat(restored.tree().get("renamed").intValue()).isEqualTo(1);
        assertThat(this.documents().keySet()).contains("credits", "Credits (2)", "Lines");
        assertThat(this.documents().get("Lines").get("folder").isNull()).isTrue();
    }

    @Test
    @DisplayName("a deletion deletes nothing when one entry is hidden, locked or outdated")
    void deletesAllOrNothing() {
        final HttpTestClient editor = this.member("eddi", "EDITOR");
        final JsonNode hidden = this.folder(null, "Hidden");
        final JsonNode secret = this.document(id(hidden), "Secret");
        this.restrict(id(hidden), "view");
        final JsonNode credits = this.document(null, "Credits");

        final HttpTestClient.Answer unseen = this.delete(editor, List.of(reference("document", credits),
                reference("document", secret)));
        assertThat(unseen.status()).isEqualTo(404);
        assertThat(unseen.tree().get("id").stringValue()).isEqualTo(id(secret));
        assertThat(unseen.body()).doesNotContain("Secret").doesNotContain("Hidden");
        final HttpTestClient.Answer stale = this.delete(editor, List.of(reference("document", credits),
                body("entry", "folder", "id", id(this.folder(null, "Open")), "version", 4)));
        assertThat(stale.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:version-conflict");
        assertThat(this.documents()).containsKeys("Credits", "Secret");
        assertThat(this.folders()).containsKey("Open");
        final HttpTestClient viewer = this.member("vera", "VIEWER");
        assertThat(this.delete(viewer, List.of(reference("document", credits))).status()).isEqualTo(403);
        final HttpTestClient.Answer own = this.delete(editor, List.of(reference("document", credits)));
        assertThat(own.status()).isEqualTo(200);
        assertThat(viewer.send("POST", this.project + "/entries/deletions/" + own.tree().get("deletion")
                .stringValue() + "/undo", null).status()).as("someone else's deletion").isEqualTo(404);
    }

    @Test
    @DisplayName("the endpoints are described for API clients")
    void describesTheEndpoints() {
        final JsonNode paths = this.admin.send("GET", "/v3/api-docs", null).tree().get("paths");

        assertThat(paths.get("/api/v1/projects/{projectId}/entries/moves").get("post").get("responses")
                .propertyNames()).contains("200", "403", "404", "409", "422");
        assertThat(paths.get("/api/v1/projects/{projectId}/entries/deletions").get("post").get("summary")
                .stringValue()).isEqualTo("Deletes several entries as one deletion");
        assertThat(paths.get("/api/v1/projects/{projectId}/entries/deletions/{deletionId}/undo").get("post")
                .get("responses").propertyNames()).contains("200", "403", "404");
    }

    /**
     * Sends a move of several entries.
     *
     * @param who   the browser
     * @param moves the moves
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer move(@NotNull final HttpTestClient who,
                                       @NotNull final List<Map<String, Object>> moves) {
        return who.send("POST", this.project + "/entries/moves", HttpTestClient.json(Map.of("moves", moves)));
    }

    /**
     * Sends a deletion of several entries.
     *
     * @param who     the browser
     * @param entries the entries
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer delete(@NotNull final HttpTestClient who,
                                         @NotNull final List<Map<String, Object>> entries) {
        return who.send("POST", this.project + "/entries/deletions", HttpTestClient.json(Map.of("entries", entries)));
    }

    /**
     * Builds one move.
     *
     * @param entry  the kind
     * @param node   the entry as the server sent it
     * @param target the folder it goes into, or {@code null} for the top
     * @return the move
     */
    @NotNull
    private static Map<String, Object> move(@NotNull final String entry,
                                            @NotNull final JsonNode node,
                                            @Nullable final String target) {
        return body("entry", entry, "id", id(node), "folder", target, "version", node.get("version").longValue());
    }

    /**
     * Builds a reference to an entry.
     *
     * @param entry the kind
     * @param node  the entry as the server sent it
     * @return the reference
     */
    @NotNull
    private static Map<String, Object> reference(@NotNull final String entry, @NotNull final JsonNode node) {
        return body("entry", entry, "id", id(node), "version", node.get("version").longValue());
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
     * @return the document's summary
     */
    @NotNull
    private JsonNode document(@Nullable final String folder, @NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body("module", "core.translation", "type", "table", "name", name, "folder",
                        folder)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("summary");
    }

    /**
     * Lists the project's documents the owner sees, by name.
     *
     * @return the documents
     */
    @NotNull
    private Map<String, JsonNode> documents() {
        final Map<String, JsonNode> documents = new LinkedHashMap<>();
        this.owner.send("GET", this.project + "/documents", null).tree().values()
                .forEach(document -> documents.put(document.get("name").stringValue(), document));
        return documents;
    }

    /**
     * Finds one of the project's documents by id.
     *
     * @param id the document
     * @return its summary
     */
    @NotNull
    private JsonNode document(@NotNull final String id) {
        for (final JsonNode document : this.owner.send("GET", this.project + "/documents", null).tree().values()) {
            if (id(document).equals(id)) {
                return document;
            }
        }
        throw new AssertionError("No document " + id);
    }

    /**
     * Lists the project's folders, by name.
     *
     * @return the folders
     */
    @NotNull
    private Map<String, JsonNode> folders() {
        final Map<String, JsonNode> folders = new LinkedHashMap<>();
        this.owner.send("GET", this.project + "/folders", null).tree().get("folders").values()
                .forEach(folder -> folders.put(folder.get("name").stringValue(), folder));
        return folders;
    }

    /**
     * Returns the parent of a folder.
     *
     * @param id the folder
     * @return the parent's id, or {@code null} at the top
     */
    @Nullable
    private String folderParent(@NotNull final String id) {
        for (final JsonNode folder : this.folders().values()) {
            if (id(folder).equals(id)) {
                return folder.get("parent").isNull() ? null : folder.get("parent").stringValue();
            }
        }
        throw new AssertionError("No folder " + id);
    }

    /**
     * Lists the files the owner sees, by name.
     *
     * @return the files
     */
    @NotNull
    private Map<String, JsonNode> files() {
        final Map<String, JsonNode> files = new LinkedHashMap<>();
        this.owner.send("GET", this.project + "/assets", null).tree()
                .forEach(file -> files.put(file.get("name").stringValue(), file));
        return files;
    }

    /**
     * Lists the kinds of the project's recorded changes.
     *
     * @return the kinds
     */
    @NotNull
    private List<String> kinds() {
        final List<String> kinds = new ArrayList<>();
        this.owner.send("GET", "/api/v1/changes?limit=200&projectId=" + this.project.substring(
                this.project.lastIndexOf('/') + 1), null).tree().values()
                .forEach(change -> kinds.add(change.get("kind").stringValue()));
        return kinds;
    }

    /**
     * Adds a member with a role.
     *
     * @param name the name's start
     * @param role the role
     * @return their browser
     */
    @NotNull
    private HttpTestClient member(@NotNull final String name, @NotNull final String role) {
        final HttpTestClient browser = this.admin.createUser(this.port, name + this.run);
        assertThat(this.owner.send("PUT", this.project + "/members/" + name + this.run,
                HttpTestClient.json(Map.of("role", role))).status()).isEqualTo(200);
        return browser;
    }

    /**
     * Restricts who sees, or who changes, a folder to the project's owners and administrators.
     *
     * @param folder the folder's id
     * @param side   {@code view} or {@code change}
     */
    private void restrict(@NotNull final String folder, @NotNull final String side) {
        final String path = this.project + "/folders/" + folder + "/access";
        final long version = this.owner.send("GET", path, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> body = new HashMap<>();
        body.put(side, Map.of("restricted", true, "people", List.of()));
        body.put("version", version);
        final HttpTestClient.Answer set = this.owner.send("PUT", path, HttpTestClient.json(body));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    /**
     * Returns the id of a JSON object.
     *
     * @param node the object
     * @return its {@code id}
     */
    @NotNull
    private static String id(@NotNull final JsonNode node) {
        return node.get("id").stringValue();
    }

    /**
     * Makes a JSON body from pairs, allowing {@code null} values.
     *
     * @param pairs names and values in turn
     * @return the body
     */
    @NotNull
    private static Map<String, Object> body(@NotNull final Object... pairs) {
        final Map<String, Object> body = new HashMap<>();
        for (int index = 0; index < pairs.length; index += 2) {
            body.put((String) pairs[index], pairs[index + 1]);
        }
        return body;
    }

    /**
     * Builds a multipart body with the files and choices.
     *
     * @param boundary the boundary
     * @param upload   the ZIP bytes
     * @param choices  the choices as JSON
     * @return the body
     */
    @NotNull
    private static byte[] multipart(@NotNull final String boundary,
                                    @NotNull final byte[] upload,
                                    @NotNull final String choices) {
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"files\"; filename=\"f.zip\"\r\n"
                + "Content-Type: application/zip\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(upload);
        body.writeBytes(("\r\n--" + boundary + "\r\nContent-Disposition: form-data; name=\"choices\"\r\n\r\n"
                + choices).getBytes(StandardCharsets.UTF_8));
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return body.toByteArray();
    }

    /**
     * Writes a ZIP of text files.
     *
     * @param files the texts by path
     * @return the ZIP bytes
     */
    @NotNull
    private static byte[] zip(@NotNull final Map<String, String> files) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes, StandardCharsets.UTF_8)) {
            for (final Map.Entry<String, String> file : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(file.getKey()));
                zip.write(file.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return bytes.toByteArray();
    }
}
