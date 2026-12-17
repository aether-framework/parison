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
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests from the side of the characters that the texts of a character in the trash leave the project's exports, the
 * translation work and the progress, and that they come back with their translations when the character does.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:trashedtexts;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class TrashedOwnerTextsTest {

    /**
     * The source text of the character that goes to the trash.
     */
    private static final String SOURCE = "Keeps the lighthouse";

    /**
     * Its German translation.
     */
    private static final String TRANSLATION = "Wacht im Leuchtturm";

    /**
     * The source text of the character that stays.
     */
    private static final String LIVING = "Sells the nets";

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
     * The path of the project under test.
     */
    private String project;

    /**
     * Creates a project in English, German and Japanese with the Characters module and the modules it needs.
     */
    @BeforeEach
    void createProject() {
        this.owner = new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port,
                "olga" + UUID.randomUUID().toString().substring(0, 6));
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Cast")))
                .location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc")) {
            final HttpTestClient.Answer enabled = this.owner.send("PUT", this.project + "/modules/" + module, null);
            assertThat(enabled.status()).as(module + ": " + enabled.body()).isLessThan(300);
        }
        final HttpTestClient.Answer set = this.owner.send("PUT", this.project + "/languages", HttpTestClient.json(
                Map.of("source", "en", "languages", List.of("en", "de", "ja"), "version", 0)));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    @Test
    @DisplayName("a trashed character's texts leave export, work and progress, and undoing brings all of it back")
    void leavesAndComesBack() throws IOException {
        final String tom = this.character("Tom");
        this.write(tom, LIVING);
        final JsonNode without = this.summary();
        final String mira = this.character("Mira");
        this.write(mira, SOURCE);
        this.translate();
        final JsonNode with = this.summary();
        assertThat(this.export(false)).contains(LIVING).contains(SOURCE).contains(TRANSLATION);
        assertThat(with.get("work")).isNotEqualTo(without.get("work"));
        assertThat(with.get("progress")).isNotEqualTo(without.get("progress"));

        final HttpTestClient.Answer read = this.owner.send("GET", this.project + "/documents/" + mira, null);
        final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/documents/" + mira
                + "?version=" + read.tree().get("summary").get("version").longValue(), null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);

        assertThat(this.export(false)).as("in the trash").contains(LIVING).doesNotContain(SOURCE)
                .doesNotContain(TRANSLATION);
        assertThat(this.export(true)).as("the archive's own copy, for importing it again, loses nothing")
                .contains(SOURCE).contains(TRANSLATION);
        assertThat(this.summary().get("work")).as("work in the trash").isEqualTo(without.get("work"));
        assertThat(this.summary().get("progress")).as("progress in the trash").isEqualTo(without.get("progress"));

        final HttpTestClient.Answer undone = this.owner.send("POST", this.project + "/entries/deletions/"
                + deleted.tree().get("deletion").stringValue() + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isEqualTo(200);

        assertThat(this.export(false)).as("restored").contains(LIVING).contains(SOURCE).contains(TRANSLATION);
        assertThat(this.summary().get("work")).as("work restored").isEqualTo(with.get("work"));
        assertThat(this.summary().get("progress")).as("progress restored").isEqualTo(with.get("progress"));
    }

    /**
     * Creates a character at the top.
     *
     * @param name the name
     * @return the id
     */
    @NotNull
    private String character(@NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "core.npc", "type", "character", "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("summary").get("id").stringValue();
    }

    /**
     * Writes the description of a character through the Characters module.
     *
     * @param character the character id
     * @param text      the text
     */
    private void write(@NotNull final String character, @NotNull final String text) {
        final HttpTestClient.Answer written = this.owner.send("POST", this.project
                + "/modules/core.npc/actions/character_text", HttpTestClient.json(Map.of("version", 1, "input",
                Map.of("character", character, "slot", "description", "text", text))));
        assertThat(written.status()).as(written.body()).isEqualTo(200);
    }

    /**
     * Translates {@link #SOURCE} into German, as a person in the table's editor.
     */
    private void translate() {
        final String id = this.summary().get("id").stringValue();
        final JsonNode read = this.owner.send("GET", this.project + "/documents/" + id, null).tree();
        final ObjectNode content = ((ObjectNode) read.get("content")).deepCopy();
        for (final JsonNode entry : content.get("entries")) {
            final ObjectNode texts = (ObjectNode) entry.get("texts");
            if (SOURCE.equals(texts.get("en").get("text").stringValue())) {
                texts.putObject("de").put("text", TRANSLATION);
            }
        }
        final HttpTestClient.Answer saved = this.owner.send("PUT", this.project + "/documents/" + id + "/content",
                HttpTestClient.json(Map.of("dataVersion", read.get("summary").get("dataVersion").intValue(),
                        "content", content, "version", read.get("summary").get("version").longValue())));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Returns the Characters table as the project's overview lists it, with its progress and work.
     *
     * @return the summary
     */
    @NotNull
    private JsonNode summary() {
        for (final JsonNode document : this.owner.send("GET", this.project + "/documents", null).tree()) {
            if ("core.translation".equals(document.get("module").stringValue())) {
                return document;
            }
        }
        throw new AssertionError("no translation table");
    }

    /**
     * Returns the text of the files the project's export writes.
     *
     * @param own {@code true} for the archive's own copy of the documents, {@code false} for the files a game reads
     * @return the files' contents
     * @throws IOException if the archive cannot be read
     */
    @NotNull
    private String export(final boolean own) throws IOException {
        final HttpTestClient.Download download = this.owner.download("POST", this.project + "/export", null);
        assertThat(download.status()).isEqualTo(200);
        final StringBuilder files = new StringBuilder();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(download.body()),
                StandardCharsets.UTF_8)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                if (entry.getName().startsWith(".parison/") == own) {
                    files.append(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).append('\n');
                }
            }
        }
        return files.toString();
    }
}
