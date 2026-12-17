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
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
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

/**
 * Lets three people save parts, the head and the whole content of one document stored in parts, remove parts, restore
 * earlier states and trash the document in random order over real HTTP, one after the other and at the same moment,
 * and checks after every step that no accepted write destroyed one its sender never saw.
 *
 * <p>A model holds what the document must be: its version, the head with its revision and every part with its
 * revision. A save of parts is accepted exactly when every part and the head it names still have the revision the
 * sender read, a save of the whole content exactly when the document still has the version the sender read, and a
 * refusal names what is outdated and leaves everything as it was. Requests sent at the same moment must have taken
 * effect in some order the model allows, so a save of parts and a save of the whole can never mix into a state
 * neither of them sent.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class DocumentPartsChaosTest {

    /**
     * The directory with the fixture module, whose board is a document stored in parts.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Makes the names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The keys of the parts the people fight over.
     */
    private static final List<String> KEYS = List.of("cells/a", "cells/b", "cells/c");

    /**
     * How many people edit; the first owns the project.
     */
    private static final int PEOPLE = 3;

    /**
     * How many operations a run makes one after the other.
     */
    private static final int STEPS = 60;

    /**
     * How many bursts of concurrent requests a run makes.
     */
    private static final int ROUNDS = 8;

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The people, the owner first.
     */
    private List<HttpTestClient> people;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * The path of the document under test.
     */
    private String document;

    /**
     * The id of the deletion that put the document in the trash last, or {@code null} before the first.
     */
    @Nullable
    private volatile String deletion;

    /**
     * What a kind of operation does.
     */
    private enum Kind {
        /** Reads the head and every part. */
        READ,
        /** Reads the whole content. */
        READ_WHOLE,
        /** Saves the head and some parts, each based on its revision. */
        SAVE_PARTS,
        /** Saves the whole content based on the document's version. */
        SAVE_WHOLE,
        /** Puts the document in the trash based on a version. */
        TRASH,
        /** Brings the document back from the trash. */
        UNDO
    }

    /**
     * A new content of one part.
     *
     * @param key    the part's key
     * @param values the new values, or {@code null} to remove the part
     * @param base   the revision the change is based on
     */
    private record Change(@NotNull String key, @Nullable List<Integer> values, long base) {
    }

    /**
     * One operation of one person.
     *
     * @param kind    what it does
     * @param person  who sends it
     * @param base    the head's revision a save of parts is based on, or the version a save of the whole or the
     *                trash is based on
     * @param title   the new title of the head, or {@code null} to leave the head
     * @param changes the parts a save of parts changes, or every part a save of the whole keeps
     * @param replace whether a save of the whole removes the parts it lacks
     * @param held    whether a save of the whole proves with If-Match that its sender read the whole content
     */
    private record Op(@NotNull Kind kind, int person, long base, @Nullable String title,
                      @NotNull List<Change> changes, boolean replace, boolean held) {

        /**
         * Describes the operation for the log of a run.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "p" + this.person + " " + this.kind + switch (this.kind) {
                case SAVE_PARTS -> (this.title == null ? "" : " head base r" + this.base + " title " + this.title)
                        + " " + this.changes;
                case SAVE_WHOLE -> " base v" + this.base + (this.replace ? " replace" : "")
                        + (this.held ? " If-Match" : "") + " title " + this.title + " " + this.changes;
                case TRASH -> " base v" + this.base;
                default -> "";
            };
        }
    }

    /**
     * One part as the model holds it.
     *
     * @param revision the version of the save that wrote it last
     * @param values   its values
     */
    private record Part(long revision, @NotNull List<Integer> values) {
    }

    /**
     * What the document must be.
     *
     * @param version      the version
     * @param headRevision the version of the save that changed the head last
     * @param title        the head's title
     * @param parts        the parts by key, sorted
     * @param trashed      whether it is in the trash
     */
    private record State(long version, long headRevision, @NotNull String title, @NotNull Map<String, Part> parts,
                         boolean trashed) {

        /**
         * Returns what the server must answer to an operation, and the state after it.
         *
         * @param op the operation
         * @return the status, the outdated keys of a refused save of parts, and the state
         */
        @NotNull
        Expected expect(@NotNull final Op op) {
            return switch (op.kind()) {
                case READ, READ_WHOLE -> new Expected(this.trashed ? 404 : 200, List.of(), this);
                case TRASH -> this.trashed ? new Expected(404, List.of(), this) : op.base() != this.version
                        ? new Expected(409, List.of(), this) : new Expected(200, List.of(), new State(this.version,
                        this.headRevision, this.title, this.parts, true));
                case UNDO -> this.trashed ? new Expected(200, List.of(), new State(this.version, this.headRevision,
                        this.title, this.parts, false)) : new Expected(404, List.of(), this);
                case SAVE_PARTS -> this.expectParts(op);
                case SAVE_WHOLE -> this.expectWhole(op);
            };
        }

        /**
         * Tells whether a read of the server shows this state; of a document in the trash a read shows nothing.
         *
         * @param seen the read
         * @return whether it does
         */
        boolean shownBy(@NotNull final State seen) {
            return this.trashed ? seen.trashed() : this.equals(seen);
        }

        /**
         * Returns what a save of parts must do: all of it, or nothing if anything it names is outdated.
         *
         * @param op the save
         * @return the expectation
         */
        @NotNull
        private Expected expectParts(@NotNull final Op op) {
            if (this.trashed) {
                return new Expected(404, List.of(), this);
            }
            final List<String> conflicts = new ArrayList<>();
            if (op.title() != null && op.base() != this.headRevision) {
                conflicts.add("@head");
            }
            for (final Change change : op.changes()) {
                final Part stored = this.parts.get(change.key());
                if ((stored == null ? 0 : stored.revision()) != change.base()) {
                    conflicts.add(change.key());
                }
            }
            if (!conflicts.isEmpty()) {
                return new Expected(409, List.copyOf(conflicts), this);
            }
            return new Expected(200, List.of(), this.write(op.title(), op.changes(), false));
        }

        /**
         * Returns what a save of the whole content must do.
         *
         * @param op the save
         * @return the expectation
         */
        @NotNull
        private Expected expectWhole(@NotNull final Op op) {
            if (this.trashed) {
                return new Expected(404, List.of(), this);
            }
            if (op.replace() && !op.held()) {
                return new Expected(428, List.of(), this);
            }
            if (op.replace() && op.base() != this.version) {
                return new Expected(412, List.of(), this);
            }
            if (op.base() != this.version) {
                return new Expected(409, List.of(), this);
            }
            final List<Change> changes = new ArrayList<>(op.changes());
            for (final String key : this.parts.keySet()) {
                if (op.changes().stream().noneMatch(change -> change.key().equals(key))) {
                    if (!op.replace()) {
                        return new Expected(409, List.of(), this);
                    }
                    changes.add(new Change(key, null, 0));
                }
            }
            return new Expected(200, List.of(), this.write(op.title(), changes, true));
        }

        /**
         * Returns the state after a save: the version rises once if anything changed, and becomes the revision of
         * the head and of every part that changed.
         *
         * @param newTitle the new title, or {@code null} to leave the head
         * @param changes  the new contents of parts
         * @param always   whether the version rises even when nothing changed, as for a save of the whole
         * @return the state
         */
        @NotNull
        State write(@Nullable final String newTitle, @NotNull final List<Change> changes, final boolean always) {
            final long next = this.version + 1;
            final boolean headChanged = newTitle != null && !newTitle.equals(this.title);
            final Map<String, Part> after = new TreeMap<>(this.parts);
            boolean changed = headChanged;
            for (final Change change : changes) {
                final Part stored = after.get(change.key());
                if (change.values() == null) {
                    changed |= after.remove(change.key()) != null;
                } else if (stored == null || !stored.values().equals(change.values())) {
                    after.put(change.key(), new Part(next, List.copyOf(change.values())));
                    changed = true;
                }
            }
            if (!changed && !always) {
                return this;
            }
            return new State(next, headChanged ? next : this.headRevision, headChanged ? newTitle : this.title,
                    Map.copyOf(after), false);
        }
    }

    /**
     * What the model expects of an operation.
     *
     * @param status    the status the server must answer
     * @param conflicts the keys a refused save of parts must name as outdated, the head as {@code @head}
     * @param after     the state after the operation
     */
    private record Expected(int status, @NotNull List<String> conflicts, @NotNull State after) {
    }

    /**
     * What one person last saw of the document.
     */
    private static final class View {

        /**
         * The head's revision last read.
         */
        private long headRevision;

        /**
         * The parts last read by key; a missing key is a part the person believes absent.
         */
        @NotNull
        private final Map<String, Part> parts = new TreeMap<>();

        /**
         * The whole content last read.
         */
        @NotNull
        private State whole;

        /**
         * Creates the view of a person who saw the document as it was created.
         *
         * @param whole the first state
         */
        View(@NotNull final State whole) {
            this.whole = whole;
        }
    }

    /**
     * A state the document had, with the time of the save that produced it.
     *
     * @param at    the time
     * @param state the state
     */
    private record Snapshot(@NotNull Instant at, @NotNull State state) {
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
        this.people = new ArrayList<>();
        for (int person = 0; person < PEOPLE; person++) {
            this.people.add(admin.createUser(this.port, "board" + person + "x" + suffix));
        }
        this.project = this.people.get(0).send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Board chaos " + suffix))).location();
        assertThat(this.people.get(0).send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        for (int person = 1; person < PEOPLE; person++) {
            assertThat(this.people.get(0).send("PUT", this.project + "/members/board" + person + "x" + suffix,
                    HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        }
        final HttpTestClient.Answer created = this.people.get(0).send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", ContributorFixture.ID, "type", "board", "name", "Harbor")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.document = created.location();
        this.deletion = null;
    }

    /**
     * Returns the seeds of {@link #sequentialInterleavings}: 1, 2, 3, 5, 8, 13 in the long run, 1, 2 in the gate.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream sequentialInterleavingsSeeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("sequentialInterleavingsSeeds")
    @DisplayName("operations one after the other are accepted exactly when based on what the document holds")
    void sequentialInterleavings(final long seed) {
        final ChaosRun run = new ChaosRun("document in parts, one after the other", seed);
        State model = this.observed(run);
        final List<View> views = this.views(model);
        final List<Snapshot> snapshots = new ArrayList<>();
        snapshots.add(new Snapshot(this.updatedAt(run), model));

        for (int step = 0; step < STEPS; step++) {
            final State before = model;
            if (!model.trashed() && snapshots.size() > 2 && run.chance(0.1)) {
                model = this.restore(run, model, snapshots);
            } else {
                final int person = run.below(PEOPLE);
                final Op op = this.choose(run, model, person, views.get(person));
                final HttpTestClient.Answer answer = this.request(op);
                run.step(op + " -> " + answer.status());
                run.require(answer.status() < 500, () -> "a 5xx: " + answer.body());
                final Expected expected = model.expect(op);
                run.require(answer.status() == expected.status(), () -> "the server answered " + answer.status()
                        + " where " + expected.status() + " is right: " + answer.body());
                if (op.kind() == Kind.SAVE_PARTS && answer.status() == 409) {
                    final List<String> named = new ArrayList<>();
                    answer.tree().get("conflicts").forEach(key -> named.add(key.stringValue()));
                    run.require(named.equals(expected.conflicts()), () -> "the refusal names " + named
                            + " as outdated where " + expected.conflicts() + " is right");
                }
                this.learn(views.get(person), op, answer);
                model = expected.after();
            }
            final State now = model;
            final State seen = this.observed(run);
            run.require(now.shownBy(seen), () -> "the server shows " + seen + " but must show " + now);
            if (!now.trashed() && !now.equals(before) && !before.trashed()) {
                snapshots.add(new Snapshot(this.updatedAt(run), now));
            }
        }
    }

    /**
     * Returns the seeds of {@link #concurrentBursts}: 4, 7, 11, 18 in the long run, 4, 7 in the gate.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream concurrentBurstsSeeds() {
        return ChaosRun.seeds(2, 4, 7, 11, 18);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("concurrentBurstsSeeds")
    @DisplayName("saves of parts and of the whole sent at the same moment never mix into a state nobody sent")
    void concurrentBursts(final long seed) {
        final ChaosRun run = new ChaosRun("document in parts, at the same moment", seed);
        State model = this.observed(run);
        final List<View> views = this.views(model);

        for (int round = 0; round < ROUNDS; round++) {
            final List<Op> ops = new ArrayList<>();
            for (int person = 0; person < PEOPLE; person++) {
                if (run.chance(0.7)) {
                    final Op read = new Op(run.chance(0.5) ? Kind.READ : Kind.READ_WHOLE, person, 0, null, List.of(),
                            false, false);
                    this.learn(views.get(person), read, this.request(read));
                }
                Op op = this.choose(run, model, person, views.get(person));
                while (op.kind() == Kind.UNDO || op.kind() == Kind.READ || op.kind() == Kind.READ_WHOLE) {
                    op = this.choose(run, model, person, views.get(person));
                }
                ops.add(op);
            }
            model = this.burst(run, "burst " + round, model, ops, views);
        }
    }

    @Test
    @DisplayName("a save of the whole and a save of one part at the same moment end as one of the two orders")
    void wholeAgainstPart() {
        final ChaosRun run = new ChaosRun("whole against part", 0);
        State model = this.observed(run);
        for (int round = 0; round < 10; round++) {
            final Part stored = model.parts().get("cells/b");
            final List<Change> kept = new ArrayList<>();
            model.parts().forEach((key, part) -> kept.add(new Change(key, part.values(), 0)));
            kept.removeIf(change -> change.key().equals("cells/a"));
            kept.add(new Change("cells/a", List.of(round, 1), 0));
            final Op whole = new Op(Kind.SAVE_WHOLE, 1, model.version(), "whole " + round, kept, false, false);
            final Op part = new Op(Kind.SAVE_PARTS, 2, 0, null, List.of(new Change("cells/b", List.of(round, 2),
                    stored == null ? 0 : stored.revision())), false, false);
            model = this.burst(run, "round " + round, model, List.of(whole, part), null);
        }
    }

    @Test
    @DisplayName("two saves of the same part at the same moment: one is stored, the other refused naming the part")
    void samePartTwice() {
        final ChaosRun run = new ChaosRun("same part twice", 0);
        State model = this.observed(run);
        for (int round = 0; round < 10; round++) {
            final Part stored = model.parts().get("cells/a");
            final long base = stored == null ? 0 : stored.revision();
            final Op first = new Op(Kind.SAVE_PARTS, 1, 0, null, List.of(new Change("cells/a", List.of(round, 1),
                    base)), false, false);
            final Op second = new Op(Kind.SAVE_PARTS, 2, 0, null, List.of(new Change("cells/a", round % 4 == 3
                    ? null : List.of(round, 2), base)), false, false);
            model = this.burst(run, "round " + round, model, List.of(first, second), null);
        }
    }

    @Test
    @DisplayName("a restore to an earlier time keeps what it overwrote: restoring the later time brings it back")
    void restoreKeepsWhatItOverwrote() {
        final ChaosRun run = new ChaosRun("restore against save", 0);
        final List<Snapshot> snapshots = new ArrayList<>();
        State model = this.observed(run);
        for (int save = 0; save < 3; save++) {
            final Part stored = model.parts().get("cells/a");
            final Op op = new Op(Kind.SAVE_PARTS, 1 + save % 2, model.headRevision(), "title " + save,
                    List.of(new Change("cells/a", List.of(save), stored == null ? 0 : stored.revision()),
                            new Change("cells/b" + save, List.of(save, save), 0)), false, false);
            final HttpTestClient.Answer answer = this.request(op);
            run.step(op + " -> " + answer.status());
            run.require(answer.status() == 200, () -> "the save was refused: " + answer.body());
            model = model.expect(op).after();
            snapshots.add(new Snapshot(this.updatedAt(run), model));
        }
        final State latest = model;

        final HttpTestClient.Answer back = run.send(this.people.get(0), "POST", this.document + "/parts/restore",
                HttpTestClient.json(Map.of("at", snapshots.get(0).at().toString())), Map.of());
        run.step("p0 restores the first save -> " + back.status());
        final State early = this.observed(run);
        final HttpTestClient.Answer forth = run.send(this.people.get(0), "POST", this.document + "/parts/restore",
                HttpTestClient.json(Map.of("at", snapshots.get(2).at().toString())), Map.of());
        run.step("p0 restores the third save -> " + forth.status());
        final State again = this.observed(run);

        run.require(back.status() == 200 && forth.status() == 200, () -> back.body() + " " + forth.body());
        run.require(content(early).equals(content(snapshots.get(0).state())), () -> "the restore brought back "
                + early + " instead of " + snapshots.get(0).state());
        run.require(content(again).equals(content(latest)), () -> "restoring the later time brought back " + again
                + " instead of " + latest + "; the saves the first restore overwrote are lost");
    }

    /**
     * Sends requests at the same moment, finds the order in which they took effect, and returns the state after it.
     *
     * <p>The burst is sound when some order exists in which the model accepts exactly the requests the server
     * accepted, each accepted save got the version that order gives it, and the order ends in the state the server
     * shows. Without such an order the server accepted a write on something its sender never saw, or mixed the
     * writes into a state nobody sent. A document that ends in the trash is brought back, and must come back as it
     * went.
     *
     * @param run    the run
     * @param label  names the burst in the log
     * @param before the state before the burst
     * @param ops    the requests
     * @param views  what the people saw, updated from the answers, or {@code null} to leave them
     * @return the state after the burst
     */
    @NotNull
    private State burst(@NotNull final ChaosRun run,
                        @NotNull final String label,
                        @NotNull final State before,
                        @NotNull final List<Op> ops,
                        @Nullable final List<View> views) {
        final List<Callable<HttpTestClient.Answer>> tasks = new ArrayList<>();
        for (final Op op : ops) {
            tasks.add(() -> this.request(op));
        }
        final List<HttpTestClient.Answer> answers = run.burst(tasks);
        for (int index = 0; index < ops.size(); index++) {
            final HttpTestClient.Answer answer = answers.get(index);
            run.step(label + ": " + ops.get(index) + " -> " + answer.status());
            run.require(answer.status() < 500, () -> "a 5xx: " + answer.body());
        }
        final State seen = this.observed(run);
        final List<Integer> indexes = new ArrayList<>();
        for (int index = 0; index < ops.size(); index++) {
            indexes.add(index);
        }
        State after = null;
        for (final List<Integer> order : ChaosRun.orders(indexes)) {
            State state = before;
            boolean fits = true;
            for (final int index : order) {
                final Expected expected = state.expect(ops.get(index));
                final HttpTestClient.Answer answer = answers.get(index);
                fits &= (expected.status() == 200) == (answer.status() == 200);
                if (answer.status() == 200 && ops.get(index).kind() != Kind.TRASH) {
                    fits &= answer.tree().get("summary").get("version").longValue() == expected.after().version();
                }
                state = expected.after();
            }
            if (fits && state.shownBy(seen)) {
                after = state;
                break;
            }
        }
        if (after == null) {
            throw run.failure("no order of the burst explains the answers and the state the server shows "
                    + "afterwards, " + seen + "; before the burst it was " + before);
        }
        if (views != null) {
            for (int index = 0; index < ops.size(); index++) {
                this.learn(views.get(ops.get(index).person()), ops.get(index), answers.get(index));
            }
        }
        if (after.trashed()) {
            final Op undo = new Op(Kind.UNDO, 0, 0, null, List.of(), false, false);
            final HttpTestClient.Answer undone = this.request(undo);
            run.step(undo + " -> " + undone.status());
            run.require(undone.status() == 200, () -> "the document did not come back: " + undone.body());
            after = after.expect(undo).after();
            final State back = after;
            final State again = this.observed(run);
            run.require(back.shownBy(again), () -> "the undo brought back " + again + " instead of " + back);
        }
        return after;
    }

    /**
     * Restores one part or the whole document as it was after an earlier save, and returns the state it must give.
     *
     * <p>A restore checks no revision: it is the person's decision to go back. It must bring back exactly the
     * state of that time and write it as one new version.
     *
     * @param run       the run
     * @param model     the state before the restore
     * @param snapshots every state the document had, oldest first
     * @return the state after the restore, or {@code model} if no earlier state can be told apart by its time
     */
    @NotNull
    private State restore(@NotNull final ChaosRun run,
                          @NotNull final State model,
                          @NotNull final List<Snapshot> snapshots) {
        final int chosen = run.below(snapshots.size() - 1);
        final String key = run.chance(0.5) ? null : run.pick(KEYS);
        final Snapshot target = snapshots.get(chosen);
        final Instant at = target.at();
        if (!snapshots.get(chosen + 1).at().isAfter(at)) {
            return model;
        }
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("at", at.toString());
        if (key != null) {
            body.put("key", key);
        }
        final HttpTestClient.Answer answer = this.people.get(0).send("POST", this.document + "/parts/restore",
                HttpTestClient.json(body));
        run.step("p0 RESTORE " + (key == null ? "everything" : key) + " as of save " + chosen + " "
                + target.state() + " -> " + answer.status());
        run.require(answer.status() == 200, () -> "the restore answered " + answer.status() + ": " + answer.body());
        final List<Change> changes = new ArrayList<>();
        for (final String existing : key == null ? KEYS : List.of(key)) {
            final Part then = target.state().parts().get(existing);
            changes.add(new Change(existing, then == null ? null : then.values(), 0));
        }
        return model.write(key == null ? target.state().title() : null, changes, false);
    }

    /**
     * Returns the views of people who all saw the document as it is.
     *
     * @param state the state
     * @return the views, by person
     */
    @NotNull
    private List<View> views(@NotNull final State state) {
        final List<View> views = new ArrayList<>();
        for (int person = 0; person < PEOPLE; person++) {
            views.add(new View(state));
        }
        return views;
    }

    /**
     * Chooses the next operation of a person, built from what the person last saw, which is often outdated.
     *
     * @param run    the run
     * @param model  the state
     * @param person the person
     * @param view   what the person last saw
     * @return the operation
     */
    @NotNull
    private Op choose(@NotNull final ChaosRun run,
                      @NotNull final State model,
                      final int person,
                      @NotNull final View view) {
        final int roll = run.below(100);
        final int token = run.next() * 10 + person;
        if (model.trashed() && roll < 45) {
            return new Op(Kind.UNDO, 0, 0, null, List.of(), false, false);
        }
        if (roll < 16) {
            return new Op(Kind.READ, person, 0, null, List.of(), false, false);
        }
        if (roll < 26) {
            return new Op(Kind.READ_WHOLE, person, 0, null, List.of(), false, false);
        }
        if (roll < 68) {
            final List<Change> changes = new ArrayList<>();
            final List<String> keys = new ArrayList<>(KEYS);
            final int count = run.below(3);
            for (int index = 0; index < count; index++) {
                final String key = keys.remove(run.below(keys.size()));
                final Part seen = view.parts.get(key);
                final long base = (seen == null ? 0 : seen.revision()) + (run.chance(0.08) ? 1 : 0);
                if (seen != null && run.chance(0.25)) {
                    changes.add(new Change(key, null, base));
                } else {
                    final List<Integer> values = new ArrayList<>(seen == null ? List.of() : seen.values());
                    if (values.size() > 4) {
                        values.removeFirst();
                    }
                    values.add(token);
                    changes.add(new Change(key, values, base));
                }
            }
            final boolean head = changes.isEmpty() || run.chance(0.3);
            return new Op(Kind.SAVE_PARTS, person, view.headRevision, head ? "t" + token : null, changes, false,
                    false);
        }
        if (roll < 90) {
            final List<Change> kept = new ArrayList<>();
            view.whole.parts().forEach((key, part) -> kept.add(new Change(key, part.values(), 0)));
            final int variant = run.below(10);
            if (variant < 5 || kept.isEmpty()) {
                final String key = run.pick(KEYS);
                kept.removeIf(change -> change.key().equals(key));
                kept.add(new Change(key, List.of(token), 0));
                return new Op(Kind.SAVE_WHOLE, person, view.whole.version(), run.chance(0.5) ? "w" + token
                        : view.whole.title(), kept, false, false);
            }
            kept.remove(run.below(kept.size()));
            return new Op(Kind.SAVE_WHOLE, person, view.whole.version(), view.whole.title(), kept, variant >= 7,
                    variant >= 7 && variant < 9);
        }
        return new Op(Kind.TRASH, person, view.whole.version(), null, List.of(), false, false);
    }

    /**
     * Sends an operation; safe to call from several threads at once.
     *
     * @param op the operation
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer request(@NotNull final Op op) {
        final HttpTestClient client = this.people.get(op.person());
        return switch (op.kind()) {
            case READ -> client.send("POST", this.document + "/parts/read", HttpTestClient.json(Map.of("keys", KEYS,
                    "head", true)));
            case READ_WHOLE -> client.send("GET", this.document + "?open=false", null);
            case SAVE_PARTS -> {
                final Map<String, Object> body = new LinkedHashMap<>();
                body.put("dataVersion", 2);
                if (op.title() != null) {
                    body.put("head", Map.of("content", Map.of("title", op.title()), "baseRevision", op.base()));
                }
                final List<Map<String, Object>> parts = new ArrayList<>();
                for (final Change change : op.changes()) {
                    final Map<String, Object> part = new LinkedHashMap<>();
                    part.put("key", change.key());
                    part.put("content", change.values() == null ? null : Map.of("values", change.values()));
                    part.put("baseRevision", change.base());
                    parts.add(part);
                }
                body.put("parts", parts);
                yield client.send("PATCH", this.document + "/parts", HttpTestClient.json(body));
            }
            case SAVE_WHOLE -> {
                final Map<String, Object> parts = new TreeMap<>();
                for (final Change change : op.changes()) {
                    parts.put(change.key(), Map.of("values", change.values()));
                }
                final String body = HttpTestClient.json(Map.of("content", Map.of("head", Map.of("title",
                        op.title()), "parts", parts), "dataVersion", 2, "version", op.base()));
                yield client.send("PUT", this.document + "/content" + (op.replace() ? "?parts=replace" : ""), body,
                        op.held() ? Map.of("If-Match", "W/\"v" + op.base() + "\"") : Map.of());
            }
            case TRASH -> {
                final String id = this.document.substring(this.document.lastIndexOf('/') + 1);
                final HttpTestClient.Answer trashed = client.send("POST", this.project + "/entries/deletions",
                        HttpTestClient.json(Map.of("entries", List.of(Map.of("entry", "document", "id", id,
                                "version", op.base())))));
                if (trashed.status() == 200) {
                    this.deletion = trashed.tree().get("deletion").stringValue();
                }
                yield trashed;
            }
            case UNDO -> client.send("POST", this.project + "/entries/deletions/" + this.deletion + "/undo", null);
        };
    }

    /**
     * Updates what a person saw from the answer to their own operation.
     *
     * @param view   the person's view
     * @param op     the operation
     * @param answer the answer
     */
    private void learn(@NotNull final View view, @NotNull final Op op, @NotNull final HttpTestClient.Answer answer) {
        if (answer.status() != 200) {
            return;
        }
        final JsonNode tree = answer.tree();
        switch (op.kind()) {
            case READ -> {
                view.headRevision = tree.get("head").get("revision").longValue();
                view.parts.clear();
                for (final JsonNode part : tree.get("parts")) {
                    view.parts.put(part.get("key").stringValue(), new Part(part.get("revision").longValue(),
                            values(part.get("content"))));
                }
            }
            case READ_WHOLE -> view.whole = whole(tree);
            case SAVE_PARTS -> {
                if (op.title() != null) {
                    view.headRevision = tree.get("headRevision").longValue();
                }
                for (final JsonNode part : tree.get("parts")) {
                    if (part.get("content").isNull()) {
                        view.parts.remove(part.get("key").stringValue());
                    } else {
                        view.parts.put(part.get("key").stringValue(), new Part(part.get("revision").longValue(),
                                values(part.get("content"))));
                    }
                }
            }
            case SAVE_WHOLE -> view.whole = whole(tree);
            default -> {
            }
        }
    }

    /**
     * Reads the version, the title and the parts of a whole read or save; the revisions are not part of it.
     *
     * @param tree the answer
     * @return the state, with every revision zero
     */
    @NotNull
    private static State whole(@NotNull final JsonNode tree) {
        final Map<String, Part> parts = new TreeMap<>();
        tree.get("content").get("parts").forEachEntry((key, part) -> parts.put(key, new Part(0, values(part))));
        return new State(tree.get("summary").get("version").longValue(), 0, tree.get("content").get("head")
                .get("title").stringValue(), Map.copyOf(parts), false);
    }

    /**
     * Reads the values of a part.
     *
     * @param content the part's content
     * @return the values
     */
    @NotNull
    private static List<Integer> values(@NotNull final JsonNode content) {
        final List<Integer> values = new ArrayList<>();
        content.get("values").forEach(value -> values.add(value.intValue()));
        return List.copyOf(values);
    }

    /**
     * Returns a state without its version and revisions, to compare what two states hold.
     *
     * @param state the state
     * @return the title and the values of every part
     */
    @NotNull
    private static String content(@NotNull final State state) {
        final Map<String, List<Integer>> parts = new TreeMap<>();
        state.parts().forEach((key, part) -> parts.put(key, part.values()));
        return state.title() + " " + parts;
    }

    /**
     * Reads what the server holds, as the owner: the whole content and the revision of the head and of every part.
     *
     * @param run the run
     * @return the state; one in the trash carries nothing but that
     */
    @NotNull
    private State observed(@NotNull final ChaosRun run) {
        final HttpTestClient.Answer read = run.send(this.people.get(0), "GET", this.document + "?open=false", null,
                Map.of());
        final HttpTestClient.Answer index = run.send(this.people.get(0), "GET", this.document + "/parts", null,
                Map.of());
        if (read.status() == 404 && index.status() == 404) {
            return new State(0, 0, "", Map.of(), true);
        }
        run.require(read.status() == 200 && index.status() == 200, () -> "the document reads as " + read.status()
                + " " + read.body() + " and its parts as " + index.status() + " " + index.body());
        final State whole = whole(read.tree());
        final Map<String, Part> parts = new TreeMap<>();
        for (final JsonNode entry : index.tree().get("parts")) {
            final String key = entry.get("key").stringValue();
            final Part part = whole.parts().get(key);
            run.require(part != null, () -> "the index lists " + key + ", which the whole content lacks: "
                    + read.body());
            parts.put(key, new Part(entry.get("revision").longValue(), part.values()));
        }
        run.require(parts.keySet().equals(whole.parts().keySet()), () -> "the whole content has the parts "
                + whole.parts().keySet() + " but the index lists " + parts.keySet());
        run.require(index.tree().get("summary").get("version").longValue() == whole.version(), () -> "the index "
                + "and the whole read disagree about the version: " + index.body() + " " + read.body());
        return new State(whole.version(), index.tree().get("headRevision").longValue(), whole.title(),
                Map.copyOf(parts), false);
    }

    /**
     * Reads when the document was saved last.
     *
     * @param run the run
     * @return the time
     */
    @NotNull
    private Instant updatedAt(@NotNull final ChaosRun run) {
        final HttpTestClient.Answer read = run.send(this.people.get(0), "GET", this.document + "?open=false", null,
                Map.of());
        run.require(read.status() == 200, () -> "the document reads as " + read.status() + " " + read.body());
        return Instant.parse(read.tree().get("summary").get("updatedAt").stringValue());
    }
}
