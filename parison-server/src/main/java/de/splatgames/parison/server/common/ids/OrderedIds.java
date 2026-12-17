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

package de.splatgames.parison.server.common.ids;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Creates the ids of what the server stores, so that ids sort in the order the server created them.
 *
 * <p>The ids are UUIDs of version 7 with the RFC 9562 variant, as
 * {@link de.splatgames.parison.module.api.StableIds#next(Clock)} makes them: the first 48 bits are the creation time
 * in milliseconds since 1970. Where those ids fill the twelve bits after the version with random bits, these fill them
 * with the microseconds within the millisecond, spread over the twelve bits (RFC 9562, section 6.2, method 3), and
 * only the last 62 bits are random. The server's clock returns a distinct, later microsecond on every read, so every
 * id taken from it sorts after every id it gave out before, as text as well as by the database. That is what
 * "the lowest id came first" relies on: which of two entries of the same name keeps the plain path in an export, and
 * the order an export names documents in, follow the order the entries were created, also for two entries created
 * within one millisecond. With a clock that stands still, as a test may use, ids of the same instant are ordered by
 * their random bits only.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class OrderedIds {

    /**
     * The random source of the random bits.
     */
    @NotNull
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private OrderedIds() {
    }

    /**
     * Returns a new id for the current instant of a clock.
     *
     * @param clock the clock whose current instant forms the time part, to the microsecond
     * @return the id text, 36 lower-case characters
     * @throws NullPointerException if {@code clock} is {@code null}
     * @throws IllegalArgumentException if the instant is before 1970 or after the year 10889, which 48 bits cannot hold
     */
    @NotNull
    public static String next(@NotNull final Clock clock) {
        final Instant now = Objects.requireNonNull(clock, "clock").instant();
        if (now.getEpochSecond() < 0 || now.getEpochSecond() >= (1L << 48) / 1000) {
            throw new IllegalArgumentException("The clock time " + now + " does not fit into 48 bits of milliseconds");
        }
        final long millis = now.toEpochMilli();
        final long micros = (now.getNano() / 1_000) % 1_000;
        final long fraction = micros * 4_096 / 1_000;
        final long most = (millis << 16) | 0x7000L | fraction;
        final long least = (RANDOM.nextLong() & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
        return new UUID(most, least).toString();
    }

    /**
     * Returns the instant an id was created at.
     *
     * @param id an id from {@link #next(Clock)}
     * @return the instant its clock showed, to the microsecond
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public static Instant createdAt(@NotNull final UUID id) {
        final long most = Objects.requireNonNull(id, "id").getMostSignificantBits();
        // The fraction was rounded down, so the microsecond it came from is the next whole one.
        return Instant.ofEpochMilli(most >>> 16).plusNanos(((most & 0xFFF) * 1_000 + 4_095) / 4_096 * 1_000);
    }
}
