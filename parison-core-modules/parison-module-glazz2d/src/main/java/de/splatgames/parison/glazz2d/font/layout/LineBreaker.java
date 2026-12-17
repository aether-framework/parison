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

import de.splatgames.parison.glazz2d.font.BmFont;
import java.text.BreakIterator;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Breaks a text into the lines a dialog box of a given width shows, the way the game wraps it.
 *
 * <p>Each line break in the text starts a new paragraph; an empty paragraph is an empty line, and an empty text has
 * no lines. Within a paragraph the lines are filled greedily: a line ends at the farthest place where a line may
 * break and the text before it still fits. The places come from the language's line rules
 * ({@link BreakIterator#getLineInstance(Locale)}): after the spaces between words, and between any two Japanese
 * characters. {@link Kinsoku} then takes away the places that would start a line with closing punctuation or a
 * small kana, or end one with an opening bracket. Spaces at the end of a line take no room and are dropped, and the
 * spaces a line would start with are skipped.
 *
 * <p>A word wider than the box is cut where it must: at the farthest character that still fits and keeps kinsoku,
 * else at the farthest that fits, and a single character wider than the box gets a line of its own. So no line is
 * wider than the box, except a line of one character.
 * {@snippet lang=java :
 * List<String> lines = LineBreaker.lines("きょうはいい天気ですね。", 444, font, Locale.JAPANESE);
 * }
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class LineBreaker {

    /**
     * Prevents instances; the class only has static methods.
     */
    private LineBreaker() {
    }

    /**
     * Breaks a text into lines.
     *
     * @param text   the text; {@code \n} starts a new paragraph, a {@code \r} before it is ignored
     * @param width  the box's width in the font's pixels
     * @param font   the font that measures the text
     * @param locale the text's language, for its line rules
     * @return the lines, without line breaks; empty for an empty text
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<String> lines(@NotNull final String text, final int width, @NotNull final BmFont font,
                                     @NotNull final Locale locale) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(font, "font");
        Objects.requireNonNull(locale, "locale");
        final List<String> lines = new ArrayList<>();
        if (text.isEmpty()) {
            return List.of();
        }
        final BreakIterator rules = BreakIterator.getLineInstance(locale);
        for (final String paragraph : text.replace("\r\n", "\n").split("\n", -1)) {
            paragraph(paragraph, width, font, rules, lines);
        }
        return List.copyOf(lines);
    }

    /**
     * Breaks one paragraph.
     *
     * @param paragraph the paragraph
     * @param width     the box's width
     * @param font      the font
     * @param rules     the language's line rules
     * @param lines     receives the lines
     */
    private static void paragraph(@NotNull final String paragraph, final int width, @NotNull final BmFont font,
                                  @NotNull final BreakIterator rules, @NotNull final List<String> lines) {
        @NotNull final int[] chars = paragraph.codePoints().toArray();
        if (chars.length == 0) {
            lines.add("");
            return;
        }
        @NotNull final boolean[] breakable = opportunities(paragraph, chars, rules);
        final Measure measure = new Measure(chars, font);
        int start = 0;
        while (start < chars.length) {
            final int end;
            if (measure.width(start, trimmed(chars, start, chars.length)) <= width) {
                end = chars.length;
            } else {
                end = end(chars, start, width, breakable, measure);
            }
            lines.add(new String(chars, start, trimmed(chars, start, end) - start));
            start = end;
            while (start < chars.length && chars[start] == ' ') {
                start++;
            }
        }
    }

    /**
     * Finds where a line that does not hold the rest of its paragraph ends.
     *
     * @param chars     the paragraph
     * @param start     where the line starts
     * @param width     the box's width
     * @param breakable where a line may break
     * @param measure   the paragraph's widths
     * @return past the line's last character, greater than {@code start}
     */
    private static int end(@NotNull final int[] chars, final int start, final int width,
                           @NotNull final boolean[] breakable, @NotNull final Measure measure) {
        for (int at = chars.length - 1; at > start; at--) {
            if (breakable[at] && measure.width(start, trimmed(chars, start, at)) <= width) {
                return at;
            }
        }
        int fallback = -1;
        for (int at = chars.length - 1; at > start; at--) {
            if (measure.width(start, at) <= width) {
                if (Kinsoku.allows(chars, at)) {
                    return at;
                }
                if (fallback < 0) {
                    fallback = at;
                }
            }
        }
        return fallback < 0 ? start + 1 : fallback;
    }

    /**
     * Marks where a line may start: the language's places, without the ones at a space or against kinsoku.
     *
     * @param paragraph the paragraph
     * @param chars     its code points
     * @param rules     the language's line rules
     * @return for each code point, whether a line may start there
     */
    @NotNull
    private static boolean[] opportunities(@NotNull final String paragraph, @NotNull final int[] chars,
                                           @NotNull final BreakIterator rules) {
        @NotNull final boolean[] breakable = new boolean[chars.length];
        rules.setText(paragraph);
        int index = 0;
        int code = 0;
        for (int boundary = rules.next(); boundary != BreakIterator.DONE && boundary < paragraph.length();
             boundary = rules.next()) {
            while (index < boundary) {
                index += Character.charCount(paragraph.codePointAt(index));
                code++;
            }
            if (index == boundary && code > 0 && chars[code] != ' ' && Kinsoku.allows(chars, code)) {
                breakable[code] = true;
            }
        }
        return breakable;
    }

    /**
     * Finds the end of a part without its trailing spaces.
     *
     * @param chars the paragraph
     * @param start the part's first character
     * @param end   past the part's last character
     * @return past the last character that is no space, at least {@code start}
     */
    private static int trimmed(@NotNull final int[] chars, final int start, final int end) {
        int last = end;
        while (last > start && chars[last - 1] == ' ') {
            last--;
        }
        return last;
    }

    /**
     * The widths of a paragraph's parts, from sums over its characters, so a part is measured in constant time
     * exactly as {@link BmFont#width(String)} measures it.
     */
    private static final class Measure {

        /**
         * The advances of the first {@code i} characters.
         */
        @NotNull
        private final long[] advances;

        /**
         * The kerning between the first {@code i} characters.
         */
        @NotNull
        private final long[] kerning;

        /**
         * The spacing after the last glyph that a width leaves out.
         */
        private final int spacing;

        /**
         * Sums a paragraph.
         *
         * @param chars the paragraph
         * @param font  the font
         */
        Measure(@NotNull final int[] chars, @NotNull final BmFont font) {
            this.advances = new long[chars.length + 1];
            this.kerning = new long[chars.length + 1];
            this.spacing = font.spacing();
            for (int index = 0; index < chars.length; index++) {
                this.advances[index + 1] = this.advances[index] + font.advance(chars[index]);
                this.kerning[index + 1] = this.kerning[index]
                        + (index == 0 ? 0 : font.kerning(chars[index - 1], chars[index]));
            }
        }

        /**
         * Measures a part.
         *
         * @param start the part's first character
         * @param end   past the part's last character
         * @return its width, never negative
         */
        long width(final int start, final int end) {
            if (end <= start) {
                return 0;
            }
            final long width = this.advances[end] - this.advances[start] + this.kerning[end]
                    - this.kerning[start + 1] - this.spacing;
            return Math.max(0, width);
        }
    }
}
