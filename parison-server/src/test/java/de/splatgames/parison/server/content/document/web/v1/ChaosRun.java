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

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.server.testing.HttpTestClient;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One seeded run of a chaos test: its random choices, the log of the operations it made, and the tools the runs share,
 * a bounded burst of concurrent requests and the orders in which such a burst may have taken effect.
 *
 * <p>Every failure a run reports names its scenario, its seed, the step it failed at and every operation up to that
 * step, so the run is repeated by its seed alone. A run belongs to the thread of its test; only {@link #burst} uses
 * further threads, and those never touch the run. Which seeds a chaos test runs comes from {@link #seeds}: a fixed
 * share in an ordinary build, all of them in the long run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ChaosRun {

    /**
     * How long a burst may take before it counts as hanging.
     */
    private static final Duration BOUND = Patience.of(Duration.ofSeconds(30));

    /**
     * What the run tests, for its failure messages.
     */
    @NotNull
    private final String scenario;

    /**
     * The system property that chooses the seeds every chaos test runs: unset, empty or {@code gate} for each test's
     * fixed share, {@code all} for every seed. The build sets it from {@code -Dparison.seeds}.
     */
    @NotNull
    public static final String SEEDS_PROPERTY = "parison.seeds";

    /**
     * The seed all choices of the run derive from.
     */
    private final long seed;

    /**
     * The source of the run's choices.
     */
    @NotNull
    private final Random random;

    /**
     * The operations made so far, each with its outcome.
     */
    @NotNull
    private final List<String> log = new ArrayList<>();

    /**
     * Starts a run.
     *
     * @param scenario what the run tests
     * @param seed     the seed of its choices
     */
    public ChaosRun(@NotNull final String scenario, final long seed) {
        this.scenario = scenario;
        this.seed = seed;
        this.random = new Random(seed);
    }

    /**
     * Returns the seeds a chaos test runs: the first {@code gate} of them in an ordinary build, all of them in the long
     * run ({@code -Dparison.seeds=all}). The share is always the first seeds of the list, so it is the same on every
     * run: a seed that fails in an ordinary build fails again in the next one, and the long run covers it as well.
     *
     * <p>A test names its seeds in a static method that {@code @MethodSource} reads:
     *
     * {@snippet :
     * static LongStream sequentialSeeds() {
     *     return ChaosRun.seeds(2, 1, 2, 3, 5, 8, 13); // 1 and 2 in the gate, all six in the long run
     * }
     * }
     *
     * @param gate  how many of the seeds an ordinary build runs, at least one
     * @param seeds every seed of the test, in the order they run
     * @return the seeds to run
     * @throws IllegalArgumentException if {@code gate} is below one
     * @throws IllegalStateException    if {@value #SEEDS_PROPERTY} is neither unset, empty, {@code gate} nor
     *                                  {@code all}, so that a mistyped long run never passes as one
     */
    @NotNull
    public static LongStream seeds(final int gate, @NotNull final long... seeds) {
        if (gate < 1) {
            throw new IllegalArgumentException("a chaos test runs at least one seed, not " + gate);
        }
        final String run = System.getProperty(SEEDS_PROPERTY, "");
        return switch (run) {
            case "", "gate" -> LongStream.of(seeds).limit(gate);
            case "all" -> LongStream.of(seeds);
            default -> throw new IllegalStateException(
                    SEEDS_PROPERTY + " is \"" + run + "\"; it must be \"gate\" or \"all\"");
        };
    }

    /**
     * Returns a number from zero up to a bound.
     *
     * @param bound the bound, exclusive
     * @return the number
     */
    public int below(final int bound) {
        return this.random.nextInt(bound);
    }

    /**
     * Decides with a probability.
     *
     * @param probability the probability of {@code true}
     * @return the decision
     */
    public boolean chance(final double probability) {
        return this.random.nextDouble() < probability;
    }

    /**
     * Picks one of several values.
     *
     * @param values the values, not empty
     * @param <T>    their type
     * @return the chosen value
     */
    @NotNull
    public <T> T pick(@NotNull final List<T> values) {
        return values.get(this.random.nextInt(values.size()));
    }

    /**
     * Returns the number of the step that comes next.
     *
     * @return the number, starting at one
     */
    public int next() {
        return this.log.size() + 1;
    }

    /**
     * Logs an operation with its outcome.
     *
     * @param operation the operation and what the server answered
     */
    public void step(@NotNull final String operation) {
        this.log.add(this.log.size() + 1 + ". " + operation);
    }

    /**
     * Describes a violation with everything needed to repeat it.
     *
     * @param message what is wrong
     * @return the failure to throw
     */
    @NotNull
    public AssertionError failure(@NotNull final String message) {
        return new AssertionError(this.scenario + ", seed " + this.seed + ", step " + this.log.size() + ": "
                + message + "\nOperations:\n  " + String.join("\n  ", this.log));
    }

    /**
     * Fails the run unless a condition holds.
     *
     * @param holds   the condition
     * @param message describes the violation, asked for only when it happened
     */
    public void require(final boolean holds, @NotNull final Supplier<String> message) {
        if (!holds) {
            throw this.failure(message.get());
        }
    }

    /**
     * Sends a request and fails the run if the server answers with an error of its own.
     *
     * @param client  who sends
     * @param method  the HTTP method
     * @param path    the path
     * @param body    the JSON body, or {@code null}
     * @param headers further headers
     * @return the answer, never a 5xx
     */
    @NotNull
    public HttpTestClient.Answer send(@NotNull final HttpTestClient client,
                                      @NotNull final String method,
                                      @NotNull final String path,
                                      @Nullable final String body,
                                      @NotNull final Map<String, String> headers) {
        final HttpTestClient.Answer answer = client.send(method, path, body, headers);
        this.require(answer.status() < 500, () -> method + " " + path + " " + body + " answered " + answer.status()
                + ": " + answer.body());
        return answer;
    }

    /**
     * Runs tasks at the same moment, each on a thread of its own, and waits for all of them within a bound.
     *
     * <p>The threads start, wait at a latch and are released together, so the tasks really overlap. A task that
     * does not finish within the bound fails the run as a hang.
     *
     * @param tasks the tasks
     * @param <T>   what a task returns
     * @return the results, in the order of the tasks
     */
    @NotNull
    public <T> List<T> burst(@NotNull final List<Callable<T>> tasks) {
        final ExecutorService threads = Executors.newFixedThreadPool(tasks.size());
        try {
            final CountDownLatch ready = new CountDownLatch(tasks.size());
            final CountDownLatch go = new CountDownLatch(1);
            final List<Future<T>> running = new ArrayList<>();
            for (final Callable<T> task : tasks) {
                running.add(threads.submit(() -> {
                    ready.countDown();
                    if (!go.await(BOUND.toMillis(), TimeUnit.MILLISECONDS)) {
                        throw new IllegalStateException("The burst was never released");
                    }
                    return task.call();
                }));
            }
            if (!ready.await(BOUND.toMillis(), TimeUnit.MILLISECONDS)) {
                throw this.failure("The threads of a burst did not start within " + BOUND);
            }
            go.countDown();
            final long deadline = System.nanoTime() + BOUND.toNanos();
            final List<T> results = new ArrayList<>();
            for (final Future<T> future : running) {
                results.add(future.get(Math.max(1L, deadline - System.nanoTime()), TimeUnit.NANOSECONDS));
            }
            return results;
        } catch (final TimeoutException hang) {
            throw this.failure("A request of a burst did not answer within " + BOUND + "; the server hangs");
        } catch (final ExecutionException failed) {
            final AssertionError failure = this.failure("A request of a burst failed: " + failed.getCause());
            failure.initCause(failed.getCause());
            throw failure;
        } catch (final InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while waiting for a burst", interrupted);
        } finally {
            threads.shutdownNow();
        }
    }

    /**
     * Returns every order of some items.
     *
     * @param items the items, a handful at most
     * @param <T>   their type
     * @return the orders
     */
    @NotNull
    public static <T> List<List<T>> orders(@NotNull final List<T> items) {
        if (items.isEmpty()) {
            return List.of(List.of());
        }
        final List<List<T>> orders = new ArrayList<>();
        for (int first = 0; first < items.size(); first++) {
            final List<T> rest = new ArrayList<>(items);
            final T head = rest.remove(first);
            for (final List<T> tail : orders(rest)) {
                final List<T> order = new ArrayList<>();
                order.add(head);
                order.addAll(tail);
                orders.add(order);
            }
        }
        return orders;
    }
}
