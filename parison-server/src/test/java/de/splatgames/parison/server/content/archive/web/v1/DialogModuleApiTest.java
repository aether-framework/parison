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

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the Dialogs module on a real server: a dialog is kept as it was stored, what it uses is found in every place
 * it can use it, and every import of the project gets a dialog that names the documents of its own project.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class DialogModuleApiTest {

    /**
     * Reads and writes JSON.
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    /**
     * Numbers the projects, so their names differ.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * A condition that a flag is set, with the place of the world document and of the flag.
     */
    private static final String WHEN = """
            {"term": "core.world/flag", "subject": "here", "params":
              {"flag": {"world": {"document": "${world}"}, "flag": "${flag}"}}}""";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner of the projects.
     */
    private HttpTestClient http;

    /**
     * The path of the project.
     */
    private String project;

    /**
     * The id of the world document, which declares the flag.
     */
    private String world;

    /**
     * The id of the flag.
     */
    private String flag;

    /**
     * Creates a project with a world that has a flag.
     */
    @BeforeEach
    void createProject() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
        this.project = this.http.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Bakery " + RUN.incrementAndGet()))).location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc",
                "core.dialog")) {
            ok(this.http.send("PUT", this.project + "/modules/" + module, null));
        }
        this.flag = StableIds.next();
        this.world = this.create("core.world", "world", "Rules", """
                {"flags": [{"id": "${flag}", "key": "storm", "description": "", "start": false}]}""");
    }

    @Test
    @DisplayName("a new dialog is empty, and a stored one is read back as it was stored")
    void createsAndStores() {
        final String fresh = this.create("core.dialog", "dialog", "Nothing yet", "{}");
        assertThat(this.content(this.project, fresh).path("nodes")).isEmpty();

        final String text = """
                {"cast": [{"id": "you", "who": {"player": true}}, {"id": "voice", "who": {"extra": "A voice"}}],
                 "nodes": [{"id": "hello", "kind": "line", "line": {"speaker": "voice"}},
                   {"id": "ask", "kind": "choice", "choice": {"answers": [
                     {"id": "yes", "when": ${when}}, {"id": "no", "once": true}]}},
                   {"id": "back", "in": {"node": "ask", "outcome": "no"}, "kind": "jump", "target": "hello"},
                   {"id": "later", "kind": "hologram", "depth": 3}]}""";
        final String dialog = this.create("core.dialog", "dialog", "At the counter", text);

        final JsonNode stored = this.content(this.project, dialog);
        final JsonNode sent = MAPPER.readTree(this.fill(text));
        assertThat(stored.get("cast")).isEqualTo(sent.get("cast"));
        assertThat(stored.get("nodes")).isEqualTo(sent.get("nodes"));
    }

    @Test
    @DisplayName("a flag is found in the condition of an answer and of a branch and in the effects of both kinds")
    void findsFlags() {
        final String effects = """
                [{"set": "flag", "flag": {"world": {"document": "${world}"}, "flag": "${flag}"}, "value": true}]""";
        final List<String> users = List.of(
                this.create("core.dialog", "dialog", "Answer under a condition", """
                        {"nodes": [{"id": "a", "kind": "choice", "choice": {"answers":
                          [{"id": "b", "when": ${when}}]}}]}"""),
                this.create("core.dialog", "dialog", "Branch", """
                        {"nodes": [{"id": "a", "kind": "if", "when": ${when}}]}"""),
                this.create("core.dialog", "dialog", "Answer with an effect", """
                        {"nodes": [{"id": "a", "kind": "choice", "choice": {"answers":
                          [{"id": "b", "effects": ${effects}}]}}]}""".replace("${effects}", effects)),
                this.create("core.dialog", "dialog", "Change", """
                        {"nodes": [{"id": "a", "kind": "change", "effects": ${effects}}]}"""
                        .replace("${effects}", effects)));
        this.create("core.dialog", "dialog", "Uses nothing", """
                {"nodes": [{"id": "a", "kind": "end"}]}""");

        final HttpTestClient.Answer uses = this.http.send("GET", this.project
                + "/references/uses?kind=core.world/flag&target=" + this.world + "%23" + this.flag, null);

        ok(uses);
        final List<String> found = new ArrayList<>();
        uses.tree().get("documents").forEach(document -> found.add(document.get("id").stringValue()));
        assertThat(found).containsExactlyInAnyOrderElementsOf(users);
    }

    @Test
    @DisplayName("a flag, a character and a scene are found in the parts of a dialog this version cannot read")
    void findsWhatUnreadPartsUse() {
        final String mira = this.create("core.npc", "character", "Mira", "{}");
        final String scene = this.create("core.map", "map", "Stand-in for a scene", "{}");
        final String dialog = this.create("core.dialog", "dialog", "From a newer version", """
                {"cast": [{"id": "odd", "who": {"player": true, "character": {"document": "${mira}"}}}],
                 "nodes": [{"id": "a", "kind": "choice", "choice": {"answers": [{"id": "Not An Id", "when": ${when}}]}},
                   {"id": "b", "kind": "call", "scene": {"document": "${scene}"}}]}"""
                .replace("${mira}", mira).replace("${scene}", scene));

        assertThat(this.uses("core.world/flag", this.world + "%23" + this.flag)).containsExactly(dialog);
        assertThat(this.uses("core.npc/character", mira)).containsExactly(dialog);
        final HttpTestClient.Answer references = this.http.send("GET", this.project + "/documents/" + dialog
                + "/references", null);
        ok(references);
        assertThat(references.body()).contains(scene);
    }

    @Test
    @DisplayName("switching the module off and on again keeps every dialog, what it uses and what names it")
    void switchedOffAndOn() {
        final String mira = this.create("core.npc", "character", "Mira", "{}");
        final JsonNode voice = this.voice();
        final String dialog = this.create("core.dialog", "dialog", "At the counter", """
                {"cast": [{"id": "mira", "who": {"character": {"document": "${mira}"}}}, {"id": "odd", "who": {}}],
                 "nodes": [{"id": "hello", "name": null, "kind": "line", "line": {"speaker": "mira",
                    "voice": {"asset": "${voice}"}}},
                   {"id": "storm", "kind": "if", "when": ${when}},
                   {"id": "later", "kind": "hologram", "depth": 3}]}""".replace("${mira}", mira)
                .replace("${voice}", voice.get("id").stringValue()));
        final String caller = this.create("core.npc", "character", "Tom", """
                {"aspects": [{"$payload": "acme.talks:talk", "version": 1,
                              "data": {"talk": {"document": "${dialog}"}}}]}""".replace("${dialog}", dialog));
        final JsonNode stored = this.content(this.project, dialog);
        final JsonNode calling = this.content(this.project, caller);

        assertThat(this.http.send("DELETE", this.project + "/modules/core.dialog", null).status()).isEqualTo(204);

        assertThat(this.content(this.project, dialog)).isEqualTo(stored);
        assertThat(this.store(dialog, "{\"nodes\": []}").status()).as("nobody can check a dialog now")
                .isBetween(400, 499);
        assertThat(this.uses("core.npc/character", mira)).containsExactly(dialog);
        // What names the dialog can still be read and changed, and keeps naming it.
        ok(this.store(caller, "{\"tags\": []}"));
        assertThat(this.content(this.project, caller).get("aspects")).isEqualTo(calling.get("aspects"));
        // Nobody deletes the recording without being told that a dialog uses it.
        final HttpTestClient.Answer deletion = this.http.send("POST", this.project + "/entries/deletions",
                HttpTestClient.json(Map.of("entries", List.of(Map.of("entry", "file", "id",
                        voice.get("id").stringValue(), "version", voice.get("version").longValue())))));
        assertThat(deletion.status()).as(deletion.body()).isEqualTo(409);
        assertThat(deletion.body()).contains("urn:parison:problem:file-in-use", dialog);

        ok(this.http.send("PUT", this.project + "/modules/core.dialog", null));

        assertThat(this.content(this.project, dialog)).isEqualTo(stored);
        assertThat(this.uses("core.npc/character", mira)).containsExactly(dialog);
        assertThat(this.content(this.project, caller).get("aspects")).isEqualTo(calling.get("aspects"));
        ok(this.store(dialog, "{\"key\": \"counter\"}"));
        assertThat(this.content(this.project, dialog).get("nodes")).isEqualTo(stored.get("nodes"));
        assertThat(this.content(this.project, dialog).get("cast")).isEqualTo(stored.get("cast"));
    }

    @Test
    @DisplayName("the scene a dialog plays is among its references")
    void findsTheScene() {
        final String scene = this.create("core.map", "map", "Stand-in for a scene", "{}");
        final String dialog = this.create("core.dialog", "dialog", "With a scene", """
                {"nodes": [{"id": "a", "kind": "call", "waits": true, "scene": {"document": "${scene}"}}]}"""
                .replace("${scene}", scene));

        final HttpTestClient.Answer references = this.http.send("GET", this.project + "/documents/" + dialog
                + "/references", null);

        ok(references);
        assertThat(references.tree()).hasSize(1);
        assertThat(references.body()).contains(scene);
    }

    @Test
    @DisplayName("two imports of one archive each get a dialog that names the documents of its own project")
    void importsTwice() {
        final String mira = this.create("core.npc", "character", "Mira", "{}");
        final String scene = this.create("core.map", "map", "Stand-in for a scene", "{}");
        final String dialog = this.create("core.dialog", "dialog", "At the counter", """
                {"cast": [{"id": "mira", "who": {"character": {"document": "${mira}"}}}],
                 "nodes": [{"id": "hello", "kind": "line", "line": {"speaker": "mira"}},
                   {"id": "storm", "kind": "if", "when": ${when}},
                   {"id": "play", "in": {"node": "storm", "outcome": "then"}, "kind": "call", "waits": false,
                    "scene": {"document": "${scene}"}}]}""".replace("${mira}", mira).replace("${scene}", scene));
        final String original = this.content(this.project, dialog).toString();
        final HttpTestClient.Download archive = this.http.download("POST", this.project + "/export", null);
        assertThat(archive.status()).isEqualTo(200);

        final List<String> dialogs = new ArrayList<>(List.of(dialog));
        for (int run = 0; run < 2; run++) {
            final HttpTestClient.Answer imported = this.http.upload("/api/v1/projects/import?name=Copy"
                    + RUN.incrementAndGet(), "application/zip", archive.body());
            ok(imported);
            final String copy = imported.location();
            final String copied = this.find(copy, "core.dialog", "At the counter");
            dialogs.add(copied);
            // Only the documents have new ids; the nodes, the flag and everything else stay what they were.
            assertThat(this.content(copy, copied)).hasToString(original
                    .replace(mira, this.find(copy, "core.npc", "Mira"))
                    .replace(scene, this.find(copy, "core.map", "Stand-in for a scene"))
                    .replace(this.world, this.find(copy, "core.world", "Rules")));
        }

        assertThat(dialogs).doesNotHaveDuplicates();
        assertThat(this.content(this.project, dialog)).hasToString(original);
    }

    /**
     * Writes the ids of the world and its flag into a content.
     *
     * @param text the content, with {@code ${when}}, {@code ${world}} and {@code ${flag}}
     * @return the content
     */
    @NotNull
    private String fill(@NotNull final String text) {
        final String filled = text.replace("${when}", WHEN).replace("${flag}", this.flag);
        return this.world == null ? filled : filled.replace("${world}", this.world);
    }

    /**
     * Creates a document and stores fields in it.
     *
     * @param module the module
     * @param type   the type
     * @param name   the name
     * @param fields the top fields to set, as {@link #fill(String)} reads them
     * @return the document's id
     */
    @NotNull
    private String create(@NotNull final String module, @NotNull final String type, @NotNull final String name,
                          @NotNull final String fields) {
        final HttpTestClient.Answer created = this.http.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", module, "type", type, "name", name)));
        ok(created);
        final String id = created.location().substring(created.location().lastIndexOf('/') + 1);
        ok(this.store(id, fields));
        return id;
    }

    /**
     * Stores fields in a document.
     *
     * @param id     the document's id
     * @param fields the top fields to set, as {@link #fill(String)} reads them
     * @return the server's answer
     */
    @NotNull
    private HttpTestClient.Answer store(@NotNull final String id, @NotNull final String fields) {
        final String path = this.project + "/documents/" + id;
        final JsonNode read = this.http.send("GET", path, null).tree();
        final ObjectNode content =
                (ObjectNode) read.get("content").deepCopy();
        MAPPER.readTree(this.fill(fields)).properties().forEach(field -> content.set(field.getKey(),
                field.getValue()));
        return this.http.send("PUT", path + "/content", HttpTestClient.json(Map.of("content", content, "dataVersion",
                read.get("summary").get("dataVersion").intValue(), "version",
                read.get("summary").get("version").longValue())));
    }

    /**
     * Adds a file for a line.
     *
     * @return the file as the server describes it
     */
    @NotNull
    private JsonNode voice() {
        final HttpTestClient.Answer added = this.http.upload(this.project + "/assets",
                "multipart/form-data; boundary=voice", String.join("\r\n", "--voice",
                        "Content-Disposition: form-data; name=\"file\"; filename=\"hello.txt\"",
                        "Content-Type: application/octet-stream", "", "hello", "--voice--", "")
                        .getBytes(StandardCharsets.UTF_8));
        ok(added);
        return added.tree();
    }

    /**
     * Reads which documents use something.
     *
     * @param kind   the kind of reference
     * @param target what is used, as it stands in an address
     * @return the ids of the documents
     */
    @NotNull
    private List<String> uses(@NotNull final String kind, @NotNull final String target) {
        final HttpTestClient.Answer uses = this.http.send("GET", this.project + "/references/uses?kind=" + kind
                + "&target=" + target, null);
        ok(uses);
        final List<String> found = new ArrayList<>();
        uses.tree().get("documents").forEach(document -> found.add(document.get("id").stringValue()));
        return found;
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
     * Finds a document of a project by its name.
     *
     * @param project the project's path
     * @param module  the module
     * @param name    the name
     * @return its id
     */
    @NotNull
    private String find(@NotNull final String project, @NotNull final String module, @NotNull final String name) {
        for (final JsonNode document : this.http.send("GET", project + "/documents", null).tree()) {
            if (module.equals(document.path("module").stringValue())
                    && name.equals(document.path("name").stringValue())) {
                return document.path("id").stringValue();
            }
        }
        throw new AssertionError("no " + name + " of " + module);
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
