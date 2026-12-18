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

package de.splatgames.parison.server.content.blob.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.blob.service.media.Images;
import de.splatgames.parison.server.content.blob.service.media.MediaInfo;
import de.splatgames.parison.server.content.blob.service.media.Sounds;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * Stores content once by its hash, tracks who uses it, measures what a project uses, and collects what nobody uses
 * after the grace period, against a real database and store.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class BlobServiceTest {

    /**
     * Long ago, before any grace period.
     */
    @NotNull
    private static final Instant LONG_AGO = Instant.parse("2020-01-01T00:00:00Z");

    /**
     * The port the server under test listens on.
     */
    @LocalServerPort
    private int port;

    /**
     * The service under test.
     */
    @Autowired
    private BlobService blobs;

    /**
     * The collector under test.
     */
    @Autowired
    private BlobCollector collector;

    /**
     * The store the bytes live in.
     */
    @Autowired
    private FileSystemBlobStore store;

    /**
     * Reads and ages rows directly.
     */
    @Autowired
    private JdbcClient jdbc;

    /**
     * The project of a test.
     */
    private UUID project;

    /**
     * A second project of a test.
     */
    private UUID other;

    @BeforeEach
    void createProjects() {
        final HttpTestClient admin = new HttpTestClient(this.port).loginAsAdministrator();
        this.project = projectId(admin.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Blobs"))).location());
        this.other = projectId(admin.send("POST", "/api/v1/projects", HttpTestClient.json(Map.of("name",
                "Other"))).location());
    }

    @Test
    @DisplayName("stores an image with what its header says, and the same bytes again as the same content")
    void storesContentOnce() throws IOException {
        final byte[] png = Images.png(16, 32, 0);
        final BlobService.Blob first = this.blobs.store(new ByteArrayInputStream(png));
        final BlobService.Blob second = this.blobs.store(new ByteArrayInputStream(png));

        assertThat(second).isEqualTo(first);
        assertThat(first.size()).isEqualTo(png.length);
        assertThat(first.media()).isEqualTo(MediaInfo.image("image/png", 16, 32, 1));
        assertThat(this.blobs.find(first.hash())).hasValue(first);
        assertThat(this.jdbc.sql("select count(*) from blob where hash = :hash").param("hash", first.hash().hex())
                .query(Integer.class).single()).isEqualTo(1);
        try (InputStream read = this.blobs.open(first.hash())) {
            assertThat(read.readAllBytes()).isEqualTo(png);
        }
        assertThat(this.blobs.store(new ByteArrayInputStream(text("notes"))).media()).isEqualTo(MediaInfo.UNKNOWN);
    }

    @Test
    @DisplayName("bytes kept as a plain file become the sound they are when they are stored again")
    void recognizesASoundStoredBefore() throws IOException {
        final byte[] waltz = Sounds.wav(8_000, 750);
        final BlobService.Blob stored = this.blobs.store(new ByteArrayInputStream(waltz));
        assertThat(stored.media()).isEqualTo(MediaInfo.sound("audio/wav", 750));
        // As a server without sounds left it.
        this.jdbc.sql("update blob set media_type = 'application/octet-stream', duration_ms = null where hash = :hash")
                .param("hash", stored.hash().hex()).update();

        assertThat(this.blobs.store(new ByteArrayInputStream(waltz))).isEqualTo(stored);
        assertThat(this.blobs.find(stored.hash())).hasValue(stored);

        final byte[] day = Sounds.opus(0, 48_000L * 86_400);
        assertThatThrownBy(() -> this.blobs.store(new ByteArrayInputStream(day)))
                .isInstanceOfSatisfying(ApiException.class, refusal -> assertThat(refusal.type())
                        .isEqualTo(ProblemType.SOUND_TOO_LONG));
        assertThat(this.blobs.keep(new ByteArrayInputStream(day), 1 << 20).media())
                .as("an import keeps it as a plain file").isEqualTo(MediaInfo.UNKNOWN);
    }

    @Test
    @DisplayName("refuses a file beyond the file limit with 413 and a broken image with 422, and keeps neither")
    void refusesWhatBreaksTheLimits() {
        final byte[] big = new byte[(64 << 20) + 1];

        assertThatThrownBy(() -> this.blobs.store(new ByteArrayInputStream(big)))
                .isInstanceOfSatisfying(ApiException.class, refusal -> {
                    assertThat(refusal.status().value()).isEqualTo(413);
                    assertThat(refusal.type()).isEqualTo(ProblemType.FILE_TOO_LARGE);
                    assertThat(refusal.getMessage()).isEqualTo("The file is larger than 67108864 bytes, the most one "
                            + "file may have");
                });
        assertThatThrownBy(() -> this.blobs.store(new ByteArrayInputStream(Images.png(65_535, 65_535, 0))))
                .isInstanceOfSatisfying(ApiException.class, refusal ->
                        assertThat(refusal.type()).isEqualTo(ProblemType.IMAGE_TOO_LARGE));
        assertThat(this.jdbc.sql("select count(*) from blob where byte_size = :size").param("size", big.length)
                .query(Integer.class).single()).isZero();
    }

    @Test
    @DisplayName("measures what a project uses, counting content its owners share once and nothing of other projects")
    void measuresUsage() {
        final BlobService.Blob a = this.blobs.store(new ByteArrayInputStream(text("a".repeat(100))));
        final BlobService.Blob b = this.blobs.store(new ByteArrayInputStream(text("b".repeat(40))));
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();
        final UUID third = UUID.randomUUID();

        this.blobs.use(this.project, "file-revision", first, a.hash());
        this.blobs.use(this.project, "file-revision", second, a.hash());
        this.blobs.use(this.project, "file-revision", third, b.hash());
        this.blobs.use(this.other, "file-revision", UUID.randomUUID(), a.hash());

        assertThat(this.blobs.usage(this.project)).isEqualTo(new BlobService.StorageUsage(140, 2));
        assertThat(this.blobs.usage(this.other)).isEqualTo(new BlobService.StorageUsage(100, 1));
        this.blobs.use(this.project, "file-revision", third, a.hash());
        assertThat(this.blobs.usage(this.project)).isEqualTo(new BlobService.StorageUsage(100, 1));
        assertThat(this.blobs.release("file-revision", third)).isTrue();
        assertThat(this.blobs.release("file-revision", third)).isFalse();
        assertThatThrownBy(() -> this.blobs.use(this.project, "file-revision", UUID.randomUUID(),
                new BlobHash("0".repeat(64)))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> this.blobs.use(this.project, "", UUID.randomUUID(), a.hash()))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("collects content nobody uses once its grace period is over, and keeps used and recent content")
    void collectsUnusedContent() throws IOException {
        final BlobService.Blob unused = this.blobs.store(new ByteArrayInputStream(text("unused " + UUID.randomUUID())));
        final BlobService.Blob used = this.blobs.store(new ByteArrayInputStream(text("used " + UUID.randomUUID())));
        final BlobService.Blob recent = this.blobs.store(new ByteArrayInputStream(text("recent " + UUID.randomUUID())));
        final BlobService.Blob released = this.blobs.store(new ByteArrayInputStream(text("gone " + UUID.randomUUID())));
        final UUID owner = UUID.randomUUID();
        this.blobs.use(this.project, "file-revision", UUID.randomUUID(), used.hash());
        this.blobs.use(this.project, "file-revision", owner, released.hash());
        this.blobs.release("file-revision", owner);
        this.age(unused.hash());
        this.age(used.hash());
        this.age(released.hash());

        final BlobCollector.Collected collected = this.collector.collect();

        assertThat(collected.unused()).isGreaterThanOrEqualTo(2);
        assertThat(this.blobs.find(unused.hash())).isEmpty();
        assertThat(this.blobs.find(released.hash())).isEmpty();
        assertThat(this.store.contains(unused.hash())).isFalse();
        assertThat(this.store.contains(released.hash())).isFalse();
        assertThat(this.blobs.find(used.hash())).isPresent();
        assertThat(this.store.contains(used.hash())).isTrue();
        assertThat(this.blobs.find(recent.hash())).isPresent();
        assertThat(this.collector.collect()).isEqualTo(new BlobCollector.Collected(0, 0));
    }

    @Test
    @DisplayName("a release renews the content's time, so the grace period counts from the release")
    void countsTheGraceFromTheRelease() {
        final BlobService.Blob blob = this.blobs.store(new ByteArrayInputStream(text("released " + UUID.randomUUID())));
        final UUID owner = UUID.randomUUID();
        this.blobs.use(this.project, "file-revision", owner, blob.hash());
        this.age(blob.hash());

        assertThat(this.blobs.release("file-revision", owner)).isTrue();
        this.collector.collect();

        assertThat(this.blobs.find(blob.hash())).as("still in its grace period").isPresent();
        assertThat(this.store.contains(blob.hash())).isTrue();
    }

    @Test
    @DisplayName("collects bytes without a row that a crash left once they are old, and keeps recent ones")
    void collectsOrphanedBytes() throws IOException {
        final BlobService.Blob orphan = this.blobs.store(new ByteArrayInputStream(text("orphan " + UUID.randomUUID())));
        final BlobService.Blob fresh = this.blobs.store(new ByteArrayInputStream(text("fresh " + UUID.randomUUID())));
        this.jdbc.sql("delete from blob where hash in (:a, :b)").param("a", orphan.hash().hex())
                .param("b", fresh.hash().hex()).update();
        final Path file = this.store.pathOf(orphan.hash());
        Files.setLastModifiedTime(file, FileTime.from(LONG_AGO));

        final BlobCollector.Collected collected = this.collector.collect();

        assertThat(collected.orphans()).isGreaterThanOrEqualTo(1);
        assertThat(file).doesNotExist();
        assertThat(this.store.contains(fresh.hash())).isTrue();
        final BlobService.Blob healed = this.blobs.store(new ByteArrayInputStream(text("x")));
        this.jdbc.sql("delete from blob where hash = :hash").param("hash", healed.hash().hex()).update();
        assertThat(this.blobs.store(new ByteArrayInputStream(text("x")))).isEqualTo(healed);
        assertThat(this.blobs.find(healed.hash())).isPresent();
    }

    @Test
    @DisplayName("uploads of the same new bytes at once all succeed and leave one row with its bytes")
    void storesTheSameBytesConcurrently() throws Exception {
        final byte[] bytes = text("concurrent " + UUID.randomUUID());
        final int uploads = 8;
        final ExecutorService pool = Executors.newFixedThreadPool(uploads);
        try {
            final CountDownLatch start = new CountDownLatch(1);
            final List<Future<BlobService.Blob>> stored = new ArrayList<>();
            for (int upload = 0; upload < uploads; upload++) {
                stored.add(pool.submit(() -> {
                    assertThat(start.await(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
                    return this.blobs.store(new ByteArrayInputStream(bytes));
                }));
            }
            start.countDown();
            final Set<BlobHash> hashes = new HashSet<>();
            for (final Future<BlobService.Blob> each : stored) {
                hashes.add(each.get(Patience.seconds(60), TimeUnit.SECONDS).hash());
            }

            assertThat(hashes).hasSize(1);
            final BlobHash hash = hashes.iterator().next();
            assertThat(this.jdbc.sql("select count(*) from blob where hash = :hash").param("hash", hash.hex())
                    .query(Integer.class).single()).isEqualTo(1);
            assertThat(this.store.contains(hash)).isTrue();
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    @DisplayName("putting old unused content to use while the collector runs never leaves a use without its bytes")
    void usesWhileCollecting() throws Exception {
        final ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (int round = 0; round < 10; round++) {
                final BlobService.Blob blob = this.blobs.store(new ByteArrayInputStream(text("race " + round + " "
                        + UUID.randomUUID())));
                this.age(blob.hash());
                final UUID owner = UUID.randomUUID();
                final CountDownLatch start = new CountDownLatch(1);
                final Future<?> collecting = pool.submit(() -> {
                    assertThat(start.await(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
                    return this.collector.collect();
                });
                final Future<?> using = pool.submit(() -> {
                    assertThat(start.await(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
                    this.blobs.use(this.project, "file-revision", owner, blob.hash());
                    return null;
                });
                start.countDown();
                collecting.get(Patience.seconds(60), TimeUnit.SECONDS);
                try {
                    using.get(Patience.seconds(60), TimeUnit.SECONDS);
                } catch (final ExecutionException lost) {
                    assertThat(lost.getCause()).isInstanceOfAny(IllegalArgumentException.class,
                            DataAccessException.class);
                }

                final boolean used = this.jdbc.sql("select count(*) from blob_use where owner_id = :owner")
                        .param("owner", owner).query(Integer.class).single() > 0;
                if (used) {
                    assertThat(this.blobs.find(blob.hash())).as("round %d", round).isPresent();
                    assertThat(this.store.contains(blob.hash())).as("round %d", round).isTrue();
                }
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
        }
    }

    /**
     * Moves the time content was last stored to long ago, past any grace period.
     *
     * @param hash the content
     */
    private void age(@NotNull final BlobHash hash) {
        this.jdbc.sql("update blob set touched_at = :then where hash = :hash")
                .param("then", OffsetDateTime.ofInstant(LONG_AGO, ZoneOffset.UTC)).param("hash", hash.hex()).update();
    }

    /**
     * Reads a project's id from its location.
     *
     * @param location the location, ending in the id
     * @return the id
     */
    @NotNull
    private static UUID projectId(@NotNull final String location) {
        return UUID.fromString(location.substring(location.lastIndexOf('/') + 1));
    }

    /**
     * Encodes text as UTF-8.
     *
     * @param text the text
     * @return the bytes
     */
    @NotNull
    private static byte[] text(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
