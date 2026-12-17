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

package de.splatgames.parison.server.workspace.activity.persistence;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests when a request continues a visit and when it starts the next one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProjectVisitEntityTest {

    /**
     * The longest pause inside a visit in these tests.
     */
    private static final Duration GAP = Duration.ofMinutes(30);

    /**
     * The start of the first visit.
     */
    private static final Instant START = Instant.parse("2026-11-24T09:00:00Z");

    @Test
    @DisplayName("the first visit has no previous visit")
    void firstVisitHasNoPrevious() {
        final ProjectVisitEntity visit = visit();

        assertThat(visit.previousVisitAt()).isNull();
        assertThat(visit.startedAt()).isEqualTo(START);
        assertThat(visit.lastSeenAt()).isEqualTo(START);
    }

    @Test
    @DisplayName("requests no further apart than the gap continue the visit, however long it lasts")
    void closeRequestsContinueTheVisit() {
        final ProjectVisitEntity visit = visit();
        Instant at = START;
        for (int step = 0; step < 20; step++) {
            at = at.plus(GAP);
            visit.seen(at, GAP);
        }

        assertThat(visit.previousVisitAt()).isNull();
        assertThat(visit.startedAt()).isEqualTo(START);
        assertThat(visit.lastSeenAt()).isEqualTo(at);
    }

    @Test
    @DisplayName("a request after a longer pause starts a visit and makes the last request the previous visit")
    void longPauseStartsAVisit() {
        final ProjectVisitEntity visit = visit();
        final Instant last = START.plus(Duration.ofMinutes(20));
        visit.seen(last, GAP);
        final Instant next = last.plus(GAP).plusSeconds(1);
        visit.seen(next, GAP);

        assertThat(visit.previousVisitAt()).isEqualTo(last);
        assertThat(visit.startedAt()).isEqualTo(next);
        assertThat(visit.lastSeenAt()).isEqualTo(next);
    }

    @Test
    @DisplayName("the previous visit stays put for the whole current visit")
    void previousVisitStaysStable() {
        final ProjectVisitEntity visit = visit();
        final Instant next = START.plus(Duration.ofHours(5));
        visit.seen(next, GAP);
        final Instant previous = visit.previousVisitAt();
        for (int minute = 1; minute <= 25; minute += 8) {
            visit.seen(next.plus(Duration.ofMinutes(minute)), GAP);
            assertThat(visit.previousVisitAt()).isEqualTo(previous);
        }

        assertThat(previous).isEqualTo(START);
    }

    @Test
    @DisplayName("a request that finishes late, at or before the latest one, changes nothing")
    void lateRequestsChangeNothing() {
        final ProjectVisitEntity visit = visit();
        final Instant later = START.plus(Duration.ofMinutes(5));
        visit.seen(later, GAP);
        visit.seen(START.plus(Duration.ofMinutes(1)), GAP);
        visit.seen(later, GAP);

        assertThat(visit.lastSeenAt()).isEqualTo(later);
        assertThat(visit.previousVisitAt()).isNull();
    }

    /**
     * Creates a visit that began at {@link #START}.
     *
     * @return the visit
     */
    @NotNull
    private static ProjectVisitEntity visit() {
        return new ProjectVisitEntity(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), START);
    }
}
