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
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that the Dialogs and the Cutscenes module work alone and side by side: a project that uses only one of them
 * gets nothing of the other, a project that uses both keeps the words of a conversation in the same form in each, and
 * every one of them survives an export and an import.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ConversationModulesTogetherTest {

    /**
     * Numbers the projects, so their names differ.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The modules both need; the World module needs the Map module.
     */
    private static final List<String> SHARED = List.of("core.translation", "core.map", "core.world", "core.npc");

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner of the projects.
     */
    private HttpTestClient http;

    @Test
    @DisplayName("a project with only dialogs has dialogs and refuses a scene")
    void onlyDialogs() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
        final String project = this.project(SHARED, "core.dialog");

        assertThat(this.modules(project)).doesNotContain("core.cutscene");
        this.dialog(project);
        assertThat(this.refused(project, "core.cutscene", "scene")).isTrue();
        this.survivesExport(project, List.of("core.dialog"));
    }

    @Test
    @DisplayName("a project with only cutscenes has scenes, does not get the dialogs, and refuses a dialog")
    void onlyCutscenes() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
        final String project = this.project(SHARED, "core.cutscene");

        assertThat(this.modules(project)).doesNotContain("core.dialog");
        this.scene(project);
        assertThat(this.refused(project, "core.dialog", "dialog")).isTrue();
        this.survivesExport(project, List.of("core.cutscene"));
    }

    @Test
    @DisplayName("a project with both has both, and a character speaks in each as the same one")
    void both() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
        final List<String> needed = new ArrayList<>(SHARED);
        needed.add("core.dialog");
        final String project = this.project(needed, "core.cutscene");

        assertThat(this.modules(project)).contains("core.dialog", "core.cutscene");
        final String mira = this.create(project, "core.npc", "character", "Mira");
        final String dialog = this.dialog(project, mira);
        final String scene = this.scene(project, mira);
        final String speaker = "{\"character\":{\"document\":\"" + mira + "\"}}";
        assertThat(this.content(project, dialog).get("cast").get(0).get("who")).hasToString(speaker);
        assertThat(this.content(project, scene).get("cast").get(0).get("who")).hasToString(speaker);
        this.survivesExport(project, List.of("core.dialog", "core.cutscene"));
    }

    /**
     * Creates a project and turns modules on.
     *
     * @param modules the modules, each after the ones it needs
     * @param last    the module turned on last
     * @return the project's path
     */
    @NotNull
    private String project(@NotNull final List<String> modules, @NotNull final String last) {
        final String project = this.http.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Together " + RUN.incrementAndGet()))).location();
        final List<String> all = new ArrayList<>(modules);
        all.add(last);
        for (final String module : all) {
            ok(this.http.send("PUT", project + "/modules/" + module, null));
        }
        return project;
    }

    /**
     * Lists the modules a project uses.
     *
     * @param project the project's path
     * @return their ids
     */
    @NotNull
    private List<String> modules(@NotNull final String project) {
        final List<String> ids = new ArrayList<>();
        this.http.send("GET", project + "/modules", null).tree().forEach(module ->
                ids.add(module.get("module").stringValue()));
        return ids;
    }

    /**
     * Tells whether a project refuses a document of a module it does not use.
     *
     * @param project the project's path
     * @param module  the module
     * @param type    the type
     * @return whether the server answered with an error
     */
    private boolean refused(@NotNull final String project, @NotNull final String module, @NotNull final String type) {
        return this.http.send("POST", project + "/documents", HttpTestClient.json(Map.of("module", module, "type",
                type, "name", "Not here"))).status() >= 400;
    }

    /**
     * Makes a dialog in which the player speaks.
     *
     * @param project the project's path
     */
    private void dialog(@NotNull final String project) {
        this.dialog(project, null);
    }

    /**
     * Makes a dialog with one line and one speaker.
     *
     * @param project   the project's path
     * @param character the id of the character who speaks, or {@code null} for the player
     * @return the dialog's id
     */
    @NotNull
    private String dialog(@NotNull final String project, @Nullable final String character) {
        final String who = character == null ? "{\"player\": true}"
                : "{\"character\": {\"document\": \"" + character + "\"}}";
        return this.store(project, this.create(project, "core.dialog", "dialog", "Talk"), """
                {"cast": [{"id": "who", "who": ${who}}],
                 "nodes": [{"id": "hello", "kind": "line", "line": {"speaker": "who"}}]}""".replace("${who}", who));
    }

    /**
     * Makes a scene in which the player speaks.
     *
     * @param project the project's path
     */
    private void scene(@NotNull final String project) {
        this.scene(project, null);
    }

    /**
     * Makes a scene with one line and one speaker.
     *
     * @param project   the project's path
     * @param character the id of the character who speaks, or {@code null} for the player
     * @return the scene's id
     */
    @NotNull
    private String scene(@NotNull final String project, @Nullable final String character) {
        final String who = character == null ? "{\"player\": true}"
                : "{\"character\": {\"document\": \"" + character + "\"}}";
        return this.store(project, this.create(project, "core.cutscene", "scene", "Scene"), """
                {"cast": [{"id": "who", "who": ${who}, "from": {"wherever": true}}],
                 "steps": [{"id": "hello", "step": {"$payload": "core.cutscene:line", "version": 1,
                   "data": {"speaker": "who"}}}]}""".replace("${who}", who));
    }

    /**
     * Stores the fields of a content and checks they are read back.
     *
     * @param project  the project's path
     * @param id       the document's id
     * @param fields   the top fields
     * @return the document's id
     */
    @NotNull
    private String store(@NotNull final String project, @NotNull final String id, @NotNull final String fields) {
        final String path = project + "/documents/" + id;
        final JsonNode read = this.http.send("GET", path, null).tree();
        final ObjectNode content = (ObjectNode) read.get("content").deepCopy();
        JsonMapper.builder().build().readTree(fields).properties()
                .forEach(field -> content.set(field.getKey(), field.getValue()));
        ok(this.http.send("PUT", path + "/content", HttpTestClient.json(Map.of("content", content, "dataVersion",
                read.get("summary").get("dataVersion").intValue(), "version",
                read.get("summary").get("version").longValue()))));
        final JsonNode stored = this.content(project, id);
        assertThat(stored.get("cast")).isEqualTo(content.get("cast"));
        return id;
    }

    /**
     * Creates a document.
     *
     * @param project the project's path
     * @param module  the module
     * @param type    the type
     * @param name    the name
     * @return its id
     */
    @NotNull
    private String create(@NotNull final String project, @NotNull final String module, @NotNull final String type,
                          @NotNull final String name) {
        final HttpTestClient.Answer created = this.http.send("POST", project + "/documents",
                HttpTestClient.json(Map.of("module", module, "type", type, "name", name)));
        ok(created);
        return created.location().substring(created.location().lastIndexOf('/') + 1);
    }

    /**
     * Reads the content of a document.
     *
     * @param project the project's path
     * @param id      the document's id
     * @return the content
     */
    @NotNull
    private JsonNode content(@NotNull final String project, @NotNull final String id) {
        return this.http.send("GET", project + "/documents/" + id, null).tree().get("content");
    }

    /**
     * Exports a project and imports the archive, and checks the copy uses the same modules and has a document of each
     * given one.
     *
     * @param project the project's path
     * @param modules the modules whose documents the copy must have
     */
    private void survivesExport(@NotNull final String project, @NotNull final List<String> modules) {
        final HttpTestClient.Download archive = this.http.download("POST", project + "/export", null);
        assertThat(archive.status()).isEqualTo(200);
        final HttpTestClient.Answer imported = this.http.upload("/api/v1/projects/import?name=Copy"
                + RUN.incrementAndGet(), "application/zip", archive.body());
        ok(imported);
        final String copy = imported.location();
        assertThat(this.modules(copy)).containsExactlyInAnyOrderElementsOf(this.modules(project));
        final List<String> found = new ArrayList<>();
        this.http.send("GET", copy + "/documents", null).tree().forEach(document ->
                found.add(document.path("module").stringValue()));
        assertThat(found).containsAll(modules);
    }

    /**
     * Asserts that a request was answered with success.
     *
     * @param answer the answer
     */
    private static void ok(@NotNull final HttpTestClient.Answer answer) {
        assertThat(answer.status()).as(answer.body()).isBetween(200, 299);
    }
}
