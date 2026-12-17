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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.server.common.config.ForwardClock;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that the ids the server creates sort in the order they were created, also within one millisecond.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class OrderedIdsTest {

    @Test
    @DisplayName("ids taken one after another in the same millisecond sort, as text and as ids, in the order taken")
    void sortInCreationOrderWithinOneMillisecond() {
        final Clock clock = new ForwardClock(Clock.fixed(Instant.parse("2026-12-05T18:00:00.000Z"), ZoneOffset.UTC));
        final List<String> taken = new ArrayList<>();
        for (int index = 0; index < 200; index++) {
            taken.add(OrderedIds.next(clock));
        }

        assertThat(taken).allMatch(StableIds::isValid);
        assertThat(taken.stream().map(id -> UUID.fromString(id).getMostSignificantBits() >>> 16).distinct())
                .containsExactly(Instant.parse("2026-12-05T18:00:00.000Z").toEpochMilli());
        assertThat(taken).isSortedAccordingTo(Comparator.naturalOrder()).doesNotHaveDuplicates();
    }

    @Test
    @DisplayName("the microseconds of a millisecond fill the twelve bits after the version in order")
    void spreadsTheMicrosecondsOverTwelveBits() {
        final String first = OrderedIds.next(Clock.fixed(Instant.parse("2026-12-05T18:00:00.000000Z"),
                ZoneOffset.UTC));
        final String last = OrderedIds.next(Clock.fixed(Instant.parse("2026-12-05T18:00:00.000999Z"),
                ZoneOffset.UTC));

        assertThat(UUID.fromString(first).getMostSignificantBits() & 0x0FFFL).isZero();
        assertThat(UUID.fromString(last).getMostSignificantBits() & 0x0FFFL).isEqualTo(999L * 4096 / 1000);
        assertThat(first.substring(0, 13)).isEqualTo(last.substring(0, 13));
        assertThat(first).isLessThan(last);
    }

    @Test
    @DisplayName("every microsecond of a millisecond is read back from its id")
    void tellsWhenAnIdWasCreated() {
        final Instant start = Instant.parse("2026-12-05T18:00:00.123Z");
        for (int micros = 0; micros < 1_000; micros++) {
            final Instant at = start.plusNanos(micros * 1_000L);
            assertThat(OrderedIds.createdAt(UUID.fromString(OrderedIds.next(Clock.fixed(at, ZoneOffset.UTC)))))
                    .isEqualTo(at);
        }
    }

    @Test
    @DisplayName("a clock before 1970 is refused")
    void refusesTimesBefore1970() {
        assertThatThrownBy(() -> OrderedIds.next(Clock.fixed(Instant.parse("1969-12-31T23:59:59Z"), ZoneOffset.UTC)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
