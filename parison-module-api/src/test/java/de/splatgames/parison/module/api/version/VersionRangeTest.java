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

package de.splatgames.parison.module.api.version;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * Tests the syntax and the matching rules of {@link VersionRange}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class VersionRangeTest {

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "^1.2.3            | 1.2.3  | true",
        "^1.2.3            | 1.9.0  | true",
        "^1.2.3            | 2.0.0  | false",
        "^1.2.3            | 1.2.2  | false",
        "^1.2              | 1.2.0  | true",
        "^1                | 1.99.0 | true",
        "^0.2.3            | 0.2.9  | true",
        "^0.2.3            | 0.3.0  | false",
        "^0.0.3            | 0.0.3  | true",
        "^0.0.3            | 0.0.4  | false",
        "~1.2.3            | 1.2.9  | true",
        "~1.2.3            | 1.3.0  | false",
        "~1.2              | 1.2.0  | true",
        "1.2.3             | 1.2.3  | true",
        "1.2.3             | 1.2.4  | false",
        "=1.2.3            | 1.2.3  | true",
        ">=1.0.0 <2.0.0    | 1.5.0  | true",
        ">=1.0.0 <2.0.0    | 2.0.0  | false",
        ">1.0.0            | 1.0.0  | false",
        "<=1.0.0           | 1.0.0  | true",
    })
    @DisplayName("matches release versions by its comparators")
    void matchesReleases(@NotNull final String range, @NotNull final String version, final boolean expected) {
        assertThat(VersionRange.parse(range).matches(SemanticVersion.parse(version))).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "^1.0.0                | 2.0.0-rc.1   | false",
        "^1.0.0                | 1.5.0-rc.1   | false",
        ">=2.0.0-rc.1 <3.0.0   | 2.0.0-rc.2   | true",
        ">=2.0.0-rc.1 <3.0.0   | 2.0.0        | true",
        ">=2.0.0-rc.1 <3.0.0   | 2.1.0-beta   | false",
        "^1.2.3-beta.2         | 1.2.3-beta.4 | true",
        "^1.2.3-beta.2         | 1.2.3-alpha  | false",
    })
    @DisplayName("matches a pre-release only when a comparator names a pre-release of the same version")
    void matchesPreReleasesOnlyWhenNamed(@NotNull final String range, @NotNull final String version,
                                         final boolean expected) {
        assertThat(VersionRange.parse(range).matches(SemanticVersion.parse(version))).isEqualTo(expected);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "''              | Invalid version range \"\": the range is empty",
        "'>=1.0.0  <2.0.0' | Invalid version range \">=1.0.0  <2.0.0\": comparators are separated by exactly one space",
        "' ^1.0'         | Invalid version range \" ^1.0\": comparators are separated by exactly one space",
    })
    @DisplayName("rejects malformed ranges and names the comparator")
    void rejectsMalformed(@NotNull final String text, @NotNull final String message) {
        assertThatThrownBy(() -> VersionRange.parse(text))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
        assertThat(VersionRange.isValid(text)).isFalse();
    }

    @Test
    @DisplayName("names the offending comparator and the version problem")
    void namesTheComparator() {
        assertThatThrownBy(() -> VersionRange.parse("^1.x")).hasMessage("Invalid version range \"^1.x\": "
                + "comparator \"^1.x\": Invalid version \"1.x.0\": \"x\" is not a number");
        assertThatThrownBy(() -> VersionRange.parse(">=1.0")).hasMessage("Invalid version range \">=1.0\": "
                + "comparator \">=1.0\": Invalid version \"1.0\": expected MAJOR.MINOR.PATCH, for example 1.0.0");
        assertThatThrownBy(() -> VersionRange.parse("^1.2-rc.1")).hasMessage("Invalid version range "
                + "\"^1.2-rc.1\": comparator \"^1.2-rc.1\": a pre-release needs a complete version");
    }

    @Test
    @DisplayName("is equal by text, prints its text and encodes as its text")
    void equalsByText() {
        assertThat(VersionRange.parse("^1.2")).isEqualTo(VersionRange.parse("^1.2")).hasToString("^1.2");
        assertThat(VersionRange.isValid("^1.2")).isTrue();
        assertThat(VersionRange.isValid(null)).isFalse();
        assertThat(VersionRange.CODEC.encodeStart(JsonNodeOps.INSTANCE, VersionRange.parse("~1.0")).result())
                .hasValueSatisfying(node -> assertThat(node).hasToString("\"~1.0\""));
        assertThat(VersionRange.CODEC.parse(JsonNodeOps.INSTANCE, JsonNodeOps.INSTANCE.createString("")).error())
                .hasValue("Invalid version range \"\": the range is empty");
    }

    @Test
    @DisplayName("rejects null")
    void rejectsNull() {
        assertThatThrownBy(() -> VersionRange.parse(null)).hasMessage("text");
        assertThatThrownBy(() -> VersionRange.parse("^1").matches(null)).hasMessage("version");
    }
}
