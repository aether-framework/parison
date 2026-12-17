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

import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Keeps the texts of a scene through two people at the same line, a server that ends at the wrong moment, an answer
 * that never arrives, an import under new ids and a table stored by an older version.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedTextRecoveryTest extends StageServer {

    /**
     * The directory with the modules' jars.
     */
    @NotNull
    private static final Path MODULES = StageFixture.build("owned-recovery-" + System.getProperty(
            "parison.test.fork", "1"));

    /**
     * Creates the test.
     */
    OwnedTextRecoveryTest() {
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
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13, 21);
    }

    /**
     * Lets one person delete a line and another put it back at the same moment, again and again.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @MethodSource("seeds")
    @DisplayName("two people who delete and restore a line at the same moment lose none of its text")
    void deleteAndRestoreAtOnce(final long seed) {
        final ChaosRun run = new ChaosRun("a line deleted while it is put back", seed);
        final ObjectNode line = say("b", "end");
        final String scene = this.scene("Harbor", say("a", "calm"), line);
        this.write(scene, "s.a.text", "Wait.", "s.b.text", "Go.");
        for (int round = 1; round <= 12; round++) {
            final boolean deleteLate = run.chance(0.5);
            final long pause = run.below(20);
            run.step("delete " + (deleteLate ? "late" : "early") + ", apart " + pause);
            final List<Callable<Boolean>> tasks = List.of(() -> {
                Thread.sleep(deleteLate ? pause : 0);
                return this.edit(this.olga, scene, without("b"));
            }, () -> {
                Thread.sleep(deleteLate ? 0 : pause);
                return this.edit(this.mira, scene, with(line, null));
            });
            run.require(run.burst(tasks).equals(List.of(true, true)), () -> "Both were to be stored");
            this.settle();
            final List<String> differences = this.differences(scene);
            run.require(differences.isEmpty(), () -> String.join("; ", differences));
            run.require(this.rows(scene).get("s.b.text").text().equals("Go.") && this.rows(scene).size() == 2,
                    () -> "The table holds " + this.rows(scene));
            run.require(this.debts() == 0, () -> "No work is left behind");
        }
    }

    @Test
    @DisplayName("what a server left undone when it ended between the save and its rows is done at the next start")
    void serverEnds() {
        final ObjectNode line = say("b", "end");
        final String scene = this.scene("Harbor", say("a", "calm"), line);
        this.write(scene, "s.a.text", "Wait.", "s.b.text", "Go.");
        final String table = this.table();
        final List<Map<String, Object>> owed = new ArrayList<>();
        final String before = this.stored(table);
        this.holding(table, () -> {
            this.save(scene, say("a", "excited"));
            owed.addAll(this.jdbc.queryForList("select * from owed_following where project_id = :project",
                    Map.of("project", this.projectId)));
        });
        assertThat(owed).as("what is owed is stored with the save").isNotEmpty();
        this.settle();
        this.ended(table, before, owed);
        assertThat(this.differences(scene)).as("the state the server left").isNotEmpty();

        this.owed.start();
        this.settle();
        assertThat(this.differences(scene)).isEmpty();
        assertThat(this.rows(scene)).containsExactly(Map.entry("s.a.text", new Row("Wait.", "excited", "", 200, "")),
                Map.entry("s.b.text", new Row("Go.", "end", "", 200, "slot-gone")));
        assertThat(this.debts()).isZero();

        this.save(scene, say("a", "excited"), line);
        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait."),
                Map.entry("s.b.text", "Go."));
    }

    @Test
    @DisplayName("a save and a text sent again because their answers were lost change nothing a second time")
    void lostAnswers() {
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"));
        this.write(scene, "s.a.text", "Wait.", "s.b.text", "Go.");
        final Map<String, Object> request = Map.of("content", content(say("a", "excited")), "version",
                this.version(scene), "dataVersion", 1, "saveId", "save-" + UUID.randomUUID());
        final String path = this.project + "/documents/" + scene;
        assertThat(this.olga.send("PUT", path + "/content", HttpTestClient.json(request)).status()).isEqualTo(200);
        final Map<String, Row> rows = this.rows(scene);
        final HttpTestClient.Answer again = this.olga.send("PUT", path + "/content", HttpTestClient.json(request));
        assertThat(again.status()).as(again.body()).isIn(200, 409);
        assertThat(this.olga.send("GET", path, null).tree().get("summary").get("saveId").stringValue())
                .as("the client recognizes its own save").isEqualTo(request.get("saveId"));
        assertThat(this.rows(scene)).isEqualTo(rows);
        assertThat(this.differences(scene)).isEmpty();

        for (int attempt = 0; attempt < 2; attempt++) {
            final HttpTestClient.Answer typed = this.type(this.olga, scene, "s.a.text", "Wait here.", "Wait.");
            assertThat(typed.status()).as(typed.body()).isEqualTo(200);
            final HttpTestClient.Answer first = this.type(this.olga, scene, "s.c.text", "New.", "");
            assertThat(first.status()).as(first.body()).isEqualTo(200);
        }
        assertThat(this.rows(scene)).hasSize(3);
        assertThat(this.rows(scene).values()).extracting(Row::text).containsExactlyInAnyOrder("Wait here.", "Go.",
                "New.");
    }

    /**
     * Copies a project and goes on writing in the copy.
     *
     * @param other what becomes of the second scene before the copy is made
     */
    @ParameterizedTest
    @ValueSource(strings = {"there", "trashed"})
    @DisplayName("a project copied under new ids keeps every text at its line, and the original hears nothing of it")
    void copied(@NotNull final String other) {
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"));
        final String cliff = this.scene("Cliff", say("a", "wind"));
        this.write(scene, "s.a.text", "Wait.", "s.b.text", "Go.");
        this.write(cliff, "s.a.text", "Hold on.");
        this.save(scene, say("a", "calm"));
        if (other.equals("trashed")) {
            assertThat(this.olga.send("DELETE", this.project + "/documents/" + cliff + "?version="
                    + this.version(cliff), null).status()).isLessThan(300);
        }
        final String original = this.stored(this.table());

        final byte[] archive = this.olga.download("POST", this.project + "/export", null).body();
        final HttpTestClient.Answer imported = this.olga.upload("/api/v1/projects/import?name=Copy"
                + UUID.randomUUID(), "application/zip", archive);
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final String home = this.project;
        final UUID homeId = this.projectId;
        this.use(imported.location());
        final String copy = this.named("Harbor");
        assertThat(copy).isNotEqualTo(scene);
        assertThat(this.differences(copy)).isEmpty();
        assertThat(this.rows(copy)).extractingFromEntries(entry -> entry.getKey() + " " + entry.getValue().text()
                + " " + entry.getValue().aside()).containsExactly("s.a.text Wait. ", "s.b.text Go. slot-gone");
        assertThat(this.texts()).containsExactlyInAnyOrder("Wait.", "Go.", "Hold on.");
        if (other.equals("there")) {
            assertThat(this.active(this.named("Cliff"))).containsExactly(Map.entry("s.a.text", "Hold on."));
        }

        this.save(copy, say("b", "back"), say("a", "calm"));
        assertThat(this.active(copy)).containsExactly(Map.entry("s.b.text", "Go."), Map.entry("s.a.text", "Wait."));
        final HttpTestClient.Answer typed = this.type(this.olga, copy, "s.b.text", "Go on.", "Go.");
        assertThat(typed.status()).as(typed.body()).isEqualTo(200);
        assertThat(this.texts()).containsExactlyInAnyOrder("Wait.", "Go on.", "Hold on.");

        this.project = home;
        this.projectId = homeId;
        this.settle();
        assertThat(this.stored(this.table())).isEqualTo(original);
    }

    @Test
    @DisplayName("a table stored in data version 4 is read, followed and written like one of today")
    void olderTable() {
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"));
        final String cliff = this.scene("Cliff", say("a", "wind"));
        this.write(scene, "s.a.text", "Wait.", "s.b.text", "Go.");
        this.write(cliff, "s.a.text", "Hold on.");
        assertThat(this.olga.send("DELETE", this.project + "/documents/" + cliff + "?version="
                + this.version(cliff), null).status()).isLessThan(300);
        final JsonNode table = JSON.readTree(this.stored(this.table()));
        table.get("entries").forEach(entry -> {
            ((ObjectNode) entry).remove("context");
            final ObjectNode owner = (ObjectNode) entry.get("owner");
            if (owner.remove("aside") != null) {
                owner.put("retired", true);
            }
        });
        assertThat(table.toString()).contains("\"retired\":true");
        this.jdbc.update("update document set data_version = 4, content = :content where id = :id", Map.of("content",
                table.toString(), "id", UUID.fromString(this.table())));

        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait."), Map.entry("s.b.text", "Go."));
        assertThat(this.rows(cliff).get("s.a.text")).extracting(Row::text, Row::aside).containsExactly("Hold on.",
                "owner-trashed");
        final HttpTestClient.Answer typed = this.type(this.olga, scene, "s.a.text", "Wait here.", "Wait.");
        assertThat(typed.status()).as(typed.body()).isEqualTo(200);
        this.save(scene, say("a", "calm"));
        assertThat(this.differences(scene)).isEmpty();
        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait here."));
        assertThat(this.texts()).containsExactlyInAnyOrder("Wait here.", "Go.", "Hold on.");
    }

    /**
     * Returns the stored content of a document.
     *
     * @param document the document
     * @return its JSON
     */
    @NotNull
    private String stored(@NotNull final String document) {
        return this.jdbc.queryForList("select content from document where id = :id", Map.of("id",
                UUID.fromString(document)), String.class).getFirst();
    }

    /**
     * Returns a scene of the project by its name.
     *
     * @param name the name
     * @return its id
     */
    @NotNull
    private String named(@NotNull final String name) {
        return this.jdbc.queryForList("select id from document where project_id = :project and name = :name",
                Map.of("project", this.projectId, "name", name), UUID.class).getFirst().toString();
    }

    /**
     * Returns the source texts of every row of the table, whoever owns it.
     *
     * @return the texts
     */
    @NotNull
    private List<String> texts() {
        final JsonNode table = this.olga.send("GET", this.project + "/documents/" + this.table(), null).tree()
                .get("content");
        return table.get("entries").valueStream().map(entry -> entry.get("texts").get(table.get("sourceLocale")
                .stringValue()).get("text").stringValue()).toList();
    }

    /**
     * Puts the table and the debts back to what a server leaves that ends right after the save of a scene.
     *
     * @param table the table
     * @param rows  its content before the save
     * @param owed  the debts the save stored
     */
    private void ended(@NotNull final String table, @NotNull final String rows,
                       @NotNull final List<Map<String, Object>> owed) {
        this.jdbc.update("update document set content = :content, version = version + 1 where id = :id",
                Map.of("content", rows, "id", UUID.fromString(table)));
        for (final Map<String, Object> debt : owed) {
            final Map<String, Object> values = new HashMap<>();
            debt.forEach((column, value) -> values.put(column.toLowerCase(Locale.ROOT), value));
            final List<String> columns = List.copyOf(values.keySet());
            this.jdbc.update("insert into owed_following (" + String.join(", ", columns) + ") values (:"
                    + String.join(", :", columns) + ")", values);
        }
    }
}
