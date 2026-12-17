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

package de.splatgames.parison.module.api;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests the version 7 UUIDs of {@link StableIds}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class StableIdsTest {

    @Test
    @DisplayName("creates version 7 UUIDs whose first 48 bits are the clock's milliseconds")
    void encodesTimeAndVersion() {
        final Clock clock = Clock.fixed(Instant.ofEpochMilli(0x0123_4567_89ABL), ZoneOffset.UTC);

        final String id = StableIds.next(clock);
        final UUID uuid = UUID.fromString(id);

        assertThat(id).startsWith("01234567-89ab-7").hasSize(36).isLowerCase();
        assertThat(uuid.version()).isEqualTo(7);
        assertThat(uuid.variant()).isEqualTo(2);
        assertThat(StableIds.isValid(id)).isTrue();
    }

    @Test
    @DisplayName("creates distinct ids")
    void createsDistinctIds() {
        final Set<String> ids = new HashSet<>();
        for (int index = 0; index < 10_000; index++) {
            ids.add(StableIds.next());
        }

        assertThat(ids).hasSize(10_000).allMatch(StableIds::isValid);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "01234567-89ab-4def-8123-456789abcdef", "01234567-89ab-7def-c123-456789abcdef",
        "01234567-89AB-7def-8123-456789abcdef", "0123456789ab-7def-8123-456789abcdef0",
        "01234567-89ab-7def-8123-456789abcde"})
    @DisplayName("rejects other UUID versions and variants, upper case and malformed text")
    void rejectsInvalidIds(@NotNull final String text) {
        assertThat(StableIds.isValid(text)).isFalse();
    }

    @Test
    @DisplayName("rejects clocks outside the 48-bit range and null")
    void rejectsInvalidClocks() {
        assertThat(StableIds.isValid(null)).isFalse();
        assertThatThrownBy(() -> StableIds.next(Clock.fixed(Instant.ofEpochMilli(-1), ZoneOffset.UTC)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("The clock time -1 ms does not fit into 48 bits");
        assertThatThrownBy(() -> StableIds.next(null)).hasMessage("clock");
    }
}
