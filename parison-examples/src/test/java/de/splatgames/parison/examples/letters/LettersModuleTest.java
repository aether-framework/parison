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
package de.splatgames.parison.examples.letters;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.IntegrationOutcome;
import de.splatgames.parison.module.api.extension.ModulePresence;
import de.splatgames.parison.module.api.testing.ModuleTester;
import de.splatgames.parison.module.api.version.SemanticVersion;
import de.splatgames.parison.translation.api.TranslationApi;
import de.splatgames.parison.translation.api.owned.OwnedSlot;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the example module whose letters have their texts in Translation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LettersModuleTest {

    /**
     * Creates the test.
     */
    LettersModuleTest() {
    }

    /**
     * The module names its texts to Translation.
     */
    @Test
    @DisplayName("the module contributes the texts of its letters to Translation")
    void contributesItsTexts() {
        final IntegrationOutcome outcome = ModuleTester.of(LettersModule.class).integrate(new ModulePresence(
                ModuleId.of("core.translation"), SemanticVersion.parse("0.1.0"), "Translation",
                List.of(TranslationApi.TEXT_OWNERS)));

        assertThat(outcome.failed()).isFalse();
        assertThat(outcome.contributions()).singleElement()
                .satisfies(contribution -> assertThat(contribution.point()).isEqualTo(TranslationApi.TEXT_OWNERS));
    }

    /**
     * A paragraph's text keeps its name wherever the paragraph is moved.
     */
    @Test
    @DisplayName("every paragraph has one text, named after its stable id, in reading order")
    void namesTextsAfterStableIds() {
        final Letter.Paragraph greeting = new Letter.Paragraph("p1", "The greeting");
        final Letter.Paragraph farewell = new Letter.Paragraph("p2", "The last line");

        assertThat(LetterTexts.of(new Letter(List.of(farewell, greeting))).items()).containsExactly(
                OwnedSlot.of("paragraph.p2").context("The last line"),
                OwnedSlot.of("paragraph.p1").context("The greeting"));
    }
}
