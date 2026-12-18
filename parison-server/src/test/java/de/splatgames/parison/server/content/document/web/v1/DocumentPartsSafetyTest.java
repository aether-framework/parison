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

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.config.SteppingClock;
import de.splatgames.parison.server.content.document.persistence.PartRow;
import de.splatgames.parison.server.content.document.persistence.PartStore;
import de.splatgames.parison.server.content.history.service.HistoryPruner;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collections;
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
import java.util.function.IntFunction;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;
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
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tests the safety of documents stored in parts: restores at any time, reads that never write, migration of older
 * parts, size bounds on every path, concurrent saves, paging, and folder access on every parts endpoint.
 *
 * <p>The server here allows whole reads of at most 3 MB of parts, so the bound can be reached cheaply.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
@Import(DocumentPartsSafetyTest.Clocks.class)
final class DocumentPartsSafetyTest {

    /**
     * The directory with the jars of Translation and the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Reads and writes JSON for the tests.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Numbers the people of the tests.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * Reads and writes the database directly.
     */
    @Autowired
    private JdbcTemplate jdbc;

    /**
     * Stores the parts.
     */
    @Autowired
    private PartStore parts;

    /**
     * Prunes the history.
     */
    @Autowired
    private HistoryPruner pruner;

    /**
     * The server's clock, stepped back by a test.
     */
    @Autowired
    private SteppingClock clock;

    /**
     * The owner of the test project.
     */
    private HttpTestClient owner;

    /**
     * A second editor of the test project.
     */
    private HttpTestClient editor;

    /**
     * The editor's login name.
     */
    private String editorName;

    /**
     * The path of the test project.
     */
    private String project;

    /**
     * Points the server at the module jars and lowers the bound of whole reads.
     *
     * @param registry the test properties
     */
    @DynamicPropertySource
    static void modules(@NotNull final DynamicPropertyRegistry registry) {
        registry.add("parison.modules.directory", MODULES::toString);
        registry.add("parison.documents.parts.max-whole-size", () -> "3MB");
    }

    @BeforeEach
    void setUp() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        final String suffix = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.owner = admin.createUser(this.port, "safe" + suffix);
        this.editorName = "ed" + suffix;
        this.editor = admin.createUser(this.port, this.editorName);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Safety " + suffix))).location();
        assertThat(this.owner.send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/members/" + this.editorName, HttpTestClient.json(Map.of(
                "role", "EDITOR"))).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a restore inside one person's run of edits gives the exact state at that time")
    void restoreInsideARun() {
        final String board = this.board("Run", null);
        final JsonNode first = this.save(this.owner, board, List.of(change("cells/a", List.of(1), 0)), null).tree();
        final Instant firstAt = Instant.parse(first.get("summary").get("updatedAt").stringValue());
        this.save(this.owner, board, List.of(change("cells/a", List.of(2), revisionOf(first, 0))), null);

        final HttpTestClient.Answer restored = this.owner.send("POST", board + "/parts/restore",
                HttpTestClient.json(Map.of("at", firstAt.toString())));

        assertThat(restored.status()).as(restored.body()).isEqualTo(200);
        assertThat(this.whole(board)).isEqualTo("{\"head\":{\"title\":\"\"},\"parts\":{\"cells/a\":"
                + "{\"values\":[1]}}}");
    }

    @Test
    @DisplayName("a time a little ahead of the server's clock restores the state at it; one further ahead is refused")
    void restoreAllowsClocksThatDisagreeALittle() {
        final String board = this.board("Skewed", null);
        final JsonNode first = this.save(this.owner, board, List.of(change("cells/a", List.of(1), 0)), null).tree();
        final Instant firstAt = Instant.parse(first.get("summary").get("updatedAt").stringValue());
        final JsonNode second = this.save(this.owner, board, List.of(change("cells/a", List.of(2),
                revisionOf(first, 0))), null).tree();
        final Instant secondAt = Instant.parse(second.get("summary").get("updatedAt").stringValue());

        // A device whose clock runs half a minute ahead names its now: the newest state, written once more.
        final HttpTestClient.Answer ahead = this.owner.send("POST", board + "/parts/restore", HttpTestClient.json(
                Map.of("at", Instant.now().plusSeconds(30).toString())));
        assertThat(ahead.status()).as(ahead.body()).isEqualTo(200);
        assertThat(this.whole(board)).isEqualTo("{\"head\":{\"title\":\"\"},\"parts\":{\"cells/a\":"
                + "{\"values\":[2]}}}");
        final HttpTestClient.Answer future = this.owner.send("POST", board + "/parts/restore", HttpTestClient.json(
                Map.of("at", Instant.now().plus(Duration.ofMinutes(2)).toString())));
        assertThat(future.status()).as(future.body()).isEqualTo(422);
        assertThat(future.body()).contains("is in the future");

        try {
            // The server gave both times out, then its clock stepped back, as it does when time synchronization
            // corrects it between two starts of the server.
            this.clock.set(Duration.ofSeconds(-30));
            final HttpTestClient.Answer latest = this.owner.send("POST", board + "/parts/restore",
                    HttpTestClient.json(Map.of("at", secondAt.toString())));
            assertThat(latest.status()).as(latest.body()).isEqualTo(200);
            assertThat(this.whole(board)).isEqualTo("{\"head\":{\"title\":\"\"},\"parts\":{\"cells/a\":"
                    + "{\"values\":[2]}}}");
            final HttpTestClient.Answer earlier = this.owner.send("POST", board + "/parts/restore",
                    HttpTestClient.json(Map.of("at", firstAt.toString())));
            assertThat(earlier.status()).as(earlier.body()).isEqualTo(200);
            assertThat(this.whole(board)).isEqualTo("{\"head\":{\"title\":\"\"},\"parts\":{\"cells/a\":"
                    + "{\"values\":[1]}}}");
        } finally {
            this.clock.set(Duration.ZERO);
        }
    }

    @Test
    @DisplayName("a restore to the creation gives the document as it was created, head and parts alike")
    void restoreToCreation() {
        final String board = this.board("Fresh", null);
        final Instant createdAt = Instant.parse(this.owner.send("GET", board, null).tree().get("summary")
                .get("updatedAt").stringValue());
        this.save(this.owner, board, List.of(change("cells/a", List.of(1), 0)), Map.of("content",
                Map.of("title", "Later"), "baseRevision", 0));

        assertThat(this.owner.send("POST", board + "/parts/restore", HttpTestClient.json(Map.of("at",
                createdAt.toString()))).status()).isEqualTo(200);
        assertThat(this.whole(board)).isEqualTo("{\"head\":{\"title\":\"\"},\"parts\":{}}");
    }

    @Test
    @DisplayName("the head alone restores under the key @head")
    void restoreHeadAlone() {
        final String board = this.board("Head", null);
        final JsonNode first = this.save(this.owner, board, List.of(change("cells/a", List.of(1), 0)),
                Map.of("content", Map.of("title", "One"), "baseRevision", 0)).tree();
        final Instant firstAt = Instant.parse(first.get("summary").get("updatedAt").stringValue());
        this.save(this.owner, board, List.of(change("cells/a", List.of(2), revisionOf(first, 0))), Map.of(
                "content", Map.of("title", "Two"), "baseRevision", first.get("headRevision").longValue()));

        final HttpTestClient.Answer restored = this.owner.send("POST", board + "/parts/restore",
                HttpTestClient.json(Map.of("at", firstAt.toString(), "key", "@head")));

        assertThat(restored.status()).as(restored.body()).isEqualTo(200);
        assertThat(this.whole(board)).isEqualTo("{\"head\":{\"title\":\"One\"},\"parts\":{\"cells/a\":"
                + "{\"values\":[2]}}}");
    }

    @Test
    @DisplayName("parts and a head of an older data version are migrated on read without writing, and on save")
    void migratesOnReadWithoutWriting() {
        final String board = this.board("Old", null);
        final UUID id = idOf(board);
        this.jdbc.update("update document set data_version = 1, content = ? where id = ?", "{\"name\":\"Old\"}",
                id);
        this.parts.write(id, List.of(PartRow.of("cells/a", 1, "{\"value\":4}", 3)), List.of());
        final long version = this.version(id);

        final JsonNode read = this.read(this.editor, board, List.of("cells/a"), true);

        assertThat(read.get("head").get("content").toString()).isEqualTo("{\"title\":\"Old\"}");
        assertThat(read.get("parts").get(0).get("content").toString()).isEqualTo("{\"values\":[4]}");
        assertThat(read.get("parts").get(0).get("revision").longValue()).isEqualTo(3);
        assertThat(this.whole(board)).isEqualTo("{\"head\":{\"title\":\"Old\"},\"parts\":{\"cells/a\":"
                + "{\"values\":[4]}}}");
        assertThat(this.version(id)).as("a read writes nothing").isEqualTo(version);
        assertThat(this.jdbc.queryForObject("select data_version from document_part where document_id = ?",
                Integer.class, id)).isEqualTo(1);
        assertThat(this.jdbc.queryForObject("select data_version from document where id = ?", Integer.class, id))
                .isEqualTo(1);

        final HttpTestClient.Answer saved = this.save(this.owner, board, List.of(change("cells/b", List.of(5), 0)),
                null);

        assertThat(saved.status()).as(saved.body()).isEqualTo(200);
        assertThat(this.jdbc.queryForObject("select data_version from document where id = ?", Integer.class, id))
                .isEqualTo(2);
        assertThat(this.whole(board)).isEqualTo("{\"head\":{\"title\":\"Old\"},\"parts\":{\"cells/a\":"
                + "{\"values\":[4]},\"cells/b\":{\"values\":[5]}}}");
    }

    @Test
    @DisplayName("a migration is stored only over the row it was read from, never over a newer save")
    void migrationStoreIsGuarded() {
        final String board = this.board("Guard", null);
        final UUID id = idOf(board);
        this.parts.write(id, List.of(PartRow.of("cells/a", 2, "{\"values\":[7]}", 9)), List.of());

        final int stale = this.parts.storeMigrated(id, List.of(new PartStore.Migrated(PartRow.of("cells/a", 2,
                "{\"values\":[1]}", 5), 1)));
        final int current = this.parts.storeMigrated(id, List.of(new PartStore.Migrated(PartRow.of("cells/a", 2,
                "{\"values\":[8]}", 9), 2)));

        assertThat(stale).isZero();
        assertThat(current).isEqualTo(1);
        assertThat(this.jdbc.queryForObject("select content from document_part where document_id = ?", String.class,
                id)).isEqualTo("{\"values\":[8]}");
    }

    @Test
    @DisplayName("a part over 1 MiB is refused by a whole replace and by an import, as by a save")
    void partSizeOnEveryPath() {
        final String board = this.board("Big", null);
        final String big = "{\"values\":[" + String.join(",", Collections.nCopies(220_000, "1234")) + "]}";
        final long version = this.version(idOf(board));

        final HttpTestClient.Answer replaced = this.owner.send("PUT", board + "/content", "{\"content\":{\"head\":"
                + "{\"title\":\"\"},\"parts\":{\"cells/a\":" + big + "}},\"version\":" + version
                + ",\"dataVersion\":2}");

        assertThat(replaced.status()).as(replaced.body()).isEqualTo(413);
        final Map<String, byte[]> entries = unzip(this.owner.download("POST", this.project + "/export", null)
                .body());
        for (final Map.Entry<String, byte[]> entry : entries.entrySet()) {
            if (entry.getKey().startsWith(".parison/documents/")) {
                final ObjectNode content = (ObjectNode) MAPPER.readTree(new String(entry.getValue(),
                        StandardCharsets.UTF_8));
                ((ObjectNode) content.get("parts")).set("cells/a", MAPPER.readTree(big));
                entry.setValue(MAPPER.writeValueAsBytes(content));
            }
        }
        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import?name=Huge"
                + RUN.incrementAndGet(), "application/zip", zip(entries));
        assertThat(imported.status()).as(imported.body()).isIn(413, 422);
        assertThat(imported.body()).contains("a part has at most");
    }

    @Test
    @DisplayName("a whole read, an export and a whole restore beyond the server's bound are refused clearly")
    void wholeBound() {
        final String board = this.board("Wide", null);
        final List<Integer> values = new ArrayList<>(Collections.nCopies(180_000, 1234));
        for (int part = 0; part < 4; part++) {
            assertThat(this.save(this.owner, board, List.of(change("cells/" + part, values, 0)), null).status())
                    .isEqualTo(200);
        }

        final HttpTestClient.Answer whole = this.owner.send("GET", board, null);
        final HttpTestClient.Download export = this.owner.download("POST", this.project + "/export", null);
        final HttpTestClient.Answer restore = this.owner.send("POST", board + "/parts/restore",
                HttpTestClient.json(Map.of("at", Instant.now().toString())));

        assertThat(whole.status()).isEqualTo(413);
        assertThat(whole.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:too-large");
        assertThat(export.status()).isEqualTo(413);
        assertThat(restore.status()).isEqualTo(413);
        assertThat(this.read(this.owner, board, List.of("cells/3"), false).get("parts").size()).isEqualTo(1);
    }

    @Test
    @DisplayName("a document beyond the whole bound opens with its head alone, migrated, and a whole type ignores it")
    void headOnlyRead() {
        final String board = this.board("Large", null);
        final List<Integer> values = new ArrayList<>(Collections.nCopies(180_000, 1234));
        for (int part = 0; part < 4; part++) {
            assertThat(this.save(this.owner, board, List.of(change("cells/" + part, values, 0)), null).status())
                    .isEqualTo(200);
        }
        final UUID id = idOf(board);
        this.jdbc.update("update document set data_version = 1, content = ? where id = ?", "{\"name\":\"Large\"}",
                id);
        final long version = this.version(id);

        final HttpTestClient.Answer head = this.editor.send("GET", board + "?parts=head", null);
        final HttpTestClient.Answer wrong = this.editor.send("GET", board + "?parts=some", null);

        assertThat(head.status()).as(head.body()).isEqualTo(200);
        assertThat(head.tree().get("content").toString()).isEqualTo("{\"head\":{\"title\":\"Large\"},\"parts\":{}}");
        assertThat(head.tree().get("parts").stringValue()).isEqualTo("head");
        assertThat(head.tree().get("summary").get("dataVersion").intValue()).isEqualTo(2);
        assertThat(this.version(id)).as("a read writes nothing").isEqualTo(version);
        assertThat(wrong.status()).isEqualTo(422);
        assertThat(this.owner.send("GET", board, null).status()).isEqualTo(413);
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", ContributorFixture.ID);
        body.put("type", "roster");
        body.put("name", "Cast");
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final HttpTestClient.Answer whole = this.editor.send("GET", created.location() + "?parts=head", null);
        assertThat(whole.status()).as(whole.body()).isEqualTo(200);
        assertThat(whole.tree().get("content").toString()).isEqualTo("{\"members\":[]}");
        assertThat(whole.tree().has("parts")).as("a whole type answers without the field parts").isFalse();
        assertThat(this.tag(this.editor, created.location() + "?parts=head", null)).isEqualTo("W/\"v"
                + created.tree().get("summary").get("version").longValue() + "\"");
    }

    @Test
    @DisplayName("a head read has its own entity tag, so If-None-Match never matches across a head and a whole read")
    void headTag() {
        final String board = this.board("Tagged", null);
        assertThat(this.save(this.owner, board, List.of(change("cells/a", List.of(1), 0)), null).status())
                .isEqualTo(200);
        final long version = this.version(idOf(board));

        final String whole = this.tag(this.owner, board, null);
        final String head = this.tag(this.owner, board + "?parts=head", null);

        assertThat(whole).isEqualTo("W/\"v" + version + "\"");
        assertThat(head).isEqualTo("W/\"v" + version + "-head\"");
        assertThat(this.status(board + "?parts=head", whole)).isEqualTo(200);
        assertThat(this.status(board, head)).isEqualTo(200);
        assertThat(this.status(board + "?parts=head", head)).isEqualTo(304);
        assertThat(this.status(board, whole)).isEqualTo(304);
        this.jdbc.update("update document set data_version = 1, content = ? where id = ?", "{\"name\":\"Tagged\"}",
                idOf(board));
        assertThat(this.tag(this.owner, board + "?parts=head", null)).isEqualTo("W/\"v" + version
                + "-head-migrated\"");
        assertThat(this.status(board + "?parts=head", head)).isEqualTo(200);
    }

    @Test
    @DisplayName("a whole replace that lacks parts is refused unless it says parts=replace; adding parts is fine")
    void replaceKeepsParts() {
        final String board = this.board("Kept", null);
        final JsonNode saved = this.save(this.owner, board, List.of(change("cells/a", List.of(1), 0),
                change("cells/b", List.of(2), 0)), null).tree();
        final long version = saved.get("summary").get("version").longValue();
        final String headOnly = "{\"content\":{\"head\":{\"title\":\"Kept\"},\"parts\":{}},\"version\":" + version
                + ",\"dataVersion\":2}";

        final HttpTestClient.Answer refused = this.owner.send("PUT", board + "/content", headOnly);
        final HttpTestClient.Answer kept = this.owner.send("PUT", board + "/content?parts=keep", headOnly);
        final HttpTestClient.Answer wrong = this.owner.send("PUT", board + "/content?parts=drop", headOnly);

        assertThat(refused.status()).as(refused.body()).isEqualTo(409);
        assertThat(refused.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:parts-removed");
        assertThat(refused.tree().get("detail").stringValue()).contains("cells/a").doesNotContain("parts=replace");
        assertThat(kept.status()).isEqualTo(409);
        assertThat(wrong.status()).isEqualTo(422);
        assertThat(this.owner.send("GET", board + "/parts", null).tree().get("parts").size()).isEqualTo(2);

        final HttpTestClient.Answer added = this.owner.send("PUT", board + "/content", "{\"content\":{\"head\":"
                + "{\"title\":\"Kept\"},\"parts\":{\"cells/a\":{\"values\":[1]},\"cells/b\":{\"values\":[2]},"
                + "\"cells/c\":{\"values\":[3]}}},\"version\":" + version + ",\"dataVersion\":2}");
        assertThat(added.status()).as(added.body()).isEqualTo(200);
        final long next = added.tree().get("summary").get("version").longValue();
        final HttpTestClient.Answer replaced = this.owner.send("PUT", board + "/content?parts=replace",
                "{\"content\":{\"head\":{\"title\":\"Kept\"},\"parts\":{}},\"version\":" + next
                        + ",\"dataVersion\":2}", Map.of("If-Match", "W/\"v" + next + "\""));
        assertThat(replaced.status()).as(replaced.body()).isEqualTo(200);
        assertThat(this.owner.send("GET", board + "/parts", null).tree().get("parts").size()).isZero();
    }

    @Test
    @DisplayName("parts=replace needs If-Match with a whole read's tag of the current version; a head tag never counts")
    void replaceNeedsWholeTag() {
        final String board = this.board("Proof", null);
        final JsonNode saved = this.save(this.owner, board, List.of(change("cells/a", List.of(1), 0),
                change("cells/b", List.of(2), 0)), null).tree();
        final long version = saved.get("summary").get("version").longValue();
        final String headOnly = "{\"content\":{\"head\":{\"title\":\"Proof\"},\"parts\":{}},\"version\":"
                + version + ",\"dataVersion\":2}";
        final String path = board + "/content?parts=replace";
        final String headTag = this.tag(this.owner, board + "?parts=head", null);
        final String wholeTag = this.tag(this.owner, board, null);

        final HttpTestClient.Answer missing = this.owner.send("PUT", path, headOnly);
        final HttpTestClient.Answer head = this.owner.send("PUT", path, headOnly, Map.of("If-Match", headTag));
        final HttpTestClient.Answer any = this.owner.send("PUT", path, headOnly, Map.of("If-Match", "*"));
        final HttpTestClient.Answer stale = this.owner.send("PUT", path, headOnly, Map.of("If-Match",
                "W/\"v" + (version - 1) + "\""));

        assertThat(headTag).isEqualTo("W/\"v" + version + "-head\"");
        assertThat(missing.status()).as(missing.body()).isEqualTo(428);
        assertThat(missing.tree().get("detail").stringValue()).contains("If-Match");
        assertThat(head.status()).as(head.body()).isEqualTo(412);
        assertThat(any.status()).as(any.body()).isEqualTo(412);
        assertThat(stale.status()).as(stale.body()).isEqualTo(412);
        assertThat(this.owner.send("GET", board + "/parts", null).tree().get("parts").size()).isEqualTo(2);

        final HttpTestClient.Answer strong = this.owner.send("PUT", path, headOnly, Map.of("If-Match",
                headTag + ", \"v" + version + "\""));
        assertThat(wholeTag).isEqualTo("W/\"v" + version + "\"");
        assertThat(strong.status()).as(strong.body()).isEqualTo(200);
        assertThat(this.owner.send("GET", board + "/parts", null).tree().get("parts").size()).isZero();
    }

    @Test
    @DisplayName("the index is read in pages in key order")
    void indexPages() {
        final String board = this.board("Paged", null);
        this.save(this.owner, board, List.of(change("cells/B", List.of(1), 0), change("cells/a", List.of(2), 0),
                change("cells/a,1", List.of(3), 0)), null);

        final JsonNode first = this.owner.send("GET", board + "/parts?limit=2", null).tree();
        final JsonNode second = this.owner.send("GET", board + "/parts?limit=2&after=" + first.get("next")
                .stringValue(), null).tree();

        assertThat(keys(first)).containsExactly("cells/B", "cells/a");
        assertThat(keys(second)).containsExactly("cells/a,1");
        assertThat(second.get("next").isNull()).isTrue();
        assertThat(this.owner.send("GET", board + "/parts?limit=0", null).status()).isEqualTo(422);
        assertThat(this.owner.send("GET", board + "/parts?limit=4097", null).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("saves of different parts at the same time all succeed, and of one part exactly one succeeds")
    void concurrentSaves() throws Exception {
        final String board = this.board("Busy", null);
        final ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            final List<Future<Integer>> different = this.together(pool, 8, index -> this.save(index % 2 == 0
                    ? this.owner : this.editor, board, List.of(change("cells/" + index, List.of(index), 0)), null)
                    .status());
            for (final Future<Integer> status : different) {
                assertThat(status.get(Patience.seconds(60), TimeUnit.SECONDS)).isEqualTo(200);
            }
            final long base = this.owner.send("GET", board + "/parts?limit=1", null).tree().get("parts").get(0)
                    .get("revision").longValue();
            final List<Future<Integer>> same = this.together(pool, 6, index -> this.save(this.editor, board,
                    List.of(change("cells/0", List.of(100 + index), base)), null).status());
            final List<Integer> statuses = new ArrayList<>();
            for (final Future<Integer> status : same) {
                statuses.add(status.get(Patience.seconds(60), TimeUnit.SECONDS));
            }
            assertThat(statuses).filteredOn(status -> status == 200).hasSize(1);
            assertThat(statuses).filteredOn(status -> status == 409).hasSize(5);
            assertThat(this.owner.send("GET", board + "/parts", null).tree().get("parts").size()).isEqualTo(8);
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    @DisplayName("every parts endpoint answers 404 for a board in a folder the person may not see")
    void hiddenFolder() {
        final HttpTestClient.Answer folder = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", "Secret")));
        assertThat(folder.status()).as(folder.body()).isEqualTo(201);
        final String folderId = folder.tree().get("id").stringValue();
        final String board = this.board("Hidden", folderId);
        final String access = this.project + "/folders/" + folderId + "/access";
        final long version = this.owner.send("GET", access, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> restriction = new LinkedHashMap<>();
        restriction.put("view", Map.of("restricted", true, "people", List.of()));
        restriction.put("change", null);
        restriction.put("version", version);
        assertThat(this.owner.send("PUT", access, HttpTestClient.json(restriction)).status()).isEqualTo(200);

        assertThat(this.editor.send("GET", board + "/parts", null).status()).isEqualTo(404);
        assertThat(this.editor.send("POST", board + "/parts/read", HttpTestClient.json(Map.of("keys", List.of(),
                "head", true))).status()).isEqualTo(404);
        assertThat(this.save(this.editor, board, List.of(change("cells/a", List.of(1), 0)), null).status())
                .isEqualTo(404);
        assertThat(this.editor.send("POST", board + "/parts/restore", HttpTestClient.json(Map.of("at",
                Instant.now().toString()))).status()).isEqualTo(404);
        assertThat(this.owner.send("GET", board + "/parts", null).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("pruning keeps every state of the last day and the newest state per ten minutes before it")
    void prunesStates() {
        final String board = this.board("Pruned", null);
        final UUID id = idOf(board);
        final Instant old = Instant.now().minus(Duration.ofDays(3)).truncatedTo(ChronoUnit.HOURS);
        final Instant recent = Instant.now().minus(Duration.ofHours(1));
        this.state(id, "cells/x", old.plusSeconds(10), "{\"values\":[1]}");
        this.state(id, "cells/x", old.plusSeconds(20), "{\"values\":[2]}");
        this.state(id, "cells/x", old.plusSeconds(700), "{\"values\":[3]}");
        this.state(id, "cells/x", recent, "{\"values\":[4]}");
        this.state(id, "cells/x", recent.plusSeconds(1), "{\"values\":[5]}");

        final HistoryPruner.Pruned pruned = this.pruner.prune();

        assertThat(pruned.states()).isGreaterThanOrEqualTo(1);
        assertThat(this.jdbc.queryForList("select content from document_part_revision where document_id = ? and "
                + "part_key = 'cells/x' order by changed_at", String.class, id)).containsExactly(
                "{\"values\":[2]}", "{\"values\":[3]}", "{\"values\":[4]}", "{\"values\":[5]}");
    }

    /**
     * Starts tasks that wait for each other and then run at once.
     *
     * @param pool  the threads
     * @param count the number of tasks
     * @param task  the task by index
     * @return the futures of the statuses
     * @throws InterruptedException if the wait for the start is interrupted
     */
    @NotNull
    private List<Future<Integer>> together(@NotNull final ExecutorService pool,
                                           final int count,
                                           @NotNull final IntFunction<Integer> task)
            throws InterruptedException {
        final CountDownLatch ready = new CountDownLatch(count);
        final CountDownLatch start = new CountDownLatch(1);
        final List<Future<Integer>> futures = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            final int number = index;
            futures.add(pool.submit(() -> {
                ready.countDown();
                assertThat(start.await(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
                return task.apply(number);
            }));
        }
        assertThat(ready.await(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
        start.countDown();
        return futures;
    }

    /**
     * Inserts a stored state of a part.
     *
     * @param documentId the document
     * @param key        the part's key
     * @param at         the time of the state
     * @param content    the content
     */
    private void state(@NotNull final UUID documentId,
                       @NotNull final String key,
                       @NotNull final Instant at,
                       @NotNull final String content) {
        this.jdbc.update("insert into document_part_revision (id, document_id, part_key, revision, data_version, "
                + "content, user_id, changed_at, kind, time_window) values (?, ?, ?, 1, 2, ?, null, ?, 'edit', ?)",
                UUID.randomUUID(), documentId, key, content, OffsetDateTime.ofInstant(at, ZoneOffset.UTC),
                at.getEpochSecond() / 600);
    }

    /**
     * Creates a board in the test project.
     *
     * @param name   the board's name
     * @param folder the folder's id, or {@code null} for the top
     * @return the board's path
     */
    @NotNull
    private String board(@NotNull final String name, @Nullable final String folder) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", ContributorFixture.ID);
        body.put("type", "board");
        body.put("name", name);
        body.put("folder", folder);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Reads a document and returns its entity tag.
     *
     * @param client      the person who reads
     * @param path        the document's path with its query
     * @param ifNoneMatch the tag to send as If-None-Match, or {@code null} for none
     * @return the entity tag of a successful read
     */
    @NotNull
    private String tag(@NotNull final HttpTestClient client,
                       @NotNull final String path,
                       @Nullable final String ifNoneMatch) {
        final HttpResponse<String> response = client.exchange("GET", path, ifNoneMatch == null ? Map.of()
                : Map.of("If-None-Match", ifNoneMatch));
        assertThat(response.statusCode()).as(response.body()).isEqualTo(200);
        return response.headers().firstValue("ETag").orElseThrow();
    }

    /**
     * Reads a document as the owner with an If-None-Match header and returns the status.
     *
     * @param path        the document's path with its query
     * @param ifNoneMatch the tag to send
     * @return the status
     */
    private int status(@NotNull final String path, @NotNull final String ifNoneMatch) {
        return this.owner.exchange("GET", path, Map.of("If-None-Match", ifNoneMatch)).statusCode();
    }

    /**
     * Returns a board's whole content as text.
     *
     * @param board the board's path
     * @return the content
     */
    @NotNull
    private String whole(@NotNull final String board) {
        final HttpTestClient.Answer read = this.owner.send("GET", board, null);
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree().get("content").toString();
    }

    /**
     * Returns a document's version from the database.
     *
     * @param id the document
     * @return the version
     */
    private long version(@NotNull final UUID id) {
        final Long version = this.jdbc.queryForObject("select version from document where id = ?", Long.class, id);
        assertThat(version).isNotNull();
        return version;
    }

    /**
     * Saves parts of a board.
     *
     * @param client  the person who saves
     * @param board   the board's path
     * @param changes the part changes
     * @param head    the head change, or {@code null} to leave the head
     * @return the answer
     */
    @NotNull
    private HttpTestClient.Answer save(@NotNull final HttpTestClient client,
                                       @NotNull final String board,
                                       @NotNull final List<Map<String, Object>> changes,
                                       @Nullable final Map<String, Object> head) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("dataVersion", 2);
        if (head != null) {
            body.put("head", head);
        }
        body.put("parts", changes);
        return client.send("PATCH", board + "/parts", HttpTestClient.json(body));
    }

    /**
     * Reads parts of a board.
     *
     * @param client the person who reads
     * @param board  the board's path
     * @param keys   the keys
     * @param head   whether to read the head
     * @return the answer's body
     */
    @NotNull
    private JsonNode read(@NotNull final HttpTestClient client,
                          @NotNull final String board,
                          @NotNull final List<String> keys,
                          final boolean head) {
        final HttpTestClient.Answer read = client.send("POST", board + "/parts/read", HttpTestClient.json(Map.of(
                "keys", keys, "head", head)));
        assertThat(read.status()).as(read.body()).isEqualTo(200);
        return read.tree();
    }

    /**
     * Describes the change of one part.
     *
     * @param key          the key
     * @param values       the cell values
     * @param baseRevision the revision the change is based on
     * @return the change
     */
    @NotNull
    private static Map<String, Object> change(@NotNull final String key,
                                              @NotNull final List<Integer> values,
                                              final long baseRevision) {
        final Map<String, Object> change = new LinkedHashMap<>();
        change.put("key", key);
        change.put("content", Map.of("values", values));
        change.put("baseRevision", baseRevision);
        return change;
    }

    /**
     * Returns the revision of one part of a save's answer.
     *
     * @param saved the answer
     * @param index the part's place in the answer
     * @return the revision
     */
    private static long revisionOf(@NotNull final JsonNode saved, final int index) {
        return saved.get("parts").get(index).get("revision").longValue();
    }

    /**
     * Returns the id of a document from its path.
     *
     * @param path the path
     * @return the id
     */
    @NotNull
    private static UUID idOf(@NotNull final String path) {
        return UUID.fromString(path.substring(path.lastIndexOf('/') + 1));
    }

    /**
     * Returns the keys of an index page.
     *
     * @param page the page
     * @return the keys in order
     */
    @NotNull
    private static List<String> keys(@NotNull final JsonNode page) {
        final List<String> keys = new ArrayList<>();
        page.get("parts").forEach(part -> keys.add(part.get("key").stringValue()));
        return keys;
    }

    /**
     * Reads the entries of a ZIP archive.
     *
     * @param archive the archive
     * @return the entries by name, in archive order
     */
    @NotNull
    private static Map<String, byte[]> unzip(@NotNull final byte[] archive) {
        final Map<String, byte[]> entries = new LinkedHashMap<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                entries.put(entry.getName(), zip.readAllBytes());
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return entries;
    }

    /**
     * Writes entries into a ZIP archive.
     *
     * @param entries the entries by name
     * @return the archive
     */
    @NotNull
    private static byte[] zip(@NotNull final Map<String, byte[]> entries) {
        final ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (final Map.Entry<String, byte[]> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue());
                zip.closeEntry();
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return bytes.toByteArray();
    }

    /**
     * Runs the server on a clock a test steps back, without the guard that keeps one server's times in order: it
     * stands for a server started again after time synchronization stepped its clock back.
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
        SteppingClock steppingClock() {
            return new SteppingClock();
        }
    }
}
