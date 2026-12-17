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

package de.splatgames.parison.map.tiled;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.map.tiled.json.QtJson;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests of {@link TiledNumbers} and of the JSON numbers of {@link QtJson}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
class TiledNumbersTest {

    @Test
    @DisplayName("numbers are written as Qt's default format writes them where six digits keep them, else with more")
    void formats() {
        assertThat(TiledNumbers.format(94.0)).isEqualTo("94");
        assertThat(TiledNumbers.format(0.30)).isEqualTo("0.3");
        assertThat(TiledNumbers.format(-0.3)).isEqualTo("-0.3");
        assertThat(TiledNumbers.format(11234.25)).isEqualTo("11234.25");
        assertThat(TiledNumbers.format(5286.7984)).isEqualTo("5286.7984");
        assertThat(TiledNumbers.format(166.7984)).isEqualTo("166.7984");
        assertThat(TiledNumbers.format(772.1747)).isEqualTo("772.1747");
        assertThat(TiledNumbers.format(100.123456)).isEqualTo("100.123456");
        assertThat(TiledNumbers.format(0.1 + 0.2)).isEqualTo("0.30000000000000004");
        assertThat(TiledNumbers.format(123456.0)).isEqualTo("123456");
        assertThat(TiledNumbers.format(1234567.0)).isEqualTo("1234567");
        assertThat(TiledNumbers.format(1234500.0)).isEqualTo("1.2345e+06");
        assertThat(TiledNumbers.format(1e6)).isEqualTo("1e+06");
        assertThat(TiledNumbers.format(1e-5)).isEqualTo("1e-05");
        assertThat(TiledNumbers.format(0.0001)).isEqualTo("0.0001");
        assertThat(TiledNumbers.format(1.5e-120)).isEqualTo("1.5e-120");
        assertThat(TiledNumbers.format(0.0)).isEqualTo("0");
        assertThat(TiledNumbers.format(-0.0)).isEqualTo("-0");
        assertThat(TiledNumbers.format(42L)).isEqualTo("42");
    }

    @Test
    @DisplayName("numbers Tiled wrote are read, with white space around them")
    void parses() {
        assertThat(TiledNumbers.parseDouble(" 0.30 ")).isEqualTo(0.3);
        assertThat(TiledNumbers.parseDouble("-1e-05")).isEqualTo(-1e-5);
        assertThat(TiledNumbers.parseInt(" 7")).isEqualTo(7);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "NaN", "Infinity", "0x1p3", "1d", "1f", "1e999", "abc"})
    @DisplayName("text that is not a finite decimal number is refused")
    void refuses(@NotNull final String text) {
        assertThatThrownBy(() -> TiledNumbers.parseDouble(text)).isInstanceOf(NumberFormatException.class);
    }

    @Test
    @DisplayName("JSON numbers are written whole where they are whole, else in their shortest form")
    void jsonNumbers() {
        assertThat(QtJson.number(1024.0)).isEqualTo("1024");
        assertThat(QtJson.number(-256.0)).isEqualTo("-256");
        assertThat(QtJson.number(128.5)).isEqualTo("128.5");
        assertThat(QtJson.number(0.1)).isEqualTo("0.1");
    }
}
