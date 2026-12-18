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
package de.splatgames.parison.module.api.testing;

import java.time.Duration;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Decides how long a test waits before it gives up: its own limit on a developer's machine, many times that on CI.
 *
 * <p>A time limit in a test exists to end a test that hangs. A CI runner has few cores and shares them, so a healthy
 * test can take many times as long there as on a developer's machine. Every limit of a test goes through this class,
 * the one place that decides how much longer CI waits:
 *
 * <pre>{@code
 * assertThat(started.await(Patience.seconds(10), TimeUnit.SECONDS)).isTrue();
 * }</pre>
 *
 * <p>The environment variable {@code CI}, which every common CI service sets to {@code true}, chooses: unset, empty or
 * {@code false} leaves each limit as it is. On CI a limit is twenty times as long, and at most ten minutes longer. A
 * longer limit stays longer than a shorter one, so a wait inside a test still ends before the test around it does.
 *
 * <p>Only a limit that a healthy test never reaches belongs here. A wait that a test means to run out, such as
 * "nothing arrives within 300 ms", stays a plain number.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Patience {

    /**
     * How many times as long CI waits, as far as {@link #MOST_EXTRA} allows.
     */
    private static final int FACTOR = 20;

    /**
     * The most that CI waits on top of a limit, so that a hanging test ends before its job does.
     */
    private static final Duration MOST_EXTRA = Duration.ofMinutes(10);

    /**
     * Whether this process runs on CI.
     */
    private static final boolean CI = isCi(System.getenv("CI"));

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private Patience() {
    }

    /**
     * Returns the limit to use for a wait that ends a hanging test.
     *
     * @param limit how long to wait on a developer's machine, not negative
     * @return how long to wait in this process; never shorter than {@code limit}
     * @throws NullPointerException     if {@code limit} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    @NotNull
    public static Duration of(@NotNull final Duration limit) {
        return limit(limit, CI);
    }

    /**
     * Returns the limit in seconds to use for a wait that ends a hanging test.
     *
     * @param limit how many seconds to wait on a developer's machine, not negative
     * @return how many seconds to wait in this process; never fewer than {@code limit}
     * @throws IllegalArgumentException if {@code limit} is negative
     * @see #of(Duration)
     */
    public static long seconds(final long limit) {
        return of(Duration.ofSeconds(limit)).toSeconds();
    }

    /**
     * Returns whether a value of the environment variable {@code CI} says that the process runs on CI.
     *
     * @param value the value, or {@code null} if the variable is not set
     * @return {@code false} for {@code null}, an empty value and {@code false} in any case; {@code true} otherwise
     */
    static boolean isCi(@Nullable final String value) {
        return value != null && !value.isEmpty() && !"false".equals(value.toLowerCase(Locale.ROOT));
    }

    /**
     * Returns the limit to use on CI or elsewhere.
     *
     * @param limit how long to wait on a developer's machine, not negative
     * @param ci    whether the process runs on CI
     * @return {@code limit} elsewhere; on CI twenty times as long, and at most ten minutes longer
     * @throws NullPointerException     if {@code limit} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is negative
     */
    @NotNull
    static Duration limit(@NotNull final Duration limit, final boolean ci) {
        Objects.requireNonNull(limit, "limit");
        if (limit.isNegative()) {
            throw new IllegalArgumentException("limit must not be negative, but is " + limit);
        }
        if (!ci) {
            return limit;
        }
        final Duration scaled = limit.multipliedBy(FACTOR);
        final Duration most = limit.plus(MOST_EXTRA);
        return scaled.compareTo(most) < 0 ? scaled : most;
    }
}
