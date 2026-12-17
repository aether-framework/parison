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

package de.splatgames.parison.server.content.blob.service.media;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.platform.settings.service.FileLimits;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Random;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tells images from other content by their bytes, reads their size and frames from the header without decoding
 * them, and refuses broken, oversized and two-faced images with typed problems.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MediaSnifferTest {

    /**
     * Small limits: 1 Mpx, 2,048 pixels per side, 3 frames.
     */
    @NotNull
    private static final FileLimits SMALL = new FileLimits(1L << 20, 1L << 20, 2_048, 3);

    /**
     * The problems an image is refused with.
     */
    @NotNull
    private static final Set<ProblemType> IMAGE_PROBLEMS = Set.of(ProblemType.IMAGE_INVALID,
            ProblemType.IMAGE_TOO_LARGE, ProblemType.IMAGE_POLYGLOT);

    @Test
    @DisplayName("reads the size of a PNG, a JPEG, a GIF and each kind of WebP, and the frames of animations")
    void readsEachFormat() throws IOException {
        assertThat(sniff(Images.png(16, 32, 0))).isEqualTo(MediaInfo.image("image/png", 16, 32, 1));
        assertThat(sniff(Images.png(48, 64, 3))).isEqualTo(MediaInfo.image("image/png", 48, 64, 3));
        assertThat(sniff(Images.jpeg(1536, 633))).isEqualTo(MediaInfo.image("image/jpeg", 1536, 633, 1));
        assertThat(sniff(Images.gif(20, 10, 1, ""))).isEqualTo(MediaInfo.image("image/gif", 20, 10, 1));
        assertThat(sniff(Images.gif(20, 10, 3, "made by hand"))).isEqualTo(MediaInfo.image("image/gif", 20, 10, 3));
        assertThat(sniff(Images.webpLossless(384, 1584))).isEqualTo(MediaInfo.image("image/webp", 384, 1584, 1));
        assertThat(sniff(Images.webpLossy(100, 50))).isEqualTo(MediaInfo.image("image/webp", 100, 50, 1));
        assertThat(sniff(Images.webpExtended(1024, 768, 0))).isEqualTo(MediaInfo.image("image/webp", 1024, 768, 1));
        assertThat(sniff(Images.webpExtended(64, 64, 2))).isEqualTo(MediaInfo.image("image/webp", 64, 64, 2));
    }

    @Test
    @DisplayName("anything else is a plain file, an SVG included, whatever it would be named")
    void storesEverythingElseAsAPlainFile() throws IOException {
        assertThat(sniff(bytes("<svg xmlns=\"http://www.w3.org/2000/svg\"><script>alert(1)</script></svg>")))
                .isEqualTo(MediaInfo.UNKNOWN);
        assertThat(sniff(bytes("key,en\nsign.harbor,Harbor\n"))).isEqualTo(MediaInfo.UNKNOWN);
        assertThat(sniff(new byte[0])).isEqualTo(MediaInfo.UNKNOWN);
        assertThat(sniff(Arrays.copyOf(Images.png(1, 1, 0), 7))).isEqualTo(MediaInfo.UNKNOWN);
        assertThat(sniff(bytes("GIF90a and more"))).isEqualTo(MediaInfo.UNKNOWN);
        assertThat(sniff(bytes("RIFF....WAVEfmt "))).isEqualTo(MediaInfo.UNKNOWN);
        assertThat(sniff(Images.zip())).isEqualTo(MediaInfo.UNKNOWN);
        assertThat(MediaInfo.UNKNOWN.mediaType()).isEqualTo("application/octet-stream");
        assertThat(MediaInfo.UNKNOWN.isImage()).isFalse();
    }

    @Test
    @DisplayName("an image at the limits passes, and one pixel or one frame more is refused from its header")
    void holdsImagesToTheLimits() throws IOException {
        assertThat(sniff(Images.png(1024, 1024, 0), SMALL).width()).isEqualTo(1024);
        assertThat(sniff(Images.png(2048, 512, 0), SMALL).width()).isEqualTo(2048);
        assertThat(sniff(Images.gif(10, 10, 3, ""), SMALL).frames()).isEqualTo(3);
        assertThat(sniff(Images.webpExtended(10, 10, 3), SMALL).frames()).isEqualTo(3);
        assertThat(sniff(Images.png(10, 10, 3), SMALL).frames()).isEqualTo(3);

        refused(Images.png(1025, 1024, 0), SMALL, ProblemType.IMAGE_TOO_LARGE,
                "The PNG image is 1025 x 1024 pixels; an image may have at most 1048576 pixels");
        refused(Images.png(2049, 1, 0), SMALL, ProblemType.IMAGE_TOO_LARGE,
                "The PNG image is 2049 x 1 pixels; a side may have at most 2048 pixels");
        refused(Images.jpeg(1, 2049), SMALL, ProblemType.IMAGE_TOO_LARGE, null);
        refused(Images.webpLossless(1025, 1024), SMALL, ProblemType.IMAGE_TOO_LARGE, null);
        refused(Images.gif(10, 10, 4, ""), SMALL, ProblemType.IMAGE_TOO_LARGE,
                "The GIF image has more than 3 frames; an image may have at most 3");
        refused(Images.webpExtended(10, 10, 4), SMALL, ProblemType.IMAGE_TOO_LARGE, null);
        refused(Images.png(10, 10, 4), SMALL, ProblemType.IMAGE_TOO_LARGE,
                "The PNG image has more than 3 frames; an image may have at most 3");
    }

    @Test
    @DisplayName("a tiny PNG that claims 65,535 x 65,535 pixels is refused on its first chunk, before anything else "
            + "is read")
    void refusesADecompressionBombFromItsHeader() {
        final byte[] bomb = Arrays.copyOf(Images.png(65_535, 65_535, 0), 33);

        refused(bomb, FileLimits.DEFAULTS, ProblemType.IMAGE_TOO_LARGE,
                "The PNG image is 65535 x 65535 pixels; a side may have at most 16384 pixels");
    }

    @Test
    @DisplayName("every image cut short after its magic bytes is refused as unreadable")
    void refusesTruncatedImages() {
        for (final byte[] image : List.of(Images.png(16, 16, 2), Images.gif(8, 8, 2, "x"),
                Images.webpLossless(8, 8), Images.webpLossy(8, 8), Images.webpExtended(8, 8, 2))) {
            final int magic = image[0] == 'G' ? 6 : image[0] == 'R' ? 12 : 8;
            for (int length = magic; length < image.length; length++) {
                final byte[] cut = Arrays.copyOf(image, length);
                assertThatThrownBy(() -> sniff(cut)).as("%d of %d bytes", length, image.length)
                        .isInstanceOfSatisfying(ApiException.class, refusal ->
                                assertThat(refusal.type()).isEqualTo(ProblemType.IMAGE_INVALID));
            }
        }
        final byte[] jpeg = Images.jpegProgressive(8, 8);
        for (int length = 3; length < jpeg.length; length++) {
            final byte[] cut = Arrays.copyOf(jpeg, length);
            assertThatThrownBy(() -> sniff(cut)).as("%d bytes of a JPEG", length)
                    .isInstanceOfSatisfying(ApiException.class, refusal ->
                            assertThat(refusal.type()).isEqualTo(ProblemType.IMAGE_INVALID));
        }
    }

    @Test
    @DisplayName("an image with bytes after its end, a ZIP at its end or markup at its start is refused as a "
            + "polyglot; a JPEG may carry more after its end")
    void refusesPolyglots() throws IOException {
        refused(Images.concat(Images.png(4, 4, 0), bytes("<?php echo 1; ?>")), FileLimits.DEFAULTS,
                ProblemType.IMAGE_POLYGLOT, "The file is a PNG image, but it has 16 bytes after its end, so it is not "
                        + "stored as an image");
        refused(Images.concat(Images.gif(4, 4, 1, ""), new byte[] {0}), FileLimits.DEFAULTS,
                ProblemType.IMAGE_POLYGLOT, null);
        refused(Images.concat(Images.webpLossless(4, 4), new byte[] {0, 0}), FileLimits.DEFAULTS,
                ProblemType.IMAGE_POLYGLOT, null);
        refused(Images.concat(Images.jpeg(4, 4), Images.zip()), FileLimits.DEFAULTS, ProblemType.IMAGE_POLYGLOT,
                null);
        refused(Images.pngWithZipInside(), FileLimits.DEFAULTS, ProblemType.IMAGE_POLYGLOT,
                "The file is a PNG image that also ends as a ZIP archive, so it is not stored as an image");
        refused(Images.gif(4, 4, 1, "*/=1;<script>alert(1)</script>"), FileLimits.DEFAULTS,
                ProblemType.IMAGE_POLYGLOT, null);

        assertThat(sniff(Images.concat(Images.jpeg(4, 4), Images.jpeg(2, 2))).width()).isEqualTo(4);
    }

    @Test
    @DisplayName("a JPEG is read through its scans to its end: stuffed bytes and restart markers pass, a header "
            + "without image data is unreadable, and only further whole JPEGs may follow its end")
    void walksJpegsToTheirEnd() throws IOException {
        assertThat(sniff(Images.jpegProgressive(640, 480))).isEqualTo(MediaInfo.image("image/jpeg", 640, 480, 1));
        refused(Images.jpegHeaderOnly(16, 16), FileLimits.DEFAULTS, ProblemType.IMAGE_INVALID, null);
        final byte[] html = Images.concat(Images.jpeg(16, 16), new byte[2000],
                "<html><script>alert(1)</script></html>".getBytes(StandardCharsets.US_ASCII));
        refused(html, FileLimits.DEFAULTS, ProblemType.IMAGE_POLYGLOT, "The file is a JPEG image, but it has 2038 "
                + "bytes after its end that are no further JPEG image, so it is not stored as an image");
        refused(Images.concat(Images.jpeg(4, 4), Images.jpeg(2049, 1)), SMALL, ProblemType.IMAGE_TOO_LARGE, null);
        refused(Images.concat(Images.jpeg(4, 4), Images.jpeg(2, 2), new byte[] {0}), FileLimits.DEFAULTS,
                ProblemType.IMAGE_POLYGLOT, null);
        final byte[][] many = new byte[MediaSniffer.MAX_TRAILING_JPEGS + 2][];
        Arrays.fill(many, Images.jpeg(2, 2));
        assertThat(sniff(Images.concat(Arrays.copyOf(many, MediaSniffer.MAX_TRAILING_JPEGS + 1))).width())
                .isEqualTo(2);
        refused(Images.concat(many), FileLimits.DEFAULTS, ProblemType.IMAGE_POLYGLOT, null);
    }

    @Test
    @DisplayName("every frame of an animation is held to the limits and must lie inside its image, and an animated "
            + "PNG's frames are counted from its frame chunks")
    void holdsEveryFrameToTheLimits() throws IOException {
        refused(Images.gif(1, 1, 1, "", 65_535, 65_535), FileLimits.DEFAULTS, ProblemType.IMAGE_TOO_LARGE, null);
        refused(Images.gif(4, 4, 1, "", 5, 4), FileLimits.DEFAULTS, ProblemType.IMAGE_INVALID, null);
        refused(Images.webpExtended(4, 4, 1, 8, 8), FileLimits.DEFAULTS, ProblemType.IMAGE_INVALID, null);
        refused(Images.webpExtended(10, 10, 1, 0x1_0000, 1), SMALL, ProblemType.IMAGE_TOO_LARGE, null);
        refused(Images.png(4, 4, 1, new long[][] {{4, 4, 0, 0}, {4, 4, 0, 0}, {4, 4, 0, 0}, {4, 4, 0, 0},
            {4, 4, 0, 0}}), FileLimits.DEFAULTS, ProblemType.IMAGE_INVALID,
                "The file starts as a PNG image but cannot be read as one: it declares 1 frames but describes 5");
        refused(Images.png(4, 4, 4, new long[][] {{4, 4, 0, 0}, {4, 4, 0, 0}, {4, 4, 0, 0}, {4, 4, 0, 0}}), SMALL,
                ProblemType.IMAGE_TOO_LARGE, null);
        refused(Images.png(4, 4, 2, new long[][] {{4, 4, 0, 0}, {3, 3, 2, 2}}), FileLimits.DEFAULTS,
                ProblemType.IMAGE_INVALID, null);
        refused(Images.png(4, 4, 2, new long[][] {{4, 4, 0, 0}, {65_535, 65_535, 0, 0}}), FileLimits.DEFAULTS,
                ProblemType.IMAGE_TOO_LARGE, null);
        assertThat(sniff(Images.png(4, 4, 2, new long[][] {{4, 4, 0, 0}, {2, 2, 2, 2}})).frames()).isEqualTo(2);
        assertThat(sniff(Images.gif(8, 8, 2, "", 8, 4)).frames()).isEqualTo(2);
        assertThat(sniff(Images.webpExtended(8, 8, 2, 8, 8)).frames()).isEqualTo(2);
    }

    @Test
    @DisplayName("an image whose header breaks its format is refused as unreadable")
    void refusesBrokenHeaders() {
        final byte[] zero = Images.png(0, 5, 0);
        final byte[] noData = Images.concat(Arrays.copyOf(Images.png(4, 4, 0), 33),
                Arrays.copyOfRange(Images.png(4, 4, 0), Images.png(4, 4, 0).length - 12, Images.png(4, 4, 0).length));
        final byte[] badFirstChunk = Images.png(4, 4, 0);
        badFirstChunk[12] = 'X';
        final byte[] noFrames = Images.gif(4, 4, 0, "");

        for (final byte[] broken : List.of(zero, noData, badFirstChunk, noFrames, Images.gif(0, 4, 1, ""),
                Images.jpeg(0, 4))) {
            assertThatThrownBy(() -> sniff(broken)).isInstanceOfSatisfying(ApiException.class, refusal ->
                    assertThat(refusal.type()).isEqualTo(ProblemType.IMAGE_INVALID));
        }
    }

    @Test
    @DisplayName("damaged and random content is either described within the limits or refused with an image problem")
    void neverFailsOtherwise() throws IOException {
        final Random random = new Random(20_261_129L);
        final List<byte[]> seeds = List.of(Images.png(16, 16, 2), Images.gif(8, 8, 2, "x"),
                Images.jpegProgressive(8, 8),
                Images.webpLossless(8, 8), Images.webpLossy(8, 8), Images.webpExtended(8, 8, 2));
        for (int round = 0; round < 3_000; round++) {
            final byte[] seed = seeds.get(round % seeds.size());
            final byte[] data = round % 7 == 6 ? new byte[random.nextInt(64)] : seed.clone();
            if (round % 7 == 6) {
                random.nextBytes(data);
            } else {
                for (int flip = 0; flip < 1 + random.nextInt(4); flip++) {
                    data[random.nextInt(data.length)] = (byte) random.nextInt(256);
                }
            }
            checkInvariants(data, SMALL);
        }
    }

    /**
     * Checks that content is either a plain file, an image within the limits, or refused with an image problem.
     *
     * @param data   the content
     * @param limits the limits
     * @throws IOException if the content cannot be read, which never happens for bytes in memory
     */
    private static void checkInvariants(@NotNull final byte[] data, @NotNull final FileLimits limits)
            throws IOException {
        try {
            final MediaInfo info = sniff(data, limits);
            if (info.isImage()) {
                assertThat(info.width()).isBetween(1, limits.imageSide());
                assertThat(info.height()).isBetween(1, limits.imageSide());
                assertThat((long) info.width() * info.height()).isLessThanOrEqualTo(limits.imagePixels());
                assertThat(info.frames()).isBetween(1, limits.imageFrames());
                assertThat(MediaSniffer.formatOf(data)).isEqualTo(info.mediaType());
            } else {
                assertThat(MediaSniffer.formatOf(data)).isNull();
            }
        } catch (final ApiException refused) {
            assertThat(refused.type()).isIn(IMAGE_PROBLEMS);
            assertThat(MediaSniffer.formatOf(data)).isNotNull();
        }
    }

    /**
     * Checks that content is refused with a problem.
     *
     * @param data   the content
     * @param limits the limits
     * @param type   the expected problem
     * @param detail the expected detail, or {@code null} to not check it
     */
    private static void refused(@NotNull final byte[] data,
                                @NotNull final FileLimits limits,
                                @NotNull final ProblemType type,
                                @Nullable final String detail) {
        assertThatThrownBy(() -> sniff(data, limits)).isInstanceOfSatisfying(ApiException.class, refusal -> {
            assertThat(refusal.type()).isEqualTo(type);
            assertThat(refusal.status().value()).isEqualTo(422);
            if (detail != null) {
                assertThat(refusal.getMessage()).isEqualTo(detail);
            }
        });
    }

    /**
     * Sniffs content with the default limits.
     *
     * @param data the content
     * @return what it is
     * @throws IOException never, for bytes in memory
     */
    @NotNull
    private static MediaInfo sniff(@NotNull final byte[] data) throws IOException {
        return sniff(data, FileLimits.DEFAULTS);
    }

    /**
     * Sniffs content.
     *
     * @param data   the content
     * @param limits the limits
     * @return what it is
     * @throws IOException never, for bytes in memory
     */
    @NotNull
    private static MediaInfo sniff(@NotNull final byte[] data, @NotNull final FileLimits limits) throws IOException {
        return MediaSniffer.sniff(() -> new ByteArrayInputStream(data), data.length, limits);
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
