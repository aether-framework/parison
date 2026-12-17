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
package de.splatgames.parison.glazz2d.collision;

import de.splatgames.parison.glazz2d.world.XmlTree;
import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import java.util.Set;
import java.util.zip.CRC32;
import java.util.zip.Deflater;
import java.util.zip.Inflater;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The collision bitfields of a Glazz2D world: one 1-bit image per chunk, one pixel per map pixel, black where the
 * ground is solid.
 *
 * <p>A chunk's bitfield is the union of the rectangles of its collision layers: each rectangle covers every pixel it
 * touches, from {@code floor(x)} to {@code ceil(x + w)}, clipped to the chunk. Tile objects, polygons and ellipses are
 * not rectangles and block nothing here. A season's bitfield adds the rectangles of that season's collision layer.
 *
 * <p>The image is a PNG of bit depth 1 and color type 0 (grayscale), not interlaced, every row with filter type 0, all
 * rows in one {@code IDAT} chunk compressed by zlib at level 9: the bytes the engine's pipeline has always written.
 *
 * <p>Instances are mutable and confined to one thread; the static methods are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class Bitfields {

    /**
     * The PNG signature.
     */
    @NotNull
    private static final byte[] SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1a, '\n'};

    /**
     * The width of the bitfield in pixels.
     */
    private final int width;

    /**
     * The height of the bitfield in pixels.
     */
    private final int height;

    /**
     * The solid pixels, row by row, 64 pixels per word, bit {@code x % 64} of word {@code x / 64} for column x.
     */
    @NotNull
    private final long[] bits;

    /**
     * The words per row.
     */
    private final int words;

    /**
     * Creates a bitfield without solid pixels.
     *
     * @param width  the width in pixels, at least 1
     * @param height the height in pixels, at least 1
     * @throws IllegalArgumentException if a size is less than 1 or the bitfield would be too large
     */
    Bitfields(final int width, final int height) {
        if (width < 1 || height < 1 || (long) width * height > 1L << 28) {
            throw new IllegalArgumentException("A bitfield has 1 to 2^28 pixels, not " + width + " by " + height);
        }
        this.width = width;
        this.height = height;
        this.words = (width + 63) >>> 6;
        this.bits = new long[this.words * height];
    }

    /**
     * Rasterizes the rectangles of a chunk's collision layers.
     *
     * @param chunk  the chunk's tree
     * @param groups the names of the object layers whose rectangles are solid
     * @return the bitfield, as wide and high as the chunk's pixels
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the chunk's size or a rectangle's number is not readable
     */
    @NotNull
    public static Bitfields of(@NotNull final XmlTree.Element chunk, @NotNull final Set<String> groups) {
        Objects.requireNonNull(chunk, "chunk");
        Objects.requireNonNull(groups, "groups");
        final int pixelWidth = integer(chunk, "width") * integer(chunk, "tilewidth");
        final int pixelHeight = integer(chunk, "height") * integer(chunk, "tileheight");
        final Bitfields field = new Bitfields(pixelWidth, pixelHeight);
        for (final XmlTree.Element group : chunk.children("objectgroup")) {
            if (!groups.contains(group.attribute("name"))) {
                continue;
            }
            for (final XmlTree.Element object : group.children("object")) {
                if (object.attribute("gid") != null || object.child("polygon") != null
                        || object.child("ellipse") != null) {
                    continue;
                }
                final double x = number(object, "x");
                final double y = number(object, "y");
                final double w = number(object, "width");
                final double h = number(object, "height");
                field.fill(Math.floor(x), Math.floor(y), Math.ceil(x + w), Math.ceil(y + h));
            }
        }
        return field;
    }

    /**
     * Makes the pixels of a rectangle solid, clipped to the bitfield.
     *
     * @param left   the first column
     * @param top    the first row
     * @param right  the column after the last
     * @param bottom the row after the last
     */
    void fill(final double left, final double top, final double right, final double bottom) {
        final int a = (int) Math.max(left, 0);
        final int c = (int) Math.min(right, this.width);
        final int b = (int) Math.max(top, 0);
        final int d = (int) Math.min(bottom, this.height);
        if (a >= c || b >= d) {
            return;
        }
        for (int row = b; row < d; row++) {
            final int base = row * this.words;
            for (int column = a; column < c; ) {
                final int word = column >>> 6;
                final int from = column & 63;
                final int to = Math.min(64, from + (c - column));
                final long mask = to == 64 ? -1L << from : ((1L << to) - 1) & (-1L << from);
                this.bits[base + word] |= mask;
                column += to - from;
            }
        }
    }

    /**
     * Makes one pixel solid, if it lies in the bitfield.
     *
     * @param x the column
     * @param y the row
     */
    public void set(final int x, final int y) {
        if (x >= 0 && y >= 0 && x < this.width && y < this.height) {
            this.bits[y * this.words + (x >>> 6)] |= 1L << (x & 63);
        }
    }

    /**
     * Tells whether a pixel is solid; pixels outside are free.
     *
     * @param x the column
     * @param y the row
     * @return {@code true} if the pixel is solid
     */
    public boolean solid(final int x, final int y) {
        return x >= 0 && y >= 0 && x < this.width && y < this.height
                && (this.bits[y * this.words + (x >>> 6)] >>> (x & 63) & 1L) != 0;
    }

    /**
     * Counts the solid pixels.
     *
     * @return the count
     */
    public long count() {
        long count = 0;
        for (final long word : this.bits) {
            count += Long.bitCount(word);
        }
        return count;
    }

    /**
     * Returns the width.
     *
     * @return the width in pixels
     */
    public int width() {
        return this.width;
    }

    /**
     * Returns the height.
     *
     * @return the height in pixels
     */
    public int height() {
        return this.height;
    }

    /**
     * Writes the bitfield as a 1-bit grayscale PNG, black for solid pixels, white for free ones, padding bits 0.
     *
     * @return the PNG's bytes
     */
    @NotNull
    public byte[] png() {
        final int rowBytes = (this.width + 7) >>> 3;
        final byte[] raw = new byte[(rowBytes + 1) * this.height];
        int at = 0;
        for (int row = 0; row < this.height; row++) {
            raw[at++] = 0;
            for (int index = 0; index < rowBytes; index++) {
                int value = 0;
                for (int bit = 0; bit < 8; bit++) {
                    final int column = index * 8 + bit;
                    if (column < this.width && !this.solid(column, row)) {
                        value |= 0x80 >>> bit;
                    }
                }
                raw[at++] = (byte) value;
            }
        }
        final ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length / 16 + 128);
        out.writeBytes(SIGNATURE);
        chunk(out, "IHDR", ByteBuffer.allocate(13).putInt(this.width).putInt(this.height).put((byte) 1)
                .put((byte) 0).put((byte) 0).put((byte) 0).put((byte) 0).array());
        chunk(out, "IDAT", deflate(raw));
        chunk(out, "IEND", new byte[0]);
        return out.toByteArray();
    }

    /**
     * Reads a 1-bit grayscale PNG as {@link #png()} writes it, and as any such PNG with the five row filters.
     *
     * @param png the image
     * @return the bitfield
     * @throws NullPointerException if {@code png} is {@code null}
     * @throws IllegalArgumentException if the image is no non-interlaced 1-bit grayscale PNG or is damaged
     */
    @NotNull
    public static Bitfields read(@NotNull final byte[] png) {
        Objects.requireNonNull(png, "png");
        if (png.length < SIGNATURE.length + 25 || !java.util.Arrays.equals(png, 0, SIGNATURE.length, SIGNATURE, 0,
                SIGNATURE.length)) {
            throw new IllegalArgumentException("The image is no PNG");
        }
        final ByteBuffer buffer = ByteBuffer.wrap(png);
        buffer.position(SIGNATURE.length);
        int width = -1;
        int height = -1;
        final ByteArrayOutputStream data = new ByteArrayOutputStream();
        while (buffer.remaining() >= 12) {
            final int length = buffer.getInt();
            final byte[] type = new byte[4];
            buffer.get(type);
            if (length < 0 || length > buffer.remaining() - 4) {
                throw new IllegalArgumentException("A chunk of the PNG is cut off");
            }
            final byte[] body = new byte[length];
            buffer.get(body);
            buffer.getInt();
            final String name = new String(type, StandardCharsets.ISO_8859_1);
            if (name.equals("IHDR")) {
                final ByteBuffer header = ByteBuffer.wrap(body);
                width = header.getInt();
                height = header.getInt();
                if (header.get() != 1 || header.get() != 0 || header.get(12) != 0) {
                    throw new IllegalArgumentException("The PNG is no non-interlaced 1-bit grayscale image");
                }
            } else if (name.equals("IDAT")) {
                data.writeBytes(body);
            }
        }
        if (width < 1 || height < 1 || (long) width * height > 1L << 28) {
            throw new IllegalArgumentException("The PNG has no valid size");
        }
        final int rowBytes = (width + 7) >>> 3;
        final byte[] raw = inflate(data.toByteArray(), (rowBytes + 1) * height);
        final Bitfields field = new Bitfields(width, height);
        byte[] previous = new byte[rowBytes];
        for (int row = 0; row < height; row++) {
            final int filter = raw[row * (rowBytes + 1)] & 0xff;
            final byte[] line = java.util.Arrays.copyOfRange(raw, row * (rowBytes + 1) + 1, (row + 1) * (rowBytes + 1));
            for (int index = 0; index < rowBytes; index++) {
                final int left = index > 0 ? line[index - 1] & 0xff : 0;
                final int up = previous[index] & 0xff;
                final int corner = index > 0 ? previous[index - 1] & 0xff : 0;
                final int value = line[index] & 0xff;
                line[index] = (byte) switch (filter) {
                    case 0 -> value;
                    case 1 -> value + left;
                    case 2 -> value + up;
                    case 3 -> value + ((left + up) >>> 1);
                    case 4 -> value + paeth(left, up, corner);
                    default -> throw new IllegalArgumentException("The PNG uses the unknown filter " + filter);
                };
            }
            for (int column = 0; column < width; column++) {
                if ((line[column >>> 3] & (0x80 >>> (column & 7))) == 0) {
                    field.set(column, row);
                }
            }
            previous = line;
        }
        return field;
    }

    /**
     * Compares two bitfields pixel by pixel.
     *
     * @param other the other bitfield
     * @return the pixels that differ, or -1 if the sizes differ
     * @throws NullPointerException if {@code other} is {@code null}
     */
    long differences(@NotNull final Bitfields other) {
        Objects.requireNonNull(other, "other");
        if (other.width != this.width || other.height != this.height) {
            return -1;
        }
        long count = 0;
        for (int index = 0; index < this.bits.length; index++) {
            count += Long.bitCount(this.bits[index] ^ other.bits[index]);
        }
        return count;
    }

    /**
     * Adds every solid pixel of another bitfield of the same size.
     *
     * @param other the other bitfield
     * @throws IllegalArgumentException if the sizes differ
     */
    void addAll(@NotNull final Bitfields other) {
        if (other.width != this.width || other.height != this.height) {
            throw new IllegalArgumentException("The bitfields differ in size");
        }
        for (int index = 0; index < this.bits.length; index++) {
            this.bits[index] |= other.bits[index];
        }
    }

    /**
     * Names the bitfield.
     *
     * @return for example {@code Bitfields[1024 x 1024, 5120 solid]}
     */
    @NotNull
    @Override
    public String toString() {
        return "Bitfields[" + this.width + " x " + this.height + ", " + this.count() + " solid]";
    }

    /**
     * Compresses with zlib at level 9, as the pipeline always has.
     *
     * @param raw the bytes
     * @return the zlib stream
     */
    @NotNull
    private static byte[] deflate(@NotNull final byte[] raw) {
        final Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        try {
            deflater.setInput(raw);
            deflater.finish();
            final ByteArrayOutputStream out = new ByteArrayOutputStream(raw.length / 8 + 64);
            final byte[] buffer = new byte[16 * 1024];
            while (!deflater.finished()) {
                out.write(buffer, 0, deflater.deflate(buffer));
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }

    /**
     * Decompresses a zlib stream of a known size.
     *
     * @param compressed the stream
     * @param size       the size of the decompressed bytes
     * @return the bytes
     * @throws IllegalArgumentException if the stream is damaged or holds another size
     */
    @NotNull
    private static byte[] inflate(@NotNull final byte[] compressed, final int size) {
        final Inflater inflater = new Inflater();
        try {
            inflater.setInput(compressed);
            final byte[] out = new byte[size];
            int done = 0;
            while (done < size && !inflater.finished()) {
                final int read = inflater.inflate(out, done, size - done);
                if (read == 0 && (inflater.needsInput() || inflater.needsDictionary())) {
                    break;
                }
                done += read;
            }
            if (done != size) {
                throw new IllegalArgumentException("The PNG's pixels are cut off");
            }
            return out;
        } catch (final java.util.zip.DataFormatException exception) {
            throw new IllegalArgumentException("The PNG's pixels are damaged", exception);
        } finally {
            inflater.end();
        }
    }

    /**
     * Writes one PNG chunk with its length and checksum.
     *
     * @param out  the image so far
     * @param type the chunk's type
     * @param body the chunk's body
     */
    private static void chunk(@NotNull final ByteArrayOutputStream out,
                              @NotNull final String type,
                              @NotNull final byte[] body) {
        final byte[] name = type.getBytes(StandardCharsets.ISO_8859_1);
        out.writeBytes(ByteBuffer.allocate(4).putInt(body.length).array());
        out.writeBytes(name);
        out.writeBytes(body);
        final CRC32 crc = new CRC32();
        crc.update(name);
        crc.update(body);
        out.writeBytes(ByteBuffer.allocate(4).putInt((int) crc.getValue()).array());
    }

    /**
     * Predicts a byte as PNG's Paeth filter does.
     *
     * @param left   the byte to the left
     * @param up     the byte above
     * @param corner the byte above to the left
     * @return the prediction
     */
    @Contract(pure = true)
    private static int paeth(final int left, final int up, final int corner) {
        final int estimate = left + up - corner;
        final int toLeft = Math.abs(estimate - left);
        final int toUp = Math.abs(estimate - up);
        final int toCorner = Math.abs(estimate - corner);
        return toLeft <= toUp && toLeft <= toCorner ? left : toUp <= toCorner ? up : corner;
    }

    /**
     * Reads an integer attribute of a chunk.
     *
     * @param chunk the chunk
     * @param name  the attribute's name
     * @return the value
     * @throws IllegalArgumentException if it is missing or not an integer
     */
    private static int integer(@NotNull final XmlTree.Element chunk, @NotNull final String name) {
        final String text = chunk.attribute(name);
        try {
            return Integer.parseInt(Objects.requireNonNull(text, name).strip());
        } catch (final NumberFormatException | NullPointerException exception) {
            throw new IllegalArgumentException("The chunk's " + name + " is no integer", exception);
        }
    }

    /**
     * Reads a number attribute of an object as a double; a missing one is 0.
     *
     * @param object the object
     * @param name   the attribute's name
     * @return the value
     * @throws IllegalArgumentException if it is not a number
     */
    private static double number(@NotNull final XmlTree.Element object, @NotNull final String name) {
        final String text = object.attribute(name);
        if (text == null) {
            return 0;
        }
        try {
            return Double.parseDouble(text.strip());
        } catch (final NumberFormatException exception) {
            throw new IllegalArgumentException("\"" + text + "\" is no number", exception);
        }
    }
}
