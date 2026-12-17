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
package de.splatgames.parison.server.content.document.following;

import jakarta.annotation.PreDestroy;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Calls the code of modules that follow content on threads of its own, so a caller never waits longer than it wants.
 *
 * <p>Java cannot stop code that does not want to stop. A call that is overdue is interrupted and left behind: its
 * result is never looked at, and it holds neither a lock nor a connection, since it is given everything it needs and
 * the database is only used by the caller. It may keep a thread and a processor busy until it ends. So that such
 * calls do not pile up, no further call of the same key is made while one that was left behind still runs; a hanging
 * follower costs one thread per project and following type, or a few if several saves ran into it at the same moment.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
class FollowerCalls {

    /**
     * How long an idle thread is kept.
     */
    private static final int KEEP_SECONDS = 30;

    /**
     * The threads the calls run on.
     */
    @NotNull
    private final ExecutorService threads;

    /**
     * How many calls that were left behind still run, by key.
     */
    @NotNull
    private final Map<String, Integer> left = new HashMap<>();

    /**
     * Creates the component.
     */
    FollowerCalls() {
        this.threads = new ThreadPoolExecutor(0, Integer.MAX_VALUE, KEEP_SECONDS, TimeUnit.SECONDS,
                new SynchronousQueue<>(), Thread.ofPlatform().daemon().name("content-follower-", 0).factory());
    }

    /**
     * Calls a module's code and waits for its result until a point in time.
     *
     * @param <R>      what it returns
     * @param key      what the call is for; while one that was left behind runs, no other of its key is made
     * @param deadline until when to wait, as {@link System#nanoTime()} counts
     * @param work     the call; it uses neither the transaction nor the session of the caller
     * @return what it returned
     * @throws Overdue          if it did not return in time or was not made
     * @throws RuntimeException what the call threw
     */
    @NotNull
    <R> R call(@NotNull final String key, final long deadline, @NotNull final Supplier<R> work) throws Overdue {
        final long time = deadline - System.nanoTime();
        if (time <= 0) {
            throw new Overdue("No time is left for " + key, false);
        }
        synchronized (this) {
            if (this.left.containsKey(key)) {
                throw new Overdue("An earlier call for " + key + " still runs", false);
            }
        }
        final Call<R> call = new Call<>(key, work);
        try {
            this.threads.execute(call);
        } catch (final RejectedExecutionException stopping) {
            throw new Overdue("The server is stopping", false);
        }
        try {
            return Objects.requireNonNull(call.result.get(time, TimeUnit.NANOSECONDS), "result");
        } catch (final TimeoutException late) {
            this.leave(call);
            throw new Overdue("The call for " + key + " did not return in time", true);
        } catch (final InterruptedException stopped) {
            this.leave(call);
            Thread.currentThread().interrupt();
            throw new Overdue("The thread that waits for " + key + " was interrupted", true);
        } catch (final ExecutionException failed) {
            if (failed.getCause() instanceof final Error error) {
                throw error;
            }
            throw (RuntimeException) failed.getCause();
        }
    }

    /**
     * Stops the threads; calls that were left behind end with the server.
     */
    @PreDestroy
    void close() {
        this.threads.shutdownNow();
    }

    /**
     * Leaves a call behind that did not return in time.
     *
     * @param call the call
     */
    private synchronized void leave(@NotNull final Call<?> call) {
        if (call.ended) {
            return;
        }
        call.left = true;
        this.left.merge(call.key, 1, Integer::sum);
        if (call.thread != null) {
            call.thread.interrupt();
        }
    }

    /**
     * Notes that a call begins on the current thread.
     *
     * @param call the call
     * @return whether somebody still waits for it
     */
    private synchronized boolean begin(@NotNull final Call<?> call) {
        call.thread = Thread.currentThread();
        return !call.left;
    }

    /**
     * Notes that a call ended.
     *
     * @param call the call
     */
    private synchronized void end(@NotNull final Call<?> call) {
        call.ended = true;
        if (call.left) {
            this.left.computeIfPresent(call.key, (key, count) -> count == 1 ? null : count - 1);
        }
    }

    /**
     * One call; its state is guarded by the component.
     *
     * @param <R> what it returns
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class Call<R> implements Runnable {

        /**
         * What the call is for.
         */
        @NotNull
        private final String key;

        /**
         * The module's code.
         */
        @NotNull
        private final Supplier<R> work;

        /**
         * The class loader of the caller.
         */
        @NotNull
        private final ClassLoader loader = Thread.currentThread().getContextClassLoader();

        /**
         * What it returned or threw.
         */
        @NotNull
        private final CompletableFuture<R> result = new CompletableFuture<>();

        /**
         * The thread it runs on, or {@code null} until it begins.
         */
        @Nullable
        private Thread thread;

        /**
         * Whether it ended.
         */
        private boolean ended;

        /**
         * Whether nobody waits for it any more.
         */
        private boolean left;

        /**
         * Creates the call.
         *
         * @param key  what it is for
         * @param work the module's code
         */
        Call(@NotNull final String key, @NotNull final Supplier<R> work) {
            this.key = key;
            this.work = work;
        }

        /**
         * Runs the module's code.
         */
        @Override
        public void run() {
            R returned = null;
            Throwable failure = null;
            try {
                if (FollowerCalls.this.begin(this)) {
                    Thread.currentThread().setContextClassLoader(this.loader);
                    returned = this.work.get();
                }
            } catch (final RuntimeException | Error failed) {
                failure = failed;
            }
            // Ended before the caller hears of it, so its next call is not refused because of this one.
            FollowerCalls.this.end(this);
            if (failure == null) {
                this.result.complete(returned);
            } else {
                this.result.completeExceptionally(failure);
            }
        }
    }
}
