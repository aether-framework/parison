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

package de.splatgames.parison.module.api;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Creates the immutable ids of things other things refer to, such as the entries of a text table or the quests of a
 * log.
 *
 * <p>Everything a reference can point at gets an id when it is created and keeps it forever, while its key or name may
 * change. References store the id, so renaming never breaks them. Ids are UUIDs of version 7 (RFC 9562): the first 48
 * bits are the creation time in milliseconds since 1970, the rest is random. They sort roughly by creation time, which
 * keeps indexes compact, and are unique without any coordination between users or servers.
 *
 * <h2>Text form</h2>
 * Ids are passed around as their 36-character lower-case text, for example
 * {@code 019a4f6e-8b2c-7d31-9f0e-3a5b6c7d8e9f}. {@link #isValid(String)} accepts exactly the text of a version 7 UUID
 * with the RFC 9562 variant.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class StableIds {

    /**
     * The random source of the random bits.
     */
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private StableIds() {
    }

    /**
     * Returns a new id for the current time.
     *
     * @return the id text
     */
    @NotNull
    public static String next() {
        return next(Clock.systemUTC());
    }

    /**
     * Returns a new id for the time of the given clock.
     *
     * @param clock the clock whose current milliseconds form the time part
     * @return the id text
     * @throws NullPointerException if {@code clock} is {@code null}
     * @throws IllegalArgumentException if the clock is before 1970 or after the year 10889, which 48 bits cannot hold
     */
    @NotNull
    public static String next(@NotNull final Clock clock) {
        final long millis = Objects.requireNonNull(clock, "clock").millis();
        if (millis < 0 || millis >= 1L << 48) {
            throw new IllegalArgumentException("The clock time " + millis + " ms does not fit into 48 bits");
        }
        final long randomHigh = RANDOM.nextLong();
        final long randomLow = RANDOM.nextLong();
        final long most = (millis << 16) | 0x7000L | (randomHigh & 0x0FFFL);
        final long least = (randomLow & 0x3FFF_FFFF_FFFF_FFFFL) | 0x8000_0000_0000_0000L;
        return new UUID(most, least).toString();
    }

    /**
     * Tells whether a text is a valid id.
     *
     * @param text the text to check
     * @return {@code true} if {@code text} is the lower-case text of a version 7 UUID with the RFC 9562 variant;
     *         {@code false} otherwise, including for {@code null}
     */
    public static boolean isValid(@Nullable final String text) {
        if (text == null || text.length() != 36) {
            return false;
        }
        for (int index = 0; index < 36; index++) {
            final char character = text.charAt(index);
            final boolean dash = index == 8 || index == 13 || index == 18 || index == 23;
            if (dash ? character != '-' : !((character >= '0' && character <= '9') || (character >= 'a'
                    && character <= 'f'))) {
                return false;
            }
        }
        final char variant = text.charAt(19);
        return text.charAt(14) == '7' && (variant == '8' || variant == '9' || variant == 'a' || variant == 'b');
    }
}
