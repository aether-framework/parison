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
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Tests parsing, printing and ordering of {@link SemanticVersion}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SemanticVersionTest {

    @ParameterizedTest
    @ValueSource(strings = {"0.0.0", "1.2.3", "10.20.30", "1.0.0-alpha", "1.0.0-rc.1", "1.0.0-x-y.0.a1"})
    @DisplayName("parses valid versions and prints them unchanged")
    void parsesAndPrints(@NotNull final String text) {
        assertThat(SemanticVersion.parse(text)).hasToString(text);
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', value = {
        "1.2              | Invalid version \"1.2\": expected MAJOR.MINOR.PATCH, for example 1.0.0",
        "1.2.3.4          | Invalid version \"1.2.3.4\": expected MAJOR.MINOR.PATCH, for example 1.0.0",
        "v1.2.3           | Invalid version \"v1.2.3\": \"v1\" is not a number",
        "01.2.3           | Invalid version \"01.2.3\": \"01\" has a leading zero",
        "1.2.3+build      | Invalid version \"1.2.3+build\": \"3+build\" is not a number",
        "1.2.3-           | Invalid version \"1.2.3-\": pre-release identifier \"\" is empty",
        "1.2.3-rc..1      | Invalid version \"1.2.3-rc..1\": pre-release identifier \"\" is empty",
        "1.2.3-01         | Invalid version \"1.2.3-01\": pre-release identifier \"01\" has a leading zero",
        "1.2.1234567890   | Invalid version \"1.2.1234567890\": \"1234567890\" is too large",
    })
    @DisplayName("rejects malformed versions and names the violation")
    void rejectsMalformed(@NotNull final String text, @NotNull final String message) {
        assertThatThrownBy(() -> SemanticVersion.parse(text))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(message);
    }

    @Test
    @DisplayName("names a forbidden character of a pre-release identifier")
    void namesForbiddenCharacter() {
        assertThatThrownBy(() -> SemanticVersion.parse("1.2.3-rc_1")).hasMessage("Invalid version \"1.2.3-rc_1\": "
                + "pre-release identifier \"rc_1\" contains '_'; use letters, digits and hyphens");
    }

    @Test
    @DisplayName("orders versions as Semantic Versioning 2.0.0 prescribes")
    void ordersAsSpecified() {
        final List<String> expected = List.of("1.0.0-alpha", "1.0.0-alpha.1", "1.0.0-alpha.beta", "1.0.0-beta",
                "1.0.0-beta.2", "1.0.0-beta.11", "1.0.0-rc.1", "1.0.0", "1.0.1", "1.1.0", "2.0.0", "10.0.0");
        final List<SemanticVersion> versions = new ArrayList<>(expected.stream().map(SemanticVersion::parse)
                .toList());
        Collections.reverse(versions);

        Collections.sort(versions);

        assertThat(versions).map(SemanticVersion::toString).containsExactlyElementsOf(expected);
    }

    @Test
    @DisplayName("is equal by value and consistent with its ordering")
    void equalsByValue() {
        assertThat(SemanticVersion.parse("1.0.0-rc.1")).isEqualTo(SemanticVersion.parse("1.0.0-rc.1"))
                .hasSameHashCodeAs(SemanticVersion.parse("1.0.0-rc.1"))
                .isEqualByComparingTo(SemanticVersion.parse("1.0.0-rc.1"));
        assertThat(SemanticVersion.of(1, 2, 3)).isEqualTo(SemanticVersion.parse("1.2.3"));
        assertThat(SemanticVersion.parse("1.0.0-rc.1").isPreRelease()).isTrue();
        assertThat(SemanticVersion.of(1, 0, 0).isPreRelease()).isFalse();
    }

    @Test
    @DisplayName("rejects negative numbers, bad identifiers and null in the constructor")
    void validatesComponents() {
        assertThatThrownBy(() -> SemanticVersion.of(-1, 0, 0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Version numbers must not be negative: -1.0.0");
        assertThatThrownBy(() -> new SemanticVersion(1, 0, 0, List.of("a b")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Invalid pre-release identifier \"a b\": contains ' '; use letters, digits and hyphens");
        assertThatThrownBy(() -> new SemanticVersion(1, 0, 0, null)).hasMessage("preRelease");
        assertThatThrownBy(() -> SemanticVersion.parse(null)).hasMessage("text");
    }

    @Test
    @DisplayName("encodes as its text and reports malformed text when decoding")
    void encodesAsText() {
        assertThat(SemanticVersion.CODEC.encodeStart(JsonNodeOps.INSTANCE, SemanticVersion.parse("1.2.0-rc.1"))
                .result()).hasValueSatisfying(node -> assertThat(node).hasToString("\"1.2.0-rc.1\""));
        assertThat(SemanticVersion.CODEC.parse(JsonNodeOps.INSTANCE, JsonNodeOps.INSTANCE.createString("1.x.0"))
                .error()).hasValue("Invalid version \"1.x.0\": \"x\" is not a number");
    }
}
