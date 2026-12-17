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

import com.twelvemonkeys.imageio.plugins.webp.WebPImageReaderSpi;
import de.splatgames.parison.server.common.concurrent.GracefulStop;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.blob.service.BlobService;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Iterator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import javax.imageio.ImageIO;
import javax.imageio.ImageReadParam;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadata;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/**
 * Makes small previews of stored images, lazily, and keeps them beside the content in the {@link PreviewStore}.
 *
 * <h2>What a preview is</h2>
 * A PNG whose longest side is one of {@link #SIZES}, with the image's first frame scaled to fit and its transparency
 * kept. A still image whose longest side is no larger than the size has no preview: the original is its own preview,
 * and so is a still image whose preview would have as many bytes as the original or more. An animated image always
 * gets a preview of its first frame, since its original would play. A preview depends only on the content, so files
 * with identical bytes share it, and it is removed with its content.
 *
 * <h2>Decoding safely</h2>
 * <ul>
 *   <li>Only content the {@link MediaSniffer} accepted as an image is decoded, so its size, pixels and frames were
 *       checked against the server's limits from the header before a byte of it was decoded. PNG, JPEG and GIF are
 *       decoded by the JDK, WebP by TwelveMonkeys; anything else, SVG included, never.</li>
 *   <li>The decoder reads with source subsampling, so it keeps only every n-th pixel of every n-th row and the
 *       decoded image is at most twice the preview's size per side, whatever the original's size. Two decoders hold
 *       the whole image however it is read: the WebP decoder, and the JDK's decoder of a progressive JPEG, whose
 *       coefficients for the whole image sit in native memory. Above {@value #MAX_WHOLE_PIXELS} pixels such an image
 *       gets no preview.</li>
 *   <li>Each preview is decoded on one thread of a pool of {@value #CONCURRENCY}. A decoder is given out only while a
 *       thread is free and is taken back only when its decoding has really stopped, also after a timeout, so the
 *       pool never queues work and a timeout counts decoding alone. A request waits at most {@link #WAIT} for a
 *       decoder, else {@code 503}; a decoding is aborted after {@link #TIMEOUT}.</li>
 *   <li>Only a verdict on the content is kept: an image the decoder cannot read, or one beyond the bounds above, is
 *       marked as having no preview and is not decoded again. A timeout, an error reading the bytes, a lack of memory
 *       or a busy server is answered with {@code 503} and tried again next time.</li>
 * </ul>
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PreviewStore
 */
@Service
public class ImagePreviews implements DisposableBean {

    /**
     * The sizes a preview can have, as its longest side in pixels: one for rows of a list, one for a grid of tiles.
     */
    @NotNull
    @Unmodifiable
    public static final List<Integer> SIZES = List.of(64, 256);

    /**
     * How many previews are decoded at the same time on the whole server.
     */
    static final int CONCURRENCY = 2;

    /**
     * The most pixels of an image that a decoder holds whole, a WebP or a progressive JPEG, that is decoded for a
     * preview: 16 Mpx.
     */
    static final long MAX_WHOLE_PIXELS = 1L << 24;

    /**
     * How long a request waits for a free decoder.
     */
    @NotNull
    static final Duration WAIT = Duration.ofSeconds(10);

    /**
     * How long one decoding may take.
     */
    @NotNull
    static final Duration TIMEOUT = Duration.ofSeconds(20);

    /**
     * How long a client is asked to wait after a refusal for lack of time or decoders.
     */
    @NotNull
    private static final Duration RETRY = Duration.ofSeconds(5);

    /**
     * Logs images that could not be decoded.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ImagePreviews.class);

    /**
     * Reads the content.
     */
    @NotNull
    private final BlobService blobs;

    /**
     * Keeps the previews.
     */
    @NotNull
    private final PreviewStore previews;

    /**
     * The limits an image is held to.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * How long a request waits for a decoder.
     */
    @NotNull
    private final Duration wait;

    /**
     * How long one decoding may take.
     */
    @NotNull
    private final Duration timeout;

    /**
     * Turns an image into the bytes of its preview.
     */
    @NotNull
    private final Decoder decoder;

    /**
     * Gives out the decoders; one permit per thread of {@link #decoders}.
     */
    @NotNull
    private final Semaphore permits = new Semaphore(CONCURRENCY, true);

    /**
     * Runs the decoding, one image per thread.
     */
    @NotNull
    private final ExecutorService decoders;

    /**
     * Creates the service.
     *
     * @param blobs    reads the content
     * @param previews keeps the previews
     * @param settings the limits an image is held to
     * @throws NullPointerException if an argument is {@code null}
     */
    @Autowired
    public ImagePreviews(@NotNull final BlobService blobs,
                         @NotNull final PreviewStore previews,
                         @NotNull final ServerSettings settings) {
        this(blobs, previews, settings, WAIT, TIMEOUT, null);
    }

    /**
     * Creates the service with other bounds or another decoder, for tests.
     *
     * @param blobs    reads the content
     * @param previews keeps the previews
     * @param settings the limits an image is held to
     * @param wait     how long a request waits for a decoder
     * @param timeout  how long one decoding may take
     * @param decoder  turns an image into its preview's bytes, or {@code null} for the real decoding
     * @throws NullPointerException if an argument other than {@code decoder} is {@code null}
     */
    ImagePreviews(@NotNull final BlobService blobs,
                  @NotNull final PreviewStore previews,
                  @NotNull final ServerSettings settings,
                  @NotNull final Duration wait,
                  @NotNull final Duration timeout,
                  @Nullable final Decoder decoder) {
        this.blobs = Objects.requireNonNull(blobs, "blobs");
        this.previews = Objects.requireNonNull(previews, "previews");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.wait = Objects.requireNonNull(wait, "wait");
        this.timeout = Objects.requireNonNull(timeout, "timeout");
        this.decoder = decoder == null ? this::render : decoder;
        this.decoders = Executors.newFixedThreadPool(CONCURRENCY, Thread.ofPlatform().daemon().name("preview-", 0)
                .factory());
    }

    /**
     * Returns the preview of an image of a size, making it if it was not made yet.
     *
     * @param blob the image's content
     * @param size the preview's longest side, one of {@link #SIZES}
     * @return the preview, the original standing in for it, or empty if the content has no preview: it is no image
     *         Parison decodes, or it cannot be decoded within the bounds
     * @throws NullPointerException     if {@code blob} is {@code null}
     * @throws IllegalArgumentException if {@code size} is not one of {@link #SIZES}
     * @throws ApiException             with status 503 if no decoder was free in time, or the preview could not be made
     *                                  now for a reason that may pass: a timeout, an error reading the bytes, a lack
     *                                  of memory; nothing is kept then, so the next request tries again
     */
    @NotNull
    public Optional<Preview> preview(@NotNull final BlobService.Blob blob, final int size) {
        final Peek peek = this.peek(blob, size);
        if (peek.state() != State.PENDING) {
            return Optional.ofNullable(peek.preview());
        }
        try {
            if (!this.permits.tryAcquire(this.wait.toMillis(), TimeUnit.MILLISECONDS)) {
                throw ApiException.unavailable("The server is busy making previews; try again in a few seconds",
                        RETRY);
            }
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw ApiException.unavailable("The preview was interrupted; try again", RETRY);
        }
        boolean handedOver = false;
        try {
            final Peek meanwhile = this.peek(blob, size);
            if (meanwhile.state() != State.PENDING) {
                return Optional.ofNullable(meanwhile.preview());
            }
            final AtomicReference<ImageReader> reader = new AtomicReference<>();
            final Future<byte[]> decoding = this.decoders.submit(() -> {
                try {
                    return this.decoder.decode(blob, size, reader);
                } finally {
                    this.permits.release();
                }
            });
            handedOver = true;
            return this.finish(blob, size, decoding, reader);
        } catch (final RejectedExecutionException exception) {
            throw ApiException.unavailable("The server is stopping; try again later", RETRY);
        } finally {
            if (!handedOver) {
                this.permits.release();
            }
        }
    }

    /**
     * Tells what is known about the preview of an image of a size, without decoding anything.
     *
     * @param blob the image's content
     * @param size the preview's longest side, one of {@link #SIZES}
     * @return the preview or the original when it is ready, {@link State#NONE} when the content has none, or
     *         {@link State#PENDING} when it was not made yet
     * @throws NullPointerException     if {@code blob} is {@code null}
     * @throws IllegalArgumentException if {@code size} is not one of {@link #SIZES}
     */
    @NotNull
    public Peek peek(@NotNull final BlobService.Blob blob, final int size) {
        Objects.requireNonNull(blob, "blob");
        if (!SIZES.contains(size)) {
            throw new IllegalArgumentException("A preview has one of the sizes " + SIZES + ", not " + size);
        }
        final MediaInfo media = blob.media();
        if (!media.isImage()) {
            return new Peek(State.NONE, null);
        }
        final boolean still = Objects.requireNonNull(media.frames()) == 1;
        if (still && Math.max(Objects.requireNonNull(media.width()), Objects.requireNonNull(media.height())) <= size) {
            return new Peek(State.READY, Preview.ORIGINAL);
        }
        final PreviewStore.Entry entry = this.previews.find(blob.hash(), size).orElse(null);
        if (entry == null) {
            return new Peek(State.PENDING, null);
        }
        return switch (entry.kind()) {
            case PREVIEW -> new Peek(State.READY, new Preview(Objects.requireNonNull(entry.path())));
            case ORIGINAL -> new Peek(State.READY, Preview.ORIGINAL);
            case FAILED -> new Peek(State.NONE, null);
        };
    }

    /**
     * Waits for a decoding, bounded in time, and keeps its verdict on the content.
     *
     * @param blob     the image's content
     * @param size     the preview's size
     * @param decoding the decoding, already running
     * @param reader   the decoder, so a timeout can abort it
     * @return the preview, the original, or empty if the content cannot be decoded
     * @throws ApiException with status 503 for a failure that may pass
     */
    @NotNull
    private Optional<Preview> finish(@NotNull final BlobService.Blob blob,
                                     final int size,
                                     @NotNull final Future<byte[]> decoding,
                                     @NotNull final AtomicReference<ImageReader> reader) {
        final byte[] png;
        try {
            png = decoding.get(this.timeout.toMillis(), TimeUnit.MILLISECONDS);
        } catch (final TimeoutException exception) {
            final ImageReader running = reader.get();
            if (running != null) {
                running.abort();
            }
            // Asked to stop through the reader, never interrupted.
            decoding.cancel(false);
            LOG.warn("Decoding image {} for a preview took longer than {}", blob.hash(), this.timeout);
            throw ApiException.unavailable("The preview took too long to make; try again later", RETRY);
        } catch (final InterruptedException exception) {
            Thread.currentThread().interrupt();
            final ImageReader running = reader.get();
            if (running != null) {
                running.abort();
            }
            decoding.cancel(false);
            throw ApiException.unavailable("The preview was interrupted; try again", RETRY);
        } catch (final ExecutionException exception) {
            final Throwable cause = exception.getCause();
            if (cause instanceof Undecodable) {
                LOG.info("Image {} gets no preview: {}", blob.hash(), cause.getMessage());
                this.previews.putFailed(blob.hash(), size);
                return Optional.empty();
            }
            LOG.warn("Image {} could not be decoded for a preview now: {}", blob.hash(), String.valueOf(cause));
            throw ApiException.unavailable("The preview could not be made now; try again later", RETRY);
        }
        final boolean still = Objects.requireNonNull(blob.media().frames()) == 1;
        if (still && png.length >= blob.size()) {
            this.previews.putOriginal(blob.hash(), size);
            return Optional.of(Preview.ORIGINAL);
        }
        return Optional.of(new Preview(this.previews.putPreview(blob.hash(), size, png)));
    }

    /**
     * Decodes an image's first frame with subsampling and writes it scaled to fit as a PNG.
     *
     * @param blob   the image's content
     * @param size   the preview's size
     * @param holder receives the reader, so a timeout can abort it
     * @return the PNG
     * @throws Undecodable if the content cannot be decoded within the bounds; the verdict is kept
     * @throws IOException if the stored bytes cannot be opened or read now; nothing is kept
     */
    @NotNull
    private byte[] render(@NotNull final BlobService.Blob blob,
                          final int size,
                          @NotNull final AtomicReference<ImageReader> holder) throws Undecodable, IOException {
        final MediaInfo media = blob.media();
        final int width = Objects.requireNonNull(media.width());
        final int height = Objects.requireNonNull(media.height());
        final long pixels = (long) width * height;
        if (pixels > this.settings.fileLimits().imagePixels()) {
            throw new Undecodable("it has more pixels than the server's limit");
        }
        if ("image/webp".equals(media.mediaType()) && pixels > MAX_WHOLE_PIXELS) {
            throw new Undecodable("a WebP above " + MAX_WHOLE_PIXELS + " pixels is decoded whole");
        }
        final ImageReader reader = readerFor(media.mediaType());
        holder.set(reader);
        final ChannelImageInputStream input;
        try {
            input = new ChannelImageInputStream(this.blobs.openChannel(blob.hash()));
        } catch (final IOException exception) {
            reader.dispose();
            throw exception;
        }
        try (input) {
            reader.setInput(input, true, false);
            final boolean gif = "image/gif".equals(media.mediaType());
            final int frameWidth = reader.getWidth(0);
            final int frameHeight = reader.getHeight(0);
            if (gif ? frameWidth > width || frameHeight > height : frameWidth != width || frameHeight != height) {
                throw new Undecodable("the decoder reads " + frameWidth + "x" + frameHeight + ", the header says "
                        + width + "x" + height);
            }
            if ("image/jpeg".equals(media.mediaType()) && pixels > MAX_WHOLE_PIXELS
                    && progressive(reader.getImageMetadata(0))) {
                throw new Undecodable("a progressive JPEG above " + MAX_WHOLE_PIXELS + " pixels is decoded whole");
            }
            final int step = Math.max(1, Math.max(width, height) / (2 * size));
            final ImageReadParam param = reader.getDefaultReadParam();
            param.setSourceSubsampling(step, step, 0, 0);
            BufferedImage decoded = reader.read(0, param);
            if (gif && (frameWidth != width || frameHeight != height)) {
                decoded = onScreen(decoded, reader.getImageMetadata(0), width, height, step);
            }
            return png(scale(decoded, size));
        } catch (final IOException exception) {
            // A failure to read the stored bytes may pass; anything else the decoder throws is about the image.
            for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
                if (cause instanceof final ChannelImageInputStream.ReadFailure failure) {
                    throw failure;
                }
            }
            throw new Undecodable(exception.getMessage());
        } catch (final RuntimeException exception) {
            throw new Undecodable(String.valueOf(exception));
        } finally {
            reader.dispose();
        }
    }

    /**
     * Tells whether a JPEG is progressive, from its metadata.
     *
     * @param metadata the image's metadata
     * @return {@code true} if its frame header names the progressive process
     */
    private static boolean progressive(@Nullable final IIOMetadata metadata) {
        if (metadata == null) {
            return false;
        }
        final Node sof = find(metadata.getAsTree("javax_imageio_jpeg_image_1.0"), "sof");
        final Node process = sof == null || sof.getAttributes() == null ? null
                : sof.getAttributes().getNamedItem("process");
        return process != null && "2".equals(process.getNodeValue());
    }

    /**
     * Places a GIF's first frame where it lies on the image's logical screen, since an optimized GIF's first frame
     * may cover only part of it.
     *
     * @param frame    the decoded frame, subsampled
     * @param metadata the frame's metadata
     * @param width    the logical screen's width
     * @param height   the logical screen's height
     * @param step     the subsampling step
     * @return the screen with the frame on it
     */
    @NotNull
    private static BufferedImage onScreen(@NotNull final BufferedImage frame,
                                          @Nullable final IIOMetadata metadata,
                                          final int width,
                                          final int height,
                                          final int step) {
        int left = 0;
        int top = 0;
        final Node descriptor = metadata == null ? null
                : find(metadata.getAsTree("javax_imageio_gif_image_1.0"), "ImageDescriptor");
        final NamedNodeMap attributes = descriptor == null ? null : descriptor.getAttributes();
        if (attributes != null) {
            left = number(attributes.getNamedItem("imageLeftPosition"));
            top = number(attributes.getNamedItem("imageTopPosition"));
        }
        final BufferedImage screen = new BufferedImage(Math.max(1, (width + step - 1) / step),
                Math.max(1, (height + step - 1) / step), BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = screen.createGraphics();
        try {
            graphics.drawImage(frame, left / step, top / step, null);
        } finally {
            graphics.dispose();
        }
        return screen;
    }

    /**
     * Reads a number from an attribute.
     *
     * @param attribute the attribute, or {@code null}
     * @return its value, 0 if it has none
     */
    private static int number(@Nullable final Node attribute) {
        if (attribute == null) {
            return 0;
        }
        try {
            return Math.max(0, Integer.parseInt(attribute.getNodeValue()));
        } catch (final NumberFormatException exception) {
            return 0;
        }
    }

    /**
     * Finds the first element of a name in a metadata tree, depth first.
     *
     * @param node the tree
     * @param name the element's name
     * @return the element, or {@code null}
     */
    @Nullable
    private static Node find(@NotNull final Node node, @NotNull final String name) {
        if (name.equals(node.getNodeName())) {
            return node;
        }
        for (Node child = node.getFirstChild(); child != null; child = child.getNextSibling()) {
            final Node found = find(child, name);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    /**
     * Returns a decoder for a media type.
     *
     * @param mediaType the sniffed media type
     * @return the decoder
     * @throws Undecodable if Parison does not decode the type
     * @throws IOException if the WebP decoder cannot be created
     */
    @NotNull
    private static ImageReader readerFor(@NotNull final String mediaType) throws Undecodable, IOException {
        if ("image/webp".equals(mediaType)) {
            return new WebPImageReaderSpi().createReaderInstance();
        }
        final String format = switch (mediaType) {
            case "image/png" -> "png";
            case "image/jpeg" -> "jpeg";
            case "image/gif" -> "gif";
            default -> null;
        };
        final Iterator<ImageReader> readers = format == null ? null : ImageIO.getImageReadersByFormatName(format);
        if (readers == null || !readers.hasNext()) {
            throw new Undecodable("there is no decoder for " + mediaType);
        }
        return readers.next();
    }

    /**
     * Scales a decoded image to fit a square of a size, keeping its transparency.
     *
     * @param decoded the decoded image
     * @param size    the side of the square
     * @return the scaled image
     */
    @NotNull
    static BufferedImage scale(@NotNull final BufferedImage decoded, final int size) {
        final int width = decoded.getWidth();
        final int height = decoded.getHeight();
        final double factor = Math.min(1.0, (double) size / Math.max(width, height));
        final int targetWidth = Math.max(1, (int) Math.round(width * factor));
        final int targetHeight = Math.max(1, (int) Math.round(height * factor));
        final BufferedImage target = new BufferedImage(targetWidth, targetHeight, BufferedImage.TYPE_INT_ARGB);
        final Graphics2D graphics = target.createGraphics();
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            graphics.drawImage(decoded, 0, 0, targetWidth, targetHeight, null);
        } finally {
            graphics.dispose();
        }
        return target;
    }

    /**
     * Writes an image as a PNG.
     *
     * @param image the image
     * @return the PNG's bytes
     * @throws IOException if the image cannot be written
     */
    @NotNull
    private static byte[] png(@NotNull final BufferedImage image) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        if (!ImageIO.write(image, "png", out)) {
            throw new IOException("The JDK has no PNG writer");
        }
        return out.toByteArray();
    }

    /**
     * Stops the decoder threads when the server stops, without interrupting a decoding under way.
     */
    @Override
    public void destroy() {
        GracefulStop.stop(this.decoders, "image decoder");
    }

    /**
     * Turns an image into the bytes of its preview, on a decoder thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    interface Decoder {

        /**
         * Decodes an image and writes its preview.
         *
         * @param blob   the image's content
         * @param size   the preview's size
         * @param holder receives the reader, so a timeout can abort it
         * @return the preview's PNG
         * @throws Undecodable if the content cannot be decoded; the verdict is kept
         * @throws IOException if the bytes cannot be read now
         */
        @NotNull
        byte[] decode(@NotNull final BlobService.Blob blob,
                      final int size,
                      @NotNull final AtomicReference<ImageReader> holder) throws Undecodable, IOException;
    }

    /**
     * A verdict on the content: it cannot be decoded for a preview, whenever it is tried.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Undecodable extends Exception {

        /**
         * The version of the serialized form.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the verdict.
         *
         * @param reason why, for the log
         */
        Undecodable(@Nullable final String reason) {
            super(reason);
        }
    }

    /**
     * What is known about a preview without decoding.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum State {

        /**
         * The preview, or the original standing in for it, is ready.
         */
        READY,

        /**
         * The content has no preview.
         */
        NONE,

        /**
         * The preview was not made yet.
         */
        PENDING
    }

    /**
     * What is known about a preview without decoding.
     *
     * @param state   what is known
     * @param preview the preview for {@link State#READY}, else {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Peek(@NotNull State state, @Nullable Preview preview) {
    }

    /**
     * A preview to hand out.
     *
     * @param file the preview's PNG file, or {@code null} if the original stands in for it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Preview(@Nullable Path file) {

        /**
         * The original stands in for the preview.
         */
        @NotNull
        public static final Preview ORIGINAL = new Preview(null);

        /**
         * Tells whether the original stands in for the preview.
         *
         * @return {@code true} if the original is to be handed out
         */
        public boolean original() {
            return this.file == null;
        }
    }
}
