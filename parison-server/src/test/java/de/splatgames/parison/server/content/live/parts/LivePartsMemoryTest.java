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

package de.splatgames.parison.server.content.live.parts;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.content.live.service.access.LivePerson;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.node.JsonNodeFactory;

/**
 * Tests what the live parts keep in memory: {@link CellWriters} with its bounds and window, {@link ObjectPlaces} and
 * its versions, and {@link OpBudget}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LivePartsMemoryTest {

    /**
     * A person who paints.
     */
    private static final LivePerson ADA = new LivePerson(UUID.randomUUID(), "ada", "Ada");

    /**
     * Another person who paints.
     */
    private static final LivePerson BOB = new LivePerson(UUID.randomUUID(), "bob", "Bob");

    @Test
    @DisplayName("painting over someone's recent cells names them with the count and the box; older cells do not")
    void writers() {
        final MovableClock clock = new MovableClock();
        final CellWriters writers = new CellWriters(clock);
        final UUID doc = UUID.randomUUID();

        assertThat(writers.write(doc, "tiles/ground", ADA, new int[] {1, 1, 2, 1, 40, 3})).isEmpty();
        final List<CellWriters.Overwritten> over = writers.write(doc, "tiles/ground", BOB, new int[] {2, 1, 40, 3,
            9, 9});
        assertThat(over).containsExactly(new CellWriters.Overwritten(ADA, 2, 2, 1, 40, 3));
        assertThat(writers.write(doc, "tiles/ground", BOB, new int[] {2, 1})).as("one's own cells").isEmpty();
        assertThat(writers.write(doc, "tiles/roof", BOB, new int[] {1, 1})).as("another layer").isEmpty();

        clock.advance(CellWriters.RECENT.plusSeconds(1));
        assertThat(writers.write(doc, "tiles/ground", ADA, new int[] {2, 1})).as("an old cell is anybody's")
                .isEmpty();

        writers.forget(doc);
        assertThat(writers.tracked(doc)).isZero();
        assertThat(writers.write(doc, "tiles/ground", BOB, new int[] {2, 1})).as("forgotten writers").isEmpty();
    }

    @Test
    @DisplayName("a stroke painted long ago offline names whoever wrote its cells since it was made, however old")
    void writersOfAReplay() {
        final MovableClock clock = new MovableClock();
        final CellWriters writers = new CellWriters(clock);
        final UUID doc = UUID.randomUUID();
        // Ada paints 50 minutes before Bob's offline stroke arrives, 60 minutes after Bob made it.
        clock.advance(Duration.ofMinutes(10));
        writers.write(doc, "tiles/ground", ADA, new int[] {1, 1, 2, 2});
        clock.advance(Duration.ofMinutes(50));
        assertThat(writers.write(doc, "tiles/ground", BOB, new int[] {1, 1}))
                .as("sent as made now, Ada's 50 minutes old cell is anybody's").isEmpty();
        assertThat(writers.write(doc, "tiles/ground", BOB, new int[] {2, 2}, 60 * 60))
                .as("made an hour ago, before Ada painted: she is told")
                .containsExactly(new CellWriters.Overwritten(ADA, 1, 2, 2, 2, 2));
        writers.write(doc, "tiles/ground", ADA, new int[] {3, 3});
        clock.advance(Duration.ofMinutes(20));
        assertThat(writers.write(doc, "tiles/ground", BOB, new int[] {3, 3}, 10 * 60))
                .as("made ten minutes ago, after Ada painted it: Bob saw her cell, nobody is told").isEmpty();
        assertThat(PartOpHandler.madeAgo(JsonNodeFactory.instance.objectNode()
                .put("age", 1_500))).isEqualTo(2);
        assertThat(PartOpHandler.madeAgo(JsonNodeFactory.instance.objectNode()
                .put("age", -4))).isZero();
        assertThat(PartOpHandler.madeAgo(JsonNodeFactory.instance.objectNode()
                .put("age", "soon"))).isZero();
        assertThat(PartOpHandler.madeAgo(JsonNodeFactory.instance.objectNode()
                .put("age", Long.MAX_VALUE))).isEqualTo(CellWriters.MAX_MADE_AGO);
    }

    @Test
    @DisplayName("every written cell carries its stroke's mark; an undone, evicted or forgotten one belongs to nobody")
    void strokeMarks() {
        final CellWriters writers = new CellWriters(new MovableClock(), 2, 2);
        final UUID doc = UUID.randomUUID();
        final int first = CellWriters.mark("s1");
        final int[] none = new int[0];
        final int second = CellWriters.mark("s2");
        assertThat(first).isPositive().isNotEqualTo(second).isEqualTo(CellWriters.mark("s1"));
        assertThat(writers.strokes(doc, "tiles/ground", new int[] {1, 1})).containsExactly(0);

        writers.stamp(doc, "tiles/ground", first, none, new int[] {1, 1, 0, 8, 2, 1, 0, 8, -1, 1, 0, 8});
        writers.stamp(doc, "tiles/ground", second, none, new int[] {2, 1, 8, 9});
        writers.stamp(doc, "tiles/ground", second, none, new int[] {2, 1, 9, 7});
        assertThat(writers.painters(doc, "tiles/ground", new int[] {1, 1, 2, 1, 3, 1, -1, 1, 64, 64}))
                .containsExactly(first, second, 0, first, 0);
        assertThat(writers.strokes(doc, "tiles/ground", new int[] {1, 1, 2, 1, 3, 1, -1, 1}))
                .containsExactly(first, second, 0, first);
        assertThat(writers.strokes(doc, "tiles/roof", new int[] {1, 1})).as("another layer").containsExactly(0);

        writers.stamp(doc, "tiles/ground", CellWriters.putBack(CellWriters.mark("u2")), new int[] {second},
                new int[] {2, 1, 7, 8});
        final int back = writers.strokes(doc, "tiles/ground", new int[] {2, 1})[0];
        assertThat(CellWriters.painted(back)).isFalse();
        assertThat(CellWriters.strokeOf(back)).isEqualTo(CellWriters.mark("u2"));
        assertThat(writers.painters(doc, "tiles/ground", new int[] {2, 1})).as("the stroke beneath has it again")
                .containsExactly(first);
        writers.stamp(doc, "tiles/ground", second, none, new int[] {1, 1, 8, 9});
        writers.stamp(doc, "tiles/ground", CellWriters.putBack(first), new int[] {second},
                new int[] {1, 1, 9, 5});
        assertThat(writers.painters(doc, "tiles/ground", new int[] {1, 1})).as("another value than it had painted")
                .containsExactly(0);
        assertThat(CellWriters.painted(first)).isTrue();

        writers.stamp(doc, "tiles/ground", first, none, new int[] {64, 64, 0, 8});
        assertThat(writers.tracked(null)).as("reading tracks nothing, marks keep the bound").isEqualTo(2);
        writers.forget(doc);
        assertThat(writers.strokes(doc, "tiles/ground", new int[] {1, 1, 64, 64})).containsExactly(0, 0);
    }

    @Test
    @DisplayName("a retired stream keeps the writers for a day")
    void knownWriters() {
        final MovableClock clock = new MovableClock();
        final CellWriters writers = new CellWriters(clock, 2, 2);
        final UUID doc = UUID.randomUUID();
        final int mark = CellWriters.mark("s1");
        final int[] none = new int[0];
        clock.advance(Duration.ofMinutes(1));
        writers.stamp(doc, "tiles/ground", mark, none, new int[] {1, 1, 0, 1});

        clock.advance(Duration.ofMinutes(11));
        writers.forgetOld();
        assertThat(writers.strokes(doc, "tiles/ground", new int[] {1, 1})).as("back after 11 minutes")
                .containsExactly(mark);

        writers.stamp(doc, "tiles/ground", mark, none, new int[] {40, 1, 0, 1});
        clock.advance(Duration.ofMinutes(1));
        writers.stamp(doc, "tiles/ground", mark, none, new int[] {80, 1, 0, 1});
        assertThat(writers.strokes(doc, "tiles/ground", new int[] {1, 1})).as("evicted").containsExactly(0);

        clock.advance(CellWriters.KEPT);
        writers.forgetOld();
        assertThat(writers.tracked(null)).as("the one written a day and a minute ago is gone").isEqualTo(1);

        clock.advance(Duration.ofMinutes(1));
        writers.forgetOld();
        assertThat(writers.tracked(doc)).isZero();
    }

    @Test
    @DisplayName("each document keeps at most its bound of chunks, and all documents the global bound")
    void writerBounds() {
        final CellWriters writers = new CellWriters(new MovableClock(), 5, 3);
        final UUID first = UUID.randomUUID();
        final UUID second = UUID.randomUUID();
        for (int chunk = 0; chunk < 4; chunk++) {
            writers.write(first, "tiles/ground", ADA, new int[] {chunk * 32, 0});
        }
        assertThat(writers.tracked(first)).isEqualTo(3);
        assertThat(writers.write(first, "tiles/ground", BOB, new int[] {0, 0})).as("the evicted first chunk")
                .isEmpty();
        assertThat(writers.write(first, "tiles/ground", BOB, new int[] {96, 0})).hasSize(1);
        for (int chunk = 0; chunk < 3; chunk++) {
            writers.write(second, "tiles/ground", ADA, new int[] {chunk * 32, 0});
        }
        assertThat(writers.tracked(null)).isEqualTo(5);
        assertThat(writers.tracked(second)).isEqualTo(3);
        assertThat(writers.tracked(first)).isEqualTo(2);
    }

    @Test
    @DisplayName("an index is valid only for its version, follows live edits, and drops whole layers over its bound")
    void places() {
        final ObjectPlaces places = new ObjectPlaces(3);
        final UUID doc = UUID.randomUUID();
        places.store(doc, "pins/a/", 4, new HashMap<>(Map.of("one", "pins/a/0,0", "two", "pins/a/1,0")));

        assertThat(places.find(doc, "pins/a/", 4)).containsEntry("one", "pins/a/0,0");
        assertThat(places.find(doc, "pins/a/", 5)).isNull();
        places.update(doc, "pins/a/", 4, 5, "one", "pins/a/2,0");
        assertThat(places.find(doc, "pins/a/", 5)).containsEntry("one", "pins/a/2,0");
        places.update(doc, "pins/a/", 4, 6, "two", null);
        assertThat(places.find(doc, "pins/a/", 6)).as("an update from another version").isNull();
        places.update(doc, "pins/a/", 5, 6, "two", null);
        assertThat(places.find(doc, "pins/a/", 6)).containsOnlyKeys("one");

        places.store(doc, "pins/b/", 6, new HashMap<>(Map.of("x", "pins/b/0,0", "y", "pins/b/0,0", "z",
                "pins/b/0,0")));
        assertThat(places.find(doc, "pins/a/", 6)).as("the least recently used layer goes").isNull();
        assertThat(places.find(doc, "pins/b/", 6)).hasSize(3);
        places.forget(doc);
        assertThat(places.find(doc, "pins/b/", 6)).isNull();
    }

    @Test
    @DisplayName("a person's budget allows the burst at once and then the rate")
    void budget() {
        final MovableClock clock = new MovableClock();
        final OpBudget budget = new OpBudget(clock, 10, 3);
        final UUID person = UUID.randomUUID();

        assertThat(List.of(budget.take(person), budget.take(person), budget.take(person), budget.take(person)))
                .containsExactly(true, true, true, false);
        assertThat(budget.take(UUID.randomUUID())).as("another person has a budget of their own").isTrue();
        clock.advance(Duration.ofMillis(150));
        assertThat(budget.take(person)).isTrue();
        assertThat(budget.take(person)).isFalse();
    }

    /**
     * A clock the tests move by hand.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MovableClock extends Clock {

        /**
         * The current instant.
         */
        @NotNull
        private Instant now = Instant.parse("2026-11-30T12:00:00Z");

        /**
         * Moves the clock.
         *
         * @param duration how far
         */
        void advance(@NotNull final Duration duration) {
            this.now = this.now.plus(duration);
        }

        /**
         * Returns the zone.
         *
         * @return UTC
         */
        @NotNull
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        /**
         * Returns this clock; the zone does not matter.
         *
         * @param zone the zone
         * @return this clock
         */
        @NotNull
        @Override
        public Clock withZone(@NotNull final ZoneId zone) {
            return this;
        }

        /**
         * Returns the current instant.
         *
         * @return the instant
         */
        @NotNull
        @Override
        public Instant instant() {
            return this.now;
        }
    }
}
