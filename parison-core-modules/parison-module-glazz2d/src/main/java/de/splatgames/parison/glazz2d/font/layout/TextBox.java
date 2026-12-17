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
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The text area of a dialog box: how wide it is and how many lines it shows at once.
 *
 * <p>{@link #fit(String, BmFont, Locale)} sets a text in the box the way the game does and tells whether it fits.
 * Markup the game reads and does not draw - {@code [b]}, {@code [/b]}, {@code [color=#fff]} - is left out before
 * measuring; placeholders such as <code>${player}</code> are measured as written, since their value is not known.
 * {@snippet lang=java :
 * TextBox.Fit fit = box.fit(text, font, Locale.JAPANESE);
 * if (fit.overflows()) {
 *     // "needs " + fit.needed() + " lines, the box holds " + fit.holds()
 * }
 * }
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param width the text area's width in the font's pixels
 * @param lines how many lines the box shows
 * @author Erik Pförtner
 * @since 0.2.0
 */
public record TextBox(int width, int lines) {

    /**
     * Markup tags the game reads and does not draw.
     */
    @NotNull
    private static final Pattern MARKUP = Pattern.compile("\\[/?[A-Za-z][A-Za-z0-9_-]*(=[^\\]\\n]*)?]");

    /**
     * Checks the box.
     *
     * @param width the text area's width
     * @param lines how many lines the box shows
     * @throws IllegalArgumentException if a value is negative
     */
    public TextBox {
        if (width < 0 || lines < 0) {
            throw new IllegalArgumentException("A box is never negative in size");
        }
    }

    /**
     * Sets a text in the box.
     *
     * @param text   the text, with the game's markup
     * @param font   the font the text is set in
     * @param locale the text's language
     * @return how the text is set and whether it fits
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Fit fit(@NotNull final String text, @NotNull final BmFont font, @NotNull final Locale locale) {
        final String drawn = MARKUP.matcher(Objects.requireNonNull(text, "text")).replaceAll("");
        return new Fit(LineBreaker.lines(drawn, this.width, font, locale), this.lines, font.missing(drawn));
    }

    /**
     * A text set in a box.
     *
     * <p>Instances are immutable and thread-safe.
     *
     * @param lines   the lines the text is set in
     * @param holds   how many lines the box shows
     * @param missing the characters the font has no glyph for, each once
     * @author Erik Pförtner
     * @since 0.2.0
     */
    public record Fit(@NotNull @Unmodifiable List<String> lines, int holds,
                      @NotNull @Unmodifiable List<String> missing) {

        /**
         * Copies the lists.
         *
         * @param lines   the lines
         * @param holds   how many lines the box shows
         * @param missing the characters without a glyph
         * @throws NullPointerException if a list is {@code null}
         */
        public Fit {
            lines = List.copyOf(lines);
            missing = List.copyOf(missing);
        }

        /**
         * Returns how many lines the text needs.
         *
         * @return the number of lines
         */
        public int needed() {
            return this.lines.size();
        }

        /**
         * Tells whether the text needs more lines than the box shows.
         *
         * @return whether it overflows
         */
        public boolean overflows() {
            return this.lines.size() > this.holds;
        }
    }
}
