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

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests the syntax rules and accessors of {@link ModuleId}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ModuleIdTest {

    @ParameterizedTest
    @ValueSource(strings = {"core.translation", "acme.xliff-export", "a.b", "studio9.maps.export", "x1.y2-z3"})
    @DisplayName("accepts ids made of lower-case segments, digits and single inner hyphens")
    void acceptsValidIds(@NotNull final String value) {
        assertThat(ModuleId.of(value).value()).isEqualTo(value);
        assertThat(ModuleId.isValid(value)).isTrue();
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "''                    | the id is empty",
        "translation           | the id needs a namespace and a name, for example \"acme.translation\"",
        ".translation          | empty segment at position 0",
        "core..translation     | empty segment at position 5",
        "core.                 | empty segment at position 5",
        "core.-translation     | segment starts with a hyphen at position 5",
        "core.translation-     | segment ends with a hyphen at position 16",
        "core-.translation     | segment ends with a hyphen at position 4",
        "core.trans--lation    | consecutive hyphens at position 11",
        "core.9lives           | segment starts with a digit at position 5",
    })
    @DisplayName("rejects malformed ids and names the first violation")
    void rejectsMalformedIds(@NotNull final String value, @NotNull final String problem) {
        assertThatThrownBy(() -> ModuleId.of(value))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid module id \"" + value + "\": " + problem);
        assertThat(ModuleId.isValid(value)).isFalse();
    }

    @ParameterizedTest
    @ValueSource(strings = {"Core.translation", "core.Translation", "core_x.translation", "core.übersetzung",
        "core translation", "core/translation"})
    @DisplayName("rejects upper-case, underscores, non-ASCII and separators other than the dot")
    void rejectsForeignCharacters(@NotNull final String value) {
        assertThatThrownBy(() -> ModuleId.of(value))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is not allowed");
    }

    @Test
    @DisplayName("accepts an id of exactly the maximum length and rejects one character more")
    void enforcesMaximumLength() {
        final String atLimit = "a." + "b".repeat(ModuleId.MAX_LENGTH - 2);
        final String overLimit = atLimit + "c";

        assertThat(ModuleId.of(atLimit).value()).hasSize(64);
        assertThatThrownBy(() -> ModuleId.of(overLimit))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid module id \"" + overLimit + "\": the id is 65 characters long, the maximum is 64");
    }

    @Test
    @DisplayName("rejects null with a NullPointerException naming the parameter")
    void rejectsNull() {
        assertThatThrownBy(() -> ModuleId.of(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("value");
        assertThat(ModuleId.isValid(null)).isFalse();
    }

    @Test
    @DisplayName("splits the id into the first segment as namespace and the rest as name")
    void splitsNamespaceAndName() {
        assertThat(ModuleId.of("core.translation").namespace()).isEqualTo("core");
        assertThat(ModuleId.of("core.translation").name()).isEqualTo("translation");
        assertThat(ModuleId.of("acme.maps.export").namespace()).isEqualTo("acme");
        assertThat(ModuleId.of("acme.maps.export").name()).isEqualTo("maps.export");
    }

    @Test
    @DisplayName("is equal by value and prints as its value")
    void equalsByValue() {
        assertThat(ModuleId.of("core.translation")).isEqualTo(ModuleId.of("core.translation"));
        assertThat(ModuleId.of("core.translation")).hasSameHashCodeAs(ModuleId.of("core.translation"));
        assertThat(ModuleId.of("core.translation")).isNotEqualTo(ModuleId.of("core.tilemap"));
        assertThat(ModuleId.of("core.translation")).hasToString("core.translation");
    }
}
