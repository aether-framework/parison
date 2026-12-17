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
package de.splatgames.parison.server.content.document.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Checks over real HTTP that what people keep beside a document's content survives chaos: the preferences a person
 * keeps per document, changed from several devices in random order, late and at the same moment, and the comments on
 * a document that goes to the trash and comes back while people write them.
 *
 * <p>For the preferences a model holds each setting with the time of its last change: a change applies exactly when
 * it is not older than the last change of its setting, whatever order the devices send in, and a change of one
 * setting never undoes another. For the comments every comment the server accepted must be on the document after it
 * came back from the trash. The same holds for replies, edits and resolutions of comments and for preferences, and for
 * every way a document goes to the trash: as an entry, by its own deletion, and inside a folder deleted with everything
 * in it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class DocumentSideStateChaosTest {

    /**
     * The directory with the fixture module, whose sheet takes comments.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Makes the names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * Reads JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Names the fixture module as the writer of its preferences.
     */
    private static final String MODULE_HEADER = "Parison-Module";

    /**
     * The settings the devices change.
     */
    private static final List<String> SETTINGS = List.of("lights", "npcs", "forage", "grid");

    /**
     * How old a change may claim to be, in milliseconds; a run takes far less than the smallest step between them.
     */
    private static final List<Long> AGES = List.of(0L, 0L, 0L, 60_000L, 120_000L, 180_000L);

    /**
     * How many devices one person uses.
     */
    private static final int DEVICES = 3;

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner of the project.
     */
    private HttpTestClient owner;

    /**
     * A second session of the owner, so two requests of the owner can run at the same moment.
     */
    private HttpTestClient ownerToo;

    /**
     * The devices of one person, an editor.
     */
    private List<HttpTestClient> devices;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * The path of the document under test.
     */
    private String document;

    /**
     * When a setting changed last: changes that claim the same age follow each other in the order they were sent, and
     * a change that claims a greater age is older than every change that claims a smaller one.
     *
     * @param age  the age the change claimed, in milliseconds
     * @param step the step at which it was sent
     */
    private record Time(long age, int step) {

        /**
         * Tells whether this time is older than another.
         *
         * @param other the other time
         * @return whether it is
         */
        boolean before(@NotNull final Time other) {
            return this.age > other.age() || (this.age == other.age() && this.step < other.step());
        }
    }

    /**
     * Points the server at the directory with the fixture module.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
    }

    @BeforeEach
    void setUp() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String suffix = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.owner = admin.createUser(this.port, "side0x" + suffix);
        this.ownerToo = new HttpTestClient(this.port).login("side0x" + suffix);
        this.devices = new ArrayList<>();
        this.devices.add(admin.createUser(this.port, "side1x" + suffix));
        for (int device = 1; device < DEVICES; device++) {
            this.devices.add(new HttpTestClient(this.port).login("side1x" + suffix));
        }
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Side chaos " + suffix))).location();
        assertThat(this.owner.send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/members/side1x" + suffix, HttpTestClient.json(
                Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", ContributorFixture.ID, "type", "sheet", "name", "Harbor")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.document = created.location();
    }

    /**
     * Returns the seeds of {@link #preferencesInAnyOrder}: 1, 2, 3, 5, 8, 13 in the long run, 1, 2 in the gate.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream preferencesInAnyOrderSeeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("preferencesInAnyOrderSeeds")
    @DisplayName("changes of preferences sent late and out of order never undo a newer change of the same setting")
    void preferencesInAnyOrder(final long seed) {
        this.preferences(new ChaosRun("document preferences, one after the other", seed), true);
    }

    /**
     * Returns the seeds of {@link #settingsInAnyOrder}: 21, 34, 55 in the long run, 21 in the gate.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream settingsInAnyOrderSeeds() {
        return ChaosRun.seeds(1, 21, 34, 55);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("settingsInAnyOrderSeeds")
    @DisplayName("late changes of settings lose to newer ones while the preferences are never emptied")
    void settingsInAnyOrder(final long seed) {
        this.preferences(new ChaosRun("settings of a document, one after the other", seed), false);
    }

    /**
     * Sends random changes of a document's preferences from the person's devices, each claiming an age, and checks
     * the stored preferences against the model after every one.
     *
     * @param run      the run
     * @param emptying whether changes also remove everything at once and remove settings before any was set
     */
    private void preferences(@NotNull final ChaosRun run, final boolean emptying) {
        final Map<String, Integer> values = new TreeMap<>();
        final Map<String, Time> changed = new TreeMap<>();
        boolean present = false;
        Time whole = null;

        for (int step = 0; step < 60; step++) {
            final Time time = new Time(run.pick(AGES), step);
            final Map<String, Object> view = new LinkedHashMap<>();
            final boolean removeAll = run.chance(0.08) && emptying;
            if (!removeAll) {
                final int count = 1 + run.below(2);
                for (int index = 0; index < count; index++) {
                    view.put(run.pick(SETTINGS), run.chance(0.25) && (emptying || step > 0) ? null : step);
                }
            }
            final Map<String, Object> patch = new LinkedHashMap<>();
            patch.put("view", removeAll ? null : view);
            final HttpTestClient.Answer answer = run.send(run.pick(this.devices), "PATCH", this.document
                    + "/preferences/" + ContributorFixture.ID, HttpTestClient.json(patch), Map.of(MODULE_HEADER,
                    ContributorFixture.ID, "Parison-Change-Age", Long.toString(time.age())));
            run.step("PATCH " + HttpTestClient.json(patch) + " age " + time.age() + " -> " + answer.status());
            run.require(answer.status() == 200, () -> "the change was refused: " + answer.body());

            if (removeAll) {
                // Removing everything is one change of the whole: it loses to any newer change of a setting.
                boolean newest = whole == null || !time.before(whole);
                for (final Time setting : changed.values()) {
                    newest &= !time.before(setting);
                }
                if (newest) {
                    values.clear();
                    changed.clear();
                    present = false;
                    whole = time;
                }
            } else if (!present) {
                // Without anything to merge into, the settings of the change arrive together or not at all.
                if (whole == null || !time.before(whole)) {
                    present = true;
                    for (final Map.Entry<String, Object> setting : view.entrySet()) {
                        if (setting.getValue() != null) {
                            values.put(setting.getKey(), (Integer) setting.getValue());
                        }
                        changed.put(setting.getKey(), time);
                    }
                }
            } else {
                for (final Map.Entry<String, Object> setting : view.entrySet()) {
                    final Time last = changed.get(setting.getKey());
                    if ((last != null && time.before(last)) || (whole != null && time.before(whole))) {
                        continue;
                    }
                    if (setting.getValue() == null) {
                        values.remove(setting.getKey());
                    } else {
                        values.put(setting.getKey(), (Integer) setting.getValue());
                    }
                    changed.put(setting.getKey(), time);
                }
            }
            final String expected = present ? HttpTestClient.json(Map.of("view", values)) : "{}";
            final JsonNode stored = run.send(this.devices.get(0), "GET", this.document + "/preferences", null,
                    Map.of()).tree().get("namespaces").get(ContributorFixture.ID);
            final String shown = stored == null ? "{}" : stored.toString();
            run.require(same(expected, shown), () -> "the preferences are " + shown + " but must be " + expected);
            run.require(same(expected, answer.body()), () -> "the change answered " + answer.body()
                    + " but the preferences must be " + expected);
        }
    }

    @Test
    @DisplayName("removing a setting that is not there stores no null")
    void removalOfAnAbsentSettingStoresNoNull() {
        final ChaosRun run = new ChaosRun("removal into nothing", 0);

        final HttpTestClient.Answer answer = run.send(this.devices.get(0), "PATCH", this.document + "/preferences/"
                + ContributorFixture.ID, "{\"view\":{\"lights\":null,\"npcs\":7}}", Map.of(MODULE_HEADER,
                ContributorFixture.ID));

        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        assertThat(answer.body()).as("a merge patch removes with null and never stores it")
                .isEqualTo("{\"view\":{\"npcs\":7}}");
    }

    @Test
    @DisplayName("a change sent late never brings back a setting removed after it, even the last one")
    void lateChangeNeverUndoesNewerRemovalOfTheLastSetting() {
        final ChaosRun run = new ChaosRun("late change against removal", 0);
        final String path = this.document + "/preferences/" + ContributorFixture.ID;
        final Map<String, String> now = Map.of(MODULE_HEADER, ContributorFixture.ID);
        final Map<String, String> late = Map.of(MODULE_HEADER, ContributorFixture.ID, "Parison-Change-Age", "60000");
        run.send(this.devices.get(0), "PATCH", path, "{\"view\":{\"lights\":false}}", now);

        final HttpTestClient.Answer removed = run.send(this.devices.get(0), "PATCH", path, "{\"view\":null}", now);
        final HttpTestClient.Answer replayed = run.send(this.devices.get(1), "PATCH", path,
                "{\"view\":{\"lights\":true}}", late);

        assertThat(removed.body()).isEqualTo("{}");
        assertThat(replayed.status()).as(replayed.body()).isEqualTo(200);
        assertThat(replayed.body()).as("the removal is a minute newer than the replayed change").isEqualTo("{}");
    }

    @Test
    @DisplayName("comments written before a document goes to the trash come back with it")
    void commentsComeBackWithTheDocument() {
        final ChaosRun run = new ChaosRun("comments through the trash", 0);
        final String id = this.document.substring(this.document.lastIndexOf('/') + 1);
        for (int device = 0; device < DEVICES; device++) {
            final HttpTestClient.Answer written = run.send(this.devices.get(device), "POST", this.document
                    + "/comments", HttpTestClient.json(Map.of("body", "Comment " + device, "anchor",
                    Map.of("$payload", ContributorFixture.NOTE, "version", 1, "data", Map.of("text", "quay")))),
                    Map.of());
            assertThat(written.status()).as(written.body()).isEqualTo(201);
        }

        final HttpTestClient.Answer trashed = run.send(this.owner, "POST", this.project + "/entries/deletions",
                HttpTestClient.json(Map.of("entries", List.of(Map.of("entry", "document", "id", id, "version",
                        0)))), Map.of());
        assertThat(trashed.status()).as(trashed.body()).isEqualTo(200);
        final HttpTestClient.Answer undone = run.send(this.owner, "POST", this.project + "/entries/deletions/"
                + trashed.tree().get("deletion").stringValue() + "/undo", null, Map.of());

        assertThat(undone.status()).as(undone.body()).isEqualTo(200);
        assertThat(this.comments(run)).containsExactly("Comment 0", "Comment 1", "Comment 2");
    }

    /**
     * Returns the seeds of {@link #preferencesAtTheSameMoment}: 4, 7, 11 in the long run, 4 in the gate.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream preferencesAtTheSameMomentSeeds() {
        return ChaosRun.seeds(1, 4, 7, 11);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("preferencesAtTheSameMomentSeeds")
    @DisplayName("devices changing different settings at the same moment keep every change")
    void preferencesAtTheSameMoment(final long seed) {
        final ChaosRun run = new ChaosRun("document preferences, at the same moment", seed);
        final Map<String, Integer> values = new TreeMap<>();

        for (int round = 0; round < 10; round++) {
            final List<String> free = new ArrayList<>(SETTINGS);
            final List<Callable<HttpTestClient.Answer>> tasks = new ArrayList<>();
            final List<String> sent = new ArrayList<>();
            for (int device = 0; device < DEVICES; device++) {
                final String setting = free.remove(run.below(free.size()));
                final Integer value = run.chance(0.2) && values.containsKey(setting) ? null : round * 10 + device;
                final Map<String, Object> view = new LinkedHashMap<>();
                view.put(setting, value);
                final String patch = HttpTestClient.json(Map.of("view", view));
                final HttpTestClient client = this.devices.get(device);
                tasks.add(() -> client.send("PATCH", this.document + "/preferences/" + ContributorFixture.ID, patch,
                        Map.of(MODULE_HEADER, ContributorFixture.ID)));
                sent.add(patch);
                if (value == null) {
                    values.remove(setting);
                } else {
                    values.put(setting, value);
                }
            }
            final List<HttpTestClient.Answer> answers = run.burst(tasks);
            for (int device = 0; device < DEVICES; device++) {
                final HttpTestClient.Answer answer = answers.get(device);
                run.step("burst " + round + ": device " + device + " PATCH " + sent.get(device) + " -> "
                        + answer.status());
                run.require(answer.status() == 200, () -> "a change of a setting nobody else touched was refused "
                        + "with " + answer.status() + ": " + answer.body());
            }
            final String expected = HttpTestClient.json(Map.of("view", values));
            final String shown = run.send(this.devices.get(0), "GET", this.document + "/preferences", null,
                    Map.of()).tree().get("namespaces").get(ContributorFixture.ID).toString();
            run.require(same(expected, shown), () -> "the preferences are " + shown + " but must be " + expected
                    + "; a change the server accepted is gone");
        }
    }

    /**
     * Returns the seeds of {@link #commentsAcrossTheTrash}: 4, 7, 11 in the long run, 4 in the gate.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream commentsAcrossTheTrashSeeds() {
        return ChaosRun.seeds(1, 4, 7, 11);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("commentsAcrossTheTrashSeeds")
    @DisplayName("comments written while the document goes to the trash and comes back are all kept")
    void commentsAcrossTheTrash(final long seed) {
        final ChaosRun run = new ChaosRun("comments against the trash", seed);
        final Set<String> accepted = new TreeSet<>();
        final String id = this.document.substring(this.document.lastIndexOf('/') + 1);

        for (int round = 0; round < 8; round++) {
            final long version = run.send(this.owner, "GET", this.document + "?open=false", null, Map.of()).tree()
                    .get("summary").get("version").longValue();
            final List<Callable<HttpTestClient.Answer>> tasks = new ArrayList<>();
            final List<String> bodies = new ArrayList<>();
            for (int device = 0; device < DEVICES; device++) {
                final String body = "round " + round + " device " + device + " seed " + seed;
                final HttpTestClient client = this.devices.get(device);
                bodies.add(body);
                tasks.add(() -> client.send("POST", this.document + "/comments", HttpTestClient.json(Map.of("body",
                        body, "anchor", Map.of("$payload", ContributorFixture.NOTE, "version", 1, "data",
                                Map.of("text", "quay"))))));
            }
            final boolean trash = run.chance(0.8);
            if (trash) {
                tasks.add(() -> this.owner.send("POST", this.project + "/entries/deletions", HttpTestClient.json(
                        Map.of("entries", List.of(Map.of("entry", "document", "id", id, "version", version))))));
            }
            final List<HttpTestClient.Answer> answers = run.burst(tasks);
            for (int device = 0; device < DEVICES; device++) {
                final HttpTestClient.Answer answer = answers.get(device);
                run.step("burst " + round + ": comment \"" + bodies.get(device) + "\" -> " + answer.status());
                run.require(answer.status() == 201 || answer.status() == 404, () -> "a comment answered "
                        + answer.status() + ": " + answer.body());
                if (answer.status() == 201) {
                    accepted.add(bodies.get(device));
                }
            }
            if (trash) {
                final HttpTestClient.Answer trashed = answers.get(DEVICES);
                run.step("burst " + round + ": trash base v" + version + " -> " + trashed.status());
                run.require(trashed.status() == 200, () -> "the trash answered " + trashed.status() + ": "
                        + trashed.body());
                final HttpTestClient.Answer gone = run.send(this.devices.get(0), "GET", this.document + "/comments",
                        null, Map.of());
                run.require(gone.status() == 404, () -> "the comments of a document in the trash read as "
                        + gone.status());
                final HttpTestClient.Answer undone = run.send(this.owner, "POST", this.project
                        + "/entries/deletions/" + trashed.tree().get("deletion").stringValue() + "/undo", null,
                        Map.of());
                run.step("undo -> " + undone.status());
                run.require(undone.status() == 200, () -> "the document did not come back: " + undone.body());
            }
            final Set<String> kept = this.comments(run);
            run.require(kept.equals(accepted), () -> "the server accepted the comments " + accepted
                    + " but the document has " + kept);
        }
    }

    /**
     * Returns the seeds of {@link #sideStateAcrossEveryWayToTheTrash}: 3, 6, 9 in the long run, 3 in the gate.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream sideStateAcrossEveryWayToTheTrashSeeds() {
        return ChaosRun.seeds(1, 3, 6, 9);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("sideStateAcrossEveryWayToTheTrashSeeds")
    @DisplayName("replies, edits, resolutions and preferences sent while the document goes to the trash, by any way "
            + "there, are kept when accepted and absent when refused")
    void sideStateAcrossEveryWayToTheTrash(final long seed) {
        final ChaosRun run = new ChaosRun("side state against every way to the trash", seed);
        final HttpTestClient.Answer dock = this.owner.send("POST", this.project + "/folders", HttpTestClient.json(
                Map.of("name", "Dock")));
        assertThat(dock.status()).as(dock.body()).isEqualTo(201);
        final String folder = dock.tree().get("id").stringValue();
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", ContributorFixture.ID, "type", "sheet", "name", "Pier",
                        "folder", folder)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final String pier = created.location();
        final String id = pier.substring(pier.lastIndexOf('/') + 1);
        final HttpTestClient author = this.devices.get(1);
        final Map<String, String> threads = new TreeMap<>();
        Integer setting = null;

        for (int round = 0; round < 6; round++) {
            final int number = round;
            final String first = "round " + round + " seed " + seed;
            final HttpTestClient.Answer opened = author.send("POST", pier + "/comments", HttpTestClient.json(Map.of(
                    "body", first, "anchor", Map.of("$payload", ContributorFixture.NOTE, "version", 1, "data",
                            Map.of("text", "quay")))));
            run.require(opened.status() == 201, () -> "the thread was not created: " + opened.body());
            final String thread = opened.tree().get("id").stringValue();
            final long version = run.send(this.owner, "GET", pier + "?open=false", null, Map.of()).tree()
                    .get("summary").get("version").longValue();
            final long folderVersion = this.folderVersion(run, folder);

            final List<Callable<HttpTestClient.Answer>> tasks = new ArrayList<>();
            tasks.add(() -> this.devices.get(0).send("POST", pier + "/comments/" + thread + "/replies",
                    HttpTestClient.json(Map.of("body", first + " reply"))));
            tasks.add(() -> author.send("PATCH", pier + "/comments/" + thread + "/comments/" + thread,
                    HttpTestClient.json(Map.of("body", first + " edited"))));
            tasks.add(() -> this.devices.get(2).send("POST", pier + "/comments/" + thread + "/resolve", null));
            tasks.add(() -> this.ownerToo.send("PATCH", pier + "/preferences/" + ContributorFixture.ID,
                    "{\"view\":{\"round\":" + number + "}}", Map.of(MODULE_HEADER, ContributorFixture.ID)));
            final int way = run.chance(0.85) ? run.below(4) : -1;
            final String entries = this.project + "/entries/deletions";
            switch (way) {
                case 0 -> tasks.add(() -> this.owner.send("POST", entries, HttpTestClient.json(Map.of("entries",
                        List.of(Map.of("entry", "document", "id", id, "version", version))))));
                case 1 -> tasks.add(() -> this.owner.send("DELETE", pier + "?version=" + version, null));
                case 2 -> tasks.add(() -> this.owner.send("DELETE", this.project + "/folders/" + folder
                        + "?mode=EVERYTHING&version=" + folderVersion, null));
                case 3 -> tasks.add(() -> this.owner.send("POST", entries, HttpTestClient.json(Map.of("entries",
                        List.of(Map.of("entry", "folder", "id", folder, "version", folderVersion))))));
                default -> {
                    // No deletion this round: everything must be accepted.
                }
            }
            final List<HttpTestClient.Answer> answers = run.burst(tasks);
            final List<String> names = List.of("reply", "edit", "resolve", "preference");
            for (int index = 0; index < names.size(); index++) {
                final HttpTestClient.Answer answer = answers.get(index);
                final String name = names.get(index);
                run.step("burst " + round + ": " + name + " -> " + answer.status());
                final boolean accepted = answer.status() == 200;
                run.require(accepted || (way >= 0 && answer.status() == 404), () -> "the " + name + " answered "
                        + answer.status() + ": " + answer.body());
            }
            if (way >= 0) {
                final HttpTestClient.Answer trashed = answers.get(names.size());
                run.step("burst " + round + ": trash by way " + way + " -> " + trashed.status());
                run.require(trashed.status() == 200, () -> "the trash answered " + trashed.status() + ": "
                        + trashed.body());
                final HttpTestClient.Answer gone = run.send(this.devices.get(0), "GET", pier + "/comments", null,
                        Map.of());
                run.require(gone.status() == 404, () -> "the comments of a document in the trash read as "
                        + gone.status());
                final HttpTestClient.Answer undone = run.send(this.owner, "POST", this.project + (way == 2
                        ? "/folders/deletions/" : "/entries/deletions/") + trashed.tree().get("deletion")
                        .stringValue() + "/undo", null, Map.of());
                run.step("undo -> " + undone.status());
                run.require(undone.status() == 200, () -> "the document did not come back: " + undone.body());
            }

            threads.put(thread, (answers.get(1).status() == 200 ? first + " edited" : first) + " | "
                    + (answers.get(0).status() == 200 ? first + " reply" : "") + " | "
                    + (answers.get(2).status() == 200 ? "resolved" : "open"));
            if (answers.get(3).status() == 200) {
                setting = round;
            }
            final Map<String, String> kept = new TreeMap<>();
            final HttpTestClient.Answer read = run.send(this.owner, "GET", pier + "/comments?state=all", null,
                    Map.of());
            run.require(read.status() == 200, () -> "the comments read as " + read.status() + ": " + read.body());
            for (final JsonNode found : read.tree().get("threads")) {
                final JsonNode comments = found.get("comments");
                kept.put(found.get("id").stringValue(), text(comments.get(0).get("body")) + " | "
                        + (comments.size() > 1 ? text(comments.get(1).get("body")) : "") + " | "
                        + (found.get("resolved").booleanValue() ? "resolved" : "open"));
            }
            run.require(kept.equals(threads), () -> "by the answers the threads are " + threads + " but the "
                    + "document has " + kept);
            final JsonNode stored = run.send(this.ownerToo, "GET", pier + "/preferences", null, Map.of()).tree()
                    .get("namespaces").get(ContributorFixture.ID);
            final String shown = stored == null ? "{}" : stored.toString();
            final String expected = setting == null ? "{}" : "{\"view\":{\"round\":" + setting + "}}";
            run.require(same(expected, shown), () -> "by the answers the preferences are " + expected + " but the "
                    + "document has " + shown);
        }
    }

    /**
     * Reads the version of a folder at the top of the project.
     *
     * @param run    the run
     * @param folder the folder's id
     * @return its version
     */
    private long folderVersion(@NotNull final ChaosRun run, @NotNull final String folder) {
        final HttpTestClient.Answer tree = run.send(this.owner, "GET", this.project + "/folders", null, Map.of());
        for (final JsonNode found : tree.tree().get("folders")) {
            if (folder.equals(found.get("id").stringValue())) {
                return found.get("version").longValue();
            }
        }
        throw run.failure("the project has no folder " + folder + ": " + tree.body());
    }

    /**
     * Reads the first comment of every thread on the document.
     *
     * @param run the run
     * @return the comments' texts
     */
    @NotNull
    private Set<String> comments(@NotNull final ChaosRun run) {
        final HttpTestClient.Answer read = run.send(this.owner, "GET", this.document + "/comments?state=all", null,
                Map.of());
        run.require(read.status() == 200, () -> "the comments read as " + read.status() + ": " + read.body());
        final Set<String> bodies = new TreeSet<>();
        for (final JsonNode thread : read.tree().get("threads")) {
            final boolean fresh = bodies.add(text(thread.get("comments").get(0).get("body")));
            run.require(fresh, () -> "a comment is on the document twice: " + read.body());
        }
        return bodies;
    }

    /**
     * Tells whether two JSON texts hold the same value, whatever the order of their keys.
     *
     * @param first  one text
     * @param second the other text
     * @return whether they do
     */
    private static boolean same(@NotNull final String first, @NotNull final String second) {
        return MAPPER.readTree(first).equals(MAPPER.readTree(second));
    }

    /**
     * Reads a text value.
     *
     * @param value the value, or {@code null}
     * @return the text, empty for no value
     */
    @NotNull
    private static String text(@Nullable final JsonNode value) {
        return value == null || value.isNull() ? "" : value.stringValue();
    }
}
