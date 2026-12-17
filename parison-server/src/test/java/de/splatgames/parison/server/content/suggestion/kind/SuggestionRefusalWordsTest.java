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
package de.splatgames.parison.server.content.suggestion.kind;

import static org.assertj.core.api.Assertions.assertThat;

import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * The words a person reads when accepting a suggestion is refused by the live editing: a plain sentence for every
 * code the live editing answers, and for one it may answer in the future, never the code itself: no hyphenated code,
 * nothing in parentheses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SuggestionRefusalWordsTest {

    @ParameterizedTest(name = "{0}")
    @ValueSource(strings = {"not-found", "locked", "out-of-bounds", "too-large", "in-use", "unknown-part",
        "invalid-part", "invalid", "conflict", "gone", "exists", "something-new"})
    @DisplayName("every refusal code is told as a sentence that never shows the code")
    void sentence(@NotNull final String code) {
        final String sentence = SuggestionWriter.sentence(code);

        assertThat(sentence).doesNotContain("(").doesNotContain("-").isNotEqualToIgnoringCase(code).endsWith(".");
        assertThat(Character.isUpperCase(sentence.charAt(0))).as(sentence).isTrue();
    }
}
