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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.testing.Patience;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that the server's clock never goes back while the clock under it steps back.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ForwardClockTest {

    @Test
    @DisplayName("while the clock under it is stepped back or stands, it moves a microsecond per read, then follows")
    void movesOnAcrossAStepBack() {
        final Settable base = new Settable(Instant.parse("2026-12-05T16:53:20.000000Z"));
        final ForwardClock clock = new ForwardClock(base);
        assertThat(clock.instant()).isEqualTo(Instant.parse("2026-12-05T16:53:20.000000Z"));
        assertThat(clock.instant()).isEqualTo(Instant.parse("2026-12-05T16:53:20.000001Z"));

        base.now = Instant.parse("2026-12-05T16:53:18.620000Z");
        assertThat(clock.instant()).isEqualTo(Instant.parse("2026-12-05T16:53:20.000002Z"));
        assertThat(clock.millis()).isEqualTo(Instant.parse("2026-12-05T16:53:20.000Z").toEpochMilli());

        base.now = Instant.parse("2026-12-05T16:53:20.000003Z");
        assertThat(clock.instant()).isEqualTo(Instant.parse("2026-12-05T16:53:20.000004Z"));
        base.now = Instant.parse("2026-12-05T16:53:25.000000Z");
        assertThat(clock.instant()).isEqualTo(Instant.parse("2026-12-05T16:53:25.000000Z"));
    }

    @Test
    @DisplayName("a copy in another zone keeps the order of the clock it came from")
    void sharesTheOrderAcrossZones() {
        final Settable base = new Settable(Instant.parse("2026-12-05T12:00:00Z"));
        final ForwardClock clock = new ForwardClock(base);
        final Clock berlin = clock.withZone(ZoneId.of("Europe/Berlin"));
        assertThat(berlin.getZone()).isEqualTo(ZoneId.of("Europe/Berlin"));
        assertThat(clock.withZone(ZoneOffset.UTC)).isSameAs(clock);
        assertThat(clock.getZone()).isEqualTo(ZoneOffset.UTC);

        assertThat(berlin.instant()).isEqualTo(Instant.parse("2026-12-05T12:00:00Z"));
        base.now = Instant.parse("2026-12-05T11:59:59Z");
        assertThat(clock.instant()).isEqualTo(Instant.parse("2026-12-05T12:00:00.000001Z"));
        assertThat(berlin.instant()).isEqualTo(Instant.parse("2026-12-05T12:00:00.000002Z"));
        assertThat(clock.toString()).isEqualTo("ForwardClock[Settable]");
    }

    @Test
    @DisplayName("threads reading a clock that steps back each see only times after the ones they saw before")
    void neverGoesBackUnderConcurrency() throws Exception {
        final Jittering jittering = new Jittering();
        final ForwardClock clock = new ForwardClock(jittering);
        final ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
            final List<Future<Boolean>> runs = new ArrayList<>();
            for (int thread = 0; thread < 4; thread++) {
                runs.add(pool.submit(() -> {
                    Instant previous = Instant.MIN;
                    for (int index = 0; index < 20_000; index++) {
                        final Instant now = clock.instant();
                        if (!now.isAfter(previous)) {
                            return false;
                        }
                        previous = now;
                    }
                    return true;
                }));
            }
            for (final Future<Boolean> run : runs) {
                assertThat(run.get(Patience.seconds(30), TimeUnit.SECONDS))
                        .as("a thread saw the clock stand or go back").isTrue();
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(Patience.seconds(30), TimeUnit.SECONDS)).isTrue();
        }
    }

    @Test
    @DisplayName("a missing base clock or zone is refused")
    void refusesNull() {
        assertThatThrownBy(() -> new ForwardClock(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("base");
        assertThatThrownBy(() -> new ForwardClock(Clock.systemUTC()).withZone(null))
                .isInstanceOf(NullPointerException.class).hasMessage("zone");
    }

    /**
     * A clock in UTC whose time a test sets.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Settable extends Clock {

        /**
         * The time the clock tells.
         */
        @NotNull
        private volatile Instant now;

        /**
         * Creates the clock at a time.
         *
         * @param now the time
         */
        Settable(@NotNull final Instant now) {
            this.now = now;
        }

        /**
         * Returns UTC.
         *
         * @return the zone
         */
        @NotNull
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        /**
         * Returns a clock in another zone that reads the same time.
         *
         * @param zone the zone
         * @return the clock
         */
        @NotNull
        @Override
        public Clock withZone(@NotNull final ZoneId zone) {
            return new Zoned(this, zone);
        }

        /**
         * Returns the time set.
         *
         * @return the time
         */
        @NotNull
        @Override
        public Instant instant() {
            return this.now;
        }

        /**
         * Names the clock.
         *
         * @return the name
         */
        @NotNull
        @Override
        public String toString() {
            return "Settable";
        }
    }

    /**
     * A settable clock seen in another zone.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Zoned extends Clock {

        /**
         * The clock whose time it reads.
         */
        @NotNull
        private final Settable clock;

        /**
         * The zone.
         */
        @NotNull
        private final ZoneId zone;

        /**
         * Creates the view.
         *
         * @param clock the clock whose time it reads
         * @param zone  the zone
         */
        Zoned(@NotNull final Settable clock, @NotNull final ZoneId zone) {
            this.clock = clock;
            this.zone = zone;
        }

        /**
         * Returns the zone.
         *
         * @return the zone
         */
        @NotNull
        @Override
        public ZoneId getZone() {
            return this.zone;
        }

        /**
         * Returns the same clock in another zone.
         *
         * @param other the zone
         * @return the clock
         */
        @NotNull
        @Override
        public Clock withZone(@NotNull final ZoneId other) {
            return new Zoned(this.clock, other);
        }

        /**
         * Returns the time of the settable clock.
         *
         * @return the time
         */
        @NotNull
        @Override
        public Instant instant() {
            return this.clock.instant();
        }
    }

    /**
     * A clock that moves a microsecond per read and lies a second and a half behind on every seventh read, as a
     * clock stepped back by time synchronization does.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Jittering extends Clock {

        /**
         * How often the clock was read.
         */
        @NotNull
        private final AtomicLong reads = new AtomicLong();

        /**
         * Returns UTC.
         *
         * @return the zone
         */
        @NotNull
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        /**
         * Returns this clock; the test reads it in UTC only.
         *
         * @param zone the zone, ignored
         * @return this clock
         */
        @NotNull
        @Override
        public Clock withZone(@NotNull final ZoneId zone) {
            return this;
        }

        /**
         * Returns the next time.
         *
         * @return the time
         */
        @NotNull
        @Override
        public Instant instant() {
            final long read = this.reads.incrementAndGet();
            return Instant.EPOCH.plusNanos(read * 1_000).minusMillis(read % 7 == 0 ? 1_500 : 0);
        }
    }
}
