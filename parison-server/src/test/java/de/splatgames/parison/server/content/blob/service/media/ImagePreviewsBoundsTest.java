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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.common.files.DataDirectory;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.blob.service.BlobHash;
import de.splatgames.parison.server.content.blob.service.BlobService;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import javax.imageio.ImageReader;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * Bounds the decoding of previews in time and in decoders, and keeps only verdicts on the content, never a failure
 * that may pass, with a decoder the test controls.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ImagePreviewsBoundsTest {

    /**
     * The bytes a working decoder answers with; a few bytes, smaller than the image.
     */
    private static final byte[] PNG = {1, 2, 3};

    /**
     * The image every test asks for: a still PNG larger than a preview.
     */
    private static final BlobService.Blob IMAGE = new BlobService.Blob(new BlobHash("ab".repeat(32)), 10_000,
            MediaInfo.image("image/png", 300, 200, 1));

    /**
     * The data directory of the preview store.
     */
    @TempDir
    private Path data;

    /**
     * The store the previews are kept in.
     */
    private PreviewStore store;

    /**
     * Opens the gate of a blocked decoder.
     */
    private final CountDownLatch gate = new CountDownLatch(1);

    /**
     * Runs requests that must not block the test thread.
     */
    private final ExecutorService requests = Executors.newFixedThreadPool(2);

    @BeforeEach
    void createStore() {
        this.store = new PreviewStore(new DataDirectory(this.data.toString()));
    }

    @AfterEach
    void openTheGate() {
        this.gate.countDown();
        this.requests.shutdownNow();
    }

    @Test
    @DisplayName("a decoding past the timeout is answered with 503, kept nowhere, and holds its decoder until it stops")
    void boundsTheDecodingInTime() throws Exception {
        final AtomicBoolean interrupted = new AtomicBoolean();
        final AtomicInteger calls = new AtomicInteger();
        final ImageReader reader = mock(ImageReader.class);
        final ImagePreviews previews = this.previews(Duration.ofMillis(300), Duration.ofMillis(100),
                (blob, size, holder) -> {
                    if (calls.incrementAndGet() <= 2) {
                        holder.set(reader);
                        this.stubborn(interrupted);
                    }
                    return PNG;
                });

        assertBusy(() -> previews.preview(IMAGE, 64));
        assertBusy(() -> previews.preview(IMAGE, 64));
        assertThat(this.store.find(IMAGE.hash(), 64)).as("a timeout is no verdict").isEmpty();
        verify(reader, times(2).description("the timed-out decodings were asked to stop through their reader"))
                .abort();
        assertThat(interrupted).as("a decoder thread is never interrupted, which would close the channels it reads")
                .isFalse();

        assertBusy(() -> previews.preview(IMAGE, 64));
        assertThat(calls).as("both decoders still run, so a third request decodes nothing").hasValue(2);

        this.gate.countDown();
        final ImagePreviews.Preview made = this.eventually(previews);
        assertThat(made.file()).isNotNull();
        assertThat(this.store.find(IMAGE.hash(), 64).orElseThrow().kind()).isEqualTo(PreviewStore.Kind.PREVIEW);
    }

    @Test
    @DisplayName("an error reading the bytes and a lack of memory are answered with 503 and tried again next time")
    void keepsNoTransientFailure() {
        final AtomicInteger calls = new AtomicInteger();
        final ImagePreviews previews = this.previews(Patience.of(Duration.ofSeconds(5)),
                Patience.of(Duration.ofSeconds(5)),
                (blob, size, holder) -> switch (calls.incrementAndGet()) {
                    case 1 -> throw new IOException("the disk hiccupped");
                    case 2 -> throw new OutOfMemoryError("test");
                    default -> PNG;
                });

        assertBusy(() -> previews.preview(IMAGE, 64));
        assertBusy(() -> previews.preview(IMAGE, 64));
        assertThat(this.store.find(IMAGE.hash(), 64)).isEmpty();

        assertThat(previews.preview(IMAGE, 64).orElseThrow().file()).isNotNull();
        assertThat(calls).hasValue(3);
    }

    @Test
    @DisplayName("content the decoder cannot read is marked once and never decoded again")
    void keepsTheVerdictOnTheContent() {
        final AtomicInteger calls = new AtomicInteger();
        final ImagePreviews previews = this.previews(Patience.of(Duration.ofSeconds(5)),
                Patience.of(Duration.ofSeconds(5)),
                (blob, size, holder) -> {
                    calls.incrementAndGet();
                    throw new ImagePreviews.Undecodable("broken on purpose");
                });

        assertThat(previews.preview(IMAGE, 64)).isEmpty();
        assertThat(previews.preview(IMAGE, 64)).isEmpty();

        assertThat(calls).hasValue(1);
        assertThat(this.store.find(IMAGE.hash(), 64).orElseThrow().kind()).isEqualTo(PreviewStore.Kind.FAILED);
        assertThat(previews.peek(IMAGE, 64).state()).isEqualTo(ImagePreviews.State.NONE);
    }

    @Test
    @DisplayName("a peek never decodes: what is not made yet is pending")
    void peeksWithoutDecoding() {
        final AtomicInteger calls = new AtomicInteger();
        final ImagePreviews previews = this.previews(Patience.of(Duration.ofSeconds(5)),
                Patience.of(Duration.ofSeconds(5)),
                (blob, size, holder) -> {
                    calls.incrementAndGet();
                    return PNG;
                });

        assertThat(previews.peek(IMAGE, 64).state()).isEqualTo(ImagePreviews.State.PENDING);
        assertThat(calls).hasValue(0);
        previews.preview(IMAGE, 64);
        assertThat(previews.peek(IMAGE, 64).state()).isEqualTo(ImagePreviews.State.READY);
        assertThat(previews.peek(IMAGE, 256).state()).isEqualTo(ImagePreviews.State.PENDING);
    }

    @Test
    @DisplayName("a request interrupted while it waits for its decoding is answered with 503 and stays interrupted")
    void answersAnInterruptedRequest() throws Exception {
        final AtomicBoolean interrupted = new AtomicBoolean();
        final CountDownLatch started = new CountDownLatch(1);
        final ImagePreviews previews = this.previews(Duration.ofSeconds(5), Duration.ofSeconds(30),
                (blob, size, holder) -> {
                    started.countDown();
                    this.stubborn(interrupted);
                    return PNG;
                });
        final AtomicBoolean stillInterrupted = new AtomicBoolean();
        final Future<Throwable> request = this.requests.submit(() -> {
            try {
                previews.preview(IMAGE, 64);
                return null;
            } catch (final ApiException refusal) {
                stillInterrupted.set(Thread.currentThread().isInterrupted());
                return refusal;
            }
        });
        assertThat(started.await(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();

        request.cancel(true);
        this.requests.shutdown();
        assertThat(this.requests.awaitTermination(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();

        assertThat(stillInterrupted).isTrue();
        assertThat(this.store.find(IMAGE.hash(), 64)).isEmpty();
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

    /**
     * Blocks like a decoder that does not react to being stopped, until the gate opens, at most 20 seconds.
     *
     * @param interrupted set when the decoding was interrupted
     * @throws IOException if the gate did not open in time
     */
    private void stubborn(@NotNull final AtomicBoolean interrupted) throws IOException {
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(Patience.seconds(20));
        while (System.nanoTime() < end) {
            try {
                if (this.gate.await(20, TimeUnit.MILLISECONDS)) {
                    return;
                }
            } catch (final InterruptedException exception) {
                interrupted.set(true);
            }
        }
        throw new IOException("The test never opened the gate");
    }

    /**
     * Asks for the preview until a decoder is free again, at most 10 seconds.
     *
     * @param previews the service
     * @return the preview
     */
    @NotNull
    private ImagePreviews.Preview eventually(@NotNull final ImagePreviews previews) {
        final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(Patience.seconds(10));
        while (true) {
            try {
                return previews.preview(IMAGE, 64).orElseThrow();
            } catch (final ApiException busy) {
                if (System.nanoTime() > end) {
                    throw busy;
                }
            }
        }
    }

    /**
     * Checks that a call is refused with 503.
     *
     * @param call the call
     */
    private static void assertBusy(@NotNull final Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(ApiException.class,
                refusal -> assertThat(refusal.status().value()).isEqualTo(503));
    }
}
