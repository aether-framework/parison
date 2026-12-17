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


package de.splatgames.parison.server.platform.mcp.tool.budget;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.platform.settings.service.AgentSettings;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link CallBudgets}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class CallBudgetsTest {

    /**
     * A connection.
     */
    @NotNull
    private static final UUID ONE = UUID.fromString("00000000-0000-7000-8000-000000000001");

    /**
     * Another connection.
     */
    @NotNull
    private static final UUID TWO = UUID.fromString("00000000-0000-7000-8000-000000000002");

    @Test
    @DisplayName("calls up to the limit pass, the next one in the same minute is refused, and one later passes")
    void callsPerMinute() {
        final MovingClock clock = new MovingClock();
        final CallBudgets budgets = new CallBudgets(clock, () -> limits(3, 100));
        assertThat(budgets.takeCall(ONE)).isEmpty();
        assertThat(budgets.takeCall(ONE)).isEmpty();
        assertThat(budgets.takeCall(ONE)).isEmpty();
        assertThat(budgets.takeCall(ONE)).hasValueSatisfying(sentence -> assertThat(sentence)
                .contains("3 calls in the last minute").contains("limit is 3"));
        assertThat(budgets.takeCall(TWO)).as("another connection has its own budget").isEmpty();
        clock.move(Duration.ofSeconds(59));
        assertThat(budgets.takeCall(ONE)).isPresent();
        clock.move(Duration.ofSeconds(1));
        assertThat(budgets.takeCall(ONE)).as("the window slid past the first calls").isEmpty();
    }

    @Test
    @DisplayName("a refused call is not counted")
    void refusedNotCounted() {
        final MovingClock clock = new MovingClock();
        final CallBudgets budgets = new CallBudgets(clock, () -> limits(1, 100));
        assertThat(budgets.takeCall(ONE)).isEmpty();
        for (int attempt = 0; attempt < 10; attempt++) {
            clock.move(Duration.ofSeconds(1));
            assertThat(budgets.takeCall(ONE)).isPresent();
        }
        clock.move(Duration.ofSeconds(50));
        assertThat(budgets.takeCall(ONE)).isEmpty();
    }

    @Test
    @DisplayName("a call's changes are taken all or none: at the limit they fit, one over refuses them all")
    void writesAllOrNone() {
        final MovingClock clock = new MovingClock();
        final CallBudgets budgets = new CallBudgets(clock, () -> limits(100, 10));
        assertThat(budgets.takeWrites(ONE, 6)).isEmpty();
        assertThat(budgets.takeWrites(ONE, 5)).hasValueSatisfying(sentence -> assertThat(sentence)
                .contains("5 changes").contains("made 6").contains("10"));
        assertThat(budgets.takeWrites(ONE, 4)).as("the refused 5 were not counted").isEmpty();
        assertThat(budgets.takeWrites(ONE, 1)).isPresent();
        assertThat(budgets.takeWrites(ONE, 0)).as("a call without changes always fits").isEmpty();
        clock.move(Duration.ofHours(1));
        assertThat(budgets.takeWrites(ONE, 10)).isEmpty();
        assertThat(budgets.takeWrites(ONE, 11)).isPresent();
    }

    @Test
    @DisplayName("limits are read at every check, so an administrator's change applies at the next call")
    void limitsReadEachTime() {
        final MovingClock clock = new MovingClock();
        final AtomicReference<AgentSettings> settings = new AtomicReference<>(limits(1, 100));
        final CallBudgets budgets = new CallBudgets(clock, settings::get);
        assertThat(budgets.takeCall(ONE)).isEmpty();
        assertThat(budgets.takeCall(ONE)).isPresent();
        settings.set(limits(2, 100));
        assertThat(budgets.takeCall(ONE)).isEmpty();
    }

    @Test
    @DisplayName("an answer up to the most characters passes, one more is refused with a sentence to narrow it")
    void oversized() {
        final CallBudgets budgets = new CallBudgets(new MovingClock(), () -> limits(1, 1));

        assertThat(budgets.oversized(0)).isEmpty();
        assertThat(budgets.oversized(1_000)).isEmpty();
        assertThat(budgets.oversized(1_001)).hasValueSatisfying(sentence -> assertThat(sentence)
                .contains("1,001 characters").contains("1,000 one answer may have").contains("narrow the request"));
        assertThat(budgets.takeCall(UUID.randomUUID())).as("checking a size takes nothing from a budget").isEmpty();
    }

    @Test
    @DisplayName("forgetting a connection gives it a fresh budget; negative changes and null are refused")
    void forgetAndContracts() {
        final CallBudgets budgets = new CallBudgets(new MovingClock(), () -> limits(1, 1));
        assertThat(budgets.takeCall(ONE)).isEmpty();
        budgets.forget(ONE);
        assertThat(budgets.takeCall(ONE)).isEmpty();
        assertThatThrownBy(() -> budgets.takeWrites(ONE, -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> budgets.takeCall(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new CallBudgets(null, () -> limits(1, 1))).isInstanceOf(NullPointerException.class);
    }

    /**
     * Returns settings with the given limits.
     *
     * @param calls  calls per minute
     * @param writes changes per hour
     * @return the settings
     */
    @NotNull
    private static AgentSettings limits(final int calls, final int writes) {
        return new AgentSettings(true, true, true, List.of(), calls, writes, 1_000, Duration.ofDays(1),
                Duration.ofDays(1));
    }

    /**
     * A clock the test moves by hand.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class MovingClock extends Clock {

        /**
         * The time now.
         */
        @NotNull
        private Instant now = Instant.parse("2026-12-05T10:00:00Z");

        /**
         * Creates the clock.
         */
        MovingClock() {
        }

        /**
         * Moves the clock forward.
         *
         * @param by how far
         */
        void move(@NotNull final Duration by) {
            this.now = this.now.plus(by);
        }

        /**
         * Returns UTC.
         *
         * @return UTC
         */
        @NotNull
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        /**
         * Returns this clock; the zone does not matter here.
         *
         * @param zone ignored
         * @return this clock
         */
        @NotNull
        @Override
        public Clock withZone(@NotNull final ZoneId zone) {
            return this;
        }

        /**
         * Returns the time now.
         *
         * @return the time
         */
        @NotNull
        @Override
        public Instant instant() {
            return this.now;
        }
    }
}
