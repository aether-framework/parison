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

package de.splatgames.parison.server.workspace.activity.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks over real HTTP the visits to a project and what changed since the previous one: the previous visit's
 * stability, the counts per document and person, the exclusion of the user's own changes, access, concurrent first
 * visits, and that a real save by another member shows up.
 *
 * <p>The server runs on a {@link SettableClock}, so visits happen at exactly the times a test sets. Change rows with
 * chosen times are written straight into the database; one test uses real saves.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:visits;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1", "parison.history.prune-cron=-"})
@ActiveProfiles("test")
@Import(ProjectVisitApiTest.Clocks.class)
final class ProjectVisitApiTest {

    /**
     * Makes the user names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The longest pause inside a visit.
     */
    private static final Duration GAP = Duration.ofMinutes(30);

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Places rows directly.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The clock of the server.
     */
    @Autowired
    private SettableClock clock;

    /**
     * The server administrator.
     */
    private HttpTestClient admin;

    /**
     * The prefix of this test's user names.
     */
    private String prefix;

    /**
     * The owner of the project under test.
     */
    private HttpTestClient owner;

    /**
     * The path of the project under test.
     */
    private String project;

    /**
     * The id of the project under test.
     */
    private UUID projectId;

    @BeforeEach
    void createProject() {
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.prefix = "v" + RUN.incrementAndGet();
        this.owner = this.admin.createUser(this.port, this.prefix + "owner");
        final HttpTestClient.Answer created = this.owner.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Visits " + this.prefix)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.project = created.location();
        this.projectId = UUID.fromString(created.tree().get("id").stringValue());
        this.owner.send("PUT", this.project + "/modules/core.translation", null);
    }

    @Test
    @DisplayName("the first visit has no previous visit, and requests within 30 minutes stay one visit")
    void firstVisitAndContinuation() {
        final Instant first = this.clock.advance(Duration.ofSeconds(1));
        final JsonNode one = this.visit(this.owner);

        assertThat(one.get("previousVisitAt").isNull()).isTrue();
        assertThat(Instant.parse(one.get("startedAt").stringValue())).isEqualTo(first);

        for (int step = 0; step < 6; step++) {
            this.clock.advance(GAP);
            final JsonNode again = this.visit(this.owner);
            assertThat(again.get("previousVisitAt").isNull()).as("step " + step).isTrue();
            assertThat(Instant.parse(again.get("startedAt").stringValue())).isEqualTo(first);
        }
    }

    @Test
    @DisplayName("a request after a longer pause starts a visit, and the previous visit stays stable inside it")
    void previousVisitIsStable() {
        this.visit(this.owner);
        final Instant lastOfFirst = this.clock.advance(Duration.ofMinutes(20));
        this.visit(this.owner);
        final Instant second = this.clock.advance(GAP.plusSeconds(1));
        final JsonNode started = this.visit(this.owner);

        assertThat(Instant.parse(started.get("previousVisitAt").stringValue())).isEqualTo(lastOfFirst);
        assertThat(Instant.parse(started.get("startedAt").stringValue())).isEqualTo(second);
        for (int minute = 0; minute < 3; minute++) {
            this.clock.advance(Duration.ofMinutes(10));
            final JsonNode inside = this.visit(this.owner);
            assertThat(inside).as("minute " + minute).isEqualTo(started);
        }

        this.clock.advance(GAP.plusMinutes(5));
        final JsonNode third = this.visit(this.owner);
        assertThat(Instant.parse(third.get("previousVisitAt").stringValue()))
                .isAfter(Instant.parse(started.get("startedAt").stringValue()));
    }

    @Test
    @DisplayName("every user has their own visits to the same project")
    void visitsArePerUser() {
        final HttpTestClient mara = this.member("mara", "EDITOR");
        this.visit(this.owner);
        this.clock.advance(Duration.ofHours(3));
        this.visit(this.owner);

        final JsonNode first = this.visit(mara);

        assertThat(first.get("previousVisitAt").isNull()).isTrue();
        assertThat(this.visit(this.owner).get("previousVisitAt").isNull()).isFalse();
    }

    @Test
    @DisplayName("counts what others changed since the previous visit per document and person, leaving out the "
            + "user's own changes")
    void countsOthersChanges() {
        final HttpTestClient mara = this.member("mara", "EDITOR");
        final HttpTestClient vera = this.member("vera", "VIEWER");
        final UUID ownerId = this.userId("owner");
        final UUID maraId = this.userId("mara");
        final UUID veraId = this.userId("vera");
        final UUID dialogue = this.document("Dialogue");
        final UUID tips = this.document("Tips");

        final Instant before = this.clock.advance(Duration.ofMinutes(1));
        this.insert(dialogue, "/a", maraId, before.minusSeconds(30));
        this.visit(this.owner);
        final Instant after = this.clock.advance(Duration.ofMinutes(40));
        this.insert(dialogue, "/a", maraId, after.minusSeconds(600));
        this.insert(dialogue, "/a", maraId, after.minusSeconds(500));
        this.insert(dialogue, "/b", maraId, after.minusSeconds(400));
        this.insert(dialogue, "/c", maraId, after.minusSeconds(300));
        this.insert(dialogue, "/a", veraId, after.minusSeconds(200));
        this.insert(dialogue, "/own", ownerId, after.minusSeconds(100));
        this.insert(tips, "/x", maraId, after.minusSeconds(900));
        this.insert(tips, "/y", null, after.minusSeconds(800));
        this.visit(this.owner);

        final JsonNode changes = this.changes(this.owner, "");

        final Instant previous = Instant.parse(changes.get("since").stringValue());
        assertThat(previous).isEqualTo(before);
        assertThat(entries(changes)).containsExactly(dialogue + " vera 1", dialogue + " mara 3", tips + " - 1",
                tips + " mara 1");
        final JsonNode mine = changes.get("entries").get(1);
        assertThat(mine.get("user").get("displayName").stringValue()).isEqualTo(this.prefix + "mara");
        assertThat(mine.get("user").get("colorIndex").intValue()).isGreaterThanOrEqualTo(0);
        assertThat(Instant.parse(mine.get("latestAt").stringValue())).isEqualTo(after.minusSeconds(300));
        assertThat(entries(this.changes(mara, "?since=" + before))).as("a user's own changes are no news to them")
                .containsExactly(dialogue + " owner 1", dialogue + " vera 1", tips + " - 1");
        assertThat(entries(this.changes(vera, ""))).as("vera has not visited yet").isEmpty();
    }

    @Test
    @DisplayName("an explicit time counts from there, and asking for changes is no visit")
    void explicitSinceAndNoVisitByReading() {
        final UUID maraId = this.memberId("mara");
        final UUID document = this.document("Doc");
        final Instant at = this.clock.advance(Duration.ofHours(1));
        this.insert(document, "/a", maraId, at.minusSeconds(120));
        this.insert(document, "/b", maraId, at.minusSeconds(60));

        final JsonNode none = this.changes(this.owner, "");
        final JsonNode since = this.changes(this.owner, "?since=" + at.minusSeconds(90));
        final JsonNode exact = this.changes(this.owner, "?since=" + at.minusSeconds(60));

        assertThat(none.get("since").isNull()).as("no previous visit yet").isTrue();
        assertThat(none.get("entries")).isEmpty();
        assertThat(entries(since)).containsExactly(document + " mara 1");
        assertThat(exact.get("entries")).as("strictly after the time").isEmpty();
        assertThat(this.visit(this.owner).get("previousVisitAt").isNull()).as("reading made no visit").isTrue();
    }

    @Test
    @DisplayName("real saves by another member are counted for any module, by changed properties")
    void countsRealSaves() {
        final HttpTestClient mara = this.member("mara", "EDITOR");
        final String document = this.documentPath("Real");
        this.visit(this.owner);
        this.clock.advance(Duration.ofMinutes(5));
        this.save(mara, document);
        this.clock.advance(GAP.plusMinutes(1));
        this.visit(this.owner);

        final JsonNode changes = this.changes(this.owner, "");

        assertThat(entries(changes)).hasSize(1);
        assertThat(changes.get("entries").get(0).get("documentId").stringValue())
                .isEqualTo(document.substring(document.lastIndexOf('/') + 1));
        assertThat(changes.get("entries").get(0).get("user").get("username").stringValue())
                .isEqualTo(this.prefix + "mara");
        assertThat(changes.get("entries").get(0).get("changes").intValue()).isEqualTo(2);
    }

    @Test
    @DisplayName("a former member's changes keep their name and have no color place")
    void describesFormerMembers() {
        this.member("mara", "EDITOR");
        final UUID maraId = this.userId("mara");
        final UUID document = this.document("Doc");
        this.visit(this.owner);
        final Instant at = this.clock.advance(GAP.plusMinutes(1));
        this.insert(document, "/a", maraId, at.minusSeconds(60));
        this.visit(this.owner);
        assertThat(this.owner.send("DELETE", this.project + "/members/" + this.prefix + "mara", null).status())
                .isEqualTo(204);

        final JsonNode changes = this.changes(this.owner, "");

        assertThat(entries(changes)).containsExactly(document + " mara 1");
        assertThat(changes.get("entries").get(0).get("user").get("colorIndex").isNull()).isTrue();
    }

    @Test
    @DisplayName("members of every role may read, strangers and unknown projects get 404, a bad time gets 400")
    void checksAccess() {
        final HttpTestClient vera = this.member("vera", "VIEWER");
        final HttpTestClient stranger = this.admin.createUser(this.port, this.prefix + "stranger");

        assertThat(vera.send("POST", this.project + "/visit", null).status()).isEqualTo(200);
        assertThat(vera.send("GET", this.project + "/changes", null).status()).isEqualTo(200);
        assertThat(stranger.send("POST", this.project + "/visit", null).status()).isEqualTo(404);
        assertThat(stranger.send("GET", this.project + "/changes", null).status()).isEqualTo(404);
        assertThat(this.owner.send("POST", "/api/v1/projects/" + UUID.randomUUID() + "/visit", null).status())
                .isEqualTo(404);
        assertThat(this.owner.send("GET", "/api/v1/projects/" + UUID.randomUUID() + "/changes", null).status())
                .isEqualTo(404);
        assertThat(this.owner.send("GET", this.project + "/changes?since=yesterday", null).status()).isEqualTo(400);
        assertThat(this.jdbc.queryForObject("select count(*) from project_visit where project_id = ? and user_id = ?",
                Integer.class, this.projectId, this.userId("stranger"))).as("a stranger leaves no trace").isZero();
    }

    @Test
    @DisplayName("simultaneous first visits all succeed and leave one row")
    void concurrentFirstVisits() throws Exception {
        final int threads = 8;
        final ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            final CountDownLatch start = new CountDownLatch(1);
            final List<Future<Integer>> results = new ArrayList<>();
            for (int index = 0; index < threads; index++) {
                results.add(pool.submit(() -> {
                    assertThat(start.await(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();
                    return this.owner.send("POST", this.project + "/visit", null).status();
                }));
            }
            start.countDown();
            for (final Future<Integer> result : results) {
                assertThat(result.get(Patience.seconds(30), TimeUnit.SECONDS)).isEqualTo(200);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(this.jdbc.queryForObject("select count(*) from project_visit where project_id = ?",
                Integer.class, this.projectId)).isEqualTo(1);
    }

    @Test
    @DisplayName("visits go with the project and with the account")
    void visitsAreDeletedWithTheirOwners() {
        this.member("mara", "EDITOR");
        this.visit(this.owner);

        assertThat(this.owner.send("DELETE", this.project, null).status()).isEqualTo(204);

        assertThat(this.jdbc.queryForObject("select count(*) from project_visit where project_id = ?",
                Integer.class, this.projectId)).isZero();
    }

    @Test
    @DisplayName("the OpenAPI document describes both endpoints")
    void describesTheApi() {
        final String api = this.owner.send("GET", "/v3/api-docs", null).body();

        assertThat(api).contains("\"/api/v1/projects/{projectId}/visit\"")
                .contains("\"/api/v1/projects/{projectId}/changes\"")
                .contains("\"summary\":\"Records a visit to a project\"")
                .contains("\"summary\":\"Lists what other people changed since a time\"")
                .contains("\"ProjectChanges\"").contains("\"DocumentChanges\"").contains("\"ProjectVisit\"");
    }

    /**
     * Records a visit.
     *
     * @param client the visitor
     * @return the visit
     */
    @NotNull
    private JsonNode visit(@NotNull final HttpTestClient client) {
        final HttpTestClient.Answer answer = client.send("POST", this.project + "/visit", null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Reads the changes since a time.
     *
     * @param client the reader
     * @param query  the query string, empty or starting with {@code ?}
     * @return the changes
     */
    @NotNull
    private JsonNode changes(@NotNull final HttpTestClient client, @NotNull final String query) {
        final HttpTestClient.Answer answer = client.send("GET", this.project + "/changes" + query, null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Describes the entries as {@code "<document id> <user name without prefix, or -> <changes>"}.
     *
     * @param changes the changes
     * @return one line per entry, in order
     */
    @NotNull
    private List<String> entries(@NotNull final JsonNode changes) {
        final List<String> lines = new ArrayList<>();
        for (final JsonNode entry : changes.get("entries")) {
            final JsonNode user = entry.get("user");
            lines.add(entry.get("documentId").stringValue() + " " + (user.isNull() ? "-"
                    : user.get("username").stringValue().substring(this.prefix.length())) + " "
                    + entry.get("changes").intValue());
        }
        return lines;
    }

    /**
     * Places a change row directly.
     *
     * @param document the document
     * @param path     the property path
     * @param user     the person, or {@code null} for a deleted account
     * @param at       the time
     */
    private void insert(@NotNull final UUID document,
                        @NotNull final String path,
                        @Nullable final UUID user,
                        @NotNull final Instant at) {
        this.jdbc.update("insert into content_change (id, project_id, document_id, revision, data_version, path, "
                + "old_value, new_value, user_id, changed_at, kind) values (?, ?, ?, 1, 1, ?, null, '1', ?, ?, "
                + "'edit')", UUID.randomUUID(), this.projectId, document, path, user,
                OffsetDateTime.ofInstant(at, ZoneOffset.UTC));
    }

    /**
     * Creates a translation document and returns its id.
     *
     * @param name the document name
     * @return the id
     */
    @NotNull
    private UUID document(@NotNull final String name) {
        final String path = this.documentPath(name);
        return UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
    }

    /**
     * Creates a translation document and returns its path.
     *
     * @param name the document name
     * @return the path
     */
    @NotNull
    private String documentPath(@NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "core.translation", "type", "table", "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Saves two new properties into a document as the given user.
     *
     * @param client   the writer
     * @param document the path of the document
     */
    private void save(@NotNull final HttpTestClient client, @NotNull final String document) {
        final HttpTestClient.Answer read = client.send("GET", document + "?open=false", null);
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        final JsonNode tree = read.tree();
        final ObjectNode content = (ObjectNode) tree.get("content");
        final ObjectNode extra = content.putObject("extra");
        extra.put("title", "Fire").put("subtitle", "Ice");
        final HttpTestClient.Answer saved = client.send("PUT", document + "/content", "{\"content\":" + content
                + ",\"dataVersion\":" + tree.get("summary").get("dataVersion").intValue() + ",\"version\":"
                + tree.get("summary").get("version").longValue() + "}");
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
    }

    /**
     * Creates an account and adds it to the project under test.
     *
     * @param name the name after the test prefix
     * @param role the project role
     * @return a browser logged in as the account
     */
    @NotNull
    private HttpTestClient member(@NotNull final String name, @NotNull final String role) {
        final HttpTestClient browser = this.admin.createUser(this.port, this.prefix + name);
        final HttpTestClient.Answer added = this.owner.send("PUT", this.project + "/members/" + this.prefix + name,
                HttpTestClient.json(Map.of("role", role)));
        assertThat(added.status()).as(added.body()).isEqualTo(200);
        return browser;
    }

    /**
     * Returns the account id of a member created by {@link #member}.
     *
     * @param name the name after the test prefix
     * @return the account id
     */
    @NotNull
    private UUID memberId(@NotNull final String name) {
        this.member(name, "EDITOR");
        return this.userId(name);
    }

    /**
     * Returns the account id of a user.
     *
     * @param name the name after the test prefix
     * @return the account id
     */
    @NotNull
    private UUID userId(@NotNull final String name) {
        return Objects.requireNonNull(this.jdbc.queryForObject(
                "select id from app_user where username = ?", UUID.class, this.prefix + name));
    }

    /**
     * Runs the server on a {@link SettableClock}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration(proxyBeanMethods = false)
    static class Clocks {

        /**
         * Creates the configuration.
         */
        Clocks() {
        }

        /**
         * Returns the clock every component of the server uses.
         *
         * @return the clock
         */
        @NotNull
        @Bean
        @Primary
        SettableClock settableClock() {
            return new SettableClock();
        }
    }
}
