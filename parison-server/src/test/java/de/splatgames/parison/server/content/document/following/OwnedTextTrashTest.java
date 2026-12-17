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
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Tests the rows a scene owns while the scene, the translation table or a folder of either is in the trash or out of a
 * person's sight.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OwnedTextTrashTest extends StageServer {

    /**
     * The directory with the modules' jars.
     */
    @NotNull
    private static final Path MODULES = StageFixture.build("owned-trash-" + System.getProperty("parison.test.fork",
            "1"));

    /**
     * Creates the test.
     */
    OwnedTextTrashTest() {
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
        // These tests are about what follows, not about how long it may take on a busy machine.
        registry.add("parison.following.budget", () -> "20s");
    }

    /**
     * Returns the seeds of the random orders.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13);
    }

    @Test
    @DisplayName("after any order of trash, undo, edit and purge of scene and table, the rows say what is true now")
    void everyOrder() {
        final List<List<Step>> pending = new ArrayList<>(List.of(List.of()));
        int played = 0;
        while (!pending.isEmpty()) {
            final List<Step> order = pending.removeFirst();
            final Two two = this.two();
            order.forEach(two::play);
            two.check(order.toString());
            played++;
            if (order.size() < 4) {
                for (final Step step : Step.values()) {
                    if (two.allows(step)) {
                        final List<Step> longer = new ArrayList<>(order);
                        longer.add(step);
                        pending.add(longer);
                    }
                }
            }
        }
        assertThat(played).as("the orders played").isGreaterThan(50);
    }

    /**
     * Plays a long random order and compares after every step.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @MethodSource("seeds")
    @DisplayName("a long life of trash, undo, edit and purge never loses a text or leaves a row out of step")
    void longLife(final long seed) {
        final ChaosRun run = new ChaosRun("scene and table in and out of the trash", seed);
        Two two = this.two();
        for (int at = 0; at < 60; at++) {
            if (two.gone(two.table) || two.gone(two.scene)) {
                run.step("begin again");
                two = this.two();
            }
            final Two now = two;
            final Step step = run.pick(Arrays.stream(Step.values()).filter(now::allows).toList());
            run.step(step.name());
            two.play(step);
            two.check("seed " + seed + ", step " + at + ", " + step);
        }
    }

    @Test
    @DisplayName("typing into a line whose table is in the trash is refused with the text, and works after the undo")
    void typeWhileTableIsTrashed() {
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"));
        this.write(scene, "s.a.text", "Wait.");
        final String table = this.table();
        final String deletion = this.trash(table);

        for (final HttpTestClient who : List.of(this.olga, this.mira)) {
            final HttpTestClient.Answer typed = this.type(who, scene, "s.a.text", "Wait for me.", "Wait.");
            assertThat(typed.status()).as(typed.body()).isBetween(400, 499);
            assertThat(typed.body()).contains("Wait for me.", "nothing was stored", "deleted", "restore")
                    .doesNotContain(table);
            assertThat(this.tables()).isEmpty();
        }

        this.undo(deletion);
        assertThat(this.type(this.mira, scene, "s.a.text", "Wait for me.", "Wait.").status()).isEqualTo(200);
        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait for me."));
    }

    @Test
    @DisplayName("once the trashed table can no longer come back, the line takes its text in a new table")
    void typeAfterTableIsGone() {
        final String scene = this.scene("Harbor", say("a", "calm"));
        this.write(scene, "s.a.text", "Wait.");
        this.trash(this.table());
        this.later(Duration.ofHours(25));

        final HttpTestClient.Answer typed = this.type(this.olga, scene, "s.a.text", "Wait for me.", "Wait.");
        assertThat(typed.status()).as(typed.body()).isEqualTo(200);
        assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait for me."));
    }

    /**
     * Types into a line whose row is in a table the person may not see, there or in the trash.
     *
     * @param trashed whether the table is in the trash as well
     */
    @ParameterizedTest
    @ValueSource(booleans = {false, true})
    @DisplayName("typing into a line whose table is out of sight is refused with the text and without naming the table")
    void typeWhileTableIsHidden(final boolean trashed) {
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"));
        this.write(scene, "s.a.text", "Wait.");
        final String table = this.table();
        this.rename(table, "Vault");
        this.move(table, this.hidden("Secret", null));
        if (trashed) {
            this.trash(table);
        }

        for (final String shown : List.of("Wait.", "")) {
            final HttpTestClient.Answer typed = this.types(this.mira, scene, List.of(
                    Map.of("slot", "s.a.text", "text", "Wait for me.", "shown", shown),
                    Map.of("slot", "s.b.text", "text", "Go.", "shown", "")));
            assertThat(typed.status()).as(typed.body()).isBetween(400, 499);
            assertThat(typed.body()).contains("Wait for me.", "Go.", "nothing was stored", "Ask someone")
                    .doesNotContain("Vault", "Secret", table, "trash", "deleted");
            assertThat(this.tables()).hasSize(trashed ? 0 : 1);
        }
        if (!trashed) {
            assertThat(this.active(scene)).containsExactly(Map.entry("s.a.text", "Wait."));
        }
    }

    /**
     * Deletes a scene of a hidden folder in several ways.
     *
     * @param way what is deleted
     */
    @ParameterizedTest
    @ValueSource(strings = {"scene", "folder", "folder above", "folder, then folder above", "scene, then folder",
            "folder, keeping the scene, then scene"})
    @DisplayName("the texts of a hidden scene stay hidden when it is deleted, and once it is gone for good")
    void hiddenSceneStaysHidden(@NotNull final String way) {
        final String above = this.folder("Acts", null);
        final String secret = this.hidden("Secret", above);
        final String inner = this.folder("Inner", secret);
        final String scene = this.scene("Traitor", say("a", "calm"));
        this.write(scene, "s.a.text", "I did it.");
        final String open = this.scene("Harbor", say("a", "calm"));
        this.write(open, "s.a.text", "Wait.");
        this.move(scene, inner);
        assertThat(this.seen(this.mira)).containsExactly("Wait.");

        final String first = switch (way) {
            case "scene", "scene, then folder" -> this.trash(scene);
            case "folder" -> this.trashFolder(secret, "EVERYTHING");
            case "folder above" -> this.trashFolder(above, "EVERYTHING");
            case "folder, then folder above" -> this.trashFolder(inner, "EVERYTHING");
            case "folder, keeping the scene, then scene" -> this.trashFolder(inner, "KEEP");
            default -> throw new IllegalArgumentException(way);
        };
        if (way.endsWith("then folder above")) {
            this.trashFolder(above, "EVERYTHING");
        } else if (way.equals("scene, then folder")) {
            this.trashFolder(secret, "EVERYTHING");
        } else if (way.endsWith("then scene")) {
            this.trash(scene);
        }
        this.settle();
        assertThat(this.seen(this.mira)).as("in the trash, after " + first).containsExactly("Wait.");
        assertThat(this.seen(this.olga)).containsExactlyInAnyOrder("I did it.", "Wait.");

        this.later(Duration.ofDays(2));
        this.trash(this.scene("Attic"));
        this.settle();
        assertThat(this.seen(this.mira)).as("gone for good").containsExactly("Wait.");
        assertThat(this.seen(this.olga)).containsExactlyInAnyOrder("I did it.", "Wait.");
    }

    @Test
    @DisplayName("the texts of a deleted scene stay readable for everybody who read them, until it is gone for good")
    void openSceneStaysReadable() {
        final String scene = this.scene("Harbor", say("a", "calm"));
        this.write(scene, "s.a.text", "Wait.");
        this.move(scene, this.folder("Acts", null));
        this.trash(scene);
        assertThat(this.seen(this.mira)).containsExactly("Wait.");

        this.later(Duration.ofDays(2));
        this.trash(this.scene("Attic"));
        this.settle();
        assertThat(this.seen(this.mira)).isEmpty();
        assertThat(this.seen(this.olga)).containsExactly("Wait.");
    }

    @Test
    @DisplayName("a save by somebody who cannot see a left over row keeps the row")
    void savingKeepsHiddenRows() {
        final String scene = this.scene("Traitor", say("a", "calm"));
        this.write(scene, "s.a.text", "I did it.");
        this.move(scene, this.hidden("Secret", null));
        this.trash(scene);
        final JsonNode read = this.mira.send("GET", this.project + "/documents/" + this.table(), null).tree();
        final HttpTestClient.Answer saved = this.mira.send("PUT", this.project + "/documents/" + this.table()
                + "/content", HttpTestClient.json(Map.of("content", read.get("content"), "version", this.version(
                this.table()), "dataVersion", read.get("summary").get("dataVersion").intValue())));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        assertThat(this.rows(scene).get("s.a.text").text()).isEqualTo("I did it.");
    }

    /**
     * Creates a project with one scene of two lines whose texts are in a table.
     *
     * @return the two documents
     */
    @NotNull
    private Two two() {
        final String name = UUID.randomUUID().toString().substring(0, 8);
        this.use(this.olga.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Two " + name)))
                .location());
        for (final String module : List.of("core.translation", StageFixture.ID)) {
            assertThat(this.olga.send("PUT", this.project + "/modules/" + module, null).status()).isLessThan(300);
        }
        final String scene = this.scene("Harbor", say("a", "calm"), say("b", "end"));
        this.write(scene, "s.a.text", "Wait.", "s.b.text", "Go.");
        return new Two(scene, this.table());
    }

    /**
     * Lets time pass and signs the people in again.
     *
     * @param time how much
     */
    private void later(@NotNull final Duration time) {
        this.clock.advance(time);
        final String name = this.account.username();
        this.olga = new HttpTestClient(this.port).login(name);
        this.mira = new HttpTestClient(this.port).login(name.replace("olga", "mira"));
    }

    /**
     * Returns the project's live translation tables.
     *
     * @return their ids
     */
    @NotNull
    private List<UUID> tables() {
        return this.jdbc.queryForList("select id from document where project_id = :project and module_id = "
                + "'core.translation'", Map.of("project", this.projectId), UUID.class);
    }

    /**
     * Returns the source texts a person reads in the table.
     *
     * @param who the person
     * @return the texts
     */
    @NotNull
    private List<String> seen(@NotNull final HttpTestClient who) {
        final List<String> texts = new ArrayList<>();
        final HttpTestClient.Answer read = who.send("GET", this.project + "/documents/" + this.table(), null);
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        final JsonNode content = read.tree().get("content");
        content.get("entries").forEach(entry -> texts.add(entry.get("texts").get(content.get("sourceLocale")
                .stringValue()).get("text").stringValue()));
        return texts;
    }

    /**
     * Moves documents to the trash in one deletion.
     *
     * @param documents the documents
     * @return the deletion, to take it back
     */
    @NotNull
    private String trash(@NotNull final String... documents) {
        final HttpTestClient.Answer deleted = this.olga.send("POST", this.project + "/entries/deletions",
                HttpTestClient.json(Map.of("entries", Arrays.stream(documents).map(document -> Map.of("entry",
                        "document", "id", document, "version", this.version(document))).toList())));
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        return deleted.tree().get("deletion").stringValue();
    }

    /**
     * Moves a folder to the trash.
     *
     * @param folder the folder
     * @param mode   what happens to its contents
     * @return the deletion
     */
    @NotNull
    private String trashFolder(@NotNull final String folder, @NotNull final String mode) {
        final HttpTestClient.Answer deleted = this.olga.send("DELETE", this.project + "/folders/" + folder + "?mode="
                + mode + "&version=" + this.folderVersion(folder), null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        return deleted.tree().get("deletion").stringValue();
    }

    /**
     * Takes a deletion back.
     *
     * @param deletion the deletion
     */
    private void undo(@NotNull final String deletion) {
        final HttpTestClient.Answer undone = this.olga.send("POST", this.project + "/entries/deletions/" + deletion
                + "/undo", null);
        assertThat(undone.status()).as(undone.body()).isLessThan(300);
    }

    /**
     * Creates a folder.
     *
     * @param name  its name
     * @param above the folder it is in, {@code null} for the top
     * @return its id
     */
    @NotNull
    private String folder(@NotNull final String name, @Nullable final String above) {
        final Map<String, Object> body = new HashMap<>(Map.of("name", name));
        body.put("parent", above);
        final HttpTestClient.Answer created = this.olga.send("POST", this.project + "/folders",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return this.jdbc.queryForList("select id from folder where project_id = :project and name = :name", Map.of(
                "project", this.projectId, "name", name), UUID.class).getFirst().toString();
    }

    /**
     * Creates a folder only people who administer the project see.
     *
     * @param name  its name
     * @param above the folder it is in, {@code null} for the top
     * @return its id
     */
    @NotNull
    private String hidden(@NotNull final String name, @Nullable final String above) {
        final String folder = this.folder(name, above);
        final HttpTestClient.Answer limited = this.olga.send("PUT", this.project + "/folders/" + folder + "/access",
                HttpTestClient.json(Map.of("view", Map.of("restricted", true, "people", List.of()), "version",
                        this.folderVersion(folder))));
        assertThat(limited.status()).as(limited.body()).isLessThan(300);
        return folder;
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
        this.change(document, Map.of("folder", folder, "version", this.version(document)));
    }

    /**
     * Renames a document.
     *
     * @param document the document
     * @param name     the new name
     */
    private void rename(@NotNull final String document, @NotNull final String name) {
        this.change(document, Map.of("name", name, "version", this.version(document)));
    }

    /**
     * Renames or moves a document.
     *
     * @param document the document
     * @param change   the request
     */
    private void change(@NotNull final String document, @NotNull final Map<String, Object> change) {
        final HttpTestClient.Answer changed = this.olga.send("PATCH", this.project + "/documents/" + document,
                HttpTestClient.json(change));
        assertThat(changed.status()).as(changed.body()).isLessThan(300);
    }

    /**
     * What happens to the scene and the table.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private enum Step {

        /**
         * The scene goes to the trash.
         */
        TRASH_SCENE,

        /**
         * The table goes to the trash.
         */
        TRASH_TABLE,

        /**
         * Both go to the trash in one deletion.
         */
        TRASH_BOTH,

        /**
         * The oldest deletion is undone.
         */
        UNDO_FIRST,

        /**
         * The newest deletion is undone.
         */
        UNDO_LAST,

        /**
         * The scene loses its second line, or gets it back.
         */
        EDIT,

        /**
         * Fifteen hours pass, and what is in the trash for more than a day goes for good.
         */
        WAIT
    }

    /**
     * A scene and its table, with what is known about where they are.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Two {

        /**
         * The scene.
         */
        @NotNull
        private final String scene;

        /**
         * The table.
         */
        @NotNull
        private final String table;

        /**
         * The project they are in.
         */
        @NotNull
        private final String home = OwnedTextTrashTest.this.project;

        /**
         * The deletions that can be undone, oldest first.
         */
        @NotNull
        private final List<Deletion> trash = new ArrayList<>();

        /**
         * What is gone for good.
         */
        @NotNull
        private final Set<String> gone = new HashSet<>();

        /**
         * Whether the scene has its second line.
         */
        private boolean whole = true;

        /**
         * Whether the scene was edited while the table was in the trash, and the two were not in the project together
         * since. Only the scene's content tells that a line is gone, so the table learns it when the scene is back.
         */
        private boolean unheard;

        /**
         * Creates the two.
         *
         * @param scene the scene
         * @param table the table
         */
        Two(@NotNull final String scene, @NotNull final String table) {
            this.scene = scene;
            this.table = table;
        }

        /**
         * Tells whether a document is gone for good.
         *
         * @param document the document
         * @return {@code true} if it is
         */
        boolean gone(@NotNull final String document) {
            return this.gone.contains(document);
        }

        /**
         * Tells whether a document is in the trash.
         *
         * @param document the document
         * @return {@code true} if it is
         */
        boolean trashed(@NotNull final String document) {
            return this.trash.stream().anyMatch(deletion -> deletion.documents.contains(document));
        }

        /**
         * Tells whether a document is in the project.
         *
         * @param document the document
         * @return {@code true} if it is
         */
        boolean lives(@NotNull final String document) {
            return !this.gone(document) && !this.trashed(document);
        }

        /**
         * Tells whether a step can be taken now.
         *
         * @param step the step
         * @return {@code true} if it can
         */
        boolean allows(@NotNull final Step step) {
            return switch (step) {
                case TRASH_SCENE, EDIT -> this.lives(this.scene);
                case TRASH_TABLE -> this.lives(this.table);
                case TRASH_BOTH -> this.lives(this.scene) && this.lives(this.table);
                case UNDO_FIRST, WAIT -> !this.trash.isEmpty();
                case UNDO_LAST -> this.trash.size() > 1;
            };
        }

        /**
         * Takes a step.
         *
         * @param step the step
         */
        void play(@NotNull final Step step) {
            switch (step) {
                case TRASH_SCENE -> this.delete(this.scene);
                case TRASH_TABLE -> this.delete(this.table);
                case TRASH_BOTH -> this.delete(this.scene, this.table);
                case UNDO_FIRST -> OwnedTextTrashTest.this.undo(this.trash.removeFirst().id);
                case UNDO_LAST -> OwnedTextTrashTest.this.undo(this.trash.removeLast().id);
                case EDIT -> {
                    this.whole = !this.whole;
                    this.unheard |= this.trashed(this.table);
                    assertThat(OwnedTextTrashTest.this.edit(OwnedTextTrashTest.this.olga, this.scene, this.whole
                            ? with(say("b", "end"), null) : without("b"))).isTrue();
                }
                case WAIT -> {
                    OwnedTextTrashTest.this.later(Duration.ofHours(15));
                    // What is too old goes with the next deletion.
                    OwnedTextTrashTest.this.trash(OwnedTextTrashTest.this.scene("Attic " + UUID.randomUUID()));
                    this.trash.forEach(deletion -> deletion.waits++);
                    this.trash.removeIf(deletion -> deletion.waits > 1 && this.gone.addAll(deletion.documents));
                }
                default -> throw new IllegalArgumentException(step.name());
            }
            OwnedTextTrashTest.this.settle();
            this.unheard &= !(this.lives(this.scene) && this.lives(this.table));
        }

        /**
         * Moves documents to the trash.
         *
         * @param documents the documents
         */
        private void delete(@NotNull final String... documents) {
            this.trash.add(new Deletion(OwnedTextTrashTest.this.trash(documents), Set.of(documents)));
        }

        /**
         * Compares the rows with where the scene is now.
         *
         * @param order what happened, for the message
         */
        void check(@NotNull final String order) {
            assertThat(OwnedTextTrashTest.this.project).isEqualTo(this.home);
            assertThat(OwnedTextTrashTest.this.debts()).as("work left behind after " + order).isZero();
            if (!this.lives(this.table)) {
                return;
            }
            final Map<String, Row> rows = OwnedTextTrashTest.this.rows(this.scene);
            assertThat(rows.values()).as(order).extracting(Row::text).containsExactlyInAnyOrder("Wait.", "Go.");
            final Set<String> reasons = this.gone(this.scene) ? Set.of("owner-removed")
                    : this.trashed(this.scene) ? Set.of("owner-trashed") : Set.of();
            for (final String slot : List.of("s.a.text", "s.b.text")) {
                final Set<String> aside = new HashSet<>(Arrays.asList(rows.get(slot).aside().split(",")));
                aside.remove("");
                if (this.gone(this.scene)) {
                    // Why it was set aside before the scene went for good no longer matters.
                    assertThat(aside).as(slot + " after " + order).containsAll(reasons);
                    continue;
                }
                if (this.unheard && slot.equals("s.b.text")) {
                    assertThat(aside).as(slot + " after " + order).containsAll(reasons);
                    continue;
                }
                final Set<String> wanted = new HashSet<>(reasons);
                if (slot.equals("s.b.text") && !this.whole) {
                    wanted.add("slot-gone");
                }
                assertThat(aside).as(slot + " after " + order).isEqualTo(wanted);
            }
            if (this.lives(this.scene)) {
                assertThat(OwnedTextTrashTest.this.differences(this.scene)).as(order).isEmpty();
            }
        }
    }

    /**
     * A deletion that can be undone.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Deletion {

        /**
         * Its id.
         */
        @NotNull
        private final String id;

        /**
         * What it took.
         */
        @NotNull
        private final Set<String> documents;

        /**
         * How often fifteen hours passed since.
         */
        private int waits;

        /**
         * Creates the deletion.
         *
         * @param id        its id
         * @param documents what it took
         */
        Deletion(@NotNull final String id, @NotNull final Set<String> documents) {
            this.id = id;
            this.documents = documents;
        }
    }
}
