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


package de.splatgames.parison.server.content.document.following;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests what a person who administers nothing meets of rows they do not see: the key of a row they type, the history of
 * a row an administrator removed, and the numbers a table shows.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedTextHiddenTest extends StageServer {

    /**
     * The directory with the modules' jars.
     */
    @NotNull
    private static final Path MODULES = StageFixture.build("owned-hidden-" + System.getProperty("parison.test.fork",
            "1"));

    /**
     * The text of the row nobody but an administrator may read.
     */
    @NotNull
    private static final String SECRET = "I did it.";

    /**
     * Reads documents without their content.
     */
    @Autowired
    DocumentRepository stored;

    /**
     * Creates the test.
     */
    OwnedTextHiddenTest() {
        // Nothing to initialize.
    }

    /**
     * Points the server at the modules.
     *
     * @param registry the registry
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
        registry.add("parison.following.budget", () -> "20s");
    }

    /**
     * Types the text of a new scene whose line has the key of a row the person does not see.
     *
     * @param gone whether the hidden scene is gone for good, not only in a folder the person does not see
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("a line typed with the key of a hidden row gets another key, and the person is told nothing of it")
    void keyOfHiddenRow(final boolean gone) {
        this.hiddenScene(gone);
        final String scene = this.scene("Harbor", say("a", "calm"));

        final HttpTestClient.Answer typed = this.type(this.mira, scene, "s.a.text", "Wait for me.", "");

        assertThat(typed.status()).as(typed.body()).isEqualTo(200);
        assertThat(typed.body()).doesNotContain(SECRET);
        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait for me."));
        assertThat(this.keys()).as("every row has a key of its own").hasSize(3).doesNotHaveDuplicates();
    }

    /**
     * Lets two people type new lines at once, one of them with the key of a hidden row.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @ValueSource(longs = {1, 2, 3, 5})
    @DisplayName("two people typing new lines at once beside a hidden row each get a row, or are told with their words")
    void keysAtOnce(final long seed) {
        final ChaosRun run = new ChaosRun("new lines beside a hidden row", seed);
        this.hiddenScene(seed % 2 == 0);
        final String first = this.scene("Harbor", say("a", "calm"));
        final String second = this.scene("Quay", say("b", "calm"));
        final List<Callable<HttpTestClient.Answer>> tasks = List.of(
                () -> this.type(this.mira, first, "s.a.text", "From Mira.", ""),
                () -> this.type(this.olga, second, "s.b.text", "From Olga.", ""));
        final List<HttpTestClient.Answer> answers = run.burst(tasks);
        final List<String> texts = List.of("From Mira.", "From Olga.");
        final List<String> scenes = List.of(first, second);
        for (int at = 0; at < 2; at++) {
            final HttpTestClient.Answer answer = answers.get(at);
            if (answer.status() != 200) {
                assertThat(answer.body()).as("a refusal quotes the text").contains(texts.get(at));
                final HttpTestClient who = at == 0 ? this.mira : this.olga;
                final HttpTestClient.Answer again = this.type(who, scenes.get(at), at == 0 ? "s.a.text" : "s.b.text",
                        texts.get(at), "");
                assertThat(again.status()).as(again.body()).isEqualTo(200);
            }
            assertThat(this.active(scenes.get(at))).containsExactly(Map.entry(at == 0 ? "s.a.text" : "s.b.text",
                    texts.get(at)));
        }
        assertThat(this.keys()).hasSize(4).doesNotHaveDuplicates();
    }

    /**
     * Lets an administrator remove the last hidden row, then reads the history as somebody who administers nothing.
     *
     * @param another whether another hidden row stays in the table
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("the history of a removed hidden row stays hidden, and that of an ordinary removed row stays open")
    void removedRows(final boolean another) {
        final String hidden = this.hiddenScene(true);
        if (another) {
            final String second = this.scene("Quay", say("a", "calm"));
            this.write(second, "s.a.text", "Second secret.");
            this.move(second, this.hiddenFolder("Vault"));
        }
        final String table = this.table();
        this.edit(table, entries -> {
            final ObjectNode plain = (ObjectNode) entries.get(0).deepCopy();
            plain.put("id", "019a0000-0000-7000-8000-0000000000e1").put("key", "plain");
            plain.remove("owner");
            plain.remove("speakerRef");
            ((ObjectNode) plain.get("texts").properties().iterator().next().getValue()).put("text", "Plain words.");
            entries.add(plain);
        });
        this.clock.advance(Duration.ofMinutes(11));
        this.edit(table, entries -> {
            for (int at = entries.size() - 1; at >= 0; at--) {
                final String key = entries.get(at).get("key").stringValue();
                if (key.equals("plain") || this.hiddenKeys.contains(key)) {
                    entries.remove(at);
                }
            }
        });

        final String history = this.mira.send("GET", this.project + "/documents/" + table + "/history?limit=1000",
                null).body();
        assertThat(history).as("the way back to an ordinary removed row").contains("Plain words.");
        assertThat(history).as("the removed hidden row").doesNotContain(SECRET);
        assertThat(this.olga.send("GET", this.project + "/documents/" + table + "/history?limit=1000", null).body())
                .as("administrators read it").contains(SECRET);
        assertThat(hidden).isNotEmpty();
    }

    /**
     * The keys of the hidden scene's rows, which are removed by key.
     */
    @NotNull
    private final Set<String> hiddenKeys = new HashSet<>();

    /**
     * Makes a scene that only administrators see, writes its line and, if asked, lets it go for good.
     *
     * @param gone whether the scene is deleted and gone for good
     * @return the scene
     */
    @NotNull
    private String hiddenScene(final boolean gone) {
        final String scene = this.scene("Traitor", say("a", "calm"));
        this.write(scene, "s.a.text", SECRET);
        this.hiddenKeys.addAll(this.keys());
        final String anchor = this.scene("Anchor", say("a", "calm"));
        this.write(anchor, "s.a.text", "Stay where you are.");
        this.move(scene, this.hiddenFolder("Secret"));
        if (gone) {
            this.trash(scene);
            this.clock.advance(Duration.ofDays(2));
            this.olga = new HttpTestClient(this.port).login(this.account.username());
            this.mira = new HttpTestClient(this.port).login(this.account.username().replace("olga", "mira"));
            this.trash(this.scene("Attic"));
            this.settle();
        }
        return scene;
    }

    /**
     * Deletes a scene into the trash.
     *
     * @param scene the scene
     */
    private void trash(@NotNull final String scene) {
        final HttpTestClient.Answer deleted = this.olga.send("DELETE", this.project + "/documents/" + scene
                + "?version=" + this.version(scene), null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
    }

    /**
     * Returns the keys of every row of the table, as the database holds them.
     *
     * @return the keys
     */
    @NotNull
    private List<String> keys() {
        final String content = this.jdbc.queryForList("select content from document where id = :id", Map.of("id",
                UUID.fromString(this.table())), String.class).getFirst();
        final List<String> keys = new ArrayList<>();
        JSON.readTree(content).get("entries").forEach(entry -> keys.add(entry.get("key").stringValue()));
        return keys;
    }

    /**
     * Changes the entries of the table as somebody who sees all of them.
     *
     * @param table  the table
     * @param change the change
     */
    private void edit(@NotNull final String table, @NotNull final Consumer<ArrayNode> change) {
        final JsonNode read = this.olga.send("GET", this.project + "/documents/" + table, null).tree();
        final ObjectNode content = (ObjectNode) read.get("content").deepCopy();
        change.accept((ArrayNode) content.get("entries"));
        final HttpTestClient.Answer saved = this.olga.send("PUT", this.project + "/documents/" + table + "/content",
                HttpTestClient.json(Map.of("content", content, "version", this.version(table), "dataVersion",
                        read.get("summary").get("dataVersion").intValue())));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Creates a folder only people who administer the project see.
     *
     * @param name its name
     * @return its id
     */
    @NotNull
    private String hiddenFolder(@NotNull final String name) {
        final String folder = this.folder(name);
        final HttpTestClient.Answer limited = this.olga.send("PUT", this.project + "/folders/" + folder + "/access",
                HttpTestClient.json(Map.of("view", Map.of("restricted", true, "people", List.of()), "version",
                        this.folderVersion(folder))));
        assertThat(limited.status()).as(limited.body()).isLessThan(300);
        return folder;
    }

    /**
     * Creates a folder.
     *
     * @param name its name
     * @return its id
     */
    @NotNull
    private String folder(@NotNull final String name) {
        final HttpTestClient.Answer created = this.olga.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return this.jdbc.queryForList("select id from folder where project_id = :project and name = :name", Map.of(
                "project", this.projectId, "name", name), UUID.class).getFirst().toString();
    }

    /**
     * Returns the version of a folder.
     *
     * @param folder the folder
     * @return the version
     */
    private long folderVersion(@NotNull final String folder) {
        return this.jdbc.queryForList("select version from folder where id = :id", Map.of("id",
                UUID.fromString(folder)), Long.class).getFirst();
    }

    /**
     * Moves a document into a folder.
     *
     * @param document the document
     * @param folder   the folder
     */
    private void move(@NotNull final String document, @NotNull final String folder) {
        final HttpTestClient.Answer changed = this.olga.send("PATCH", this.project + "/documents/" + document,
                HttpTestClient.json(Map.of("folder", folder, "version", this.version(document))));
        assertThat(changed.status()).as(changed.body()).isLessThan(300);
    }

    @Test
    @DisplayName("which of some documents are in a project is answered by id alone")
    void idsInProject() {
        final String scene = this.scene("Harbor");
        assertThat(this.stored.idsInProject(this.projectId, List.of(UUID.fromString(scene), UUID.randomUUID())))
                .containsExactly(UUID.fromString(scene));
        assertThat(this.stored.idsInProject(UUID.randomUUID(), List.of(UUID.fromString(scene)))).isEmpty();
    }
}
