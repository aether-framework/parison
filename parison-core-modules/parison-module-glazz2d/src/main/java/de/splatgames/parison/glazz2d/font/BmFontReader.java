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

import de.splatgames.aether.datafixers.api.result.DataResult;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reads bitmap fonts in the BMFont text format, the {@code .fnt} files tools such as BMFont, Hiero or a game's own
 * font script write beside the font's image.
 *
 * <p>The reader takes what measuring a text needs: the {@code info} line's face and horizontal spacing, the
 * {@code common} line's line height, every {@code char} line and every {@code kerning} line; it passes over other
 * lines, such as {@code page} and {@code chars}. Keys a line does not need are passed over too; of a key given twice
 * the last counts, and so does the last of two glyphs for one character.
 *
 * <p>The file may come from anyone, so reading never throws: a file that is empty, binary, not UTF-8, too large, or
 * whose values are missing, not numbers or out of range gives an error that names the file, the line and what is
 * wrong, in words a person reads, for example
 * {@code font.fnt, line 4: xadvance is not a whole number from -32767 to 32767}. The limits
 * ({@link #MAX_BYTES}, {@link #MAX_LINE}, {@link #MAX_GLYPHS}, {@link #MAX_KERNINGS}) keep a hostile file from
 * exhausting memory.
 * {@snippet lang=java :
 * DataResult<BmFont> read = BmFontReader.read("font_ja.fnt", bytes);
 * read.error().ifPresent(problem -> report(problem));   // a sentence, never a stack trace
 * }
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.2.0
 */
public final class BmFontReader {

    /**
     * The largest file read, in bytes.
     */
    public static final int MAX_BYTES = 8 * 1024 * 1024;

    /**
     * The longest line read, in characters.
     */
    public static final int MAX_LINE = 4096;

    /**
     * The most glyphs a font may have.
     */
    public static final int MAX_GLYPHS = 65_536;

    /**
     * The most kerning pairs a font may have.
     */
    public static final int MAX_KERNINGS = 262_144;

    /**
     * The largest metric, in pixels, either way.
     */
    private static final int MAX_METRIC = 32_767;

    /**
     * Prevents instances; the class only has static methods.
     */
    private BmFontReader() {
    }

    /**
     * Reads a font.
     *
     * @param file  the file's name, for the problems, such as {@code font.fnt}
     * @param bytes the file's bytes
     * @return the font, or an error naming the file and the problem
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static DataResult<BmFont> read(@NotNull final String file, @NotNull final byte[] bytes) {
        Objects.requireNonNull(file, "file");
        Objects.requireNonNull(bytes, "bytes");
        if (bytes.length == 0) {
            return DataResult.error(file + " is empty");
        }
        if (bytes.length > MAX_BYTES) {
            return DataResult.error(file + " is too large for a font (" + bytes.length + " bytes; at most "
                    + MAX_BYTES + ")");
        }
        if (bytes.length >= 3 && bytes[0] == 'B' && bytes[1] == 'M' && bytes[2] == 'F') {
            return DataResult.error(file + " is a binary BMFont file; save the font in the text format");
        }
        final String text;
        try {
            text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (final CharacterCodingException failure) {
            return DataResult.error(file + " is not UTF-8 text");
        }
        return new Parse(file).run(text.startsWith("﻿") ? text.substring(1) : text);
    }

    /**
     * One reading of a file: what has been read so far.
     */
    private static final class Parse {

        /**
         * The file's name.
         */
        @NotNull
        private final String file;

        /**
         * The glyphs read so far.
         */
        @NotNull
        private final Map<Integer, Glyph> glyphs = new HashMap<>();

        /**
         * The kerning pairs read so far.
         */
        @NotNull
        private final Map<Long, Integer> kerning = new HashMap<>();

        /**
         * The face, from the info line.
         */
        @NotNull
        private String face = "";

        /**
         * The horizontal spacing, from the info line.
         */
        private int spacing;

        /**
         * The line height, from the common line; 0 until one is read.
         */
        private int lineHeight;

        /**
         * Starts reading a file.
         *
         * @param file the file's name
         */
        Parse(@NotNull final String file) {
            this.file = file;
        }

        /**
         * Reads the text.
         *
         * @param text the file's text
         * @return the font or the first problem
         */
        @NotNull
        DataResult<BmFont> run(@NotNull final String text) {
            int number = 0;
            int start = 0;
            while (start <= text.length()) {
                int end = text.indexOf('\n', start);
                if (end < 0) {
                    end = text.length();
                }
                number++;
                if (end - start > MAX_LINE) {
                    return this.problem(number, "the line is too long (at most " + MAX_LINE + " characters)");
                }
                final String problem = this.line(text.substring(start, end).strip());
                if (problem != null) {
                    return this.problem(number, problem);
                }
                start = end + 1;
            }
            if (this.lineHeight == 0) {
                return DataResult.error(this.file + " has no common line with the line height");
            }
            if (this.glyphs.isEmpty()) {
                return DataResult.error(this.file + " has no glyph");
            }
            return DataResult.success(new BmFont(this.face, this.lineHeight, this.spacing, this.glyphs,
                    this.kerning));
        }

        /**
         * Words a problem on a line.
         *
         * @param line    the line's number, from 1
         * @param problem what is wrong
         * @return the error
         */
        @NotNull
        private DataResult<BmFont> problem(final int line, @NotNull final String problem) {
            return DataResult.error(this.file + ", line " + line + ": " + problem);
        }

        /**
         * Reads one line.
         *
         * @param line the line, stripped
         * @return what is wrong, or {@code null} if the line is fine or not needed
         */
        @Nullable
        private String line(@NotNull final String line) {
            final int space = line.indexOf(' ');
            final String tag = space < 0 ? line : line.substring(0, space);
            if (!tag.equals("info") && !tag.equals("common") && !tag.equals("char") && !tag.equals("kerning")) {
                return null;
            }
            final Map<String, String> values = new HashMap<>();
            final String problem = pairs(space < 0 ? "" : line.substring(space + 1), values);
            if (problem != null) {
                return problem;
            }
            return switch (tag) {
                case "info" -> this.info(values);
                case "common" -> this.common(values);
                case "char" -> this.glyph(values);
                default -> this.kerning(values);
            };
        }

        /**
         * Reads the info line.
         *
         * @param values the line's values
         * @return what is wrong, or {@code null}
         */
        @Nullable
        private String info(@NotNull final Map<String, String> values) {
            this.face = values.getOrDefault("face", "");
            final String spacing = values.get("spacing");
            if (spacing != null) {
                final int comma = spacing.indexOf(',');
                final Integer horizontal = number(comma < 0 ? spacing : spacing.substring(0, comma), -MAX_METRIC,
                        MAX_METRIC);
                if (horizontal == null) {
                    return "spacing is not two whole numbers from -" + MAX_METRIC + " to " + MAX_METRIC;
                }
                this.spacing = horizontal;
            }
            return null;
        }

        /**
         * Reads the common line.
         *
         * @param values the line's values
         * @return what is wrong, or {@code null}
         */
        @Nullable
        private String common(@NotNull final Map<String, String> values) {
            final Integer height = number(values.get("lineHeight"), 1, MAX_METRIC);
            if (height == null) {
                return "lineHeight is not a whole number from 1 to " + MAX_METRIC;
            }
            this.lineHeight = height;
            return null;
        }

        /**
         * Reads a char line.
         *
         * @param values the line's values
         * @return what is wrong, or {@code null}
         */
        @Nullable
        private String glyph(@NotNull final Map<String, String> values) {
            final Integer id = character(values.get("id"));
            if (id == null) {
                return "id is not a character (a whole number from 0 to 1114111, not a surrogate)";
            }
            final int[] metrics = new int[5];
            final String[] keys = {"width", "height", "xoffset", "yoffset", "xadvance"};
            for (int index = 0; index < keys.length; index++) {
                final String value = values.get(keys[index]);
                if (value == null && index < 4) {
                    continue;
                }
                final int lowest = index < 2 ? 0 : -MAX_METRIC;
                final Integer metric = number(value, lowest, MAX_METRIC);
                if (metric == null) {
                    return keys[index] + " is not a whole number from " + lowest + " to " + MAX_METRIC;
                }
                metrics[index] = metric;
            }
            if (!this.glyphs.containsKey(id) && this.glyphs.size() >= MAX_GLYPHS) {
                return "the font has too many glyphs (at most " + MAX_GLYPHS + ")";
            }
            this.glyphs.put(id, new Glyph(id, metrics[0], metrics[1], metrics[2], metrics[3], metrics[4]));
            return null;
        }

        /**
         * Reads a kerning line.
         *
         * @param values the line's values
         * @return what is wrong, or {@code null}
         */
        @Nullable
        private String kerning(@NotNull final Map<String, String> values) {
            final Integer first = character(values.get("first"));
            if (first == null) {
                return "first is not a character";
            }
            final Integer second = character(values.get("second"));
            if (second == null) {
                return "second is not a character";
            }
            final Integer amount = number(values.get("amount"), -MAX_METRIC, MAX_METRIC);
            if (amount == null) {
                return "amount is not a whole number from -" + MAX_METRIC + " to " + MAX_METRIC;
            }
            final long pair = BmFont.pair(first, second);
            if (!this.kerning.containsKey(pair) && this.kerning.size() >= MAX_KERNINGS) {
                return "the font has too many kerning pairs (at most " + MAX_KERNINGS + ")";
            }
            this.kerning.put(pair, amount);
            return null;
        }
    }

    /**
     * Splits the values of a line into keys and values; a value may be quoted and then holds spaces.
     *
     * @param text   the line after its tag
     * @param values receives the values
     * @return what is wrong, or {@code null}
     */
    @Nullable
    private static String pairs(@NotNull final String text, @NotNull final Map<String, String> values) {
        int index = 0;
        while (index < text.length()) {
            while (index < text.length() && Character.isWhitespace(text.charAt(index))) {
                index++;
            }
            final int keyStart = index;
            while (index < text.length() && text.charAt(index) != '=' && !Character.isWhitespace(text.charAt(index))) {
                index++;
            }
            final String key = text.substring(keyStart, index);
            if (index >= text.length() || text.charAt(index) != '=') {
                continue;
            }
            index++;
            final String value;
            if (index < text.length() && text.charAt(index) == '"') {
                final int close = text.indexOf('"', index + 1);
                if (close < 0) {
                    return "the value of " + key + " has no closing quote";
                }
                value = text.substring(index + 1, close);
                index = close + 1;
            } else {
                final int valueStart = index;
                while (index < text.length() && !Character.isWhitespace(text.charAt(index))) {
                    index++;
                }
                value = text.substring(valueStart, index);
            }
            values.put(key, value);
        }
        return null;
    }

    /**
     * Reads a character's number.
     *
     * @param value the text, or {@code null}
     * @return the code point, or {@code null} if it is none
     */
    @Nullable
    private static Integer character(@Nullable final String value) {
        final Integer code = number(value, 0, Character.MAX_CODE_POINT);
        return code == null || (code >= Character.MIN_SURROGATE && code <= Character.MAX_SURROGATE) ? null : code;
    }

    /**
     * Reads a whole number in a range.
     *
     * @param value  the text, or {@code null}
     * @param lowest the smallest allowed value
     * @param utmost the largest allowed value
     * @return the number, or {@code null} if the text is missing, no whole number, or out of range
     */
    @Nullable
    private static Integer number(@Nullable final String value, final int lowest, final int utmost) {
        if (value == null || value.isEmpty() || value.length() > 11) {
            return null;
        }
        long number = 0;
        final boolean negative = value.charAt(0) == '-';
        int index = negative || value.charAt(0) == '+' ? 1 : 0;
        if (index == value.length()) {
            return null;
        }
        for (; index < value.length(); index++) {
            final char digit = value.charAt(index);
            if (digit < '0' || digit > '9') {
                return null;
            }
            number = number * 10 + (digit - '0');
        }
        number = negative ? -number : number;
        return number < lowest || number > utmost ? null : (int) number;
    }
}
