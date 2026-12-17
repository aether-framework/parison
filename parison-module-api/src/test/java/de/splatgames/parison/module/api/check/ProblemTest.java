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

package de.splatgames.parison.module.api.check;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.action.ActionRef;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.fixture.Notes;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the validation of problems and their fixes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ProblemTest {

    /**
     * The place of the problems in the tests.
     */
    private static final Place PLACE = Place.of(DocumentRef.of("019a"), DocumentPath.parse("/lines"));

    /**
     * The action the fixes in the tests run.
     */
    private static final ActionRef<Notes, Notes> SORT = ActionRef.of(ModuleId.of("acme.notes"), "lines_sort", 1,
            Notes.class, Notes.class);

    @Test
    @DisplayName("builds problems of each severity and adds fixes")
    void buildsProblems() {
        final Fix fix = Fix.of("Sort lines", SORT, Notes.empty());
        final Problem problem = Problem.warning("unsorted-lines", PLACE, "The lines are not sorted").withFix(fix);

        assertThat(problem.severity()).isEqualTo(Severity.WARNING);
        assertThat(problem.fixes()).containsExactly(fix);
        assertThat(Problem.error("x", PLACE, "m").severity()).isEqualTo(Severity.ERROR);
        assertThat(Problem.info("x", PLACE, "m").severity()).isEqualTo(Severity.INFO);
        assertThat(PLACE.path()).hasToString("/lines");
    }

    @Test
    @DisplayName("refuses malformed codes, empty or long messages, too many fixes and null")
    void refusesMalformedProblems() {
        final String tooLong = "a".repeat(Problem.MAX_CODE_LENGTH + 1);
        for (final String code : List.of("", "Bad", "a--b", "a-", "-a", "1a", tooLong)) {
            assertThatThrownBy(() -> Problem.error(code, PLACE, "m")).as(code)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> Problem.error("x", PLACE, "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Problem.error("x", PLACE, "m".repeat(Problem.MAX_MESSAGE_LENGTH + 1)))
                .isInstanceOf(IllegalArgumentException.class);
        Problem problem = Problem.error("x", PLACE, "m");
        for (int i = 0; i < Problem.MAX_FIXES; i++) {
            problem = problem.withFix(Fix.of("Fix " + i, SORT, Notes.empty()));
        }
        final Problem full = problem;
        assertThatThrownBy(() -> full.withFix(Fix.of("One more", SORT, Notes.empty())))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Problem.error(null, PLACE, "m")).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Problem.error("x", null, "m")).isInstanceOf(NullPointerException.class);
    }

    @Test
    @DisplayName("a mention shows its words to readers who see its document and neutral words to everyone else")
    void rendersMentionsPerReader() {
        final DocumentRef vault = DocumentRef.of("01vault");
        final DocumentRef rival = DocumentRef.of("01rival");
        final Problem problem = Problem.error("shared-key", PLACE, "The key boss is also held by {holder}; ask {who}.")
                .mentioning(Mention.of("holder", vault, "Final Boss", "another archetype"))
                .mentioning(Mention.of("who", rival, "Rival"));

        assertThat(problem.message()).isEqualTo("The key boss is also held by {holder}; ask {who}.");
        assertThat(problem.text()).isEqualTo("The key boss is also held by Final Boss; ask Rival.");
        assertThat(problem.text(ref -> false)).contains("The key boss is also held by another archetype; ask "
                + Mention.HIDDEN + ".");
        assertThat(problem.text(ref -> ref.equals(vault))).contains("The key boss is also held by Final Boss; ask "
                + Mention.HIDDEN + ".");
        assertThat(problem.withFix(Fix.of("Sort lines", SORT, Notes.empty())).mentions())
                .isEqualTo(problem.mentions());
    }

    @Test
    @DisplayName("a withheld mention hides the whole problem from readers who cannot see its document")
    void withholdsProblemsAboutHiddenDocuments() {
        final DocumentRef other = DocumentRef.of("01other");
        final Problem problem = Problem.warning("mismatch", PLACE, "{other} states the same relation back.")
                .mentioning(Mention.withheld("other", other, "Mira"));

        assertThat(problem.text(ref -> true)).contains("Mira states the same relation back.");
        assertThat(problem.text(ref -> false)).isEmpty();
    }

    @Test
    @DisplayName("a mention's words never open another mention, and unknown braces stay as written")
    void rendersInOnePass() {
        final Problem problem = Problem.info("x", PLACE, "{a} and {b} and {c}")
                .mentioning(Mention.of("a", DocumentRef.of("1"), "{b}"))
                .mentioning(Mention.of("b", DocumentRef.of("2"), "B"));

        assertThat(problem.text()).isEqualTo("{b} and B and {c}");
    }

    @Test
    @DisplayName("refuses mentions the message does not place, twice the same key, malformed keys and too many")
    void refusesMalformedMentions() {
        final DocumentRef ref = DocumentRef.of("1");
        assertThatThrownBy(() -> Problem.error("x", PLACE, "no slot").mentioning(Mention.of("a", ref, "A")))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Problem.error("x", PLACE, "{a}").mentioning(Mention.of("a", ref, "A"))
                .mentioning(Mention.of("a", ref, "B"))).isInstanceOf(IllegalArgumentException.class);
        for (final String key : List.of("", "A", "a b", "1a", "a".repeat(Mention.MAX_KEY_LENGTH + 1))) {
            assertThatThrownBy(() -> Mention.of(key, ref, "A")).as(key).isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> Mention.of("a", ref, "")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Mention.of("a", ref, "A", "line\nbreak"))
                .isInstanceOf(IllegalArgumentException.class);
        final StringBuilder message = new StringBuilder();
        Problem problem;
        for (int i = 0; i <= Problem.MAX_MENTIONS; i++) {
            message.append("{m").append(i).append('}');
        }
        problem = new Problem("x", Severity.ERROR, message.toString(), PLACE, List.of());
        for (int i = 0; i < Problem.MAX_MENTIONS; i++) {
            problem = problem.mentioning(Mention.of("m" + i, ref, "M"));
        }
        final Problem full = problem;
        assertThatThrownBy(() -> full.mentioning(Mention.of("m" + Problem.MAX_MENTIONS, ref, "M")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("shows each language its translation, falls back by subtag and to the module's own message")
    void picksTheTranslationOfALanguage() {
        final DocumentRef rig = DocumentRef.of("01rig");
        final Problem problem = Problem.warning("frame-size", PLACE, "The rig {rig} has frames of 32 × 32 pixels")
                .translated("de", "Das Rig {rig} hat Frames von 32 × 32 Pixeln")
                .translated("ja", "リグ {rig} のフレームは 32 × 32 ピクセルです")
                .mentioning(Mention.of("rig", rig, "Körper", "a rig"));

        assertThat(problem.text("de")).isEqualTo("Das Rig Körper hat Frames von 32 × 32 Pixeln");
        assertThat(problem.text("de-AT")).isEqualTo("Das Rig Körper hat Frames von 32 × 32 Pixeln");
        assertThat(problem.text("DE")).isEqualTo("Das Rig Körper hat Frames von 32 × 32 Pixeln");
        assertThat(problem.text("ja")).isEqualTo("リグ Körper のフレームは 32 × 32 ピクセルです");
        assertThat(problem.text("en")).isEqualTo("The rig Körper has frames of 32 × 32 pixels");
        assertThat(problem.text("fr")).isEqualTo("The rig Körper has frames of 32 × 32 pixels");
        assertThat(problem.messageIn("de")).isEqualTo("Das Rig {rig} hat Frames von 32 × 32 Pixeln");
        assertThat(problem.translations()).containsOnlyKeys("de", "ja");
        assertThat(problem.withFix(Fix.of("Sort lines", SORT, Notes.empty())).translations())
                .isEqualTo(problem.translations());
        assertThat(Problem.error("x", PLACE, "m").translated(Map.of("de", "d", "ja", "j")).translations())
                .containsExactly(Map.entry("de", "d"), Map.entry("ja", "j"));
    }

    @Test
    @DisplayName("refuses a translation without a mention's slot, a bad or repeated tag, a bad text and too many")
    void refusesBrokenTranslations() {
        final DocumentRef rig = DocumentRef.of("01rig");
        final Problem mentioned = Problem.warning("x", PLACE, "The rig {rig}").mentioning(Mention.of("rig", rig,
                "Körper"));
        assertThatThrownBy(() -> mentioned.translated("de", "Das Rig")).isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("{rig}");
        final Problem translated = Problem.warning("x", PLACE, "The rig {rig}").translated("de", "Das Rig");
        assertThatThrownBy(() -> translated.mentioning(Mention.of("rig", rig, "Körper")))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("\"de\"");
        assertThatThrownBy(() -> translated.translated("DE", "Noch eins"))
                .isInstanceOf(IllegalArgumentException.class);
        for (final String tag : List.of("", "de_DE", "-de", "de--x")) {
            assertThatThrownBy(() -> Problem.error("x", PLACE, "m").translated(tag, "t")).as(tag)
                    .isInstanceOf(IllegalArgumentException.class);
        }
        for (final String text : List.of("", " ", "a\nb", "a\rb", "m".repeat(Problem.MAX_MESSAGE_LENGTH + 1))) {
            assertThatThrownBy(() -> Problem.error("x", PLACE, "m").translated("de", text))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThatThrownBy(() -> Problem.error("x", PLACE, "m").translated(null, "t"))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Problem.error("x", PLACE, "m").translated("de", null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> Problem.error("x", PLACE, "m").messageIn(null))
                .isInstanceOf(NullPointerException.class);
        final String[] tags = {"de", "ja", "fr", "es", "it", "nl", "pl", "pt", "sv", "da", "fi", "nb", "cs", "hu",
            "ro", "tr"};
        Problem full = Problem.error("x", PLACE, "m");
        for (final String tag : tags) {
            full = full.translated(tag, "t");
        }
        assertThat(full.translations()).hasSize(Problem.MAX_TRANSLATIONS);
        final Problem atLimit = full;
        assertThatThrownBy(() -> atLimit.translated("ko", "t")).isInstanceOf(IllegalArgumentException.class);
    }
}
