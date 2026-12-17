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

package de.splatgames.parison.module.api.media;

import static de.splatgames.parison.module.api.media.Pictures.chunk;
import static de.splatgames.parison.module.api.media.Pictures.extended;
import static de.splatgames.parison.module.api.media.Pictures.header;
import static de.splatgames.parison.module.api.media.Pictures.lossless;
import static de.splatgames.parison.module.api.media.Pictures.lossy;
import static de.splatgames.parison.module.api.media.Pictures.png;
import static de.splatgames.parison.module.api.media.Pictures.riff;
import static de.splatgames.parison.module.api.media.Pictures.webp;
import static de.splatgames.parison.module.api.media.Pictures.webpChunk;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.code_intelligence.jazzer.junit.FuzzTest;
import de.splatgames.parison.module.api.LocalizedText;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the check of screenshot files: PNG and WebP by content, sizes, still pictures only, and reading every variant
 * of a screenshot together.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SuppressWarnings("NullArgumentForNonNullParameter")
final class ScreenshotTest {

    /**
     * A screenshot in the owner's language and the light theme only.
     */
    private static final ScreenshotDefinition PLAIN = new ScreenshotDefinition("bucket", LocalizedText.of("A bucket"),
            false, List.of());

    /**
     * Its only variant.
     */
    private static final ScreenshotDefinition.Variant LIGHT = new ScreenshotDefinition.Variant(null, false);

    @Test
    @DisplayName("a PNG passes with its size read from the header, and metadata chunks are passed over")
    void acceptsPng() {
        final byte[] file = png(1280, 800);
        final Screenshot screenshot = Screenshot.check(PLAIN, LIGHT, Screenshot.Format.PNG, file);

        assertThat(screenshot.format()).isEqualTo(Screenshot.Format.PNG);
        assertThat(screenshot.format().mediaType()).isEqualTo("image/png");
        assertThat(screenshot.width()).isEqualTo(1280);
        assertThat(screenshot.height()).isEqualTo(800);
        assertThat(screenshot.size()).isEqualTo(file.length);
        assertThat(screenshot.entry()).isEqualTo("META-INF/parison/screenshots/bucket.png");
        assertThat(screenshot.bytes()).isEqualTo(file);
        assertThat(screenshot).hasToString("Screenshot[META-INF/parison/screenshots/bucket.png 1280x800]");
    }

    @Test
    @DisplayName("the bytes are copied in and out, so nobody changes a checked file")
    void copiesTheBytes() {
        final byte[] file = png(1280, 800);
        final Screenshot screenshot = Screenshot.check(PLAIN, LIGHT, Screenshot.Format.PNG, file);
        file[20] = 0;
        screenshot.bytes()[21] = 0;

        assertThat(screenshot.bytes()).isEqualTo(png(1280, 800));
    }

    @Test
    @DisplayName("WebP passes in its lossy, lossless and extended forms")
    void acceptsWebp() {
        assertThat(Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, webp(1440, 900)).width()).isEqualTo(1440);
        final Screenshot lossless = Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, riff(lossless(1200, 750)));
        assertThat(lossless.width()).isEqualTo(1200);
        assertThat(lossless.height()).isEqualTo(750);
        final Screenshot extended = Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, riff(
                extended(0x10 | 0x08, 1600, 1000), webpChunk("ALPH", new byte[7]), lossy(1600, 1000),
                webpChunk("EXIF", new byte[5])));
        assertThat(extended.format().mediaType()).isEqualTo("image/webp");
        assertThat(extended.height()).isEqualTo(1000);
    }

    @Test
    @DisplayName("the format is read from the content, and the name has to say the same")
    void checksTheContentNotTheName() {
        assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.PNG, webp(1280, 800)))
                .hasMessage("The screenshot META-INF/parison/screenshots/bucket.png is a WebP file; name it .webp");
        assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, png(1280, 800)))
                .hasMessage("The screenshot META-INF/parison/screenshots/bucket.webp is a PNG file; name it .png");
        assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.PNG,
                "<svg xmlns=\"http://www.w3.org/2000/svg\"/>".getBytes(java.nio.charset.StandardCharsets.UTF_8)))
                .hasMessage("The screenshot META-INF/parison/screenshots/bucket.png is neither a PNG nor a WebP file; "
                        + "save it in one of these formats");
        assertThat(Screenshot.Format.of(new byte[] {'G', 'I', 'F', '8', '9', 'a'})).isNull();
    }

    @Test
    @DisplayName("a screenshot is 16:10, 1200 to 2880 pixels wide, give or take a pixel of height for rounding")
    void limitsTheSize() {
        assertThat(Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, webp(1200, 750)).width()).isEqualTo(1200);
        assertThat(Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, webp(2880, 1800)).width()).isEqualTo(2880);
        assertThat(Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, webp(1366, 854)).height()).isEqualTo(854);
        assertThat(Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, webp(1366, 853)).height()).isEqualTo(853);
        assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, webp(1184, 740)))
                .hasMessage("The screenshot META-INF/parison/screenshots/bucket.webp is 1184 by 740 pixels; a "
                        + "screenshot is 1200 to 2880 pixels wide, for example 1440 by 900 or 2880 by 1800");
        assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, webp(2896, 1810)))
                .hasMessageContaining("is 2896 by 1810 pixels; a screenshot is 1200 to 2880 pixels wide");
        assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, webp(1920, 1080)))
                .hasMessage("The screenshot META-INF/parison/screenshots/bucket.webp is 1920 by 1080 pixels; every "
                        + "screenshot is 16:10, so at 1920 pixels wide it is 1200 pixels high");
        assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, webp(1280, 802)))
                .hasMessageContaining("every screenshot is 16:10");
        assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.PNG, png(header(-1, 300, 0, 8),
                chunk("IDAT", new byte[1]), chunk("IEND", new byte[0])))).hasMessageContaining("pixels wide");
    }

    @Test
    @DisplayName("a file has at most 1048576 bytes")
    void limitsTheBytes() {
        final byte[] padding = new byte[Screenshot.MAX_BYTES - 200];
        final byte[] atLimit = riff(lossy(1280, 800), webpChunk("XMP ", padding));
        final byte[] fill = new byte[Screenshot.MAX_BYTES - atLimit.length + padding.length];
        final byte[] exact = riff(lossy(1280, 800), webpChunk("XMP ", fill));

        assertThat(exact).hasSize(Screenshot.MAX_BYTES);
        assertThat(Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, exact).size())
                .isEqualTo(Screenshot.MAX_BYTES);
        final byte[] over = riff(lossy(1280, 800), webpChunk("XMP ", new byte[fill.length + 2]));
        assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, over))
                .hasMessage("The screenshot META-INF/parison/screenshots/bucket.webp is " + (Screenshot.MAX_BYTES + 2)
                        + " bytes; a screenshot has at most 1048576 bytes, so save it smaller or as a lossy WebP");
    }

    @Test
    @DisplayName("an animated PNG is refused, whichever animation chunk it carries")
    void refusesAnimatedPng() {
        for (final String animation : List.of("acTL", "fcTL", "fdAT")) {
            final byte[] file = png(header(1280, 800, 0, 8), chunk(animation, new byte[8]), chunk("IDAT", new byte[2]),
                    chunk("IEND", new byte[0]));
            assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.PNG, file))
                    .hasMessage("The screenshot META-INF/parison/screenshots/bucket.png is an animated PNG; Parison "
                            + "shows still screenshots only, so save one frame");
        }
    }

    @Test
    @DisplayName("an animated WebP is refused by its flag or by its animation chunks")
    void refusesAnimatedWebp() {
        assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, riff(
                extended(0x02, 1280, 800), lossy(1280, 800)))).hasMessageContaining("is an animated WebP");
        assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, riff(
                extended(0, 1280, 800), webpChunk("ANIM", new byte[6]), lossy(1280, 800))))
                .hasMessageContaining("is an animated WebP");
        assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.WEBP, riff(
                extended(0, 1280, 800), webpChunk("ANMF", new byte[16]))))
                .hasMessageContaining("is an animated WebP");
    }

    @Test
    @DisplayName("a PNG with a broken structure is refused with what is wrong")
    void refusesBrokenPng() {
        final byte[] fine = png(1280, 800);
        final byte[] badCrc = fine.clone();
        badCrc[8 + 12 + 13 - 1] ^= 0x01;
        assertThat(message(Screenshot.Format.PNG, badCrc)).endsWith("has a wrong checksum in its IHDR chunk");
        final byte[] trailing = Arrays.copyOf(fine, fine.length + 1);
        assertThat(message(Screenshot.Format.PNG, trailing)).endsWith("has data after its IEND chunk");
        assertThat(message(Screenshot.Format.PNG, Arrays.copyOf(fine, fine.length - 12)))
                .endsWith("has no IEND chunk; the file is cut off");
        assertThat(message(Screenshot.Format.PNG, Arrays.copyOf(fine, fine.length - 5)))
                .endsWith("ends inside a chunk");
        assertThat(message(Screenshot.Format.PNG, png(chunk("tEXt", new byte[3]), header(1280, 800, 0, 8))))
                .endsWith("does not start with an IHDR chunk");
        assertThat(message(Screenshot.Format.PNG, png(header(1280, 800, 0, 8), chunk("BLOB", new byte[1]),
                chunk("IDAT", new byte[2]), chunk("IEND", new byte[0]))))
                .endsWith("has the unknown critical chunk BLOB");
        // A PNG chunk type is four letters; a digit, a space or a sign is no type, even in an ancillary chunk.
        for (final String type : List.of("tE1t", "tEX ", "t<Xt")) {
            assertThat(message(Screenshot.Format.PNG, png(header(1280, 800, 0, 8), chunk(type, new byte[1]),
                    chunk("IDAT", new byte[2]), chunk("IEND", new byte[0]))))
                    .as(type).endsWith("has a chunk without a valid type");
        }
        assertThat(message(Screenshot.Format.PNG, png(header(1280, 800, 3, 8), chunk("IDAT", new byte[2]),
                chunk("IEND", new byte[0])))).endsWith("uses a palette but has none before its image data");
        assertThat(message(Screenshot.Format.PNG, png(header(1280, 800, 2, 4), chunk("IDAT", new byte[2]),
                chunk("IEND", new byte[0]))))
                .endsWith("has a header with an invalid color type, bit depth, compression, filter or "
                        + "interlace method");
        assertThat(message(Screenshot.Format.PNG, png(header(1280, 800, 0, 8), chunk("IEND", new byte[0]))))
                .endsWith("has no image data");
        assertThat(message(Screenshot.Format.PNG, png(header(1280, 800, 0, 8), chunk("IDAT", new byte[2]),
                chunk("tEXt", new byte[2]), chunk("IDAT", new byte[2]), chunk("IEND", new byte[0]))))
                .endsWith("has image data in more than one run of IDAT chunks");
        assertThat(message(Screenshot.Format.PNG, png(header(1280, 800, 0, 8), chunk("IDAT", new byte[2]),
                chunk("IEND", new byte[1])))).endsWith("has a malformed IEND chunk");
        assertThat(message(Screenshot.Format.PNG, png(header(1280, 800, 0, 8), header(1280, 800, 0, 8),
                chunk("IDAT", new byte[2]), chunk("IEND", new byte[0])))).endsWith("has a misplaced or malformed IHDR "
                + "chunk");
    }

    @Test
    @DisplayName("a palette PNG passes with its palette before the image data, and not with one after it")
    void ordersThePalette() {
        final byte[] fine = png(header(1280, 800, 3, 8), chunk("PLTE", new byte[3]), chunk("IDAT", new byte[2]),
                chunk("IEND", new byte[0]));
        assertThat(Screenshot.check(PLAIN, LIGHT, Screenshot.Format.PNG, fine).width()).isEqualTo(1280);
        assertThat(message(Screenshot.Format.PNG, png(header(1280, 800, 2, 8), chunk("IDAT", new byte[2]),
                chunk("PLTE", new byte[3]), chunk("IEND", new byte[0])))).endsWith("has a misplaced PLTE chunk");
    }

    @Test
    @DisplayName("a WebP with a broken structure is refused with what is wrong")
    void refusesBrokenWebp() {
        final byte[] fine = webp(1280, 800);
        final byte[] longer = Arrays.copyOf(fine, fine.length + 2);
        assertThat(message(Screenshot.Format.WEBP, longer)).endsWith("has a RIFF size that does not match the file");
        assertThat(message(Screenshot.Format.WEBP, riff(webpChunk("EXIF", new byte[4]), lossy(1280, 800))))
                .endsWith("does not start with an image or an extended header");
        assertThat(message(Screenshot.Format.WEBP, riff(lossy(1280, 800), lossy(1280, 800))))
                .endsWith("has more than one image");
        assertThat(message(Screenshot.Format.WEBP, riff(extended(0, 1280, 800))))
                .endsWith("has no image");
        assertThat(message(Screenshot.Format.WEBP, riff(extended(0, 1280, 800), lossless(1281, 800))))
                .endsWith("has an image of 1281 by 800 pixels on a canvas of 1280 by 800");
        final byte[] badStart = webp(1280, 800);
        badStart[20 + 3] = 0;
        assertThat(message(Screenshot.Format.WEBP, badStart)).endsWith("has a malformed lossy image header");
        final byte[] badLossless = riff(lossless(1280, 800));
        badLossless[20] = 0;
        assertThat(message(Screenshot.Format.WEBP, badLossless)).endsWith("has a malformed lossless image header");
        final byte[] cut = riff(webpChunk("VP8 ", new byte[4]));
        assertThat(message(Screenshot.Format.WEBP, cut)).endsWith("has a malformed lossy image header");
        final byte[] tooLong = riff(lossy(1280, 800));
        tooLong[16] = (byte) 0xFF;
        assertThat(message(Screenshot.Format.WEBP, tooLong)).endsWith("has a chunk longer than the rest of the file");
    }

    @Test
    @DisplayName("every variant of a screenshot is read, a PNG name before a WebP name, at the size of the first")
    void readsTheVariants() {
        final ScreenshotDefinition both = new ScreenshotDefinition("bucket", LocalizedText.of("A bucket"), true,
                List.of("de"));
        final Map<String, byte[]> jar = new HashMap<>();
        jar.put("META-INF/parison/screenshots/bucket.png", png(1280, 800));
        jar.put("META-INF/parison/screenshots/bucket.dark.webp", webp(1280, 800));
        jar.put("META-INF/parison/screenshots/bucket.de.png", png(1280, 800));
        jar.put("META-INF/parison/screenshots/bucket.de.dark.png", png(1280, 800));

        final Screenshot.Files files = Screenshot.checkFiles(List.of(both), jar::get);

        assertThat(files.problems()).isEmpty();
        assertThat(files.checked().get("bucket")).extracting(Screenshot::entry).containsExactly(
                "META-INF/parison/screenshots/bucket.png", "META-INF/parison/screenshots/bucket.dark.webp",
                "META-INF/parison/screenshots/bucket.de.png", "META-INF/parison/screenshots/bucket.de.dark.png");
        assertThat(files.checked().get("bucket").get(1).variant()).isEqualTo(new ScreenshotDefinition.Variant(null,
                true));
        assertThat(files.checked().get("bucket").get(1).variant()).hasToString("dark");
        assertThat(files.checked().get("bucket").get(2).variant()).hasToString("de, light");
    }

    @Test
    @DisplayName("a screenshot with a missing, doubled, refused or differently sized variant is left out alone")
    void leavesOutBrokenScreenshots() {
        final ScreenshotDefinition dark = new ScreenshotDefinition("bucket", LocalizedText.of("A bucket"), true,
                List.of());
        final ScreenshotDefinition doubled = new ScreenshotDefinition("brush", LocalizedText.of("A brush"), false,
                List.of());
        final ScreenshotDefinition sized = new ScreenshotDefinition("pen", LocalizedText.of("A pen"), true,
                List.of());
        final ScreenshotDefinition fine = new ScreenshotDefinition("eraser", LocalizedText.of("An eraser"), false,
                List.of());
        final Map<String, byte[]> jar = new HashMap<>();
        jar.put("META-INF/parison/screenshots/bucket.png", png(1280, 800));
        jar.put("META-INF/parison/screenshots/brush.png", png(1280, 800));
        jar.put("META-INF/parison/screenshots/brush.webp", webp(1280, 800));
        jar.put("META-INF/parison/screenshots/pen.png", png(1280, 800));
        jar.put("META-INF/parison/screenshots/pen.dark.png", png(1280, 801));
        jar.put("META-INF/parison/screenshots/eraser.webp", webp(1280, 800));

        final Screenshot.Files files = Screenshot.checkFiles(List.of(dark, doubled, sized, fine), jar::get);

        assertThat(files.checked()).containsOnlyKeys("eraser");
        assertThat(files.problems()).containsExactly(
                "The screenshot bucket has no file for its variant dark; put "
                        + "META-INF/parison/screenshots/bucket.dark.png or "
                        + "META-INF/parison/screenshots/bucket.dark.webp into the jar",
                "The screenshot brush has both META-INF/parison/screenshots/brush.png and "
                        + "META-INF/parison/screenshots/brush.webp; keep one",
                "The screenshot META-INF/parison/screenshots/pen.dark.png is 1280 by 801 pixels, but "
                        + "META-INF/parison/screenshots/pen.png is 1280 by 800; capture every variant at the same "
                        + "size");
    }

    @Test
    @DisplayName("all screenshots of an owner have at most 16 MiB together; the ones beyond are left out")
    void limitsTheTotal() {
        final byte[] large = riff(lossy(1280, 800), webpChunk("XMP ", new byte[1_000_000]));
        final Map<String, byte[]> jar = new HashMap<>();
        final List<ScreenshotDefinition> definitions = new java.util.ArrayList<>();
        for (int index = 0; index < 17; index++) {
            definitions.add(new ScreenshotDefinition("shot-" + index, LocalizedText.of("A shot"), false, List.of()));
            jar.put("META-INF/parison/screenshots/shot-" + index + ".webp", large);
        }

        final Screenshot.Files files = Screenshot.checkFiles(definitions, jar::get);

        assertThat(files.checked()).hasSize(16);
        assertThat(files.problems()).containsExactly("The screenshot shot-16 would bring the screenshots to "
                + (17L * large.length) + " bytes; all screenshots together have at most 16777216 bytes");
    }

    @Test
    @DisplayName("the arguments are required")
    void rejectsNull() {
        assertThatThrownBy(() -> Screenshot.check(null, LIGHT, Screenshot.Format.PNG, new byte[0]))
                .isInstanceOf(NullPointerException.class).hasMessage("definition");
        assertThatThrownBy(() -> Screenshot.check(PLAIN, LIGHT, Screenshot.Format.PNG, null))
                .isInstanceOf(NullPointerException.class).hasMessage("content");
        assertThatThrownBy(() -> Screenshot.checkFiles(List.of(PLAIN), null))
                .isInstanceOf(NullPointerException.class).hasMessage("files");
    }

    @FuzzTest(maxDuration = "30s")
    void checkingNeverFailsOtherwiseAndKeepsTheLimits(@NotNull final byte[] data) {
        final Screenshot.Format format = Screenshot.Format.of(data);
        final Screenshot screenshot;
        try {
            screenshot = Screenshot.check(PLAIN, LIGHT, format == null ? Screenshot.Format.PNG : format, data);
        } catch (final IllegalArgumentException refused) {
            assertThat(refused.getMessage()).startsWith("The screenshot META-INF/parison/screenshots/bucket.");
            return;
        }
        assertThat(screenshot.format()).isEqualTo(format);
        assertThat(screenshot.width()).isBetween(Screenshot.MIN_WIDTH, Screenshot.MAX_WIDTH);
        assertThat(Math.abs(screenshot.height() * 16L - screenshot.width() * 10L)).isLessThanOrEqualTo(16L);
        assertThat(screenshot.bytes()).isEqualTo(data);
    }

    /**
     * Returns the message with which a file is refused.
     *
     * @param format  the format its name says
     * @param content the file
     * @return the message
     */
    @NotNull
    private static String message(@NotNull final Screenshot.Format format, @NotNull final byte[] content) {
        try {
            Screenshot.check(PLAIN, LIGHT, format, content);
        } catch (final IllegalArgumentException refused) {
            return refused.getMessage();
        }
        throw new AssertionError("The file was expected to be refused");
    }
}
