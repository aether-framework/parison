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
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests that the texts a character owns in a translation table follow the character through every way the platform
 * trashes, restores and finally removes it: no owned text is left without a living or trashed owner, a restored
 * character gets its texts back as living, and the texts of a character gone for good may be removed. The table made
 * for the first texts works in the project's languages from the start.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:ownedtexts;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
@Import(OwnedTextLifecycleTest.Clocks.class)
final class OwnedTextLifecycleTest {

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The clock of the server.
     */
    @Autowired
    private SettableClock clock;

    /**
     * The user name of the project's owner.
     */
    private String name;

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
        this.name = "olga" + UUID.randomUUID().toString().substring(0, 6);
        this.owner = new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port, this.name);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Cast")))
                .location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc")) {
            final HttpTestClient.Answer enabled = this.owner.send("PUT", this.project + "/modules/" + module, null);
            assertThat(enabled.status()).as(module + ": " + enabled.body()).isLessThan(300);
        }
    }

    @Test
    @DisplayName("a character deleted in the explorer takes its texts to the trash, and undoing revives them")
    void explorerDeleteAndUndo() {
        final String mira = this.character("Mira");
        this.write(mira, "name", "Mira");
        this.write(mira, "description", "Keeps the lighthouse");
        assertThat(this.marks(mira)).containsExactly(false, false);

        final HttpTestClient.Answer deleted = this.delete(mira);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        assertThat(this.marks(mira)).as("in the trash").containsExactly(true, true);

        this.undo(deleted);
        assertThat(this.marks(mira)).as("restored").containsExactly(false, false);
        this.write(mira, "name", "Mira the Keeper");
        assertThat(this.texts(mira)).contains("Mira the Keeper");
    }

    @Test
    @DisplayName("a folder deleted with everything in it takes the texts of its characters along, and brings them back")
    void folderDeleteAndUndo() {
        final HttpTestClient.Answer folder = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(body("name", "Harbor")));
        assertThat(folder.status()).as(folder.body()).isEqualTo(201);
        final String id = folder.tree().get("id").stringValue();
        final String tom = this.character("Tom", id);
        final String mira = this.character("Mira");
        this.write(tom, "name", "Tom");
        this.write(mira, "name", "Mira");

        final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/folders/" + id
                + "?mode=EVERYTHING&version=0", null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        assertThat(this.marks(tom)).containsExactly(true);
        assertThat(this.marks(mira)).as("a character outside the folder").containsExactly(false);

        assertThat(this.owner.send("POST", this.project + "/folders/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null).status()).isEqualTo(200);
        assertThat(this.marks(tom)).containsExactly(false);
    }

    @Test
    @DisplayName("once the undo window has passed, the texts of a trashed character stay aside and may be removed")
    void purgeKeepsTheWords() {
        final String mira = this.character("Mira");
        final String tom = this.character("Tom");
        this.write(mira, "name", "Mira");
        this.write(tom, "name", "Tom");
        assertThat(this.delete(mira).status()).isEqualTo(200);
        assertThat(this.refusedRemoval(mira)).as("a trashed owner keeps its text").isNotNull();

        this.clock.advance(Duration.ofDays(2));
        this.owner = new HttpTestClient(this.port).login(this.name);
        final String other = this.character("Aiko");
        assertThat(this.delete(other).status()).isEqualTo(200);

        assertThat(this.marks(mira)).as("a text whose character is gone for good is in no game").containsExactly(true);
        assertThat(this.marks(tom)).as("a living character keeps its text").containsExactly(false);
        assertThat(this.table().toString()).as("the words can still be read").contains("\"Mira\"");
        assertThat(this.refusedRemoval(mira)).as("a text nobody owns any more may be removed").isNull();
    }

    @Test
    @DisplayName("the table made for the first character's texts has the project's languages as its columns")
    void tableInProjectLanguages() {
        final HttpTestClient.Answer set = this.owner.send("PUT", this.project + "/languages", HttpTestClient.json(
                Map.of("source", "en", "languages", List.of("en", "de", "ja"), "version", 0)));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
        final String mira = this.character("Mira");
        this.write(mira, "name", "Mira");

        final JsonNode content = this.table().get("content");
        assertThat(content.get("sourceLocale").stringValue()).isEqualTo("en");
        assertThat(content.get("locales").valueStream().map(JsonNode::stringValue).toList())
                .containsExactly("en", "de", "ja");
        assertThat(this.texts(mira)).contains("Mira");
    }

    /**
     * Creates a character at the top.
     *
     * @param title the name
     * @return the id
     */
    @NotNull
    private String character(@NotNull final String title) {
        return this.character(title, null);
    }

    /**
     * Moves a document to the trash from the explorer, at the version it has now.
     *
     * @param id the document id
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer delete(@NotNull final String id) {
        final HttpTestClient.Answer read = this.owner.send("GET", this.project + "/documents/" + id, null);
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        final long version = read.tree().get("summary").get("version").longValue();
        return this.owner.send("DELETE", this.project + "/documents/" + id + "?version=" + version, null);
    }

    /**
     * Creates a character.
     *
     * @param title  the name
     * @param folder the folder id, or {@code null} for the top
     * @return the id
     */
    @NotNull
    private String character(@NotNull final String title, @Nullable final String folder) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body("module", "core.npc", "type", "character", "name", title, "folder", folder)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("summary").get("id").stringValue();
    }

    /**
     * Writes a text of a character through the Characters module.
     *
     * @param character the character id
     * @param slot      the slot
     * @param text      the text
     */
    private void write(@NotNull final String character, @NotNull final String slot, @NotNull final String text) {
        final HttpTestClient.Answer written = this.owner.send("POST", this.project
                + "/modules/core.npc/actions/character_text", HttpTestClient.json(Map.of("version", 1, "input",
                Map.of("character", character, "slot", slot, "text", text))));
        assertThat(written.status()).as(written.body()).isEqualTo(200);
    }

    /**
     * Undoes a deletion of entries.
     *
     * @param deleted the deletion's answer
     */
    private void undo(@NotNull final HttpTestClient.Answer deleted) {
        final HttpTestClient.Answer undone = this.owner.send("POST", this.project + "/entries/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
    }

    /**
     * Returns the stored Characters table.
     *
     * @return the whole document as read
     */
    @NotNull
    private JsonNode table() {
        final JsonNode listed = this.owner.send("GET", this.project + "/documents", null).tree();
        for (final JsonNode document : listed) {
            if ("core.translation".equals(document.get("module").stringValue())) {
                return this.owner.send("GET", this.project + "/documents/" + document.get("id").stringValue(), null)
                        .tree();
            }
        }
        throw new AssertionError("no translation table: " + listed);
    }

    /**
     * Returns the rows a character owns.
     *
     * @param character the character id
     * @return the rows
     */
    @NotNull
    private List<JsonNode> owned(@NotNull final String character) {
        final List<JsonNode> rows = new ArrayList<>();
        for (final JsonNode entry : this.table().get("content").get("entries")) {
            final JsonNode owner = entry.get("owner");
            if (owner != null && !owner.isNull() && character.equals(owner.get("document").stringValue())) {
                rows.add(entry);
            }
        }
        return rows;
    }

    /**
     * Returns whether each row a character owns carries the trash mark, in table order.
     *
     * @param character the character id
     * @return the marks
     */
    @NotNull
    private List<Boolean> marks(@NotNull final String character) {
        return this.owned(character).stream().map(entry -> entry.get("owner").has("aside"))
                .toList();
    }

    /**
     * Returns the source texts of the rows a character owns.
     *
     * @param character the character id
     * @return the texts
     */
    @NotNull
    private List<String> texts(@NotNull final String character) {
        return this.owned(character).stream().map(entry -> entry.get("texts").get("en").get("text").stringValue())
                .toList();
    }

    /**
     * Tries to remove, as a person in the table's editor, every row that holds a character's name and is not owned by
     * anyone living.
     *
     * @param character the character id
     * @return the problem's detail if the server refused, {@code null} if it removed the rows
     */
    @Nullable
    private String refusedRemoval(@NotNull final String character) {
        final JsonNode read = this.table();
        final JsonNode summary = read.get("summary");
        final ObjectNode content = ((ObjectNode) read.get("content")).deepCopy();
        final ArrayNode entries = (ArrayNode) content.get("entries");
        final ArrayNode kept = entries.arrayNode();
        boolean removed = false;
        for (final JsonNode entry : entries) {
            final JsonNode owner = entry.get("owner");
            final boolean foreign = owner != null && !owner.isNull()
                    && !character.equals(owner.get("document").stringValue());
            if (!foreign && entry.get("key").stringValue().contains("name") && !removed) {
                removed = true;
                continue;
            }
            kept.add(entry);
        }
        assertThat(removed).as("a row to remove").isTrue();
        content.set("entries", kept);
        final HttpTestClient.Answer saved = this.owner.send("PUT", this.project + "/documents/"
                + summary.get("id").stringValue() + "/content", HttpTestClient.json(Map.of("dataVersion",
                summary.get("dataVersion").intValue(), "content", content, "version",
                summary.get("version").longValue())));
        if (saved.status() == 200) {
            return null;
        }
        assertThat(saved.status()).as(saved.body()).isIn(409, 422);
        return saved.body();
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
        for (int i = 0; i < pairs.length; i += 2) {
            body.put((String) pairs[i], pairs[i + 1]);
        }
        return body;
    }

    /**
     * Gives the server a clock the tests move.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    static class Clocks {

        /**
         * Creates the configuration.
         */
        Clocks() {
        }

        /**
         * Returns the clock every component of the server uses.
         *
         * @return the clock
         */
        @NotNull
        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }
    }
}
