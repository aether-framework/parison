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

import de.splatgames.parison.module.api.testing.Patience;
import de.splatgames.parison.module.api.testing.Seeds;
import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests how typed text is written as Markdown.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MarkdownTextTest {

    /**
     * Pieces that mean something to Markdown, to HTML or to the direction of writing.
     */
    static final String[] PIECES = {
            "# ", "## ", "#", "- ", "+ ", "* ", "1. ", "12) ", "> ", "```", "~~~", "|", "|---|", "---", "===", ":--",
            "<b>", "</b>", "<!--", "-->", "<script>", "&lt;", "&#35;", "&", "&amp;", "[", "](", ")", "![", "[^1]:",
            "\\", "\\\\", "*", "**", "_", "__", "`", "~~", "$", "$$", "^", "{", "}", "http://", "://", "www.", "\n",
            "\n\n", "\r\n", "\r", "\u2028", "\u0085", "\u000B", "\f", "\t", " ", "    ", "\u3000", "\u202E", "\u202A",
            "\u202C", "\u2066", "\u2067", "\u2069", "\u200F", "\u0000", "\u001B", "\u007F", "\uD800", "\uDC00", "😀",
            "a", "B", "7", "Ä", "海", "ب"
    };

    /**
     * Created by the test engine.
     */
    MarkdownTextTest() {
    }

    @ParameterizedTest
    @DisplayName("a character with a meaning is written so that it has none")
    @CsvSource(delimiter = '\t', quoteCharacter = '"', value = {
            "# Title\t\\# Title",
            "- item\t\\- item",
            "+ item\t\\+ item",
            "1. first\t1\\. first",
            "12) first\t12\\) first",
            "v1. first\tv1. first",
            "---\t\\---",
            "===\t\\===",
            "a - b\ta - b",
            "a | b\ta \\| b",
            "<img src=x>\t&lt;img src=x&gt;",
            "&copy; & &#35;\t&amp;copy; & &amp;\\#35;",
            "[x](y)\t\\[x\\](y)",
            "*a* _b_ `c` ~d~\t\\*a\\* \\_b\\_ \\`c\\` \\~d\\~",
            "back\\slash\tback\\\\slash",
            "see https://example.org\tsee https\\://example.org",
            "see WWW.example.org\tsee WWW\\.example.org",
            "://x\t\\://x",
            "write to mira@example.org\twrite to mira\\@example.org",
            "$5 {x}^2\t\\$5 \\{x\\}\\^2"})
    void escapes(@NotNull final String typed, @NotNull final String written) {
        assertThat(MarkdownText.line(typed)).isEqualTo(written);
        assertThat(MarkdownText.paragraphs(typed)).containsExactly(written);
    }

    @Test
    @DisplayName("line ends stay line ends, an empty line starts a paragraph, white space around a line is kept")
    void keepsLines() {
        assertThat(MarkdownText.paragraphs("\r\n\none\ntwo  \r\n    three\n \t \n\n\u3000four\n"))
                .containsExactly("one\\\ntwo &#32;\\\n&#32;   three", "\u3000four");
        assertThat(MarkdownText.paragraphs(" \n\t\n")).isEmpty();
        assertThat(MarkdownText.line(" \n one\r\ntwo\u2028three \n")).isEqualTo("one two three");
    }

    @Test
    @DisplayName("a turned direction of writing ends with its line")
    void endsDirections() {
        assertThat(MarkdownText.line("a\u202Eb")).isEqualTo("a\u202Eb\u202C");
        assertThat(MarkdownText.line("\u2067a\u202Bb")).isEqualTo("\u2067a\u202Bb\u202C\u2069");
        assertThat(MarkdownText.line("\u2067a\u202Bb\u2069c")).isEqualTo("\u2067a\u202Bb\u2069c");
        assertThat(MarkdownText.line("\u202Ea\u202Cb")).isEqualTo("\u202Ea\u202Cb");
        assertThat(MarkdownText.paragraphs("\u202Ea\nb")).containsExactly("\u202Ea\u202C\\\nb");
    }

    @Test
    @DisplayName("a control character and half of a pair become the replacement character, an emoji stays")
    void replacesUnprintable() {
        assertThat(MarkdownText.line("a\u0000b\u001B\u007F\uD83D c \uDE00 😀\ttab"))
                .isEqualTo("a�b��� c � 😀\ttab");
    }

    @Test
    @DisplayName("a shortened text ends with an ellipsis, never halves a character and still has no meaning")
    void shortens() {
        assertThat(MarkdownText.shortened("😀😀😀", 2))
                .isEqualTo("😀😀…");
        assertThat(MarkdownText.shortened("one two", 4)).isEqualTo("one…");
        assertThat(MarkdownText.shortened("one", 3)).isEqualTo("one");
        assertThat(MarkdownText.shortened("a\u202Ebc", 2)).isEqualTo("a\u202E…\u202C");
        assertThat(MarkdownText.isLonger(" one ", 3)).isFalse();
        assertThat(MarkdownText.isLonger("ones", 3)).isTrue();
    }

    @Test
    @DisplayName("the longest text of one kind of character takes no time worth mentioning")
    void isLinear() {
        Assertions.assertTimeout(Patience.of(Duration.ofSeconds(5)), () -> {
            for (final String piece : List.of("\u202A\u2069", "\u2066", "*", "\n", "www.", "1", " ", ":/")) {
                MarkdownText.paragraphs("\u202A".repeat(50_000) + piece.repeat(50_000 / piece.length()));
                MarkdownText.line(piece.repeat(100_000 / piece.length()));
            }
        });
    }

    @ParameterizedTest(name = "seed {0}")
    @DisplayName("hostile pieces in any order come back as they were typed")
    @MethodSource("seeds")
    void piecesComeBack(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 100; round++) {
            final StringBuilder typed = new StringBuilder();
            for (int left = random.nextInt(12); left >= 0; left--) {
                typed.append(PIECES[random.nextInt(PIECES.length)]);
            }
            MarkdownTextFuzzTest.check(typed.toString());
        }
    }

    /**
     * Lists the seeds.
     *
     * @return the seeds of this run
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(20, LongStream.range(1, 401).toArray());
    }
}
