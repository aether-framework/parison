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

package de.splatgames.parison.server.common.files;

import java.io.BufferedOutputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * A temporary file below the data directory, removed when it is closed.
 *
 * <p>{@link TemporaryFiles} creates instances. The file is written through {@link #output()} and read through
 * {@link #open()}, {@link #head(int)} or {@link #bytes(int)}. {@link #close()} removes the file and is idempotent;
 * every other method throws {@link IllegalStateException} after it. A stream opened by {@link #openRemovingOnClose()}
 * takes the file over: closing that stream removes it, so a response body can stream the file and clean up after
 * itself.
 *
 * <p>Instances are thread-safe in the sense that {@link #close()} runs once however many threads call it; reading and
 * writing the same file from several threads at once is up to the caller.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemporaryFiles
 */
public final class TemporaryFile implements AutoCloseable {

    /**
     * Logs a file that cannot be removed.
     */
    private static final Logger LOG = LoggerFactory.getLogger(TemporaryFile.class);

    /**
     * The file.
     */
    @NotNull
    private final Path path;

    /**
     * Whether the file was removed or handed to a stream that removes it.
     */
    @NotNull
    private final AtomicBoolean closed = new AtomicBoolean();

    /**
     * Wraps a file that exists.
     *
     * @param path the file
     */
    TemporaryFile(@NotNull final Path path) {
        this.path = path;
    }

    /**
     * Returns the file's path, for code that hands the file to another API.
     *
     * @return the absolute path
     * @throws IllegalStateException if the file was closed
     */
    @NotNull
    public Path path() {
        this.requireOpen();
        return this.path;
    }

    /**
     * Returns the file's size.
     *
     * @return the size in bytes
     * @throws IllegalStateException if the file was closed
     * @throws UncheckedIOException  if the size cannot be read
     */
    public long size() {
        this.requireOpen();
        try {
            return Files.size(this.path);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Opens the file for writing from its start, replacing what it held.
     *
     * @return a buffered stream; the caller closes it
     * @throws IllegalStateException if the file was closed
     * @throws UncheckedIOException  if the file cannot be opened
     */
    @NotNull
    public OutputStream output() {
        this.requireOpen();
        try {
            return new BufferedOutputStream(Files.newOutputStream(this.path));
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Opens the file for reading from its start.
     *
     * @return the stream; the caller closes it
     * @throws IllegalStateException if the file was closed
     * @throws UncheckedIOException  if the file cannot be opened
     */
    @NotNull
    public InputStream open() {
        this.requireOpen();
        try {
            return Files.newInputStream(this.path);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Opens the file for reading and hands it to the stream: closing the stream removes the file, and this instance
     * counts as closed at once.
     *
     * @return the stream; the caller must close it
     * @throws IllegalStateException if the file was closed
     * @throws UncheckedIOException  if the file cannot be opened
     */
    @NotNull
    public InputStream openRemovingOnClose() {
        final InputStream input = this.open();
        if (!this.closed.compareAndSet(false, true)) {
            closeQuietly(input);
            throw new IllegalStateException("The temporary file " + this.path + " was closed");
        }
        return new RemovingStream(input, this.path);
    }

    /**
     * Reads the first bytes of the file.
     *
     * @param most the most bytes to read; not negative
     * @return the bytes, fewer than {@code most} only if the file is shorter
     * @throws IllegalArgumentException if {@code most} is negative
     * @throws IllegalStateException    if the file was closed
     * @throws UncheckedIOException     if the file cannot be read
     */
    @NotNull
    public byte[] head(final int most) {
        if (most < 0) {
            throw new IllegalArgumentException("The number of bytes must not be negative; it is " + most);
        }
        try (InputStream input = this.open()) {
            return input.readNBytes(most);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Reads the whole file, which the caller knows to be within a bound.
     *
     * @param most the most bytes the caller accepts
     * @return the bytes
     * @throws IllegalStateException if the file was closed or is larger than {@code most}
     * @throws UncheckedIOException  if the file cannot be read
     */
    @NotNull
    public byte[] bytes(final int most) {
        final long size = this.size();
        if (size > most) {
            throw new IllegalStateException("The temporary file " + this.path + " has " + size + " bytes, more than "
                    + most);
        }
        return this.head(most);
    }

    /**
     * Removes the file; a second call does nothing.
     */
    @Override
    public void close() {
        if (this.closed.compareAndSet(false, true)) {
            remove(this.path);
        }
    }

    /**
     * Describes the file.
     *
     * @return the path and whether the file was closed
     */
    @NotNull
    @Override
    public String toString() {
        return "TemporaryFile[" + this.path + (this.closed.get() ? ", closed]" : "]");
    }

    /**
     * Fails once the file was closed.
     *
     * @throws IllegalStateException if the file was closed
     */
    private void requireOpen() {
        if (this.closed.get()) {
            throw new IllegalStateException("The temporary file " + this.path + " was closed");
        }
    }

    /**
     * Removes a file, logging instead of failing; the sweep at the next start removes what remains.
     *
     * @param path the file
     */
    static void remove(@NotNull final Path path) {
        try {
            Files.deleteIfExists(path);
        } catch (final IOException exception) {
            LOG.warn("The temporary file {} cannot be removed; the next start removes it", path, exception);
        }
    }

    /**
     * Closes a stream, ignoring a failure.
     *
     * @param input the stream
     */
    private static void closeQuietly(@NotNull final InputStream input) {
        try {
            input.close();
        } catch (final IOException exception) {
            LOG.debug("Closing a temporary file failed", exception);
        }
    }

    /**
     * A stream over a temporary file that removes the file when it is closed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class RemovingStream extends FilterInputStream {

        /**
         * The file to remove.
         */
        @NotNull
        private final Path path;

        /**
         * Whether the stream was closed.
         */
        @NotNull
        private final AtomicBoolean closed = new AtomicBoolean();

        /**
         * Wraps a stream.
         *
         * @param input the stream over the file
         * @param path  the file
         */
        RemovingStream(@NotNull final InputStream input, @NotNull final Path path) {
            super(Objects.requireNonNull(input, "input"));
            this.path = path;
        }

        /**
         * Closes the stream and removes the file; a second call does nothing.
         *
         * @throws IOException if the stream cannot be closed; the file is removed anyway
         */
        @Override
        public void close() throws IOException {
            if (this.closed.compareAndSet(false, true)) {
                try {
                    super.close();
                } finally {
                    remove(this.path);
                }
            }
        }
    }
}
