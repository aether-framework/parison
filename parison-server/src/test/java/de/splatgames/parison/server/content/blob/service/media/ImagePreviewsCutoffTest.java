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

package de.splatgames.parison.server.content.blob.service.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.common.files.DataDirectory;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.blob.service.BlobHash;
import de.splatgames.parison.server.content.blob.service.BlobService;
import de.splatgames.parison.server.content.document.web.v1.ChaosRun;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.testing.FileDatabase;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.LongStream;
import javax.imageio.ImageReader;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.http.HttpStatus;

/**
 * Decodings that outlive their time while they read an embedded H2 database in a file, opened with the plain
 * {@code file:} file system that a thread interrupt breaks: a decoding is asked to stop through its reader and is never
 * interrupted, so the database keeps every committed write and keeps working.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ImagePreviewsCutoffTest {

    /**
     * The bytes a decoder answers with.
     */
    private static final byte[] PNG = {1, 2, 3};

    /**
     * The image every request asks for.
     */
    private static final BlobService.Blob IMAGE = new BlobService.Blob(new BlobHash("cd".repeat(32)), 10_000,
            MediaInfo.image("image/png", 300, 200, 1));

    /**
     * The directory of the database and the preview store.
     */
    @TempDir
    private Path directory;

    /**
     * The database.
     */
    private FileDatabase database;

    /**
     * The store the previews are kept in.
     */
    private PreviewStore store;

    /**
     * Set when a decoder thread found itself interrupted.
     */
    @NotNull
    private final AtomicBoolean interrupted = new AtomicBoolean();

    /**
     * Opens the database and the store.
     *
     * @throws Exception if they cannot be opened
     */
    @BeforeEach
    void open() throws Exception {
        this.database = new FileDatabase(Files.createDirectories(this.directory.resolve("db")), "file:");
        this.store = new PreviewStore(new DataDirectory(this.directory.resolve("data").toString()));
    }

    /**
     * Closes the database.
     */
    @AfterEach
    void close() {
        this.database.close();
    }

    @Test
    @DisplayName("a decoding reading the database past its time is answered with 503, aborted, never interrupted")
    void abortsADecodingWithoutBreakingTheDatabase() throws Exception {
        final AtomicInteger aborts = new AtomicInteger();
        final ImagePreviews previews = this.previews(Duration.ofSeconds(5), Duration.ofMillis(150),
                (blob, size, holder) -> this.readUntilAborted(holder, aborts, Integer.MAX_VALUE));
        final Set<Long> committed = ConcurrentHashMap.newKeySet();
        final AtomicBoolean running = new AtomicBoolean(true);
        final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
        try {
            final Future<?> writer = pool.submit(() -> this.write(running, committed, 1_000));
            for (int request = 0; request < 2; request++) {
                try {
                    previews.preview(IMAGE, 64);
                    throw new AssertionError("the decoding never ends in time");
                } catch (final ApiException late) {
                    assertThat(late.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                }
            }
            running.set(false);
            writer.get(Patience.seconds(10), TimeUnit.SECONDS);
        } finally {
            running.set(false);
            previews.destroy();
            pool.shutdown();
            assertThat(pool.awaitTermination(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();
        }

        assertThat(aborts).as("each timed-out decoding was asked to stop through its reader").hasValue(2);
        assertThat(this.interrupted).as("a decoder thread is never interrupted").isFalse();
        this.assertIntact(committed);
    }

    @Test
    @DisplayName("stopping the server lets a decoding that reads the database finish instead of interrupting it")
    void stopsWithoutInterruptingADecoding() throws Exception {
        final CountDownLatch reading = new CountDownLatch(1);
        final AtomicBoolean release = new AtomicBoolean();
        final AtomicInteger reads = new AtomicInteger();
        final ImagePreviews previews = this.previews(Duration.ofSeconds(5), Duration.ofSeconds(30),
                (blob, size, holder) -> {
                    final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(Patience.seconds(20));
                    while (!release.get() && System.nanoTime() < end) {
                        this.read();
                        reads.incrementAndGet();
                        reading.countDown();
                    }
                    return PNG;
                });
        final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
        try {
            final Future<?> request = pool.submit(() -> previews.preview(IMAGE, 64));
            assertThat(reading.await(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();
            final Future<?> stopping = pool.submit(previews::destroy);
            final int before = reads.get();
            final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(Patience.seconds(10));
            while (reads.get() < before + 2 && System.nanoTime() < end) {
                Thread.onSpinWait();
            }
            release.set(true);
            stopping.get(Patience.seconds(10), TimeUnit.SECONDS);
            request.get(Patience.seconds(10), TimeUnit.SECONDS);
        } finally {
            release.set(true);
            pool.shutdown();
            assertThat(pool.awaitTermination(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();
        }

        assertThat(this.interrupted).as("a decoder thread is never interrupted").isFalse();
        this.assertIntact(Set.of());
    }

    /**
     * Returns the seeds of the chaos test.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return ChaosRun.seeds(2, 3, 19, 64, 512, 2024, 65537);
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("many decodings with random times and loads beside committing writers never lose a write or break "
            + "the database")
    void keepsTheDatabaseThroughManyCutOffDecodings(final long seed) throws Exception {
        final Random random = new Random(seed);
        final AtomicInteger aborts = new AtomicInteger();
        final ImagePreviews previews = this.previews(Duration.ofMillis(50 + random.nextInt(300)),
                Duration.ofMillis(20 + random.nextInt(200)), (blob, size, holder) ->
                        this.readUntilAborted(holder, aborts, 1 + Math.abs(blob.hash().hex().hashCode() % 12)));
        final Set<Long> committed = ConcurrentHashMap.newKeySet();
        final AtomicBoolean running = new AtomicBoolean(true);
        final ExecutorService pool = Executors.newVirtualThreadPerTaskExecutor();
        try {
            final List<Future<?>> writers = new ArrayList<>();
            for (int writer = 0; writer < 2; writer++) {
                final long base = (writer + 1) * 1_000_000L;
                writers.add(pool.submit(() -> this.write(running, committed, base)));
            }
            final List<Future<?>> requests = new ArrayList<>();
            final int count = 6 + random.nextInt(10);
            for (int request = 0; request < count; request++) {
                final BlobService.Blob image = new BlobService.Blob(new BlobHash(String.format("%064x",
                        random.nextLong() & Long.MAX_VALUE)), 10_000, MediaInfo.image("image/png", 300, 200, 1));
                requests.add(pool.submit(() -> {
                    try {
                        previews.preview(image, 64);
                    } catch (final ApiException refused) {
                        assertThat(refused.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
                    }
                    return null;
                }));
            }
            for (final Future<?> request : requests) {
                request.get(Patience.seconds(30), TimeUnit.SECONDS);
            }
            running.set(false);
            for (final Future<?> writer : writers) {
                writer.get(Patience.seconds(10), TimeUnit.SECONDS);
            }
        } finally {
            running.set(false);
            previews.destroy();
            pool.shutdown();
            assertThat(pool.awaitTermination(Patience.seconds(30), TimeUnit.SECONDS)).as("seed %d", seed).isTrue();
        }

        assertThat(this.interrupted).as("seed %d: a decoder thread is never interrupted", seed).isFalse();
        this.assertIntact(committed);
    }

    /**
     * Reads the database again and again like a slow decoder, until its reader is aborted or the reads are done, at
     * most 20 seconds.
     *
     * @param holder the decoding's reader holder
     * @param aborts counts the aborted readers
     * @param reads  how many reads the decoding needs
     * @return the preview's bytes
     * @throws IOException if the database fails or the decoding was aborted
     */
    @NotNull
    private byte[] readUntilAborted(@NotNull final AtomicReference<ImageReader> holder,
                                    @NotNull final AtomicInteger aborts,
                                    final int reads) throws IOException {
        final AtomicBoolean aborted = new AtomicBoolean();
        final ImageReader reader = mock(ImageReader.class);
        doAnswer(invocation -> {
            aborted.set(true);
            aborts.incrementAndGet();
            return null;
        }).when(reader).abort();
        holder.set(reader);
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(Patience.seconds(20));
        for (int read = 0; read < reads && System.nanoTime() < end; read++) {
            if (aborted.get()) {
                throw new IOException("The decoding was aborted");
            }
            this.read();
        }
        return PNG;
    }

    /**
     * Reads the whole filler table and notes whether the thread was interrupted.
     *
     * @throws IOException if the database fails
     */
    private void read() throws IOException {
        if (Thread.currentThread().isInterrupted()) {
            this.interrupted.set(true);
        }
        try {
            this.database.heavyRead();
        } catch (final SQLException failed) {
            throw new IOException(failed);
        }
        if (Thread.currentThread().isInterrupted()) {
            this.interrupted.set(true);
        }
    }

    /**
     * Commits writes until told to stop, noting each one once it is committed.
     *
     * @param running   cleared to stop
     * @param committed receives the committed ids
     * @param base      the first id
     * @return nothing
     * @throws SQLException if the database fails
     */
    @Nullable
    private Void write(@NotNull final AtomicBoolean running,
                       @NotNull final Set<Long> committed,
                       final long base) throws SQLException {
        long id = base;
        while (running.get()) {
            this.database.commit(id);
            committed.add(id);
            id++;
        }
        return null;
    }

    /**
     * Asserts that the database works and holds every committed write, before and after reopening it.
     *
     * @param committed the committed writes
     * @throws SQLException if the database fails
     */
    private void assertIntact(@NotNull final Set<Long> committed) throws SQLException {
        assertThat(this.database.heavyRead()).isPositive();
        this.database.commit(1L);
        final Set<Long> expected = new HashSet<>(committed);
        expected.add(1L);
        assertThat(this.database.ledger()).containsExactlyInAnyOrderElementsOf(expected);
        this.database.reopen();
        assertThat(this.database.ledger()).as("after reopening").containsExactlyInAnyOrderElementsOf(expected);
    }

    /**
     * Creates the service with a decoder of the test.
     *
     * @param wait    how long a request waits for a decoder
     * @param timeout how long a decoding may take
     * @param decoder the decoder
     * @return the service
     */
    @NotNull
    private ImagePreviews previews(@NotNull final Duration wait,
                                   @NotNull final Duration timeout,
                                   @NotNull final ImagePreviews.Decoder decoder) {
        return new ImagePreviews(mock(BlobService.class), this.store, mock(ServerSettings.class), wait, timeout,
                decoder);
    }
}
