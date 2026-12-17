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

package de.splatgames.parison.server.content.document.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;

/**
 * Tests that nobody keeps the texts a character owns in a translation table but the character module, from inside its
 * own actions: a translator who may edit the table, and even the project's owner, cannot retire, restore, add or write
 * owned rows by calling Translation's action from the browser, and a person who may only read a character cannot trash
 * its texts through the character module either. Every refusal leaves the table as it was.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:ownedtextaccess;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class OwnedTextAccessTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner of the project under test.
     */
    private HttpTestClient owner;

    /**
     * A translator: an editor who may change translation tables and only read characters.
     */
    private HttpTestClient translator;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * The character whose texts the tests try to take.
     */
    private String mira;

    /**
     * Creates a project with the Characters module and the modules it needs, a character with two texts, and a
     * translator.
     */
    @BeforeEach
    void createProject() {
        final String run = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.owner = admin.createUser(this.port, "olga" + run);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Cast")))
                .location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc")) {
            final HttpTestClient.Answer enabled = this.owner.send("PUT", this.project + "/modules/" + module, null);
            assertThat(enabled.status()).as(module + ": " + enabled.body()).isLessThan(300);
        }
        this.translator = admin.createUser(this.port, "tomas" + run);
        assertThat(this.owner.send("PUT", this.project + "/members/tomas" + run,
                HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/rules/members/tomas" + run + "/modules/core.npc",
                HttpTestClient.json(Map.of("access", "READ"))).status()).isEqualTo(204);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "core.npc", "type", "character", "name", "Mira")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.mira = created.tree().get("summary").get("id").stringValue();
        this.write(this.owner, "name", "Mira");
        this.write(this.owner, "description", "Keeps the lighthouse");
    }

    @Test
    @DisplayName("a translator who may edit the table cannot add, write, retire or restore owned texts directly")
    void translatorCannotCallTheActionDirectly() {
        final JsonNode before = this.entries();
        for (final Map<String, Object> request : List.of(
                request("RETIRE", this.mira, List.of()),
                request("RESTORE", this.mira, List.of()),
                request("ENSURE", UUID.randomUUID().toString(), List.of(Map.of("name", "name", "text", "junk"))),
                request("WRITE", this.mira, List.of(Map.of("name", "name", "text", "Hijacked", "base", "Mira"))))) {
            final HttpTestClient.Answer answer = this.ownedText(this.translator, request);
            assertThat(answer.status()).as(request + ": " + answer.body()).isEqualTo(404);
            assertThat(answer.body()).contains("runs only inside the actions and tools of modules");
        }
        assertThat(this.entries()).as("the table").isEqualTo(before);
    }

    @Test
    @DisplayName("even the project's owner cannot call it from the browser; the character's own paths still work")
    void ownerCannotEitherButTheCharacterModuleCan() {
        final JsonNode before = this.entries();
        final HttpTestClient.Answer answer = this.ownedText(this.owner, request("RETIRE", this.mira, List.of()));
        assertThat(answer.status()).as(answer.body()).isEqualTo(404);
        assertThat(this.entries()).isEqualTo(before);

        this.write(this.owner, "name", "Mira the Keeper");
        assertThat(this.texts()).contains("Mira the Keeper", "Keeps the lighthouse");
        final HttpTestClient.Answer trashed = this.trash(this.owner);
        assertThat(trashed.status()).as(trashed.body()).isEqualTo(200);
        assertThat(this.marks()).containsExactly(true, true);
    }

    @Test
    @DisplayName("a person who may only read the character cannot trash its texts through the character module")
    void readerCannotTrashThroughTheCharacterModule() {
        final JsonNode before = this.entries();
        final HttpTestClient.Answer trashed = this.trash(this.translator);
        assertThat(trashed.status()).as(trashed.body()).isBetween(400, 499);
        assertThat(this.entries()).as("the table").isEqualTo(before);
        assertThat(this.owner.send("GET", this.project + "/documents/" + this.mira, null).status())
                .as("the character").isEqualTo(200);
    }

    /**
     * Builds a request of Translation's action for the character module.
     *
     * @param operation the operation
     * @param document  the owner document
     * @param slots     the slots
     * @return the input
     */
    @NotNull
    private static Map<String, Object> request(@NotNull final String operation,
                                               @NotNull final String document,
                                               @NotNull final List<Map<String, String>> slots) {
        final Map<String, Object> input = new HashMap<>();
        input.put("operation", operation);
        input.put("document", document);
        input.put("module", "core.npc");
        input.put("slots", slots);
        input.put("ownerKey", "npc.intruder");
        return input;
    }

    /**
     * Calls Translation's action for owned texts from the browser.
     *
     * @param who   the person
     * @param input the input
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer ownedText(@NotNull final HttpTestClient who,
                                            @NotNull final Map<String, Object> input) {
        return who.send("POST", this.project + "/modules/core.translation/actions/owned_text",
                HttpTestClient.json(Map.of("version", 1, "input", input)));
    }

    /**
     * Writes a text of the character through the Characters module.
     *
     * @param who  the person
     * @param slot the slot
     * @param text the text
     */
    private void write(@NotNull final HttpTestClient who, @NotNull final String slot, @NotNull final String text) {
        final HttpTestClient.Answer written = who.send("POST", this.project
                + "/modules/core.npc/actions/character_text", HttpTestClient.json(Map.of("version", 1, "input",
                Map.of("character", this.mira, "slot", slot, "text", text))));
        assertThat(written.status()).as(written.body()).isEqualTo(200);
    }

    /**
     * Trashes the character with its texts through the Characters module.
     *
     * @param who the person
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer trash(@NotNull final HttpTestClient who) {
        final long version = this.owner.send("GET", this.project + "/documents/" + this.mira, null).tree()
                .get("summary").get("version").longValue();
        return who.send("POST", this.project + "/modules/core.npc/actions/character_trash",
                HttpTestClient.json(Map.of("version", 1, "input", Map.of("character", this.mira, "version",
                        version))));
    }

    /**
     * Returns the rows of the stored Characters table.
     *
     * @return the rows as stored
     */
    @NotNull
    private JsonNode entries() {
        final JsonNode listed = this.owner.send("GET", this.project + "/documents", null).tree();
        for (final JsonNode document : listed) {
            if ("core.translation".equals(document.get("module").stringValue())) {
                return this.owner.send("GET", this.project + "/documents/" + document.get("id").stringValue(), null)
                        .tree().get("content").get("entries");
            }
        }
        throw new AssertionError("no translation table: " + listed);
    }

    /**
     * Returns the source texts of the rows the character owns.
     *
     * @return the texts
     */
    @NotNull
    private List<String> texts() {
        final List<String> texts = new ArrayList<>();
        for (final JsonNode entry : this.owned()) {
            texts.add(entry.get("texts").get("en").get("text").stringValue());
        }
        return texts;
    }

    /**
     * Returns whether each row the character owns carries the trash mark, in table order.
     *
     * @return the marks
     */
    @NotNull
    private List<Boolean> marks() {
        return this.owned().stream().map(entry -> entry.get("owner").has("aside")).toList();
    }

    /**
     * Returns the rows the character owns.
     *
     * @return the rows
     */
    @NotNull
    private List<JsonNode> owned() {
        final List<JsonNode> rows = new ArrayList<>();
        for (final JsonNode entry : this.entries()) {
            final JsonNode owner = entry.get("owner");
            if (owner != null && !owner.isNull() && this.mira.equals(owner.get("document").stringValue())) {
                rows.add(entry);
            }
        }
        return rows;
    }
}
