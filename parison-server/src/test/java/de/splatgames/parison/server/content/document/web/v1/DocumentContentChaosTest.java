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
import java.net.http.HttpResponse;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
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
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lets four people read, save, rename, trash and bring back one document stored whole in random order over real HTTP,
 * one after the other and at the same moment, and checks after every step that the server accepted no write that
 * destroys one its sender never saw.
 *
 * <p>A model holds what the document must be: its version, content, name, whether it is in the trash and who may edit
 * it. A write is accepted exactly when it names the version the model has, so a save based on an older version, a
 * save without a version, a save by someone who lost the role and a save of a document in the trash are all refused,
 * and a refusal leaves everything as it was. Requests sent at the same moment must have taken effect in some order
 * the model allows. Every version is tied to one content for good, and the content history must name, for every
 * property, the person whose accepted save changed it last.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class DocumentContentChaosTest {

    /**
     * The directory with the fixture module, whose roster is a document stored whole.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Makes the names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * Reads and builds JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * How many people edit; the first owns the project.
     */
    private static final int PEOPLE = 4;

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
     * The login names of the people, in the same order.
     */
    private List<String> names;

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
        /** Reads the document. */
        READ,
        /** Saves content based on a version. */
        SAVE,
        /** Saves content without naming a version. */
        SAVE_UNVERSIONED,
        /** Renames the document based on a version. */
        RENAME,
        /** Puts the document in the trash based on a version. */
        TRASH,
        /** Brings the document back from the trash. */
        UNDO,
        /** Takes the editor role from a person. */
        DEMOTE,
        /** Gives the editor role back to a person. */
        PROMOTE
    }

    /**
     * One operation of one person.
     *
     * @param kind    what it does
     * @param person  who sends it
     * @param base    the version it is based on, for a save, a rename and the trash
     * @param content the content a save sends, or {@code null}
     * @param name    the name a rename sends, or {@code null}
     * @param restore whether a save is sent as a restore from the history
     * @param target  whose role a role change sets
     */
    private record Op(@NotNull Kind kind, int person, long base, @Nullable JsonNode content, @Nullable String name,
                      boolean restore, int target) {

        /**
         * Describes the operation for the log of a run.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "p" + this.person + " " + this.kind + switch (this.kind) {
                case SAVE -> " base v" + this.base + (this.restore ? " (restore) " : " ") + this.content;
                case SAVE_UNVERSIONED -> " " + this.content;
                case RENAME -> " base v" + this.base + " to " + this.name;
                case TRASH -> " base v" + this.base;
                case DEMOTE, PROMOTE -> " p" + this.target;
                default -> "";
            };
        }
    }

    /**
     * What the document must be.
     *
     * @param version the version
     * @param content the content
     * @param name    the name
     * @param trashed whether it is in the trash
     * @param editors who has the editor role, by person
     */
    private record State(long version, @NotNull JsonNode content, @NotNull String name, boolean trashed,
                         @NotNull List<Boolean> editors) {

        /**
         * Returns what the server must answer to an operation, and the state after it.
         *
         * @param op the operation
         * @return the status and the state
         */
        @NotNull
        Expected expect(@NotNull final Op op) {
            return switch (op.kind()) {
                case READ -> new Expected(this.trashed ? 404 : 200, this);
                case SAVE_UNVERSIONED -> new Expected(422, this);
                case SAVE -> this.refusal(op).orElseGet(() -> new Expected(200, new State(this.version + 1,
                        op.content(), this.name, false, this.editors)));
                case RENAME -> this.refusal(op).orElseGet(() -> new Expected(200, new State(this.version + 1,
                        this.content, op.name(), false, this.editors)));
                case TRASH -> this.refusal(op).orElseGet(() -> new Expected(200, new State(this.version, this.content,
                        this.name, true, this.editors)));
                case UNDO -> this.trashed ? new Expected(200, new State(this.version, this.content, this.name, false,
                        this.editors)) : new Expected(404, this);
                case DEMOTE, PROMOTE -> {
                    final List<Boolean> changed = new ArrayList<>(this.editors);
                    changed.set(op.target(), op.kind() == Kind.PROMOTE);
                    yield new Expected(200, new State(this.version, this.content, this.name, this.trashed,
                            List.copyOf(changed)));
                }
            };
        }

        /**
         * Returns why a write based on a version must be refused, in the order the server checks.
         *
         * @param op the write
         * @return the refusal, or nothing if the write must be accepted
         */
        @NotNull
        private Optional<Expected> refusal(@NotNull final Op op) {
            if (!this.editors.get(op.person())) {
                return Optional.of(new Expected(403, this));
            }
            if (this.trashed) {
                return Optional.of(new Expected(404, this));
            }
            if (op.base() != this.version) {
                return Optional.of(new Expected(409, this));
            }
            return Optional.empty();
        }

        /**
         * Tells whether a read of the server shows this state.
         *
         * @param seen the read
         * @return whether it does
         */
        boolean shownBy(@NotNull final Actual seen) {
            if (this.trashed) {
                return seen.status() == 404;
            }
            return seen.status() == 200 && seen.version() == this.version && this.content.equals(seen.content())
                    && this.name.equals(seen.name());
        }
    }

    /**
     * What the model expects of an operation.
     *
     * @param status the status the server must answer
     * @param after  the state after the operation
     */
    private record Expected(int status, @NotNull State after) {
    }

    /**
     * What the server answered.
     *
     * @param status  the status
     * @param version the document's version in the answer, or -1 if it names none
     * @param content the content in the answer, or {@code null}
     * @param name    the document's name in the answer, or {@code null}
     * @param tag     the entity tag of the answer, or {@code null}
     * @param body    the body, for messages
     */
    private record Actual(int status, long version, @Nullable JsonNode content, @Nullable String name,
                          @Nullable String tag, @NotNull String body) {

        /**
         * Tells whether the server accepted the operation.
         *
         * @return whether the status is a 2xx
         */
        boolean accepted() {
            return this.status >= 200 && this.status < 300;
        }
    }

    /**
     * What one person last saw of the document.
     */
    private static final class View {

        /**
         * The version last seen.
         */
        private long version;

        /**
         * The content last seen.
         */
        @NotNull
        private JsonNode content;

        /**
         * Creates the view of a person who saw the document as it was created.
         *
         * @param content the first content
         */
        View(@NotNull final JsonNode content) {
            this.content = content;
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
        this.people = new ArrayList<>();
        this.names = new ArrayList<>();
        for (int person = 0; person < PEOPLE; person++) {
            this.names.add("chaos" + person + "x" + suffix);
            this.people.add(admin.createUser(this.port, this.names.get(person)));
        }
        this.project = this.people.get(0).send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Chaos " + suffix))).location();
        assertThat(this.people.get(0).send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        for (int person = 1; person < PEOPLE; person++) {
            assertThat(this.people.get(0).send("PUT", this.project + "/members/" + this.names.get(person),
                    HttpTestClient.json(Map.of("role", "EDITOR"))).status()).isEqualTo(200);
        }
        final HttpTestClient.Answer created = this.people.get(0).send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", ContributorFixture.ID, "type", "roster", "name", "Crew")));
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
    @DisplayName("operations one after the other are accepted exactly when based on the current version")
    void sequentialInterleavings(final long seed) {
        final ChaosRun run = new ChaosRun("whole document, one after the other", seed);
        final Map<Long, JsonNode> versions = new HashMap<>();
        final Map<String, Integer> lastChanger = new TreeMap<>();
        final Map<Integer, Set<Long>> accepted = new HashMap<>();
        State model = this.start(run, versions);
        final List<View> views = this.views(model);

        for (int step = 0; step < STEPS; step++) {
            final int person = run.below(PEOPLE);
            final Op op = this.choose(run, model, person, views.get(person), versions);
            final Actual actual = this.execute(run, op);
            run.step(op + " -> " + actual.status());
            final Expected expected = model.expect(op);
            run.require(actual.status() == expected.status(), () -> "the server answered " + actual.status()
                    + " where " + expected.status() + " is right: " + actual.body());
            this.checkAnswer(run, op, actual, expected.after(), versions);
            if (op.kind() == Kind.SAVE && actual.accepted()) {
                record(lastChanger, model.content(), expected.after().content(), person);
                accepted.computeIfAbsent(person, key -> new HashSet<>()).add(actual.version());
            }
            this.learn(views.get(op.person()), op, actual);
            model = expected.after();
            final State now = model;
            final Actual seen = this.execute(run, new Op(Kind.READ, 0, 0, null, null, false, 0));
            run.require(now.shownBy(seen), () -> "the server shows " + seen.status() + " " + seen.body()
                    + " but must show " + now);
        }

        if (model.trashed()) {
            final Actual undone = this.execute(run, new Op(Kind.UNDO, 0, 0, null, null, false, 0));
            run.step("p0 UNDO -> " + undone.status());
            run.require(undone.status() == 200, () -> "the document did not come back: " + undone.body());
        }
        this.checkHistory(run, model.content(), lastChanger, accepted);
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
    @DisplayName("requests sent at the same moment take effect in an order that loses no accepted write")
    void concurrentBursts(final long seed) {
        final ChaosRun run = new ChaosRun("whole document, at the same moment", seed);
        final Map<Long, JsonNode> versions = new HashMap<>();
        State model = this.start(run, versions);
        final List<View> views = this.views(model);

        for (int round = 0; round < ROUNDS; round++) {
            final List<Op> ops = new ArrayList<>();
            boolean roleChanged = false;
            for (int person = 0; person < PEOPLE; person++) {
                if (run.chance(0.75)) {
                    final Actual read = this.execute(run, new Op(Kind.READ, person, 0, null, null, false, 0));
                    this.learn(views.get(person), new Op(Kind.READ, person, 0, null, null, false, 0), read);
                }
                Op op = this.choose(run, model, person, views.get(person), versions);
                while (op.kind() == Kind.UNDO || op.kind() == Kind.READ
                        || (roleChanged && (op.kind() == Kind.DEMOTE || op.kind() == Kind.PROMOTE))) {
                    op = this.choose(run, model, person, views.get(person), versions);
                }
                roleChanged |= op.kind() == Kind.DEMOTE || op.kind() == Kind.PROMOTE;
                ops.add(op);
            }
            final List<Callable<HttpTestClient.Answer>> tasks = new ArrayList<>();
            for (final Op op : ops) {
                tasks.add(() -> this.request(op));
            }
            final List<HttpTestClient.Answer> answers = run.burst(tasks);
            final List<Actual> actuals = new ArrayList<>();
            for (int index = 0; index < ops.size(); index++) {
                final HttpTestClient.Answer answer = answers.get(index);
                final Op op = ops.get(index);
                run.step("burst " + round + ": " + op + " -> " + answer.status());
                run.require(answer.status() < 500, () -> op + " answered " + answer.status() + ": " + answer.body());
                actuals.add(this.actual(op, answer));
            }
            final Actual seen = this.execute(run, new Op(Kind.READ, 0, 0, null, null, false, 0));
            model = this.linearize(run, model, ops, actuals, seen, versions);
            for (int index = 0; index < ops.size(); index++) {
                this.learn(views.get(ops.get(index).person()), ops.get(index), actuals.get(index));
            }
            if (model.trashed()) {
                final Op undo = new Op(Kind.UNDO, 0, 0, null, null, false, 0);
                final Actual undone = this.execute(run, undo);
                run.step(undo + " -> " + undone.status());
                run.require(undone.status() == 200, () -> "the document did not come back: " + undone.body());
                model = model.expect(undo).after();
                final State back = model;
                final Actual again = this.execute(run, new Op(Kind.READ, 0, 0, null, null, false, 0));
                run.require(back.shownBy(again), () -> "after the undo the server shows " + again.status() + " "
                        + again.body() + " but must show " + back);
            }
        }
        this.checkHistoryChains(run, this.history(run));
    }

    @Test
    @DisplayName("deleting a document for good needs the version the person read, like every other change")
    void deleteNeedsTheVersionRead() {
        final ChaosRun run = new ChaosRun("delete against edit", 0);
        final HttpTestClient reader = this.people.get(1);
        final HttpTestClient writer = this.people.get(2);
        final Actual read = this.actual(new Op(Kind.READ, 1, 0, null, null, false, 0),
                reader.send("GET", this.document + "?open=false", null));
        final JsonNode written = roster(List.of(List.of("Ada", "narrator")));
        final Actual saved = this.execute(run, new Op(Kind.SAVE, 2, read.version(), written, null, false, 0));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);

        final HttpTestClient.Answer deleted = run.send(reader, "DELETE", this.document, null, Map.of());

        final HttpTestClient.Answer after = writer.send("GET", this.document + "?open=false", null);
        assertThat(deleted.status()).as("the person read version %s and never saw version %s, which the delete "
                + "destroys for good: no version is sent, none is checked, and there is no undo", read.version(),
                saved.version()).isIn(409, 412, 428);
        assertThat(after.status()).as("the saved content is still there").isEqualTo(200);
    }

    @Test
    @DisplayName("a save sent again under its id is recognized while it is the latest change, and stored only once")
    void repeatedSaveIsRecognizedByItsId() {
        final HttpTestClient saver = this.people.get(1);
        final long base = saver.send("GET", this.document + "?open=false", null).tree().get("summary")
                .get("version").longValue();
        final String body = "{\"content\":" + roster(List.of(List.of("Ada", "narrator"))) + ",\"dataVersion\":1,"
                + "\"version\":" + base + ",\"saveId\":\"save-1_A\"}";

        final HttpTestClient.Answer first = saver.send("PUT", this.document + "/content", body);
        final HttpTestClient.Answer again = saver.send("PUT", this.document + "/content", body);
        final HttpTestClient.Answer read = this.people.get(2).send("GET", this.document + "?open=false", null);
        final HttpTestClient.Answer malformed = saver.send("PUT", this.document + "/content",
                body.replace("save-1_A", "not an id"));
        final HttpTestClient.Answer other = this.people.get(2).send("PUT", this.document + "/content",
                "{\"content\":" + roster(List.of(List.of("Bea", "guard"))) + ",\"dataVersion\":1,\"version\":"
                        + (base + 1) + "}");
        final HttpTestClient.Answer late = saver.send("PUT", this.document + "/content", body);

        assertThat(first.status()).as(first.body()).isEqualTo(200);
        assertThat(first.tree().get("summary").get("version").longValue()).isEqualTo(base + 1);
        assertThat(first.tree().get("summary").get("saveId").stringValue()).isEqualTo("save-1_A");
        assertThat(again.status()).as("the same save again: %s", again.body()).isEqualTo(200);
        assertThat(again.tree().get("summary").get("version").longValue()).as("nothing is stored twice")
                .isEqualTo(base + 1);
        assertThat(again.tree().get("content")).isEqualTo(first.tree().get("content"));
        assertThat(read.tree().get("summary").get("saveId").stringValue()).isEqualTo("save-1_A");
        assertThat(malformed.status()).as(malformed.body()).isEqualTo(422);
        assertThat(other.status()).as(other.body()).isEqualTo(200);
        assertThat(other.tree().get("summary").get("saveId").isNull()).as("a save without an id names none")
                .isTrue();
        assertThat(late.status()).as("someone saved after it, so the repeat is a conflict: %s", late.body())
                .isEqualTo(409);
        assertThat(late.tree().get("currentVersion").longValue()).isEqualTo(base + 2);
        assertThat(late.tree().has("currentSaveId")).isFalse();
    }

    @Test
    @DisplayName("a delete and a save on the same version at the same moment: one wins, and the save is never lost")
    void deleteAgainstSave() {
        final ChaosRun run = new ChaosRun("delete against save", 0);
        for (int round = 0; round < 8; round++) {
            final HttpTestClient.Answer created = this.people.get(0).send("POST", this.project + "/documents",
                    HttpTestClient.json(Map.of("module", ContributorFixture.ID, "type", "roster", "name",
                            "Short lived " + round)));
            run.require(created.status() == 201, created::body);
            final String path = created.location();
            final JsonNode sent = roster(List.of(List.of("r" + round, "x")));
            final String content = "{\"content\":" + sent + ",\"dataVersion\":1,\"version\":0}";
            final List<HttpTestClient.Answer> answers = run.burst(List.of(
                    () -> this.people.get(1).send("PUT", path + "/content", content),
                    () -> this.people.get(2).send("DELETE", path + "?version=0", null)));
            final HttpTestClient.Answer saved = answers.get(0);
            final HttpTestClient.Answer deleted = answers.get(1);
            run.step("round " + round + ": save -> " + saved.status() + ", delete -> " + deleted.status());
            run.require(List.of(200, 404, 409).contains(saved.status()), () -> "the save answered "
                    + saved.status() + ": " + saved.body());
            run.require(List.of(200, 409).contains(deleted.status()), () -> "the delete answered "
                    + deleted.status() + ": " + deleted.body());
            run.require((saved.status() == 200) != (deleted.status() == 200), () -> "both were based on version 0, "
                    + "so exactly one of them wins; the save answered " + saved.status() + " and the delete "
                    + deleted.status());
            if (deleted.status() == 200) {
                final HttpTestClient.Answer gone = this.people.get(0).send("GET", path + "?open=false", null);
                run.require(gone.status() == 404, () -> "a deleted document reads as " + gone.status());
                final HttpTestClient.Answer undone = this.people.get(2).send("POST", this.project
                        + "/entries/deletions/" + deleted.tree().get("deletion").stringValue() + "/undo", null);
                run.step("undo -> " + undone.status());
                run.require(undone.status() == 200, () -> "the deletion could not be undone: " + undone.body());
            }
            final HttpTestClient.Answer after = this.people.get(0).send("GET", path + "?open=false", null);
            run.require(after.status() == 200, () -> "the document is gone for good: " + after.status());
            final long version = after.tree().get("summary").get("version").longValue();
            run.require(version == (saved.status() == 200 ? 1 : 0), () -> "the document is at version " + version
                    + " after a save that answered " + saved.status());
            run.require(saved.status() != 200 || after.tree().get("content").equals(saved.tree().get("content")),
                    () -> "the save was accepted, but the document holds " + after.tree().get("content"));
        }
    }

    @Test
    @DisplayName("two people trashing and saving the same version at the same moment never lose the save")
    void trashAgainstSave() {
        final ChaosRun run = new ChaosRun("trash against save", 0);
        final Map<Long, JsonNode> versions = new HashMap<>();
        State model = this.start(run, versions);
        for (int round = 0; round < 10; round++) {
            final Op save = new Op(Kind.SAVE, 1, model.version(), roster(List.of(List.of("r" + round, "x"))), null,
                    false, 0);
            final Op trash = new Op(Kind.TRASH, 2, model.version(), null, null, false, 0);
            final List<HttpTestClient.Answer> answers = run.burst(List.of(() -> this.request(save),
                    () -> this.request(trash)));
            run.step(save + " -> " + answers.get(0).status());
            run.step(trash + " -> " + answers.get(1).status());
            final List<Actual> actuals = List.of(this.actual(save, answers.get(0)),
                    this.actual(trash, answers.get(1)));
            run.require(answers.get(0).status() < 500 && answers.get(1).status() < 500, () -> "a 5xx: "
                    + answers.get(0).body() + " " + answers.get(1).body());
            final Actual seen = this.execute(run, new Op(Kind.READ, 0, 0, null, null, false, 0));
            model = this.linearize(run, model, List.of(save, trash), actuals, seen, versions);
            if (model.trashed()) {
                final Op undo = new Op(Kind.UNDO, 0, 0, null, null, false, 0);
                final Actual undone = this.execute(run, undo);
                run.step(undo + " -> " + undone.status());
                run.require(undone.status() == 200, () -> "the document did not come back: " + undone.body());
                model = model.expect(undo).after();
                final State back = model;
                final Actual again = this.execute(run, new Op(Kind.READ, 0, 0, null, null, false, 0));
                run.require(back.shownBy(again), () -> "the undo brought back " + again.body() + " instead of "
                        + back);
            }
        }
    }

    /**
     * Reads the new document into the first state of the model.
     *
     * @param run      the run
     * @param versions the content of every version seen, which gets the first
     * @return the state
     */
    @NotNull
    private State start(@NotNull final ChaosRun run, @NotNull final Map<Long, JsonNode> versions) {
        final Actual first = this.execute(run, new Op(Kind.READ, 0, 0, null, null, false, 0));
        run.require(first.status() == 200 && first.content() != null, () -> "the new document reads as "
                + first.body());
        final List<Boolean> editors = new ArrayList<>();
        for (int person = 0; person < PEOPLE; person++) {
            editors.add(true);
        }
        versions.put(first.version(), first.content());
        return new State(first.version(), first.content(), "Crew", false, List.copyOf(editors));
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
            final View view = new View(state.content());
            view.version = state.version();
            views.add(view);
        }
        return views;
    }

    /**
     * Chooses the next operation of a person, built from what the person last saw, which is often outdated.
     *
     * @param run      the run
     * @param model    the state
     * @param person   the person
     * @param view     what the person last saw
     * @param versions the content of every version seen
     * @return the operation
     */
    @NotNull
    private Op choose(@NotNull final ChaosRun run,
                      @NotNull final State model,
                      final int person,
                      @NotNull final View view,
                      @NotNull final Map<Long, JsonNode> versions) {
        final int roll = run.below(100);
        if (model.trashed() && roll < 45) {
            return new Op(Kind.UNDO, 0, 0, null, null, false, 0);
        }
        if (roll < 22) {
            return new Op(Kind.READ, person, 0, null, null, false, 0);
        }
        if (roll < 62) {
            if (versions.size() > 2 && run.chance(0.12)) {
                final List<Long> known = new ArrayList<>(new TreeMap<>(versions).keySet());
                return new Op(Kind.SAVE, person, view.version, versions.get(run.pick(known)), null, true, 0);
            }
            return new Op(Kind.SAVE, person, view.version, this.edit(run, view.content, person), null, false, 0);
        }
        if (roll < 67) {
            return new Op(Kind.SAVE_UNVERSIONED, person, 0, this.edit(run, view.content, person), null, false, 0);
        }
        if (roll < 72) {
            return new Op(Kind.SAVE, person, view.version + 1 + run.below(3), this.edit(run, view.content, person),
                    null, false, 0);
        }
        if (roll < 82) {
            return new Op(Kind.RENAME, person, view.version, null,
                    "Crew " + run.next() + "p" + person, false, 0);
        }
        if (roll < 90) {
            return new Op(Kind.TRASH, person, view.version, null, null, false, 0);
        }
        final int target = 1 + run.below(PEOPLE - 1);
        return new Op(model.editors().get(target) ? Kind.DEMOTE : Kind.PROMOTE, 0, 0, null, null, false, target);
    }

    /**
     * Changes a roster the way an editor would: adds a member, changes one, or removes one the person saw.
     *
     * @param run    the run
     * @param seen   the content the person saw
     * @param person the person
     * @return the changed content
     */
    @NotNull
    private JsonNode edit(@NotNull final ChaosRun run, @NotNull final JsonNode seen, final int person) {
        final ObjectNode content = (ObjectNode) seen.deepCopy();
        final ArrayNode members = (ArrayNode) content.get("members");
        final String token = "t" + run.next() + "p" + person;
        final int roll = run.below(100);
        if (members.isEmpty() || (roll < 55 && members.size() < 6)) {
            members.addObject().put("name", token).put("speaker", this.names.get(person));
        } else if (roll < 85) {
            ((ObjectNode) members.get(run.below(members.size()))).put("speaker", token);
        } else {
            members.remove(run.below(members.size()));
        }
        return content;
    }

    /**
     * Builds a roster.
     *
     * @param members the members, each a name and a speaker
     * @return the content
     */
    @NotNull
    private static JsonNode roster(@NotNull final List<List<String>> members) {
        final ObjectNode content = MAPPER.createObjectNode();
        final ArrayNode list = content.putArray("members");
        for (final List<String> member : members) {
            list.addObject().put("name", member.get(0)).put("speaker", member.get(1));
        }
        return content;
    }

    /**
     * Sends an operation and fails the run on a 5xx.
     *
     * @param run the run
     * @param op  the operation
     * @return what the server answered
     */
    @NotNull
    private Actual execute(@NotNull final ChaosRun run, @NotNull final Op op) {
        final HttpTestClient.Answer answer = this.request(op);
        run.require(answer.status() < 500, () -> op + " answered " + answer.status() + ": " + answer.body());
        return this.actual(op, answer);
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
        final String id = this.document.substring(this.document.lastIndexOf('/') + 1);
        return switch (op.kind()) {
            case READ -> {
                final HttpResponse<String> read = client.exchange("GET", this.document + "?open=false", Map.of());
                yield new HttpTestClient.Answer(read.statusCode(), read.headers().firstValue("ETag").orElse(""), "",
                        read.body());
            }
            case SAVE -> client.send("PUT", this.document + "/content", "{\"content\":" + op.content()
                            + ",\"dataVersion\":1,\"version\":" + op.base() + "}",
                    op.restore() ? Map.of("Parison-Change-Kind", "restore") : Map.of());
            case SAVE_UNVERSIONED -> client.send("PUT", this.document + "/content", "{\"content\":" + op.content()
                    + ",\"dataVersion\":1}");
            case RENAME -> client.send("PATCH", this.document, HttpTestClient.json(Map.of("name", op.name(),
                    "version", op.base())));
            case TRASH -> {
                final HttpTestClient.Answer trashed = client.send("POST", this.project + "/entries/deletions",
                        HttpTestClient.json(Map.of("entries", List.of(Map.of("entry", "document", "id", id,
                                "version", op.base())))));
                if (trashed.status() == 200) {
                    this.deletion = trashed.tree().get("deletion").stringValue();
                }
                yield trashed;
            }
            case UNDO -> client.send("POST", this.project + "/entries/deletions/" + this.deletion + "/undo", null);
            case DEMOTE, PROMOTE -> client.send("PUT", this.project + "/members/" + this.names.get(op.target()),
                    HttpTestClient.json(Map.of("role", op.kind() == Kind.DEMOTE ? "VIEWER" : "EDITOR")));
        };
    }

    /**
     * Reads what an answer says about the document.
     *
     * @param op     the operation answered
     * @param answer the answer; of a read, its content type holds the entity tag
     * @return the answer's facts
     */
    @NotNull
    private Actual actual(@NotNull final Op op, @NotNull final HttpTestClient.Answer answer) {
        if (answer.status() != 200) {
            return new Actual(answer.status(), -1, null, null, null, answer.body());
        }
        final JsonNode tree = answer.tree();
        return switch (op.kind()) {
            case READ -> new Actual(200, tree.get("summary").get("version").longValue(), tree.get("content"),
                    tree.get("summary").get("name").stringValue(), answer.contentType(), answer.body());
            case SAVE -> new Actual(200, tree.get("summary").get("version").longValue(), tree.get("content"),
                    tree.get("summary").get("name").stringValue(), null, answer.body());
            case RENAME -> new Actual(200, tree.get("version").longValue(), null, tree.get("name").stringValue(),
                    null, answer.body());
            default -> new Actual(200, -1, null, null, null, answer.body());
        };
    }

    /**
     * Checks what an accepted operation answered against the state it must have produced, and ties each version to
     * its content for good.
     *
     * @param run      the run
     * @param op       the operation
     * @param actual   what the server answered
     * @param after    the state the operation must have produced
     * @param versions the content of every version seen
     */
    private void checkAnswer(@NotNull final ChaosRun run,
                             @NotNull final Op op,
                             @NotNull final Actual actual,
                             @NotNull final State after,
                             @NotNull final Map<Long, JsonNode> versions) {
        if (!actual.accepted()) {
            return;
        }
        if (op.kind() == Kind.READ || op.kind() == Kind.SAVE || op.kind() == Kind.RENAME) {
            run.require(actual.version() == after.version(), () -> op + " answered version " + actual.version()
                    + " where " + after.version() + " is right");
            run.require(after.name().equals(actual.name()), () -> op + " answered the name " + actual.name()
                    + " where " + after.name() + " is right");
        }
        if (op.kind() == Kind.READ || op.kind() == Kind.SAVE) {
            run.require(after.content().equals(actual.content()), () -> op + " answered the content "
                    + actual.content() + " where " + after.content() + " is right");
        }
        if (op.kind() == Kind.READ) {
            run.require(("W/\"v" + after.version() + "\"").equals(actual.tag()), () -> "a read of version "
                    + after.version() + " carries the entity tag " + actual.tag());
        }
        final JsonNode known = versions.putIfAbsent(after.version(), after.content());
        run.require(known == null || known.equals(after.content()), () -> "version " + after.version()
                + " stood for " + known + " and now stands for " + after.content());
    }

    /**
     * Updates what a person saw from the answer to their own operation.
     *
     * @param view   the person's view
     * @param op     the operation
     * @param actual what the server answered
     */
    private void learn(@NotNull final View view, @NotNull final Op op, @NotNull final Actual actual) {
        if (!actual.accepted()) {
            return;
        }
        if (op.kind() == Kind.READ || op.kind() == Kind.SAVE) {
            view.version = actual.version();
            view.content = Objects.requireNonNull(actual.content());
        } else if (op.kind() == Kind.RENAME) {
            view.version = actual.version();
        }
    }

    /**
     * Finds the order in which the requests of a burst took effect, and returns the state after it.
     *
     * <p>The burst is sound when some order exists in which the model accepts exactly the requests the server
     * accepted, each accepted save and rename got the version that order gives it, and the order ends in the state the
     * server shows. Without such an order the server accepted a write the model refuses in every order, which is a
     * write on a version its sender never saw, or it mixed the writes into a state nobody sent.
     *
     * @param run      the run
     * @param before   the state before the burst
     * @param ops      the requests
     * @param actuals  what the server answered, in the same order
     * @param seen     a read after the burst
     * @param versions the content of every version seen
     * @return the state after the burst
     */
    @NotNull
    private State linearize(@NotNull final ChaosRun run,
                            @NotNull final State before,
                            @NotNull final List<Op> ops,
                            @NotNull final List<Actual> actuals,
                            @NotNull final Actual seen,
                            @NotNull final Map<Long, JsonNode> versions) {
        final List<Integer> indexes = new ArrayList<>();
        for (int index = 0; index < ops.size(); index++) {
            indexes.add(index);
        }
        for (final List<Integer> order : ChaosRun.orders(indexes)) {
            State state = before;
            boolean fits = true;
            for (final int index : order) {
                final Expected expected = state.expect(ops.get(index));
                final Actual actual = actuals.get(index);
                fits &= (expected.status() == 200) == actual.accepted();
                if (actual.accepted() && actual.version() >= 0) {
                    fits &= actual.version() == expected.after().version();
                }
                state = expected.after();
            }
            if (fits && state.shownBy(seen)) {
                State replay = before;
                for (final int index : order) {
                    final Expected expected = replay.expect(ops.get(index));
                    this.checkAnswer(run, ops.get(index), actuals.get(index), expected.after(), versions);
                    replay = expected.after();
                }
                return state;
            }
        }
        throw run.failure("no order of the burst explains the answers and the state the server shows afterwards, "
                + seen.status() + " " + seen.body() + "; before the burst it was " + before);
    }

    /**
     * Notes who changed which property with an accepted save.
     *
     * @param lastChanger the person who changed each property last, by path
     * @param before      the content before the save
     * @param after       the content after it
     * @param person      who saved
     */
    private static void record(@NotNull final Map<String, Integer> lastChanger,
                               @NotNull final JsonNode before,
                               @NotNull final JsonNode after,
                               final int person) {
        final Map<String, String> old = leaves(before);
        final Map<String, String> now = leaves(after);
        final Set<String> paths = new HashSet<>(old.keySet());
        paths.addAll(now.keySet());
        for (final String path : paths) {
            if (!Objects.equals(old.get(path), now.get(path))) {
                lastChanger.put(path, person);
            }
        }
    }

    /**
     * Returns the leaf properties of a roster by their history path.
     *
     * <p>The members carry no ids, so the history keeps the list as one property; an empty list is no property.
     *
     * @param content the roster
     * @return the values as JSON text by path
     */
    @NotNull
    private static Map<String, String> leaves(@NotNull final JsonNode content) {
        final Map<String, String> leaves = new LinkedHashMap<>();
        final JsonNode members = content.get("members");
        if (!members.isEmpty()) {
            leaves.put("/members", members.toString());
        }
        return leaves;
    }

    /**
     * Reads the whole content history of the document.
     *
     * @param run the run
     * @return the changes, newest first
     */
    @NotNull
    private JsonNode history(@NotNull final ChaosRun run) {
        final HttpTestClient.Answer history = run.send(this.people.get(0), "GET", this.document
                + "/history?limit=1000", null, Map.of());
        run.require(history.status() == 200, () -> "the history answered " + history.status() + ": "
                + history.body());
        return history.tree();
    }

    /**
     * Checks the content history against the accepted saves: for every property the newest change is by the person
     * whose accepted save changed it last and ends in the value the document has, every change belongs to a version
     * that person's save produced, and the changes of a property follow each other without a gap.
     *
     * @param run         the run
     * @param content     the content the document has
     * @param lastChanger the person who changed each property last, by path
     * @param accepted    the versions each person's accepted saves produced
     */
    private void checkHistory(@NotNull final ChaosRun run,
                              @NotNull final JsonNode content,
                              @NotNull final Map<String, Integer> lastChanger,
                              @NotNull final Map<Integer, Set<Long>> accepted) {
        final JsonNode history = this.history(run);
        final Map<String, JsonNode> newest = new HashMap<>();
        for (final JsonNode change : history) {
            newest.putIfAbsent(change.get("path").stringValue(), change);
            final String user = change.get("user").get("username").stringValue();
            final int person = this.names.indexOf(user);
            final long revision = change.get("revision").longValue();
            run.require(person >= 0 && accepted.getOrDefault(person, Set.of()).contains(revision), () -> "the "
                    + "history names " + user + " for version " + revision + ", which no accepted save of that "
                    + "person produced: " + change);
        }
        final Map<String, String> now = leaves(content);
        for (final Map.Entry<String, Integer> changed : lastChanger.entrySet()) {
            final JsonNode change = newest.get(changed.getKey());
            run.require(change != null, () -> "the history has no change of " + changed.getKey()
                    + ", which an accepted save of p" + changed.getValue() + " changed; it has " + history);
            final String user = change.get("user").get("username").stringValue();
            run.require(user.equals(this.names.get(changed.getValue())), () -> "the history names " + user
                    + " for the last change of " + changed.getKey() + ", but p" + changed.getValue()
                    + " made it: " + change);
            final String value = now.get(changed.getKey());
            final JsonNode after = change.get("after");
            run.require(value == null ? after.get("state").stringValue().equals("ABSENT")
                    : after.get("state").stringValue().equals("PRESENT")
                    && value.equals(after.get("value").toString()), () -> "the history ends " + changed.getKey()
                    + " in " + after + ", but the document has " + value);
        }
        this.checkHistoryChains(run, history);
    }

    /**
     * Checks that the changes of each property follow each other: what one change left is what the next one found.
     *
     * @param run     the run
     * @param history the changes, newest first
     */
    private void checkHistoryChains(@NotNull final ChaosRun run, @NotNull final JsonNode history) {
        final Map<String, JsonNode> newer = new HashMap<>();
        for (final JsonNode change : history) {
            final String path = change.get("path").stringValue();
            final JsonNode next = newer.put(path, change);
            run.require(next == null || next.get("before").equals(change.get("after")), () -> "the history of "
                    + path + " has a gap: a change left " + change.get("after") + " and the next one found "
                    + (next == null ? null : next.get("before")));
        }
    }
}
