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

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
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
import tools.jackson.databind.JsonNode;

/**
 * Lets two people add, move and remove the points of one story at the same moment over real HTTP, and checks that
 * every point they made is there once, with the title it was given, until somebody removed it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.datasource.url=jdbc:h2:mem:storypoints;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1")
@ActiveProfiles("test")
final class StoryPointActionsTest {

    /**
     * How many rounds a run has; in each, both people act at once.
     */
    private static final int ROUNDS = 25;

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Empties the trash as the passing time does.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The people: the owner, an editor, and one who may only read.
     */
    private List<HttpTestClient> people;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * Creates a project with the Story module for two people who write and one who reads.
     */
    @BeforeEach
    void createProject() {
        final String suffix = UUID.randomUUID().toString().substring(0, 6);
        final HttpTestClient administrator = new HttpTestClient(this.port).loginAsAdministrator();
        this.people = List.of(administrator.createUser(this.port, "mira" + suffix),
                administrator.createUser(this.port, "ada" + suffix),
                administrator.createUser(this.port, "tom" + suffix));
        final HttpTestClient owner = this.people.get(0);
        this.project = owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name", "Tale"))).location();
        for (final String module : List.of("core.translation", "core.map", "core.world", "core.npc", "core.story")) {
            assertThat(owner.send("PUT", this.project + "/modules/" + module, null).status()).as(module)
                    .isLessThan(300);
        }
        for (final Map.Entry<String, String> member : Map.of("ada", "EDITOR", "tom", "VIEWER").entrySet()) {
            assertThat(owner.send("PUT", this.project + "/members/" + member.getKey() + suffix,
                    HttpTestClient.json(Map.of("role", member.getValue()))).status()).isEqualTo(200);
        }
    }

    /**
     * Returns the seeds of the runs.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("two people who add, move and remove at once keep every moment once")
    void keepsEveryMoment(final long seed) {
        final ChaosRun run = new ChaosRun("two people in the list of points", seed);
        final Map<String, String> titles = new HashMap<>();
        for (int round = 0; round < ROUNDS; round++) {
            final Map<String, JsonNode> before = this.points();
            final List<Callable<HttpTestClient.Answer>> both = new ArrayList<>();
            final List<String> created = new ArrayList<>();
            final List<String> removed = new ArrayList<>();
            for (int person = 0; person < 2; person++) {
                final HttpTestClient who = this.people.get(person);
                final List<String> ids = List.copyOf(before.keySet());
                if (ids.size() < 3 || run.chance(0.4)) {
                    final String title = "moment " + round + " of " + person;
                    created.add(title);
                    final String rank = "V" + round + "x" + person + "q";
                    final String id = StableIds.next();
                    // A request whose answer is slow is sent again while the first one still runs.
                    for (int copy = run.chance(0.5) ? 2 : 1; copy > 0; copy--) {
                        both.add(() -> this.create(who, sentence(id, title, rank)));
                    }
                } else if (run.chance(0.8)) {
                    final String id = run.pick(ids);
                    final String rank = run.pick(List.of("G", "V", "Vk", "k", "z"));
                    both.add(() -> this.act(who, "points_order", Map.of("places",
                            List.of(Map.of("id", id, "rank", rank)))));
                } else {
                    final String id = run.pick(ids);
                    removed.add(id);
                    final long version = before.get(id).get("summary").get("version").longValue();
                    both.add(() -> this.act(who, "point_trash", Map.of("id", id, "version", version)));
                }
            }
            final List<HttpTestClient.Answer> answers = run.burst(both);
            run.step("round " + round + ": " + answers.stream().map(HttpTestClient.Answer::status).toList());
            run.require(answers.stream().allMatch(answer -> answer.status() < 500), () -> "the server failed: "
                    + answers);
            final Map<String, JsonNode> after = this.points();
            for (final String title : created) {
                final List<String> there = after.entrySet().stream().filter(entry -> title.equals(title(
                        entry.getValue()))).map(Map.Entry::getKey).toList();
                run.require(there.size() == 1, () -> "\"" + title + "\" is there " + there.size() + " times");
                titles.put(there.getFirst(), title);
            }
            titles.keySet().removeIf(id -> removed.contains(id) && !after.containsKey(id));
            final Map<String, String> now = new HashMap<>();
            after.forEach((id, point) -> now.put(id, title(point)));
            run.require(now.equals(titles), () -> "the list is " + now + " instead of " + titles);
        }
    }

    @Test
    @DisplayName("sentences that arrive twice at the same moment are stored once each")
    void doubledRequests() {
        final ChaosRun run = new ChaosRun("every request twice at once", 1);
        final Set<String> ids = new HashSet<>();
        for (int round = 0; round < 10; round++) {
            final List<Map<String, Object>> paste = new ArrayList<>();
            for (int line = 0; line < 3; line++) {
                paste.add(sentence(StableIds.next(), "Line " + line + " of " + round, "V" + (line + 1)));
            }
            paste.forEach(line -> ids.add((String) line.get("id")));
            final HttpTestClient who = this.people.get(round % 2);
            final Callable<HttpTestClient.Answer> send = () -> this.createAll(who, paste);
            for (final HttpTestClient.Answer answer : run.burst(List.of(send, send, send))) {
                assertThat(answer.status()).as(answer.body()).isEqualTo(200);
                assertThat(answer.tree().findValue("count").intValue()).isEqualTo(3);
            }
        }
        assertThat(this.points()).containsOnlyKeys(ids);
    }

    @Test
    @DisplayName("a request that arrives again makes nothing after its moment was moved, named or thrown away")
    void repeatedRequest() {
        final HttpTestClient owner = this.people.get(0);
        final HttpTestClient editor = this.people.get(1);
        final String id = StableIds.next();
        final Map<String, Object> line = sentence(id, "Juno arrives", "Vq7");
        final String first = this.create(editor, line).body();
        final JsonNode made = this.points().get(id);
        assertThat(made).isNotNull();

        assertThat(this.create(editor, line).body()).isEqualTo(first);
        assertThat(this.act(owner, "points_order", Map.of("places", List.of(Map.of("id", id, "rank", "a"))))
                .status()).isEqualTo(200);
        assertThat(owner.send("PATCH", this.project + "/documents/" + id, HttpTestClient.json(Map.of("name",
                "Landing", "version", this.version(id)))).status()).isEqualTo(200);
        final Map<String, JsonNode> moved = this.points();
        assertThat(this.create(editor, line).body()).isEqualTo(first);
        assertThat(this.points()).isEqualTo(moved);

        assertThat(this.act(owner, "point_trash", Map.of("id", id, "version", this.version(id))).status())
                .isEqualTo(200);
        assertThat(this.create(editor, line).body()).isEqualTo(first);
        assertThat(this.points()).as("a moment in the trash is not made again").isEmpty();
        // The trash is emptied after a while; only the activity still names the moment.
        assertThat(this.jdbc.update("delete from folder_deletion")).isPositive();
        assertThat(this.create(editor, line).body()).isEqualTo(first);
        assertThat(this.points()).isEmpty();
    }

    @Test
    @DisplayName("a request that arrives again says nothing about a moment the person may no longer see")
    void hiddenMoment() {
        final HttpTestClient owner = this.people.get(0);
        final HttpTestClient editor = this.people.get(1);
        final String id = StableIds.next();
        final Map<String, Object> line = sentence(id, "Juno arrives", "Vq7");
        final HttpTestClient.Answer first = this.create(editor, line);
        final String folder = owner.send("POST", this.project + "/folders", HttpTestClient.json(Map.of("name",
                "Secret"))).tree().get("id").stringValue();
        assertThat(owner.send("POST", this.project + "/entries/moves", HttpTestClient.json(Map.of("moves",
                List.of(Map.of("entry", "document", "id", id, "folder", folder, "version", this.version(id))))))
                .status()).isEqualTo(200);
        final String access = this.project + "/folders/" + folder + "/access";
        final Map<String, Object> limits = new HashMap<>();
        limits.put("view", Map.of("restricted", true, "people", List.of()));
        limits.put("change", null);
        limits.put("version", owner.send("GET", access, null).tree().get("folder").get("version").longValue());
        assertThat(owner.send("PUT", access, HttpTestClient.json(limits)).status()).isLessThan(300);
        assertThat(editor.send("GET", this.project + "/documents/" + id, null).status()).isEqualTo(404);
        final Map<String, JsonNode> before = this.points();

        final HttpTestClient.Answer again = this.create(editor, line);

        assertThat(again.status()).isEqualTo(first.status());
        assertThat(again.body()).isEqualTo(first.body());
        assertThat(this.points()).isEqualTo(before).containsOnlyKeys(id);
    }

    @Test
    @DisplayName("a paste with one line that cannot be stored stores none")
    void allOrNothing() {
        final HttpTestClient owner = this.people.get(0);
        final HttpTestClient.Answer refused = this.createAll(owner, List.of(
                sentence(StableIds.next(), "Juno arrives", "V"), sentence(StableIds.next(), "Ida leaves", "V0")));
        assertThat(refused.status()).as(refused.body()).isBetween(400, 499);
        assertThat(this.points()).isEmpty();
    }

    @Test
    @DisplayName("a person who may only read makes, moves and removes nothing")
    void readersChangeNothing() {
        final String id = StableIds.next();
        this.create(this.people.get(0), sentence(id, "Juno arrives", "V"));
        final JsonNode before = this.points().get(id);
        final HttpTestClient reader = this.people.get(2);
        for (final HttpTestClient.Answer answer : List.of(
                this.create(reader, sentence(StableIds.next(), "No", "W")),
                this.create(reader, sentence(id, "Juno arrives", "V")),
                this.act(reader, "points_order", Map.of("places", List.of(Map.of("id", id, "rank", "W")))),
                this.act(reader, "point_trash", Map.of("id", id, "version", 1)))) {
            assertThat(answer.status()).as(answer.body()).isBetween(400, 499);
        }
        assertThat(this.points()).containsOnlyKeys(id);
        assertThat(this.points().get(id).get("content")).isEqualTo(before.get("content"));
    }

    @Test
    @DisplayName("a moment a colleague wrote in meanwhile does not go to the trash unseen")
    void staleTrash() {
        final HttpTestClient owner = this.people.get(0);
        final String id = StableIds.next();
        this.create(owner, sentence(id, "Juno arrives", "V"));
        final long seen = this.points().get(id).get("summary").get("version").longValue();
        assertThat(this.act(this.people.get(1), "points_order", Map.of("places", List.of(Map.of("id", id, "rank",
                "W")))).status()).isEqualTo(200);

        final HttpTestClient.Answer refused = this.act(owner, "point_trash", Map.of("id", id, "version", seen));

        assertThat(refused.status()).as(refused.body()).isBetween(400, 499);
        assertThat(this.points()).containsOnlyKeys(id);
    }

    @Test
    @DisplayName("a moment written by one person is never stored under another person's session, and is stored once "
            + "its writer is back")
    void refusesTheMomentOfSomebodyElse() {
        final HttpTestClient mira = this.people.get(0);
        final HttpTestClient ada = this.people.get(1);
        final String miraName = mira.send("GET", "/api/v1/session", null).tree().get("username")
                .stringValue();
        final String body = HttpTestClient.json(Map.of("points", List.of(sentence(StableIds.next(), "Juno", "V"))));

        for (int attempt = 0; attempt < 3; attempt++) {
            final HttpTestClient.Answer refused = this.actAs(ada, miraName, "points_create", body);
            assertThat(refused.status()).as(refused.body()).isEqualTo(401);
            assertThat(refused.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:other-person");
            assertThat(this.points()).isEmpty();
        }

        assertThat(this.actAs(mira, miraName, "points_create", body).status()).isEqualTo(200);
        assertThat(this.points()).hasSize(1);
    }

    /**
     * Describes a point to make.
     *
     * @param id    the id the browser chose
     * @param title the sentence
     * @param rank  the rank
     * @return the point as the action takes it
     */
    @NotNull
    private static Map<String, Object> sentence(@NotNull final String id, @NotNull final String title,
                                                @NotNull final String rank) {
        return Map.of("id", id, "title", title, "rank", rank);
    }

    /**
     * Makes one point.
     *
     * @param who  the person
     * @param line the point
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer create(@NotNull final HttpTestClient who, @NotNull final Map<String, Object> line) {
        return this.createAll(who, List.of(line));
    }

    /**
     * Makes points.
     *
     * @param who   the person
     * @param lines the points
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer createAll(@NotNull final HttpTestClient who,
                                            @NotNull final List<Map<String, Object>> lines) {
        return this.act(who, "points_create", Map.of("points", lines));
    }

    /**
     * Reads the version of a point.
     *
     * @param id the point
     * @return the version
     */
    private long version(@NotNull final String id) {
        return this.points().get(id).get("summary").get("version").longValue();
    }

    /**
     * Runs one of the actions.
     *
     * @param who    the person
     * @param action the name of the action
     * @param input  the input
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer act(@NotNull final HttpTestClient who, @NotNull final String action,
                                      @NotNull final Map<String, ?> input) {
        return who.send("POST", this.project + "/modules/core.story/actions/" + action,
                HttpTestClient.json(Map.of("version", 1, "input", input)));
    }

    /**
     * Runs an action under one person's session, for the person the request names.
     *
     * @param session the browser the request comes from
     * @param person  the login name in the header
     * @param action  the action
     * @param points  the input as JSON
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer actAs(@NotNull final HttpTestClient session, @NotNull final String person,
                                        @NotNull final String action, @NotNull final String points) {
        return session.send("POST", this.project + "/modules/core.story/actions/" + action,
                "{\"version\":1,\"input\":" + points + "}", Map.of("X-Parison-Person", person));
    }

    /**
     * Reads the points of the project.
     *
     * @return the documents as the server answers them, by id
     */
    @NotNull
    private Map<String, JsonNode> points() {
        final HttpTestClient owner = this.people.get(0);
        final JsonNode list = owner.send("GET", this.project + "/documents", null).tree();
        final Map<String, JsonNode> points = new HashMap<>();
        for (final JsonNode summary : list) {
            if ("point".equals(summary.get("type").stringValue())) {
                final String id = summary.get("id").stringValue();
                points.put(id, owner.send("GET", this.project + "/documents/" + id, null).tree());
            }
        }
        return points;
    }

    /**
     * Reads the title of a point.
     *
     * @param point the document
     * @return the title
     */
    @NotNull
    private static String title(@NotNull final JsonNode point) {
        return point.get("content").get("title").stringValue();
    }
}
