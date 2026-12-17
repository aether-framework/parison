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

package de.splatgames.parison.server.content.problem.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore;
import de.splatgames.parison.server.content.problem.service.CountingChecks;
import de.splatgames.parison.server.content.problem.service.ProblemChecks;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Tests that the problems list tells the truth while documents are saved, trashed, restored, renamed and hidden: a
 * seeded model of the project predicts every problem, a broken reference appears exactly once and is gone once its
 * target is back, and a hidden document is never named.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ProblemTruthChaosTest {

    /**
     * Reads the element a missing-element problem names.
     */
    private static final Pattern ELEMENT = Pattern.compile("^Points to \"(.*)\" in (.*), which no longer holds it\\.$");

    /**
     * The items a shelf may hold.
     */
    private static final List<String> ITEMS = List.of("rope", "lamp", "gem", "bad", "noted");

    /**
     * The source of the shelf checks' runs.
     */
    private static final String SHELF_CHECKS = "document:acme.ledger/shelf";

    /**
     * The source of the ledger's first project check, which reports shelves no note refers to.
     */
    private static final String LONELY_CHECK = "project:acme.ledger#0";

    /**
     * How many shelves the test of what a pass reads makes.
     */
    private static final int SHELVES = 50;

    /**
     * The server's port.
     */
    @LocalServerPort
    private int port;

    /**
     * Runs the checks.
     */
    @Autowired
    private ProblemChecks checks;

    /**
     * The stored problems and runs.
     */
    @Autowired
    private ProblemStore store;

    /**
     * The server's beans, for a second runner of the checks.
     */
    @Autowired
    private ApplicationContext context;

    /**
     * Creates the test.
     */
    ProblemTruthChaosTest() {
    }

    /**
     * Points the server at the ledger module.
     *
     * @param registry the property registry
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", () -> ProblemRig.modulesDirectory().toString());
    }

    /**
     * Returns the seeds of {@link #truth}: two in the gate, six in the long run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream truthSeeds() {
        return ChaosRun.seeds(2, 7, 11, 19, 23, 42, 101);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("truthSeeds")
    @DisplayName("every problem the model predicts is listed exactly once, for the owner and for a narrowed editor")
    void truth(final long seed) {
        final ChaosRun run = new ChaosRun("problems while documents change", seed);
        final ProblemRig rig = new ProblemRig(this.port, this.checks);
        final Model model = new Model();
        for (int index = 0; index < 3; index++) {
            this.add(rig, model, "shelf", index == 2);
            this.add(rig, model, "note", index == 2);
        }
        this.compare(run, rig, model);
        for (int step = 0; step < 14; step++) {
            this.step(run, rig, model);
            if (step % 2 == 1) {
                this.compare(run, rig, model);
            }
        }
        this.compare(run, rig, model);
        for (final String deletion : new ArrayList<>(model.trashed.keySet())) {
            run.step("undo " + deletion);
            rig.undo(deletion);
            model.restore(deletion);
        }
        this.compare(run, rig, model);
    }

    @Test
    @DisplayName("a document check's problems are replaced by its next run, and a failing run keeps the last ones")
    void documentChecks() {
        final ProblemRig rig = new ProblemRig(this.port, this.checks);
        final String shelf = rig.create("shelf", "Pantry", false);
        final String note = rig.create("note", "Index", false);
        rig.note(note, List.of(shelf), List.of());
        rig.shelf(shelf, List.of("bad", "rope", "bad"));
        assertThat(codes(rig.problems(rig.owner), shelf)).containsExactly("bad-item", "bad-item");

        rig.shelf(shelf, List.of("rope", "bad", "boom"));
        assertThat(codes(rig.problems(rig.owner), shelf)).as("a failing check keeps the problems it found before")
                .containsExactly("bad-item", "bad-item");

        rig.shelf(shelf, List.of("rope"));
        assertThat(codes(rig.problems(rig.owner), shelf)).isEmpty();
        final JsonNode one = rig.settled(rig.owner, rig.project + "/documents/" + shelf + "/problems");
        assertThat(one.get("problems")).isEmpty();
    }

    @Test
    @DisplayName("a document check runs again when a document it read changes, trashed or restored, though its own "
            + "document stays the same")
    void documentChecksFollowWhatTheyRead() {
        final ProblemRig rig = new ProblemRig(this.port, this.checks);
        final String shelf = rig.create("shelf", "Cellar", false);
        final String note = rig.create("note", "Inventory", false);
        rig.shelf(shelf, List.of("noted"));
        assertThat(codes(rig.problems(rig.owner), shelf)).contains("unnoted");

        rig.note(note, List.of(shelf), List.of());
        assertThat(codes(rig.problems(rig.owner), shelf)).as("a note refers to the shelf now").isEmpty();

        final String deletion = rig.trash(note);
        assertThat(codes(rig.problems(rig.owner), shelf)).as("the note referring to it is in the trash")
                .containsExactlyInAnyOrder("unnoted", "lonely-shelf");

        rig.undo(deletion);
        assertThat(codes(rig.problems(rig.owner), shelf)).as("the note is back").isEmpty();
    }

    @Test
    @DisplayName("a document check that failed runs again once a document it read before failing changes")
    void failedDocumentChecksFollowWhatTheyRead() {
        final ProblemRig rig = new ProblemRig(this.port, this.checks);
        final String shelf = rig.create("shelf", "Vault", false);
        final String note = rig.create("note", "Catalog", false);
        rig.shelf(shelf, List.of("bad"));
        rig.note(note, List.of(shelf), List.of());
        assertThat(codes(rig.problems(rig.owner), shelf)).containsExactly("bad-item");

        rig.shelf(shelf, List.of("fragile"));
        assertThat(codes(rig.problems(rig.owner), shelf)).as("the failing run keeps what the last one found")
                .containsExactly("bad-item");
        assertThat(this.run(rig, shelf).failure()).as("the run failed").isNotNull();

        rig.note(note, List.of(), List.of());
        assertThat(codes(rig.problems(rig.owner), shelf)).as("the note it read no longer refers to it")
                .containsExactly("lonely-shelf");
        assertThat(this.run(rig, shelf).failure()).isNull();
    }

    @Test
    @DisplayName("a document check runs again when a document it read is renamed")
    void documentChecksFollowRenames() {
        final ProblemRig rig = new ProblemRig(this.port, this.checks);
        final String shelf = rig.create("shelf", "Larder", true);
        final String note = rig.create("note", "Elsewhere", false);
        rig.note(note, List.of(shelf), List.of());
        rig.shelf(shelf, List.of("echo"));
        assertThat(codes(rig.problems(rig.owner), shelf)).containsExactly("no-echo");

        rig.rename(note, "Larder");
        assertThat(codes(rig.problems(rig.owner), shelf)).as("a note carries the shelf's name now").isEmpty();

        rig.rename(note, "Gone");
        assertThat(codes(rig.problems(rig.owner), shelf)).containsExactly("no-echo");
        try (CountingChecks fresh = new CountingChecks(this.context)) {
            assertThat(fresh.status(rig.projectId).stale()).isFalse();
            fresh.show(UUID.fromString(note), "Larder", this.version(rig, note));
            assertThat(fresh.status(rig.projectId).stale()).as("only the name of the note it read differs").isTrue();
        }
    }

    @Test
    @DisplayName("a document check does not run again when only documents of a type it did not read change")
    void documentChecksIgnoreWhatTheyDidNotRead() {
        final ProblemRig rig = new ProblemRig(this.port, this.checks);
        final String reader = rig.create("shelf", "Reader", false);
        final String plain = rig.create("shelf", "Plain", false);
        final String other = rig.create("shelf", "Other", false);
        final String note = rig.create("note", "Memo", false);
        rig.shelf(reader, List.of("noted"));
        rig.shelf(plain, List.of("rope"));
        assertThat(codes(rig.problems(rig.owner), reader)).contains("unnoted");
        final ProblemStore.Run readerRun = this.run(rig, reader);
        final ProblemStore.Run plainRun = this.run(rig, plain);

        rig.shelf(other, List.of("lamp"));
        rig.problems(rig.owner);
        assertThat(this.run(rig, reader)).as("a shelf changed, and the check of the reader read only notes")
                .isEqualTo(readerRun);

        rig.note(note, List.of(reader, plain, other), List.of());
        assertThat(codes(rig.problems(rig.owner), reader)).as("the note refers to the reader").isEmpty();
        assertThat(this.run(rig, reader).computedAt()).isAfter(readerRun.computedAt());
        assertThat(this.run(rig, plain)).as("a note changed, and the check of the plain shelf read nothing")
                .isEqualTo(plainRun);
    }

    @Test
    @DisplayName("a pass that reruns every shelf check reads each shelf a bounded number of times, though every "
            + "shelf's check reads all shelves, and lets go of what it read; also for runs stored before their reads "
            + "were kept")
    void passesReadEachDocumentBoundedTimes() {
        final ProblemRig rig = new ProblemRig(this.port, this.checks);
        final List<String> shelves = new ArrayList<>();
        for (int index = 0; index < SHELVES; index++) {
            final String shelf = rig.create("shelf", "Twin " + index, false);
            rig.shelf(shelf, List.of("twin"));
            shelves.add(shelf);
        }
        rig.problems(rig.owner);
        try (CountingChecks counting = new CountingChecks(this.context)) {
            for (final boolean forget : List.of(false, true)) {
                counting.reset();
                counting.stale(rig.projectId, SHELF_CHECKS, forget);
                counting.pass(rig.projectId);
                assertThat(counting.reads()).as("every shelf check ran again in this pass, forgetting " + forget)
                        .isGreaterThanOrEqualTo(SHELVES)
                        .as("each shelf is read for its own check and once for all checks that list the shelves")
                        .isLessThanOrEqualTo(2 * SHELVES + 10);
                assertThat(counting.listings()).as("the project's documents are listed once per pass, not per run")
                        .isLessThanOrEqualTo(2);
                assertThat(counting.held()).as("the pass let go of the shelves once no run was left to read them")
                        .isZero();
                assertThat(this.run(rig, shelves.get(3)).reads()).containsExactly("acme.ledger/shelf");
            }

            final UUID first = UUID.fromString(shelves.stream().min(Comparator.naturalOrder()).orElseThrow());
            counting.garble(first, true);
            counting.reset();
            counting.stale(rig.projectId, SHELF_CHECKS, true);
            counting.pass(rig.projectId);
            assertThat(counting.reads()).as("the first run with no known reads read nothing, and the others still "
                    + "share their reads").isLessThanOrEqualTo(2 * SHELVES + 10);
            assertThat(counting.held()).isZero();
            counting.garble(first, false);

            counting.reset();
            assertThat(counting.status(rig.projectId).stale()).isFalse();
            assertThat(counting.reads()).as("telling the status reads no document").isZero();
            assertThat(counting.listings()).isEqualTo(1);
        }
    }

    @Test
    @DisplayName("a document check runs again when a document it read was in the trash while it ran and came back "
            + "unchanged, and not while the document stays unreadable")
    void documentChecksFollowWhatTheyActuallyRead() {
        final ProblemRig rig = new ProblemRig(this.port, this.checks);
        final String shelf = rig.create("shelf", "Crate", false);
        final String note = rig.create("note", "Manifest", false);
        rig.shelf(shelf, List.of("noted"));
        rig.note(note, List.of(shelf), List.of());
        assertThat(codes(rig.problems(rig.owner), shelf)).doesNotContain("unnoted");
        try (CountingChecks racing = new CountingChecks(this.context)) {
            racing.stale(rig.projectId, SHELF_CHECKS, false);
            racing.hide(UUID.fromString(note), true);
            racing.pass(rig.projectId);
            assertThat(this.stored(rig, shelf)).as("the run missed the note").contains("unnoted");

            racing.hide(UUID.fromString(note), false);
            assertThat(racing.status(rig.projectId).stale()).as("the note it missed is back with the same version")
                    .isTrue();
            racing.pass(rig.projectId);
            assertThat(this.stored(rig, shelf)).doesNotContain("unnoted");

            racing.stale(rig.projectId, SHELF_CHECKS, false);
            racing.garble(UUID.fromString(note), true);
            racing.pass(rig.projectId);
            assertThat(this.stored(rig, shelf)).as("the run could not read the note").contains("unnoted");
            assertThat(racing.status(rig.projectId).stale()).as("the note still cannot be read, nothing changed")
                    .isFalse();
        }
    }

    @Test
    @DisplayName("a stored problem carries the version of its document that its run read, not the one listed before")
    void problemsCarryTheVersionTheirRunRead() {
        final ProblemRig rig = new ProblemRig(this.port, this.checks);
        final String shelf = rig.create("shelf", "Bin", false);
        rig.shelf(shelf, List.of("bad"));
        assertThat(codes(rig.problems(rig.owner), shelf)).contains("bad-item");
        final long version = this.version(rig, shelf);
        try (CountingChecks racing = new CountingChecks(this.context)) {
            racing.stale(rig.projectId, SHELF_CHECKS, false);
            racing.show(UUID.fromString(shelf), "Bin", version - 1);
            racing.pass(rig.projectId);
        }
        assertThat(this.store.problems(rig.projectId, UUID.fromString(shelf))).filteredOn(problem -> problem.run()
                .source().equals(SHELF_CHECKS)).extracting(ProblemStore.Stored::documentVersion)
                .containsExactly(version);
    }

    @Test
    @DisplayName("a document check whose read of a type ran out of time keeps its last problems, counts the type as "
            + "read and runs again, also when it caught the failure and carried on")
    void timedOutReadsKeepChecksStale() {
        final ProblemRig rig = new ProblemRig(this.port, this.checks);
        final String hushed = rig.create("shelf", "Hushed", false);
        final String quiet = rig.create("shelf", "Quiet", false);
        final String first = rig.create("note", "First", false);
        final String second = rig.create("note", "Second", false);
        rig.shelf(hushed, List.of("hushed"));
        rig.shelf(quiet, List.of("noted"));
        rig.note(first, List.of(hushed), List.of());
        rig.note(second, List.of(hushed), List.of());
        assertThat(codes(rig.problems(rig.owner), hushed)).contains("hushed");
        assertThat(this.stored(rig, quiet)).containsExactly("unnoted");
        try (CountingChecks slow = new CountingChecks(this.context)) {
            slow.stale(rig.projectId, SHELF_CHECKS, false);
            slow.slow(UUID.fromString(first), Duration.ofSeconds(6));
            slow.slow(UUID.fromString(second), Duration.ofSeconds(6));
            slow.pass(rig.projectId);
            assertThat(this.stored(rig, hushed)).as("the check that carried on without the notes erased nothing")
                    .containsExactly("hushed");
            assertThat(this.stored(rig, quiet)).as("the check that failed keeps its problems")
                    .containsExactly("unnoted");
            for (final String shelf : List.of(hushed, quiet)) {
                assertThat(this.run(rig, shelf).reads()).as("the notes count as read").contains("acme.ledger/note");
                assertThat(this.run(rig, shelf).failure()).as("the run is stored as failed").isNotNull();
            }
            assertThat(slow.status(rig.projectId).stale()).as("runs whose read failed run again").isTrue();

            slow.slow(UUID.fromString(first), null);
            slow.slow(UUID.fromString(second), null);
            slow.pass(rig.projectId);
            assertThat(this.stored(rig, hushed)).containsExactly("hushed");
            assertThat(this.run(rig, hushed).failure()).isNull();
            assertThat(slow.status(rig.projectId).stale()).isFalse();
        }
    }

    @Test
    @DisplayName("a problem a check reports on a document other than its subject carries the version of that document "
            + "its run read, not the one listed before")
    void problemsOnOtherDocumentsCarryTheVersionTheirRunRead() {
        final ProblemRig rig = new ProblemRig(this.port, this.checks);
        final String shelf = rig.create("shelf", "Loner", false);
        assertThat(codes(rig.problems(rig.owner), shelf)).contains("lonely-shelf");
        final long version = this.version(rig, shelf);
        try (CountingChecks racing = new CountingChecks(this.context)) {
            racing.stale(rig.projectId, LONELY_CHECK, false);
            racing.show(UUID.fromString(shelf), "Loner", version - 1);
            racing.pass(rig.projectId);
        }
        assertThat(this.store.problems(rig.projectId, UUID.fromString(shelf))).filteredOn(problem -> problem.run()
                .source().equals(LONELY_CHECK)).extracting(ProblemStore.Stored::documentVersion)
                .containsExactly(version);
    }

    @Test
    @DisplayName("after a restart no check runs again until a document it read changes")
    void restartKeepsWhatChecksRead() {
        final ProblemRig rig = new ProblemRig(this.port, this.checks);
        final String reader = rig.create("shelf", "Reader", false);
        final String twin = rig.create("shelf", "Twin", false);
        final String fragile = rig.create("shelf", "Fragile", false);
        final String note = rig.create("note", "Memo", false);
        rig.shelf(reader, List.of("noted"));
        rig.shelf(twin, List.of("twin"));
        rig.note(note, List.of(fragile), List.of());
        rig.shelf(fragile, List.of("fragile"));
        assertThat(codes(rig.problems(rig.owner), reader)).contains("unnoted");
        assertThat(this.run(rig, fragile).failure()).isNotNull();

        try (CountingChecks restarted = new CountingChecks(this.context)) {
            assertThat(restarted.status(rig.projectId).stale()).as("a fresh runner finds every run current").isFalse();
            restarted.pass(rig.projectId);
            assertThat(restarted.reads()).as("a fresh runner's pass runs nothing").isZero();
        }
    }

    /**
     * Returns the codes of the stored problems of a shelf's checks, as stored.
     *
     * @param rig   the project
     * @param shelf the shelf
     * @return the codes
     */
    @NotNull
    private List<String> stored(@NotNull final ProblemRig rig, @NotNull final String shelf) {
        return this.store.problems(rig.projectId, UUID.fromString(shelf)).stream().filter(problem -> problem.run()
                .source().equals(SHELF_CHECKS)).map(ProblemStore.Stored::code).toList();
    }

    /**
     * Returns the stored version of a document.
     *
     * @param rig      the project
     * @param document the document
     * @return the version
     */
    private long version(@NotNull final ProblemRig rig, @NotNull final String document) {
        return this.store.documents(rig.projectId).stream().filter(listed -> listed.id().toString()
                .equals(document)).findFirst().orElseThrow().version();
    }

    /**
     * Returns the stored run of a shelf's checks.
     *
     * @param rig   the project
     * @param shelf the shelf
     * @return the run
     */
    @NotNull
    private ProblemStore.Run run(@NotNull final ProblemRig rig, @NotNull final String shelf) {
        final ProblemStore.Run run = this.store.runs(rig.projectId).get(new ProblemStore.RunKey(SHELF_CHECKS, shelf));
        assertThat(run).as("the run of the checks of " + shelf).isNotNull();
        return run;
    }

    @Test
    @DisplayName("a project check runs again when a document it watches changes, trashed or restored")
    void projectChecks() {
        final ProblemRig rig = new ProblemRig(this.port, this.checks);
        final String shelf = rig.create("shelf", "Attic", false);
        final String note = rig.create("note", "Ledger", false);
        assertThat(codes(rig.problems(rig.owner), shelf)).containsExactly("lonely-shelf");

        rig.note(note, List.of(shelf), List.of());
        assertThat(codes(rig.problems(rig.owner), shelf)).isEmpty();

        final String deletion = rig.trash(note);
        assertThat(codes(rig.problems(rig.owner), shelf)).as("the note referring to it is in the trash")
                .containsExactly("lonely-shelf");

        rig.undo(deletion);
        assertThat(codes(rig.problems(rig.owner), shelf)).as("the note is back").isEmpty();
        final JsonNode problem = rig.problems(rig.owner).get("problems");
        assertThat(problem).isEmpty();
    }

    /**
     * Returns the codes of the problems of one document, in the listed order.
     *
     * @param listing  the problems
     * @param document the document
     * @return the codes
     */
    @NotNull
    private static List<String> codes(@NotNull final JsonNode listing, @NotNull final String document) {
        return listing.get("problems").valueStream().filter(item -> item.get("documentId").stringValue()
                .equals(document)).map(item -> item.get("code").stringValue()).toList();
    }

    /**
     * Creates a document and enters it into the model.
     *
     * @param rig    the project
     * @param model  the model
     * @param type   {@code shelf} or {@code note}
     * @param secret whether it lies in the secret folder
     */
    private void add(@NotNull final ProblemRig rig, @NotNull final Model model, @NotNull final String type,
                     final boolean secret) {
        final String name = "zq" + type + model.counter++;
        final String id = rig.create(type, name, secret);
        model.names.put(id, name);
        if (secret) {
            model.secret.add(id);
        }
        if (type.equals("shelf")) {
            model.shelves.put(id, List.of());
        } else {
            model.notes.put(id, new NoteModel(List.of(), List.of()));
        }
    }

    /**
     * Runs one random operation on the project and the model.
     *
     * @param run   the chaos run
     * @param rig   the project
     * @param model the model
     */
    private void step(@NotNull final ChaosRun run, @NotNull final ProblemRig rig, @NotNull final Model model) {
        final int choice = run.below(7);
        final List<String> shelves = new ArrayList<>(model.shelves.keySet());
        final List<String> notes = new ArrayList<>(model.notes.keySet());
        if (choice == 0 && !shelves.isEmpty()) {
            final String shelf = run.pick(shelves);
            final List<String> items = new ArrayList<>();
            for (final String item : ITEMS) {
                if (run.chance(0.5)) {
                    items.add(item);
                }
            }
            run.step("shelf " + shelf + " holds " + items);
            rig.shelf(shelf, items);
            model.shelves.put(shelf, List.copyOf(items));
        } else if (choice <= 2 && !notes.isEmpty()) {
            final String note = run.pick(notes);
            final List<String> known = new ArrayList<>(model.names.keySet());
            final List<String> documents = new ArrayList<>();
            final List<List<String>> items = new ArrayList<>();
            for (int count = run.below(3); count > 0; count--) {
                documents.add(run.chance(0.15) ? UUID.randomUUID().toString() : run.pick(known));
            }
            for (int count = run.below(3); count > 0; count--) {
                items.add(List.of(run.pick(known), run.pick(ITEMS)));
            }
            run.step("note " + note + " refers to " + documents + " and " + items);
            rig.note(note, documents, items);
            model.notes.put(note, new NoteModel(List.copyOf(documents), List.copyOf(items)));
        } else if ((choice == 3 && !shelves.isEmpty()) || (choice == 4 && !notes.isEmpty())) {
            final String document = run.pick(choice == 3 ? shelves : notes);
            run.step("trash " + document);
            model.trash(rig.trash(document), document);
        } else if (choice == 5 && !model.trashed.isEmpty()) {
            final String deletion = run.pick(new ArrayList<>(model.trashed.keySet()));
            run.step("undo " + deletion);
            rig.undo(deletion);
            model.restore(deletion);
        } else if (choice == 6 && run.chance(0.5)) {
            model.hidden = !model.hidden;
            run.step(model.hidden ? "hide the secret folder" : "show the secret folder");
            rig.hide(model.hidden);
        } else {
            final List<String> live = new ArrayList<>(shelves);
            live.addAll(notes);
            final String document = run.pick(live);
            final String name = "zqrenamed" + model.counter++;
            run.step("rename " + document + " to " + name);
            rig.rename(document, name);
            model.names.put(document, name);
        }
    }

    /**
     * Compares the listed problems with the model's, for the owner and for the editor.
     *
     * @param run   the chaos run
     * @param rig   the project
     * @param model the model
     */
    private void compare(@NotNull final ChaosRun run, @NotNull final ProblemRig rig, @NotNull final Model model) {
        for (final boolean owner : List.of(true, false)) {
            final JsonNode listing = rig.problems(owner ? rig.owner : rig.editor);
            final List<String> listed = new ArrayList<>();
            final Map<String, Set<String>> paths = new HashMap<>();
            for (final JsonNode item : listing.get("problems")) {
                final String document = item.get("documentId").stringValue();
                final String code = item.get("code").stringValue();
                listed.add(document + " " + code + this.element(run, item));
                if (item.get("source").stringValue().equals("core")) {
                    final String place = item.get("part") + " " + item.get("path").stringValue();
                    run.require(paths.computeIfAbsent(document, key -> new HashSet<>()).add(place),
                            () -> "a broken reference listed twice: " + document + " at " + place);
                }
                run.require(item.get("documentName").stringValue().equals(model.names.get(document)),
                        () -> "the problem names " + item.get("documentName") + " for " + document);
            }
            final List<String> expected = model.expected(owner);
            run.require(sorted(listed).equals(sorted(expected)), () -> (owner ? "owner" : "editor")
                    + " sees " + sorted(listed) + " but the model expects " + sorted(expected));
            if (!owner && model.hidden) {
                final String body = listing.toString();
                for (final String hidden : model.secret) {
                    run.require(!body.contains(hidden) && !body.contains(model.names.get(hidden)),
                            () -> "the editor's problems name the hidden document " + hidden + ": " + body);
                }
            }
        }
    }

    /**
     * Returns the element and target name a missing-element problem names, or an empty string.
     *
     * @param run  the chaos run
     * @param item the problem
     * @return the suffix for comparing
     */
    @NotNull
    private String element(@NotNull final ChaosRun run, @NotNull final JsonNode item) {
        if (!item.get("code").stringValue().equals("missing-element")) {
            return "";
        }
        final Matcher matcher = ELEMENT.matcher(item.get("message").stringValue());
        run.require(matcher.matches(), () -> "unexpected message " + item.get("message"));
        return " " + matcher.group(1) + " in " + matcher.group(2);
    }

    /**
     * Returns a sorted copy.
     *
     * @param values the values
     * @return the sorted copy
     */
    @NotNull
    private static List<String> sorted(@NotNull final List<String> values) {
        return values.stream().sorted().toList();
    }

    /**
     * What a note refers to, in the model.
     *
     * @param documents the documents it refers to
     * @param items     the items it refers to, as shelf and item
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record NoteModel(@NotNull List<String> documents, @NotNull List<List<String>> items) {
    }

    /**
     * The model of the project: which documents live, what they hold, what lies in the trash and what is hidden.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Model {

        /**
         * Every document's current name, the trashed ones included.
         */
        @NotNull
        private final Map<String, String> names = new HashMap<>();

        /**
         * The documents in the secret folder.
         */
        @NotNull
        private final Set<String> secret = new HashSet<>();

        /**
         * The live shelves and their items.
         */
        @NotNull
        private final Map<String, List<String>> shelves = new LinkedHashMap<>();

        /**
         * The live notes.
         */
        @NotNull
        private final Map<String, NoteModel> notes = new LinkedHashMap<>();

        /**
         * The trashed documents by deletion: the document and its content, a shelf's items or a note.
         */
        @NotNull
        private final Map<String, Map.Entry<String, Object>> trashed = new LinkedHashMap<>();

        /**
         * Numbers the names.
         */
        private int counter;

        /**
         * Whether the secret folder is hidden from the editor.
         */
        private boolean hidden;

        /**
         * Creates an empty model.
         */
        Model() {
        }

        /**
         * Moves a document to the trash.
         *
         * @param deletion the deletion
         * @param document the document
         */
        void trash(@NotNull final String deletion, @NotNull final String document) {
            final Object content = this.shelves.containsKey(document) ? this.shelves.remove(document)
                    : this.notes.remove(document);
            this.trashed.put(deletion, Map.entry(document, content));
        }

        /**
         * Brings a trashed document back.
         *
         * @param deletion the deletion
         */
        @SuppressWarnings("unchecked")
        void restore(@NotNull final String deletion) {
            final Map.Entry<String, Object> entry = this.trashed.remove(deletion);
            if (entry.getValue() instanceof NoteModel note) {
                this.notes.put(entry.getKey(), note);
            } else {
                this.shelves.put(entry.getKey(), (List<String>) entry.getValue());
            }
        }

        /**
         * Returns whether a person sees a document.
         *
         * @param owner    whether the person is the owner
         * @param document the document
         * @return whether it is seen
         */
        boolean sees(final boolean owner, @NotNull final String document) {
            return owner || !this.hidden || !this.secret.contains(document);
        }

        /**
         * Returns the problems a person must see, each as document, code and, for a missing element, the element
         * and the target's name.
         *
         * @param owner whether the person is the owner
         * @return the problems
         */
        @NotNull
        List<String> expected(final boolean owner) {
            final List<String> expected = new ArrayList<>();
            final Set<String> referred = new HashSet<>();
            for (final Map.Entry<String, NoteModel> note : this.notes.entrySet()) {
                referred.addAll(note.getValue().documents());
                if (!this.sees(owner, note.getKey())) {
                    continue;
                }
                for (final String target : note.getValue().documents()) {
                    if (!this.present(owner, target)) {
                        expected.add(note.getKey() + " missing-target");
                    }
                }
                for (final List<String> item : note.getValue().items()) {
                    final String shelf = item.get(0);
                    if (!this.shelves.containsKey(shelf) || !this.sees(owner, shelf)) {
                        expected.add(note.getKey() + " missing-target");
                    } else if (!this.shelves.get(shelf).contains(item.get(1))) {
                        expected.add(note.getKey() + " missing-element " + item.get(1) + " in "
                                + this.names.get(shelf));
                    }
                }
            }
            for (final Map.Entry<String, List<String>> shelf : this.shelves.entrySet()) {
                if (!this.sees(owner, shelf.getKey())) {
                    continue;
                }
                for (final String item : shelf.getValue()) {
                    if (item.equals("bad")) {
                        expected.add(shelf.getKey() + " bad-item");
                    }
                }
                if (shelf.getValue().contains("noted") && !referred.contains(shelf.getKey())) {
                    expected.add(shelf.getKey() + " unnoted");
                }
                if (!referred.contains(shelf.getKey())) {
                    expected.add(shelf.getKey() + " lonely-shelf");
                }
            }
            return expected;
        }

        /**
         * Returns whether a document is live and seen.
         *
         * @param owner    whether the person is the owner
         * @param document the document
         * @return whether it is there for the person
         */
        private boolean present(final boolean owner, @Nullable final String document) {
            return document != null && (this.shelves.containsKey(document) || this.notes.containsKey(document))
                    && this.sees(owner, document);
        }
    }
}
