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

import static org.assertj.core.api.Assertions.assertThat;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.testing.Seeds;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Random;
import java.util.stream.LongStream;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

/**
 * Tests {@link BmFontReader}: the metrics of a real pixel font, and readable problems instead of exceptions for files
 * that are broken, garbled or built to hurt.
 *
 * @author Erik Pförtner
 */
final class BmFontReaderTest {

    /**
     * Creates the test.
     */
    BmFontReaderTest() {
        // Nothing to set up.
    }

    /**
     * The real font gives its metrics: line height, spacing, advances, and the text width the engine draws.
     */
    @Test
    void readsTheRealFont() {
        final BmFont font = TestFonts.starely();
        assertThat(font.face()).isEqualTo("Starely Pixel");
        assertThat(font.lineHeight()).isEqualTo(13);
        assertThat(font.spacing()).isEqualTo(1);
        assertThat(font.glyphs()).isEqualTo(118);
        assertThat(font.glyph('A')).hasValueSatisfying(glyph -> assertThat(glyph.advance()).isEqualTo(6));
        assertThat(font.glyph(' ')).hasValueSatisfying(glyph -> assertThat(glyph.advance()).isEqualTo(3));
        // 6 + 6 + 3 + 2 advance, less the spacing after the last glyph.
        assertThat(font.width("Aa .")).isEqualTo(16);
        assertThat(font.width("")).isZero();
        assertThat(font.missing("Aあa😀")).containsExactly("あ", "😀");
    }

    /**
     * A glyph the font lacks is measured as the font's question mark, as the engine draws it.
     */
    @Test
    void missingGlyphsTakeTheFallback() {
        final BmFont font = TestFonts.starely();
        assertThat(font.width("あ")).isEqualTo(font.width("?"));
    }

    /**
     * Kerning pairs change the width between the two glyphs.
     */
    @Test
    void readsKerning() {
        final String text = """
                info face="K" size=8 spacing=0,0
                common lineHeight=9 base=7
                char id=65 width=4 height=8 xoffset=0 yoffset=0 xadvance=5
                char id=86 width=4 height=8 xoffset=0 yoffset=0 xadvance=5
                kerning first=65 second=86 amount=-2
                """;
        final BmFont font = BmFontReader.read("k.fnt", text.getBytes(StandardCharsets.UTF_8)).result()
                .orElseThrow();
        assertThat(font.width("AV")).isEqualTo(8);
        assertThat(font.width("VA")).isEqualTo(10);
        assertThat(font.kerning('A', 'V')).isEqualTo(-2);
    }

    /**
     * Broken files, each with what the problem must name.
     *
     * @return the cases
     */
    @NotNull
    static Stream<Arguments> broken() {
        return Stream.of(
                Arguments.of(new byte[0], "empty"),
                Arguments.of(new byte[]{'B', 'M', 'F', 3, 1, 2, 3}, "binary"),
                Arguments.of(new byte[]{(byte) 0xff, (byte) 0xfe, 'c', 'h'}, "UTF-8"),
                Arguments.of(bytes("info face=\"x\"\nchar id=65 xadvance=3\n"), "common"),
                Arguments.of(bytes("common lineHeight=9\n"), "no glyph"),
                Arguments.of(bytes("common lineHeight=0\nchar id=65 xadvance=3\n"), "lineHeight"),
                Arguments.of(bytes("common lineHeight=99999999999\nchar id=65 xadvance=3\n"), "lineHeight"),
                Arguments.of(bytes("common lineHeight=9\nchar id=65 xadvance=many\n"), "xadvance"),
                Arguments.of(bytes("common lineHeight=9\nchar id=-4 xadvance=3\n"), "id"),
                Arguments.of(bytes("common lineHeight=9\nchar id=55296 xadvance=3\n"), "id"),
                Arguments.of(bytes("common lineHeight=9\nchar id=1114112 xadvance=3\n"), "id"),
                Arguments.of(bytes("common lineHeight=9\nchar xadvance=3\n"), "id"),
                Arguments.of(bytes("common lineHeight=9\nchar id=65 xadvance=70000\n"), "xadvance"),
                Arguments.of(bytes("info face=\"never closed\ncommon lineHeight=9\nchar id=65 xadvance=3\n"),
                        "quote"),
                Arguments.of(bytes("common lineHeight=9\nchar id=65 xadvance=3\nkerning first=65 second=x amount=1\n"),
                        "second"),
                Arguments.of(bytes("common lineHeight=9\n" + "char id=65 xadvance=3 ".repeat(400) + "\n"), "long"),
                Arguments.of(new byte[BmFontReader.MAX_BYTES + 1], "large"));
    }

    /**
     * A broken file gives a problem that names the file and what is wrong, and never throws.
     *
     * @param file  the file's bytes
     * @param names a word the problem contains
     */
    @ParameterizedTest
    @MethodSource("broken")
    void brokenFilesGiveReadableProblems(@NotNull final byte[] file, @NotNull final String names) {
        final DataResult<BmFont> read = BmFontReader.read("bad.fnt", file);
        assertThat(read.result()).isEmpty();
        assertThat(read.error()).hasValueSatisfying(error -> assertThat(error)
                .startsWith("bad.fnt").containsIgnoringCase(names).doesNotContain("Exception"));
    }

    /**
     * Too many glyphs are refused before memory runs out.
     */
    @Test
    void refusesTooManyGlyphs() {
        final StringBuilder text = new StringBuilder("common lineHeight=9\n");
        for (int id = 0; id <= BmFontReader.MAX_GLYPHS; id++) {
            text.append("char id=").append(0x10000 + id).append(" xadvance=3\n");
        }
        assertThat(BmFontReader.read("many.fnt", bytes(text.toString())).error())
                .hasValueSatisfying(error -> assertThat(error).contains("glyphs"));
    }

    /**
     * The seeds of the garbling test.
     *
     * @return the seeds
     */
    @NotNull
    static LongStream seeds() {
        return Seeds.of(3, 7, 19, 31, 43, 59, 71, 83, 97, 109, 127);
    }

    /**
     * The real font garbled at random (bytes flipped, cut, lines swapped, numbers replaced) is read or refused with a
     * problem, never with an exception.
     *
     * @param seed the seed
     */
    @ParameterizedTest
    @MethodSource("seeds")
    void garbledFontsNeverThrow(final long seed) {
        final Random random = new Random(seed);
        final byte[] original = TestFonts.starelyBytes();
        for (int round = 0; round < 300; round++) {
            final byte[] garbled = garble(random, original);
            final DataResult<BmFont> read = BmFontReader.read("garbled.fnt", garbled);
            assertThat(read.result().isPresent() ^ read.error().isPresent()).as("seed %d round %d", seed, round)
                    .isTrue();
            read.result().ifPresent(font -> {
                assertThat(font.lineHeight()).isPositive();
                assertThat(font.width("Hello there, traveller!")).isNotNegative();
            });
            read.error().ifPresent(error -> assertThat(error).startsWith("garbled.fnt"));
        }
    }

    /**
     * Garbles a file.
     *
     * @param random   the random source
     * @param original the file
     * @return a garbled copy
     */
    @NotNull
    private static byte[] garble(@NotNull final Random random, @NotNull final byte[] original) {
        final byte[] copy = original.clone();
        return switch (random.nextInt(4)) {
            case 0 -> {
                for (int flip = 0; flip < 1 + random.nextInt(20); flip++) {
                    copy[random.nextInt(copy.length)] = (byte) random.nextInt(256);
                }
                yield copy;
            }
            case 1 -> Arrays.copyOf(copy, random.nextInt(copy.length));
            case 2 -> new String(copy, StandardCharsets.UTF_8)
                    .replaceAll("=\\d+", "=" + (random.nextBoolean() ? "-" : "") + random.nextLong())
                    .getBytes(StandardCharsets.UTF_8);
            default -> {
                final String[] lines = new String(copy, StandardCharsets.UTF_8).split("\n");
                for (int swap = 0; swap < 5; swap++) {
                    final int a = random.nextInt(lines.length);
                    final int b = random.nextInt(lines.length);
                    final String held = lines[a];
                    lines[a] = lines[b];
                    lines[b] = held;
                }
                yield String.join("\n", lines).getBytes(StandardCharsets.UTF_8);
            }
        };
    }

    /**
     * Encodes text as UTF-8.
     *
     * @param text the text
     * @return the bytes
     */
    @NotNull
    private static byte[] bytes(@NotNull final String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }
}
