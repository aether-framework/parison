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

package de.splatgames.parison.server.content.history.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.history.service.HistoryPruner;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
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
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Checks over real HTTP that saves write the content history and that the history endpoints read it: leaf rows per
 * save, attribution under concurrent saves, merging at the ten-minute boundary, kinds, paging, permissions, pruning,
 * deletion and that archives carry no history.
 *
 * <p>The server runs on a {@link SettableClock}, so a save happens at exactly the time a test sets.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"spring.datasource.url=jdbc:h2:mem:history;MODE=PostgreSQL;DATABASE_TO_LOWER=TRUE;"
                + "DEFAULT_NULL_ORDERING=HIGH;DB_CLOSE_DELAY=-1", "parison.history.prune-cron=-"})
@ActiveProfiles("test")
@Import(HistoryApiTest.Clocks.class)
final class HistoryApiTest {

    /**
     * Makes the user names of every test unique, because the tests share one database.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The id of the first entry the tests add.
     */
    private static final String ENTRY = "019a0000-0000-7000-8000-000000000001";

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads and places rows directly.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * The clock of the server.
     */
    @Autowired
    private SettableClock clock;

    /**
     * Prunes the history.
     */
    @Autowired
    private HistoryPruner pruner;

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

    @BeforeEach
    void createProject() {
        this.admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.prefix = "h" + RUN.incrementAndGet();
        this.owner = this.admin.createUser(this.port, this.prefix + "owner");
        final HttpTestClient.Answer created = this.owner.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "History " + this.prefix)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        this.project = created.location();
        this.owner.send("PUT", this.project + "/modules/core.translation", null);
    }

    @Test
    @DisplayName("a save records one row per changed leaf, with the user, the time and the document version")
    void recordsLeafChanges() {
        final String document = this.document("Table");
        final Instant at = this.clock.advance(Duration.ofSeconds(1));
        this.save(this.owner, document, content -> {
            entries(content).addObject().put("id", ENTRY).put("key", "menu.start").putObject("texts");
            extra(content).put("title", "Fire");
        }, null);

        final JsonNode revisions = this.history(this.owner, document, "");
        assertThat(paths(revisions)).containsExactlyInAnyOrder("/entries/{" + ENTRY + "}/id",
                "/entries/{" + ENTRY + "}/key", "/extra/title");
        final JsonNode title = find(revisions, "/extra/title");
        assertThat(title.get("kind").stringValue()).isEqualTo("EDIT");
        assertThat(title.get("before").toString()).isEqualTo("{\"state\":\"ABSENT\",\"value\":null,\"length\":null}");
        assertThat(title.get("after").toString())
                .isEqualTo("{\"state\":\"PRESENT\",\"value\":\"Fire\",\"length\":null}");
        assertThat(title.get("revision").longValue()).isEqualTo(1);
        assertThat(title.get("dataVersion").intValue()).isEqualTo(this.dataVersion(document));
        assertThat(Instant.parse(title.get("at").stringValue())).isEqualTo(at);
        assertThat(title.get("user").toString()).isEqualTo("{\"username\":\"" + this.prefix + "owner\","
                + "\"displayName\":\"" + this.prefix + "owner\",\"colorIndex\":0}");
        assertThat(title.get("restorable").booleanValue()).isTrue();
    }

    @Test
    @DisplayName("a save that changes nothing and creating a document write no row")
    void recordsNothingWithoutChange() {
        final String document = this.document("Table");
        assertThat(this.rowCount(document)).isZero();
        this.save(this.owner, document, content -> extra(content).put("title", "Fire"), null);
        this.clock.advance(Duration.ofMinutes(30));

        this.save(this.owner, document, content -> { }, null);
        this.save(this.owner, document, content -> entries(content).removeAll(), null);

        assertThat(this.rowCount(document)).isEqualTo(1);
    }

    @Test
    @DisplayName("two people saving disjoint changes at the same time each get exactly their own rows")
    void attributesConcurrentSaves() throws Exception {
        final String document = this.document("Table");
        final HttpTestClient alice = this.member("alice", "EDITOR");
        final HttpTestClient bob = this.member("bob", "EDITOR");
        final CountDownLatch start = new CountDownLatch(1);
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            final Future<?> first = pool.submit(() -> this.saveMany(alice, document, "alice", start));
            final Future<?> second = pool.submit(() -> this.saveMany(bob, document, "bob", start));
            start.countDown();
            first.get(Patience.seconds(60), TimeUnit.SECONDS);
            second.get(Patience.seconds(60), TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
        }

        final JsonNode revisions = this.history(this.owner, document, "?limit=100");
        final Map<String, String> byPath = new LinkedHashMap<>();
        for (final JsonNode revision : revisions) {
            byPath.put(revision.get("path").stringValue(), revision.get("user").get("username").stringValue());
        }
        assertThat(byPath).hasSize(16);
        for (int index = 0; index < 8; index++) {
            assertThat(byPath).containsEntry("/alice/n" + index, this.prefix + "alice")
                    .containsEntry("/bob/n" + index, this.prefix + "bob");
        }
        final JsonNode content = this.read(this.owner, document).get("content");
        assertThat(content.get("alice").size()).isEqualTo(8);
        assertThat(content.get("bob").size()).isEqualTo(8);
    }

    @Test
    @DisplayName("a person's edits of one property merge up to exactly ten minutes apart, not one microsecond more")
    void mergesWithinTenMinutes() {
        final String document = this.document("Table");
        final Instant first = this.clock.advance(Duration.ofSeconds(1));
        this.save(this.owner, document, content -> extra(content).put("title", "a"), null);
        final Instant second = this.clock.advance(Duration.ofMinutes(10));
        this.save(this.owner, document, content -> extra(content).put("title", "b"), null);

        JsonNode revisions = this.history(this.owner, document, "");
        assertThat(revisions.size()).isEqualTo(1);
        assertThat(revisions.get(0).get("before").get("state").stringValue()).isEqualTo("ABSENT");
        assertThat(revisions.get(0).get("after").get("value").stringValue()).isEqualTo("b");
        assertThat(Instant.parse(revisions.get(0).get("at").stringValue())).isEqualTo(second).isAfter(first);
        assertThat(revisions.get(0).get("revision").longValue()).isEqualTo(2);

        this.clock.advance(Duration.ofMinutes(10).plusNanos(1_000));
        this.save(this.owner, document, content -> extra(content).put("title", "c"), null);

        revisions = this.history(this.owner, document, "");
        assertThat(revisions.size()).isEqualTo(2);
        assertThat(revisions.get(0).get("before").get("value").stringValue()).isEqualTo("b");
        assertThat(revisions.get(0).get("after").get("value").stringValue()).isEqualTo("c");
    }

    @Test
    @DisplayName("another person's edit in between, a restore or an import ends a run of edits")
    void mergesOnlyConsecutiveEditsOfOnePerson() {
        final String document = this.document("Table");
        final HttpTestClient editor = this.member("editor", "EDITOR");
        this.clock.advance(Duration.ofSeconds(1));
        this.save(this.owner, document, content -> extra(content).put("title", "a"), null);
        this.clock.advance(Duration.ofMinutes(1));
        this.save(editor, document, content -> extra(content).put("title", "b"), null);
        this.clock.advance(Duration.ofMinutes(1));
        this.save(this.owner, document, content -> extra(content).put("title", "c"), null);
        this.clock.advance(Duration.ofMinutes(1));
        this.save(this.owner, document, content -> extra(content).put("title", "b"), "restore");
        this.clock.advance(Duration.ofMinutes(1));
        this.save(this.owner, document, content -> extra(content).put("title", "d"), null);
        this.clock.advance(Duration.ofMinutes(1));
        this.save(this.owner, document, content -> extra(content).put("title", "e"), "IMPORT");

        final List<String> lines = new ArrayList<>();
        for (final JsonNode revision : this.history(this.owner, document, "")) {
            lines.add(revision.get("kind").stringValue() + " by " + revision.get("user").get("username")
                    .stringValue().substring(this.prefix.length()) + ": " + value(revision.get("before")) + " -> "
                    + value(revision.get("after")));
        }
        assertThat(lines).containsExactly("IMPORT by owner: \"d\" -> \"e\"", "EDIT by owner: \"b\" -> \"d\"",
                "RESTORE by owner: \"c\" -> \"b\"", "EDIT by owner: \"b\" -> \"c\"", "EDIT by editor: \"a\" -> \"b\"",
                "EDIT by owner: (absent) -> \"a\"");
    }

    @Test
    @DisplayName("a property changed and changed back within the window leaves no row")
    void dropsRevertedChanges() {
        final String document = this.document("Table");
        this.clock.advance(Duration.ofSeconds(1));
        this.save(this.owner, document, content -> extra(content).put("draft", "x"), null);
        this.clock.advance(Duration.ofMinutes(2));
        this.save(this.owner, document, content -> content.remove("extra"), null);

        assertThat(this.rowCount(document)).isZero();
    }

    @Test
    @DisplayName("an unknown change kind is refused and stores nothing")
    void refusesUnknownKinds() {
        final String document = this.document("Table");
        final JsonNode read = this.read(this.owner, document);
        final ObjectNode content = (ObjectNode) read.get("content");
        extra(content).put("title", "x");

        final HttpTestClient.Answer refused = this.owner.send("PUT", document + "/content", body(read, content),
                Map.of("Parison-Change-Kind", "migration"));

        assertThat(refused.status()).isEqualTo(422);
        assertThat(refused.detail()).isEqualTo("The header Parison-Change-Kind must be edit, restore or import; it "
                + "is \"migration\"");
        assertThat(this.rowCount(document)).isZero();
    }

    @Test
    @DisplayName("lists changes under a path newest first, page by page, and checks its parameters")
    void pagesUnderAPath() {
        final String document = this.document("Table");
        for (int index = 0; index < 5; index++) {
            final int value = index;
            this.clock.advance(Duration.ofMinutes(11));
            this.save(this.owner, document, content -> {
                extra(content).put("title", "t" + value);
                extra(content).put("title-other", "o" + value);
                content.putObject("extras").put("x", value);
                content.put("extra-b", value);
            }, null);
        }

        final JsonNode under = this.history(this.owner, document, "?path=" + encode("/extra/title"));
        assertThat(under.size()).isEqualTo(5);
        assertThat(value(under.get(0).get("after"))).isEqualTo("\"t4\"");
        final JsonNode extra = this.history(this.owner, document, "?path=/extra&limit=3");
        assertThat(paths(extra)).hasSize(3).allMatch(path -> path.startsWith("/extra/"));
        assertThat(paths(extra).subList(0, 2)).containsExactlyInAnyOrder("/extra/title", "/extra/title-other");
        assertThat(Instant.parse(extra.get(1).get("at").stringValue()))
                .isEqualTo(Instant.parse(extra.get(0).get("at").stringValue()))
                .isAfter(Instant.parse(extra.get(2).get("at").stringValue()));
        final String last = extra.get(2).get("id").stringValue();
        final JsonNode next = this.history(this.owner, document, "?path=/extra&limit=10&before=" + last);
        assertThat(next.size()).isEqualTo(7);
        assertThat(paths(next)).allMatch(path -> path.startsWith("/extra/"));
        assertThat(ids(next)).doesNotContainAnyElementsOf(ids(extra));
        assertThat(this.history(this.owner, document, "?limit=1000").size()).isEqualTo(20);

        assertThat(this.owner.send("GET", document + "/history?limit=0", null).status()).isEqualTo(422);
        assertThat(this.owner.send("GET", document + "/history?limit=1001", null).status()).isEqualTo(422);
        assertThat(this.owner.send("GET", document + "/history?before=" + UUID.randomUUID(), null).status())
                .isEqualTo(422);
        final HttpTestClient.Answer malformed = this.owner.send("GET", document + "/history?path=extra", null);
        assertThat(malformed.status()).isEqualTo(422);
        assertThat(malformed.detail()).isEqualTo("A path starts with '/'; \"extra\" does not");
    }

    @Test
    @DisplayName("narrows the changes to one person and a time range before the limit, and pages through them")
    void filtersByPersonAndTime() {
        final String document = this.document("Table");
        final HttpTestClient editor = this.member("editor", "EDITOR");
        final Instant first = this.clock.advance(Duration.ofMinutes(11));
        this.save(this.owner, document, content -> extra(content).put("a", "1"), null);
        final Instant second = this.clock.advance(Duration.ofMinutes(11));
        this.save(editor, document, content -> extra(content).put("b", "2"), null);
        final Instant third = this.clock.advance(Duration.ofMinutes(11));
        this.save(this.owner, document, content -> {
            extra(content).put("c", "3");
            content.put("top", "4");
        }, null);
        final String owner = this.prefix + "owner";

        assertThat(paths(this.history(this.owner, document, "?by=" + owner)))
                .containsExactlyInAnyOrder("/extra/a", "/extra/c", "/top");
        assertThat(paths(this.history(this.owner, document, "?by=" + owner + "&path=/extra")))
                .containsExactly("/extra/c", "/extra/a");
        assertThat(paths(this.history(this.owner, document, "?by=" + this.prefix + "editor")))
                .containsExactly("/extra/b");
        assertThat(paths(this.history(this.owner, document, "?since=" + first)))
                .containsExactlyInAnyOrder("/extra/b", "/extra/c", "/top");
        assertThat(paths(this.history(this.owner, document, "?until=" + second)))
                .containsExactly("/extra/b", "/extra/a");
        assertThat(paths(this.history(this.owner, document, "?since=" + first + "&until=" + second)))
                .containsExactly("/extra/b");
        assertThat(paths(this.history(this.owner, document, "?since=" + second + "&until=" + second))).isEmpty();
        assertThat(paths(this.history(this.owner, document, "?by=" + owner + "&since=" + third))).isEmpty();

        final JsonNode page = this.history(this.owner, document, "?by=" + owner + "&path=/extra&limit=1");
        assertThat(paths(page)).containsExactly("/extra/c");
        final JsonNode next = this.history(this.owner, document, "?by=" + owner + "&path=/extra&limit=1&before="
                + page.get(0).get("id").stringValue());
        assertThat(paths(next)).containsExactly("/extra/a");
        final JsonNode recent = this.history(this.owner, document, "?since=" + first + "&limit=2");
        assertThat(recent.size()).isEqualTo(2);
        assertThat(paths(this.history(this.owner, document, "?since=" + first + "&limit=2&before="
                + recent.get(1).get("id").stringValue()))).containsExactly("/extra/b");

        assertThat(this.history(this.owner, document, "?by=" + this.prefix + "nobody").size()).isZero();
        final HttpTestClient.Answer reversed = this.owner.send("GET", document + "/history?since=" + second
                + "&until=" + first, null);
        assertThat(reversed.status()).isEqualTo(422);
        assertThat(reversed.detail()).isEqualTo("'since' (" + second + ") is later than 'until' (" + first
                + "); no change can lie between them");
    }

    @Test
    @DisplayName("tells who changed each property under a path last")
    void returnsTheLatestChangePerPath() {
        final String document = this.document("Table");
        final HttpTestClient editor = this.member("editor", "EDITOR");
        this.clock.advance(Duration.ofSeconds(1));
        this.save(this.owner, document, content -> {
            extra(content).put("a", 1);
            extra(content).put("b", 1);
            content.put("other", 1);
        }, null);
        final Instant later = this.clock.advance(Duration.ofMinutes(1));
        this.save(editor, document, content -> extra(content).put("b", 2), null);

        final HttpTestClient.Answer latest = this.owner.send("GET", document + "/history/latest?prefix=/extra", null);

        assertThat(latest.status()).as(latest.body()).isEqualTo(200);
        assertThat(latest.tree().propertyNames()).containsExactly("/extra/a", "/extra/b");
        assertThat(latest.tree().get("/extra/a").get("user").get("username").stringValue())
                .isEqualTo(this.prefix + "owner");
        assertThat(latest.tree().get("/extra/b").get("user").get("username").stringValue())
                .isEqualTo(this.prefix + "editor");
        assertThat(Instant.parse(latest.tree().get("/extra/b").get("at").stringValue())).isEqualTo(later);
        assertThat(this.owner.send("GET", document + "/history/latest", null).tree().size()).isEqualTo(3);
    }

    @Test
    @DisplayName("viewers read the history; non-members and other projects' documents get 404")
    void checksAccess() {
        final String document = this.document("Table");
        this.save(this.owner, document, content -> extra(content).put("title", "x"), null);
        final HttpTestClient viewer = this.member("viewer", "VIEWER");
        final HttpTestClient stranger = this.admin.createUser(this.port, this.prefix + "stranger");
        final String otherProject = stranger.send("POST", "/api/v1/projects",
                HttpTestClient.json(Map.of("name", "Other " + this.prefix))).location();
        final String documentId = document.substring(document.lastIndexOf('/') + 1);

        assertThat(this.history(viewer, document, "").size()).isEqualTo(1);
        assertThat(viewer.send("GET", document + "/history/latest", null).status()).isEqualTo(200);
        assertThat(stranger.send("GET", document + "/history", null).status()).isEqualTo(404);
        assertThat(stranger.send("GET", document + "/history/latest", null).status()).isEqualTo(404);
        assertThat(stranger.send("GET", otherProject + "/documents/" + documentId + "/history", null).status())
                .isEqualTo(404);
        assertThat(this.owner.send("GET", this.project + "/documents/" + UUID.randomUUID() + "/history", null)
                .status()).isEqualTo(404);
        assertThat(new HttpTestClient(this.port).send("GET", document + "/history", null).status())
                .isEqualTo(401);
    }

    @Test
    @DisplayName("people who left keep their name without a color place; deleted accounts become null")
    void describesFormerMembers() {
        final String document = this.document("Table");
        final HttpTestClient leaver = this.member("leaver", "EDITOR");
        final HttpTestClient deleted = this.member("deleted", "EDITOR");
        this.save(leaver, document, content -> extra(content).put("a", 1), null);
        this.save(deleted, document, content -> extra(content).put("b", 1), null);
        assertThat(this.owner.send("DELETE", this.project + "/members/" + this.prefix + "leaver", null).status())
                .isEqualTo(204);
        this.jdbc.update("delete from app_user where username = ?", this.prefix + "deleted");

        final JsonNode revisions = this.history(this.owner, document, "");

        assertThat(find(revisions, "/extra/a").get("user").toString()).isEqualTo("{\"username\":\"" + this.prefix
                + "leaver\",\"displayName\":\"" + this.prefix + "leaver\",\"colorIndex\":null}");
        assertThat(find(revisions, "/extra/b").get("user").isNull()).isTrue();
    }

    @Test
    @DisplayName("a value above 16 KiB is kept as its length and cannot be restored")
    void keepsOnlyTheLengthOfLargeValues() {
        final String document = this.document("Table");
        final String large = "x".repeat(16 * 1024 - 1);
        this.save(this.owner, document, content -> {
            extra(content).put("fits", "y".repeat(16 * 1024 - 2));
            extra(content).put("large", large);
        }, null);

        final JsonNode revisions = this.history(this.owner, document, "");

        assertThat(find(revisions, "/extra/fits").get("after").get("state").stringValue()).isEqualTo("PRESENT");
        assertThat(find(revisions, "/extra/large").get("after").toString())
                .isEqualTo("{\"state\":\"TOO_LARGE\",\"value\":null,\"length\":16385}");
        assertThat(find(revisions, "/extra/large").get("restorable").booleanValue()).isFalse();
    }

    @Test
    @DisplayName("pruning removes rows past the retention and beyond 200 per path, and nothing on a second run")
    void prunes() {
        final String document = this.document("Table");
        final UUID documentId = UUID.fromString(document.substring(document.lastIndexOf('/') + 1));
        final UUID projectId = UUID.fromString(this.project.substring(this.project.lastIndexOf('/') + 1));
        final Instant now = this.clock.instant();
        for (int index = 0; index < 205; index++) {
            this.insertRow(projectId, documentId, "/extra/busy", now.minus(Duration.ofSeconds(205 - index)));
        }
        this.insertRow(projectId, documentId, "/extra/old", now.minus(Duration.ofDays(365)).minusNanos(1_000));
        this.insertRow(projectId, documentId, "/extra/kept", now.minus(Duration.ofDays(365)));

        final HistoryPruner.Pruned pruned = this.pruner.prune();

        assertThat(pruned.older()).isGreaterThanOrEqualTo(1);
        assertThat(pruned.beyond()).isGreaterThanOrEqualTo(5);
        assertThat(this.jdbc.queryForObject("select count(*) from content_change where document_id = ? and path = ?",
                Integer.class, documentId, "/extra/busy")).isEqualTo(200);
        assertThat(this.jdbc.queryForObject("select min(changed_at) from content_change where document_id = ? and "
                + "path = ?", OffsetDateTime.class, documentId, "/extra/busy").toInstant())
                .isEqualTo(now.minus(Duration.ofSeconds(200)));
        assertThat(this.jdbc.queryForList("select path from content_change where document_id = ? and path <> ?",
                String.class, documentId, "/extra/busy")).containsExactly("/extra/kept");
        assertThat(this.pruner.prune()).isEqualTo(new HistoryPruner.Pruned(0, 0, 0, 0));
    }

    @Test
    @DisplayName("deleting a document deletes its history")
    void deletesWithTheDocument() {
        final String document = this.document("Table");
        this.save(this.owner, document, content -> extra(content).put("title", "x"), null);
        assertThat(this.rowCount(document)).isEqualTo(1);

        assertThat(this.owner.send("DELETE", document + "?version=1", null).status()).isEqualTo(200);

        assertThat(this.rowCount(document)).isZero();
    }

    @Test
    @DisplayName("archives carry no history, and an imported archive's content is recorded as an import")
    void keepsHistoryOutOfArchives() {
        final String document = this.document("Table");
        this.save(this.owner, document, content -> extra(content).put("title", "old-title-only-in-history"), null);
        this.clock.advance(Duration.ofMinutes(11));
        this.save(this.owner, document, content -> extra(content).put("title", "current"), null);
        assertThat(this.rowCount(document)).isEqualTo(2);

        final HttpTestClient.Download export = this.owner.download("POST", this.project + "/export", null);
        assertThat(export.status()).isEqualTo(200);
        final Map<String, String> entries = unzip(export.body());
        assertThat(entries).isNotEmpty();
        entries.forEach((name, text) -> {
            assertThat(name).doesNotContain("history");
            assertThat(text).doesNotContain("old-title-only-in-history").doesNotContain("\"revision\"");
        });

        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import?name=Copy%20"
                + this.prefix, "application/zip", export.body());
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final JsonNode documents = this.owner.send("GET", imported.location() + "/documents", null).tree();
        final String copy = imported.location() + "/documents/" + documents.get(0).get("id").stringValue();
        final JsonNode revisions = this.history(this.owner, copy, "?path=/extra");
        assertThat(revisions.size()).isEqualTo(1);
        assertThat(revisions.get(0).get("kind").stringValue()).isEqualTo("IMPORT");
        assertThat(revisions.get(0).get("before").get("state").stringValue()).isEqualTo("ABSENT");
        assertThat(value(revisions.get(0).get("after"))).isEqualTo("\"current\"");
        assertThat(revisions.get(0).get("user").get("username").stringValue()).isEqualTo(this.prefix + "owner");
    }

    @Test
    @DisplayName("the OpenAPI document describes both endpoints and the change kind header")
    void describesTheApi() {
        final JsonNode api = this.admin.send("GET", "/v3/api-docs", null).tree();
        final JsonNode paths = api.get("paths");

        final JsonNode list = paths.get("/api/v1/projects/{projectId}/documents/{documentId}/history").get("get");
        assertThat(list.get("summary").stringValue()).isEqualTo("Lists the changes of a document's content");
        assertThat(list.get("responses").propertyNames()).contains("200", "404", "422");
        assertThat(list.get("parameters").toString()).contains("\"path\"", "\"before\"", "\"limit\"",
                "\"by\"", "\"since\"", "\"until\"");
        final JsonNode latest = paths.get("/api/v1/projects/{projectId}/documents/{documentId}/history/latest")
                .get("get");
        assertThat(latest.get("summary").stringValue()).isEqualTo("Returns the latest change per property");
        assertThat(paths.get("/api/v1/projects/{projectId}/documents/{documentId}/content").get("put")
                .get("parameters").toString()).contains("Parison-Change-Kind");
        assertThat(api.get("components").get("schemas").propertyNames()).contains("HistoryRevision", "HistoryValue",
                "HistoryValueState", "HistoryPerson", "HistoryLastChange");
    }

    /**
     * Saves one numbered property after another, re-reading and retrying when the other writer came first, as the
     * shell's document store does.
     *
     * @param client   the writer
     * @param document the path of the document
     * @param name     the object the writer adds its properties to
     * @param start    released when both writers may start
     */
    private void saveMany(@NotNull final HttpTestClient client,
                          @NotNull final String document,
                          @NotNull final String name,
                          @NotNull final CountDownLatch start) {
        try {
            assertThat(start.await(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
        for (int index = 0; index < 8; index++) {
            final int value = index;
            this.save(client, document, content -> {
                final ObjectNode own = content.has(name) ? (ObjectNode) content.get(name) : content.putObject(name);
                own.put("n" + value, value);
            }, null);
        }
    }

    /**
     * Reads a document, changes its content and saves it, reading again when a concurrent save came first.
     *
     * @param client   the writer
     * @param document the path of the document
     * @param change   the change to the content
     * @param kind     the change kind header, or {@code null} for none
     */
    private void save(@NotNull final HttpTestClient client,
                      @NotNull final String document,
                      @NotNull final Consumer<ObjectNode> change,
                      @Nullable final String kind) {
        for (int attempt = 0; attempt < 50; attempt++) {
            final JsonNode read = this.read(client, document);
            final ObjectNode content = (ObjectNode) read.get("content");
            change.accept(content);
            final HttpTestClient.Answer saved = client.send("PUT", document + "/content", body(read, content),
                    kind == null ? Map.of() : Map.of("Parison-Change-Kind", kind));
            if (saved.status() == 200) {
                return;
            }
            assertThat(saved.status()).as(saved.body()).isEqualTo(409);
        }
        throw new AssertionError("50 saves of " + document + " in a row lost against concurrent saves");
    }

    /**
     * Reads a document.
     *
     * @param client   the reader
     * @param document the path of the document
     * @return the document with its content
     */
    @NotNull
    private JsonNode read(@NotNull final HttpTestClient client, @NotNull final String document) {
        final HttpTestClient.Answer read = client.send("GET", document + "?open=false", null);
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree();
    }

    /**
     * Returns the data version of a document.
     *
     * @param document the path of the document
     * @return the data version
     */
    private int dataVersion(@NotNull final String document) {
        return this.read(this.owner, document).get("summary").get("dataVersion").intValue();
    }

    /**
     * Writes the body of a save.
     *
     * @param read    the document as read
     * @param content the new content
     * @return the body
     */
    @NotNull
    private static String body(@NotNull final JsonNode read, @NotNull final JsonNode content) {
        return "{\"content\":" + content + ",\"dataVersion\":" + read.get("summary").get("dataVersion").intValue()
                + ",\"version\":" + read.get("summary").get("version").longValue() + "}";
    }

    /**
     * Reads the history of a document.
     *
     * @param client   the reader
     * @param document the path of the document
     * @param query    the query string, empty or starting with {@code ?}
     * @return the revisions
     */
    @NotNull
    private JsonNode history(@NotNull final HttpTestClient client,
                             @NotNull final String document,
                             @NotNull final String query) {
        final HttpTestClient.Answer answer = client.send("GET", document + "/history" + query, null);
        assertThat(answer.status()).as(answer.body()).isEqualTo(200);
        return answer.tree();
    }

    /**
     * Counts the history rows of a document.
     *
     * @param document the path of the document
     * @return the number of rows
     */
    private int rowCount(@NotNull final String document) {
        final Integer count = this.jdbc.queryForObject("select count(*) from content_change where document_id = ?",
                Integer.class, UUID.fromString(document.substring(document.lastIndexOf('/') + 1)));
        return count == null ? 0 : count;
    }

    /**
     * Places a row directly.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param path       the path
     * @param at         the time
     */
    private void insertRow(@NotNull final UUID projectId,
                           @NotNull final UUID documentId,
                           @NotNull final String path,
                           @NotNull final Instant at) {
        this.jdbc.update("insert into content_change (id, project_id, document_id, revision, data_version, path, "
                + "old_value, new_value, changed_at, kind) values (?, ?, ?, 1, 1, ?, null, '1', ?, 'edit')",
                UUID.randomUUID(), projectId, documentId, path, OffsetDateTime.ofInstant(at, ZoneOffset.UTC));
    }

    /**
     * Creates a translation document in the project under test.
     *
     * @param name the document name
     * @return the path of the document
     */
    @NotNull
    private String document(@NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", "core.translation", "type", "table", "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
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
     * Returns the entries of a translation table.
     *
     * @param content the table
     * @return its entries array
     */
    @NotNull
    private static ArrayNode entries(@NotNull final ObjectNode content) {
        return (ArrayNode) content.get("entries");
    }

    /**
     * Returns the table's own object for test properties, which the module keeps as an unknown field.
     *
     * @param content the table
     * @return the object, created if missing
     */
    @NotNull
    private static ObjectNode extra(@NotNull final ObjectNode content) {
        return content.has("extra") ? (ObjectNode) content.get("extra") : content.putObject("extra");
    }

    /**
     * Lists the paths of revisions.
     *
     * @param revisions the revisions
     * @return the paths in order
     */
    @NotNull
    private static List<String> paths(@NotNull final JsonNode revisions) {
        final List<String> paths = new ArrayList<>();
        for (final JsonNode revision : revisions) {
            paths.add(revision.get("path").stringValue());
        }
        return paths;
    }

    /**
     * Lists the ids of revisions.
     *
     * @param revisions the revisions
     * @return the ids in order
     */
    @NotNull
    private static List<String> ids(@NotNull final JsonNode revisions) {
        final List<String> ids = new ArrayList<>();
        for (final JsonNode revision : revisions) {
            ids.add(revision.get("id").stringValue());
        }
        return ids;
    }

    /**
     * Returns the first revision of a path.
     *
     * @param revisions the revisions
     * @param path      the path
     * @return the revision
     */
    @NotNull
    private static JsonNode find(@NotNull final JsonNode revisions, @NotNull final String path) {
        for (final JsonNode revision : revisions) {
            if (revision.get("path").stringValue().equals(path)) {
                return revision;
            }
        }
        throw new AssertionError("No revision of " + path + " in " + revisions);
    }

    /**
     * Describes one side of a revision.
     *
     * @param side the side
     * @return its JSON value, or {@code (absent)}
     */
    @NotNull
    private static String value(@NotNull final JsonNode side) {
        return side.get("state").stringValue().equals("ABSENT") ? "(absent)" : side.get("value").toString();
    }

    /**
     * Encodes a query parameter.
     *
     * @param text the text
     * @return the encoded text
     */
    @NotNull
    private static String encode(@NotNull final String text) {
        return URLEncoder.encode(text, StandardCharsets.UTF_8);
    }

    /**
     * Reads every entry of an archive as UTF-8 text.
     *
     * @param archive the archive
     * @return the entries by name, in archive order
     */
    @NotNull
    private static Map<String, String> unzip(@NotNull final byte[] archive) {
        final Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            ZipEntry entry = zip.getNextEntry();
            while (entry != null) {
                entries.put(entry.getName(), new String(zip.readAllBytes(), StandardCharsets.UTF_8));
                entry = zip.getNextEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return entries;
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
