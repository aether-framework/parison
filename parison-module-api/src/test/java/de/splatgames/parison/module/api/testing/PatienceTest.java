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
package de.splatgames.parison.module.api.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link Patience}: limits as they are on a developer's machine, longer on CI, and in the same order on both.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class PatienceTest {

    @Test
    @DisplayName("a limit is unchanged on a developer's machine")
    void leavesLimits() {
        assertThat(Patience.limit(Duration.ZERO, false)).isEqualTo(Duration.ZERO);
        assertThat(Patience.limit(Duration.ofMillis(250), false)).isEqualTo(Duration.ofMillis(250));
        assertThat(Patience.limit(Duration.ofHours(2), false)).isEqualTo(Duration.ofHours(2));
    }

    @Test
    @DisplayName("on CI a limit is twenty times as long, and at most ten minutes longer")
    void waitsLongerOnCi() {
        assertThat(Patience.limit(Duration.ofMillis(250), true)).isEqualTo(Duration.ofSeconds(5));
        assertThat(Patience.limit(Duration.ofSeconds(10), true)).isEqualTo(Duration.ofSeconds(200));
        assertThat(Patience.limit(Duration.ofSeconds(31), true)).isEqualTo(Duration.ofSeconds(620));
        assertThat(Patience.limit(Duration.ofSeconds(32), true)).isEqualTo(Duration.ofSeconds(632));
        assertThat(Patience.limit(Duration.ofSeconds(60), true)).isEqualTo(Duration.ofSeconds(660));
    }

    @Test
    @DisplayName("the variable CI says yes unless it is unset, empty or false")
    void readsTheVariable() {
        assertThat(Patience.isCi(null)).isFalse();
        assertThat(Patience.isCi("")).isFalse();
        assertThat(Patience.isCi("false")).isFalse();
        assertThat(Patience.isCi("FALSE")).isFalse();
        assertThat(Patience.isCi("true")).isTrue();
        assertThat(Patience.isCi("1")).isTrue();
    }

    @Test
    @DisplayName("this process waits at least as long as asked, in seconds as in durations")
    void waitsInThisProcess() {
        assertThat(Patience.of(Duration.ofSeconds(10))).isGreaterThanOrEqualTo(Duration.ofSeconds(10));
        assertThat(Patience.seconds(10)).isEqualTo(Patience.of(Duration.ofSeconds(10)).toSeconds());
    }

    @Test
    @DisplayName("null and a negative limit are refused")
    void refusesNullAndNegative() {
        assertThatThrownBy(() -> Patience.of(null)).isInstanceOf(NullPointerException.class).hasMessage("limit");
        assertThatThrownBy(() -> Patience.seconds(-1)).isInstanceOf(IllegalArgumentException.class)
                .hasMessage("limit must not be negative, but is PT-1S");
    }
}
