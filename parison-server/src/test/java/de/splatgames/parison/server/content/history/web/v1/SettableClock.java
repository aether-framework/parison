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

package de.splatgames.parison.server.content.history.web.v1;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;

/**
 * A clock that stands still until a test moves it forward, so saves happen at exactly the times a test names.
 *
 * <p>It starts at the current time, cut to microseconds as the database stores it, and only moves forward, so tests
 * that share one server never see time run backwards. It is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class SettableClock extends Clock {

    /**
     * The current time.
     */
    @NotNull
    private final AtomicReference<Instant> now = new AtomicReference<>(Instant.now().truncatedTo(ChronoUnit.MICROS));

    /**
     * Creates the clock at the current time.
     */
    public SettableClock() {
    }

    /**
     * Moves the clock forward.
     *
     * @param amount how far, not negative
     * @return the new time
     * @throws IllegalArgumentException if {@code amount} is negative
     */
    @NotNull
    public Instant advance(@NotNull final Duration amount) {
        if (amount.isNegative()) {
            throw new IllegalArgumentException("The clock only moves forward; " + amount + " is negative");
        }
        return this.now.updateAndGet(instant -> instant.plus(amount));
    }

    /**
     * Returns the time zone, always UTC.
     *
     * @return UTC
     */
    @NotNull
    @Override
    public ZoneId getZone() {
        return ZoneOffset.UTC;
    }

    /**
     * Returns this clock, which has only UTC.
     *
     * @param zone the zone, ignored
     * @return this clock
     */
    @NotNull
    @Override
    public Clock withZone(@NotNull final ZoneId zone) {
        Objects.requireNonNull(zone, "zone");
        return this;
    }

    /**
     * Returns the time the clock stands at.
     *
     * @return the current time
     */
    @NotNull
    @Override
    public Instant instant() {
        return this.now.get();
    }
}
