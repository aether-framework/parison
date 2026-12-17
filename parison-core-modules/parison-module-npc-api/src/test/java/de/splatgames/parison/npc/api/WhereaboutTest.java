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

package de.splatgames.parison.npc.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.npc.api.reference.CharacterRef;
import de.splatgames.parison.npc.api.schedule.day.Miss;
import de.splatgames.parison.npc.api.schedule.day.MissReason;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the answers about where characters are as values: copied, compared by content, and without {@code null}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class WhereaboutTest {

    /**
     * A character.
     */
    private static final CharacterRef MIRA = CharacterRef.of("019df3a0-0000-7000-8000-000000000001");

    /**
     * Another character.
     */
    private static final CharacterRef ODO = CharacterRef.of("019df3a0-0000-7000-8000-000000000002");

    /**
     * An answer without a position.
     */
    private static final Whereabout.Nowhere HOMELESS = new Whereabout.Nowhere(Whereabout.Reason.NO_HOME, List.of());

    @Test
    @DisplayName("an answer keeps the misses it was made with")
    void nowhereCopies() {
        final List<Miss> misses = new ArrayList<>(List.of(new Miss(Optional.empty(), MissReason.NO_HOME)));
        final Whereabout.Nowhere nowhere = new Whereabout.Nowhere(Whereabout.Reason.NO_HOME, misses);
        misses.clear();

        assertThat(nowhere.misses()).hasSize(1);
        assertThat(nowhere).isNotEqualTo(HOMELESS).isEqualTo(new Whereabout.Nowhere(Whereabout.Reason.NO_HOME,
                nowhere.misses()));
        assertThatThrownBy(() -> nowhere.misses().clear()).isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    @DisplayName("an attendance keeps the order, does not change with its builder and compares by content")
    void attendanceIsAValue() {
        final Attendance.Builder builder = Attendance.builder().unknown(ODO, HOMELESS).unknown(MIRA, HOMELESS);
        final Attendance attendance = builder.build();
        builder.mapFound(false).unknown(CharacterRef.of("019df3a0-0000-7000-8000-000000000003"), HOMELESS);

        assertThat(attendance.mapFound()).isTrue();
        assertThat(attendance.present()).isEmpty();
        assertThat(attendance.unknown()).containsExactly(Map.entry(ODO, HOMELESS), Map.entry(MIRA, HOMELESS));
        assertThatThrownBy(() -> attendance.unknown().clear()).isInstanceOf(UnsupportedOperationException.class);
        assertThat(attendance).isEqualTo(Attendance.builder().unknown(MIRA, HOMELESS).unknown(ODO, HOMELESS).build())
                .hasSameHashCodeAs(Attendance.builder().unknown(MIRA, HOMELESS).unknown(ODO, HOMELESS).build())
                .isNotEqualTo(builder.build());
    }

    @Test
    @DisplayName("null is refused")
    void refusesNull() {
        final Attendance.Builder builder = Attendance.builder();

        assertThatThrownBy(() -> new Whereabout.Here(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Whereabout.Nowhere(null, List.of())).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new Whereabout.Nowhere(Whereabout.Reason.NO_HOME, null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.present(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.unknown(null, HOMELESS)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> builder.unknown(MIRA, null)).isInstanceOf(NullPointerException.class);
    }
}
