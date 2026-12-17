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

package de.splatgames.parison.glazz2d.font;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A bitmap font in the BMFont text format, as the Glazz2D engine draws its dialog texts with it: its line height, its
 * glyphs and its kerning, enough to measure a text exactly as the game will.
 *
 * <p>A text is as wide as the advances of its glyphs and the kerning between neighbors add up to, less the font's
 * horizontal spacing after the last glyph, which is empty space. A character the font has no glyph for is drawn and
 * measured as the font's replacement character, else its question mark, else as nothing; {@link #missing(String)}
 * names such characters, so a check can say which ones a translation needs.
 * {@snippet lang=java :
 * BmFont font = BmFontReader.read("font.fnt", bytes).result().orElseThrow();
 * int width = font.width("Hello!");   // in the font's pixels
 * }
 *
 * <p>Instances are made by {@link BmFontReader}; they are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class BmFont {

    /**
     * The font's name.
     */
    @NotNull
    private final String face;

    /**
     * The distance between two lines.
     */
    private final int lineHeight;

    /**
     * The horizontal spacing the advances include.
     */
    private final int spacing;

    /**
     * The glyphs by code point.
     */
    @NotNull
    @Unmodifiable
    private final Map<Integer, Glyph> glyphs;

    /**
     * The kerning amounts by pair, the first code point in the upper half.
     */
    @NotNull
    @Unmodifiable
    private final Map<Long, Integer> kerning;

    /**
     * The glyph drawn for a character the font lacks, or {@code null}.
     */
    @Nullable
    private final Glyph fallback;

    /**
     * Keeps a font the reader has checked.
     *
     * @param face       the font's name
     * @param lineHeight the distance between two lines, at least 1
     * @param spacing    the horizontal spacing the advances include
     * @param glyphs     the glyphs by code point, at least one
     * @param kerning    the kerning amounts by pair
     */
    BmFont(@NotNull final String face, final int lineHeight, final int spacing,
           @NotNull final Map<Integer, Glyph> glyphs, @NotNull final Map<Long, Integer> kerning) {
        this.face = Objects.requireNonNull(face, "face");
        this.lineHeight = lineHeight;
        this.spacing = spacing;
        this.glyphs = Map.copyOf(glyphs);
        this.kerning = Map.copyOf(kerning);
        final Glyph replacement = this.glyphs.get(0xFFFD);
        this.fallback = replacement != null ? replacement : this.glyphs.get((int) '?');
    }

    /**
     * Returns the font's name, as its {@code info} line gives it.
     *
     * @return the name, possibly empty
     */
    @NotNull
    public String face() {
        return this.face;
    }

    /**
     * Returns the distance between the tops of two lines.
     *
     * @return the line height in pixels, at least 1
     */
    public int lineHeight() {
        return this.lineHeight;
    }

    /**
     * Returns the horizontal spacing every advance includes.
     *
     * @return the spacing in pixels
     */
    public int spacing() {
        return this.spacing;
    }

    /**
     * Returns how many glyphs the font has.
     *
     * @return the number of glyphs, at least 1
     */
    public int glyphs() {
        return this.glyphs.size();
    }

    /**
     * Returns the glyph of a character.
     *
     * @param codePoint the character
     * @return its glyph, or empty if the font has none
     */
    @NotNull
    public Optional<Glyph> glyph(final int codePoint) {
        return Optional.ofNullable(this.glyphs.get(codePoint));
    }

    /**
     * Returns how far the pen moves after a character: its glyph's advance, else the replacement's, else 0.
     *
     * @param codePoint the character
     * @return the advance in pixels
     */
    public int advance(final int codePoint) {
        final Glyph glyph = this.glyphs.get(codePoint);
        if (glyph != null) {
            return glyph.advance();
        }
        return this.fallback == null ? 0 : this.fallback.advance();
    }

    /**
     * Returns the kerning between two neighbouring characters.
     *
     * @param first  the character on the left
     * @param second the character on the right
     * @return the amount added to the advance of the first, in pixels; 0 for no pair
     */
    public int kerning(final int first, final int second) {
        if (this.kerning.isEmpty()) {
            return 0;
        }
        return this.kerning.getOrDefault(pair(first, second), 0);
    }

    /**
     * Measures a text on one line.
     *
     * @param text the text, without line breaks
     * @return its width in pixels, never negative; 0 for an empty text
     * @throws NullPointerException if {@code text} is {@code null}
     */
    public int width(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        if (text.isEmpty()) {
            return 0;
        }
        long width = 0;
        int previous = -1;
        for (int index = 0; index < text.length(); ) {
            final int code = text.codePointAt(index);
            if (previous >= 0) {
                width += this.kerning(previous, code);
            }
            width += this.advance(code);
            previous = code;
            index += Character.charCount(code);
        }
        return (int) Math.max(0, Math.min(Integer.MAX_VALUE, width - this.spacing));
    }

    /**
     * Names the characters of a text the font has no glyph for.
     *
     * @param text the text
     * @return each missing character once, as a string, in the order they first appear; line breaks are not counted
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<String> missing(@NotNull final String text) {
        Objects.requireNonNull(text, "text");
        final Set<Integer> missing = new LinkedHashSet<>();
        text.codePoints().filter(code -> code != '\n' && code != '\r' && !this.glyphs.containsKey(code))
                .forEach(missing::add);
        final List<String> names = new ArrayList<>(missing.size());
        for (final int code : missing) {
            names.add(Character.toString(code));
        }
        return List.copyOf(names);
    }

    /**
     * Packs a kerning pair into one key.
     *
     * @param first  the character on the left
     * @param second the character on the right
     * @return the key
     */
    static long pair(final int first, final int second) {
        return ((long) first << 32) | (second & 0xFFFF_FFFFL);
    }

    /**
     * Names the font.
     *
     * @return for example {@code BmFont[Starely Pixel, 118 glyphs]}
     */
    @NotNull
    @Override
    public String toString() {
        return "BmFont[" + this.face + ", " + this.glyphs.size() + " glyphs]";
    }
}
