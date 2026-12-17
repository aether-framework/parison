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
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;

/**
 * The system clock in UTC, ticking in whole microseconds, that a test can step back and forward as time
 * synchronization steps a machine's wall clock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SteppingClock extends Clock {

    /**
     * The clock the offset applies to.
     */
    @NotNull
    private final Clock system = Clock.tick(Clock.systemUTC(), Duration.ofNanos(1_000));

    /**
     * How far the clock is set from the system clock.
     */
    @NotNull
    private final AtomicReference<Duration> offset = new AtomicReference<>(Duration.ZERO);

    /**
     * Creates a clock that tells the system time.
     */
    public SteppingClock() {
    }

    /**
     * Sets the clock a distance away from the system time, negative to step it back.
     *
     * @param distance the distance from the system time
     * @throws NullPointerException if {@code distance} is {@code null}
     */
    public void set(@NotNull final Duration distance) {
        this.offset.set(Objects.requireNonNull(distance, "distance"));
    }

    /**
     * Returns the zone, UTC.
     *
     * @return the zone
     */
    @NotNull
    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    /**
     * Returns this clock: the tests only need UTC.
     *
     * @param zone the zone, ignored
     * @return this clock
     * @throws NullPointerException if {@code zone} is {@code null}
     */
    @NotNull
    @Override
    public Clock withZone(@NotNull final ZoneId zone) {
        Objects.requireNonNull(zone, "zone");
        return this;
    }

    /**
     * Returns the system time moved by the offset.
     *
     * @return the instant
     */
    @NotNull
    @Override
    public Instant instant() {
        return this.system.instant().plus(this.offset.get());
    }
}
