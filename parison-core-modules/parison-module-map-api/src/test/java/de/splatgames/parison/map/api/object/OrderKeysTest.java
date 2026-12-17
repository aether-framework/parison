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

package de.splatgames.parison.map.api.object;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests of {@link OrderKeys}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class OrderKeysTest {

    @Test
    @DisplayName("the keys of positions are five digits that compare in the positions' order")
    void keysOfPositions() {
        assertThat(OrderKeys.at(0)).isEqualTo("00000");
        assertThat(OrderKeys.at(61)).isEqualTo("0000z");
        assertThat(OrderKeys.at(62)).isEqualTo("00010");
        assertThat(OrderKeys.at(OrderKeys.MAX_INDEX)).isEqualTo("zzzzz");
        assertThat(OrderKeys.at(9).compareTo(OrderKeys.at(10))).isNegative();
        assertThat(OrderKeys.at(61).compareTo(OrderKeys.at(62))).isNegative();
    }

    @Test
    @DisplayName("a position below 0 or above the most is refused")
    void refusesPositionsOutOfRange() {
        assertThatThrownBy(() -> OrderKeys.at(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderKeys.at(OrderKeys.MAX_INDEX + 1)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("a key between two compares after the first and before the second")
    void keysBetween() {
        assertThat(OrderKeys.between("00000", "00001")).isEqualTo("00000V");
        assertThat(OrderKeys.between("", "")).isEqualTo("V");
        assertThat(OrderKeys.between("a", "c")).isEqualTo("b");
        final String after = OrderKeys.between("zzzzz", "");
        assertThat(after.compareTo("zzzzz")).isPositive();
        final String before = OrderKeys.between("", "00001");
        assertThat(before.compareTo("00001")).isNegative();
        String low = "00000";
        final String high = "00001";
        for (int round = 0; round < 50; round++) {
            final String middle = OrderKeys.between(low, high);
            assertThat(middle.compareTo(low)).isPositive();
            assertThat(middle.compareTo(high)).isNegative();
            low = middle;
        }
    }

    @Test
    @DisplayName("keys out of order, keys with other characters, and keys with nothing between them are refused")
    void refusesBadKeys() {
        assertThatThrownBy(() -> OrderKeys.between("b", "a")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderKeys.between("a", "a")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderKeys.between("a-", "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderKeys.between("a", "a0")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> OrderKeys.between(null, "")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> OrderKeys.between("", null)).isInstanceOf(NullPointerException.class);
    }
}
