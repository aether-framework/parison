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

import static de.splatgames.parison.server.content.folder.web.v1.FolderApiTest.body;
import static de.splatgames.parison.server.content.folder.web.v1.FolderApiTest.id;
import static de.splatgames.parison.server.content.folder.web.v1.FolderApiTest.projectId;
import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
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
 * Checks over real HTTP that access per folder holds on every path that lists, reads, counts, exports or reports
 * documents, and that a hidden folder or document never shows, not even through an error or a count.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:folderaccess;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class FolderAccessApiTest {

    /**
     * A translation table with one entry.
     */
    private static final String TABLE = "{\"dataVersion\":5,\"content\":{\"sourceLocale\":\"en\",\"locales\":[\"en\"],"
            + "\"entries\":[{\"id\":\"019a0000-0000-7000-8000-000000000001\",\"key\":\"a\","
            + "\"texts\":{\"en\":{\"text\":\"%s\"}}}]},\"version\":%d}";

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
     * An editor no rule names.
     */
    private HttpTestClient emil;

    /**
     * An editor the rules name.
     */
    private HttpTestClient lina;

    /**
     * A viewer the rules name.
     */
    private HttpTestClient vera;

    /**
     * A name part unique to the test.
     */
    private String run;

    /**
     * The path of the project.
     */
    private String project;

    /**
     * A folder everyone sees, holding the restricted one.
     */
    private JsonNode area;

    /**
     * The folder only Lina and Vera see.
     */
    private JsonNode secret;

    /**
     * The path of the document in the hidden folder.
     */
    private String plan;

    /**
     * The path of a document everyone sees.
     */
    private String notes;

    @BeforeEach
    void createProject() {
        this.run = UUID.randomUUID().toString().substring(0, 6);
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = this.admin.createUser(this.port, "olga" + this.run);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Secrets")))
                .location();
        this.owner.send("PUT", this.project + "/modules/core.translation", null);
        this.emil = this.member("emil", "EDITOR");
        this.lina = this.member("lina", "EDITOR");
        this.vera = this.member("vera", "VIEWER");
        this.area = this.folder(this.owner, null, "Area");
        this.secret = this.folder(this.owner, id(this.area), "Secret");
        this.plan = this.document(this.owner, id(this.secret), "Plan");
        this.notes = this.document(this.owner, null, "Notes");
        this.restrict(this.secret, List.of("lina" + this.run, "vera" + this.run), null);
    }

    @Test
    @DisplayName("a hidden folder and its documents are missing from the tree and the lists")
    void hidesFromLists() {
        assertThat(this.folderNames(this.emil)).containsExactly("Area");
        assertThat(this.documentNames(this.emil)).containsExactly("Notes");
        assertThat(this.folderNames(this.lina)).containsExactlyInAnyOrder("Area", "Secret");
        assertThat(this.documentNames(this.vera)).containsExactlyInAnyOrder("Notes", "Plan");
        assertThat(this.documentNames(this.owner)).containsExactlyInAnyOrder("Notes", "Plan");
        assertThat(this.documentNames(this.admin)).as("server administrators are exempt")
                .containsExactlyInAnyOrder("Notes", "Plan");
        final JsonNode contents = this.emil.send("GET", this.project + "/folders/" + id(this.area) + "/contents", null)
                .tree();
        assertThat(contents.get("documents").intValue()).as("counts leave out what is hidden").isZero();
        assertThat(contents.get("folders").intValue()).isZero();
    }

    @Test
    @DisplayName("every request for a hidden document or folder answers 404, as for one that does not exist")
    void answersNotFound() {
        final String missing = this.project + "/documents/" + UUID.randomUUID();
        final String hidden = this.project + "/folders/" + id(this.secret);
        assertThat(this.emil.send("GET", this.plan, null).detail()).isEqualTo(this.emil.send("GET", missing, null)
                .detail().replace(missing.substring(missing.lastIndexOf('/') + 1),
                        this.plan.substring(this.plan.lastIndexOf('/') + 1)));
        assertThat(this.emil.send("GET", this.plan, null).status()).isEqualTo(404);
        assertThat(this.emil.send("PUT", this.plan + "/content", TABLE.formatted("x", 0)).status()).isEqualTo(404);
        assertThat(this.emil.send("PATCH", this.plan, HttpTestClient.json(body("name", "Mine", "version", 0)))
                .status()).isEqualTo(404);
        assertThat(this.emil.send("DELETE", this.plan, null).status()).isEqualTo(404);
        assertThat(this.emil.send("GET", this.plan + "/history", null).status()).isEqualTo(404);
        assertThat(this.emil.send("GET", this.plan + "/history/latest", null).status()).isEqualTo(404);
        assertThat(this.emil.send("POST", this.plan + "/migrations", "{\"dataVersion\":2,\"content\":{}}")
                .status()).isEqualTo(404);
        assertThat(this.emil.send("GET", hidden + "/contents", null).status()).isEqualTo(404);
        assertThat(this.emil.send("GET", hidden + "/access", null).status()).isEqualTo(404);
        assertThat(this.emil.send("PATCH", hidden, HttpTestClient.json(body("name", "Mine", "version", 1)))
                .status()).isEqualTo(404);
        assertThat(this.emil.send("DELETE", hidden + "?version=1", null).status()).isEqualTo(404);
        assertThat(this.emil.send("POST", this.project + "/folders", HttpTestClient.json(body("parent",
                id(this.secret), "name", "Inside"))).status()).isEqualTo(404);
        assertThat(this.emil.send("POST", this.project + "/documents", HttpTestClient.json(body("module",
                "core.translation", "type", "table", "name", "Inside", "folder", id(this.secret)))).status())
                .isEqualTo(404);
        assertThat(this.emil.send("PATCH", this.notes, HttpTestClient.json(body("folder", id(this.secret),
                "version", 0))).status()).as("no move into it either").isEqualTo(404);
    }

    @Test
    @DisplayName("a name taken only by something hidden is free, so a clash reveals nothing")
    void clashesOnlyWithWhatIsSeen() {
        assertThat(this.emil.send("POST", this.project + "/folders", HttpTestClient.json(body("parent",
                id(this.area), "name", "secret"))).status()).isEqualTo(201);
        assertThat(this.lina.send("POST", this.project + "/folders", HttpTestClient.json(body("parent",
                id(this.area), "name", "Notes"))).status()).isEqualTo(201);
        assertThat(this.lina.send("POST", this.project + "/folders", HttpTestClient.json(body("parent",
                id(this.area), "name", "SECRET"))).status()).as("Lina sees both").isEqualTo(409);
    }

    @Test
    @DisplayName("the activity, the changes since a visit, recent documents and daily counts leave the hidden out")
    void hidesFromActivity() {
        this.emil.send("POST", this.project + "/visit", null);
        this.lina.send("GET", this.plan, null);
        assertThat(this.owner.send("PUT", this.plan + "/content", TABLE.formatted("secret", 0)).status())
                .isEqualTo(200);
        assertThat(this.owner.send("PUT", this.notes + "/content", TABLE.formatted("open", 0)).status())
                .isEqualTo(200);
        final String planId = this.plan.substring(this.plan.lastIndexOf('/') + 1);

        final String emilChanges = this.emil.send("GET", "/api/v1/changes?limit=200", null).body();
        assertThat(emilChanges).doesNotContain(planId).doesNotContain(id(this.secret)).doesNotContain("\"Secret\"")
                .doesNotContain("Plan").contains("Notes");
        assertThat(this.lina.send("GET", "/api/v1/changes?limit=200", null).body()).contains(planId);
        final String since = this.emil.send("GET", this.project + "/changes?since=2000-01-01T00:00:00Z", null).body();
        assertThat(since).doesNotContain(planId).contains(this.notes.substring(this.notes.lastIndexOf('/') + 1));
        assertThat(this.lina.send("GET", "/api/v1/me/recent-documents", null).body()).contains(planId);
        assertThat(this.daily(this.emil)).isLessThan(this.daily(this.lina));

        this.restrict(this.secret, List.of("vera" + this.run), null);
        assertThat(this.lina.send("GET", "/api/v1/me/recent-documents", null).body())
                .as("taking access away hides it at once").doesNotContain(planId);
        assertThat(this.lina.send("GET", "/api/v1/changes?limit=200", null).body()).doesNotContain(planId);
    }

    @Test
    @DisplayName("the tree's changes since a visit name only what the person sees, and never their own")
    void treeChangesSinceRespectAccess() {
        final JsonNode inside = this.folder(this.owner, id(this.secret), "Inner");
        final JsonNode open = this.folder(this.owner, id(this.area), "Open");
        final String notesId = this.notes.substring(this.notes.lastIndexOf('/') + 1);
        assertThat(this.owner.send("PATCH", this.notes, HttpTestClient.json(body("folder", id(this.secret),
                "version", 0))).status()).isEqualTo(200);
        assertThat(this.owner.send("PATCH", this.notes, HttpTestClient.json(body("folder", id(open),
                "version", 1))).status()).isEqualTo(200);
        final String path = this.project + "/changes?since=2000-01-01T00:00:00Z";

        final JsonNode emil = this.emil.send("GET", path, null).tree().get("tree");
        assertThat(emil.toString()).doesNotContain(id(inside)).doesNotContain("Inner").doesNotContain("\"Secret\"")
                .doesNotContain(id(this.secret)).contains("Open");
        final List<String> moves = new ArrayList<>();
        for (final JsonNode change : emil) {
            if ("MOVED".equals(change.get("kind").stringValue())) {
                moves.add(change.get("document").get("id").stringValue() + " " + change.get("from").get("hidden")
                        .booleanValue() + " " + change.get("to").get("location").stringValue());
            }
        }
        assertThat(moves).as("a move from a hidden folder names only where it ended").contains(notesId
                + " true Area › Open");
        assertThat(this.lina.send("GET", path, null).tree().get("tree").toString()).contains("Inner");
        assertThat(this.owner.send("GET", path, null).tree().get("tree")).as("one's own changes are no news")
                .isEmpty();
    }

    @Test
    @DisplayName("an export holds only the documents the person sees")
    void hidesFromExports() throws IOException {
        final String planId = this.plan.substring(this.plan.lastIndexOf('/') + 1);
        assertThat(this.entries(this.emil)).noneMatch(entry -> entry.contains(planId));
        assertThat(this.entries(this.lina)).anyMatch(entry -> entry.contains(planId));
    }

    @Test
    @DisplayName("change rules narrow the role: named editors change, others and viewers only read")
    void restrictsChanges() {
        final JsonNode locked = this.folder(this.owner, null, "Locked");
        final String inside = this.document(this.owner, id(locked), "Fixed");
        this.restrict(locked, null, List.of("lina" + this.run, "vera" + this.run));

        assertThat(this.emil.send("GET", inside, null).status()).isEqualTo(200);
        final HttpTestClient.Answer refused = this.emil.send("PUT", inside + "/content", TABLE.formatted("x", 0));
        assertThat(refused.status()).isEqualTo(403);
        assertThat(refused.detail()).isEqualTo("Only some people may change what is in this folder; ask a project "
                + "administrator");
        assertThat(this.vera.send("PUT", inside + "/content", TABLE.formatted("x", 0)).status())
                .as("a rule never widens the role").isEqualTo(403);
        assertThat(this.lina.send("PUT", inside + "/content", TABLE.formatted("x", 0)).status()).isEqualTo(200);
        assertThat(this.emil.send("POST", this.project + "/documents", HttpTestClient.json(body("module",
                "core.translation", "type", "table", "name", "More", "folder", id(locked)))).status())
                .isEqualTo(403);
        final JsonNode tree = this.emil.send("GET", this.project + "/folders", null).tree();
        assertThat(tree.get("folders").values().stream().filter(folder -> id(folder).equals(id(locked)))
                .findFirst().orElseThrow().get("canChange").booleanValue()).isFalse();
    }

    @Test
    @DisplayName("the project's languages list only the documents the person sees")
    void languagesLeaveTheHiddenOut() {
        final HttpTestClient.Answer emils = this.emil.send("GET", this.project + "/languages", null);
        assertThat(emils.status()).isEqualTo(200);
        assertThat(emils.body()).contains("Notes").doesNotContain("Plan");
        assertThat(this.lina.send("GET", this.project + "/languages", null).body()).contains("Notes", "Plan");
    }

    @Test
    @DisplayName("a refusal beyond the path limits counts what is hidden but lists only what the person sees")
    void limitRefusalNamesNothingHidden() {
        this.document(this.owner, id(this.secret), "H".repeat(95));
        final long version = this.owner.send("GET", this.project + "/folders", null).tree().get("folders")
                .valueStream().filter(folder -> id(folder).equals(id(this.area))).findFirst().orElseThrow()
                .get("version").longValue();
        final String path = this.project + "/folders/" + id(this.area);
        final String rename = HttpTestClient.json(body("name", "A".repeat(100), "version", version));

        final HttpTestClient.Answer emils = this.emil.send("PATCH", path, rename);
        assertThat(emils.status()).as(emils.body()).isEqualTo(422);
        assertThat(emils.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:path-limit");
        assertThat(emils.tree().get("places")).isEmpty();
        assertThat(emils.tree().get("more").intValue()).isZero();
        assertThat(emils.body()).doesNotContain("Secret").doesNotContain("HHHH");

        final HttpTestClient.Answer linas = this.lina.send("PATCH", path, rename);
        assertThat(linas.status()).isEqualTo(422);
        assertThat(linas.tree().get("places").get(0).get("path").stringValue()).contains("/Secret/HHHH");
    }

    @Test
    @DisplayName("undoing a deletion numbers the name only past what the person sees")
    void undoIgnoresAHiddenTwin() {
        final JsonNode twin = this.folder(this.emil, id(this.area), "secret");
        final HttpTestClient.Answer deleted = this.emil.send("DELETE", this.project + "/folders/" + id(twin)
                + "?version=" + twin.get("version").longValue(), null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);

        final HttpTestClient.Answer undone = this.emil.send("POST", this.project + "/folders/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(undone.tree().get("renamed").booleanValue()).isFalse();
        assertThat(this.folderNames(this.emil)).containsExactlyInAnyOrder("Area", "secret");
    }

    @Test
    @DisplayName("an undo never brings a folder back at the top out of a restricted folder that is gone")
    void undoNeverWidensWhenTheParentIsGone() {
        final JsonNode inner = this.folder(this.lina, id(this.secret), "Inner");
        this.document(this.lina, id(inner), "Inner plan");
        final HttpTestClient.Answer deleted = this.lina.send("DELETE", this.project + "/folders/" + id(inner)
                + "?mode=EVERYTHING&version=" + inner.get("version").longValue(), null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final long secretVersion = this.lina.send("GET", this.project + "/folders", null).tree().get("folders")
                .valueStream().filter(folder -> id(folder).equals(id(this.secret))).findFirst().orElseThrow()
                .get("version").longValue();
        assertThat(this.lina.send("DELETE", this.project + "/folders/" + id(this.secret)
                + "?mode=EVERYTHING&version=" + secretVersion, null).status()).isEqualTo(200);

        final String undo = this.project + "/folders/deletions/" + deleted.tree().get("deletion").stringValue()
                + "/undo";
        final HttpTestClient.Answer refused = this.lina.send("POST", undo, null);
        assertThat(refused.status()).as(refused.body()).isEqualTo(403);
        assertThat(this.documentNames(this.emil)).doesNotContain("Inner plan");
        assertThat(this.owner.send("POST", undo, null).status()).as("owners are exempt").isEqualTo(200);
    }

    @Test
    @DisplayName("an undo brings a folder back at the top when the folder it was in is gone and was open to all")
    void undoAtTheTopWhenNothingWasRestricted() {
        final JsonNode open = this.folder(this.emil, id(this.area), "Open");
        final JsonNode child = this.folder(this.emil, id(open), "Child");
        final HttpTestClient.Answer deleted = this.emil.send("DELETE", this.project + "/folders/" + id(child)
                + "?version=" + child.get("version").longValue(), null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final long openVersion = this.emil.send("GET", this.project + "/folders", null).tree().get("folders")
                .valueStream().filter(folder -> id(folder).equals(id(open))).findFirst().orElseThrow()
                .get("version").longValue();
        assertThat(this.emil.send("DELETE", this.project + "/folders/" + id(open) + "?version=" + openVersion, null)
                .status()).isEqualTo(200);

        final HttpTestClient.Answer undone = this.emil.send("POST", this.project + "/folders/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(undone.tree().get("folder").get("parent").isNull()).as(undone.body()).isTrue();
    }

    @Test
    @DisplayName("moving something out of a hidden folder or deleting around it needs an owner or administrator")
    void guardsWidening() {
        final JsonNode version = this.lina.send("GET", this.plan, null).tree().get("summary").get("version");
        final HttpTestClient.Answer out = this.lina.send("PATCH", this.plan, HttpTestClient.json(body("folder", null,
                "version", version.longValue())));
        assertThat(out.status()).isEqualTo(403);
        assertThat(this.emil.send("DELETE", this.project + "/folders/" + id(this.area) + "?version=0", null)
                .detail()).isEqualTo("You may not delete this folder; ask a project administrator");
        assertThat(this.owner.send("PATCH", this.plan, HttpTestClient.json(body("folder", null,
                "version", version.longValue()))).status()).isEqualTo(200);
        assertThat(this.documentNames(this.emil)).contains("Plan");
    }

    @Test
    @DisplayName("undoing a deletion that kept the contents names only what the person sees of what changed since, "
            + "and counts the rest without a name")
    void undoNamesOnlyWhatIsSeen() {
        final String gone = this.document(this.owner, id(this.area), "Gone");
        final String kept = this.document(this.owner, id(this.area), "Kept");
        final HttpTestClient.Answer deleted = this.lina.send("DELETE", this.project + "/folders/" + id(this.area)
                + "?version=" + this.version(id(this.area)), null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        // Since the deletion the owner hides the folder from Lina and renames it, renames a document she sees and
        // trashes another.
        this.restrict(this.secret, List.of("vera" + this.run), null);
        assertThat(this.owner.send("PATCH", this.project + "/folders/" + id(this.secret), HttpTestClient.json(body(
                "name", "Secret Plans", "version", this.version(id(this.secret))))).status()).isEqualTo(200);
        assertThat(this.owner.send("PATCH", kept, HttpTestClient.json(body("name", "Harbor", "version",
                this.owner.send("GET", kept, null).tree().get("summary").get("version").longValue()))).status())
                .isEqualTo(200);
        assertThat(this.owner.send("DELETE", gone + "?version=" + this.owner.send("GET", gone, null).tree()
                .get("summary").get("version").longValue(), null).status()).isEqualTo(200);

        final HttpTestClient.Answer undone = this.lina.send("POST", this.project + "/folders/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(undone.body()).as("the hidden folder is not named").doesNotContain(id(this.secret))
                .doesNotContain("Secret Plans");
        assertThat(undone.tree().get("kept").size()).as(undone.body()).isEqualTo(1);
        assertThat(undone.tree().get("kept").get(0).get("name").stringValue()).isEqualTo("Harbor");
        assertThat(undone.tree().get("notListed").intValue()).as("the hidden folder and the trashed document")
                .isEqualTo(2);
        assertThat(this.folderNames(this.lina)).containsExactly("Area");
        assertThat(this.folderNames(this.vera)).containsExactlyInAnyOrder("Area", "Secret Plans");
    }

    @Test
    @DisplayName("access is managed by owners and administrators and every change is in the security log")
    void logsAccessChanges() {
        final HttpTestClient.Answer read = this.owner.send("GET", this.project + "/folders/" + id(this.secret)
                + "/access", null);
        assertThat(read.status()).isEqualTo(200);
        assertThat(read.tree().get("view").get("restricted").booleanValue()).isTrue();
        assertThat(read.tree().get("view").get("people").size()).isEqualTo(2);
        assertThat(this.lina.send("GET", this.project + "/folders/" + id(this.secret) + "/access", null).status())
                .isEqualTo(403);
        assertThat(this.lina.send("PUT", this.project + "/folders/" + id(this.secret) + "/access",
                HttpTestClient.json(body("version", 1))).status()).isEqualTo(403);
        assertThat(this.owner.send("PUT", this.project + "/folders/" + id(this.secret) + "/access",
                HttpTestClient.json(body("view", Map.of("restricted", true, "people", List.of("ghost")),
                        "version", 1))).status()).isEqualTo(422);

        final JsonNode events = this.admin.send("GET", "/api/v1/security-events?limit=200", null).tree()
                .get("events");
        final List<String> folders = new ArrayList<>();
        events.values().forEach(event -> {
            if (event.get("kind").stringValue().equals("FOLDER_ACCESS_CHANGED")) {
                folders.add(event.get("details").get("folder").stringValue());
            }
        });
        assertThat(folders).contains("Area/Secret");
    }

    @Test
    @DisplayName("a team rule admits the team's members")
    void admitsTeams() {
        final String slug = "guild-" + this.run;
        final String ownerName = "otto" + this.run;
        final HttpTestClient otto = this.admin.createUser(this.port, ownerName);
        assertThat(this.admin.send("POST", "/api/v1/organizations", HttpTestClient.json(Map.of("name",
                "Guild " + this.run, "slug", slug, "owner", ownerName))).status()).isEqualTo(201);
        final String organization = "/api/v1/organizations/" + slug;
        final String team = otto.send("POST", organization + "/teams", HttpTestClient.json(Map.of("name",
                "Translators"))).tree().get("id").stringValue();
        final String project = otto.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Guild game", "organization", slug))).location();
        otto.send("PUT", project + "/modules/core.translation", null);
        final String memberName = "tomo" + this.run;
        final HttpTestClient tomo = this.admin.createUser(this.port, memberName);
        final HttpTestClient sven = this.admin.createUser(this.port, "sven" + this.run);
        otto.send("PUT", organization + "/members/" + memberName, HttpTestClient.json(Map.of("role", "MEMBER")));
        otto.send("PUT", organization + "/teams/" + team + "/members/" + memberName, null);
        assertThat(otto.send("PUT", project + "/teams/" + team, HttpTestClient.json(Map.of("role", "EDITOR")))
                .status()).isEqualTo(200);
        otto.send("PUT", project + "/members/sven" + this.run, HttpTestClient.json(Map.of("role", "EDITOR")));
        final JsonNode folder = otto.send("POST", project + "/folders", HttpTestClient.json(body("name", "Text")))
                .tree();
        final HttpTestClient.Answer set = otto.send("PUT", project + "/folders/" + id(folder) + "/access",
                HttpTestClient.json(body("view", Map.of("restricted", true, "teams", List.of(team)), "version", 0)));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
        assertThat(set.tree().get("view").get("teams").get(0).get("name").stringValue()).isEqualTo("Translators");

        assertThat(tomo.send("GET", project + "/folders", null).tree().get("folders").size()).isEqualTo(1);
        assertThat(sven.send("GET", project + "/folders", null).tree().get("folders").size()).isZero();
        assertThat(otto.send("PUT", project + "/folders/" + id(folder) + "/access", HttpTestClient.json(body("view",
                Map.of("restricted", true, "teams", List.of(UUID.randomUUID().toString())), "version", 1))).status())
                .as("a team without a role in the project").isEqualTo(422);
    }

    /**
     * Restricts a folder to people, as the owner.
     *
     * @param folder the folder as created
     * @param view   who sees it, or {@code null} for everyone
     * @param change who changes it, or {@code null} for the role
     */
    private void restrict(@NotNull final JsonNode folder,
                          @Nullable final List<String> view,
                          @Nullable final List<String> change) {
        final String path = this.project + "/folders/" + id(folder) + "/access";
        final long version = this.owner.send("GET", path, null).tree().get("folder").get("version").longValue();
        final HttpTestClient.Answer set = this.owner.send("PUT", path, HttpTestClient.json(body(
                "view", view == null ? null : Map.of("restricted", true, "people", view),
                "change", change == null ? null : Map.of("restricted", true, "people", change),
                "version", version)));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    /**
     * Creates a user and adds them to the project.
     *
     * @param name the name, made unique to the test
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
     * Creates a folder.
     *
     * @param who    the browser
     * @param parent the parent, or {@code null}
     * @param name   the name
     * @return the folder
     */
    @NotNull
    private JsonNode folder(@NotNull final HttpTestClient who,
                            @Nullable final String parent,
                            @NotNull final String name) {
        final HttpTestClient.Answer created = who.send("POST", this.project + "/folders",
                HttpTestClient.json(body("parent", parent, "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree();
    }

    /**
     * Creates a translation table.
     *
     * @param who    the browser
     * @param folder the folder, or {@code null}
     * @param name   the name
     * @return the document's path
     */
    @NotNull
    private String document(@NotNull final HttpTestClient who,
                            @Nullable final String folder,
                            @NotNull final String name) {
        final HttpTestClient.Answer created = who.send("POST", this.project + "/documents", HttpTestClient.json(body(
                "module", "core.translation", "type", "table", "name", name, "folder", folder)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Lists the folder names a person sees.
     *
     * @param who the browser
     * @return the names
     */
    @NotNull
    private List<String> folderNames(@NotNull final HttpTestClient who) {
        final List<String> names = new ArrayList<>();
        who.send("GET", this.project + "/folders", null).tree().get("folders").values()
                .forEach(folder -> names.add(folder.get("name").stringValue()));
        return names;
    }

    /**
     * Lists the document names a person sees.
     *
     * @param who the browser
     * @return the names
     */
    @NotNull
    private List<String> documentNames(@NotNull final HttpTestClient who) {
        final List<String> names = new ArrayList<>();
        who.send("GET", this.project + "/documents", null).tree().values()
                .forEach(document -> names.add(document.get("name").stringValue()));
        return names;
    }

    /**
     * Reads the version of a folder, as the owner sees it.
     *
     * @param folder the folder id
     * @return its version
     */
    private long version(@NotNull final String folder) {
        return this.owner.send("GET", this.project + "/folders", null).tree().get("folders").valueStream()
                .filter(node -> id(node).equals(folder)).findFirst().orElseThrow().get("version").longValue();
    }

    /**
     * Sums the changes of the project a person sees counted per day.
     *
     * @param who the browser
     * @return the sum
     */
    private long daily(@NotNull final HttpTestClient who) {
        long sum = 0;
        for (final JsonNode series : who.send("GET", "/api/v1/activity/daily?days=2&projectId="
                + projectId(this.project), null).tree().get("series").values()) {
            for (final JsonNode count : series.get("counts").values()) {
                sum += count.longValue();
            }
        }
        return sum;
    }

    /**
     * Lists the entries of the archive a person exports.
     *
     * @param who the browser
     * @return the entry names
     * @throws IOException if the archive cannot be read
     */
    @NotNull
    private List<String> entries(@NotNull final HttpTestClient who) throws IOException {
        final HttpTestClient.Download download = who.download("POST", this.project + "/export", null);
        assertThat(download.status()).isEqualTo(200);
        final List<String> names = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(download.body()),
                StandardCharsets.UTF_8)) {
            ZipEntry entry = zip.getNextEntry();
            while (entry != null) {
                names.add(entry.getName() + "\n" + new String(zip.readAllBytes(), StandardCharsets.UTF_8));
                entry = zip.getNextEntry();
            }
        }
        return names;
    }
}
