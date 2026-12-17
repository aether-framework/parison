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

package de.splatgames.parison.server.content.blob.service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.channels.SeekableByteChannel;
import java.time.Instant;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;

/**
 * Where the bytes of stored content live, addressed by their {@link BlobHash}.
 *
 * <p>A store only keeps bytes; which content exists, what it is and who uses it is kept in the database by
 * {@link BlobService}. The file system ({@link FileSystemBlobStore}) is the store of every installation today; the
 * contract has no file paths in it, so an object store such as S3 can implement it as well.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li><b>Streaming.</b> Every read and write is a stream; no method takes or returns the whole content.</li>
 *   <li><b>Staging, then commit.</b> {@link #stage} streams content to a private place while it hashes and counts it,
 *       and stops at a limit. Only {@link #commit} makes the bytes readable under their hash, and it does so
 *       atomically: a reader sees all of the content or none of it, never a part, even across a crash. Committing
 *       content the store already holds replaces it with identical bytes and is harmless.</li>
 *   <li><b>Removal.</b> {@link #delete} and {@link #deleteUnreferenced} are only called by the collector, under the
 *       rules of {@link BlobCollector}.</li>
 * </ul>
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FileSystemBlobStore
 * @see BlobService
 */
public interface BlobStore {

    /**
     * Streams content to a private place while hashing and counting it.
     *
     * <p>The stream is read to its end, or until one byte more than {@code maxBytes} has been read; it is not closed.
     * The result is not readable through {@link #open} until it is {@linkplain #commit committed}; closing it
     * without a commit discards it.
     *
     * @param input    the content
     * @param maxBytes the most bytes the content may have
     * @return the staged content
     * @throws BlobTooLargeException if the content has more than {@code maxBytes} bytes; nothing is kept then
     * @throws IOException           if the content cannot be read or stored
     */
    @NotNull
    Staged stage(@NotNull final InputStream input, final long maxBytes) throws IOException;

    /**
     * Makes staged content readable under its hash, atomically and durably.
     *
     * @param staged the staged content, of this store and not closed
     * @throws IOException           if the content cannot be stored
     * @throws IllegalStateException if {@code staged} was closed or committed already
     */
    void commit(@NotNull final Staged staged) throws IOException;

    /**
     * Opens stored content.
     *
     * @param hash the content's hash
     * @return the stream; the caller closes it
     * @throws java.nio.file.NoSuchFileException if the store holds no content with that hash
     * @throws IOException                       if the content cannot be read
     */
    @NotNull
    InputStream open(@NotNull final BlobHash hash) throws IOException;

    /**
     * Opens stored content for reading at any position, for decoders that seek, such as image readers.
     *
     * <p>A store that keeps content where it cannot seek, such as an object store, copies it to a temporary file
     * first.
     *
     * @param hash the content's hash
     * @return the channel, open for reading only; the caller closes it
     * @throws java.nio.file.NoSuchFileException if the store holds no content with that hash
     * @throws IOException                       if the content cannot be read
     */
    @NotNull
    SeekableByteChannel openChannel(@NotNull final BlobHash hash) throws IOException;

    /**
     * Tells whether the store holds content.
     *
     * @param hash the content's hash
     * @return {@code true} if {@link #open} would find it
     * @throws IOException if the store cannot be asked
     */
    boolean contains(@NotNull final BlobHash hash) throws IOException;

    /**
     * Removes stored content; content that is not there is no error.
     *
     * @param hash the content's hash
     * @throws IOException if the content cannot be removed
     */
    void delete(@NotNull final BlobHash hash) throws IOException;

    /**
     * Calls an action for every content the store holds, in no particular order.
     *
     * @param action receives each content's hash, size and the time it was last written
     * @throws IOException if the store cannot be listed
     */
    void forEach(@NotNull final Consumer<Stored> action) throws IOException;

    /**
     * Removes content that the database has no row for, unless it was written since a time or a row appeared for it
     * meanwhile.
     *
     * <p>The check and the removal cannot be one atomic step, since the row lives in the database and the bytes in
     * the store. An implementation first takes the content out of reach of readers and writers, then asks
     * {@code unreferenced} once more, and puts the content back if a row appeared; a {@link #commit} of the same
     * content in the meantime wins.
     *
     * @param hash          the content's hash
     * @param writtenBefore the content is kept if it was written at or after this time
     * @param unreferenced  tells whether the database still has no row for the content
     * @return {@code true} if the content was removed
     * @throws IOException if the content cannot be removed or put back
     */
    boolean deleteUnreferenced(@NotNull final BlobHash hash,
                               @NotNull final Instant writtenBefore,
                               @NotNull final BooleanSupplier unreferenced) throws IOException;

    /**
     * Content streamed to a store's private place, not readable until it is committed.
     *
     * <p>Closing discards content that was not committed and is idempotent. Instances are confined to one thread.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    interface Staged extends AutoCloseable {

        /**
         * Returns the content's hash.
         *
         * @return the SHA-256 of the bytes
         */
        @NotNull
        BlobHash hash();

        /**
         * Returns the content's size.
         *
         * @return the size in bytes
         */
        long size();

        /**
         * Opens the staged content, for checks that read it before it is committed.
         *
         * @return the stream; the caller closes it
         * @throws IOException           if the content cannot be read
         * @throws IllegalStateException if the content was closed or committed
         */
        @NotNull
        InputStream open() throws IOException;

        /**
         * Discards the content unless it was committed; a second call does nothing.
         */
        @Override
        void close();
    }

    /**
     * Content a store holds, as {@link #forEach} lists it.
     *
     * @param hash     the content's hash
     * @param size     the size in bytes
     * @param modified when the content was last written
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Stored(@NotNull BlobHash hash, long size, @NotNull Instant modified) {
    }
}
