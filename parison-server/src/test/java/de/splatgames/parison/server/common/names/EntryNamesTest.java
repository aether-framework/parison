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

package de.splatgames.parison.server.common.names;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.common.web.ApiException;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests {@link EntryNames}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class EntryNamesTest {

    @Test
    @DisplayName("names stay as typed, Unicode and Windows-unsafe characters included")
    void keepsNamesAsTyped() {
        assertThat(EntryNames.require("folder name", "Fragen?")).isEqualTo("Fragen?");
        assertThat(EntryNames.require("folder name", "港町: 第1章")).isEqualTo("港町: 第1章");
        assertThat(EntryNames.require("folder name", ".hidden")).isEqualTo(".hidden");
        assertThat(EntryNames.require("folder name", "a".repeat(100))).hasSize(100);
    }

    @Test
    @DisplayName("separators, control characters, only dots, outer white space and over-long names are refused")
    void refusesUnsafeNames() {
        assertThat(EntryNames.problem("Harbor/Dock"))
                .isEqualTo("contains /, which separates folders; create a folder inside the folder instead");
        assertThat(EntryNames.problem("C:\\Games")).startsWith("contains \\");
        assertThat(EntryNames.problem("..")).startsWith("is made only of dots");
        assertThat(EntryNames.problem(".")).startsWith("is made only of dots");
        assertThat(EntryNames.problem("line\nbreak")).isEqualTo("contains a control character such as a line break");
        assertThat(EntryNames.problem(" Harbor")).isEqualTo("starts or ends with white space");
        assertThat(EntryNames.problem("   ")).isEqualTo("is blank");
        assertThat(EntryNames.problem("a".repeat(101))).isEqualTo("has 101 characters; the maximum is 100");
        assertThat(EntryNames.problem(null)).isEqualTo("is missing");
        assertThatThrownBy(() -> EntryNames.require("document name", "a/b")).isInstanceOf(ApiException.class)
                .hasMessageStartingWith("The document name contains /");
    }

    @Test
    @DisplayName("keys fold case and Unicode composition, so look-alike names clash")
    void foldsCaseAndComposition() {
        assertThat(EntryNames.key("Harbor")).isEqualTo("harbor");
        assertThat(EntryNames.key("HARBOR")).isEqualTo("harbor");
        assertThat(EntryNames.key("Straße")).isEqualTo("strasse");
        assertThat(EntryNames.key("Cafe\u0301")).isEqualTo(EntryNames.key("Caf\u00e9"));
        assertThat(EntryNames.key("港町")).isEqualTo("港町");
    }

    @Test
    @DisplayName("a numbered name stays within 100 characters and never splits a surrogate pair")
    void numbersNames() {
        assertThat(EntryNames.numbered("Harbor", 2)).isEqualTo("Harbor (2)");
        assertThat(EntryNames.numbered("a".repeat(100), 12)).isEqualTo("a".repeat(95) + " (12)");
        final String emoji = "a".repeat(95) + "\uD83D\uDE00\uD83D\uDE00";
        assertThat(EntryNames.numbered(emoji, 2)).isEqualTo("a".repeat(95) + " (2)");
        assertThat(EntryNames.problem(EntryNames.numbered(emoji, 2))).isNull();
        assertThatThrownBy(() -> EntryNames.numbered("Harbor", 1)).isInstanceOf(IllegalArgumentException.class);
    }
}
