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

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.util.Objects;
import javax.imageio.stream.ImageInputStreamImpl;
import org.jetbrains.annotations.NotNull;

/**
 * An image input stream that reads stored content straight from a seekable channel.
 *
 * <p>The stream that {@code ImageIO.createImageInputStream} wraps around a plain {@code InputStream} keeps everything
 * read so far, in memory or in a cache file, so that the reader can seek back; for a large image that is the whole
 * file. Reading from the channel needs no such copy: a seek only moves the position. A small buffer keeps the many
 * one-byte reads of the decoders cheap.
 *
 * <p>A failure to read the channel is thrown as a {@link ReadFailure}, so it can be told from a broken image.
 * Instances are confined to the thread that decodes; closing closes the channel.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ChannelImageInputStream extends ImageInputStreamImpl {

    /**
     * The size of the read buffer.
     */
    private static final int BUFFER = 16 * 1024;

    /**
     * The channel the content is read from.
     */
    @NotNull
    private final SeekableByteChannel channel;

    /**
     * The read buffer.
     */
    @NotNull
    private final ByteBuffer buffer = ByteBuffer.allocate(BUFFER).flip();

    /**
     * The channel position of the buffer's first byte.
     */
    private long bufferStart;

    /**
     * Creates the stream.
     *
     * @param channel the channel, positioned anywhere; owned by the stream from now on
     */
    ChannelImageInputStream(@NotNull final SeekableByteChannel channel) {
        this.channel = Objects.requireNonNull(channel, "channel");
    }

    /**
     * Reads one byte.
     *
     * @return the byte, or -1 at the end
     * @throws IOException if the channel cannot be read
     */
    @Override
    public int read() throws IOException {
        this.checkClosed();
        this.bitOffset = 0;
        if (!this.fill()) {
            return -1;
        }
        final int value = this.buffer.get() & 0xFF;
        this.streamPos++;
        return value;
    }

    /**
     * Reads bytes into an array.
     *
     * @param bytes  the array
     * @param offset where in it to start
     * @param length how many bytes at most
     * @return how many bytes were read, or -1 at the end
     * @throws IOException if the channel cannot be read
     */
    @Override
    public int read(@NotNull final byte[] bytes, final int offset, final int length) throws IOException {
        this.checkClosed();
        Objects.checkFromIndexSize(offset, length, bytes.length);
        this.bitOffset = 0;
        if (length == 0) {
            return 0;
        }
        if (!this.fill()) {
            return -1;
        }
        final int count = Math.min(length, this.buffer.remaining());
        this.buffer.get(bytes, offset, count);
        this.streamPos += count;
        return count;
    }

    /**
     * Returns the content's length.
     *
     * @return the length in bytes
     */
    @Override
    public long length() {
        try {
            return this.channel.size();
        } catch (final IOException exception) {
            return -1L;
        }
    }

    /**
     * Closes the stream and its channel.
     *
     * @throws IOException if the channel cannot be closed
     */
    @Override
    public void close() throws IOException {
        super.close();
        this.channel.close();
    }

    /**
     * Makes the buffer hold the byte at the stream position, reading from the channel if it does not.
     *
     * @return {@code false} at the end of the content
     * @throws IOException if the channel cannot be read
     */
    private boolean fill() throws IOException {
        final long end = this.bufferStart + this.buffer.limit();
        if (this.streamPos >= this.bufferStart && this.streamPos < end) {
            this.buffer.position((int) (this.streamPos - this.bufferStart));
            return true;
        }
        this.buffer.clear();
        int read;
        try {
            this.channel.position(this.streamPos);
            read = this.channel.read(this.buffer);
            while (read == 0) {
                read = this.channel.read(this.buffer);
            }
        } catch (final IOException exception) {
            throw new ReadFailure(exception);
        }
        this.buffer.flip();
        this.bufferStart = this.streamPos;
        return read > 0;
    }

    /**
     * The stored bytes could not be read: a failure of the store, not of the image, which may pass.
     *
     * <p>Decoders wrap what the stream throws in their own exceptions; this type lets the caller tell a failure to
     * read from a verdict on the content.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class ReadFailure extends IOException {

        /**
         * The version of the serialized form.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Wraps a failure of the channel.
         *
         * @param cause the failure
         */
        ReadFailure(@NotNull final IOException cause) {
            super("The stored bytes cannot be read: " + cause.getMessage(), cause);
        }
    }
}
