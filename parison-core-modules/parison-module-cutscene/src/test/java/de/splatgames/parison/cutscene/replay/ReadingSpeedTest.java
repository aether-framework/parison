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

package de.splatgames.parison.cutscene.replay;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.cutscene.replay.time.ReadingSpeed;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tells how long people read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class ReadingSpeedTest {

    @Test
    @DisplayName("a text takes its letters, at least a second, and nothing when there is nothing to read")
    void lettersTakeTime() {
        final ReadingSpeed speed = new ReadingSpeed(10);

        assertThat(speed.millis("Exactly twenty chars")).isEqualTo(2_000);
        assertThat(speed.millis("No!")).isEqualTo(1_000);
        assertThat(speed.millis("  \n ")).isZero();
        assertThat(speed.millis("")).isZero();
    }

    @Test
    @DisplayName("a Japanese sign takes longer than a letter, and a sign of two code units is one")
    void wideLetters() {
        assertThat(new ReadingSpeed(10).millis("こんにちは世界ですね"))
                .isEqualTo(2_500);
        assertThat(new ReadingSpeed(1).millis("😀😀")).isEqualTo(2_000);
    }

    @Test
    @DisplayName("nobody reads at no speed at all")
    void noSpeed() {
        assertThatThrownBy(() -> new ReadingSpeed(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReadingSpeed(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ReadingSpeed(Double.POSITIVE_INFINITY))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
