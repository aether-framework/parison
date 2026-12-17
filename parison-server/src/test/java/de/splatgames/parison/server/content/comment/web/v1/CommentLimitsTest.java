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
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.content.comment.persistence.CommentStore;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageIO;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.mockito.Mockito;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import tools.jackson.databind.JsonNode;

/**
 * Tests the bounds of comments with small limits, so no test has to reach the real ones, and the order of the reads
 * and locks that keep concurrent changes of one thread or document apart.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"parison.comments.max-per-document=4", "parison.comments.max-text-per-document=3000",
                "parison.comments.max-attachment-size=1KB"})
@ActiveProfiles("test")
final class CommentLimitsTest {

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
     * The store of comments, watched and steered by the race tests.
     */
    @MockitoSpyBean
    private CommentStore store;

    /**
     * The owner of the test project.
     */
    private HttpTestClient owner;

    /**
     * A commenter of the test project.
     */
    private HttpTestClient commenter;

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
        this.suffix = RUN.incrementAndGet() + UUID.randomUUID().toString().substring(0, 6);
        this.owner = admin.createUser(this.port, "own" + this.suffix);
        this.commenter = admin.createUser(this.port, "com" + this.suffix);
        this.project = this.owner.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Limits " + this.suffix))).location();
        assertThat(this.owner.send("PUT", this.project + "/modules/" + ContributorFixture.ID, null).status())
                .isEqualTo(200);
        assertThat(this.owner.send("PUT", this.project + "/members/com" + this.suffix, HttpTestClient.json(
                Map.of("role", "COMMENTER"))).status()).isEqualTo(200);
    }

    @AfterEach
    void tearDown() {
        Mockito.reset(this.store);
    }

    @Test
    @DisplayName("a document keeps at most the configured number of comments, replies and imports included")
    void countsComments() {
        final String sheet = this.sheet("Harbor");
        final String thread = this.thread(sheet, "One");
        assertThat(this.commenter.send("POST", sheet + "/comments/" + thread + "/replies", HttpTestClient.json(
                Map.of("body", "Two"))).status()).isEqualTo(200);
        this.thread(sheet, "Three");
        this.thread(sheet, "Four");

        final HttpTestClient.Answer fifth = this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(
                Map.of("body", "Five")));
        assertThat(fifth.status()).as(fifth.body()).isEqualTo(422);
        assertThat(fifth.detail()).contains("at most 4 comments");
        assertThat(this.commenter.send("POST", sheet + "/comments/" + thread + "/replies", HttpTestClient.json(
                Map.of("body", "Five"))).status()).isEqualTo(422);
        assertThat(this.owner.send("POST", this.sheet("Pier") + "/comments/import", HttpTestClient.json(Map.of(
                "threads", List.of(Map.of("body", "a", "createdAt", "2026-11-03T14:14:00Z", "replies", List.of(
                        Map.of("body", "b", "createdAt", "2026-11-03T14:14:00Z"),
                        Map.of("body", "c", "createdAt", "2026-11-03T14:14:00Z"),
                        Map.of("body", "d", "createdAt", "2026-11-03T14:14:00Z"),
                        Map.of("body", "e", "createdAt", "2026-11-03T14:14:00Z"))))))).status())
                .isEqualTo(422);
    }

    @Test
    @DisplayName("a document keeps at most the configured amount of text, for new comments, edits and imports")
    void boundsTheText() {
        final String sheet = this.sheet("Harbor");
        final String thread = this.thread(sheet, "x".repeat(2000));

        final HttpTestClient.Answer second = this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(
                Map.of("body", "y".repeat(1001))));
        assertThat(second.status()).as(second.body()).isEqualTo(422);
        assertThat(second.detail()).contains("3000 characters");
        assertThat(this.commenter.send("POST", sheet + "/comments", HttpTestClient.json(Map.of("body",
                "y".repeat(1000)))).status()).isEqualTo(201);
        assertThat(this.commenter.send("PATCH", sheet + "/comments/" + thread + "/comments/" + thread,
                HttpTestClient.json(Map.of("body", "x".repeat(2001)))).status()).isEqualTo(422);
        assertThat(this.commenter.send("PATCH", sheet + "/comments/" + thread + "/comments/" + thread,
                HttpTestClient.json(Map.of("body", "x".repeat(1500)))).status()).isEqualTo(200);
        assertThat(this.owner.send("POST", this.sheet("Pier") + "/comments/import", HttpTestClient.json(Map.of(
                "threads", List.of(Map.of("body", "z".repeat(2000), "createdAt", "2026-11-03T14:14:00Z"),
                        Map.of("body", "z".repeat(1001), "createdAt", "2026-11-03T14:14:00Z"))))).status())
                .isEqualTo(422);
    }

    @Test
    @DisplayName("an import counts the text of its anchors once")
    void countsImportedAnchorsOnce() {
        final String sheet = this.sheet("Harbor");
        final Map<String, Object> anchor = Map.of("$payload", ContributorFixture.NOTE, "version", 2, "data",
                Map.of("note", "n".repeat(1550)));

        final HttpTestClient.Answer imported = this.owner.send("POST", sheet + "/comments/import",
                HttpTestClient.json(Map.of("threads", List.of(Map.of("body", "a", "anchor", anchor, "createdAt",
                        "2026-11-03T14:14:00Z")))));

        assertThat(imported.status()).as(imported.body()).isEqualTo(201);
    }

    @Test
    @DisplayName("an attached image is held to the configured size")
    void boundsAttachments() {
        final String sheet = this.sheet("Harbor");

        final HttpTestClient.Answer large = this.commenter.upload(sheet + "/comments/attachments",
                this.multipartType(), this.multipart("noise.png", noise(48, 48)));
        assertThat(large.status()).as(large.body()).isEqualTo(413);
        final HttpTestClient.Answer small = this.commenter.upload(sheet + "/comments/attachments",
                this.multipartType(), this.multipart("dot.png", noise(2, 2)));
        assertThat(small.status()).as(small.body()).isEqualTo(201);
    }

    @Test
    @DisplayName("an edit that waited for a deletion of its comment sees the deletion and writes nothing")
    void editAfterDeletion() {
        final String sheet = this.sheet("Harbor");
        final String thread = this.thread(sheet, "First");
        assertThat(this.commenter.send("POST", sheet + "/comments/" + thread + "/replies", HttpTestClient.json(
                Map.of("body", "Reply"))).status()).isEqualTo(200);
        final UUID threadId = UUID.fromString(thread);
        final AtomicBoolean once = new AtomicBoolean();
        Mockito.doAnswer(call -> {
            if (once.compareAndSet(false, true)) {
                this.store.markDeleted(threadId);
            }
            return call.callRealMethod();
        }).when(this.store).lockThread(any(), eq(threadId));

        final HttpTestClient.Answer edited = this.commenter.send("PATCH", sheet + "/comments/" + thread
                + "/comments/" + thread, HttpTestClient.json(Map.of("body", "Back again")));

        assertThat(edited.status()).as(edited.body()).isEqualTo(409);
        // The deletion ran inside the refused edit's transaction here, so it rolled back with it; what counts is that
        // the edit wrote nothing over it.
        final JsonNode first = this.commenter.send("GET", sheet + "/comments/" + thread, null).tree().get("comments")
                .get(0);
        assertThat(first.get("body").stringValue()).isEqualTo("First");
        assertThat(first.get("editedAt").isNull()).isTrue();
    }

    @Test
    @DisplayName("a deletion that waited for another deletion of the same reply finds it gone")
    void deleteAfterDeletion() {
        final String sheet = this.sheet("Harbor");
        final String thread = this.thread(sheet, "First");
        final String reply = this.commenter.send("POST", sheet + "/comments/" + thread + "/replies",
                HttpTestClient.json(Map.of("body", "Reply"))).tree().get("comments").get(1).get("id").stringValue();
        final UUID threadId = UUID.fromString(thread);
        final AtomicBoolean once = new AtomicBoolean();
        Mockito.doAnswer(call -> {
            if (once.compareAndSet(false, true)) {
                this.store.delete(UUID.fromString(reply));
            }
            return call.callRealMethod();
        }).when(this.store).lockThread(any(), eq(threadId));

        final HttpTestClient.Answer deleted = this.commenter.send("DELETE", sheet + "/comments/" + thread
                + "/comments/" + reply, null);

        assertThat(deleted.status()).as(deleted.body()).isEqualTo(404);
    }

    @Test
    @DisplayName("the room for more comments is counted only after the document is locked")
    void countsUnderTheDocumentLock() {
        final String sheet = this.sheet("Harbor");
        Mockito.clearInvocations(this.store);

        this.thread(sheet, "One");

        final InOrder order = Mockito.inOrder(this.store);
        order.verify(this.store).lockDocument(any());
        order.verify(this.store).room(any());
    }

    /**
     * Starts a thread as the commenter.
     *
     * @param document the document's path
     * @param body     the text
     * @return the thread's id
     */
    @NotNull
    private String thread(@NotNull final String document, @NotNull final String body) {
        final HttpTestClient.Answer created = this.commenter.send("POST", document + "/comments",
                HttpTestClient.json(Map.of("body", body)));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.tree().get("id").stringValue();
    }

    /**
     * Creates a sheet at the top of the project.
     *
     * @param name its name
     * @return its path
     */
    @NotNull
    private String sheet(@NotNull final String name) {
        final Map<String, Object> body = new LinkedHashMap<>();
        body.put("module", ContributorFixture.ID);
        body.put("type", "sheet");
        body.put("name", name);
        body.put("folder", null);
        final HttpTestClient.Answer created = this.owner.send("POST", this.project + "/documents",
                HttpTestClient.json(body));
        assertThat(created.status()).as(created.body()).isEqualTo(201);
        return created.location();
    }

    /**
     * Returns the content type of the multipart bodies this test sends.
     *
     * @return the type with its boundary
     */
    @NotNull
    private String multipartType() {
        return "multipart/form-data; boundary=l" + this.suffix;
    }

    /**
     * Builds a multipart body of one file.
     *
     * @param name  the file's name
     * @param bytes its bytes
     * @return the body
     */
    @NotNull
    private byte[] multipart(@NotNull final String name, @NotNull final byte[] bytes) {
        final String boundary = "l" + this.suffix;
        final ByteArrayOutputStream body = new ByteArrayOutputStream();
        body.writeBytes(("--" + boundary + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\"" + name
                + "\"\r\nContent-Type: application/octet-stream\r\n\r\n").getBytes(StandardCharsets.UTF_8));
        body.writeBytes(bytes);
        body.writeBytes(("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8));
        return body.toByteArray();
    }

    /**
     * Draws a PNG of random pixels, which hardly compresses: 48 by 48 pixels take several KiB.
     *
     * @param width  its width
     * @param height its height
     * @return its bytes
     */
    @NotNull
    private static byte[] noise(final int width, final int height) {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        final Random random = new Random(7);
        for (int x = 0; x < width; x++) {
            for (int y = 0; y < height; y++) {
                image.setRGB(x, y, random.nextInt());
            }
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            ImageIO.write(image, "png", out);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return out.toByteArray();
    }
}
