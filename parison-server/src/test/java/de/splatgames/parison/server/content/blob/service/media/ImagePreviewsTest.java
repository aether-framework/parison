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

import de.splatgames.parison.server.ParisonServerApplication;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.blob.service.BlobCollector;
import de.splatgames.parison.server.content.blob.service.BlobService;
import de.splatgames.parison.server.content.blob.service.FileSystemBlobStore;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Random;
import java.util.zip.CRC32;
import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import org.jetbrains.annotations.NotNull;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * Makes previews of PNG, JPEG, GIF and WebP images from real stored content, keeps them by hash and size, refuses
 * what it must not decode, and loses them with their content.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@SpringBootTest(classes = ParisonServerApplication.class, webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
final class ImagePreviewsTest {

    /**
     * The service under test.
     */
    @Autowired
    private ImagePreviews previews;

    /**
     * Stores the images.
     */
    @Autowired
    private BlobService blobs;

    /**
     * Keeps the previews.
     */
    @Autowired
    private PreviewStore store;

    /**
     * Holds the bytes.
     */
    @Autowired
    private FileSystemBlobStore bytes;

    /**
     * Collects unused content.
     */
    @Autowired
    private BlobCollector collector;

    /**
     * Ages rows.
     */
    @Autowired
    private JdbcClient jdbc;

    @Test
    @DisplayName("scales a PNG to fit the size, keeps transparency, and keeps the preview for the next request")
    void previewsPng() {
        final BlobService.Blob blob = this.store(encode(gradient(400, 100, true), "png"));

        final ImagePreviews.Preview preview = this.previews.preview(blob, 64).orElseThrow();

        final BufferedImage image = read(preview);
        assertThat(image.getWidth()).isEqualTo(64);
        assertThat(image.getHeight()).isEqualTo(16);
        assertThat(image.getColorModel().hasAlpha()).isTrue();
        assertThat(this.store.find(blob.hash(), 64).orElseThrow().kind()).isEqualTo(PreviewStore.Kind.PREVIEW);
        assertThat(this.previews.preview(blob, 64).orElseThrow().file()).isEqualTo(preview.file());
        assertThat(read(this.previews.preview(blob, 256).orElseThrow()).getWidth()).isEqualTo(256);
    }

    @Test
    @DisplayName("previews a JPEG and a WebP, the WebP with the TwelveMonkeys decoder")
    void previewsJpegAndWebp() throws IOException {
        final BlobService.Blob jpeg = this.store(encode(gradient(300, 400, false), "jpeg"));
        final byte[] webpBytes;
        try (InputStream input = Objects.requireNonNull(ImagePreviewsTest.class.getResourceAsStream("still.webp"))) {
            webpBytes = input.readAllBytes();
        }
        final BlobService.Blob webp = this.store(webpBytes);

        final BufferedImage fromJpeg = read(this.previews.preview(jpeg, 64).orElseThrow());
        final BufferedImage fromWebp = read(this.previews.preview(webp, 64).orElseThrow());

        assertThat(fromJpeg.getWidth()).isEqualTo(48);
        assertThat(fromJpeg.getHeight()).isEqualTo(64);
        assertThat(webp.media().mediaType()).isEqualTo("image/webp");
        final int width = Objects.requireNonNull(webp.media().width());
        final int height = Objects.requireNonNull(webp.media().height());
        assertThat(Math.max(fromWebp.getWidth(), fromWebp.getHeight())).isEqualTo(64);
        assertThat(fromWebp.getWidth()).isEqualTo((int) Math.max(1, Math.round(width * 64.0 / Math.max(width,
                height))));
    }

    @Test
    @DisplayName("previews the first frame of an animated GIF")
    void previewsTheFirstFrame() {
        final BlobService.Blob gif = this.store(animatedGif(200, 100, Color.RED, Color.BLUE));

        final BufferedImage image = read(this.previews.preview(gif, 64).orElseThrow());

        assertThat(gif.media().frames()).isEqualTo(2);
        assertThat(image.getWidth()).isEqualTo(64);
        assertThat(new Color(image.getRGB(32, 16))).isEqualTo(Color.RED);
    }

    @Test
    @DisplayName("places a GIF's first frame on its logical screen when the frame covers only part of it")
    void previewsAGifWhoseFirstFrameIsSmaller() {
        final byte[] gif = singleFrameGif(100, 100, Color.RED);
        // The logical screen becomes 300 x 300; the frame stays 100 x 100 at the top left.
        gif[6] = (byte) 44;
        gif[7] = 1;
        gif[8] = (byte) 44;
        gif[9] = 1;
        final BlobService.Blob blob = this.store(gif);

        final BufferedImage image = read(this.previews.preview(blob, 64).orElseThrow());

        assertThat(blob.media().width()).isEqualTo(300);
        assertThat(image.getWidth()).isEqualTo(64);
        assertThat(image.getHeight()).isEqualTo(64);
        assertThat(new Color(image.getRGB(8, 8), true)).isEqualTo(Color.RED);
        assertThat(new Color(image.getRGB(56, 56), true).getAlpha()).as("outside the frame").isZero();
    }

    @Test
    @DisplayName("a small animated image gets a still preview of its first frame, never its playing original")
    void previewsSmallAnimationsAsStills() {
        final BlobService.Blob gif = this.store(animatedGif(40, 30, Color.BLUE, Color.GREEN));

        final ImagePreviews.Preview preview = this.previews.preview(gif, 64).orElseThrow();

        assertThat(preview.original()).isFalse();
        final BufferedImage image = read(preview);
        assertThat(image.getWidth()).isEqualTo(40);
        assertThat(new Color(image.getRGB(20, 15))).isEqualTo(Color.BLUE);
    }

    @Test
    @DisplayName("a progressive JPEG above 16 Mpx gets no preview, since its decoder would hold the whole image")
    void refusesLargeProgressiveJpegs() throws IOException {
        final BlobService.Blob jpeg = this.store(progressiveJpeg(4200, 4100));
        final BlobService.Blob small = this.store(progressiveJpeg(600, 400));

        assertThat(this.previews.preview(jpeg, 64)).isEmpty();
        assertThat(this.store.find(jpeg.hash(), 64).orElseThrow().kind()).isEqualTo(PreviewStore.Kind.FAILED);
        assertThat(read(this.previews.preview(small, 64).orElseThrow()).getWidth()).isEqualTo(64);
    }

    @Test
    @DisplayName("an image of tiny bytes and the most pixels the server allows is previewed from a subsampled read")
    void previewsADecompressionBomb() {
        final BufferedImage blank = new BufferedImage(8192, 8192, BufferedImage.TYPE_BYTE_BINARY);
        final byte[] bomb = encode(blank, "png");
        final BlobService.Blob blob = this.store(bomb);

        final BufferedImage image = read(this.previews.preview(blob, 64).orElseThrow());

        assertThat(bomb.length).as("a few kilobytes for 64 Mpx").isLessThan(100_000);
        // Subsampled, the decoder keeps 128 x 128 pixels of the 8192 x 8192, so the test JVM's 1 GB heap holds it.
        assertThat(image.getWidth()).isEqualTo(64);
    }

    @Test
    @DisplayName("an image no larger than the size is its own preview, and nothing is kept for it")
    void answersSmallImagesWithTheOriginal() {
        final BlobService.Blob blob = this.store(encode(gradient(64, 30, true), "png"));

        assertThat(this.previews.preview(blob, 64)).contains(ImagePreviews.Preview.ORIGINAL);
        assertThat(this.store.find(blob.hash(), 64)).isEmpty();
    }

    @Test
    @DisplayName("an image whose preview would not be smaller than its bytes is answered with the original")
    void answersWithTheOriginalWhenThePreviewIsNotSmaller() {
        // A one-bit checkerboard compresses to almost nothing; scaled down, it turns into gray moire in full color.
        final BufferedImage board = new BufferedImage(2000, 2000, BufferedImage.TYPE_BYTE_BINARY);
        for (int y = 0; y < 2000; y++) {
            for (int x = (y & 1); x < 2000; x += 2) {
                board.setRGB(x, y, 0xFFFFFFFF);
            }
        }
        final BlobService.Blob blob = this.store(encode(board, "png"));

        assertThat(this.previews.preview(blob, 256)).contains(ImagePreviews.Preview.ORIGINAL);
        assertThat(this.store.find(blob.hash(), 256).orElseThrow().kind()).isEqualTo(PreviewStore.Kind.ORIGINAL);
    }

    @Test
    @DisplayName("a file that is no image, and an image whose pixels cannot be decoded, have no preview")
    void refusesWhatItCannotDecode() {
        final BlobService.Blob svg = this.store("<svg xmlns=\"http://www.w3.org/2000/svg\"/>"
                .getBytes(StandardCharsets.UTF_8));
        final BlobService.Blob broken = this.store(brokenPng(300, 300));

        assertThat(this.previews.preview(svg, 64)).isEmpty();
        assertThat(broken.media().mediaType()).as("the header is fine").isEqualTo("image/png");
        assertThat(this.previews.preview(broken, 64)).isEmpty();
        assertThat(this.store.find(broken.hash(), 64).orElseThrow().kind()).isEqualTo(PreviewStore.Kind.FAILED);
        assertThat(this.previews.preview(broken, 64)).as("not decoded again").isEmpty();
        assertThatThrownBy(() -> this.previews.preview(svg, 100)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    @DisplayName("bytes that cannot be read now are answered with 503 and kept as no verdict, so a later request heals")
    void keepsNoVerdictWhenTheBytesAreMissing() throws IOException {
        final byte[] png = encode(gradient(320, 200, false), "png");
        final BlobService.Blob blob = this.store(png);
        assertThat(this.bytes.contains(blob.hash())).isTrue();
        this.bytes.delete(blob.hash());

        assertThatThrownBy(() -> this.previews.preview(blob, 64)).isInstanceOfSatisfying(ApiException.class,
                refusal -> assertThat(refusal.status().value()).isEqualTo(503));
        assertThat(this.store.find(blob.hash(), 64)).isEmpty();

        assertThat(this.blobs.store(new ByteArrayInputStream(png))).isEqualTo(blob);
        assertThat(read(this.previews.preview(blob, 64).orElseThrow()).getWidth()).isEqualTo(64);
    }

    @Test
    @DisplayName("a preview goes with its content when the collector removes the content")
    void goesWithItsContent() {
        final BlobService.Blob blob = this.store(encode(gradient(500, 90, false), "png"));
        final Path file = Objects.requireNonNull(this.previews.preview(blob, 64).orElseThrow().file());
        this.jdbc.sql("update blob set touched_at = :then where hash = :hash")
                .param("then", OffsetDateTime.ofInstant(Instant.parse("2020-01-01T00:00:00Z"), ZoneOffset.UTC))
                .param("hash", blob.hash().hex()).update();

        this.collector.collect();

        assertThat(this.blobs.find(blob.hash())).isEmpty();
        assertThat(file).doesNotExist();
        assertThat(this.store.find(blob.hash(), 64)).isEmpty();
    }

    /**
     * Stores bytes.
     *
     * @param bytes the bytes
     * @return the stored content
     */
    @NotNull
    private BlobService.Blob store(@NotNull final byte[] bytes) {
        return this.blobs.store(new ByteArrayInputStream(bytes));
    }

    /**
     * Decodes a preview.
     *
     * @param preview the preview, not the original
     * @return the decoded image
     */
    @NotNull
    private static BufferedImage read(@NotNull final ImagePreviews.Preview preview) {
        assertThat(preview.original()).isFalse();
        try {
            return Objects.requireNonNull(ImageIO.read(Objects.requireNonNull(preview.file()).toFile()));
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Draws a gradient with noise, so it does not compress to nothing.
     *
     * @param width  the width
     * @param height the height
     * @param alpha  whether it has an alpha channel
     * @return the image
     */
    @NotNull
    private static BufferedImage gradient(final int width, final int height, final boolean alpha) {
        final BufferedImage image = new BufferedImage(width, height, alpha ? BufferedImage.TYPE_INT_ARGB
                : BufferedImage.TYPE_INT_RGB);
        final Random random = new Random(width * 7L + height);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                image.setRGB(x, y, new Color(x * 255 / width, y * 255 / height, random.nextInt(256),
                        alpha ? 128 + random.nextInt(128) : 255).getRGB());
            }
        }
        return image;
    }

    /**
     * Encodes an image.
     *
     * @param image  the image
     * @param format the format name
     * @return the bytes
     */
    @NotNull
    private static byte[] encode(@NotNull final BufferedImage image, @NotNull final String format) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            assertThat(ImageIO.write(image, format, out)).isTrue();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return out.toByteArray();
    }

    /**
     * Writes a GIF of two frames of one color each.
     *
     * @param width  the width
     * @param height the height
     * @param first  the first frame's color
     * @param second the second frame's color
     * @return the bytes
     */
    @NotNull
    private static byte[] animatedGif(final int width, final int height, @NotNull final Color first,
                                      @NotNull final Color second) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final ImageWriter writer = ImageIO.getImageWritersByFormatName("gif").next();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(output);
            writer.prepareWriteSequence(null);
            for (final Color color : new Color[] {first, second}) {
                final BufferedImage frame = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
                final Graphics2D graphics = frame.createGraphics();
                graphics.setColor(color);
                graphics.fillRect(0, 0, width, height);
                graphics.dispose();
                writer.writeToSequence(new IIOImage(frame, null, null), null);
            }
            writer.endWriteSequence();
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    /**
     * Writes a GIF of one frame of one color.
     *
     * @param width  the width
     * @param height the height
     * @param color  the color
     * @return the bytes
     */
    @NotNull
    private static byte[] singleFrameGif(final int width, final int height, @NotNull final Color color) {
        final BufferedImage frame = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        final Graphics2D graphics = frame.createGraphics();
        graphics.setColor(color);
        graphics.fillRect(0, 0, width, height);
        graphics.dispose();
        return encode(frame, "gif");
    }

    /**
     * Writes a gray progressive JPEG.
     *
     * @param width  the width
     * @param height the height
     * @return the bytes
     * @throws IOException if it cannot be written
     */
    @NotNull
    private static byte[] progressiveJpeg(final int width, final int height) throws IOException {
        final BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        final Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.GRAY);
        graphics.fillRect(0, 0, width / 2, height);
        graphics.dispose();
        final ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (ImageOutputStream output = ImageIO.createImageOutputStream(out)) {
            writer.setOutput(output);
            final ImageWriteParam param = writer.getDefaultWriteParam();
            param.setProgressiveMode(ImageWriteParam.MODE_DEFAULT);
            writer.write(null, new IIOImage(image, null, null), param);
        } finally {
            writer.dispose();
        }
        return out.toByteArray();
    }

    /**
     * Writes a PNG whose chunks are well formed but whose image data is no compressed stream.
     *
     * @param width  the width in its header
     * @param height the height in its header
     * @return the bytes
     */
    @NotNull
    private static byte[] brokenPng(final int width, final int height) {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(new byte[] {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'});
        final ByteArrayOutputStream header = new ByteArrayOutputStream();
        int32(header, width);
        int32(header, height);
        header.writeBytes(new byte[] {8, 6, 0, 0, 0});
        chunk(out, "IHDR", header.toByteArray());
        chunk(out, "IDAT", "this is no deflate stream at all".getBytes(StandardCharsets.US_ASCII));
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    /**
     * Writes a PNG chunk with its checksum.
     *
     * @param out  the stream
     * @param type the chunk type
     * @param data the data
     */
    private static void chunk(@NotNull final ByteArrayOutputStream out, @NotNull final String type,
                              @NotNull final byte[] data) {
        int32(out, data.length);
        final byte[] name = type.getBytes(StandardCharsets.US_ASCII);
        out.writeBytes(name);
        out.writeBytes(data);
        final CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(data);
        int32(out, (int) crc.getValue());
    }

    /**
     * Writes a big-endian 32-bit number.
     *
     * @param out   the stream
     * @param value the number
     */
    private static void int32(@NotNull final ByteArrayOutputStream out, final int value) {
        out.write(value >>> 24);
        out.write(value >>> 16);
        out.write(value >>> 8);
        out.write(value);
    }
}
