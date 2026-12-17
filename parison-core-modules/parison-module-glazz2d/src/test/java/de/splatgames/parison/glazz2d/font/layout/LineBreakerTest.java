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

package de.splatgames.parison.glazz2d.font.layout;

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.parison.glazz2d.font.BmFont;
import de.splatgames.parison.glazz2d.font.BmFontReader;
import de.splatgames.parison.glazz2d.font.TestFonts;
import de.splatgames.parison.module.api.testing.Seeds;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.stream.LongStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests {@link LineBreaker} against a reference written from the rules alone: Latin text breaks after spaces,
 * Japanese text between any two characters, no line starts with closing punctuation or a small kana and none ends
 * with an opening bracket, and a word wider than the box is cut where it must.
 *
 * @author Erik Pförtner
 */
final class LineBreakerTest {

    /**
     * Characters no line may start with, as the reference knows them.
     */
    private static final String NO_START = "、。，．！？」』）〉》】ー…‥・ぁぃぅぇぉっゃゅょゎァィゥェォッャュョヮ!?,.:;)";

    /**
     * Characters no line may end with, as the reference knows them.
     */
    private static final String NO_END = "「『（〈《【(";

    /**
     * Kana and kanji the generator writes.
     */
    private static final String KANA = "あいうえおかきくけこさしすせそたちつてとなにぬねのはひふへほまみむめもやゆよらりるれろわをん"
            + "アイウエオカキクケコサシスセソタチツテトナニヌネノ天気今日明山川花海空";

    /**
     * Small kana and prolonged sound marks the generator writes.
     */
    private static final String SMALL = "ぁぃぅぇぉっゃゅょァィゥェォッャュョー";

    /**
     * Closing punctuation the generator writes.
     */
    private static final String CLOSING = "、。！？」』）";

    /**
     * Opening brackets the generator writes.
     */
    private static final String OPENING = "「『（";

    /**
     * Creates the test.
     */
    LineBreakerTest() {
        // Nothing to set up.
    }

    /**
     * Breaks English text the way the engine does, at spaces, with the real font.
     */
    @Test
    void breaksLatinAtSpaces() {
        final BmFont font = TestFonts.starely();
        // "Hello there" is 6+6+3+3+6+3+... wide; a box of 40 pixels holds one word per line.
        assertThat(LineBreaker.lines("Hello there friend", 40, font, Locale.ENGLISH))
                .containsExactly("Hello", "there", "friend");
        assertThat(LineBreaker.lines("", 40, font, Locale.ENGLISH)).isEmpty();
        assertThat(LineBreaker.lines("one\n\ntwo", 400, font, Locale.ENGLISH)).containsExactly("one", "", "two");
    }

    /**
     * Keeps closing punctuation and small kana off the start of a line, and opening brackets off its end.
     */
    @Test
    void holdsKinsoku() {
        final BmFont font = font(new Random(1), 10);
        // Four glyphs per line; the fifth is a closing mark, so the first line ends one glyph earlier.
        final List<String> lines = LineBreaker.lines("あいうえ。おか", 40, font, Locale.JAPANESE);
        assertThat(lines).containsExactly("あいう", "え。おか");
        assertThat(LineBreaker.lines("あいう「えおか", 40, font, Locale.JAPANESE)).containsExactly("あいう",
                "「えおか");
    }

    /**
     * The seeds of the property test.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(4, 2, 3, 5, 7, 11, 13, 17, 19, 23, 29, 31, 37, 41, 43, 47, 53);
    }

    /**
     * Random English, Japanese and mixed texts in random boxes: the lines equal the reference's, no line is wider
     * than the box unless it is one glyph, no character is lost or added, and where every unbreakable cluster fits,
     * kinsoku holds at every break.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @MethodSource("seeds")
    void matchesTheReference(final long seed) {
        final Random random = new Random(seed);
        for (int round = 0; round < 400; round++) {
            final int advance = 4 + random.nextInt(9);
            final BmFont font = font(random, advance);
            final String text = text(random);
            final int width = random.nextInt(4) == 0 ? 1 + random.nextInt(advance * 2)
                    : advance * (3 + random.nextInt(30));
            final Locale locale = random.nextBoolean() ? Locale.JAPANESE : Locale.ENGLISH;
            final List<String> lines = LineBreaker.lines(text, width, font, locale);
            final String context = "seed " + seed + " round " + round + " width " + width + " text <" + text + ">";
            assertThat(lines).as(context).isEqualTo(Reference.lines(text, width, font));
            for (final String line : lines) {
                assertThat(font.width(line) <= width || line.codePointCount(0, line.length()) == 1)
                        .as(context + " line <" + line + ">").isTrue();
            }
            assertThat(String.join("", lines).replace(" ", "")).as(context)
                    .isEqualTo(text.replace(" ", "").replace("\n", ""));
            if (width >= advance * 8) {
                for (int index = 1; index < lines.size(); index++) {
                    final String before = lines.get(index - 1);
                    final String after = lines.get(index);
                    if (before.isEmpty() || after.isEmpty()) {
                        continue;
                    }
                    assertThat(NO_START.indexOf(after.codePointAt(0))).as(context + " starts <" + after + ">")
                            .isNegative();
                    assertThat(NO_END.indexOf(before.codePointBefore(before.length())))
                            .as(context + " ends <" + before + ">").isNegative();
                }
            }
        }
    }

    /**
     * Makes a random text: English words, Japanese runs or both, with paragraph breaks now and then. Kinsoku marks
     * never come more than two in a row, so every unbreakable cluster stays short.
     *
     * @param random the random source
     * @return the text
     */
    @NotNull
    private static String text(@NotNull final Random random) {
        final StringBuilder text = new StringBuilder();
        final int kind = random.nextInt(3);
        final int parts = random.nextInt(14);
        for (int part = 0; part < parts; part++) {
            final boolean latin = kind == 0 || (kind == 2 && random.nextBoolean());
            if (latin) {
                if (!text.isEmpty() && text.charAt(text.length() - 1) != '\n') {
                    text.append(" ".repeat(1 + random.nextInt(2)));
                }
                final int length = random.nextInt(10) == 0 ? 15 + random.nextInt(30) : 1 + random.nextInt(9);
                for (int letter = 0; letter < length; letter++) {
                    text.append((char) ('a' + random.nextInt(26)));
                }
                if (random.nextInt(4) == 0) {
                    text.append(".,!?".charAt(random.nextInt(4)));
                }
            } else {
                if (random.nextInt(5) == 0) {
                    text.append(OPENING.charAt(random.nextInt(OPENING.length())));
                }
                final int length = 1 + random.nextInt(12);
                for (int glyph = 0; glyph < length; glyph++) {
                    text.append(KANA.charAt(random.nextInt(KANA.length())));
                    if (random.nextInt(6) == 0) {
                        text.append(SMALL.charAt(random.nextInt(SMALL.length())));
                    }
                }
                if (random.nextInt(3) == 0) {
                    text.append(CLOSING.charAt(random.nextInt(CLOSING.length())));
                }
            }
            if (random.nextInt(12) == 0) {
                text.append('\n');
            }
        }
        return text.toString();
    }

    /**
     * Makes a font with every character the generator writes: Latin glyphs of random width around the given advance,
     * Japanese glyphs of a fixed one.
     *
     * @param random  the random source
     * @param advance the Japanese advance
     * @return the font
     */
    @NotNull
    static BmFont font(@NotNull final Random random, final int advance) {
        final StringBuilder file = new StringBuilder("""
                info face="Test" size=10 spacing=0,0
                common lineHeight=12 base=10
                """);
        file.append("char id=32 xadvance=").append(Math.max(1, advance / 2)).append('\n');
        for (char letter = 'a'; letter <= 'z'; letter++) {
            file.append("char id=").append((int) letter).append(" xadvance=")
                    .append(Math.max(1, advance - 2 + random.nextInt(4))).append('\n');
        }
        final String all = ".,!?" + KANA + SMALL + CLOSING + OPENING + NO_START + NO_END;
        all.codePoints().distinct().forEach(code -> file.append("char id=").append(code).append(" xadvance=")
                .append(code < 128 ? Math.max(1, advance / 2) : advance).append('\n'));
        return BmFontReader.read("test.fnt", file.toString().getBytes(StandardCharsets.UTF_8)).result()
                .orElseThrow();
    }

    /**
     * The reference: the rules written out directly, slow and plain.
     */
    private static final class Reference {

        /**
         * Prevents instances.
         */
        private Reference() {
        }

        /**
         * Breaks a text.
         *
         * @param text  the text
         * @param width the box width
         * @param font  the font
         * @return the lines
         */
        @NotNull
        static List<String> lines(@NotNull final String text, final int width, @NotNull final BmFont font) {
            final List<String> lines = new ArrayList<>();
            if (text.isEmpty()) {
                return lines;
            }
            for (final String paragraph : text.split("\n", -1)) {
                @NotNull final int[] chars = paragraph.codePoints().toArray();
                if (chars.length == 0) {
                    lines.add("");
                    continue;
                }
                int start = 0;
                while (start < chars.length) {
                    if (fits(chars, start, chars.length, width, font)) {
                        lines.add(trimmed(chars, start, chars.length));
                        break;
                    }
                    int end = -1;
                    for (int at = start + 1; at < chars.length; at++) {
                        if (breakable(chars, at) && fits(chars, start, at, width, font)) {
                            end = at;
                        }
                    }
                    if (end < 0) {
                        int fallback = -1;
                        for (int at = start + 1; at < chars.length; at++) {
                            if (font.width(new String(chars, start, at - start)) <= width) {
                                if (kinsoku(chars, at)) {
                                    end = at;
                                }
                                fallback = at;
                            }
                        }
                        if (end < 0) {
                            end = fallback < 0 ? start + 1 : fallback;
                        }
                    }
                    lines.add(trimmed(chars, start, end));
                    start = end;
                    while (start < chars.length && chars[start] == ' ') {
                        start++;
                    }
                }
            }
            return lines;
        }

        /**
         * Tells whether a line may break before a position.
         *
         * @param chars the paragraph
         * @param at    the position
         * @return whether a line may start there
         */
        private static boolean breakable(@NotNull final int[] chars, final int at) {
            if (chars[at] == ' ') {
                return false;
            }
            final int before = chars[at - 1];
            final boolean opportunity = before == ' ' || cjk(before) || cjk(chars[at]);
            return opportunity && kinsoku(chars, at);
        }

        /**
         * Tells whether a break before a position keeps the kinsoku rules.
         *
         * @param chars the paragraph
         * @param at    the position
         * @return whether the rules hold
         */
        private static boolean kinsoku(@NotNull final int[] chars, final int at) {
            int last = at - 1;
            while (last > 0 && chars[last] == ' ') {
                last--;
            }
            return NO_START.indexOf(chars[at]) < 0 && NO_END.indexOf(chars[last]) < 0;
        }

        /**
         * Tells whether a character is Japanese.
         *
         * @param code the character
         * @return whether it is Japanese
         */
        private static boolean cjk(final int code) {
            return (code >= 0x3000 && code <= 0x9fff) || (code >= 0xff00 && code <= 0xffef);
        }

        /**
         * Tells whether a part fits, its trailing spaces not counted.
         *
         * @param chars the paragraph
         * @param start the first character
         * @param end   past the last character
         * @param width the box width
         * @param font  the font
         * @return whether it fits
         */
        private static boolean fits(@NotNull final int[] chars, final int start, final int end, final int width,
                                    @NotNull final BmFont font) {
            return font.width(trimmed(chars, start, end)) <= width;
        }

        /**
         * Cuts a part without its trailing spaces.
         *
         * @param chars the paragraph
         * @param start the first character
         * @param end   past the last character
         * @return the part
         */
        @NotNull
        private static String trimmed(@NotNull final int[] chars, final int start, final int end) {
            int last = end;
            while (last > start && chars[last - 1] == ' ') {
                last--;
            }
            return new String(chars, start, last - start);
        }
    }
}
