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

package de.splatgames.parison.story.format;

import static org.assertj.core.api.Assertions.assertThat;

import com.code_intelligence.jazzer.junit.FuzzTest;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Fuzzes the escaping: whatever somebody types is shown as it is and never means anything.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MarkdownTextFuzzTest {

    /**
     * The longest text one invocation looks at, in characters.
     */
    private static final int MAX_LENGTH = 16_384;

    /**
     * The marks that begin or end a direction of writing; the writer may add ends of them to a line.
     */
    private static final String DIRECTION_ENDS = "[\u202C\u2069]+$";

    /**
     * Created by the test engine.
     */
    MarkdownTextFuzzTest() {
    }

    /**
     * Checks that a text typed as UTF-16, halves of pairs included, comes back.
     *
     * @param data the characters, two bytes each
     */
    @FuzzTest(maxDuration = "2m")
    void typedCharactersComeBack(@NotNull final byte[] data) {
        check(new String(data, StandardCharsets.UTF_16BE));
        final StringBuilder raw = new StringBuilder();
        for (int index = 0; index + 1 < data.length; index += 2) {
            raw.append((char) (((data[index] & 0xFF) << 8) | (data[index + 1] & 0xFF)));
        }
        check(raw.toString());
    }

    /**
     * Checks that a text typed as UTF-8 comes back.
     *
     * @param data the text
     */
    @FuzzTest(maxDuration = "2m")
    void typedTextComesBack(@NotNull final byte[] data) {
        check(new String(data, StandardCharsets.UTF_8));
    }

    /**
     * Checks every way a text is written.
     *
     * @param unbounded the typed text
     */
    static void check(@NotNull final String unbounded) {
        final String typed = unbounded.substring(0, Math.min(unbounded.length(), MAX_LENGTH));
        final List<List<String>> shown = new ArrayList<>();
        for (final String paragraph : MarkdownText.paragraphs(typed)) {
            shown.add(ShownMarkdown.lines(paragraph).stream().map(MarkdownTextFuzzTest::withoutEnds).toList());
        }
        final List<List<String>> expected = ShownMarkdown.expected(typed);
        assertThat(shown).isEqualTo(expected.stream()
                .map(lines -> lines.stream().map(MarkdownTextFuzzTest::withoutEnds).toList()).toList());

        final String line = MarkdownText.line(typed);
        assertThat(line).doesNotContain("\n", "\r");
        final String words = ShownMarkdown.text(line).replaceAll("[ \t]", "");
        assertThat(withoutEnds(words)).isEqualTo(withoutEnds(String.join("", expected.stream()
                .flatMap(List::stream).toList()).replaceAll("[ \t]", "")));
        assertThat(ShownMarkdown.text(MarkdownText.shortened(typed, 20)).codePoints()
                .filter(point -> point < 0x202A || point > 0x2069).count()).isLessThanOrEqualTo(21);
    }

    /**
     * Drops the ends of directions of writing at the end of a line.
     *
     * @param line the line
     * @return the line without them
     */
    @NotNull
    private static String withoutEnds(@NotNull final String line) {
        return line.replaceAll(DIRECTION_ENDS, "");
    }
}
