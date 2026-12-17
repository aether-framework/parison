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

package de.splatgames.parison.server.content.history.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.persistence.PartState;
import de.splatgames.parison.server.content.document.persistence.PartStore;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.testing.AgentFixtures;
import de.splatgames.parison.server.testing.HttpTestClient;
import de.splatgames.parison.server.workspace.activity.service.ActivityRecorder;
import de.splatgames.parison.server.workspace.activity.service.ChangeKind;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks that no coalescing window ever merges the work of two authors, an author being a person together with the
 * agent and the tool call acting for them, or none.
 *
 * <p>Random sequences of writes by a person, two tool calls of one agent and a second agent, all for the same person,
 * go to the same few properties at random distances below and above the windows, through the content history, the
 * document activity and the stroke journal. A reference model applies each component's merging rule with the author
 * as part of the key, and the stored rows must equal the model's row for row. Stored states of parts are thinned and
 * must keep every state whose successor has another author. Fixed cases spell out person against agent against two
 * agents.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:coalescing;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1", "parison.history.prune-cron=-"})
@ActiveProfiles("test")
final class CoalescingKeyPropertyTest {

    /**
     * Makes the names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * Writes JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads the rows.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The content history.
     */
    @Autowired
    private ContentJournal journal;

    /**
     * The document activity.
     */
    @Autowired
    private ActivityRecorder activity;

    /**
     * The stroke journal.
     */
    @Autowired
    private StrokeJournal strokes;

    /**
     * The stored states of parts.
     */
    @Autowired
    private PartStore parts;

    /**
     * Finds the documents.
     */
    @Autowired
    private DocumentRepository documents;

    /**
     * Finds the person.
     */
    @Autowired
    private UserRepository users;

    /**
     * The person.
     */
    private UserEntity person;

    /**
     * A fresh document of this test.
     */
    private DocumentEntity document;

    /**
     * The authors: the person alone, two calls of one agent, another agent.
     */
    private List<Actor> authors;

    /**
     * Creates the person and a document.
     */
    @BeforeEach
    void createDocument() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String name = "c" + RUN.incrementAndGet() + "owner";
        final HttpTestClient owner = admin.createUser(this.port, name);
        final HttpTestClient.Answer project = owner.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Coalescing " + name)));
        assertThat(project.status()).as(project.body()).isEqualTo(201);
        assertThat(owner.send("PUT", project.location() + "/modules/core.translation", null).status())
                .isEqualTo(200);
        final HttpTestClient.Answer created = owner.send("POST", project.location() + "/documents",
                HttpTestClient.json(Map.of("module", "core.translation", "type", "table", "name", "Table")));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.document = this.documents.findById(UUID.fromString(created.location().substring(
                created.location().lastIndexOf('/') + 1))).orElseThrow();
        this.person = this.users.findByUsername(name).orElseThrow();
        final AgentRef claude = AgentFixtures.agent("Claude " + name);
        this.authors = List.of(Actor.of(this.person), new Actor(this.person, claude.withCall(UUID.randomUUID())),
                new Actor(this.person, claude.withCall(UUID.randomUUID())),
                new Actor(this.person, AgentFixtures.agent("Lektor " + name).withCall(UUID.randomUUID())));
    }

    /**
     * Returns the seeds: 1 and 2 in the gate, all six in the long run.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the content history merges a property's edits only within one author, exactly as the model does")
    void contentHistory(final long seed) {
        final ChaosRun run = new ChaosRun("content history coalescing by author", seed);
        final Map<String, String> current = new HashMap<>();
        final List<ModelRow> model = new ArrayList<>();
        Instant at = Instant.now().truncatedTo(ChronoUnit.MICROS);
        int sequence = 0;
        for (int step = 0; step < 80; step++) {
            final int author = run.below(this.authors.size());
            final String path = "/extra/p" + run.below(3);
            final String value = run.pick(List.of("a", "b", "c"));
            at = at.plus(Duration.ofSeconds(run.chance(0.8) ? run.below(240) : 600 + run.below(600)));
            run.step(author + " sets " + path + " to " + value + " at " + at);
            final ObjectNode before = content(current);
            final Map<String, String> next = new HashMap<>(current);
            next.put(path, value);
            final ObjectNode after = content(next);
            final Instant time = at;
            ActingAs.run(this.authors.get(author), () -> this.journal.record(this.document, before, after,
                    ContentChangeKind.EDIT, this.person, time));
            if (!value.equals(current.get(path))) {
                final ModelRow previous = model.stream().filter(row -> row.path.equals(path)
                        && !row.changedAt.isBefore(time.minus(ContentJournal.COALESCE_WINDOW)))
                        .max(Comparator.comparing((ModelRow row) -> row.changedAt)
                                .thenComparingInt(row -> row.sequence)).orElse(null);
                final boolean continued = previous != null && previous.author == author;
                // Two calls of one agent are authors 1 and 2; what either does is no other writer's to the other.
                final boolean othersSince = continued && model.stream().anyMatch(row -> row.sequence > previous.sequence
                        && !Objects.equals(this.authors.get(row.author).agent() == null ? null
                                : this.authors.get(row.author).agent().connectionId(),
                                this.authors.get(author).agent() == null ? null
                                        : this.authors.get(author).agent().connectionId()));
                if (continued && !Objects.equals(previous.old, value)) {
                    previous.now = value;
                    previous.changedAt = time;
                } else if (continued && !othersSince) {
                    model.remove(previous);
                } else {
                    model.add(new ModelRow(path, author, current.get(path), value, time, sequence++));
                }
                current.put(path, value);
            }
            final List<String> expected = model.stream().sorted(Comparator.comparing((ModelRow row) -> row.changedAt)
                    .thenComparingInt(row -> row.sequence)).map(row -> row.path + " " + this.key(row.author) + " "
                    + row.old + " -> " + row.now).toList();
            final List<String> stored = this.jdbc.query("select path, user_id, " + Attribution.COLUMNS
                    + ", old_value, new_value from content_change where document_id = ? order by changed_at, id",
                    (result, number) -> result.getString("path") + " "
                            + key(result.getObject("user_id", UUID.class), Attribution.read(result)) + " "
                            + text(result.getString("old_value")) + " -> " + text(result.getString("new_value")),
                    this.document.id());
            run.require(stored.equals(expected), () -> "stored rows " + stored + " differ from the model " + expected);
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("the activity continues a document's latest change only for the same author")
    void activity(final long seed) {
        final ChaosRun run = new ChaosRun("activity coalescing by author", seed);
        final List<ModelRow> model = new ArrayList<>();
        Instant at = Instant.now().truncatedTo(ChronoUnit.MICROS).plus(Duration.ofDays(1));
        for (int step = 0; step < 60; step++) {
            final int author = run.below(this.authors.size());
            at = at.plus(Duration.ofSeconds(run.chance(0.8) ? run.below(120) : 300 + run.below(600)));
            run.step(author + " saves at " + at);
            final Instant time = at;
            ActingAs.run(this.authors.get(author), () -> this.activity.changed(this.document, ChangeKind.UPDATED,
                    this.person, time));
            final ModelRow latest = model.isEmpty() ? null : model.getLast();
            if (latest != null && latest.author == author
                    && !time.isAfter(latest.changedAt.plus(ActivityRecorder.COALESCE_WINDOW))) {
                latest.changedAt = time;
            } else {
                model.add(new ModelRow("", author, null, null, time, step));
            }
            final List<String> expected = model.stream().map(row -> this.key(row.author) + " " + row.changedAt)
                    .toList();
            final List<String> stored = this.jdbc.query("select user_id, changed_at, " + Attribution.COLUMNS
                    + " from document_change where document_id = ? and kind = 'UPDATED' order by changed_at, id",
                    (result, number) -> key(result.getObject("user_id", UUID.class), Attribution.read(result)) + " "
                            + result.getObject("changed_at", OffsetDateTime.class).toInstant(),
                    this.document.id());
            run.require(stored.equals(expected), () -> "stored rows " + stored + " differ from the model " + expected);
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("a slice extends only its own author's stroke, even under a stroke id another author used")
    void strokes(final long seed) {
        final ChaosRun run = new ChaosRun("stroke coalescing by author", seed);
        final Map<String, Integer> model = new HashMap<>();
        Instant at = Instant.now().truncatedTo(ChronoUnit.MICROS);
        for (int step = 0; step < 60; step++) {
            final int author = run.below(this.authors.size());
            final String stroke = "s" + run.below(2);
            final int count = 1 + run.below(5);
            at = at.plus(Duration.ofMillis(run.below(500)));
            run.step(author + " paints " + count + " under " + stroke);
            final Instant time = at;
            ActingAs.run(this.authors.get(author), () -> this.strokes.record(this.document, this.person,
                    new StrokeJournal.Slice(stroke, "paint", "tiles/ground", count, 0, 0, count, count), time));
            model.merge(stroke + " " + this.key(author), count, Integer::sum);
            final Map<String, Integer> stored = new HashMap<>();
            this.jdbc.query("select stroke, user_id, cell_count, " + Attribution.COLUMNS + " from document_stroke "
                    + "where document_id = ?", result -> {
                        stored.merge(result.getString("stroke") + " " + key(result.getObject("user_id", UUID.class),
                                Attribution.read(result)), result.getInt("cell_count"), (first, second) -> -1);
                    }, this.document.id());
            run.require(stored.equals(model), () -> "stored strokes " + stored + " differ from the model " + model);
        }
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("thinning stored states keeps every state whose next state has another author")
    void partStates(final long seed) {
        final ChaosRun run = new ChaosRun("thinning of part states by author", seed);
        final Instant start = Instant.parse("2026-01-01T00:00:00Z").plus(Duration.ofDays(run.below(300)));
        final List<PartState> states = new ArrayList<>();
        final List<Integer> authorOf = new ArrayList<>();
        Instant at = start;
        for (int index = 0; index < 50; index++) {
            at = at.plus(Duration.ofSeconds(1 + run.below(run.chance(0.8) ? 90 : 900)));
            final int author = run.below(this.authors.size());
            final AgentRef agent = this.authors.get(author).agent();
            states.add(new PartState(UUID.randomUUID(), "tiles/ground/0,0", index + 1, 1, "{\"n\":" + index + "}",
                    this.person.id(), at, "edit", Attribution.of(agent)));
            authorOf.add(author);
            run.step(author + " stores state " + index + " at " + at);
        }
        this.parts.insertStates(this.document.id(), states);
        this.parts.pruneStates(start.minus(Duration.ofDays(1)), at.plus(Duration.ofDays(1)));
        final List<UUID> expected = new ArrayList<>();
        for (int index = 0; index < states.size(); index++) {
            final boolean last = index == states.size() - 1;
            if (last || window(states.get(index + 1)) != window(states.get(index))
                    || !Objects.equals(authorOf.get(index + 1), authorOf.get(index))) {
                expected.add(states.get(index).id());
            }
        }
        final List<UUID> kept = this.jdbc.queryForList("select id from document_part_revision where document_id = ? "
                + "order by changed_at, id", UUID.class, this.document.id());
        run.require(kept.equals(expected), () -> "kept " + kept.size() + " states " + kept + " instead of "
                + expected.size() + " " + expected);
        final List<String> attributed = this.jdbc.query("select " + Attribution.COLUMNS + " from "
                + "document_part_revision where document_id = ? order by changed_at, id",
                (result, number) -> Attribution.read(result).toString(), this.document.id());
        final List<String> wanted = new ArrayList<>();
        for (int index = 0; index < states.size(); index++) {
            if (expected.contains(states.get(index).id())) {
                wanted.add(states.get(index).attribution().toString());
            }
        }
        run.require(attributed.equals(wanted), () -> "kept states lost their agents: " + attributed);
    }

    @Test
    @DisplayName("person, agent, a second call and a second agent each keep their own row of one property")
    void personAgentAndTwoAgents() {
        final Map<String, String> current = new HashMap<>();
        final Instant start = Instant.now().truncatedTo(ChronoUnit.MICROS).plus(Duration.ofDays(2));
        final String[] values = {"person", "agent", "person again", "second call", "second agent", "second agent 2"};
        final int[] authors = {0, 1, 0, 2, 3, 3};
        for (int index = 0; index < values.length; index++) {
            final ObjectNode before = content(current);
            current.put("/extra/title", values[index]);
            final ObjectNode after = content(current);
            final Instant time = start.plus(Duration.ofSeconds(index));
            ActingAs.run(this.authors.get(authors[index]), () -> this.journal.record(this.document, before, after,
                    ContentChangeKind.EDIT, this.person, time));
        }
        final List<String> rows = this.jdbc.query("select new_value, " + Attribution.COLUMNS + " from content_change "
                + "where document_id = ? order by changed_at, id", (result, number) -> text(result.getString(
                "new_value")) + " by " + key(this.person.id(), Attribution.read(result)), this.document.id());
        assertThat(rows).containsExactly("person by " + this.key(0), "agent by " + this.key(1),
                "person again by " + this.key(0), "second call by " + this.key(2),
                "second agent 2 by " + this.key(3));
    }

    /**
     * Returns the key of an author.
     *
     * @param author the author's index
     * @return the key
     */
    @NotNull
    private String key(final int author) {
        return key(this.person.id(), Attribution.of(this.authors.get(author).agent()));
    }

    /**
     * Returns the key of a stored row's author.
     *
     * @param person      the row's person
     * @param attribution the row's agent columns
     * @return the key
     */
    @NotNull
    private static String key(@Nullable final UUID person, @NotNull final Attribution attribution) {
        return person + "/" + attribution.connectionId() + "/" + attribution.callId();
    }

    /**
     * Builds a document's content from properties of its extra data.
     *
     * @param values the values by path {@code /extra/<name>}
     * @return the content
     */
    @NotNull
    private static ObjectNode content(@NotNull final Map<String, String> values) {
        final ObjectNode content = MAPPER.createObjectNode();
        final ObjectNode extra = content.putObject("extra");
        values.forEach((path, value) -> extra.put(path.substring("/extra/".length()), value));
        return content;
    }

    /**
     * Reads a stored JSON string value.
     *
     * @param stored the stored JSON text, or {@code null}
     * @return the string, or {@code null}
     */
    @Nullable
    private static String text(@Nullable final String stored) {
        return stored == null ? null : MAPPER.readTree(stored).stringValue();
    }

    /**
     * Returns the thinning window of a state.
     *
     * @param state the state
     * @return the window
     */
    private static long window(@NotNull final PartState state) {
        return state.changedAt().getEpochSecond() / PartStore.WINDOW_SECONDS;
    }

    /**
     * A row of the reference model.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ModelRow {

        /**
         * The property.
         */
        private final String path;

        /**
         * The author's index.
         */
        private final int author;

        /**
         * The value before.
         */
        private final String old;

        /**
         * The value after.
         */
        private String now;

        /**
         * When the row was last written.
         */
        private Instant changedAt;

        /**
         * The order the rows were created in.
         */
        private final int sequence;

        /**
         * Creates a row.
         *
         * @param path      the property
         * @param author    the author's index
         * @param old       the value before
         * @param now       the value after
         * @param changedAt when it was written
         * @param sequence  the order of creation
         */
        ModelRow(@NotNull final String path,
                 final int author,
                 @Nullable final String old,
                 @Nullable final String now,
                 @NotNull final Instant changedAt,
                 final int sequence) {
            this.path = path;
            this.author = author;
            this.old = old;
            this.now = now;
            this.changedAt = changedAt;
            this.sequence = sequence;
        }
    }
}
