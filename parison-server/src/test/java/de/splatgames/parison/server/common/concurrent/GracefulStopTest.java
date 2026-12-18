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

package de.splatgames.parison.server.common.concurrent;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.testing.Patience;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Stopping an executor never interrupts the task under way, drops what has not started and waits within its bound.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GracefulStopTest {

    @Test
    @DisplayName("the task under way finishes uninterrupted, queued tasks are cancelled, delayed ones never run")
    void stopsWithoutInterrupting() throws Exception {
        final ScheduledThreadPoolExecutor executor = new ScheduledThreadPoolExecutor(1);
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicBoolean interrupted = new AtomicBoolean();
        final AtomicBoolean delayedRan = new AtomicBoolean();
        final Future<?> running = executor.submit(() -> {
            started.countDown();
            final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(Patience.seconds(10));
            while (release.getCount() > 0 && System.nanoTime() < end) {
                if (Thread.currentThread().isInterrupted()) {
                    interrupted.set(true);
                }
                Thread.onSpinWait();
            }
        });
        final Future<?> queued = executor.submit(() -> {
            // Never starts.
        });
        final ScheduledFuture<?> delayed = executor.schedule(() -> delayedRan.set(true), 50, TimeUnit.MILLISECONDS);
        assertThat(started.await(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();

        final ExecutorService stopper = Executors.newSingleThreadExecutor();
        try {
            final Future<Boolean> stopped = stopper.submit(() -> GracefulStop.stop(executor, "test",
                    Patience.of(Duration.ofSeconds(10))));
            final long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(Patience.seconds(10));
            while (!executor.isShutdown() && System.nanoTime() < end) {
                Thread.onSpinWait();
            }
            release.countDown();
            assertThat(stopped.get(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();
        } finally {
            release.countDown();
            stopper.shutdown();
            assertThat(stopper.awaitTermination(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();
        }

        running.get(Patience.seconds(1), TimeUnit.SECONDS);
        assertThat(interrupted).as("the running task was never interrupted").isFalse();
        assertThat(queued.isCancelled()).as("a queued task's future ends as cancelled").isTrue();
        assertThat(delayed.isCancelled() || delayed.isDone()).isTrue();
        assertThat(delayedRan).as("a delayed task never runs after the stop").isFalse();
    }

    @Test
    @DisplayName("a task that outlives the wait is left running, uninterrupted, and the stop says so")
    void leavesALateTaskRunning() throws Exception {
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch release = new CountDownLatch(1);
        final AtomicBoolean interrupted = new AtomicBoolean();
        final Future<?> late = executor.submit(() -> {
            started.countDown();
            try {
                if (!release.await(Patience.seconds(10), TimeUnit.SECONDS)) {
                    throw new IllegalStateException("never released");
                }
            } catch (final InterruptedException exception) {
                interrupted.set(true);
            }
        });
        assertThat(started.await(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();

        assertThat(GracefulStop.stop(executor, "test", Duration.ofMillis(50))).isFalse();
        assertThat(executor.isTerminated()).isFalse();
        release.countDown();
        assertThat(executor.awaitTermination(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();
        late.get(Patience.seconds(1), TimeUnit.SECONDS);
        assertThat(interrupted).isFalse();
    }

    @Test
    @DisplayName("a negative wait is refused")
    void refusesANegativeWait() {
        final ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            assertThatThrownBy(() -> GracefulStop.stop(executor, "test", Duration.ofMillis(-1)))
                    .isInstanceOf(IllegalArgumentException.class);
        } finally {
            executor.shutdown();
        }
    }
}
