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

package de.splatgames.parison.server.workspace.activity.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Checks over real HTTP who-changed-what, the change list, the recent documents and the progress in summaries.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:activity;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class ActivityApiTest {

    /**
     * Makes the user names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * A table with German as target locale: one of two entries is translated.
     */
    private static final String HALF_GERMAN = "{\"sourceLocale\":\"en\",\"locales\":[\"en\",\"de\"],\"entries\":["
            + "{\"id\":\"019a0000-0000-7000-8000-000000000001\",\"key\":\"a\",\"texts\":{\"en\":{\"text\":\"A\"},"
            + "\"de\":{\"text\":\"A\"}}},{\"id\":\"019a0000-0000-7000-8000-000000000002\",\"key\":\"b\",\"texts\":"
            + "{\"en\":{\"text\":\"B\"}}}]}";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Writes and reads change rows directly, to place earlier saves at chosen times.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The server administrator.
     */
    private HttpTestClient admin;

    /**
     * The prefix of this test's user names.
     */
    private String prefix;

    /**
     * The owner of the project under test.
     */
    private HttpTestClient owner;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * The id of the project under test.
     */
    private String projectId;

    @BeforeEach
    void createProject() {
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.prefix = "t" + RUN.incrementAndGet();
        this.owner = this.admin.createUser(this.port, this.prefix + "owner");
        final HttpTestClient.Answer created = this.owner.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Activity " + this.prefix)));
        this.project = created.location();
        this.projectId = created.tree().get("id").stringValue();
        this.owner.send("PUT", this.project + "/modules/core.translation", null);
    }

    @Test
    @DisplayName("documents and projects say who changed them last")
    void recordsWhoChanged() {
        final HttpTestClient editor = this.member("editor", "EDITOR");
        final String document = this.document(this.owner, "Table");
        assertThat(this.owner.send("GET", document, null).tree().get("summary").get("updatedBy"))
                .hasToString("{\"username\":\"" + this.prefix + "owner\",\"displayName\":\"" + this.prefix
                        + "owner\"}");

        final HttpTestClient.Answer replaced = editor.send("PUT", document + "/content",
                "{\"dataVersion\":5,\"content\":" + HALF_GERMAN + ",\"version\":0}");

        assertThat(replaced.status()).as(replaced.body()).isEqualTo(200);
        assertThat(replaced.tree().get("summary").get("updatedBy").get("username").stringValue())
                .isEqualTo(this.prefix + "editor");
        assertThat(this.owner.send("GET", this.project + "/documents", null).tree().get(0).get("updatedBy")
                .get("username").stringValue()).isEqualTo(this.prefix + "editor");
        final JsonNode projectView = this.owner.send("GET", this.project, null).tree();
        assertThat(projectView.get("updatedBy").get("username").stringValue()).as("enabled the module")
                .isEqualTo(this.prefix + "owner");
        final HttpTestClient.Answer renamed = this.admin.send("PATCH", this.project, HttpTestClient.json(Map.of(
                "name", "Renamed " + this.prefix, "version", projectView.get("version").longValue())));
        assertThat(renamed.tree().get("updatedBy").get("username").stringValue()).isEqualTo("admin");
    }

    @Test
    @DisplayName("the change list shows every kind of change newest first, with users and current names")
    void listsChanges() {
        final HttpTestClient editor = this.member("editor", "EDITOR");
        final String document = this.document(this.owner, "Table");
        final String documentId = document.substring(document.lastIndexOf('/') + 1);
        editor.send("PUT", document + "/content", "{\"dataVersion\":5,\"content\":" + HALF_GERMAN + ",\"version\":0}");
        editor.send("PATCH", document, HttpTestClient.json(Map.of("name", "Strings", "version", 1)));
        final String other = this.document(this.owner, "Other");
        assertThat(this.owner.send("DELETE", other + "?version=0", null).status()).isEqualTo(200);

        final JsonNode changes = this.owner.send("GET", "/api/v1/changes?projectId=" + this.projectId, null).tree();

        assertThat(kinds(changes)).containsExactly("DELETED by owner: Other (deleted)",
                "CREATED by owner: Other (deleted)", "RENAMED by editor: Strings", "UPDATED by editor: Strings",
                "CREATED by owner: Strings");
        final JsonNode oldest = changes.get(4);
        assertThat(oldest.get("document").get("id").stringValue()).isEqualTo(documentId);
        assertThat(oldest.get("project").get("id").stringValue()).isEqualTo(this.projectId);
        assertThat(oldest.get("project").get("name").stringValue()).isEqualTo("Activity " + this.prefix);
        assertThat(oldest.get("module").stringValue()).isEqualTo("core.translation");
        assertThat(oldest.get("type").stringValue()).isEqualTo("table");
        assertThat(oldest.get("user").get("displayName").stringValue()).isEqualTo(this.prefix + "owner");
        assertThat(oldest.get("at").isString()).isTrue();
        assertThat(this.owner.send("GET", "/api/v1/changes", null).tree()).as("all projects of the owner")
                .isEqualTo(changes);
    }

    @Test
    @DisplayName("the change list pages with the 'before' cursor without gaps or repeats")
    void pagesChanges() {
        final HttpTestClient editor = this.member("editor", "EDITOR");
        final String document = this.document(this.owner, "Table");
        for (int version = 0; version < 4; version++) {
            final HttpTestClient author = version % 2 == 0 ? editor : this.owner;
            assertThat(author.send("PUT", document + "/content", "{\"dataVersion\":5,\"content\":" + HALF_GERMAN
                    + ",\"version\":" + version + "}").status()).isEqualTo(200);
        }
        final List<String> all = ids(this.owner.send("GET", "/api/v1/changes?projectId=" + this.projectId, null)
                .tree());
        assertThat(all).hasSize(5);

        final List<String> paged = new ArrayList<>();
        String before = null;
        for (int page = 0; page < 3; page++) {
            final JsonNode answer = this.owner.send("GET", "/api/v1/changes?limit=2&projectId=" + this.projectId
                    + (before == null ? "" : "&before=" + before), null).tree();
            paged.addAll(ids(answer));
            before = answer.isEmpty() ? before : answer.get(answer.size() - 1).get("id").stringValue();
        }

        assertThat(paged).isEqualTo(all);
        assertThat(this.owner.send("GET", "/api/v1/changes?limit=2&projectId=" + this.projectId + "&before="
                + before, null).tree().isEmpty()).isTrue();
    }

    @Test
    @DisplayName("saves by the same user in quick succession are one change")
    void coalescesQuickSaves() {
        final HttpTestClient editor = this.member("editor", "EDITOR");
        final String document = this.document(this.owner, "Table");
        for (int version = 0; version < 3; version++) {
            assertThat(editor.send("PUT", document + "/content", "{\"dataVersion\":5,\"content\":" + HALF_GERMAN
                    + ",\"version\":" + version + "}").status()).isEqualTo(200);
        }

        assertThat(kinds(this.owner.send("GET", "/api/v1/changes?projectId=" + this.projectId, null).tree()))
                .containsExactly("UPDATED by editor: Table", "CREATED by owner: Table");
    }

    @Test
    @DisplayName("a save 4:59 after the user's previous one continues its change; one 5:01 after adds a change")
    void coalescesWithinFiveMinutes() {
        final HttpTestClient editor = this.member("editor", "EDITOR");
        final UUID editorId = this.userId(this.prefix + "editor");
        final Instant now = Instant.now().truncatedTo(ChronoUnit.MICROS);
        final String close = this.document(this.owner, "Close");
        final UUID continued = this.earlierSave(close, editorId, now.minus(Duration.ofSeconds(4 * 60 + 59)));
        final String far = this.document(this.owner, "Far");
        final UUID ended = this.earlierSave(far, editorId, now.minus(Duration.ofSeconds(5 * 60 + 1)));

        assertThat(editor.send("PUT", close + "/content", "{\"dataVersion\":5,\"content\":" + HALF_GERMAN
                + ",\"version\":0}").status()).isEqualTo(200);
        assertThat(editor.send("PUT", far + "/content", "{\"dataVersion\":5,\"content\":" + HALF_GERMAN
                + ",\"version\":0}").status()).isEqualTo(200);

        final List<Map<String, Object>> closeRows = this.updates(close);
        assertThat(closeRows).hasSize(1);
        assertThat(closeRows.getFirst().get("id")).isEqualTo(continued);
        assertThat(((OffsetDateTime) closeRows.getFirst().get("changed_at")).toInstant()).isAfterOrEqualTo(now);
        final List<Map<String, Object>> farRows = this.updates(far);
        assertThat(farRows).hasSize(2);
        assertThat(farRows.getFirst().get("id")).isEqualTo(ended);
        assertThat(((OffsetDateTime) farRows.getFirst().get("changed_at")).toInstant())
                .isEqualTo(now.minus(Duration.ofSeconds(5 * 60 + 1)));
    }

    @Test
    @DisplayName("a save never continues another user's change or a change of another kind")
    void coalescesOnlyOwnUpdates() {
        final HttpTestClient editor = this.member("editor", "EDITOR");
        final UUID ownerId = this.userId(this.prefix + "owner");
        final String document = this.document(this.owner, "Shared");
        this.earlierSave(document, ownerId, Instant.now().minus(Duration.ofMinutes(1)));

        assertThat(editor.send("PUT", document + "/content", "{\"dataVersion\":5,\"content\":" + HALF_GERMAN
                + ",\"version\":0}").status()).isEqualTo(200);
        assertThat(editor.send("PATCH", document, HttpTestClient.json(Map.of("name", "Renamed", "version", 1)))
                .status()).isEqualTo(200);
        assertThat(editor.send("PUT", document + "/content", "{\"dataVersion\":5,\"content\":" + HALF_GERMAN
                + ",\"version\":2}").status()).isEqualTo(200);

        assertThat(kinds(this.owner.send("GET", "/api/v1/changes?projectId=" + this.projectId, null).tree()))
                .containsExactly("UPDATED by editor: Renamed", "RENAMED by editor: Renamed",
                        "UPDATED by editor: Renamed", "UPDATED by owner: Renamed", "CREATED by owner: Renamed");
    }

    @Test
    @DisplayName("the change list hides projects the user is no member of and checks its parameters")
    void checksChangeAccessAndParameters() {
        this.document(this.owner, "Table");
        final HttpTestClient stranger = this.admin.createUser(this.port, this.prefix + "stranger");

        assertThat(stranger.send("GET", "/api/v1/changes", null).tree().isEmpty()).isTrue();
        assertThat(stranger.send("GET", "/api/v1/changes?projectId=" + this.projectId, null).status())
                .isEqualTo(404);
        assertThat(ids(this.admin.send("GET", "/api/v1/changes?limit=200", null).tree())).as("administrators")
                .isNotEmpty();
        assertThat(this.owner.send("GET", "/api/v1/changes?limit=0", null).detail())
                .isEqualTo("The limit must be between 1 and 200; it is 0");
        assertThat(this.owner.send("GET", "/api/v1/changes?limit=201", null).status()).isEqualTo(422);
        assertThat(this.owner.send("GET", "/api/v1/changes?limit=1", null).tree().size()).isEqualTo(1);
        final HttpTestClient.Answer unknown = this.owner.send("GET",
                "/api/v1/changes?before=019a0000-0000-7000-8000-000000000009", null);
        assertThat(unknown.status()).isEqualTo(422);
        assertThat(unknown.detail()).isEqualTo("There is no change 019a0000-0000-7000-8000-000000000009 to "
                + "continue before; start again without 'before'");
    }

    @Test
    @DisplayName("changes made with an API token count as the token's user, but fetching with it opens nothing")
    void tokensActAsTheirUser() {
        final HttpTestClient editor = this.member("editor", "EDITOR");
        final String document = this.document(this.owner, "Table");
        final String text = editor.send("POST", "/api/v1/me/tokens", HttpTestClient.json(Map.of("name", "CI")))
                .tree().get("text").stringValue();
        final HttpTestClient tool = HttpTestClient.withToken(this.port, text);

        assertThat(tool.send("GET", document, null).status()).isEqualTo(200);
        assertThat(editor.send("GET", "/api/v1/me/recent-documents", null).tree().isEmpty())
                .as("a token fetch is not opening").isTrue();
        assertThat(tool.send("PUT", document + "/content", "{\"dataVersion\":5,\"content\":" + HALF_GERMAN
                + ",\"version\":0}").status()).isEqualTo(200);

        final JsonNode changes = this.owner.send("GET", "/api/v1/changes?limit=1&projectId=" + this.projectId, null)
                .tree();
        assertThat(kinds(changes)).containsExactly("UPDATED by editor: Table");
        assertThat(names(editor.send("GET", "/api/v1/me/recent-documents", null).tree()))
                .as("a change with a token is a change").containsExactly("Table");
    }

    @Test
    @DisplayName("recent documents are the ones the user opened or changed, newest first, with their progress")
    void listsRecentDocuments() {
        final HttpTestClient editor = this.member("editor", "EDITOR");
        final String first = this.document(this.owner, "First");
        final String second = this.document(this.owner, "Second");
        this.document(this.owner, "Untouched by editor");
        editor.send("PUT", first + "/content", "{\"dataVersion\":5,\"content\":" + HALF_GERMAN + ",\"version\":0}");
        assertThat(editor.send("GET", second, null).status()).isEqualTo(200);

        final JsonNode recent = editor.send("GET", "/api/v1/me/recent-documents", null).tree();

        assertThat(names(recent)).containsExactly("Second", "First");
        final JsonNode firstEntry = recent.get(1);
        assertThat(firstEntry.get("project").get("id").stringValue()).isEqualTo(this.projectId);
        assertThat(firstEntry.get("project").get("name").stringValue()).isEqualTo("Activity " + this.prefix);
        assertThat(firstEntry.get("touchedAt").isString()).isTrue();
        assertThat(firstEntry.get("document").get("progress"))
                .hasToString("[{\"kind\":\"LANGUAGE\",\"id\":\"de\",\"done\":1,\"total\":2,"
                        + "\"breakdown\":{\"MISSING\":1,\"DONE\":1}}]");
        assertThat(firstEntry.get("document").get("updatedBy").get("username").stringValue())
                .isEqualTo(this.prefix + "editor");
        assertThat(recent.get(0).get("document").get("progress").isEmpty()).as("only the source locale").isTrue();

        assertThat(editor.send("GET", first, null).status()).isEqualTo(200);
        assertThat(names(editor.send("GET", "/api/v1/me/recent-documents", null).tree()))
                .as("opening again moves it up").containsExactly("First", "Second");
        assertThat(names(editor.send("GET", "/api/v1/me/recent-documents?limit=1", null).tree()))
                .containsExactly("First");
        assertThat(names(this.owner.send("GET", "/api/v1/me/recent-documents", null).tree()))
                .as("the owner created all three").containsExactly("Untouched by editor", "Second", "First");
    }

    @Test
    @DisplayName("recent documents drop deleted documents and projects the user lost access to")
    void forgetsInaccessibleDocuments() {
        final HttpTestClient editor = this.member("editor", "EDITOR");
        final String kept = this.document(this.owner, "Kept");
        final String deleted = this.document(this.owner, "Deleted");
        editor.send("GET", kept, null);
        editor.send("GET", deleted, null);
        assertThat(this.owner.send("DELETE", deleted + "?version=0", null).status()).isEqualTo(200);

        assertThat(names(editor.send("GET", "/api/v1/me/recent-documents", null).tree())).containsExactly("Kept");

        assertThat(this.owner.send("DELETE", this.project + "/members/" + this.prefix + "editor", null).status())
                .isEqualTo(204);
        assertThat(editor.send("GET", "/api/v1/me/recent-documents", null).tree().isEmpty()).isTrue();
        assertThat(editor.send("GET", "/api/v1/changes", null).tree().isEmpty()).isTrue();
    }

    @Test
    @DisplayName("recent documents check the limit")
    void checksRecentLimit() {
        assertThat(this.owner.send("GET", "/api/v1/me/recent-documents?limit=0", null).detail())
                .isEqualTo("The limit must be between 1 and 50; it is 0");
        assertThat(this.owner.send("GET", "/api/v1/me/recent-documents?limit=51", null).status()).isEqualTo(422);
        assertThat(this.owner.send("GET", "/api/v1/me/recent-documents?limit=50", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("importing an archive records IMPORTED changes but fills no recent documents")
    void recordsImports() {
        final String document = this.document(this.owner, "Table");
        this.owner.send("PUT", document + "/content", "{\"dataVersion\":5,\"content\":" + HALF_GERMAN
                + ",\"version\":0}");
        final byte[] archive = this.owner.download("POST", this.project + "/export", null).body();
        final HttpTestClient importer = this.admin.createUser(this.port, this.prefix + "importer");

        final HttpTestClient.Answer imported = importer.upload("/api/v1/projects/import?name=Copy" + this.prefix,
                "application/zip", archive);

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final String copy = imported.tree().get("id").stringValue();
        assertThat(kinds(importer.send("GET", "/api/v1/changes?projectId=" + copy, null).tree()))
                .containsExactly("IMPORTED by importer: Table");
        assertThat(importer.send("GET", "/api/v1/me/recent-documents", null).tree().isEmpty()).isTrue();
        final JsonNode summary = importer.send("GET", "/api/v1/projects/" + copy + "/documents", null).tree().get(0);
        assertThat(summary.get("progress"))
                .hasToString("[{\"kind\":\"LANGUAGE\",\"id\":\"de\",\"done\":1,\"total\":2,"
                        + "\"breakdown\":{\"MISSING\":1,\"DONE\":1}}]");
        assertThat(summary.get("updatedBy").get("username").stringValue()).isEqualTo(this.prefix + "importer");
    }

    /**
     * Creates a user, adds them to the project with a role, and returns their browser.
     *
     * @param name the name after the test's prefix
     * @param role the role
     * @return a browser logged in as the user
     */
    @NotNull
    private HttpTestClient member(@NotNull final String name, @NotNull final String role) {
        final HttpTestClient browser = this.admin.createUser(this.port, this.prefix + name);
        final HttpTestClient.Answer added = this.owner.send("PUT", this.project + "/members/" + this.prefix + name,
                HttpTestClient.json(Map.of("role", role)));
        assertThat(added.status()).as(added.body()).isEqualTo(200);
        return browser;
    }

    /**
     * Places an earlier save of a document: moves its creation ten minutes back and adds an {@code UPDATED} row.
     *
     * @param document the path of the document
     * @param userId   who saved
     * @param at       when
     * @return the id of the added row
     */
    @NotNull
    private UUID earlierSave(@NotNull final String document, @NotNull final UUID userId, @NotNull final Instant at) {
        final UUID documentId = UUID.fromString(document.substring(document.lastIndexOf('/') + 1));
        this.jdbc.update("update document_change set changed_at = ? where document_id = ?",
                OffsetDateTime.ofInstant(at.minus(Duration.ofMinutes(10)), ZoneOffset.UTC), documentId);
        final UUID id = UUID.randomUUID();
        this.jdbc.update("insert into document_change (id, project_id, document_id, document_name, module_id, "
                + "type_name, user_id, kind, changed_at) values (?, ?, ?, 'x', 'core.translation', 'table', ?, "
                + "'UPDATED', ?)", id, UUID.fromString(this.projectId), documentId, userId,
                OffsetDateTime.ofInstant(at, ZoneOffset.UTC));
        return id;
    }

    /**
     * Returns the {@code UPDATED} rows of a document, oldest first.
     *
     * @param document the path of the document
     * @return the rows with their {@code id} and {@code changed_at}
     */
    @NotNull
    private List<Map<String, Object>> updates(@NotNull final String document) {
        // The time is read as an OffsetDateTime explicitly: H2 hands one out by default, PostgreSQL a Timestamp.
        return this.jdbc.query("select id, changed_at from document_change where document_id = ? and kind = "
                + "'UPDATED' order by changed_at, id", (row, index) -> Map.<String, Object>of(
                "id", row.getObject("id", UUID.class),
                "changed_at", row.getObject("changed_at", OffsetDateTime.class)),
                UUID.fromString(document.substring(document.lastIndexOf('/') + 1)));
    }

    /**
     * Returns the account id of a user.
     *
     * @param username the user name
     * @return the id
     */
    @NotNull
    private UUID userId(@NotNull final String username) {
        return this.jdbc.queryForObject("select id from app_user where username = ?", UUID.class, username);
    }

    /**
     * Creates a translation document in the project under test.
     *
     * @param client the client that creates it
     * @param name   the document name
     * @return the path of the document
     */
    @NotNull
    private String document(@NotNull final HttpTestClient client, @NotNull final String name) {
        final HttpTestClient.Answer created = client.send("POST", this.project + "/documents", HttpTestClient.json(
                Map.of("module", "core.translation", "type", "table", "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Describes changes as {@code KIND by user: name}, with the test prefix removed from the user and
     * {@code (deleted)} appended for deleted documents.
     *
     * @param changes the change list
     * @return the descriptions in list order
     */
    @NotNull
    private List<String> kinds(@NotNull final JsonNode changes) {
        final List<String> kinds = new ArrayList<>();
        for (final JsonNode change : changes) {
            final JsonNode document = change.get("document");
            kinds.add(change.get("kind").stringValue() + " by " + change.get("user").get("username").stringValue()
                    .substring(this.prefix.length()) + ": " + document.get("name").stringValue()
                    + (document.get("deleted").booleanValue() ? " (deleted)" : ""));
        }
        return kinds;
    }

    /**
     * Returns the ids of a change list.
     *
     * @param changes the change list
     * @return the ids in list order
     */
    @NotNull
    private static List<String> ids(@NotNull final JsonNode changes) {
        final List<String> ids = new ArrayList<>();
        for (final JsonNode change : changes) {
            ids.add(change.get("id").stringValue());
        }
        return ids;
    }

    /**
     * Returns the document names of a recent-documents list.
     *
     * @param recent the list
     * @return the names in list order
     */
    @NotNull
    private static List<String> names(@NotNull final JsonNode recent) {
        final List<String> names = new ArrayList<>();
        for (final JsonNode entry : recent) {
            names.add(entry.get("document").get("name").stringValue());
        }
        return names;
    }
}
