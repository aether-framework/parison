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

package de.splatgames.parison.server.content.live.service;

import de.splatgames.parison.server.common.concurrent.GracefulStop;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * The live channel's scheduler in a running server: the system clock and two daemon threads.
 *
 * <p>Two threads run the timing tasks (presence, closes, the sweep), and one more thread runs the work that waits for
 * the database (access checks, overviews), so presence and backpressure never wait behind a query. A task that
 * throws is logged and does not stop later tasks. {@link #close()} stops the threads and drops every task not yet
 * started; it is idempotent.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SystemLiveScheduler implements LiveScheduler, AutoCloseable {

    /**
     * Where failed tasks are reported.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(SystemLiveScheduler.class);

    /**
     * The clock.
     */
    @NotNull
    private final Clock clock;

    /**
     * The threads.
     */
    @NotNull
    private final ScheduledThreadPoolExecutor executor;

    /**
     * The thread of the database work, one task after the other.
     */
    @NotNull
    private final ThreadPoolExecutor worker;

    /**
     * Creates the scheduler and starts its threads.
     *
     * @param clock the clock
     * @throws NullPointerException if {@code clock} is {@code null}
     */
    public SystemLiveScheduler(@NotNull final Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
        final AtomicInteger count = new AtomicInteger();
        this.executor = new ScheduledThreadPoolExecutor(2, task -> {
            final Thread thread = new Thread(task, "parison-live-" + count.incrementAndGet());
            thread.setDaemon(true);
            return thread;
        });
        this.executor.setRemoveOnCancelPolicy(true);
        this.executor.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
        this.worker = new ThreadPoolExecutor(1, 1, 0L, TimeUnit.MILLISECONDS, new LinkedBlockingQueue<>(), task -> {
            final Thread thread = new Thread(task, "parison-live-work");
            thread.setDaemon(true);
            return thread;
        });
    }

    /**
     * Returns the instant of the system clock.
     *
     * @return the instant
     */
    @NotNull
    @Override
    public Instant now() {
        return this.clock.instant();
    }

    /**
     * Runs a task once on one of the two threads after a delay; after {@link #close()} the task is dropped.
     *
     * @param task  the task
     * @param delay the delay; zero or negative runs it as soon as a thread is free
     * @return a function that cancels the task if it has not started yet
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public Runnable schedule(@NotNull final Runnable task, @NotNull final Duration delay) {
        Objects.requireNonNull(task, "task");
        Objects.requireNonNull(delay, "delay");
        if (this.executor.isShutdown()) {
            return () -> {
                // Nothing was scheduled, so there is nothing to cancel.
            };
        }
        final ScheduledFuture<?> future = this.executor.schedule(() -> {
            try {
                task.run();
            } catch (final RuntimeException exception) {
                LOG.warn("A task of the live channel failed", exception);
            }
        }, Math.max(0L, delay.toNanos()), TimeUnit.NANOSECONDS);
        return () -> future.cancel(false);
    }

    /**
     * Runs a task on the thread of the database work; after {@link #close()} the task is dropped.
     *
     * @param task the task
     * @throws NullPointerException if {@code task} is {@code null}
     */
    @Override
    public void work(@NotNull final Runnable task) {
        Objects.requireNonNull(task, "task");
        if (this.worker.isShutdown()) {
            return;
        }
        try {
            this.worker.execute(() -> {
                try {
                    task.run();
                } catch (final RuntimeException exception) {
                    LOG.warn("A database task of the live channel failed", exception);
                }
            });
        } catch (final RejectedExecutionException exception) {
            LOG.debug("A database task of the live channel came after the close", exception);
        }
    }

    /**
     * Stops the threads; tasks not yet started never run, and a database task under way finishes, because an
     * interrupt inside a database read would break the database file for every request.
     */
    @Override
    public void close() {
        GracefulStop.stop(this.executor, "timer of the live channel");
        GracefulStop.stop(this.worker, "database task of the live channel");
    }
}
