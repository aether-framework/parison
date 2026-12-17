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

package de.splatgames.parison.dialog.export;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.dialog.api.DialogApi;
import de.splatgames.parison.dialog.document.DialogDocument;
import de.splatgames.parison.dialog.play.RandomTalk;
import de.splatgames.parison.dialog.play.Talk;
import de.splatgames.parison.dialog.play.TalkServices;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusedException;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.testing.Seeds;
import de.splatgames.parison.npc.api.speech.Answer;
import de.splatgames.parison.translation.api.TranslationApi;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests {@link ScreenplayFormat}: every word is on the page or a missing one is said, in any load order alike.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@DisplayName("ScreenplayFormat")
final class ScreenplayFormatTest {

    /**
     * The format under test.
     */
    @NotNull
    private static final ScreenplayFormat FORMAT = new ScreenplayFormat();

    /**
     * Returns the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.rangeClosed(1, 300).toArray());
    }

    /**
     * Writes a conversation as a screenplay.
     *
     * @param dialog the conversation
     * @param texts  its texts
     * @return the pages by file name
     */
    @NotNull
    private static FileSet write(@NotNull final DialogDocument dialog,
                                 @NotNull final Map<String, Map<String, String>> texts) {
        return FORMAT.write(dialog, ExportCases.project(dialog, texts));
    }

    @ParameterizedTest(name = "seed {0}")
    @MethodSource("seeds")
    @DisplayName("every written word is on its language's page, the same in any order the conversation was stored in")
    void everyWordIsOnThePage(final long seed) {
        final Random random = new Random(seed);
        final DialogDocument dialog = new RandomTalk(random, false).dialog(30);
        final Map<String, Map<String, String>> texts = ExportCases.texts(dialog, random);
        final FileSet pages = write(dialog, texts);
        texts.values().forEach(words -> words.forEach((language, text) -> {
            if (!text.isBlank()) {
                assertThat(pages.text(language + ".md")).contains(ScreenplayFormat.escaped(text.strip()));
            }
        }));
        final Map.Entry<DialogDocument, Map<String, Map<String, String>>> mixed = ExportCases.mixed(dialog, texts,
                random);
        final FileSet again = write(mixed.getKey(), mixed.getValue());
        assertThat(again.paths()).isEqualTo(pages.paths());
        pages.paths().forEach(path -> assertThat(again.text(path)).isEqualTo(pages.text(path)));
    }

    @Test
    @DisplayName("a missing word says whether it is missing in this language only or everywhere")
    void missingWordsAreSaid() {
        final DialogDocument dialog = Talk.dialog(Talk.line("hello"), Talk.choice("ask", Answer.builder("yes").build(),
                Answer.builder("no").build()));
        final FileSet pages = write(dialog, Map.of("n.hello", Map.of("en", "Hi", "de", "Hallo"),
                "n.ask.a.yes", Map.of("en", "Yes")));

        assertThat(pages.paths()).containsExactlyInAnyOrder("de.md", "en.md");
        assertThat(pages.text("de.md")).contains("Hallo").contains("*(noch nicht auf Deutsch geschrieben)*")
                .contains("- *(noch nicht geschrieben)*");
        assertThat(pages.text("en.md")).contains("- Yes").contains("- *(not written yet)*");
    }

    @Test
    @DisplayName("markup typed into a line is shown as typed, and the page of an empty conversation is English")
    void markupIsEscaped() {
        final DialogDocument dialog = Talk.dialog(Talk.line("hello"));
        final String page = write(dialog, Map.of("n.hello", Map.of("en", "# *big* <b>[x]</b> | `y` _z_")))
                .text("en.md");

        assertThat(page).contains("\\# \\*big\\* \\<b\\>\\[x\\]\\</b\\> \\| \\`y\\` \\_z\\_");
        assertThat(write(Talk.dialog(List.of()), Map.of()).paths()).containsExactly("en.md");
    }

    @Test
    @DisplayName("a line of a text that would begin a heading, a list or a rule is shown as typed")
    void blockMarkupIsEscaped() {
        assertThat(ScreenplayFormat.escaped("Hi\n---")).isEqualTo("Hi\n\\---");
        assertThat(ScreenplayFormat.escaped("Hi\n===\n- one\n+ two\n  12. three\n4) four\n~~~\n> five"))
                .isEqualTo("Hi\n\\===\n\\- one\n\\+ two\n  12\\. three\n4\\) four\n\\~~~\n\\> five");
        assertThat(ScreenplayFormat.escaped("a - b 3. c")).isEqualTo("a - b 3. c");
        final String page = write(Talk.dialog(Talk.line("hello")), Map.of("n.hello", Map.of("en", "Hi\n---")))
                .text("en.md");
        assertThat(page).contains("Hi\n\\---").doesNotContain("Hi\n---");
    }

    @Test
    @DisplayName("without Translation the screenplay refuses instead of printing a page without words")
    void refusesWithoutTranslation() {
        final DialogDocument dialog = Talk.dialog(Talk.line("hello"));

        final FormatContext context = ExportCases.context(List.of(new ProjectDocument<>(DialogApi.TYPE, "d1", "Talk",
                dialog)), TalkServices.playing().without(TranslationApi.STRINGS));

        assertThatThrownBy(() -> FORMAT.write(dialog, context)).isInstanceOf(FormatRefusedException.class)
                .hasMessageContaining("Translation module does not answer");
    }
}
