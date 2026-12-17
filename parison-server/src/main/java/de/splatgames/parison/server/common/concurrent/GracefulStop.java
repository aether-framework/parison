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

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Stops an executor without interrupting its threads: tasks that have not started are dropped and their futures
 * cancelled, delayed and periodic
 * tasks never run again, and the task under way finishes, waited for within a bound.
 *
 * <p>{@link ExecutorService#shutdownNow()} interrupts the running task, and a task interrupted inside a database read
 * closes the database file's channel for the whole server. This class is what every executor whose tasks may reach
 * the database uses instead when the server stops.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class GracefulStop {

    /**
     * How long a stop waits for the task under way by default.
     */
    @NotNull
    public static final Duration DEFAULT_WAIT = Duration.ofSeconds(5);

    /**
     * Logs a task that outlived the wait.
     */
    private static final Logger LOG = LoggerFactory.getLogger(GracefulStop.class);

    /**
     * Not instantiable.
     */
    private GracefulStop() {
    }

    /**
     * Stops an executor, waiting at most {@link #DEFAULT_WAIT} for the task under way.
     *
     * @param executor the executor
     * @param name     what the executor does, for the log
     * @return {@code true} if the executor ended within the wait
     * @throws NullPointerException if an argument is {@code null}
     */
    public static boolean stop(@NotNull final ExecutorService executor, @NotNull final String name) {
        return stop(executor, name, DEFAULT_WAIT);
    }

    /**
     * Stops an executor without interrupting it: drops the queued tasks, keeps delayed and periodic tasks from
     * running again, lets the task under way finish and waits for it at most {@code wait}. A task still running after
     * the wait is logged and left to end on its own; its thread is never interrupted. A thread that calls this and is
     * interrupted while it waits stops waiting and keeps its interrupt.
     *
     * @param executor the executor
     * @param name     what the executor does, for the log
     * @param wait     how long to wait for the task under way, not negative
     * @return {@code true} if the executor ended within the wait
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code wait} is negative
     */
    public static boolean stop(@NotNull final ExecutorService executor,
                               @NotNull final String name,
                               @NotNull final Duration wait) {
        Objects.requireNonNull(executor, "executor");
        Objects.requireNonNull(name, "name");
        if (Objects.requireNonNull(wait, "wait").isNegative()) {
            throw new IllegalArgumentException("A stop waits for no negative time, not " + wait);
        }
        if (executor instanceof final ScheduledThreadPoolExecutor scheduled) {
            scheduled.setExecuteExistingDelayedTasksAfterShutdownPolicy(false);
            scheduled.setContinueExistingPeriodicTasksAfterShutdownPolicy(false);
        }
        if (executor instanceof final ThreadPoolExecutor pool) {
            final List<Runnable> dropped = new ArrayList<>();
            pool.getQueue().drainTo(dropped);
            for (final Runnable task : dropped) {
                // A dropped task's future ends as cancelled, so nobody waits for it forever.
                if (task instanceof final Future<?> future) {
                    future.cancel(false);
                }
            }
        }
        executor.shutdown();
        try {
            if (executor.awaitTermination(wait.toMillis(), TimeUnit.MILLISECONDS)) {
                return true;
            }
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
        }
        LOG.warn("The {} did not finish within {} ms while the server stops; it is left to end on its own and is not "
                + "interrupted, so it cannot break the database", name, wait.toMillis());
        return false;
    }
}
