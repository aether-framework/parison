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

package de.splatgames.parison.module.api.parts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.code_intelligence.jazzer.junit.FuzzTest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests {@link PartKey}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class PartKeyTest {

    @ParameterizedTest
    @ValueSource(strings = {"head", "grid/ground/3,-2", "objects/12,4", "grid/019a-b_c.d/0:1", "a1-b2/X"})
    @DisplayName("a key of a kind name and segments of letters, digits and . _ , : - is valid")
    void acceptsKeys(@NotNull final String text) {
        assertThat(PartKey.isValid(text)).isTrue();
        assertThat(PartKey.of(text).value()).isEqualTo(text);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "Grid/a", "1grid", "grid-/a", "grid--x/a", "grid/", "grid//a", "/grid", "grid/./a",
        "grid/../a", "grid/a b", "grid/ä", "grid/a/b?c", "grid\\a"})
    @DisplayName("a key with a bad kind name, an empty or dot segment, or another character is refused")
    void refusesKeys(@NotNull final String text) {
        assertThat(PartKey.isValid(text)).isFalse();
        assertThat(PartKey.problem(text)).isNotBlank();
        assertThatThrownBy(() -> PartKey.of(text)).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining(text.isEmpty() ? "empty" : text);
    }

    @Test
    @DisplayName("a key has at most 128 characters")
    void boundsLength() {
        final String atLimit = "grid/" + "a".repeat(123);
        assertThat(atLimit).hasSize(128);
        assertThat(PartKey.isValid(atLimit)).isTrue();
        assertThatThrownBy(() -> PartKey.of(atLimit + "a")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("at most 128 characters");
    }

    @Test
    @DisplayName("the kind is the first segment")
    void namesKind() {
        assertThat(PartKey.of("grid/ground/0,0").kind()).isEqualTo("grid");
        assertThat(PartKey.of("head").kind()).isEqualTo("head");
    }

    @Test
    @DisplayName("keys sort by their text, character by character")
    void sorts() {
        final List<PartKey> keys = new ArrayList<>(List.of(PartKey.of("grid/b"), PartKey.of("grid/A"),
                PartKey.of("grid/a,1"), PartKey.of("grid/a")));
        Collections.sort(keys);

        assertThat(keys).extracting(PartKey::value).containsExactly("grid/A", "grid/a", "grid/a,1", "grid/b");
        assertThat(PartKey.of("grid/a")).hasToString("grid/a").isEqualTo(PartKey.of("grid/a"));
    }

    @Test
    @DisplayName("null is refused")
    void refusesNull() {
        assertThatThrownBy(() -> PartKey.of(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> PartKey.isValid(null)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> PartKey.problem(null)).isInstanceOf(NullPointerException.class);
    }

    @FuzzTest(maxDuration = "10s")
    void checkingNeverThrows(@NotNull final byte[] data) {
        final String text = new String(data, StandardCharsets.UTF_8);
        final String problem = PartKey.problem(text);

        assertThat(PartKey.isValid(text)).isEqualTo(problem == null);
        if (problem == null) {
            assertThat(PartKey.of(text).value()).isEqualTo(text);
            assertThat(text.length()).isBetween(1, PartKey.MAX_LENGTH);
        } else {
            assertThatThrownBy(() -> PartKey.of(text)).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
