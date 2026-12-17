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

package de.splatgames.parison.server.workspace.project.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Walks through projects, modules and documents over real HTTP with the Translation module installed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ProjectApiTest {

    /**
     * The table a new translation document starts with.
     */
    private static final String EMPTY_TABLE = "{\"sourceLocale\":\"en\",\"locales\":[\"en\"],\"entries\":[]}";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Sends the requests.
     */
    private HttpTestClient http;

    @BeforeEach
    void connect() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
    }

    @Test
    @DisplayName("creates a project, enables Translation, edits a table and cleans up")
    void walksThroughProjectLifecycle() {
        final HttpTestClient.Answer created = this.post("/api/v1/projects", Map.of("name", "Starely"));
        assertThat(created.status()).isEqualTo(201);
        final JsonNode project = created.tree();
        final String projectPath = "/api/v1/projects/" + project.get("id").stringValue();
        assertThat(created.location()).isEqualTo(projectPath);
        assertThat(project.get("name").stringValue()).isEqualTo("Starely");
        assertThat(project.get("role").stringValue()).isEqualTo("OWNER");
        assertThat(project.get("modules").size()).isZero();
        assertThat(this.http.send("GET", projectPath, null).tree().get("createdAt"))
                .as("the creation answer shows the stored time").isEqualTo(project.get("createdAt"));

        final HttpTestClient.Answer enabled = this.http.send("PUT", projectPath + "/modules/core.translation", null);
        assertThat(enabled.status()).isEqualTo(200);
        assertThat(enabled.tree().get("module").stringValue()).isEqualTo("core.translation");
        assertThat(this.http.send("PUT", projectPath + "/modules/core.translation", null).status()).isEqualTo(200);

        final HttpTestClient.Answer document = this.post(projectPath + "/documents",
                Map.of("module", "core.translation", "type", "table", "name", "Main table"));
        assertThat(document.status()).isEqualTo(201);
        final JsonNode summary = document.tree().get("summary");
        final String documentPath = projectPath + "/documents/" + summary.get("id").stringValue();
        assertThat(document.location()).isEqualTo(documentPath);
        assertThat(summary.get("dataVersion").intValue()).isEqualTo(5);
        assertThat(document.tree().get("content").toString()).isEqualTo(EMPTY_TABLE);

        final String content = "{\"sourceLocale\":\"en\",\"locales\":[\"en\",\"de\"],\"entries\":[{\"id\":"
                + "\"019a0000-0000-7000-8000-000000000001\",\"key\":\"menu.start\",\"texts\":{\"en\":{\"text\":"
                + "\"Start\"},\"de\":{\"text\":\"\"}},\"note\":\"Button\"}],\"extra\":true}";
        final HttpTestClient.Answer replaced = this.http.send("PUT", documentPath + "/content",
                "{\"dataVersion\":5,\"content\":" + content + ",\"version\":0}");
        assertThat(replaced.status()).isEqualTo(200);
        assertThat(replaced.tree().get("content").toString()).isEqualTo("{\"sourceLocale\":\"en\",\"locales\":"
                + "[\"en\",\"de\"],\"entries\":[{\"id\":\"019a0000-0000-7000-8000-000000000001\",\"key\":"
                + "\"menu.start\",\"texts\":{\"en\":{\"text\":\"Start\"}},\"note\":\"Button\"}],\"extra\":true}");
        assertThat(replaced.tree().get("summary").get("version").longValue()).isEqualTo(1);

        assertThat(this.http.send("GET", documentPath, null).tree().get("content").toString())
                .isEqualTo(replaced.tree().get("content").toString());
        assertThat(this.http.send("GET", projectPath + "/documents", null).tree().get(0).get("name").stringValue())
                .isEqualTo("Main table");

        final HttpTestClient.Answer disableWithDocuments = this.http.send("DELETE",
                projectPath + "/modules/core.translation", null);
        assertThat(disableWithDocuments.status()).as("turning a module off keeps its documents").isEqualTo(204);
        assertThat(this.http.send("GET", projectPath, null).tree().get("modules").size()).isZero();
        assertThat(this.http.send("GET", projectPath + "/documents", null).tree().get(0).get("name").stringValue())
                .as("the document stays in the project").isEqualTo("Main table");
        final HttpTestClient.Answer readWhileOff = this.http.send("GET", documentPath, null);
        assertThat(readWhileOff.status()).isEqualTo(200);
        assertThat(readWhileOff.tree().get("content").toString()).isEqualTo(replaced.tree().get("content").toString());
        final HttpTestClient.Answer writeWhileOff = this.http.send("PUT", documentPath + "/content",
                "{\"dataVersion\":5,\"content\":" + EMPTY_TABLE + ",\"version\":1}");
        assertThat(writeWhileOff.status()).as("the document is read only while its module is off").isEqualTo(409);
        assertThat(writeWhileOff.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:module-missing");
        assertThat(writeWhileOff.detail()).isEqualTo("The module core.translation is turned off in this project; turn "
                + "it on to change the document");

        assertThat(this.http.send("PUT", projectPath + "/modules/core.translation", null).status()).isEqualTo(200);
        final HttpTestClient.Answer writeWhenOn = this.http.send("PUT", documentPath + "/content",
                "{\"dataVersion\":5,\"content\":" + EMPTY_TABLE + ",\"version\":1}");
        assertThat(writeWhenOn.status()).as("turned on again, the document can be changed").isEqualTo(200);

        assertThat(this.http.send("DELETE", documentPath, null).status()).as("a deletion names the version read")
                .isEqualTo(428);
        assertThat(this.http.send("DELETE", documentPath + "?version=1", null).status()).isEqualTo(409);
        assertThat(this.http.send("DELETE", documentPath + "?version=2", null).status()).isEqualTo(200);
        assertThat(this.http.send("DELETE", projectPath + "/modules/core.translation", null).status()).isEqualTo(204);
        assertThat(this.http.send("DELETE", projectPath, null).status()).isEqualTo(204);
        final HttpTestClient.Answer gone = this.http.send("GET", projectPath, null);
        assertThat(gone.status()).isEqualTo(404);
        assertThat(gone.contentType()).isEqualTo("application/problem+json");
        assertThat(gone.detail()).isEqualTo("Project " + project.get("id").stringValue() + " does not exist");
    }

    @Test
    @DisplayName("lets the module reject invalid content with its own message")
    void moduleRejectsInvalidContent() {
        final String documentPath = this.translationDocument();

        final HttpTestClient.Answer rejected = this.http.send("PUT", documentPath + "/content",
                "{\"dataVersion\":5,\"content\":{\"sourceLocale\":\"fr\",\"locales\":[\"en\"],\"entries\":[]},"
                        + "\"version\":0}");

        assertThat(rejected.status()).isEqualTo(422);
        assertThat(rejected.detail()).isEqualTo("The content is not a valid core.translation:table: TranslationTable "
                + "rejected the decoded values: The source locale fr is not one of the locales [en]");
    }

    @Test
    @DisplayName("refuses changes based on an outdated version")
    void refusesOutdatedChanges() {
        final String documentPath = this.translationDocument();
        assertThat(this.http.send("PUT", documentPath + "/content", "{\"dataVersion\":5,\"content\":" + EMPTY_TABLE
                + ",\"version\":0}").status()).isEqualTo(200);

        final HttpTestClient.Answer outdated = this.http.send("PUT", documentPath + "/content",
                "{\"dataVersion\":5,\"content\":" + EMPTY_TABLE + ",\"version\":0}");

        assertThat(outdated.status()).isEqualTo(409);
        assertThat(outdated.detail()).isEqualTo("The document was changed in the meantime (version 1, expected 0); "
                + "reload it and try again");
    }

    @Test
    @DisplayName("renames a project only from its current version")
    void renamesProjects() {
        final String projectPath = this.created("/api/v1/projects", Map.of("name", "Old"));

        assertThat(this.patch(projectPath, Map.of("name", "New", "version", 3)).detail())
                .isEqualTo("The project was changed in the meantime (version 0, expected 3); reload it and try again");
        final HttpTestClient.Answer renamed = this.patch(projectPath, Map.of("name", "New", "version", 0));
        assertThat(renamed.status()).isEqualTo(200);
        assertThat(renamed.tree().get("name").stringValue()).isEqualTo("New");
        assertThat(renamed.tree().get("version").longValue()).isEqualTo(1);
    }

    @Test
    @DisplayName("creates projects with and without a description")
    void createsProjectsWithDescription() {
        final HttpTestClient.Answer described = this.post("/api/v1/projects", Map.of("name", "Starely",
                "description", "Dialogue and item data of the Glazz2D game"));
        assertThat(described.status()).as(described.body()).isEqualTo(201);
        assertThat(described.body()).contains("\"name\":\"Starely\",\"description\":\"Dialogue and item data of "
                + "the Glazz2D game\",");
        assertThat(this.http.send("GET", described.location(), null).tree().get("description").stringValue())
                .isEqualTo("Dialogue and item data of the Glazz2D game");

        final JsonNode plain = this.post("/api/v1/projects", Map.of("name", "Plain")).tree();
        assertThat(plain.has("description")).isTrue();
        assertThat(plain.get("description").isNull()).isTrue();
        assertThat(this.post("/api/v1/projects", Map.of("name", "Empty", "description", "")).tree()
                .get("description").isNull()).as("an empty description is none").isTrue();
        assertThat(this.post("/api/v1/projects", Map.of("name", "Longest", "description", "d".repeat(200))).tree()
                .get("description").stringValue()).hasSize(200);
    }

    @Test
    @DisplayName("refuses descriptions that are too long, blank, padded or have control characters")
    void refusesInvalidDescriptions() {
        assertThat(this.post("/api/v1/projects", Map.of("name", "P", "description", "d".repeat(201))).detail())
                .isEqualTo("The project description has 201 characters; the maximum is 200");
        assertThat(this.post("/api/v1/projects", Map.of("name", "P", "description", "   ")).detail())
                .isEqualTo("The project description is blank; send an empty text for no description");
        assertThat(this.post("/api/v1/projects", Map.of("name", "P", "description", " padded")).detail())
                .isEqualTo("The project description starts or ends with white space");
        final HttpTestClient.Answer lineBreak = this.post("/api/v1/projects", Map.of("name", "P",
                "description", "two\nlines"));
        assertThat(lineBreak.status()).isEqualTo(422);
        assertThat(lineBreak.detail())
                .isEqualTo("The project description contains a control character such as a line break");
    }

    @Test
    @DisplayName("changes the description and the name independently, and clears the description with an empty text")
    void changesDescriptions() {
        final String projectPath = this.created("/api/v1/projects", Map.of("name", "Old", "description", "First"));

        final HttpTestClient.Answer described = this.patch(projectPath, Map.of("description", "Second",
                "version", 0));
        assertThat(described.status()).as(described.body()).isEqualTo(200);
        assertThat(described.tree().get("name").stringValue()).isEqualTo("Old");
        assertThat(described.tree().get("description").stringValue()).isEqualTo("Second");
        assertThat(described.tree().get("version").longValue()).isEqualTo(1);

        final JsonNode renamed = this.patch(projectPath, Map.of("name", "New", "version", 1)).tree();
        assertThat(renamed.get("name").stringValue()).isEqualTo("New");
        assertThat(renamed.get("description").stringValue()).as("kept").isEqualTo("Second");

        final JsonNode cleared = this.patch(projectPath, Map.of("description", "", "version", 2)).tree();
        assertThat(cleared.get("description").isNull()).isTrue();
        assertThat(cleared.get("name").stringValue()).isEqualTo("New");
        assertThat(this.http.send("GET", projectPath, null).tree().get("description").isNull()).isTrue();

        final JsonNode both = this.patch(projectPath, Map.of("name", "Both", "description", "Third",
                "version", 3)).tree();
        assertThat(both.get("name").stringValue()).isEqualTo("Both");
        assertThat(both.get("description").stringValue()).isEqualTo("Third");
    }

    @Test
    @DisplayName("refuses a change without name and description, with an outdated version or a bad description")
    void refusesInvalidChanges() {
        final String projectPath = this.created("/api/v1/projects", Map.of("name", "P"));

        final HttpTestClient.Answer nothing = this.patch(projectPath, Map.of("version", 0));
        assertThat(nothing.status()).isEqualTo(422);
        assertThat(nothing.detail()).isEqualTo("There is nothing to change; send a name, a description or both");
        assertThat(this.patch(projectPath, Map.of("description", "D")).detail()).isEqualTo("The version is missing; "
                + "send the version you read, so a concurrent change is not overwritten");
        assertThat(this.patch(projectPath, Map.of("description", "d".repeat(201), "version", 0)).detail())
                .isEqualTo("The project description has 201 characters; the maximum is 200");
        final HttpTestClient.Answer outdated = this.patch(projectPath, Map.of("description", "D", "version", 4));
        assertThat(outdated.status()).isEqualTo(409);
        assertThat(this.http.send("GET", projectPath, null).tree().get("version").longValue()).isZero();
    }

    @Test
    @DisplayName("reports invalid names, unknown modules and documents of modules the project does not use")
    void reportsInvalidRequests() {
        assertThat(this.post("/api/v1/projects", Map.of("name", " padded")).detail())
                .isEqualTo("The project name starts or ends with white space");
        assertThat(this.post("/api/v1/projects", Map.of()).detail()).isEqualTo("The project name is missing");
        final String projectPath = this.created("/api/v1/projects", Map.of("name", "P"));

        final HttpTestClient.Answer unknown = this.http.send("PUT", projectPath + "/modules/acme.missing", null);
        assertThat(unknown.status()).isEqualTo(422);
        assertThat(unknown.detail())
                .isEqualTo("The module acme.missing is not installed on this server or failed to load");
        assertThat(this.http.send("PUT", projectPath + "/modules/Not-An-Id", null).detail())
                .isEqualTo("\"Not-An-Id\" is not a valid module id");
        final HttpTestClient.Answer notUsed = this.post(projectPath + "/documents",
                Map.of("module", "core.translation", "type", "table", "name", "T"));
        assertThat(notUsed.status()).isEqualTo(422);
        assertThat(notUsed.detail())
                .isEqualTo("The project does not use the module core.translation; enable it first");
        this.http.send("PUT", projectPath + "/modules/core.translation", null);
        assertThat(this.post(projectPath + "/documents", Map.of("module", "core.translation", "type", "map",
                "name", "T")).detail())
                .isEqualTo("The module core.translation has no document type \"map\" or is not installed");
        this.post(projectPath + "/documents", Map.of("module", "core.translation", "type", "table", "name", "T"));
        final HttpTestClient.Answer duplicate = this.post(projectPath + "/documents",
                Map.of("module", "core.translation", "type", "table", "name", "T"));
        assertThat(duplicate.status()).isEqualTo(409);
        assertThat(duplicate.detail())
                .isEqualTo("The top of the project already holds a document named \"T\"; names in a folder must "
                        + "differ, ignoring case, so \"T\" is taken");
    }

    @Test
    @DisplayName("lists projects newest first with their modules")
    void listsProjects() {
        final String first = this.created("/api/v1/projects", Map.of("name", "First"));
        final String second = this.created("/api/v1/projects", Map.of("name", "Second"));
        this.http.send("PUT", second + "/modules/core.translation", null);

        final List<String> names = this.http.send("GET", "/api/v1/projects", null).tree().values().stream()
                .map(node -> node.get("name").stringValue()).toList();

        assertThat(names.indexOf("Second")).isLessThan(names.indexOf("First"));
        assertThat(this.http.send("GET", second, null).tree().get("modules").get(0).stringValue())
                .isEqualTo("core.translation");
        assertThat(this.http.send("GET", first, null).tree().get("modules").size()).isZero();
    }

    /**
     * Creates a project with Translation enabled and one table.
     *
     * @return the path of the table document
     */
    @NotNull
    private String translationDocument() {
        final String projectPath = this.created("/api/v1/projects", Map.of("name", "P"));
        this.http.send("PUT", projectPath + "/modules/core.translation", null);
        return this.created(projectPath + "/documents", Map.of("module", "core.translation", "type", "table",
                "name", "T"));
    }

    /**
     * Posts a JSON body.
     *
     * @param path the path
     * @param body the body as a map
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer post(@NotNull final String path, @NotNull final Map<String, ?> body) {
        return this.http.send("POST", path, HttpTestClient.json(body));
    }

    /**
     * Patches with a JSON body.
     *
     * @param path the path
     * @param body the body as a map
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer patch(@NotNull final String path, @NotNull final Map<String, ?> body) {
        return this.http.send("PATCH", path, HttpTestClient.json(body));
    }

    /**
     * Posts a JSON body that creates a resource and returns its location.
     *
     * @param path the path
     * @param body the body as a map
     * @return the Location of the created resource
     */
    @NotNull
    private String created(@NotNull final String path, @NotNull final Map<String, ?> body) {
        final HttpTestClient.Answer answer = this.post(path, body);
        assertThat(answer.status()).as(answer.body()).isEqualTo(201);
        return answer.location();
    }
}
