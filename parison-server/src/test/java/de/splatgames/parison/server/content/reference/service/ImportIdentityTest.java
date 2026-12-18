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
package de.splatgames.parison.server.content.reference.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.problem.service.ProblemChecks;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Clob;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that a project imported beside its original shares nothing with it: no document, part, table row or index
 * entry of the copy names a document, file or folder of the original, for a project that uses every core module with
 * every field that can hold a reference filled.
 *
 * <p>The check reads the whole database before and after the import and looks at every row that is new, so it needs no
 * list of the places a reference can be in: a module that keeps the id of a document somewhere new, without marking it
 * as a reference, fails here as soon as {@link #fill()} holds the new field.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ImportIdentityTest {

    /**
     * The modules of the project.
     */
    private static final List<String> MODULES = List.of("core.translation", "core.map", "core.world", "core.npc",
            "core.dialog", "core.cutscene", "core.glazz2d");

    /**
     * Reads and writes JSON.
     */
    private static final ObjectMapper MAPPER = JsonMapper.builder().build();

    /**
     * The directory with the module jars this test installs.
     */
    private static final Path DIRECTORY = modulesDirectory();

    /**
     * A payload of a module that is not installed, which names documents, places and files as plain texts.
     */
    private static final String GONE = """
            {"$payload": "acme.gone:keeper", "version": 1, "data": {"person": "${mira}", "place": "${map}#${.spawn}",
              "icon": "${image}", "row": "${.row}", "rooms": ["${hall}", "${map}", {"deep": ["${lines}#${.row}"]}],
              "shaped": {"asset": "${image}", "revision": 1}, "note": "${tom}"}}""";

    /**
     * Numbers the projects, so their names differ.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads the whole database.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * Runs the projects' checks, for waiting until they settled.
     */
    @Autowired
    private ProblemChecks checks;

    /**
     * Indexes the references of documents stored before the index knew how to read them.
     */
    @Autowired
    private ReferenceRebuild rebuild;

    /**
     * The owner of the projects.
     */
    private HttpTestClient http;

    /**
     * The path of the original project.
     */
    private String project;

    /**
     * The ids of the original by the name {@link #fill()} gives them: its documents, files and folders, which the
     * import renames, and ids inside documents, which it keeps and which start with a dot.
     */
    private final Map<String, String> ids = new LinkedHashMap<>();

    /**
     * Points the server at the directory with the module jars.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", DIRECTORY::toString);
    }

    /**
     * Creates the project and fills it.
     */
    @BeforeEach
    void createProject() {
        this.http = new HttpTestClient(this.port).loginAsAdministrator();
        this.project = this.http.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Harbor " + RUN.incrementAndGet()))).location();
        for (final String module : MODULES) {
            ok(this.http.send("PUT", this.project + "/modules/" + module, null));
        }
        ok(this.http.send("PUT", this.project + "/languages", HttpTestClient.json(
                Map.of("source", "en", "languages", List.of("en", "de"), "version", 0))));
        this.fill();
    }

    @Test
    @DisplayName("no row the import writes names a document, file or folder of the original")
    void copySharesNoId() {
        final byte[] archive = this.export();
        this.settle();
        final Map<String, Integer> before = this.rows();

        this.load(archive);

        this.settle();
        final Map<String, String> originals = new TreeMap<>();
        this.ids.forEach((name, id) -> {
            if (!name.startsWith(".")) {
                originals.put(id, name);
            }
        });
        originals.put(last(this.project), "project");
        final List<String> shared = new ArrayList<>();
        for (final Map.Entry<String, Integer> row : this.rows().entrySet()) {
            if (row.getValue() > before.getOrDefault(row.getKey(), 0)) {
                originals.forEach((id, name) -> {
                    final int at = row.getKey().indexOf(id);
                    if (at >= 0) {
                        shared.add(name + " in " + row.getKey().substring(0, row.getKey().indexOf('|')) + ": ..."
                                + row.getKey().substring(Math.max(0, at - 90), Math.min(row.getKey().length(),
                                at + 50)));
                    }
                });
            }
        }
        assertThat(shared).as("rows of the copy naming something of the original").isEmpty();
    }

    @Test
    @DisplayName("the copy holds as many references, of the same kinds, as the original")
    void copyKeepsEveryReference() {
        final String copy = this.copy();

        assertThat(this.kinds(copy)).isEqualTo(this.kinds(this.project)).isNotEmpty();
    }

    @Test
    @DisplayName("a payload of a missing module names the copy's documents and files, and keeps the ids inside them")
    void payloadsOfMissingModulesFollow() {
        final String copy = this.copy();

        final JsonNode content = this.http.send("GET", copy + "/documents/" + this.document(copy, "core.npc",
                "character", "Mira"), null).tree().get("content");
        final JsonNode data = content.get("aspects").get(0).get("data");
        final String map = this.document(copy, "core.map", "map", "Village");
        assertThat(data.get("place").stringValue()).isEqualTo(map + "#" + this.ids.get(".spawn"));
        assertThat(data.get("row").stringValue()).isEqualTo(this.ids.get(".row"));
        assertThat(data.get("person").stringValue()).isEqualTo(this.document(copy, "core.npc", "character", "Mira"));
        assertThat(data.get("rooms").get(0).stringValue()).isEqualTo(this.document(copy, "core.map", "map", "Hall"));
        assertThat(data.get("rooms").get(2).get("deep").get(0).stringValue()).isEqualTo(this.document(copy,
                "core.translation", "table", "Lines") + "#" + this.ids.get(".row"));
    }

    @Test
    @DisplayName("the parts of a dialog this version cannot read name the copy's documents and files")
    void unreadPartsOfDialogsFollow() {
        final String copy = this.copy();

        final JsonNode content = this.http.send("GET", copy + "/documents/" + this.document(copy, "core.dialog",
                "dialog", "At the gate"), null).tree().get("content");
        final String mira = this.document(copy, "core.npc", "character", "Mira");
        assertThat(content.at("/cast/2/who/character/document").stringValue()).isEqualTo(mira);
        assertThat(content.at("/nodes/4/scene/document").stringValue()).isEqualTo(this.document(copy, "core.map",
                "map", "Hall"));
        assertThat(content.at("/nodes/5/by/0/character/document").stringValue()).isEqualTo(mira);
        assertThat(content.at("/nodes/5/tune/asset").stringValue()).isNotEqualTo(this.ids.get("image"))
                .isEqualTo(content.at("/nodes/0/line/voice/asset").stringValue());
        assertThat(content.at("/nodes/6/choice/answers/0/effects/0/flag/world/document").stringValue())
                .isNotEqualTo(this.ids.get("world"))
                .isEqualTo(content.at("/nodes/1/choice/answers/0/effects/0/flag/world/document").stringValue());
        assertThat(this.uses("mira")).contains(this.ids.get("talk"));
    }

    @Test
    @DisplayName("renaming a character in the copy keeps its key and translations, and the original stays untouched")
    void renameInTheCopy() {
        final JsonNode original = this.owned(this.project, this.ids.get("mira"));
        final String copy = this.copy();
        final String mira = this.document(copy, "core.npc", "character", "Mira");
        assertThat(mira).isNotEqualTo(this.ids.get("mira"));
        final JsonNode imported = this.owned(copy, mira);
        assertThat(imported.path("key").stringValue()).isEqualTo(original.path("key").stringValue());

        ok(this.http.send("POST", copy + "/modules/core.npc/actions/character_text", HttpTestClient.json(Map.of(
                "version", 1, "input", Map.of("character", mira, "slot", "name", "text", "Mira the Keeper")))));

        final JsonNode renamed = this.owned(copy, mira);
        assertThat(renamed.path("id")).isEqualTo(original.path("id"));
        assertThat(renamed.path("key")).isEqualTo(original.path("key"));
        assertThat(renamed.path("texts").path("en").path("text").stringValue()).isEqualTo("Mira the Keeper");
        assertThat(renamed.path("texts").path("de").path("text").stringValue()).isEqualTo("Mira vom Turm");
        assertThat(this.owned(this.project, this.ids.get("mira"))).as("the original").isEqualTo(original);
    }

    @Test
    @DisplayName("a table that holds a character's texts does not count as using the character")
    void ownerIsNoUse() {
        final HttpTestClient.Answer uses = this.http.send("GET", this.project
                + "/references/uses?kind=core.npc/character&target=" + this.ids.get("lone"), null);
        ok(uses);
        assertThat(uses.body()).doesNotContain(this.ids.get("table"));
        assertThat(this.http.send("GET", this.project + "/documents/" + this.ids.get("table") + "/references", null)
                .body()).doesNotContain(this.ids.get("lone"));
    }

    @Test
    @DisplayName("a map stored before its schemas were read shows the characters it places after a start, unsaved")
    void storedMapsAreIndexedAtStart() {
        final UUID map = UUID.fromString(this.ids.get("map"));
        this.jdbc.update("delete from reference where document_id = ? and target_kind like 'core.npc/%'", map);
        this.jdbc.update("update reference_indexed set mark = ? where document_id = ?", "core.map 0.1.0 1", map);
        assertThat(this.uses("mira")).doesNotContain(this.ids.get("map"));
        final long version = this.version("map");

        assertThat(this.rebuild.rebuild()).isEqualTo(1);

        assertThat(this.uses("mira")).contains(this.ids.get("map"));
        assertThat(this.version("map")).as("the map is not saved for it").isEqualTo(version);
        assertThat(this.rebuild.rebuild()).as("a second start has nothing to do").isZero();
    }

    @Test
    @DisplayName("a placement whose character is deleted is reported as a problem of the map")
    void lostPlacementsAreProblems() {
        this.settle();
        final String path = this.project + "/documents/" + this.ids.get("map") + "/problems";
        assertThat(this.http.send("GET", path, null).body()).doesNotContain("missing-target");

        // Others are built on her, so the deletion needs the decision about each of them.
        final Map<String, Object> entry = Map.of("entry", "document", "id", this.ids.get("mira"), "version",
                this.version("mira"));
        final HttpTestClient.Answer asked = this.http.send("POST", this.project + "/entries/deletions",
                HttpTestClient.json(Map.of("entries", List.of(entry))));
        assertThat(asked.status()).as(asked.body()).isEqualTo(409);
        final List<String> users = new ArrayList<>();
        asked.tree().get("documents").get(0).get("holders").forEach(holder -> users.add(holder.get("document")
                .get("id").stringValue()));
        ok(this.http.send("POST", this.project + "/entries/deletions", HttpTestClient.json(Map.of("entries",
                List.of(entry), "confirmedUsers", users))));

        this.settle();
        final HttpTestClient.Answer problems = this.http.send("GET", path, null);
        ok(problems);
        assertThat(problems.body()).contains("missing-target").contains(this.ids.get(".sign"));
    }

    /**
     * Reads what uses a character.
     *
     * @param name the name {@link #fill()} gives the character
     * @return the server's answer
     */
    @NotNull
    private String uses(@NotNull final String name) {
        final HttpTestClient.Answer uses = this.http.send("GET", this.project
                + "/references/uses?kind=core.npc/character&target=" + this.ids.get(name), null);
        ok(uses);
        return uses.body();
    }

    /**
     * Reads a document's version.
     *
     * @param name the name {@link #fill()} gives the document
     * @return the version
     */
    private long version(@NotNull final String name) {
        return this.http.send("GET", this.project + "/documents/" + this.ids.get(name), null).tree().get("summary")
                .get("version").longValue();
    }

    /**
     * Fills the project: at least one document of every type of the core modules, with every field that can name a
     * document, a file or a folder in use.
     */
    private void fill() {
        for (final String name : List.of(".layer", ".gate", ".spawn", ".sign", ".aiko", ".flag", ".part",
                ".activity", ".happy", ".stop", ".plan", ".planset", ".home", ".variant", ".relation", ".gift",
                ".row")) {
            this.ids.put(name, StableIds.next());
        }
        this.ids.put("folder", this.http.send("POST", this.project + "/folders", HttpTestClient.json(
                Map.of("name", "Cast"))).tree().get("id").stringValue());
        this.ids.put("image", this.upload("ground.png"));
        for (final String[] document : new String[][]{{"tiles", "core.map", "tileset", "Tiles"},
                {"map", "core.map", "map", "Village"}, {"hall", "core.map", "map", "Hall"},
                {"maps", "core.map", "world", "Region"}, {"types", "core.map", "types", "Types"},
                {"world", "core.world", "world", "World"}, {"cast", "core.npc", "cast", "Cast"},
                {"rig", "core.npc", "rig", "Villagers"}, {"elder", "core.npc", "archetype", "Elder"},
                {"guard", "core.npc", "archetype", "Guard"}, {"mira", "core.npc", "character", "Mira"},
                {"tom", "core.npc", "character", "Tom"}, {"lone", "core.npc", "character", "Lone"},
                {"lines", "core.translation", "table", "Lines"},
                {"talk", "core.dialog", "dialog", "At the gate"},
                {"gate", "core.cutscene", "scene", "The gate at dusk"},
                {"data", "core.glazz2d", "data-file", "Items"}}) {
            this.ids.put(document[0], this.create(document[1], document[2], document[3]));
        }
        this.change("tiles", """
                {"tileWidth": 16, "tileHeight": 16, "tileCount": 4, "columns": 2,
                 "image": {"source": "ground.png", "file": {"asset": "${image}"}, "width": 32, "height": 32,
                           "variants": []},
                 "properties": [{"name": "start", "value": "${map}#${.spawn}"}],
                 "tiles": [{"id": 1, "type": "door", "probability": 1.0, "properties": [
                              {"name": "opens", "value": "${map}#${.gate}"},
                              {"name": "sound", "type": "file", "value": "ground.png", "file":
                                {"asset": "${image}"}}],
                            "animation": [], "payloads": [${gone}]}]}""");
        this.change("types", """
                {"types": [{"id": 1, "name": "door", "type": "class", "useAs": ["tile", "object"], "members": [
                              {"name": "opens", "type": "string", "value": {"kind": "string",
                                "text": "${map}#${.gate}", "members": [], "items": []}, "unknown": []}],
                            "values": [], "unknown": []}]}""");
        this.change("data", """
                {"text": "{\\"items\\": [{\\"key\\": \\"lamp\\", \\"price\\": 12}]}"}""");
        this.change("world", """
                {"flags": [{"id": "${.flag}", "key": "storm", "description": "", "start": false}]}""");
        this.change("map", """
                {"head": {"nextLayerId": 2, "nextObjectId": 5,
                  "tilesets": [{"firstGid": 1, "source": "Tiles.tsx", "tileset": {"document": "${tiles}"},
                                "tileCount": 4}],
                  "properties": [{"name": "music", "type": "file", "value": "Hall", "document":
                                   {"document": "${hall}"}},
                                 {"name": "cover", "type": "file", "value": "ground.png", "file":
                                   {"asset": "${image}"}},
                                 {"name": "exit", "value": "${map}#${.spawn}"}],
                  "layers": [{"id": "${.layer}", "tmxId": 1, "kind": "OBJECTS", "name": "Places", "className": "",
                    "width": 0, "height": 0, "visible": true, "locked": false, "opacity": 1.0, "offsetX": 0.0,
                    "offsetY": 0.0, "parallaxX": 1.0, "parallaxY": 1.0, "properties": [
                      {"name": "way", "value": "${map}#${.gate}"}], "repeatX": false,
                    "repeatY": false, "layers": []}]},
                 "parts": {"objects/${.layer}/0,0": {
                   "${.spawn}": {"x": 10.0, "y": 10.0, "tmxId": 1, "order": "00000", "name": "Square",
                     "type": "npc_spot", "shape": "point", "payloads": [${gone}]},
                   "${.gate}": {"x": 20.0, "y": 10.0, "tmxId": 2, "order": "00001", "name": "Gate",
                     "type": "passage", "shape": "point", "properties": [
                       {"name": "target", "value": "${map}#${.spawn}"}]},
                   "${.sign}": {"x": 30.0, "y": 10.0, "tmxId": 3, "order": "00002", "name": "Mira",
                     "type": "npc_placement", "shape": "point", "properties": [
                       {"name": "character", "value": "${mira}"}]},
                   "${.aiko}": {"x": 40.0, "y": 10.0, "tmxId": 4, "order": "00003", "name": "Guard",
                     "type": "npc_placement", "shape": "point", "properties": [
                       {"name": "archetype", "value": "${guard}"}]}}}}""");
        this.change("maps", """
                {"maps": [{"fileName": "Village.tmx", "map": {"document": "${map}"}, "x": 0.0, "y": 0.0,
                           "unknown": []}]}""");
        this.change("cast", """
                {"activities": [{"id": "${.activity}", "key": "selling", "name": "Selling"}],
                 "expressions": [{"id": "${.happy}", "key": "happy", "name": "Happy"}]}""");
        this.change("rig", """
                {"slots": [{"key": "body", "name": "Body", "required": true}],
                 "parts": [{"id": "${.part}", "slot": "body", "name": "Body", "sheet": {"asset": "${image}"},
                            "bodyTypes": [], "palettes": []}]}""");
        for (final String person : List.of("mira", "guard", "lone")) {
            this.write(person, "name", person);
            this.write(person, "description", "About " + person);
        }
        final String filled = """
                {"inherits": {"archetype": {"document": "${elder}"}},
                 "aspects": [${gone}],
                 "values": {
                  "homes": [{"id": "${.home}", "when": {"all": []},
                             "at": {"map": {"document": "${map}"}, "object": "${.spawn}"}}],
                  "appearance": {"look": {"layered": {"rig": {"rig": {"document": "${rig}"}}, "bodyType": "adult",
                      "parts": {"body": {"part": {"rig": {"document": "${rig}"}, "part": "${.part}"}}},
                      "locked": false, "recolors": {}}},
                    "variants": [{"id": "${.variant}", "name": "Winter", "when": {"all": []}, "precedence": 1,
                      "weight": 1, "look": {"sheet": {"rig": {"rig": {"document": "${rig}"}},
                                                      "sheet": {"asset": "${image}"}, "recolors": {}}}}]},
                  "portraits": {"${.happy}": {"asset": "${image}", "revision": 1}},
                  "schedule": {"planSets": [{"id": "${.planset}", "name": "Always", "when": {"all": []}, "plans": [
                    {"id": "${.plan}", "name": "Market day", "when": {"term": "core.world/flag", "subject": "here",
                      "params": {"flag": {"world": {"document": "${world}"}, "flag": "${.flag}"}}},
                     "body": {"stops": [{"id": "${.stop}", "at": {"map": {"document": "${map}"},
                        "object": "${.gate}"}, "time": {"arriveBy": 480},
                        "activity": {"cast": {"document": "${cast}"}, "activity": "${.activity}"}}]}}],
                     "onNoPlan": "STAY_HOME"}]},
                  "relations": [{"id": "${.relation}", "other": {"character": {"document": "${tom}"}},
                                 "kind": "friend", "note": ""}]},
                 "fields": {"lore": {"document": "${lines}"}, "voice": {"asset": "${image}"}}}""";
        this.change("mira", filled);
        this.change("guard", filled);
        this.change("tom", """
                {"values": {"schedule": {"planSets": [{"id": "${.planset}", "name": "Always", "when": {"all": []},
                  "plans": [{"id": "${.plan}", "name": "Like Mira", "when": {"all": []}, "body": {"reuse":
                    {"character": {"document": "${mira}"}, "plan": "${.plan}"}}}], "onNoPlan": "STAY_HOME"}]}}}""");
        this.change("lines", """
                {"entries": [{"id": "${.row}", "key": "greeting", "texts": {"en": {"text": "Hello"}},
                              "speakerRef": {"speaker": {"document": "${mira}"}},
                              "contributions": [${gone}]}]}""");
        this.change("talk", """
                {"cast": [{"id": "keeper", "who": {"character": {"document": "${mira}"}}},
                          {"id": "you", "who": {"player": true}},
                          {"id": "both", "who": {"player": true, "character": {"document": "${mira}"}}}],
                 "nodes": [
                  {"id": "hello", "kind": "line", "line": {"speaker": "keeper", "voice": {"asset": "${image}"},
                    "expression": {"cast": {"document": "${cast}"}, "expression": "${.happy}"}}},
                  {"id": "ask", "kind": "choice", "choice": {"answers": [{"id": "yes",
                    "when": {"term": "core.world/flag", "subject": "here", "params": {"flag":
                      {"world": {"document": "${world}"}, "flag": "${.flag}"}}},
                    "effects": [{"set": "flag", "flag": {"world": {"document": "${world}"}, "flag": "${.flag}"},
                      "value": true}]}]}},
                  {"id": "show", "in": {"node": "ask", "outcome": "yes"}, "kind": "call", "waits": true,
                    "scene": {"document": "${hall}"}},
                  {"id": "more", "kind": "contributed", "payload": ${gone}},
                  {"id": "soon", "kind": "call", "scene": {"document": "${hall}"}},
                  {"id": "sing", "kind": "sing", "tune": {"asset": "${image}", "revision": 1},
                    "by": [{"character": {"document": "${mira}"}}]},
                  {"id": "odd", "kind": "choice", "choice": {"answers": [{"id": "Not An Id", "effects": [{"set": "flag",
                    "flag": {"world": {"document": "${world}"}, "flag": "${.flag}"}, "value": true}]}]}}]}""");
        this.change("gate", """
                {"key": "gate", "map": {"document": "${hall}"},
                 "trigger": {"kind": "arrive", "when": {"term": "core.world/flag", "subject": "here", "params": {"flag":
                      {"world": {"document": "${world}"}, "flag": "${.flag}"}}}},
                 "cast": [{"id": "mira", "who": {"character": {"document": "${mira}"}}, "from":
                            {"at": "cell", "map": {"document": "${hall}"}, "x": 4, "y": 5}},
                          {"id": "you", "who": {"player": true}, "from": {"wherever": true}}],
                 "steps": [
                  {"id": "walk", "step": {"$payload": "core.cutscene:walk", "version": 1, "data": {"who": "you",
                    "to": {"at": "cell", "map": {"document": "${hall}"}, "x": 5, "y": 5}}}},
                  {"id": "hello", "step": {"$payload": "core.cutscene:line", "version": 1, "data": {"speaker": "mira",
                    "voice": {"asset": "${image}"},
                    "expression": {"cast": {"document": "${cast}"}, "expression": "${.happy}"}}}},
                  {"id": "ask", "step": {"$payload": "core.cutscene:choice", "version": 1, "data": {"answers": [
                    {"id": "yes", "effects": [{"set": "flag",
                      "flag": {"world": {"document": "${world}"}, "flag": "${.flag}"}, "value": true}]}]}}},
                  {"id": "more", "in": {"step": "ask", "outcome": "yes"}, "step": ${gone}}]}""");
        this.ids.put("table", this.document(this.project, "core.translation", "table", "Characters"));
        this.translate();
        ok(this.http.send("POST", this.project + "/documents/" + this.ids.get("mira") + "/comments",
                HttpTestClient.json(Map.of("body", "Too tall?"))));
    }

    /**
     * Gives the name of the character Mira a German translation, as a translator does in the table.
     */
    private void translate() {
        final String path = this.project + "/documents/" + this.ids.get("table");
        final JsonNode read = this.http.send("GET", path, null).tree();
        final ObjectNode content = (ObjectNode) read.get("content").deepCopy();
        for (final JsonNode entry : content.get("entries")) {
            if (this.ids.get("mira").equals(entry.path("owner").path("document").asString(""))
                    && "name".equals(entry.path("owner").path("slot").asString(""))) {
                ((ObjectNode) entry.get("texts")).set("de", MAPPER.readTree("{\"text\": \"Mira vom Turm\"}"));
            }
        }
        this.put(path, content);
    }

    /**
     * Exports the project and imports the archive on the same server.
     *
     * @return the path of the copy
     */
    @NotNull
    private String copy() {
        return this.load(this.export());
    }

    /**
     * Exports the project.
     *
     * @return the archive
     */
    @NotNull
    private byte[] export() {
        final HttpTestClient.Download exported = this.http.download("POST", this.project + "/export", null);
        assertThat(exported.status()).isEqualTo(200);
        return exported.body();
    }

    /**
     * Imports an archive as a new project.
     *
     * @param archive the archive
     * @return the path of the copy
     */
    @NotNull
    private String load(@NotNull final byte[] archive) {
        final HttpTestClient.Answer imported = this.http.upload("/api/v1/projects/import?name=Copy"
                + RUN.incrementAndGet(), "application/zip", archive);
        ok(imported);
        return imported.location();
    }

    /**
     * Creates a document in the folder Cast.
     *
     * @param module the module
     * @param type   the type
     * @param name   the name
     * @return the document's id
     */
    @NotNull
    private String create(@NotNull final String module, @NotNull final String type, @NotNull final String name) {
        final HttpTestClient.Answer created = this.http.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", module, "type", type, "name", name, "folder",
                        this.ids.get("folder"))));
        ok(created);
        return last(created.location());
    }

    /**
     * Lays fields over a document's content and saves it. A list replaces the list that was there.
     *
     * @param name   the document's name in {@link #ids}
     * @param fields the fields, with {@code ${name}} for an id
     */
    private void change(@NotNull final String name, @NotNull final String fields) {
        String text = fields.replace("${gone}", GONE);
        for (final Map.Entry<String, String> id : this.ids.entrySet()) {
            text = text.replace("${" + id.getKey() + "}", id.getValue());
        }
        final String path = this.project + "/documents/" + this.ids.get(name);
        final ObjectNode content = (ObjectNode) this.http.send("GET", path, null).tree().get("content").deepCopy();
        lay(content, MAPPER.readTree(text));
        this.put(path, content);
    }

    /**
     * Saves a document's whole content.
     *
     * @param path    the document's path
     * @param content the content
     */
    private void put(@NotNull final String path, @NotNull final JsonNode content) {
        final JsonNode summary = this.http.send("GET", path, null).tree().path("summary");
        ok(this.http.send("PUT", path + "/content", HttpTestClient.json(Map.of("content", content, "dataVersion",
                summary.path("dataVersion").intValue(), "version", summary.path("version").longValue()))));
    }

    /**
     * Lays one map over another, map by map.
     *
     * @param under the map that is changed
     * @param over  the fields to set
     */
    private static void lay(@NotNull final ObjectNode under, @NotNull final JsonNode over) {
        over.properties().forEach(field -> {
            if (field.getValue().isObject() && under.get(field.getKey()) instanceof final ObjectNode nested) {
                lay(nested, field.getValue());
            } else {
                under.set(field.getKey(), field.getValue());
            }
        });
    }

    /**
     * Writes a text of a character through the Characters module, which keeps it in a translation table.
     *
     * @param person the character's name in {@link #ids}
     * @param slot   the slot
     * @param text   the text
     */
    private void write(@NotNull final String person, @NotNull final String slot, @NotNull final String text) {
        ok(this.http.send("POST", this.project + "/modules/core.npc/actions/character_text", HttpTestClient.json(
                Map.of("version", 1, "input", Map.of("character", this.ids.get(person), "slot", slot, "text",
                        text)))));
    }

    /**
     * Finds a document of a project.
     *
     * @param project the project's path
     * @param module  the module
     * @param type    the type
     * @param name    the name
     * @return its id
     */
    @NotNull
    private String document(@NotNull final String project, @NotNull final String module, @NotNull final String type,
                            @NotNull final String name) {
        final JsonNode listed = this.http.send("GET", project + "/documents", null).tree();
        for (final JsonNode document : listed) {
            if (module.equals(document.path("module").stringValue())
                    && type.equals(document.path("type").stringValue())
                    && name.equals(document.path("name").stringValue())) {
                return document.path("id").stringValue();
            }
        }
        throw new AssertionError("no " + type + " " + name + " in " + listed);
    }

    /**
     * Returns the row that holds a character's name.
     *
     * @param project the project's path
     * @param person  the character's id
     * @return the only row the character owns for its name
     */
    @NotNull
    private JsonNode owned(@NotNull final String project, @NotNull final String person) {
        final String table = this.document(project, "core.translation", "table", "Characters");
        final ArrayNode entries = (ArrayNode) this.http.send("GET", project + "/documents/" + table, null).tree()
                .get("content").get("entries");
        final List<JsonNode> rows = entries.valueStream()
                .filter(entry -> person.equals(entry.path("owner").path("document").asString(""))
                        && "name".equals(entry.path("owner").path("slot").asString(""))).toList();
        assertThat(rows).as("the rows %s owns for its name in %s", person, entries).hasSize(1);
        return rows.getFirst();
    }

    /**
     * Counts the references the index holds for a project, by kind.
     *
     * @param project the project's path
     * @return the number of references by kind
     */
    @NotNull
    private Map<String, Integer> kinds(@NotNull final String project) {
        final Map<String, Integer> kinds = new TreeMap<>();
        this.jdbc.query("select target_kind from reference where project_id = ?",
                row -> {
                    kinds.merge(row.getString(1), 1, Integer::sum);
                }, UUID.fromString(last(project)));
        return kinds;
    }

    /**
     * Waits until the checks have settled, which write what they found in the background.
     */
    private void settle() {
        try {
            assertThat(this.checks.awaitIdle(Patience.of(Duration.ofSeconds(60))))
                    .as("the checks settle in time").isTrue();
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted while waiting for the checks", interrupted);
        }
    }

    /**
     * Reads every row of every table as text.
     *
     * @return how often each row is there, by the table's name and the row's columns
     */
    @NotNull
    private Map<String, Integer> rows() {
        final List<String> tables = this.jdbc.queryForList("select table_name from information_schema.tables "
                + "where table_schema not in ('information_schema', 'INFORMATION_SCHEMA', 'pg_catalog') "
                + "and table_type in ('BASE TABLE', 'TABLE')", String.class);
        assertThat(tables).as("the tables").hasSizeGreaterThan(20);
        final Map<String, Integer> rows = new HashMap<>();
        this.jdbc.execute((ConnectionCallback<Void>) connection -> {
            for (final String table : tables) {
                try (var statement = connection.createStatement();
                     var result = statement.executeQuery("select * from \"" + table + "\"")) {
                    final int columns = result.getMetaData().getColumnCount();
                    while (result.next()) {
                        final StringBuilder row = new StringBuilder(table).append('|');
                        for (int column = 1; column <= columns; column++) {
                            row.append(result.getMetaData().getColumnName(column).toLowerCase(Locale.ROOT))
                                    .append('=').append(text(result.getObject(column))).append('|');
                        }
                        rows.merge(row.toString(), 1, Integer::sum);
                    }
                }
            }
            return null;
        });
        return rows;
    }

    /**
     * Writes a column's value as text.
     *
     * @param value the value
     * @return the text
     * @throws SQLException if a large text cannot be read
     */
    @NotNull
    private static String text(@Nullable final Object value) throws SQLException {
        return switch (value) {
            case null -> "";
            case final Clob clob -> clob.getSubString(1, Math.toIntExact(clob.length()));
            case final byte[] bytes -> new String(bytes, StandardCharsets.ISO_8859_1);
            default -> value.toString();
        };
    }

    /**
     * Uploads a drawn picture.
     *
     * @param name the file's name
     * @return the file's id
     */
    @NotNull
    private String upload(@NotNull final String name) {
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(String.join("\r\n", "--picture",
                "Content-Disposition: form-data; name=\"file\"; filename=\"" + name + "\"",
                "Content-Type: application/octet-stream", "", "").getBytes(StandardCharsets.UTF_8));
        try {
            ImageIO.write(new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB), "png", body);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        body.writeBytes(String.join("\r\n", "", "--picture--", "").getBytes(StandardCharsets.UTF_8));
        final HttpTestClient.Answer added = this.http.upload(this.project + "/assets",
                "multipart/form-data; boundary=picture", body.toByteArray());
        ok(added);
        return added.tree().path("id").asString();
    }

    /**
     * Asserts that a request was answered with success.
     *
     * @param answer the answer
     */
    private static void ok(@NotNull final HttpTestClient.Answer answer) {
        assertThat(answer.status()).as(answer.body()).isBetween(200, 299);
    }

    /**
     * Returns the last segment of a path.
     *
     * @param path the path
     * @return the id
     */
    @NotNull
    private static String last(@NotNull final String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /**
     * Copies the built module jars into a directory of this test's own, the Glazz2D module beside the others.
     *
     * @return the directory
     */
    @NotNull
    private static Path modulesDirectory() {
        final Path built = Path.of(Objects.requireNonNull(System.getProperty("parison.test.modules"),
                "the build sets parison.test.modules"));
        final Path engine = Path.of(Objects.requireNonNull(System.getProperty("parison.test.engine.modules"),
                "the build sets parison.test.engine.modules"));
        final Path directory = Path.of("target", "import-identity-modules-"
                + System.getProperty("parison.test.fork", "0"));
        try {
            Files.createDirectories(directory);
            for (final String jar : List.of("parison-module-translation.jar", "parison-module-map.jar",
                    "parison-module-world.jar", "parison-module-npc.jar", "parison-module-dialog.jar",
                    "parison-module-cutscene.jar")) {
                Files.copy(built.resolve(jar), directory.resolve(jar), StandardCopyOption.REPLACE_EXISTING);
            }
            Files.copy(engine.resolve("parison-module-glazz2d.jar"), directory.resolve("parison-module-glazz2d.jar"),
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return directory;
    }
}
