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

package de.splatgames.parison.server.content.problem.service;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.module.api.check.Mention;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests that stored translations of a problem's message read back for each reader without telling what the reader
 * may not see.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProblemTranslationsTest {

    /**
     * Creates the test.
     */
    ProblemTranslationsTest() {
    }

    @Test
    @DisplayName("fills each translation's slots, in the reader's own language for the neutral hidden words")
    void fillsSlotsPerReader() {
        final String translations = ProblemTranslations.write(Map.of("de", "Verweist auf {doc}.", "ja-JP",
                "{doc} を指しています。", "fr", "Renvoie à {doc}."));
        final String mentions = ProblemMentions.write(List.of(new Mention("doc", DocumentRef.of("01a"), "Mira",
                Mention.HIDDEN)));

        assertThat(ProblemTranslations.render(translations, mentions, id -> true)).containsExactly(
                Map.entry("de", "Verweist auf Mira."), Map.entry("fr", "Renvoie à Mira."),
                Map.entry("ja-JP", "Mira を指しています。"));
        assertThat(ProblemTranslations.render(translations, mentions, id -> false)).containsExactly(
                Map.entry("de", "Verweist auf ein Dokument, das du nicht sehen kannst."),
                Map.entry("fr", "Renvoie à " + Mention.HIDDEN + "."),
                Map.entry("ja-JP", "表示できないドキュメント を指しています。"));
    }

    @Test
    @DisplayName("withholds every translation with the problem, and reads none from a damaged row")
    void withholdsAndSurvivesDamage() {
        final String translations = ProblemTranslations.write(Map.of("de", "{doc} ist ein Rivale."));
        final String withheld = ProblemMentions.write(List.of(new Mention("doc", DocumentRef.of("01a"), "Mira",
                null)));

        assertThat(ProblemTranslations.render(translations, withheld, id -> false)).isEmpty();
        assertThat(ProblemTranslations.render(translations, withheld, id -> true))
                .containsExactly(Map.entry("de", "Mira ist ein Rivale."));
        assertThat(ProblemTranslations.render("{not json", withheld, id -> true)).isEmpty();
        assertThat(ProblemTranslations.render("[1]", null, id -> true)).isEmpty();
        assertThat(ProblemTranslations.render(null, withheld, id -> true)).isEmpty();
        assertThat(ProblemTranslations.write(Map.of())).isNull();
    }
}
