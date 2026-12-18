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
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import tools.jackson.databind.JsonNode;

/**
 * Tests documents stored in parts end to end: the board of {@code test.contributor}, saved and read part by part,
 * concurrent saves, conflicts, the history and restores per part, the whole form, and an archive round trip.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class DocumentPartsApiTest {

    /**
     * The directory with the jars of Translation and the contributor fixture.
     */
    private static final Path MODULES = ContributorFixture.modulesDirectory();

    /**
     * Numbers the projects and people of the tests.
     */
    private static final AtomicInteger RUN = new AtomicInteger();

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The owner of the test project.
     */
    private HttpTestClient owner;

    /**
     * A second editor of the test project.
     */
    private HttpTestClient editor;

    /**
     * The path of the test project.
     */
    private String project;

    /**
     * Points the server at the directory with the module jars.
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
        this.owner = admin.createUser(this.port, "parts" + suffix);
        this.editor = admin.createUser(this.port, "mira" + suffix);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Parts " + suffix))).location();
        assertThat(this.owner.send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/members/mira" + suffix, HttpTestClient.json(Map.of(
                "role", "EDITOR"))).status()).isEqualTo(200);
    }

    @Test
    @DisplayName("a new board has its head and no parts, and reads whole in the whole form")
    void newBoard() {
        final String board = this.board("Harbor");

        final JsonNode index = this.owner.send("GET", board + "/parts", null).tree();
        final JsonNode whole = this.owner.send("GET", board, null).tree();

        assertThat(index.get("parts").size()).isZero();
        assertThat(index.get("headRevision").longValue()).isZero();
        assertThat(whole.get("content").toString()).isEqualTo("{\"head\":{\"title\":\"\"},\"parts\":{}}");
    }

    @Test
    @DisplayName("1,200 parts are saved over two calls and read back a few at a time")
    void largeBoard() {
        final String board = this.board("Large");
        final List<Map<String, Object>> first = new ArrayList<>();
        final List<Map<String, Object>> second = new ArrayList<>();
        for (int index = 0; index < 1200; index++) {
            (index < 1000 ? first : second).add(change("cells/" + index + ",0", List.of(index, index + 1), 0));
        }

        final HttpTestClient.Answer one = this.save(this.owner, board, first, null);
        final HttpTestClient.Answer two = this.save(this.owner, board, second, null);
        final JsonNode index = this.owner.send("GET", board + "/parts", null).tree();
        final JsonNode read = this.read(this.owner, board, List.of("cells/7,0", "cells/1199,0", "cells/5000,0"),
                true);

        assertThat(one.status()).as(one.body()).isEqualTo(200);
        assertThat(two.status()).as(two.body()).isEqualTo(200);
        assertThat(index.get("parts").size()).isEqualTo(1200);
        assertThat(index.get("parts").get(0).get("key").stringValue()).isEqualTo("cells/0,0");
        assertThat(index.get("parts").get(0).get("revision").longValue())
                .isEqualTo(one.tree().get("summary").get("version").longValue());
        assertThat(read.get("head").get("content").toString()).isEqualTo("{\"title\":\"\"}");
        assertThat(read.get("parts").size()).isEqualTo(2);
        assertThat(read.get("parts").get(0).get("key").stringValue()).isEqualTo("cells/1199,0");
        assertThat(read.get("parts").get(1).get("content").toString()).isEqualTo("{\"values\":[7,8]}");
        assertThat(read.get("absent").toString()).isEqualTo("[\"cells/5000,0\"]");
        assertThat(read.get("omitted").size()).isZero();
        assertThat(this.owner.send("GET", board, null).tree().get("content").get("parts").size()).isEqualTo(1200);
    }

    @Test
    @DisplayName("saves of different parts by two people both succeed, and a save of the same part conflicts")
    void concurrentSaves() {
        final String board = this.board("Shared");
        final JsonNode created = this.save(this.owner, board, List.of(change("cells/a", List.of(1), 0),
                change("cells/b", List.of(2), 0)), null).tree();
        final long base = created.get("parts").get(0).get("revision").longValue();

        final HttpTestClient.Answer mine = this.save(this.owner, board, List.of(change("cells/a", List.of(10),
                base)), null);
        final HttpTestClient.Answer theirs = this.save(this.editor, board, List.of(change("cells/b", List.of(20),
                base)), null);
        final HttpTestClient.Answer late = this.save(this.editor, board, List.of(change("cells/a", List.of(99),
                base), change("cells/b", List.of(21), theirs.tree().get("parts").get(0).get("revision")
                .longValue())), Map.of("content", Map.of("title", "Late"), "baseRevision", 0));

        assertThat(mine.status()).as(mine.body()).isEqualTo(200);
        assertThat(theirs.status()).as(theirs.body()).isEqualTo(200);
        assertThat(late.status()).isEqualTo(409);
        assertThat(late.tree().get("type").stringValue()).isEqualTo("urn:parison:problem:version-conflict");
        assertThat(late.tree().get("conflicts").toString()).isEqualTo("[\"cells/a\"]");
        final JsonNode read = this.read(this.owner, board, List.of("cells/a", "cells/b"), true);
        assertThat(read.get("parts").get(0).get("content").toString()).isEqualTo("{\"values\":[10]}");
        assertThat(read.get("parts").get(1).get("content").toString()).isEqualTo("{\"values\":[20]}");
        assertThat(read.get("head").get("content").toString()).isEqualTo("{\"title\":\"\"}");
        final HttpTestClient.Answer head = this.save(this.owner, board, List.of(), Map.of("content",
                Map.of("title", "Kept"), "baseRevision", 5));
        assertThat(head.status()).isEqualTo(409);
        assertThat(head.tree().get("conflicts").toString()).isEqualTo("[\"@head\"]");
    }

    @Test
    @DisplayName("a save that changes nothing stores nothing, and a removal deletes the part")
    void unchangedAndRemoved() {
        final String board = this.board("Quiet");
        final JsonNode saved = this.save(this.owner, board, List.of(change("cells/a", List.of(1), 0)), null).tree();
        final long revision = saved.get("parts").get(0).get("revision").longValue();

        final JsonNode same = this.save(this.owner, board, List.of(change("cells/a", List.of(1), revision)), null)
                .tree();
        final JsonNode removed = this.save(this.owner, board, List.of(change("cells/a", null, revision)), null)
                .tree();

        assertThat(same.get("summary").get("version").longValue())
                .isEqualTo(saved.get("summary").get("version").longValue());
        assertThat(same.get("parts").get(0).get("revision").longValue()).isEqualTo(revision);
        assertThat(removed.get("parts").get(0).get("content").isNull()).isTrue();
        assertThat(removed.get("parts").get(0).get("revision").longValue()).isZero();
        assertThat(this.owner.send("GET", board + "/parts", null).tree().get("parts").size()).isZero();
    }

    @Test
    @DisplayName("bad keys, unknown kinds, invalid content, duplicates and outdated data versions are refused")
    void refusals() {
        final String board = this.board("Strict");

        assertThat(this.save(this.owner, board, List.of(change("cells//a", List.of(1), 0)), null).status())
                .isEqualTo(422);
        assertThat(this.save(this.owner, board, List.of(change("rows/a", List.of(1), 0)), null).status())
                .isEqualTo(422);
        assertThat(this.owner.send("PATCH", board + "/parts", "{\"dataVersion\":2,\"parts\":[{\"key\":\"cells/a\","
                + "\"content\":{\"values\":\"x\"},\"baseRevision\":0}]}").status()).isEqualTo(422);
        assertThat(this.save(this.owner, board, List.of(change("cells/a", List.of(1), 0), change("cells/a",
                List.of(2), 0)), null).status()).isEqualTo(422);
        assertThat(this.owner.send("PATCH", board + "/parts", "{\"dataVersion\":3,\"parts\":[]}").tree()
                .get("type").stringValue()).isEqualTo("urn:parison:problem:data-version");
        assertThat(this.owner.send("PATCH", board + "/parts", "{\"dataVersion\":2,\"parts\":[{\"key\":\"cells/a\","
                + "\"baseRevision\":0}]}").status()).isEqualTo(422);
        assertThat(this.owner.send("POST", board + "/parts/read", "{\"head\":true}").status()).isEqualTo(422);
        final HttpTestClient stranger = new HttpTestClient(this.port).loginAsAdministrator().createUser(this.port,
                "stranger" + RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 4));
        assertThat(stranger.send("GET", board + "/parts", null).status()).isEqualTo(404);
        final String roster = this.owner.send("POST", this.project + "/documents", HttpTestClient.json(Map.of(
                "module", ContributorFixture.ID, "type", "roster", "name", "Crew"))).location();
        assertThat(this.owner.send("GET", roster + "/parts", null).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("the history records each part: a new part as one row, an edit by leaf, and restores per part and "
            + "whole")
    void historyAndRestore() {
        final String board = this.board("Painted");
        final JsonNode first = this.save(this.owner, board, List.of(change("cells/a", List.of(1, 2), 0)),
                Map.of("content", Map.of("title", "One"), "baseRevision", 0)).tree();
        final Instant firstAt = Instant.parse(first.get("summary").get("updatedAt").stringValue());
        final long revision = first.get("parts").get(0).get("revision").longValue();
        final JsonNode second = this.save(this.editor, board, List.of(change("cells/a", List.of(1, 3), revision),
                change("cells/b", List.of(5), 0)), Map.of("content", Map.of("title", "Two"), "baseRevision",
                first.get("headRevision").longValue())).tree();

        final JsonNode partHistory = this.owner.send("GET", board + "/history?path=/parts/cells~1a", null).tree();
        assertThat(partHistory.size()).isEqualTo(2);
        assertThat(partHistory.get(0).get("path").stringValue()).isEqualTo("/parts/cells~1a/values");
        assertThat(partHistory.get(1).get("path").stringValue()).isEqualTo("/parts/cells~1a");
        assertThat(partHistory.get(1).get("after").get("value").toString()).isEqualTo("{\"values\":[1,2]}");
        assertThat(second.get("headRevision").longValue()).isEqualTo(second.get("summary").get("version")
                .longValue());

        final HttpTestClient.Answer onePart = this.owner.send("POST", board + "/parts/restore",
                HttpTestClient.json(Map.of("at", firstAt.toString(), "key", "cells/a")));
        assertThat(onePart.status()).as(onePart.body()).isEqualTo(200);
        assertThat(onePart.tree().get("parts").get(0).get("content").toString()).isEqualTo("{\"values\":[1,2]}");
        assertThat(this.read(this.owner, board, List.of("cells/b"), true).get("head").get("content").toString())
                .isEqualTo("{\"title\":\"Two\"}");
        final HttpTestClient.Answer whole = this.owner.send("POST", board + "/parts/restore",
                HttpTestClient.json(Map.of("at", firstAt.toString())));
        assertThat(whole.status()).as(whole.body()).isEqualTo(200);
        assertThat(this.owner.send("GET", board, null).tree().get("content").toString()).isEqualTo(
                "{\"head\":{\"title\":\"One\"},\"parts\":{\"cells/a\":{\"values\":[1,2]}}}");
        final JsonNode restoreRows = this.owner.send("GET", board + "/history?path=/parts/cells~1b", null).tree();
        assertThat(restoreRows.get(0).get("kind").stringValue()).isEqualTo("RESTORE");
        assertThat(this.owner.send("POST", board + "/parts/restore", HttpTestClient.json(Map.of("at",
                Instant.now().plus(Duration.ofDays(1)).toString()))).status()).isEqualTo(422);
        assertThat(this.owner.send("POST", board + "/parts/restore", HttpTestClient.json(Map.of("at",
                Instant.now().minus(Duration.ofDays(400)).toString()))).status()).isEqualTo(422);
    }

    @Test
    @DisplayName("replacing the whole content on purpose writes only the parts that changed and removes those it lacks")
    void wholeReplace() {
        final String board = this.board("Whole");
        final JsonNode saved = this.save(this.owner, board, List.of(change("cells/a", List.of(1), 0),
                change("cells/b", List.of(2), 0)), null).tree();
        final long revision = saved.get("parts").get(0).get("revision").longValue();
        final long version = saved.get("summary").get("version").longValue();

        final HttpTestClient.Answer replaced = this.owner.send("PUT", board + "/content?parts=replace",
                "{\"content\":{\"head\":"
                + "{\"title\":\"W\"},\"parts\":{\"cells/a\":{\"values\":[1]},\"cells/c\":{\"values\":[3]}}},"
                + "\"version\":" + version + ",\"dataVersion\":2}", Map.of("If-Match", "W/\"v" + version + "\""));

        assertThat(replaced.status()).as(replaced.body()).isEqualTo(200);
        final JsonNode index = this.owner.send("GET", board + "/parts", null).tree();
        assertThat(index.get("parts").size()).isEqualTo(2);
        assertThat(index.get("parts").get(0).get("key").stringValue()).isEqualTo("cells/a");
        assertThat(index.get("parts").get(0).get("revision").longValue()).isEqualTo(revision);
        assertThat(index.get("parts").get(1).get("key").stringValue()).isEqualTo("cells/c");
        assertThat(index.get("parts").get(1).get("revision").longValue()).isEqualTo(version + 1);
        assertThat(index.get("headRevision").longValue()).isEqualTo(version + 1);
    }

    @Test
    @DisplayName("an exported archive imports with every part and the same whole content")
    void archiveRoundTrip() {
        final String board = this.board("Archived");
        final List<Map<String, Object>> changes = new ArrayList<>();
        for (int index = 0; index < 50; index++) {
            changes.add(change("cells/" + index + ",-1", List.of(index), 0));
        }
        this.save(this.owner, board, changes, Map.of("content", Map.of("title", "Kept"), "baseRevision", 0));
        final String before = this.owner.send("GET", board, null).tree().get("content").toString();

        final byte[] archive = this.owner.download("POST", this.project + "/export", null).body();
        final HttpTestClient.Answer imported = this.owner.upload("/api/v1/projects/import?name=Copy"
                + RUN.incrementAndGet(), "application/zip", archive);

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        final JsonNode documents = this.owner.send("GET", imported.location() + "/documents", null).tree();
        String copy = null;
        for (final JsonNode document : documents) {
            if (document.get("type").stringValue().equals("board")) {
                copy = imported.location() + "/documents/" + document.get("id").stringValue();
            }
        }
        assertThat(copy).isNotNull();
        assertThat(this.owner.send("GET", copy, null).tree().get("content").toString()).isEqualTo(before);
        assertThat(this.owner.send("GET", copy + "/parts", null).tree().get("parts").size()).isEqualTo(50);
        assertThat(this.owner.send("GET", copy + "/history?path=/parts/cells~10,-1", null).tree().get(0).get("kind")
                .stringValue()).isEqualTo("IMPORT");
    }

    @Test
    @DisplayName("a one-part save on a board the size of a large tile map stays fast")
    void measuresOnePartSave() {
        final String board = this.board("Master");
        final List<Map<String, Object>> batch = new ArrayList<>();
        final List<Integer> values = new ArrayList<>();
        for (int value = 0; value < 520; value++) {
            values.add(10_000 + value);
        }
        long revision = 0;
        for (int index = 0; index < 2295; index++) {
            batch.add(change("cells/" + index % 64 + "," + index / 64, values, 0));
            if (batch.size() == 1000 || index == 2294) {
                final HttpTestClient.Answer saved = this.save(this.owner, board, batch, null);
                assertThat(saved.status()).as(saved.body()).isEqualTo(200);
                revision = saved.tree().get("summary").get("version").longValue();
                batch.clear();
            }
        }
        final JsonNode index = this.owner.send("GET", board + "/parts", null).tree();
        long total = 0;
        for (final JsonNode part : index.get("parts")) {
            total += part.get("size").longValue();
        }
        final List<Long> timings = new ArrayList<>();
        long base = index.get("parts").get(0).get("revision").longValue();
        for (int round = 0; round < 21; round++) {
            final List<Integer> changed = new ArrayList<>(values);
            changed.set(round, round);
            final long start = System.nanoTime();
            final HttpTestClient.Answer saved = this.save(this.owner, board, List.of(change("cells/0,0", changed,
                    base)), null);
            timings.add((System.nanoTime() - start) / 1_000_000);
            assertThat(saved.status()).as(saved.body()).isEqualTo(200);
            base = saved.tree().get("parts").get(0).get("revision").longValue();
        }
        timings.sort(null);
        System.out.println("[parts] " + index.get("parts").size() + " parts, " + total + " bytes stored; one-part "
                + "save over HTTP: median " + timings.get(timings.size() / 2) + " ms, max " + timings.getLast()
                + " ms, first save revision " + revision);
        assertThat(total).isGreaterThan(5_000_000L);
        assertThat(timings.get(timings.size() / 2)).isLessThan(Patience.of(Duration.ofSeconds(2)).toMillis());
    }

    /**
     * Creates a board in the test project.
     *
     * @param name the board's name
     * @return the board's path
     */
    @NotNull
    private String board(@NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(Map.of("module", ContributorFixture.ID, "type", "board", "name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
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
     * @param values       the cell values, or {@code null} to remove the part
     * @param baseRevision the revision the change is based on
     * @return the change
     */
    @NotNull
    private static Map<String, Object> change(@NotNull final String key,
                                              @Nullable final List<Integer> values,
                                              final long baseRevision) {
        final Map<String, Object> change = new LinkedHashMap<>();
        change.put("key", key);
        change.put("content", values == null ? null : Map.of("values", values));
        change.put("baseRevision", baseRevision);
        return change;
    }
}
