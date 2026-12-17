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

package de.splatgames.parison.server.identity.account.service.signin;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.server.content.history.web.v1.SettableClock;
import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Checks the sign-in throttle: free failures, doubling waits, caps, forgetting, and what a success clears.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SignInThrottleTest {

    @Test
    @DisplayName("an account waits after five failures, one second first, doubling up to a minute")
    void accountWaitsDouble() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < 4; attempt++) {
            throttle.failed("aiko", "10.0.0." + attempt);
        }
        assertThat(throttle.wait("aiko", "10.0.0.9")).isEqualTo(Duration.ZERO);

        throttle.failed("aiko", "10.0.0.5");
        assertThat(throttle.wait("aiko", "10.0.0.9")).isEqualTo(Duration.ofSeconds(1));
        assertThat(throttle.wait("AIKO ", "10.0.0.9")).isEqualTo(Duration.ofSeconds(1));
        assertThat(throttle.wait("leo", "10.0.0.9")).isEqualTo(Duration.ZERO);

        throttle.failed("aiko", "10.0.0.6");
        assertThat(throttle.wait("aiko", null)).isEqualTo(Duration.ofSeconds(2));
        clock.advance(Duration.ofMillis(500));
        assertThat(throttle.wait("aiko", null)).isEqualTo(Duration.ofMillis(1500));

        for (int attempt = 0; attempt < 10; attempt++) {
            throttle.failed("aiko", "10.0.1." + attempt);
        }
        assertThat(throttle.wait("aiko", null)).isEqualTo(Duration.ofMinutes(1));
        clock.advance(Duration.ofMinutes(1));
        assertThat(throttle.wait("aiko", null)).isEqualTo(Duration.ZERO);
    }

    @Test
    @DisplayName("an address waits after twenty failures, up to fifteen minutes, for attempts without an account")
    void addressWaits() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < 19; attempt++) {
            throttle.failed("user" + attempt, "192.0.2.1");
        }
        assertThat(throttle.wait(null, "192.0.2.1")).isEqualTo(Duration.ZERO);
        throttle.failed("user19", "192.0.2.1");
        assertThat(throttle.wait(null, "192.0.2.1")).isEqualTo(Duration.ofSeconds(1));
        assertThat(throttle.wait("user3", "192.0.2.1")).as("an account that failed from here")
                .isEqualTo(Duration.ofSeconds(1));
        assertThat(throttle.wait(null, "192.0.2.2")).isEqualTo(Duration.ZERO);

        for (int attempt = 0; attempt < 20; attempt++) {
            throttle.failed("other" + attempt, "192.0.2.1");
        }
        assertThat(throttle.wait(null, "192.0.2.1")).isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    @DisplayName("a flood of failures from one address never holds back an account that did not fail from it")
    void floodLocksNobodyOut() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < 200; attempt++) {
            throttle.failed("made-up" + attempt, "192.0.2.1");
        }
        assertThat(throttle.wait(null, "192.0.2.1")).isEqualTo(Duration.ofMinutes(15));
        assertThat(throttle.wait("admin", "192.0.2.1")).isEqualTo(Duration.ZERO);
        assertThat(throttle.wait("made-up7", "192.0.2.1")).as("a second guess for the same account")
                .isEqualTo(Duration.ofMinutes(15));
    }

    @Test
    @DisplayName("one account from one address waits up to fifteen minutes, the same account elsewhere a minute")
    void pairIsTheHardLimit() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < 20; attempt++) {
            throttle.failed("aiko", "192.0.2.1");
        }
        assertThat(throttle.wait("aiko", "192.0.2.1")).isEqualTo(Duration.ofMinutes(15));
        assertThat(throttle.wait("aiko", "192.0.2.7")).isEqualTo(Duration.ofMinutes(1));
        clock.advance(Duration.ofMinutes(1));
        assertThat(throttle.wait("aiko", "192.0.2.7")).isEqualTo(Duration.ZERO);
    }

    @Test
    @DisplayName("only a finished sign-in clears counts: the account's and its count from that address")
    void successClearsTheAccountOnly() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < 20; attempt++) {
            throttle.failed("aiko", "192.0.2.1");
        }
        throttle.succeeded("Aiko", "192.0.2.1");

        assertThat(throttle.wait("aiko", "192.0.2.7")).isEqualTo(Duration.ZERO);
        assertThat(throttle.wait("aiko", "192.0.2.1")).isEqualTo(Duration.ZERO);
        assertThat(throttle.wait(null, "192.0.2.1")).as("the address keeps its count")
                .isEqualTo(Duration.ofSeconds(1));
    }

    @Test
    @DisplayName("sitting out the longest wait does not bring the free attempts back; a day without failures does")
    void forgets() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < 7; attempt++) {
            throttle.failed("aiko", null);
        }
        assertThat(throttle.wait("aiko", null)).isEqualTo(Duration.ofSeconds(4));

        clock.advance(SignInThrottle.MAX_ADDRESS_WAIT.plusNanos(1_000));
        assertThat(throttle.wait("aiko", null)).isEqualTo(Duration.ZERO);
        throttle.failed("aiko", null);
        assertThat(throttle.wait("aiko", null)).as("the eighth failure waits").isEqualTo(Duration.ofSeconds(8));

        clock.advance(SignInThrottle.FORGET_AFTER.plusNanos(1_000));
        throttle.failed("aiko", null);
        assertThat(throttle.wait("aiko", null)).isEqualTo(Duration.ZERO);
    }

    @Test
    @DisplayName("second-factor attempts are counted before the check, across sign-ins, until one finishes")
    void secondFactorAttempts() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < SignInThrottle.FREE_SECOND_FACTOR_FAILURES; attempt++) {
            assertThat(throttle.secondFactorAttempt("aiko")).isEqualTo(Duration.ZERO);
        }
        assertThat(throttle.secondFactorAttempt("aiko")).isEqualTo(Duration.ofSeconds(1));
        assertThat(throttle.secondFactorAttempt("leo")).isEqualTo(Duration.ZERO);

        for (int round = 0; round < 40; round++) {
            clock.advance(SignInThrottle.MAX_SECOND_FACTOR_WAIT);
            throttle.secondFactorAttempt("aiko");
        }
        assertThat(throttle.secondFactorAttempt("aiko")).as("capped at an hour")
                .isEqualTo(SignInThrottle.MAX_SECOND_FACTOR_WAIT);
        throttle.succeeded("aiko", null);
        assertThat(throttle.secondFactorAttempt("aiko")).isEqualTo(Duration.ZERO);
    }

    @Test
    @DisplayName("a refusal is reported once a minute, and requests of a kind are counted per address")
    void reportsAndRequests() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        assertThat(throttle.firstRefusal("password", "aiko", "192.0.2.1")).isTrue();
        assertThat(throttle.firstRefusal("password", "aiko", "192.0.2.1")).isFalse();
        assertThat(throttle.firstRefusal("password", "aiko", "192.0.2.2")).isTrue();
        clock.advance(SignInThrottle.REPORT_EVERY);
        assertThat(throttle.firstRefusal("password", "aiko", "192.0.2.1")).isTrue();

        for (int attempt = 0; attempt < SignInThrottle.FREE_REQUESTS; attempt++) {
            assertThat(throttle.request("forgot", "192.0.2.1")).isEqualTo(Duration.ZERO);
        }
        assertThat(throttle.request("forgot", "192.0.2.1")).isEqualTo(Duration.ofSeconds(1));
        assertThat(throttle.request("forgot", "192.0.2.2")).isEqualTo(Duration.ZERO);
        assertThat(throttle.wait(null, "192.0.2.1")).as("requests never hold back a sign-in").isEqualTo(Duration.ZERO);
    }

    @Test
    @DisplayName("at most ten thousand accounts are tracked; the least recently failed go first")
    void boundsMemory() {
        final SettableClock clock = new SettableClock();
        final SignInThrottle throttle = new SignInThrottle(clock);
        for (int attempt = 0; attempt < 5; attempt++) {
            throttle.failed("first", null);
        }
        assertThat(throttle.wait("first", null)).isEqualTo(Duration.ofSeconds(1));

        for (int account = 0; account < SignInThrottle.MAX_ENTRIES; account++) {
            throttle.failed("account" + account, null);
        }
        assertThat(throttle.wait("first", null)).isEqualTo(Duration.ZERO);
    }
}
