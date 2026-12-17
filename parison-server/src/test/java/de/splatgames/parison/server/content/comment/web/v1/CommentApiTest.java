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

package de.splatgames.parison.server.content.comment.web.v1;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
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
 * Tests comments on documents end to end with the sheets of {@code test.contributor}, whose comments may point at a
 * note: who reads and writes them, threads, replies, states, edits and deletions, anchors and their migration, images
 * and "used in", the activity, a module turned off, the trash, and the import.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class CommentApiTest {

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
     * A commenter of the test project.
     */
    private HttpTestClient commenter;

    /**
     * A viewer of the test project.
     */
    private HttpTestClient viewer;

    /**
     * An editor of the test project.
     */
    private HttpTestClient editor;

    /**
     * Someone who is no member.
     */
    private HttpTestClient stranger;

    /**
     * The server's administrator, who creates the people of a test.
     */
    private HttpTestClient server;

    /**
     * A name part unique to the test.
     */
    private String suffix;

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
        this.server = admin;
        this.suffix = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.owner = admin.createUser(this.port, "own" + this.suffix);
        this.commenter = admin.createUser(this.port, "com" + this.suffix);
        this.viewer = admin.createUser(this.port, "vie" + this.suffix);
        this.editor = admin.createUser(this.port, "edi" + this.suffix);
        this.stranger = admin.createUser(this.port, "str" + this.suffix);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Comments " + this.suffix))).location();
        assertThat(this.owner.send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        this.member("com", "COMMENTER");
        this.member("vie", "VIEWER");
        this.member("edi", "EDITOR");
    }

    @Test
    @DisplayName("a commenter starts a thread with a note migrated to its current version, and a viewer reads it")
    void startsAndReads() {
        final String sheet = this.sheet("Harbor", null);

        final HttpTestClient.Answer created = this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(
                Map.of("body", "The quay is too short.", "anchor", note(1, Map.of("text", "quay")))));

        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final JsonNode thread = created.tree();
        assertThat(created.location()).isEqualTo(sheet + "/comments/" + thread.get("id").stringValue());
        assertThat(thread.get("anchor").get("$payload").stringValue()).isEqualTo(ContributorFixture.NOTE);
        assertThat(thread.get("anchor").get("version").intValue()).isEqualTo(2);
        assertThat(thread.get("anchor").get("data").get("note").stringValue()).isEqualTo("quay");
        assertThat(thread.get("resolved").booleanValue()).isFalse();
        final JsonNode first = thread.get("comments").get(0);
        assertThat(first.get("body").stringValue()).isEqualTo("The quay is too short.");
        assertThat(first.get("author").get("username").stringValue()).isEqualTo("com" + this.suffix);
        assertThat(first.get("own").booleanValue()).isTrue();
        assertThat(first.get("canDelete").booleanValue()).isTrue();

        final JsonNode read = this.viewer.send("GET", sheet + "/comments", null).tree();
        assertThat(read.get("open").intValue()).isEqualTo(1);
        assertThat(read.get("resolved").intValue()).isZero();
        assertThat(read.get("threads").get(0).get("comments").get(0).get("own").booleanValue()).isFalse();
        assertThat(read.get("threads").get(0).get("comments").get(0).get("canDelete").booleanValue()).isFalse();
        assertThat(this.viewer.send("GET", sheet + "/comments/" + thread.get("id").stringValue(), null).tree()
                .get("comments").get(0).get("body").stringValue()).isEqualTo("The quay is too short.");
    }

    @Test
    @DisplayName("viewers may not write, strangers and hidden documents read as missing, and states are checked")
    void refusesWithoutTheRole() {
        final String sheet = this.sheet("Harbor", null);
        final String body = HttpTestClient.json(Map.of("body", "Hello"));

        assertThat(this.viewer.send("POST", sheet + "/comments", body).status()).isEqualTo(403);
        assertThat(this.stranger.send("GET", sheet + "/comments", null).status()).isEqualTo(404);
        assertThat(this.stranger.send("POST", sheet + "/comments", body).status()).isEqualTo(404);
        assertThat(this.viewer.send("GET", sheet + "/comments?state=later", null).status()).isEqualTo(422);
        assertThat(this.viewer.send("GET", sheet + "/comments/" + UUID.randomUUID(), null).status()).isEqualTo(404);
        final String secret = this.folder("Secret");
        final String hidden = this.sheet("Plans", secret);
        this.restrictView(secret);
        assertThat(this.commenter.send("GET", hidden + "/comments", null).status()).isEqualTo(404);
        assertThat(this.commenter.send("POST", hidden + "/comments", body).status()).isEqualTo(404);
        assertThat(this.owner.send("POST", hidden + "/comments", body).status()).isEqualTo(201);
    }

    @Test
    @DisplayName("replies, resolving and reopening keep one thread, list open threads first and are in the activity")
    void repliesAndStates() {
        final String sheet = this.sheet("Harbor", null);
        final String first = this.thread(this.commenter, sheet, "First");
        final String second = this.thread(this.editor, sheet, "Second");

        final HttpTestClient.Answer replied = this.editor.send("POST", sheet + "/comments/" + first + "/replies",
                HttpTestClient.json(Map.of("body", "On it.")));
        assertThat(replied.status()).as(replied.body()).isEqualTo(200);
        assertThat(texts(replied.tree())).containsExactly("First", "On it.");
        final HttpTestClient.Answer resolved = this.editor.send("POST", sheet + "/comments/" + first + "/resolve",
                null);
        assertThat(resolved.status()).as(resolved.body()).isEqualTo(200);
        assertThat(resolved.tree().get("resolved").booleanValue()).isTrue();
        assertThat(resolved.tree().get("resolvedBy").get("username").stringValue()).isEqualTo("edi" + this.suffix);
        assertThat(this.editor.send("POST", sheet + "/comments/" + first + "/resolve", null).status())
                .isEqualTo(200);

        final JsonNode open = this.viewer.send("GET", sheet + "/comments", null).tree();
        assertThat(ids(open)).containsExactly(second);
        assertThat(open.get("open").intValue()).isEqualTo(1);
        assertThat(open.get("resolved").intValue()).isEqualTo(1);
        assertThat(ids(this.viewer.send("GET", sheet + "/comments?state=resolved", null).tree()))
                .containsExactly(first);
        assertThat(ids(this.viewer.send("GET", sheet + "/comments?state=all", null).tree()))
                .containsExactly(second, first);

        final HttpTestClient.Answer reopened = this.commenter.send("POST", sheet + "/comments/" + first + "/reopen",
                null);
        assertThat(reopened.tree().get("resolved").booleanValue()).isFalse();
        assertThat(reopened.tree().get("resolvedAt").isNull()).isTrue();
        assertThat(ids(this.viewer.send("GET", sheet + "/comments", null).tree())).containsExactly(first, second);

        final List<String> kinds = new ArrayList<>();
        final String projectId = this.project.substring(this.project.lastIndexOf('/') + 1);
        for (final JsonNode change : this.owner.send("GET", "/api/v1/changes?projectId=" + projectId, null).tree()) {
            kinds.add(change.get("kind").stringValue());
        }
        assertThat(kinds).containsSubsequence("COMMENT_REOPENED", "COMMENT_RESOLVED", "COMMENT_REPLIED",
                "COMMENT_ADDED", "COMMENT_ADDED");
    }

    @Test
    @DisplayName("only the author changes a comment; authors and administrators delete, and threads keep their place")
    void editsAndDeletions() {
        final String sheet = this.sheet("Harbor", null);
        final String thread = this.thread(this.commenter, sheet, "Firts");
        final JsonNode withReply = this.editor.send("POST", sheet + "/comments/" + thread + "/replies",
                HttpTestClient.json(Map.of("body", "Typo?"))).tree();
        final String reply = withReply.get("comments").get(1).get("id").stringValue();
        final String path = sheet + "/comments/" + thread + "/comments/";

        assertThat(this.editor.send("PATCH", path + thread, HttpTestClient.json(Map.of("body", "First"))).status())
                .isEqualTo(403);
        final HttpTestClient.Answer edited = this.commenter.send("PATCH", path + thread, HttpTestClient.json(Map.of(
                "body", "First")));
        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        assertThat(texts(edited.tree())).containsExactly("First", "Typo?");
        assertThat(edited.tree().get("comments").get(0).get("editedAt").isNull()).isFalse();
        assertThat(this.commenter.send("PATCH", path + reply, HttpTestClient.json(Map.of("body", "x"))).status())
                .isEqualTo(403);
        assertThat(this.commenter.send("PATCH", sheet + "/comments/" + UUID.randomUUID() + "/comments/" + thread,
                HttpTestClient.json(Map.of("body", "x"))).status()).isEqualTo(404);
        assertThat(this.editor.send("DELETE", path + thread, null).status()).isEqualTo(403);

        final HttpTestClient.Answer kept = this.commenter.send("DELETE", path + thread, null);
        assertThat(kept.status()).as(kept.body()).isEqualTo(200);
        assertThat(kept.tree().get("comments").get(0).get("deleted").booleanValue()).isTrue();
        assertThat(kept.tree().get("comments").get(0).get("body").stringValue()).isEmpty();
        assertThat(this.commenter.send("PATCH", path + thread, HttpTestClient.json(Map.of("body", "back")))
                .status()).isEqualTo(409);
        assertThat(this.commenter.send("DELETE", path + thread, null).status()).isEqualTo(404);

        assertThat(this.owner.send("DELETE", path + reply, null).status()).isEqualTo(204);
        assertThat(this.viewer.send("GET", sheet + "/comments?state=all", null).tree().get("threads")).isEmpty();

        final String alone = this.thread(this.commenter, sheet, "Alone");
        assertThat(this.commenter.send("DELETE", sheet + "/comments/" + alone + "/comments/" + alone, null)
                .status()).isEqualTo(204);
    }

    @Test
    @DisplayName("an anchor is taken only where the type declares one, of its type, and as its codec reads it")
    void checksAnchors() {
        final String sheet = this.sheet("Harbor", null);
        final String roster = this.create("roster", "Cast", null);

        assertThat(this.commenter.send("POST", roster + "/comments", HttpTestClient.json(Map.of("body", "x",
                "anchor", note(2, Map.of("note", "y"))))).status()).isEqualTo(422);
        assertThat(this.commenter.send("POST", roster + "/comments", HttpTestClient.json(Map.of("body", "About the "
                + "whole roster"))).status()).isEqualTo(201);
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", "x",
                "anchor", Map.of("$payload", ContributorFixture.ID + ":other", "version", 1, "data", Map.of()))))
                .detail()).contains("of type " + ContributorFixture.NOTE);
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", "x",
                "anchor", note(2, Map.of("note", " "))))).status()).isEqualTo(422);
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", "x",
                "anchor", note(3, Map.of("note", "future"))))).status()).isEqualTo(422);
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", "x",
                "anchor", "plain"))).status()).isEqualTo(422);
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", " ")))
                .status()).isEqualTo(422);
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body",
                "x".repeat(10_001)))).status()).isEqualTo(422);
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body",
                "x".repeat(10_000)))).status()).isEqualTo(201);
    }

    @Test
    @DisplayName("a commenter attaches an image beside the document, a comment shows it, and 'used in' names the sheet")
    void imagesAreFiles() {
        final String art = this.folder("Art");
        final String sheet = this.sheet("Harbor", art);

        final HttpTestClient.Answer attached = this.commenter.upload(sheet + "/comments/attachments",
                this.multipartType(), this.multipart(Map.of("name", "sketch.png"), "upload.png", png(6, 4)));
        assertThat(attached.status()).as(attached.body()).isEqualTo(201);
        final String file = attached.tree().get("id").stringValue();
        assertThat(attached.tree().get("folder").stringValue()).isEqualTo(art);
        assertThat(attached.tree().get("name").stringValue()).isEqualTo("sketch.png");
        final HttpTestClient.Answer second = this.commenter.upload(sheet + "/comments/attachments",
                this.multipartType(), this.multipart(Map.of("name", "sketch.png"), "upload.png", png(6, 4)));
        assertThat(second.tree().get("name").stringValue()).isEqualTo("sketch (2).png");
        assertThat(this.commenter.upload(sheet + "/comments/attachments", this.multipartType(), this.multipart(
                Map.of(), "notes.txt", "plain".getBytes(StandardCharsets.UTF_8))).status()).isEqualTo(422);
        assertThat(this.viewer.upload(sheet + "/comments/attachments", this.multipartType(), this.multipart(
                Map.of(), "a.png", png(2, 2))).status()).isEqualTo(403);

        final HttpTestClient.Answer created = this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(
                Map.of("body", "See the sketch.", "images", List.of(Map.of("asset", file)))));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        final JsonNode image = created.tree().get("comments").get(0).get("images").get(0);
        assertThat(image.get("available").booleanValue()).isTrue();
        assertThat(image.get("name").stringValue()).isEqualTo("sketch.png");
        assertThat(image.get("width").intValue()).isEqualTo(6);
        assertThat(image.get("mediaType").stringValue()).isEqualTo("image/png");
        assertThat(image.get("content").stringValue()).isEqualTo(this.project + "/assets/" + file
                + "/revisions/1/content");
        assertThat(this.viewer.fetch("GET", image.get("content").stringValue(), null, Map.of()).statusCode())
                .isEqualTo(200);

        final JsonNode uses = this.owner.send("GET", this.project + "/assets/" + file + "/uses", null).tree();
        assertThat(uses.get("inUse").booleanValue()).isTrue();
        assertThat(uses.get("documents").get(0).get("name").stringValue()).isEqualTo("Harbor");

        final JsonNode text = this.upload("notes.bin", "plain".getBytes(StandardCharsets.UTF_8));
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", "x",
                "images", List.of(Map.of("asset", text.get("id").stringValue()))))).status()).isEqualTo(422);
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", "x",
                "images", List.of(Map.of("asset", UUID.randomUUID().toString()))))).status()).isEqualTo(422);
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", "x",
                "images", List.of(Map.of("asset", file, "revision", 2))))).status()).isEqualTo(422);

        final String thread = created.tree().get("id").stringValue();
        assertThat(this.commenter.send("DELETE", sheet + "/comments/" + thread + "/comments/" + thread, null)
                .status()).isEqualTo(204);
        assertThat(this.owner.send("GET", this.project + "/assets/" + file + "/uses", null).tree().get("inUse")
                .booleanValue()).isFalse();

        final String shown = second.tree().get("id").stringValue();
        final String kept = this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body",
                "Still here?", "images", List.of(Map.of("asset", shown))))).tree().get("id").stringValue();
        final HttpTestClient.Answer removed = this.editor.send("DELETE", this.project + "/assets/" + shown
                + "?version=0", null);
        assertThat(removed.status()).as(removed.body()).isIn(200, 204);
        final JsonNode gone = this.viewer.send("GET", sheet + "/comments/" + kept, null).tree().get("comments").get(0)
                .get("images").get(0);
        assertThat(gone.get("available").booleanValue()).isFalse();
        assertThat(gone.get("asset").stringValue()).isEqualTo(shown);
        // The comment says the image is gone; the project's list of broken references is about content only.
        final HttpTestClient.Answer broken = this.owner.send("GET", this.project + "/references/unavailable", null);
        assertThat(broken.status()).as(broken.body()).isEqualTo(200);
        assertThat(broken.body()).doesNotContain(shown);
    }

    @Test
    @DisplayName("a saved document keeps the rows of its comments' images in the index")
    void saveKeepsCommentReferences() {
        final String sheet = this.sheet("Harbor", null);
        final String file = this.commenter.upload(sheet + "/comments/attachments", this.multipartType(),
                this.multipart(Map.of(), "a.png", png(2, 2))).tree().get("id").stringValue();
        this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", "x", "images",
                List.of(Map.of("asset", file)))));

        final long version = this.owner.send("GET", sheet, null).tree().get("summary").get("version").longValue();
        final HttpTestClient.Answer saved = this.owner.send("PUT", sheet + "/content", HttpTestClient.json(Map.of(
                "content", Map.of("title", "t", "sprites", List.of()), "dataVersion", 1, "version", version)));
        assertThat(saved.status()).as(saved.body()).isEqualTo(200);

        assertThat(this.owner.send("GET", this.project + "/assets/" + file + "/uses", null).tree().get("inUse")
                .booleanValue()).isTrue();
    }

    @Test
    @DisplayName("a module turned off leaves comments readable and refuses changes")
    void moduleOff() {
        final String sheet = this.sheet("Harbor", null);
        final String thread = this.thread(this.commenter, sheet, "Before");
        assertThat(this.owner.send("DELETE", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isIn(200, 204);

        assertThat(this.viewer.send("GET", sheet + "/comments", null).tree().get("threads").size()).isEqualTo(1);
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", "x")))
                .status()).isEqualTo(409);
        assertThat(this.commenter.send("POST", sheet + "/comments/" + thread + "/resolve", null).status())
                .isEqualTo(409);
    }

    @Test
    @DisplayName("comments go to the trash with their document and come back with the undo")
    void trashAndUndo() {
        final String art = this.folder("Art");
        final String sheet = this.sheet("Harbor", art);
        final String thread = this.thread(this.commenter, sheet, "Keep me");

        final HttpTestClient.Answer deleted = this.owner.send("DELETE", this.project + "/folders/" + art
                + "?mode=EVERYTHING&version=0", null);
        assertThat(deleted.status()).as(deleted.body()).isEqualTo(200);
        assertThat(this.viewer.send("GET", sheet + "/comments", null).status()).isEqualTo(404);
        assertThat(this.owner.send("POST", this.project + "/folders/deletions/" + deleted.tree().get("deletion")
                .stringValue() + "/undo", null).status()).isEqualTo(200);

        final JsonNode back = this.viewer.send("GET", sheet + "/comments", null).tree();
        assertThat(ids(back)).containsExactly(thread);
        assertThat(back.get("threads").get(0).get("comments").get(0).get("author").get("username").stringValue())
                .isEqualTo("com" + this.suffix);
    }

    @Test
    @DisplayName("an administrator imports threads with their times, authors and states, all or none")
    void imports() {
        final String sheet = this.sheet("Harbor", null);
        final Map<String, Object> done = new LinkedHashMap<>();
        done.put("body", "Old ticket");
        done.put("anchor", note(2, Map.of("note", "pier")));
        done.put("author", "com" + this.suffix);
        done.put("createdAt", "2026-11-03T14:14:00Z");
        done.put("resolvedAt", "2026-11-04T16:03:00Z");
        done.put("replies", List.of(Map.of("body", "Done.", "createdAt", "2026-11-04T16:03:00Z")));
        final Map<String, Object> open = Map.of("body", "Still open", "createdAt", "2026-11-05T09:00:00Z");

        assertThat(this.commenter.send("POST", sheet + "/comments/import", HttpTestClient.json(Map.of("threads",
                List.of(open)))).status()).isEqualTo(403);
        assertThat(this.owner.send("POST", sheet + "/comments/import", HttpTestClient.json(Map.of("threads",
                List.of(open, Map.of("body", "x", "createdAt", "2999-01-01T00:00:00Z"))))).status()).isEqualTo(422);
        assertThat(this.owner.send("POST", sheet + "/comments/import", HttpTestClient.json(Map.of("threads",
                List.of(Map.of("body", "x", "createdAt", "2026-11-05T09:00:00Z", "author", "nobody")))))
                .status()).isEqualTo(422);
        assertThat(this.viewer.send("GET", sheet + "/comments?state=all", null).tree().get("threads")).isEmpty();

        final HttpTestClient.Answer imported = this.owner.send("POST", sheet + "/comments/import",
                HttpTestClient.json(Map.of("threads", List.of(done, open))));
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
        assertThat(imported.tree().get("threads").size()).isEqualTo(2);
        final JsonNode all = this.viewer.send("GET", sheet + "/comments?state=all", null).tree();
        assertThat(all.get("open").intValue()).isEqualTo(1);
        final JsonNode old = all.get("threads").get(1);
        assertThat(old.get("resolvedAt").stringValue()).isEqualTo("2026-11-04T16:03:00Z");
        assertThat(old.get("resolvedBy").get("username").stringValue()).isEqualTo("own" + this.suffix);
        assertThat(old.get("comments").get(0).get("createdAt").stringValue()).isEqualTo("2026-11-03T14:14:00Z");
        assertThat(old.get("comments").get(0).get("author").get("username").stringValue())
                .isEqualTo("com" + this.suffix);
        assertThat(old.get("comments").get(1).get("author").get("username").stringValue())
                .isEqualTo("own" + this.suffix);
    }

    @Test
    @DisplayName("an imported reply written at the time of its thread leaves the thread whole, first comment first")
    void importsAReplyAtTheTimeOfItsThread() {
        final String sheet = this.sheet("Harbor", null);
        final List<Map<String, Object>> threads = new ArrayList<>();
        for (int number = 0; number < 40; number++) {
            threads.add(Map.of("body", "Ticket " + number, "createdAt", "2026-11-03T14:14:00Z", "replies",
                    List.of(Map.of("body", "Answer " + number, "createdAt", "2026-11-03T14:14:00Z"))));
        }

        final HttpTestClient.Answer imported = this.owner.send("POST", sheet + "/comments/import",
                HttpTestClient.json(Map.of("threads", threads)));
        assertThat(imported.status()).as(imported.body()).isEqualTo(201);

        final JsonNode all = this.viewer.send("GET", sheet + "/comments?state=all", null).tree();
        assertThat(all.get("open").intValue()).isEqualTo(40);
        assertThat(all.get("threads").size()).isEqualTo(40);
        for (final JsonNode thread : all.get("threads")) {
            assertThat(thread.get("comments").get(0).get("id").stringValue()).isEqualTo(thread.get("id")
                    .stringValue());
            assertThat(thread.get("comments").get(0).get("body").stringValue()).startsWith("Ticket ");
            assertThat(thread.get("comments").get(1).get("body").stringValue()).startsWith("Answer ");
        }
        for (final JsonNode id : imported.tree().get("threads")) {
            final HttpTestClient.Answer one = this.viewer.send("GET", sheet + "/comments/" + id.stringValue(), null);
            assertThat(one.status()).as(one.body()).isEqualTo(200);
            assertThat(one.tree().get("id").stringValue()).isEqualTo(id.stringValue());
            assertThat(texts(one.tree()).getFirst()).startsWith("Ticket ");
        }
    }

    @Test
    @DisplayName("an import refuses empty entries, too many threads or replies, and times out of order, all or none")
    void importRefusals() {
        final String sheet = this.sheet("Harbor", null);
        final String path = sheet + "/comments/import";
        final List<Object> empty = new ArrayList<>();
        empty.add(null);
        final Map<String, Object> withEmptyReply = new LinkedHashMap<>();
        withEmptyReply.put("body", "x");
        withEmptyReply.put("createdAt", "2026-11-03T14:14:00Z");
        withEmptyReply.put("replies", empty);
        final List<Map<String, Object>> many = new ArrayList<>();
        for (int number = 0; number < 2001; number++) {
            many.add(Map.of("body", "t", "createdAt", "2026-11-03T14:14:00Z"));
        }
        final List<Map<String, Object>> replies = new ArrayList<>();
        for (int number = 0; number < 201; number++) {
            replies.add(Map.of("body", "r", "createdAt", "2026-11-03T14:15:00Z"));
        }

        assertThat(this.owner.send("POST", path, HttpTestClient.json(Map.of("threads", empty))).status())
                .isEqualTo(422);
        assertThat(this.owner.send("POST", path, HttpTestClient.json(Map.of("threads", List.of(withEmptyReply))))
                .status()).isEqualTo(422);
        assertThat(this.owner.send("POST", path, HttpTestClient.json(Map.of("threads", many))).status())
                .isEqualTo(422);
        assertThat(this.owner.send("POST", path, HttpTestClient.json(Map.of("threads", List.of(Map.of("body", "x",
                "createdAt", "2026-11-03T14:14:00Z", "replies", replies))))).status()).isEqualTo(422);
        assertThat(this.owner.send("POST", path, HttpTestClient.json(Map.of("threads", List.of(Map.of("body", "x",
                "createdAt", "2026-11-03T14:14:00Z", "replies", List.of(Map.of("body", "early", "createdAt",
                        "2026-11-03T14:13:59Z"))))))).status()).isEqualTo(422);
        assertThat(this.owner.send("POST", path, HttpTestClient.json(Map.of("threads", List.of(Map.of("body", "x",
                "createdAt", "2026-11-03T14:14:00Z", "resolvedAt", "2026-11-03T14:13:00Z"))))).status())
                .isEqualTo(422);
        assertThat(this.viewer.send("GET", sheet + "/comments?state=all", null).tree().get("threads")).isEmpty();
    }

    @Test
    @DisplayName("an administrator imports as members up to their own role, and not while the module is off")
    void importsUpToTheImportersRole() {
        final String sheet = this.sheet("Harbor", null);
        final HttpTestClient admin = this.server.createUser(this.port, "adm" + this.suffix);
        this.member("adm", "ADMIN");

        final HttpTestClient.Answer asOwner = admin.send("POST", sheet + "/comments/import", HttpTestClient.json(
                Map.of("threads", List.of(Map.of("body", "x", "createdAt", "2026-11-03T14:14:00Z", "author",
                        "own" + this.suffix)))));
        assertThat(asOwner.status()).as(asOwner.body()).isEqualTo(422);
        final HttpTestClient.Answer asCommenter = admin.send("POST", sheet + "/comments/import",
                HttpTestClient.json(Map.of("threads", List.of(Map.of("body", "x", "createdAt",
                        "2026-11-03T14:14:00Z", "author", "com" + this.suffix)))));
        assertThat(asCommenter.status()).as(asCommenter.body()).isEqualTo(201);

        assertThat(this.owner.send("DELETE", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isIn(200, 204);
        assertThat(admin.send("POST", sheet + "/comments/import", HttpTestClient.json(Map.of("threads", List.of(
                Map.of("body", "x", "createdAt", "2026-11-03T14:14:00Z"))))).status()).isEqualTo(409);
    }

    @Test
    @DisplayName("an administrator deletes the comment of someone else")
    void administratorsModerate() {
        final String sheet = this.sheet("Harbor", null);
        final HttpTestClient admin = this.server.createUser(this.port, "adm" + this.suffix);
        this.member("adm", "ADMIN");
        final String thread = this.thread(this.commenter, sheet, "Rude");

        final JsonNode seen = admin.send("GET", sheet + "/comments/" + thread, null).tree();
        assertThat(seen.get("comments").get(0).get("own").booleanValue()).isFalse();
        assertThat(seen.get("comments").get(0).get("canDelete").booleanValue()).isTrue();
        assertThat(admin.send("DELETE", sheet + "/comments/" + thread + "/comments/" + thread, null).status())
                .isEqualTo(204);
        assertThat(this.viewer.send("GET", sheet + "/comments?state=all", null).tree().get("threads")).isEmpty();
    }

    @Test
    @DisplayName("own and canDelete are offered only to someone who may still write there")
    void offersOnlyWhatSucceeds() {
        final String sheet = this.sheet("Harbor", null);
        final String thread = this.thread(this.commenter, sheet, "Mine");

        this.member("com", "VIEWER");
        final JsonNode demoted = this.commenter.send("GET", sheet + "/comments/" + thread, null).tree();
        assertThat(demoted.get("comments").get(0).get("own").booleanValue()).isFalse();
        assertThat(demoted.get("comments").get(0).get("canDelete").booleanValue()).isFalse();

        this.member("com", "COMMENTER");
        assertThat(this.owner.send("DELETE", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isIn(200, 204);
        final JsonNode off = this.commenter.send("GET", sheet + "/comments/" + thread, null).tree();
        assertThat(off.get("comments").get(0).get("own").booleanValue()).isFalse();
        assertThat(off.get("comments").get(0).get("canDelete").booleanValue()).isFalse();
    }

    @Test
    @DisplayName("an anchor is stored as its codec reads it, and one over 256 KiB is refused")
    void storesTheAnchorAsRead() {
        final String sheet = this.sheet("Harbor", null);

        final HttpTestClient.Answer created = this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(
                Map.of("body", "x", "anchor", note(2, Map.of("note", "pier", "junk", "x".repeat(1000))))));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        assertThat(created.tree().get("anchor").get("data").has("junk")).isFalse();
        assertThat(this.viewer.send("GET", sheet + "/comments", null).tree().get("threads").get(0).get("anchor")
                .get("data").has("junk")).isFalse();

        final HttpTestClient.Answer large = this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(
                Map.of("body", "x", "anchor", note(2, Map.of("note", "x".repeat(270_000))))));
        assertThat(large.status()).as(large.body()).isEqualTo(422);
        assertThat(large.detail()).contains("262144 bytes");
    }

    @Test
    @DisplayName("images of other projects, of hidden folders and more than eight are refused; images kept stay")
    void checksImages() {
        final String sheet = this.sheet("Harbor", null);
        final String pictures = this.folder("Pictures");
        final String visible = this.upload("a.png", png(2, 2)).get("id").stringValue();
        final String inPictures = this.owner.upload(this.project + "/assets?folder=" + pictures,
                this.multipartType(), this.multipart(Map.of(), "b.png", png(2, 2))).tree().get("id").stringValue();
        final String other = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Elsewhere " + this.suffix))).location();
        final String foreign = this.owner.upload(other + "/assets", this.multipartType(), this.multipart(Map.of(),
                "c.png", png(2, 2))).tree().get("id").stringValue();

        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", "x",
                "images", List.of(Map.of("asset", foreign))))).status()).isEqualTo(422);
        final List<Map<String, Object>> nine = new ArrayList<>();
        for (int number = 0; number < 9; number++) {
            nine.add(Map.of("asset", visible));
        }
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", "x",
                "images", nine))).status()).isEqualTo(422);
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", "x",
                "images", nine.subList(0, 8)))).status()).isEqualTo(201);

        final HttpTestClient.Answer shown = this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(
                Map.of("body", "Look", "images", List.of(Map.of("asset", inPictures)))));
        assertThat(shown.status()).as(shown.body()).isEqualTo(201);
        final String thread = shown.tree().get("id").stringValue();
        this.restrictView(pictures);
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body", "x",
                "images", List.of(Map.of("asset", inPictures))))).status()).isEqualTo(422);
        final HttpTestClient.Answer edited = this.commenter.send("PATCH", sheet + "/comments/" + thread
                + "/comments/" + thread, HttpTestClient.json(Map.of("body", "Look again", "images",
                List.of(Map.of("asset", inPictures)))));
        assertThat(edited.status()).as(edited.body()).isEqualTo(200);
        final JsonNode image = edited.tree().get("comments").get(0).get("images").get(0);
        assertThat(image.get("asset").stringValue()).isEqualTo(inPictures);
        assertThat(image.get("available").booleanValue()).isFalse();
    }

    @Test
    @DisplayName("a commenter changes no document, file or folder")
    void commentersChangeNoContent() {
        final String sheet = this.sheet("Harbor", null);
        final Map<String, Object> document = new LinkedHashMap<>();
        document.put("module", ContributorFixture.ID);
        document.put("type", "sheet");
        document.put("name", "Mine");
        document.put("folder", null);

        assertThat(this.commenter.send("POST", this.project + "/documents", HttpTestClient.json(document)).status())
                .isEqualTo(403);
        assertThat(this.commenter.send("PUT", sheet + "/content", HttpTestClient.json(Map.of("content", Map.of(
                "title", "t", "sprites", List.of()), "dataVersion", 1, "version", 0))).status()).isEqualTo(403);
        assertThat(this.commenter.send("DELETE", sheet + "?version=0", null).status()).isEqualTo(403);
        assertThat(this.commenter.send("POST", this.project + "/folders", HttpTestClient.json(Map.of("name",
                "Mine"))).status()).isEqualTo(403);
        assertThat(this.commenter.upload(this.project + "/assets", this.multipartType(), this.multipart(Map.of(),
                "a.png", png(2, 2))).status()).isEqualTo(403);
    }

    /**
     * Makes a member of the test project.
     *
     * @param prefix the prefix of the person's login name
     * @param role   the role
     */
    private void member(@NotNull final String prefix, @NotNull final String role) {
        assertThat(this.owner.send("PUT", this.project + "/members/" + prefix + this.suffix, HttpTestClient.json(
                Map.of("role", role))).status()).isEqualTo(200);
    }

    /**
     * Starts a thread without an anchor.
     *
     * @param who      who writes it
     * @param document the document's path
     * @param body     the text
     * @return the thread's id
     */
    @NotNull
    private String thread(@NotNull final HttpTestClient who, @NotNull final String document,
                          @NotNull final String body) {
        final HttpTestClient.Answer created = who.send("POST", document + "/comments", HttpTestClient.json(Map.of(
                "body", body)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("id").stringValue();
    }

    /**
     * Makes a note anchor.
     *
     * @param version its data version
     * @param data    its data
     * @return the anchor in the payload's form
     */
    @NotNull
    private static Map<String, Object> note(final int version, @NotNull final Map<String, Object> data) {
        return Map.of("$payload", ContributorFixture.NOTE, "version", version, "data", data);
    }

    /**
     * Reads the ids of a list of threads.
     *
     * @param threads the list
     * @return the ids, in order
     */
    @NotNull
    private static List<String> ids(@NotNull final JsonNode threads) {
        final List<String> ids = new ArrayList<>();
        threads.get("threads").forEach(thread -> ids.add(thread.get("id").stringValue()));
        return ids;
    }

    /**
     * Reads the texts of a thread's comments.
     *
     * @param thread the thread
     * @return the texts, in order
     */
    @NotNull
    private static List<String> texts(@NotNull final JsonNode thread) {
        final List<String> texts = new ArrayList<>();
        thread.get("comments").forEach(comment -> texts.add(comment.get("body").stringValue()));
        return texts;
    }

    /**
     * Creates a sheet.
     *
     * @param name   its name
     * @param folder the folder's id, or {@code null} for the top
     * @return its path
     */
    @NotNull
    private String sheet(@NotNull final String name, @Nullable final String folder) {
        return this.create("sheet", name, folder);
    }

    /**
     * Creates a document of the fixture module.
     *
     * @param type   the type
     * @param name   its name
     * @param folder the folder's id, or {@code null} for the top
     * @return its path
     */
    @NotNull
    private String create(@NotNull final String type, @NotNull final String name, @Nullable final String folder) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", ContributorFixture.ID);
        body.put("type", type);
        body.put("name", name);
        body.put("folder", folder);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Creates a folder at the top.
     *
     * @param name its name
     * @return its id
     */
    @NotNull
    private String folder(@NotNull final String name) {
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/folders",
                HttpTestClient.json(Map.of("name", name)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("id").stringValue();
    }

    /**
     * Restricts who sees a folder to the project's owners and administrators.
     *
     * @param folder the folder's id
     */
    private void restrictView(@NotNull final String folder) {
        final String path = this.project + "/folders/" + folder + "/access";
        final long version = this.owner.send("GET", path, null).tree().get("folder").get("version").longValue();
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("view", Map.of("restricted", true, "people", List.of()));
        body.put("change", null);
        body.put("version", version);
        final HttpTestClient.Answer set = this.owner.send("PUT", path, HttpTestClient.json(body));
        assertThat(set.status()).as(set.body()).isEqualTo(200);
    }

    /**
     * Uploads a file at the top of the project as its owner.
     *
     * @param name  the file's name
     * @param bytes its bytes
     * @return the new file
     */
    @NotNull
    private JsonNode upload(@NotNull final String name, @NotNull final byte[] bytes) {
        final HttpTestClient.Answer added = this.owner.upload(this.project + "/assets", this.multipartType(),
                this.multipart(Map.of(), name, bytes));
        assertThat(added.status()).as(added.body()).isEqualTo(201);
        return added.tree();
    }

    /**
     * Returns the content type of the multipart bodies this test sends.
     *
     * @return the type with its boundary
     */
    @NotNull
    private String multipartType() {
        return "multipart/form-data; boundary=c" + this.suffix;
    }

    /**
     * Builds a multipart body of fields and one file.
     *
     * @param fields the text fields
     * @param name   the file's name
     * @param bytes  its bytes
     * @return the body
     */
    @NotNull
    private byte[] multipart(@NotNull final Map<String, String> fields,
                             @NotNull final String name,
                             @NotNull final byte[] bytes) {
        final String boundary = "c" + this.suffix;
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        for (final Map.Entry<String, String> field : fields.entrySet()) {
            body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"" + field.getKey()
                    + "\"\r\n\r\n" + field.getValue() + "\r\n").getBytes(StandardCharsets.UTF_8));
        }
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(bytes);
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return body.toByteArray();
    }

    /**
     * Draws a small PNG.
     *
     * @param width  its width
     * @param height its height
     * @return its bytes
     */
    @NotNull
    private static byte[] png(final int width, final int height) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return out.toByteArray();
    }
}
