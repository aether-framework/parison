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

package de.splatgames.parison.server.content.document.release;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that no character loses what it inherits: an archetype in use is deleted only by a person who saw and
 * confirmed every character built on it, each of those then holds what it was given, and the undo takes exactly that
 * back.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:helddocuments;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class HeldDocumentsTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Creates documents with given content, as an accepted suggestion and an agent do.
     */
    @Autowired
    private DocumentService documents;

    /**
     * Finds the person who creates them.
     */
    @Autowired
    private UserRepository users;

    /**
     * The administrator, who creates the people of a test.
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
     * Creates a project with the Characters module and the modules it needs.
     */
    @BeforeEach
    void createProject() {
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = this.admin.createUser(this.port, "olga" + UUID.randomUUID().toString().substring(0, 6));
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Cast")))
                .location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc")) {
            final HttpTestClient.Answer enabled = this.owner.send("PUT", this.project + "/modules/" + module, null);
            assertThat(enabled.status()).as(module + ": " + enabled.body()).isLessThan(300);
        }
    }

    @Test
    @DisplayName("an archetype in use is not deleted on any path, and the refusal names the characters")
    void refusesByName() {
        final String elder = this.create("archetype", "Elder", null);
        final String mira = this.create("character", "Mira", null);
        this.set(mira, elder, null);
        this.set(elder, null, 1.5);

        final List<HttpTestClient.Answer> refused = List.of(this.delete(this.owner, null, elder),
                this.owner.send("DELETE", this.project + "/documents/" + elder + "?version=" + this.version(elder),
                        null),
                this.owner.send("POST", this.project + "/modules/core.npc/actions/character_trash",
                        HttpTestClient.json(Map.of("version", 1, "input", Map.of("character", elder, "version",
                                this.version(elder))))));

        for (final HttpTestClient.Answer answer : refused) {
            assertThat(answer.status()).as(answer.body()).isEqualTo(409);
            assertThat(answer.body()).contains("Elder", "Mira");
        }
        final JsonNode problem = refused.getFirst().tree();
        assertThat(problem.get("type").stringValue()).isEqualTo("urn:parison:problem:document-in-use");
        final JsonNode held = problem.get("documents").get(0);
        assertThat(held.get("id").stringValue()).isEqualTo(elder);
        assertThat(held.get("others").booleanValue()).isFalse();
        assertThat(held.get("holders")).hasSize(1);
        assertThat(held.get("holders").get(0).get("document").get("name").stringValue()).isEqualTo("Mira");
        assertThat(held.get("holders").get(0).get("outcome").stringValue()).isEqualTo("KEEPS");
        assertThat(this.exists(elder)).isTrue();
        // Together with every character built on it, nothing is lost and nothing is asked.
        assertThat(this.delete(this.owner, null, elder, mira).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a confirmed deletion leaves each character with what it had, texts included, and the undo ends that")
    void keepsAndUndoes() {
        final String ancestor = this.create("archetype", "Villager", null);
        final String elder = this.create("archetype", "Elder", null);
        final String mira = this.create("character", "Mira", null);
        this.set(ancestor, null, 1.5);
        this.set(elder, ancestor, null);
        this.text(elder, "Old one");
        this.set(mira, elder, null);
        final JsonNode before = this.content(mira);
        final JsonNode table = this.table();

        final HttpTestClient.Answer deleted = this.delete(this.owner, List.of(mira), elder);

        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final JsonNode kept = this.content(mira);
        assertThat(this.parent(mira)).as("the archetype that stays").isEqualTo(ancestor);
        assertThat(kept.get("values").has("walkSpeed")).as("still follows it").isFalse();
        final String row = kept.get("values").get("name").get("entry").stringValue();
        assertThat(row).isNotEqualTo(this.row("Old one", elder).get("id").stringValue());
        assertThat(this.row("Old one", mira).get("id").stringValue()).isEqualTo(row);

        this.undo(deleted);
        assertThat(this.content(mira)).isEqualTo(before);
        assertThat(this.table()).isEqualTo(table);
        assertThat(this.delete(this.owner, null, elder).status()).as("in use again").isEqualTo(409);
        assertThat(this.delete(this.owner, List.of(mira), elder).status()).as("a second time").isEqualTo(200);
        assertThat(this.row("Old one", mira).get("owner").has("aside")).isFalse();
    }

    @Test
    @DisplayName("a character that starts to inherit after the question is asked about first")
    void asksAgainForANewcomer() {
        final String elder = this.create("archetype", "Elder", null);
        final String mira = this.create("character", "Mira", null);
        final String tom = this.create("character", "Tom", null);
        this.set(elder, null, 2.0);
        this.set(mira, elder, null);
        assertThat(this.delete(this.owner, null, elder).body()).contains("Mira").doesNotContain("Tom");
        this.set(tom, elder, null);

        final HttpTestClient.Answer stale = this.delete(this.owner, List.of(mira), elder);

        assertThat(stale.status()).isEqualTo(409);
        assertThat(stale.body()).contains("Mira", "Tom");
        assertThat(this.parent(mira)).isEqualTo(elder);
        assertThat(this.delete(this.owner, List.of(mira, tom), elder).status()).isEqualTo(200);
        assertThat(this.speed(tom)).isEqualTo(2.0);
        assertThat(this.speed(mira)).isEqualTo(2.0);
    }

    @Test
    @DisplayName("the undo keeps what somebody changed in a character since, and gives back everything else")
    void undoKeepsLaterWork() {
        final String elder = this.create("archetype", "Elder", null);
        final String mira = this.create("character", "Mira", null);
        final String tom = this.create("character", "Tom", null);
        this.set(elder, null, 2.0);
        this.text(elder, "Old one");
        this.set(mira, elder, null);
        this.set(tom, elder, null);
        final HttpTestClient.Answer deleted = this.delete(this.owner, List.of(mira, tom), elder);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        this.set(mira, null, 3.5);
        this.text(mira, "Mira herself");

        this.undo(deleted);

        assertThat(this.speed(mira)).isEqualTo(3.5);
        assertThat(this.row("Mira herself", mira).get("id").stringValue()).isEqualTo(this.content(mira)
                .get("values").get("name").get("entry").stringValue());
        assertThat(this.parent(mira)).isEqualTo(elder);
        assertThat(this.parent(tom)).isEqualTo(elder);
        assertThat(this.content(tom).get("values").has("walkSpeed")).isFalse();
    }

    @Test
    @DisplayName("characters the person cannot see refuse the deletion without their names or their number")
    void hiddenCharactersAreNotNamed() {
        final String name = "tomas" + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient editor = this.admin.createUser(this.port, name);
        assertThat(this.owner.send("PUT", this.project + "/members/" + name,
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        final String secret = this.folder("Secret");
        final String elder = this.create("archetype", "Elder", null);
        final String mira = this.create("character", "Mira", null);
        final String hidden = this.create("character", "Traitor", secret);
        this.set(mira, elder, null);
        this.set(hidden, elder, null);
        final String access = this.project + "/folders/" + secret + "/access";
        final HttpTestClient.Answer limited = this.owner.send("PUT", access, HttpTestClient.json(body("view",
                Map.of("restricted", true, "people", List.of()), "change", null, "version",
                this.owner.send("GET", access, null).tree().get("folder").get("version").longValue())));
        assertThat(limited.status()).as(limited.body()).isLessThan(300);
        assertThat(editor.send("GET", this.project + "/documents/" + hidden, null).status()).isEqualTo(404);

        for (final List<String> confirmed : List.of(List.<String>of(), List.of(mira), List.of(mira, hidden))) {
            final HttpTestClient.Answer refused = this.delete(editor, confirmed, elder);
            assertThat(refused.status()).as(refused.body()).isEqualTo(409);
            assertThat(refused.body()).contains("Mira").doesNotContain("Traitor", hidden, "Secret");
            assertThat(refused.tree().get("documents").get(0).get("others").booleanValue()).isTrue();
        }
        assertThat(this.parent(hidden)).isEqualTo(elder);
    }

    @Test
    @DisplayName("who could delete an archetype is told that hidden characters use it, and nobody else is")
    void hiddenUseIsToldBeforeDeleting() {
        final String suffix = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient editor = this.admin.createUser(this.port, "tomas" + suffix);
        final HttpTestClient reader = this.admin.createUser(this.port, "ida" + suffix);
        for (final Map.Entry<String, String> member : Map.of("tomas", "EDITOR", "ida", "VIEWER").entrySet()) {
            assertThat(this.owner.send("PUT", this.project + "/members/" + member.getKey() + suffix,
                    HttpTestClient.json(Map.of("role", member.getValue()))).status()).isEqualTo(200);
        }
        final String secret = this.folder("Secret");
        final String elder = this.create("archetype", "Elder", null);
        final String unused = this.create("archetype", "Unused", null);
        final String veiled = this.create("archetype", "Veiled", secret);
        final String traitor = this.create("character", "Traitor", secret);
        final String spy = this.create("character", "Spy", secret);
        this.set(traitor, elder, null);
        this.set(spy, veiled, null);
        final String access = this.project + "/folders/" + secret + "/access";
        final HttpTestClient.Answer limited = this.owner.send("PUT", access, HttpTestClient.json(body("view",
                Map.of("restricted", true, "people", List.of()), "change", null, "version",
                this.owner.send("GET", access, null).tree().get("folder").get("version").longValue())));
        assertThat(limited.status()).as(limited.body()).isLessThan(300);
        final String uses = this.project + "/references/uses?kind=core.npc/archetype&target=";

        final HttpTestClient.Answer told = editor.send("GET", uses + elder, null);

        assertThat(told.tree().get("inUse").booleanValue()).as(told.body()).isTrue();
        assertThat(told.tree().get("documents").size()).isZero();
        assertThat(told.body()).doesNotContain("Traitor", traitor);
        assertThat(this.delete(editor, List.of(), elder).status()).isEqualTo(409);
        final JsonNode nothing = editor.send("GET", uses + unused, null).tree();
        assertThat(nothing.get("inUse").booleanValue()).isFalse();
        assertThat(editor.send("GET", uses + veiled, null).tree()).as("a hidden target").isEqualTo(nothing);
        assertThat(reader.send("GET", uses + elder, null).tree()).as("who may only read").isEqualTo(nothing);
        assertThat(this.owner.send("GET", uses + elder, null).tree().get("documents").size()).isEqualTo(1);
    }

    @Test
    @DisplayName("a folder with an archetype in use is refused, and is deleted as an entry once confirmed")
    void folders() {
        final String folder = this.folder("Kinds");
        final String elder = this.create("archetype", "Elder", folder);
        final String mira = this.create("character", "Mira", null);
        this.set(elder, null, 2.0);
        this.set(mira, elder, null);
        assertThat(this.owner.send("DELETE", this.project + "/folders/" + folder + "?mode=EVERYTHING&version=0", null)
                .body()).contains("urn:parison:problem:document-in-use", "Mira");
        final Map<String, Object> entry = Map.of("entry", "folder", "id", folder, "version", 0);

        final HttpTestClient.Answer deleted = this.owner.send("POST", this.project + "/entries/deletions",
                HttpTestClient.json(Map.of("entries", List.of(entry), "confirmedUsers", List.of(mira))));

        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        assertThat(this.speed(mira)).isEqualTo(2.0);
        this.undo(deleted);
        assertThat(this.parent(mira)).isEqualTo(elder);
        assertThat(this.content(mira).get("values").has("walkSpeed")).isFalse();
    }

    @Test
    @DisplayName("a character that comes back from the trash after its archetype went there keeps what it was given")
    void comesBackWhole() {
        final String elder = this.create("archetype", "Elder", null);
        final String mira = this.create("character", "Mira", null);
        this.set(elder, null, 2.0);
        this.text(elder, "Old one");
        this.set(mira, elder, null);
        final HttpTestClient.Answer character = this.delete(this.owner, null, mira);
        final HttpTestClient.Answer archetype = this.delete(this.owner, null, elder);
        assertThat(archetype.status()).as(archetype.body()).isEqualTo(200);

        final JsonNode undone = this.undo(character);

        assertThat(undone.get("kept").intValue()).isEqualTo(1);
        assertThat(this.speed(mira)).isEqualTo(2.0);
        assertThat(this.row("Old one", mira)).isNotNull();
        this.undo(archetype);
        assertThat(this.parent(mira)).isEqualTo(elder);
        assertThat(this.content(mira).get("values").has("walkSpeed")).isFalse();
    }

    @Test
    @DisplayName("texts in every language and the project's own fields stay with the character, and the undo ends that")
    void keepsLanguagesAndFields() {
        final String elder = this.create("archetype", "Elder", null);
        final String mira = this.create("character", "Mira", null);
        this.text(elder, "Old one");
        final HttpTestClient.Answer languages = this.owner.send("PUT", this.project + "/languages", HttpTestClient.json(
                Map.of("source", "en", "languages", List.of("en", "de", "ja"), "version", 0)));
        assertThat(languages.status()).as(languages.body()).isEqualTo(200);
        this.translate("Old one", elder, "de", "Alter");
        this.translate("Old one", elder, "ja", "\u8001\u4eba");
        final ObjectNode content = (ObjectNode) this.content(elder).deepCopy();
        content.putObject("fields").put("voice", "deep").put("age", 81);
        assertThat(this.save(elder, content).status()).isEqualTo(200);
        this.set(mira, elder, null);
        final JsonNode before = this.content(mira);

        final HttpTestClient.Answer deleted = this.delete(this.owner, List.of(mira), elder);

        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final JsonNode texts = this.row("Old one", mira).get("texts");
        assertThat(texts.get("de").get("text").stringValue()).isEqualTo("Alter");
        assertThat(texts.get("ja").get("text").stringValue()).isEqualTo("\u8001\u4eba");
        assertThat(this.content(mira).get("fields")).isEqualTo(content.get("fields"));
        this.undo(deleted);
        assertThat(this.content(mira)).isEqualTo(before);
    }

    @Test
    @DisplayName("a character the person sees but may not change keeps the archetype from going, confirmed or not")
    void lockedCharacters() {
        final String name = "tomas" + UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient editor = this.admin.createUser(this.port, name);
        assertThat(this.owner.send("PUT", this.project + "/members/" + name,
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        final String court = this.folder("Court");
        final String elder = this.create("archetype", "Elder", null);
        final String queen = this.create("character", "Queen", court);
        this.set(elder, null, 2.0);
        this.set(queen, elder, null);
        final String access = this.project + "/folders/" + court + "/access";
        final HttpTestClient.Answer limited = this.owner.send("PUT", access, HttpTestClient.json(body("view", null,
                "change", Map.of("restricted", true, "people", List.of()), "version",
                this.owner.send("GET", access, null).tree().get("folder").get("version").longValue())));
        assertThat(limited.status()).as(limited.body()).isLessThan(300);

        for (final List<String> confirmed : List.of(List.<String>of(), List.of(queen))) {
            final HttpTestClient.Answer refused = this.delete(editor, confirmed, elder);
            assertThat(refused.status()).as(refused.body()).isEqualTo(409);
            final JsonNode holder = refused.tree().get("documents").get(0).get("holders").get(0);
            assertThat(holder.get("document").get("name").stringValue()).isEqualTo("Queen");
            assertThat(holder.get("outcome").stringValue()).isEqualTo("LOCKED");
        }
        assertThat(this.parent(queen)).isEqualTo(elder);
        assertThat(this.delete(this.owner, List.of(queen), elder).status()).as("who may change her").isEqualTo(200);
        assertThat(this.speed(queen)).isEqualTo(2.0);
    }

    @Test
    @DisplayName("a map that places an archetype is named as losing it, stays as it is once confirmed, and is whole "
            + "again after the undo")
    void maps() {
        final String elder = this.create("archetype", "Elder", null);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body("module", "core.map", "type", "map", "name", "Village", "folder", null)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String map = created.tree().get("summary").get("id").stringValue();
        final String layer = StableIds.next();
        final ObjectNode content = (ObjectNode) this.content(map).deepCopy();
        final ObjectNode head = (ObjectNode) content.get("head");
        head.put("nextLayerId", 2).put("nextObjectId", 2);
        final ObjectNode places = JsonNodeFactory.instance.objectNode();
        places.put("id", layer).put("tmxId", 1).put("kind", "OBJECTS").put("name", "Places").put("className", "")
                .put("width", 0).put("height", 0).put("visible", true).put("locked", false).put("opacity", 1.0)
                .put("offsetX", 0.0).put("offsetY", 0.0).put("parallaxX", 1.0).put("parallaxY", 1.0)
                .put("repeatX", false).put("repeatY", false);
        places.putArray("properties");
        places.putArray("layers");
        head.putArray("layers").add(places);
        final ObjectNode placement = content.putObject("parts").putObject("objects/" + layer + "/0,0")
                .putObject(StableIds.next());
        placement.put("x", 30.0).put("y", 10.0).put("tmxId", 1).put("order", "00000").put("name", "Elder")
                .put("type", "npc_placement").put("shape", "point").putArray("properties").addObject()
                .put("name", "archetype").put("value", elder);
        final HttpTestClient.Answer placed = this.save(map, content);
        assertThat(placed.status()).as(placed.body()).isEqualTo(200);
        final JsonNode before = this.content(map);

        final HttpTestClient.Answer refused = this.delete(this.owner, null, elder);

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        final JsonNode holder = refused.tree().get("documents").get(0).get("holders").get(0);
        assertThat(holder.get("document").get("name").stringValue()).isEqualTo("Village");
        assertThat(holder.get("outcome").stringValue()).isEqualTo("LOSES");
        final HttpTestClient.Answer deleted = this.delete(this.owner, List.of(map), elder);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        assertThat(this.content(map)).as("the placement stays, for the undo").isEqualTo(before);
        this.undo(deleted);
        assertThat(this.delete(this.owner, null, elder).status()).as("placed again").isEqualTo(409);
    }

    @Test
    @DisplayName("texts whose table is in the trash refuse the deletion with a reason, and it goes through once the "
            + "table is back")
    void textsInTheTrash() {
        final String elder = this.create("archetype", "Elder", null);
        final String mira = this.create("character", "Mira", null);
        this.text(elder, "Old one");
        this.set(mira, elder, null);
        final HttpTestClient.Answer table = this.delete(this.owner, null, this.tableId());
        assertThat(table.status()).as(table.body()).isEqualTo(200);

        final HttpTestClient.Answer refused = this.delete(this.owner, List.of(mira), elder);

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.tree().get("reason").stringValue()).isEqualTo("texts-in-trash");
        assertThat(refused.tree().get("documents")).isEmpty();
        assertThat(refused.body()).contains("undo the deletion").doesNotContain("Exception");
        assertThat(this.parent(mira)).isEqualTo(elder);
        this.undo(table);
        assertThat(this.delete(this.owner, List.of(mira), elder).status()).isEqualTo(200);
        assertThat(this.row("Old one", mira)).isNotNull();
    }

    @Test
    @DisplayName("a save that builds a character on an archetype deleted meanwhile is refused and changes nothing, "
            + "as is the return of an older version")
    void savesOnADeletedArchetype() {
        final String elder = this.create("archetype", "Elder", null);
        final String mira = this.create("character", "Mira", null);
        this.set(elder, null, 2.0);
        this.set(mira, elder, null);
        final JsonNode older = this.content(mira);
        final HttpTestClient.Answer deleted = this.delete(this.owner, List.of(mira), elder);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final JsonNode kept = this.content(mira);

        final HttpTestClient.Answer refused = this.save(mira, older);

        assertThat(refused.status()).as(refused.body()).isEqualTo(422);
        assertThat(refused.body()).contains("deleted in the meantime").doesNotContain("Elder", elder);
        assertThat(this.content(mira)).isEqualTo(kept);
        this.set(mira, null, 3.0);
        this.undo(deleted);
        assertThat(this.save(mira, older).status()).as("the archetype is back").isEqualTo(200);
        assertThat(this.parent(mira)).isEqualTo(elder);
    }

    @Test
    @DisplayName("a character never saved since it was created is not trashed with its texts, and the refusal says "
            + "what to do instead")
    void trashesNothingNeverSaved() {
        final String mira = this.create("character", "Mira", null);
        assertThat(this.version(mira)).isZero();

        final HttpTestClient.Answer refused = this.owner.send("POST", this.project
                + "/modules/core.npc/actions/character_trash", HttpTestClient.json(Map.of("version", 1, "input",
                Map.of("character", mira, "version", 0))));

        assertThat(refused.status()).as(refused.body()).isEqualTo(422);
        assertThat(refused.body()).contains("Mira", "never been changed", "project tree", "Nothing was changed")
                .doesNotContain("Exception");
        assertThat(this.exists(mira)).isTrue();
        assertThat(this.owner.send("DELETE", this.project + "/documents/" + mira + "?version=0", null).status())
                .as("from the project tree").isLessThan(300);
        assertThat(this.exists(mira)).isFalse();
    }

    @Test
    @DisplayName("a new character that comes with an archetype deleted meanwhile, as an accepted suggestion brings it, "
            + "is refused and not stored, and goes through once the archetype is back")
    void createsOnADeletedArchetype() {
        final String elder = this.create("archetype", "Elder", null);
        final String mira = this.create("character", "Mira", null);
        this.set(mira, elder, null);
        final ObjectNode built = (ObjectNode) this.content(mira).deepCopy();
        // A key stays with the character that had it, also in the trash.
        built.put("key", "character_tom");
        final int dataVersion = this.read(mira).get("summary").get("dataVersion").intValue();
        assertThat(this.delete(this.owner, null, mira).status()).isEqualTo(200);
        final HttpTestClient.Answer deleted = this.delete(this.owner, null, elder);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        final UUID projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
        final UserEntity person = this.users.findByUsername("admin").orElseThrow();
        final UUID tom = UUID.fromString(StableIds.next());

        final ApiException refused = catchThrowableOfType(ApiException.class, () -> this.documents.createWithContent(
                projectId, tom, null, "core.npc", "character", "Tom", dataVersion, built, person));

        assertThat(refused).as("refused").isNotNull();
        assertThat(refused.status()).as(refused.getMessage()).isEqualTo(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(refused).hasMessageContaining("deleted in the meantime").hasMessageNotContaining("Elder");
        assertThat(this.exists(tom.toString())).isFalse();
        this.undo(deleted);
        this.documents.createWithContent(projectId, tom, null, "core.npc", "character", "Tom", dataVersion, built,
                person);
        assertThat(this.parent(tom.toString())).isEqualTo(elder);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a deletion and a save at the same time leave no character built on a deleted archetype, and each is "
            + "done or refused")
    void twoAtOnce(final long seed) throws InterruptedException {
        final Random random = new Random(seed);
        for (int round = 0; round < 6; round++) {
            final String elder = this.create("archetype", "Elder " + round, null);
            final String mira = this.create("character", "Mira " + round, null);
            final String tom = this.create("character", "Tom " + round, null);
            this.set(elder, null, 2.0);
            this.set(mira, elder, null);
            final ObjectNode joining = (ObjectNode) this.content(tom).deepCopy();
            joining.putObject("inherits").putObject("archetype").put("document", elder);
            final ObjectNode renamed = (ObjectNode) this.content(mira).deepCopy();
            renamed.putObject("fields").put("voice", "deep");
            final long wait = random.nextInt(12);

            final List<HttpTestClient.Answer> answers = together(() -> {
                pause(wait);
                return this.delete(this.owner, List.of(mira), elder);
            }, () -> this.save(tom, joining), () -> this.save(mira, renamed));

            final String when = "seed " + seed + " round " + round + " " + answers.stream()
                    .map(answer -> answer.status() + " " + answer.body()).toList();
            assertThat(answers).as(when).allSatisfy(answer -> assertThat(answer.status())
                    .isIn(200, 409, 422, 429));
            for (final String id : List.of(mira, tom)) {
                final String parent = this.parent(id);
                assertThat(parent == null || this.exists(parent)).as(when).isTrue();
            }
            assertThat(this.effective(mira)).as(when).startsWith("2.0 ");
            if (answers.get(1).status() == 200) {
                assertThat(this.effective(tom)).as(when).startsWith("2.0 ");
            }
            if (answers.get(2).status() == 200) {
                assertThat(this.content(mira).get("fields").path("voice").asString("")).as(when).isEqualTo("deep");
            }
        }
    }

    @Test
    @DisplayName("two characters that start to reuse each other's plans at the same time are each stored or told to "
            + "try again")
    void crosswiseAtOnce() throws InterruptedException {
        final String mira = this.create("character", "Mira", null);
        final String tom = this.create("character", "Tom", null);
        final String plan = StableIds.next();
        for (int round = 0; round < 12; round++) {
            assertThat(this.save(mira, this.planned(mira, plan, null)).status()).isEqualTo(200);
            assertThat(this.save(tom, this.planned(tom, plan, null)).status()).isEqualTo(200);
            final JsonNode first = this.planned(mira, plan, tom);
            final JsonNode second = this.planned(tom, plan, mira);

            final List<HttpTestClient.Answer> answers = together(() -> this.save(mira, first),
                    () -> this.save(tom, second));

            for (int index = 0; index < 2; index++) {
                final HttpTestClient.Answer answer = answers.get(index);
                assertThat(answer.status()).as(answer.body()).isIn(200, 409, 429);
                final JsonNode sent = index == 0 ? first : second;
                final String id = index == 0 ? mira : tom;
                if (answer.status() != 200) {
                    final HttpTestClient.Answer again = this.save(id, sent);
                    assertThat(again.status()).as("a second attempt after " + answer.body() + ": " + again.body())
                            .isEqualTo(200);
                }
                assertThat(this.content(id).get("values").get("schedule"))
                        .isEqualTo(sent.get("values").get("schedule"));
            }
        }
    }

    /**
     * Returns a character's content with a plan of its own, and one that reuses the plan of another character.
     *
     * @param id    the character
     * @param plan  the id of the own plan of every character
     * @param other the other character, or {@code null} for the own plan alone
     * @return the content
     */
    @NotNull
    private JsonNode planned(@NotNull final String id, @NotNull final String plan, @Nullable final String other) {
        final ObjectNode content = (ObjectNode) this.content(id).deepCopy();
        final ObjectNode set = ((ObjectNode) content.get("values")).putObject("schedule").putArray("planSets")
                .addObject();
        set.put("id", plan).put("name", "Always").put("onNoPlan", "STAY_HOME");
        set.putObject("when").putArray("all");
        final ArrayNode plans = set.putArray("plans");
        final ObjectNode own = plans.addObject();
        own.put("id", plan).put("name", "Own");
        own.putObject("when").putArray("all");
        own.putObject("body").putArray("stops");
        if (other != null) {
            final ObjectNode reusing = plans.addObject();
            reusing.put("id", StableIds.next()).put("name", "Like the other");
            reusing.putObject("when").putArray("all");
            final ObjectNode reuse = reusing.putObject("body").putObject("reuse");
            reuse.putObject("character").put("document", other);
            reuse.put("plan", plan);
        }
        return content;
    }

    /**
     * Sends requests at the same time.
     *
     * @param requests the requests
     * @return their answers, in the order of the requests
     * @throws InterruptedException if the test is interrupted
     */
    @NotNull
    @SafeVarargs
    private static List<HttpTestClient.Answer> together(
            @NotNull final Callable<HttpTestClient.Answer>... requests) throws InterruptedException {
        final CyclicBarrier start = new CyclicBarrier(requests.length);
        final ExecutorService threads = Executors.newFixedThreadPool(requests.length);
        try {
            final List<Future<HttpTestClient.Answer>> sent = new ArrayList<>();
            for (final Callable<HttpTestClient.Answer> request : requests) {
                sent.add(threads.submit(() -> {
                    start.await(Patience.seconds(30), TimeUnit.SECONDS);
                    return request.call();
                }));
            }
            final List<HttpTestClient.Answer> answers = new ArrayList<>();
            for (final Future<HttpTestClient.Answer> answer : sent) {
                answers.add(answer.get(Patience.seconds(60), TimeUnit.SECONDS));
            }
            return answers;
        } catch (final ExecutionException | TimeoutException failed) {
            throw new AssertionError("a request was not answered", failed);
        } finally {
            threads.shutdownNow();
        }
    }

    /**
     * Waits a moment, so requests meet in different places.
     *
     * @param millis how long
     * @throws InterruptedException if the test is interrupted
     */
    private static void pause(final long millis) throws InterruptedException {
        if (millis > 0) {
            TimeUnit.MILLISECONDS.sleep(millis);
        }
    }

    /**
     * Lists the seeds of the model test.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(3, 3, 11, 23, 42, 57, 71, 88, 97);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("whatever is deleted and undone in whatever order, no live character ever walks or is named otherwise")
    void nothingIsEverLost(final long seed) {
        final Random random = new Random(seed);
        final List<String> archetypes = new ArrayList<>();
        final Map<String, String> originals = new LinkedHashMap<>();
        for (int index = 0; index < 5; index++) {
            final String id = this.create("archetype", "Kind " + index, null);
            this.set(id, index == 0 || random.nextInt(4) == 0 ? null : archetypes.get(random.nextInt(index)),
                    index == 0 || random.nextBoolean() ? 1.0 + index : null);
            if (index == 0 || random.nextBoolean()) {
                this.text(id, "Kind name " + index);
            }
            archetypes.add(id);
        }
        final List<String> all = new ArrayList<>(archetypes);
        for (int index = 0; index < 4; index++) {
            final String id = this.create("character", "Person " + index, null);
            this.set(id, archetypes.get(random.nextInt(archetypes.size())), null);
            all.add(id);
        }
        all.forEach(id -> originals.put(id, this.effective(id)));
        final Map<String, JsonNode> contents = new HashMap<>();
        all.forEach(id -> contents.put(id, this.content(id)));
        final List<HttpTestClient.Answer> deletions = new ArrayList<>();
        final Set<String> gone = new HashSet<>();
        final Map<HttpTestClient.Answer, Set<String>> taken = new HashMap<>();

        for (int step = 0; step < 14; step++) {
            final List<String> live = all.stream().filter(id -> !gone.contains(id)).toList();
            if (!deletions.isEmpty() && (live.size() < 3 || random.nextInt(3) == 0)) {
                final HttpTestClient.Answer undone = deletions.remove(random.nextInt(deletions.size()));
                this.undo(undone);
                gone.removeAll(taken.get(undone));
            } else {
                final Set<String> chosen = new HashSet<>();
                for (int index = 0; index <= random.nextInt(2); index++) {
                    chosen.add(live.get(random.nextInt(live.size())));
                }
                final String[] ids = chosen.toArray(String[]::new);
                HttpTestClient.Answer answer = this.delete(this.owner, null, ids);
                if (answer.status() == 409) {
                    final List<String> named = new ArrayList<>();
                    answer.tree().get("documents").forEach(held -> held.get("holders").forEach(holder ->
                            named.add(holder.get("document").get("id").stringValue())));
                    answer = this.delete(this.owner, named, ids);
                }
                assertThat(answer.status()).as("seed " + seed + " step " + step + ": " + answer.body())
                        .isEqualTo(200);
                deletions.add(answer);
                taken.put(answer, chosen);
                gone.addAll(chosen);
            }
            for (final String id : all) {
                if (!gone.contains(id)) {
                    assertThat(this.effective(id)).as("seed " + seed + " step " + step + " " + id)
                            .isEqualTo(originals.get(id));
                }
            }
        }
        // Undone in the reverse order of the deletions, everything is what it was before.
        while (!deletions.isEmpty()) {
            this.undo(deletions.removeLast());
        }
        for (final String id : all) {
            assertThat(this.effective(id)).as("seed " + seed + " in the end " + id).isEqualTo(originals.get(id));
        }
    }

    /**
     * Returns how fast a document walks and what it is called, after inheritance.
     *
     * @param id the document id
     * @return the speed and the name
     */
    @NotNull
    private String effective(@NotNull final String id) {
        Double speed = null;
        String name = null;
        String current = id;
        while (current != null && (speed == null || name == null)) {
            final JsonNode content = this.content(current);
            final JsonNode values = content.get("values");
            if (speed == null && values.has("walkSpeed")) {
                speed = values.get("walkSpeed").doubleValue();
            }
            if (name == null && values.has("name")) {
                final String row = values.get("name").get("entry").stringValue();
                for (final JsonNode entry : this.table().get("entries")) {
                    if (entry.get("id").stringValue().equals(row)) {
                        name = entry.get("texts").get("en").get("text").stringValue();
                    }
                }
                assertThat(name).as("the text of " + current).isNotNull();
            }
            current = parentOf(content);
        }
        return speed + " " + name;
    }

    /**
     * Returns how fast a document walks by its own value.
     *
     * @param id the document id
     * @return the speed
     */
    private double speed(@NotNull final String id) {
        return this.content(id).get("values").path("walkSpeed").asDouble(-1);
    }

    /**
     * Returns the archetype a content names.
     *
     * @param content the content
     * @return the archetype's id, or {@code null} for none
     */
    @Nullable
    private static String parentOf(@NotNull final JsonNode content) {
        final JsonNode parent = content.path("inherits").path("archetype").path("document");
        return parent.isString() ? parent.stringValue() : null;
    }

    /**
     * Returns the archetype a document inherits from.
     *
     * @param id the document id
     * @return the archetype's id, or {@code null} for none
     */
    @Nullable
    private String parent(@NotNull final String id) {
        return parentOf(this.content(id));
    }

    /**
     * Creates a document of the Characters module.
     *
     * @param type   the type
     * @param name   the name
     * @param folder the folder id, or {@code null} for the top
     * @return the id
     */
    @NotNull
    private String create(@NotNull final String type, @NotNull final String name, @Nullable final String folder) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body("module", "core.npc", "type", type, "name", name, "folder", folder)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("summary").get("id").stringValue();
    }

    /**
     * Creates a folder at the top.
     *
     * @param name the name
     * @return the id
     */
    @NotNull
    private String folder(@NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(body("name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("id").stringValue();
    }

    /**
     * Saves a character or archetype with another archetype or speed.
     *
     * @param id       the document id
     * @param inherits the archetype it inherits from, or {@code null} to leave that as it is
     * @param speed    its own speed, or {@code null} to leave that as it is
     */
    private void set(@NotNull final String id, @Nullable final String inherits, @Nullable final Double speed) {
        final JsonNode read = this.read(id);
        final ObjectNode content = (ObjectNode) read.get("content").deepCopy();
        if (inherits != null) {
            content.putObject("inherits").putObject("archetype").put("document", inherits);
        }
        if (speed != null) {
            ((ObjectNode) content.get("values")).put("walkSpeed", speed);
        }
        final HttpTestClient.Answer saved = this.save(id, content);
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Saves a document's content over its current version.
     *
     * @param id      the document id
     * @param content the content
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer save(@NotNull final String id, @NotNull final JsonNode content) {
        final HttpTestClient.Answer read = this.owner.send("GET", this.project + "/documents/" + id, null);
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        final JsonNode summary = read.tree().get("summary");
        return this.owner.send("PUT", this.project + "/documents/" + id + "/content", HttpTestClient.json(Map.of(
                "dataVersion", summary.get("dataVersion").intValue(), "content", content, "version",
                summary.get("version").longValue())));
    }

    /**
     * Translates a text of a character or archetype, as a translator does in the table.
     *
     * @param text     the text
     * @param owner    the document that owns it
     * @param language the language
     * @param words    the translation
     */
    private void translate(@NotNull final String text, @NotNull final String owner, @NotNull final String language,
                           @NotNull final String words) {
        final String row = this.row(text, owner).get("id").stringValue();
        final ObjectNode content = (ObjectNode) this.table().deepCopy();
        for (final JsonNode entry : content.get("entries")) {
            if (row.equals(entry.get("id").stringValue())) {
                ((ObjectNode) entry.get("texts")).putObject(language).put("text", words);
            }
        }
        final HttpTestClient.Answer saved = this.save(this.tableId(), content);
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Writes the name of a character or archetype through the Characters module.
     *
     * @param id   the document id
     * @param text the name
     */
    private void text(@NotNull final String id, @NotNull final String text) {
        final HttpTestClient.Answer written = this.owner.send("POST", this.project
                + "/modules/core.npc/actions/character_text", HttpTestClient.json(Map.of("version", 1, "input",
                Map.of("character", id, "slot", "name", "text", text))));
        assertThat(written.status()).as(written.body()).isEqualTo(200);
    }

    /**
     * Deletes documents in one step, as the explorer does.
     *
     * @param person    who deletes
     * @param confirmed the confirmed characters, or {@code null} for none
     * @param ids       the documents
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer delete(@NotNull final HttpTestClient person,
                                         @Nullable final List<String> confirmed,
                                         @NotNull final String... ids) {
        final List<Map<String, Object>> entries = new ArrayList<>();
        for (final String id : ids) {
            entries.add(Map.of("entry", "document", "id", id, "version", this.version(id)));
        }
        return person.send("POST", this.project + "/entries/deletions",
                HttpTestClient.json(body("entries", entries, "confirmedUsers", confirmed)));
    }

    /**
     * Undoes a deletion.
     *
     * @param deleted the deletion's answer
     * @return what came back
     */
    @NotNull
    private JsonNode undo(@NotNull final HttpTestClient.Answer deleted) {
        final HttpTestClient.Answer undone = this.owner.send("POST", this.project + "/entries/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        return undone.tree();
    }

    /**
     * Tells whether a document is live.
     *
     * @param id the document id
     * @return {@code true} if it is
     */
    private boolean exists(@NotNull final String id) {
        return this.owner.send("GET", this.project + "/documents/" + id, null).status() == 200;
    }

    /**
     * Reads a document.
     *
     * @param id the document id
     * @return the document with its summary
     */
    @NotNull
    private JsonNode read(@NotNull final String id) {
        final HttpTestClient.Answer read = this.owner.send("GET", this.project + "/documents/" + id, null);
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree();
    }

    /**
     * Returns a document's version.
     *
     * @param id the document id
     * @return the version
     */
    private long version(@NotNull final String id) {
        return this.read(id).get("summary").get("version").longValue();
    }

    /**
     * Returns a document's content.
     *
     * @param id the document id
     * @return the content
     */
    @NotNull
    private JsonNode content(@NotNull final String id) {
        return this.read(id).get("content");
    }

    /**
     * Returns the content of the table that holds the texts of the characters.
     *
     * @return the content
     */
    @NotNull
    private JsonNode table() {
        return this.content(this.tableId());
    }

    /**
     * Returns the table that holds the texts of the characters.
     *
     * @return the document id
     */
    @NotNull
    private String tableId() {
        for (final JsonNode document : this.owner.send("GET", this.project + "/documents", null).tree()) {
            if ("core.translation".equals(document.get("module").stringValue())) {
                return document.get("id").stringValue();
            }
        }
        throw new AssertionError("no translation table");
    }

    /**
     * Returns the row of a text a document owns.
     *
     * @param text  the text
     * @param owner the document
     * @return the row
     */
    @NotNull
    private JsonNode row(@NotNull final String text, @NotNull final String owner) {
        for (final JsonNode entry : this.table().get("entries")) {
            if (owner.equals(entry.path("owner").path("document").asString(""))
                    && text.equals(entry.path("texts").path("en").path("text").asString(""))) {
                return entry;
            }
        }
        throw new AssertionError("no row \"" + text + "\" of " + owner + " in " + this.table());
    }

    /**
     * Builds a JSON body from pairs, keeping {@code null} values.
     *
     * @param pairs names and values, alternating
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
