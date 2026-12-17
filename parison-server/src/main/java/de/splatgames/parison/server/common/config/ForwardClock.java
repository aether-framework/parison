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

package de.splatgames.parison.server.common.config;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;

/**
 * A clock that only goes forward: every instant it returns lies after every instant it returned before.
 *
 * <p>The wall clock of a machine is set by time synchronization, and a synchronization may step it back. Measured in
 * the development container, the system clock stepped back by 1.38 seconds while the monotonic clock moved on by 5
 * milliseconds. The server compares times it took at different moments: whether an account is newer than the version
 * of a module the server runs, whether a time to restore lies in the future. A step back makes a later time compare
 * as an earlier one, and the server would tell a new person old news or refuse a restore to a time it gave out
 * itself. While the underlying clock is behind, or still on the instant this clock returned last, this clock moves
 * one microsecond past the latest instant it returned, the precision databases store; once the underlying clock
 * catches up it follows it again. The times one server takes are distinct and in the order it took them: holding
 * still instead would give two saves in a row the same time, and the server tells changes apart by their time.
 *
 * <p>The clock is thread-safe: concurrent calls never return the same time or one below a time returned before. Two
 * forward clocks are equal only when they are the same object, since each keeps an order of its own.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TimeConfiguration
 */
public final class ForwardClock extends Clock {

    /**
     * How far the clock moves past the latest instant while the base clock is not past it.
     */
    @NotNull
    private static final Duration STEP = Duration.ofNanos(1_000);

    /**
     * The clock that tells the time, which may step back.
     */
    @NotNull
    private final Clock base;

    /**
     * The latest instant returned, shared with every copy in another zone.
     */
    @NotNull
    private final AtomicReference<Instant> latest;

    /**
     * Creates a clock that never goes back behind a base clock.
     *
     * @param base the clock that tells the time
     * @throws NullPointerException if {@code base} is {@code null}
     */
    public ForwardClock(@NotNull final Clock base) {
        this(Objects.requireNonNull(base, "base"), new AtomicReference<>(Instant.MIN));
    }

    /**
     * Creates a clock over a base clock that shares the latest instant with another.
     *
     * @param base   the clock that tells the time
     * @param latest the latest instant returned
     */
    private ForwardClock(@NotNull final Clock base, @NotNull final AtomicReference<Instant> latest) {
        this.base = base;
        this.latest = latest;
    }

    /**
     * Returns the zone of the base clock.
     *
     * @return the zone
     */
    @NotNull
    @Override
    public ZoneId getZone() {
        return this.base.getZone();
    }

    /**
     * Returns a clock in another zone that shares the order of this one.
     *
     * @param zone the zone
     * @return the clock
     * @throws NullPointerException if {@code zone} is {@code null}
     */
    @NotNull
    @Override
    public Clock withZone(@NotNull final ZoneId zone) {
        Objects.requireNonNull(zone, "zone");
        return zone.equals(this.base.getZone()) ? this : new ForwardClock(this.base.withZone(zone), this.latest);
    }

    /**
     * Returns the time of the base clock, or a microsecond past the latest time returned if the base clock is not
     * past it.
     *
     * @return the instant
     */
    @NotNull
    @Override
    public Instant instant() {
        final Instant now = this.base.instant();
        return this.latest.accumulateAndGet(now, (before, current) -> current.isAfter(before) ? current
                : before.plus(STEP));
    }

    /**
     * Describes the clock by its base clock.
     *
     * @return the description
     */
    @NotNull
    @Override
    public String toString() {
        return "ForwardClock[" + this.base + "]";
    }
}
