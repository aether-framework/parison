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

package de.splatgames.parison.server.content.template.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.template.surveyor.SurveyorJar;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.StreamSupport;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
 * Checks folder templates over real HTTP: the published schema, checking a person's own file, the templates
 * administrators upload and modules ship, and starting a new project's folders from each source.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:templates;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class FolderTemplateApiTest {

    /**
     * The directory with the surveyor module.
     */
    private static final Path MODULES = SurveyorJar.build(Path.of("target", "surveyor-modules"));

    /**
     * The id of the template the surveyor module ships that passes.
     */
    private static final String BY_REGION = "acme.surveyor:by-region";

    /**
     * A valid template to upload.
     */
    private static final String CHAPTERS = """
            name: By chapter
            folders:
              - name: Chapters
                folders:
                  - name: 01 Prologue
              - name: Shared
            """;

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

    /**
     * Points the server at the directory with the surveyor module.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void createProject() {
        this.run = UUID.randomUUID().toString().substring(0, 6);
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = this.admin.createUser(this.port, "tara" + this.run);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Atlas")))
                .location();
    }

    @Test
    @DisplayName("the schema is published without signing in, with its id")
    void publishesTheSchema() {
        final HttpTestClient.Answer schema = new HttpTestClient(this.port).send("GET",
                "/api/v1/schemas/folder-template.schema.json", null);

        assertThat(schema.status()).isEqualTo(200);
        assertThat(schema.contentType()).startsWith("application/schema+json");
        assertThat(schema.tree().get("$id").stringValue()).isEqualTo("urn:parison:schema:folder-template:1");
        assertThat(new HttpTestClient(this.port).send("GET", "/api/v1/folder-templates", null).status())
                .as("the templates themselves need a sign-in").isEqualTo(401);
    }

    @Test
    @DisplayName("checking a person's own file names each problem with line, column and kind, and stores nothing")
    void checksAPersonsFile() {
        final JsonNode problems = this.check("name: Mine\nfolders:\n  - name: Harbor\n  - name: harbor\n")
                .get("problems");

        assertThat(problems.size()).isEqualTo(1);
        assertThat(problems.get(0).get("kind").stringValue()).isEqualTo("name-taken");
        assertThat(problems.get(0).get("line").intValue()).isEqualTo(4);
        assertThat(problems.get(0).get("column").intValue()).isEqualTo(11);
        assertThat(problems.get(0).get("excerpt").stringValue()).isEqualTo("  - name: harbor");
        assertThat(problems.get(0).get("arguments").get("firstLine").stringValue()).isEqualTo("3");

        final JsonNode fine = this.check(CHAPTERS);
        assertThat(fine.get("problems").size()).isZero();
        assertThat(fine.get("template").get("folderCount").intValue()).isEqualTo(3);
        assertThat(fine.get("template").get("origin").isNull()).isTrue();
        assertThat(this.check(null).get("problems").get(0).get("kind").stringValue()).isEqualTo("empty");
    }

    @Test
    @DisplayName("a folder whose exported path would break the project limit is a problem the server adds")
    void addsThePathLimit() {
        final String sixty = "n".repeat(60);
        final StringBuilder yaml = new StringBuilder("name: Long\nfolders:\n");
        for (int level = 0; level < 4; level++) {
            yaml.append("  ".repeat(level * 2)).append("  - name: ").append(sixty).append(level).append('\n');
            if (level < 3) {
                yaml.append("  ".repeat(level * 2)).append("    folders:\n");
            }
        }

        final JsonNode problems = this.check(yaml.toString()).get("problems");
        assertThat(problems.size()).isEqualTo(1);
        assertThat(problems.get(0).get("kind").stringValue()).isEqualTo("path-too-long");
        assertThat(problems.get(0).get("path").stringValue()).isEqualTo("/folders/0/folders/0/folders/0/folders/0");
        assertThat(problems.get(0).get("arguments").get("length").stringValue()).isEqualTo("247");
    }

    @Test
    @DisplayName("a module's templates are offered when they pass; the others show their problems to administrators")
    void offersShippedTemplates() {
        final JsonNode offered = this.owner.send("GET", "/api/v1/folder-templates", null).tree();
        final JsonNode byRegion = find(offered, BY_REGION);

        assertThat(byRegion).isNotNull();
        assertThat(byRegion.get("origin").stringValue()).isEqualTo("MODULE");
        assertThat(byRegion.get("module").get("name").get("translations").get("de").stringValue())
                .isEqualTo("Vermesser");
        assertThat(byRegion.get("name").get("translations").get("de").stringValue()).isEqualTo("Nach Regionen");
        assertThat(byRegion.get("folderCount").intValue()).isEqualTo(4);
        assertThat(byRegion.get("suggestedModules").get(1).stringValue()).isEqualTo("core.translation");
        assertThat(find(offered, "acme.surveyor:broken")).isNull();

        final JsonNode managed = this.admin.send("GET", "/api/v1/server/folder-templates", null).tree();
        final JsonNode broken = find(managed, "acme.surveyor:broken");
        assertThat(broken.get("template").isNull()).isTrue();
        assertThat(broken.get("file").stringValue()).isEqualTo("broken");
        assertThat(broken.get("problems").get(0).get("line").intValue()).isEqualTo(3);
        assertThat(find(managed, "acme.surveyor:missing").get("problems").get(0).get("message").stringValue())
                .startsWith("The jar has no file META-INF/parison/folder-templates/missing.yaml");
        assertThat(this.owner.send("GET", "/api/v1/server/folder-templates", null).status()).isEqualTo(403);

        final JsonNode surveyor = StreamSupport.stream(this.admin.send("GET", "/api/v1/modules", null).tree()
                .spliterator(), false).filter(module -> "acme.surveyor".equals(module.get("id").stringValue()))
                .findFirst().orElseThrow();
        assertThat(surveyor.get("warnings").toString()).contains("The folder template broken is not offered: line 3, "
                + "column 11");
    }

    @Test
    @DisplayName("an administrator turns a shipped template off and on again")
    void switchesShippedTemplates() {
        final HttpTestClient.Answer off = this.admin.send("PUT", "/api/v1/server/folder-templates/" + BY_REGION
                + "/enabled", HttpTestClient.json(body("enabled", false)));
        assertThat(off.status()).as(off.body()).isEqualTo(200);
        assertThat(off.tree().get("enabled").booleanValue()).isFalse();
        assertThat(off.tree().get("updatedBy").isNull()).isFalse();
        assertThat(find(this.owner.send("GET", "/api/v1/folder-templates", null).tree(), BY_REGION)).isNull();
        assertThat(this.apply(this.owner, body("template", BY_REGION)).status()).isEqualTo(404);

        this.admin.send("PUT", "/api/v1/server/folder-templates/" + BY_REGION + "/enabled",
                HttpTestClient.json(body("enabled", true)));
        assertThat(find(this.owner.send("GET", "/api/v1/folder-templates", null).tree(), BY_REGION)).isNotNull();
        assertThat(this.admin.send("PUT", "/api/v1/server/folder-templates/acme.surveyor:nothing/enabled",
                HttpTestClient.json(body("enabled", false))).status()).isEqualTo(404);
        assertThat(this.admin.send("DELETE", "/api/v1/server/folder-templates/" + BY_REGION, null).status())
                .as("a shipped template is turned off, not deleted").isEqualTo(404);
    }

    @Test
    @DisplayName("an administrator uploads a template, sees the problems of a broken file, corrects, turns off and "
            + "deletes it")
    void managesUploadedTemplates() {
        final HttpTestClient.Answer refused = this.admin.send("POST", "/api/v1/server/folder-templates",
                HttpTestClient.json(body("source", "name: X\nfolders:\n  - nmae: A\n")));
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.tree().get("template").isNull()).isTrue();
        assertThat(refused.tree().get("problems").get(0).get("arguments").get("suggestion").stringValue())
                .isEqualTo("name");
        assertThat(this.owner.send("POST", "/api/v1/server/folder-templates",
                HttpTestClient.json(body("source", CHAPTERS))).status()).isEqualTo(403);

        final HttpTestClient.Answer stored = this.admin.send("POST", "/api/v1/server/folder-templates",
                HttpTestClient.json(body("source", CHAPTERS)));
        assertThat(stored.status()).as(stored.body()).isEqualTo(201);
        final JsonNode template = stored.tree().get("template");
        final String id = template.get("id").stringValue();
        assertThat(template.get("origin").stringValue()).isEqualTo("SERVER");
        assertThat(template.get("enabled").booleanValue()).isTrue();
        assertThat(template.get("source").stringValue()).isEqualTo(CHAPTERS);
        assertThat(find(this.owner.send("GET", "/api/v1/folder-templates", null).tree(), id)).isNotNull();

        final HttpTestClient.Answer badFix = this.admin.send("PUT", "/api/v1/server/folder-templates/" + id,
                HttpTestClient.json(body("source", "name: Y\n", "version", 0)));
        assertThat(badFix.status()).isEqualTo(422);
        final HttpTestClient.Answer fixed = this.admin.send("PUT", "/api/v1/server/folder-templates/" + id,
                HttpTestClient.json(body("source", CHAPTERS.replace("By chapter", "Per chapter"), "version", 0)));
        assertThat(fixed.status()).as(fixed.body()).isEqualTo(200);
        assertThat(fixed.tree().get("template").get("template").get("name").get("text").stringValue())
                .isEqualTo("Per chapter");
        final HttpTestClient.Answer stale = this.admin.send("PUT", "/api/v1/server/folder-templates/" + id,
                HttpTestClient.json(body("source", CHAPTERS, "version", 0)));
        assertThat(stale.status() + " " + stale.tree().get("type").stringValue())
                .isEqualTo("409 urn:parison:problem:version-conflict");

        final long version = fixed.tree().get("template").get("version").longValue();
        assertThat(this.admin.send("PUT", "/api/v1/server/folder-templates/" + id + "/enabled",
                HttpTestClient.json(body("enabled", false, "version", version))).tree().get("enabled")
                .booleanValue()).isFalse();
        assertThat(find(this.owner.send("GET", "/api/v1/folder-templates", null).tree(), id)).isNull();

        assertThat(this.admin.send("DELETE", "/api/v1/server/folder-templates/" + id, null).status()).isEqualTo(204);
        assertThat(find(this.admin.send("GET", "/api/v1/server/folder-templates", null).tree(), id)).isNull();
        assertThat(this.admin.send("DELETE", "/api/v1/server/folder-templates/" + id, null).status()).isEqualTo(404);
    }

    @Test
    @DisplayName("a module's template creates its folders in the creator's language, once, in an empty project")
    void appliesAShippedTemplate() {
        final HttpTestClient.Answer applied = this.apply(this.owner, body("template", BY_REGION, "language", "de-AT"));

        assertThat(applied.status()).as(applied.body()).isEqualTo(201);
        assertThat(applied.tree().get("folders").intValue()).isEqualTo(4);
        assertThat(this.paths()).containsExactlyInAnyOrder("Regionen", "Regionen/Hafen", "Regionen/Wald",
                "Gemeinsam");
        final HttpTestClient.Answer again = this.apply(this.owner, body("template", BY_REGION));
        assertThat(again.status()).isEqualTo(409);
    }

    @Test
    @DisplayName("an uploaded template creates its folders with the names as written without a language")
    void appliesAnUploadedTemplate() {
        final String id = this.admin.send("POST", "/api/v1/server/folder-templates",
                HttpTestClient.json(body("source", CHAPTERS))).tree().get("template").get("id").stringValue();

        assertThat(this.apply(this.owner, body("template", id)).status()).isEqualTo(201);
        assertThat(this.paths()).containsExactlyInAnyOrder("Chapters", "Chapters/01 Prologue", "Shared");
    }

    @Test
    @DisplayName("a person's own file creates its folders, or answers its problems and creates nothing")
    void appliesAPersonsFile() {
        final HttpTestClient.Answer refused = this.apply(this.owner, body("source", """
                name: X
                folders:
                  - name: A/B
                """));
        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.tree().get("folders").intValue()).isZero();
        assertThat(refused.tree().get("problems").get(0).get("kind").stringValue()).isEqualTo("name-separator");
        assertThat(this.paths()).isEmpty();

        final HttpTestClient.Answer applied = this.apply(this.owner, body("source", CHAPTERS));
        assertThat(applied.status()).as(applied.body()).isEqualTo(201);
        assertThat(this.paths()).hasSize(3);
    }

    @Test
    @DisplayName("starting from a template needs an administrator of the project, one source, and an empty project")
    void refusesWhatDoesNotStartAProject() {
        final String name = "edda" + this.run;
        this.admin.createUser(this.port, name);
        this.owner.send("PUT", this.project + "/members/" + name, HttpTestClient.json(Map.of("role", "EDITOR")));
        final HttpTestClient editor = new HttpTestClient(this.port).login(name);

        assertThat(this.apply(editor, body("template", BY_REGION)).status()).isEqualTo(403);
        assertThat(this.apply(this.owner, body("template", BY_REGION, "source", CHAPTERS)).status()).isEqualTo(422);
        assertThat(this.apply(this.owner, body()).status()).isEqualTo(422);
        assertThat(this.apply(this.owner, body("template", BY_REGION, "language", "not a tag")).status())
                .isEqualTo(422);
        assertThat(this.apply(this.owner, body("template", "acme.surveyor:broken")).status()).isEqualTo(404);
        assertThat(this.apply(this.owner, body("template", UUID.randomUUID().toString())).status()).isEqualTo(404);

        this.owner.send("POST", this.project + "/folders", HttpTestClient.json(Map.of("name", "Mine")));
        assertThat(this.apply(this.owner, body("template", BY_REGION)).status()).isEqualTo(409);
    }

    /**
     * Checks a text as the owner.
     *
     * @param source the YAML, or {@code null}
     * @return the outcome
     */
    @NotNull
    private JsonNode check(@Nullable final String source) {
        final HttpTestClient.Answer answer = this.owner.send("POST", "/api/v1/folder-templates/check",
                HttpTestClient.json(body("source", source)));
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Starts the project's folders from a template.
     *
     * @param client who asks
     * @param body   the request body
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer apply(@NotNull final HttpTestClient client, @NotNull final Map<String, Object> body) {
        return client.send("POST", this.project + "/folders/template", HttpTestClient.json(body));
    }

    /**
     * Lists the project's folders as paths.
     *
     * @return the paths, joined by {@code /}
     */
    @NotNull
    private List<String> paths() {
        final JsonNode folders = this.owner.send("GET", this.project + "/folders", null).tree().get("folders");
        final Map<String, JsonNode> byId = new HashMap<>();
        folders.forEach(folder -> byId.put(folder.get("id").stringValue(), folder));
        final List<String> paths = new ArrayList<>();
        folders.forEach(folder -> {
            String path = folder.get("name").stringValue();
            JsonNode parent = byId.get(folder.get("parent").stringValue());
            while (parent != null) {
                path = parent.get("name").stringValue() + "/" + path;
                parent = byId.get(parent.get("parent").stringValue());
            }
            paths.add(path);
        });
        return paths;
    }

    /**
     * Finds a template in a list by its id.
     *
     * @param list the list
     * @param id   the id
     * @return the template, or {@code null}
     */
    @Nullable
    private static JsonNode find(@NotNull final JsonNode list, @NotNull final String id) {
        for (final JsonNode entry : list) {
            if (id.equals(entry.get("id").stringValue())) {
                return entry;
            }
        }
        return null;
    }

    /**
     * Builds a request body that may hold {@code null} values.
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
}
