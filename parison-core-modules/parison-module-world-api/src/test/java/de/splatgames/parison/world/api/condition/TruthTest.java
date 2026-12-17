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

package de.splatgames.parison.world.api.condition;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

class TruthTest {

    /**
     * Kleene's logic over numbers: false 0, unknown 1, true 2; and is the minimum, or the maximum, not the mirror.
     */
    private static int rank(@NotNull final Truth truth) {
        return switch (truth) {
            case FALSE -> 0;
            case UNKNOWN -> 1;
            case TRUE -> 2;
        };
    }

    @NotNull
    private static Truth of(final int rank) {
        return switch (rank) {
            case 0 -> Truth.FALSE;
            case 1 -> Truth.UNKNOWN;
            default -> Truth.TRUE;
        };
    }

    @Test
    @DisplayName("and, or and not follow Kleene's tables for every pair")
    void kleeneTables() {
        for (final Truth left : Truth.values()) {
            assertThat(rank(left.not())).isEqualTo(2 - rank(left));
            for (final Truth right : Truth.values()) {
                assertThat(left.and(right)).isEqualTo(of(Math.min(rank(left), rank(right))));
                assertThat(left.or(right)).isEqualTo(of(Math.max(rank(left), rank(right))));
            }
        }
        assertThat(Truth.UNKNOWN.not()).isEqualTo(Truth.UNKNOWN);
        assertThat(Truth.of(true)).isEqualTo(Truth.TRUE);
        assertThat(Truth.of(false)).isEqualTo(Truth.FALSE);
    }

    @Test
    @DisplayName("all and any fold every list of up to four truths like and and or, empty all true, empty any false")
    void folds() {
        assertThat(Truth.all(List.of())).isEqualTo(Truth.TRUE);
        assertThat(Truth.any(List.of())).isEqualTo(Truth.FALSE);
        final List<List<Truth>> lists = new ArrayList<>();
        lists.add(List.of());
        for (int length = 1; length <= 4; length++) {
            final List<List<Truth>> next = new ArrayList<>();
            for (final List<Truth> list : lists) {
                if (list.size() == length - 1) {
                    for (final Truth truth : Truth.values()) {
                        final List<Truth> longer = new ArrayList<>(list);
                        longer.add(truth);
                        next.add(longer);
                    }
                }
            }
            lists.addAll(next);
        }
        for (final List<Truth> list : lists) {
            Truth all = Truth.TRUE;
            Truth any = Truth.FALSE;
            for (final Truth truth : list) {
                all = all.and(truth);
                any = any.or(truth);
            }
            assertThat(Truth.all(list)).as("all of %s", list).isEqualTo(all);
            assertThat(Truth.any(list)).as("any of %s", list).isEqualTo(any);
        }
    }
}
