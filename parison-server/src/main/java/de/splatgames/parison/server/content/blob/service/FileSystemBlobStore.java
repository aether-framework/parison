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

import de.splatgames.parison.server.common.files.AtomicReplace;
import de.splatgames.parison.server.common.files.DataDirectory;
import de.splatgames.parison.server.common.files.TemporaryFile;
import de.splatgames.parison.server.common.files.TemporaryFiles;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Keeps stored content as files below the data directory.
 *
 * <h2>Layout</h2>
 * Content lives in {@value #DIRECTORY}{@code /sha256/<ab>/<cd>/<hash>} below the {@link DataDirectory}, where
 * {@code <ab>} and {@code <cd>} are the first two pairs of hexadecimal digits of the hash; two levels of 256
 * directories keep every directory small for millions of files. The algorithm is part of the path, so content keyed
 * otherwise can sit beside it in a directory of its own.
 *
 * <h2>Writing</h2>
 * {@link #stage} streams content into a {@link TemporaryFile} while it hashes and counts it, and forces it to the
 * disk. {@link #commit} moves the file to its place with one atomic rename and forces the directory, and the parent
 * of every directory it had to create, so a crash leaves either the whole content in place or none of it; content the
 * store already holds is replaced by the same bytes, which also renews its time; Windows may keep the old file and
 * renew its time instead, see {@link AtomicReplace}. Temporary files live below the same
 * data directory, so the rename does not cross file systems; where it would, the file is first copied into
 * {@value #STAGING_DIRECTORY}{@code /} beside the content and renamed from there. A start removes what a crash left
 * there.
 *
 * <h2>Removing</h2>
 * {@link #deleteUnreferenced} renames the file into {@value #QUARANTINE_DIRECTORY}{@code /} beside the content before
 * it asks the database again, and renames it back if it was written meanwhile, if a row appeared, or if asking failed.
 * Only an answer that the content is still unreferenced removes it. A start renames back whatever a crash left in
 * quarantine, so a crash never loses content; at worst content without a row stays until the next run.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BlobStore
 */
@Component
public class FileSystemBlobStore implements BlobStore {

    /**
     * The directory below the data directory that holds the content.
     */
    public static final String DIRECTORY = "blobs";

    /**
     * The directory below {@link #DIRECTORY} for content keyed by SHA-256.
     */
    static final String ALGORITHM_DIRECTORY = "sha256";

    /**
     * The directory below {@link #DIRECTORY} that holds content while the collector asks the database once more.
     */
    static final String QUARANTINE_DIRECTORY = "quarantine";

    /**
     * The directory below {@link #DIRECTORY} for copies on their way into place where a rename cannot be atomic.
     */
    static final String STAGING_DIRECTORY = "staging";

    /**
     * The size of the copy buffer.
     */
    private static final int BUFFER = 64 * 1024;

    /**
     * Logs what cannot be forced to the disk.
     */
    private static final Logger LOG = LoggerFactory.getLogger(FileSystemBlobStore.class);

    /**
     * The directory of content keyed by SHA-256.
     */
    @NotNull
    private final Path root;

    /**
     * The directory of content in quarantine.
     */
    @NotNull
    private final Path quarantine;

    /**
     * The directory of copies on their way into place.
     */
    @NotNull
    private final Path staging;

    /**
     * Creates the staging files.
     */
    @NotNull
    private final TemporaryFiles temporary;

    /**
     * Creates the store and its directories, renames back what a crash left in quarantine and removes what it left
     * in staging.
     *
     * @param data      the data directory
     * @param temporary creates the staging files
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if a directory cannot be created or cleaned up
     */
    public FileSystemBlobStore(@NotNull final DataDirectory data, @NotNull final TemporaryFiles temporary) {
        Objects.requireNonNull(data, "data");
        this.temporary = Objects.requireNonNull(temporary, "temporary");
        final Path blobs = data.directory(DIRECTORY);
        this.root = blobs.resolve(ALGORITHM_DIRECTORY);
        this.quarantine = blobs.resolve(QUARANTINE_DIRECTORY);
        this.staging = blobs.resolve(STAGING_DIRECTORY);
        try {
            Files.createDirectories(this.root);
            Files.createDirectories(this.quarantine);
            Files.createDirectories(this.staging);
            recover(this.root, this.quarantine, this.staging);
        } catch (final IOException exception) {
            throw new UncheckedIOException("The blob directories below " + blobs + " cannot be prepared", exception);
        }
    }

    /**
     * Renames back the content a crash left in quarantine, unless the same content was stored again meanwhile, and
     * removes the copies a crash left in staging.
     *
     * @param root       the directory of content keyed by SHA-256
     * @param quarantine the directory of content in quarantine
     * @param staging    the directory of copies on their way into place
     * @throws IOException if a directory cannot be listed or a file cannot be moved
     */
    private static void recover(@NotNull final Path root, @NotNull final Path quarantine, @NotNull final Path staging)
            throws IOException {
        try (DirectoryStream<Path> files = Files.newDirectoryStream(quarantine)) {
            for (final Path file : files) {
                final BlobHash hash = BlobHash.tryParse(file.getFileName().toString());
                if (hash == null || !Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                final Path target = pathOf(root, hash);
                if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                    Files.delete(file);
                } else {
                    Files.createDirectories(target.getParent());
                    Files.move(file, target, StandardCopyOption.ATOMIC_MOVE);
                    LOG.info("Put content {} back from quarantine after an interrupted collection", hash);
                }
            }
        }
        try (DirectoryStream<Path> files = Files.newDirectoryStream(staging)) {
            for (final Path file : files) {
                if (Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)) {
                    Files.delete(file);
                }
            }
        }
    }

    /**
     * Creates the directories of a content file's path, and forces the parent of each one it creates to the disk,
     * so the new directory survives a power loss.
     *
     * @param target the content file's path
     * @throws IOException if a directory cannot be created
     */
    private void createParents(@NotNull final Path target) throws IOException {
        final Path second = target.getParent();
        final Path first = second.getParent();
        for (final Path directory : new Path[] {first, second}) {
            if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
                Files.createDirectories(directory);
                this.force(directory.getParent(), true);
            }
        }
    }

    /**
     * Returns where content with a hash lives.
     *
     * @param hash the hash
     * @return the file's path, which may not exist
     */
    @NotNull
    Path pathOf(@NotNull final BlobHash hash) {
        return pathOf(this.root, hash);
    }

    /**
     * Returns where content with a hash lives below a root.
     *
     * @param root the directory of content keyed by SHA-256
     * @param hash the hash
     * @return the file's path, which may not exist
     */
    @NotNull
    private static Path pathOf(@NotNull final Path root, @NotNull final BlobHash hash) {
        final String hex = hash.hex();
        return root.resolve(hex.substring(0, 2)).resolve(hex.substring(2, 4)).resolve(hex);
    }

    /**
     * Streams content into a temporary file while hashing and counting it, and forces the file to the disk.
     *
     * @param input    the content
     * @param maxBytes the most bytes the content may have
     * @return the staged content
     * @throws BlobTooLargeException if the content has more than {@code maxBytes} bytes; the file is removed then
     * @throws IOException           if the content cannot be read or written
     */
    @NotNull
    @Override
    public Staged stage(@NotNull final InputStream input, final long maxBytes) throws IOException {
        Objects.requireNonNull(input, "input");
        final TemporaryFile file = this.temporary.create();
        boolean done = false;
        try {
            final MessageDigest digest = sha256();
            long size = 0;
            try (FileChannel channel = FileChannel.open(file.path(), StandardOpenOption.WRITE,
                    StandardOpenOption.TRUNCATE_EXISTING)) {
                final byte[] buffer = new byte[BUFFER];
                int read = input.read(buffer);
                while (read >= 0) {
                    size += read;
                    if (size > maxBytes) {
                        throw new BlobTooLargeException(maxBytes);
                    }
                    digest.update(buffer, 0, read);
                    final ByteBuffer chunk = ByteBuffer.wrap(buffer, 0, read);
                    while (chunk.hasRemaining()) {
                        channel.write(chunk);
                    }
                    read = input.read(buffer);
                }
                channel.force(true);
            }
            final FileStaged staged = new FileStaged(file, BlobHash.of(digest.digest()), size);
            done = true;
            return staged;
        } finally {
            if (!done) {
                file.close();
            }
        }
    }

    /**
     * Moves staged content to its place with an atomic rename and forces its directory.
     *
     * @param staged the staged content, of this store and not closed
     * @throws IOException              if the content cannot be moved
     * @throws IllegalStateException    if {@code staged} was closed or committed already
     * @throws IllegalArgumentException if {@code staged} was not staged by this store
     */
    @Override
    public void commit(@NotNull final Staged staged) throws IOException {
        if (!(staged instanceof final FileStaged file)) {
            throw new IllegalArgumentException("The content was staged by another store");
        }
        final Path source = file.take();
        final Path target = this.pathOf(file.hash());
        try {
            this.createParents(target);
            try {
                AtomicReplace.move(source, target);
            } catch (final AtomicMoveNotSupportedException exception) {
                final Path sibling = Files.createTempFile(this.staging, "staging-", ".tmp");
                try {
                    Files.copy(source, sibling, StandardCopyOption.REPLACE_EXISTING);
                    this.force(sibling, false);
                    AtomicReplace.move(sibling, target);
                } finally {
                    Files.deleteIfExists(sibling);
                }
            }
        } finally {
            Files.deleteIfExists(source);
        }
        Files.setLastModifiedTime(target, FileTime.from(Instant.now()));
        this.force(target.getParent(), true);
    }

    /**
     * Opens stored content.
     *
     * @param hash the content's hash
     * @return the stream
     * @throws NoSuchFileException if there is no such content
     * @throws IOException         if the content cannot be read
     */
    @NotNull
    @Override
    public InputStream open(@NotNull final BlobHash hash) throws IOException {
        return Files.newInputStream(this.pathOf(hash));
    }

    /**
     * Opens stored content for reading at any position.
     *
     * @param hash the content's hash
     * @return the file's channel
     * @throws NoSuchFileException if there is no such content
     * @throws IOException         if the content cannot be read
     */
    @NotNull
    @Override
    public SeekableByteChannel openChannel(@NotNull final BlobHash hash) throws IOException {
        return FileChannel.open(this.pathOf(hash), StandardOpenOption.READ);
    }

    /**
     * Tells whether the store holds content.
     *
     * @param hash the content's hash
     * @return {@code true} if its file exists
     */
    @Override
    public boolean contains(@NotNull final BlobHash hash) {
        return Files.isRegularFile(this.pathOf(hash), LinkOption.NOFOLLOW_LINKS);
    }

    /**
     * Removes stored content.
     *
     * @param hash the content's hash
     * @throws IOException if the file cannot be removed
     */
    @Override
    public void delete(@NotNull final BlobHash hash) throws IOException {
        final Path file = this.pathOf(hash);
        if (Files.deleteIfExists(file)) {
            this.force(file.getParent(), true);
        }
    }

    /**
     * Calls an action for every content file, skipping anything that is not one: other names, links and
     * directories in the wrong place.
     *
     * @param action receives each content
     * @throws IOException if a directory cannot be listed
     */
    @Override
    public void forEach(@NotNull final Consumer<Stored> action) throws IOException {
        try (DirectoryStream<Path> first = Files.newDirectoryStream(this.root)) {
            for (final Path level1 : first) {
                if (!pair(level1) || !Files.isDirectory(level1, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                try (DirectoryStream<Path> second = Files.newDirectoryStream(level1)) {
                    for (final Path level2 : second) {
                        if (pair(level2) && Files.isDirectory(level2, LinkOption.NOFOLLOW_LINKS)) {
                            this.list(level1, level2, action);
                        }
                    }
                }
            }
        }
    }

    /**
     * Lists the content files in one directory of the second level.
     *
     * @param level1 the first-level directory
     * @param level2 the second-level directory
     * @param action receives each content
     * @throws IOException if the directory cannot be listed
     */
    private void list(@NotNull final Path level1, @NotNull final Path level2, @NotNull final Consumer<Stored> action)
            throws IOException {
        final String prefix = level1.getFileName().toString() + level2.getFileName();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(level2)) {
            for (final Path file : files) {
                final BlobHash hash = BlobHash.tryParse(file.getFileName().toString());
                if (hash == null || !hash.hex().startsWith(prefix)) {
                    continue;
                }
                final BasicFileAttributes attributes;
                try {
                    attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                } catch (final NoSuchFileException gone) {
                    continue;
                }
                if (attributes.isRegularFile()) {
                    action.accept(new Stored(hash, attributes.size(), attributes.lastModifiedTime().toInstant()));
                }
            }
        }
    }

    /**
     * Removes content without a row, by renaming it into quarantine before asking the database again.
     *
     * <p>The content goes back to its place if the quarantined file turns out to be written at or after
     * {@code writtenBefore} (a store of the same content got in between), if {@code unreferenced} answers
     * {@code false}, or if it throws; in the last case the exception is passed on after the content is back.
     *
     * @param hash          the content's hash
     * @param writtenBefore the content is kept if it was written at or after this time
     * @param unreferenced  tells whether the database still has no row for the content
     * @return {@code true} if the content was removed
     * @throws IOException if the file cannot be moved; content that cannot be put back stays in quarantine and is
     *                     put back at the next start
     */
    @Override
    public boolean deleteUnreferenced(@NotNull final BlobHash hash,
                                      @NotNull final Instant writtenBefore,
                                      @NotNull final BooleanSupplier unreferenced) throws IOException {
        final Path file = this.pathOf(hash);
        final BasicFileAttributes attributes;
        try {
            attributes = Files.readAttributes(file, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
        } catch (final NoSuchFileException gone) {
            return false;
        }
        if (!attributes.isRegularFile() || !attributes.lastModifiedTime().toInstant().isBefore(writtenBefore)) {
            return false;
        }
        final Path held = this.quarantine.resolve(hash.hex());
        try {
            Files.move(file, held, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (final NoSuchFileException gone) {
            return false;
        }
        final boolean remove;
        try {
            remove = Files.getLastModifiedTime(held, LinkOption.NOFOLLOW_LINKS).toInstant().isBefore(writtenBefore)
                    && unreferenced.getAsBoolean();
        } catch (final IOException | RuntimeException | Error failure) {
            this.putBack(held, file);
            throw failure;
        }
        if (!remove) {
            this.putBack(held, file);
            return false;
        }
        Files.delete(held);
        this.force(file.getParent(), true);
        return true;
    }

    /**
     * Renames quarantined content back to its place; content stored there meanwhile is the same and wins.
     *
     * @param held the quarantined file
     * @param file the content's place
     * @throws IOException if the file cannot be moved back; it stays in quarantine for the next start
     */
    private void putBack(@NotNull final Path held, @NotNull final Path file) throws IOException {
        if (Files.exists(file, LinkOption.NOFOLLOW_LINKS)) {
            Files.delete(held);
        } else {
            Files.move(held, file, StandardCopyOption.ATOMIC_MOVE);
        }
    }

    /**
     * Describes the store.
     *
     * @return the directory
     */
    @NotNull
    @Override
    public String toString() {
        return "FileSystemBlobStore[" + this.root + "]";
    }

    /**
     * Tells whether a directory has the name of a level of the layout: two lower-case hexadecimal digits.
     *
     * @param directory the directory
     * @return {@code true} for a name such as {@code 3f}
     */
    private static boolean pair(@NotNull final Path directory) {
        final String name = directory.getFileName().toString();
        return name.length() == 2 && BlobHash.tryParse(name.repeat(32)) != null;
    }

    /**
     * Forces a file or directory to the disk, where the platform allows it.
     *
     * <p>Package-private and overridable so a test can watch which paths are forced.
     *
     * @param path      the file or directory
     * @param directory {@code true} for a directory, which some platforms cannot open for this; those are skipped
     * @throws IOException if a file cannot be forced
     */
    void force(@NotNull final Path path, final boolean directory) throws IOException {
        try (FileChannel channel = FileChannel.open(path, directory ? StandardOpenOption.READ
                : StandardOpenOption.WRITE)) {
            channel.force(true);
        } catch (final IOException exception) {
            if (!directory) {
                throw exception;
            }
            LOG.debug("The directory {} cannot be forced to the disk on this platform", path, exception);
        }
    }

    /**
     * Returns a new SHA-256 digest.
     *
     * @return the digest
     * @throws IllegalStateException if the platform has no SHA-256, which every Java platform must have
     */
    @NotNull
    private static MessageDigest sha256() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("The platform has no SHA-256", exception);
        }
    }

    /**
     * Content staged in a temporary file.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class FileStaged implements Staged {

        /**
         * The temporary file, or {@code null} once it was committed or closed.
         */
        @Nullable
        private TemporaryFile file;

        /**
         * The content's hash.
         */
        @NotNull
        private final BlobHash hash;

        /**
         * The content's size.
         */
        private final long size;

        /**
         * Wraps a staged file.
         *
         * @param file the temporary file
         * @param hash the content's hash
         * @param size the content's size
         */
        FileStaged(@NotNull final TemporaryFile file, @NotNull final BlobHash hash, final long size) {
            this.file = file;
            this.hash = hash;
            this.size = size;
        }

        /**
         * Returns the content's hash.
         *
         * @return the hash
         */
        @NotNull
        @Override
        public BlobHash hash() {
            return this.hash;
        }

        /**
         * Returns the content's size.
         *
         * @return the size in bytes
         */
        @Override
        public long size() {
            return this.size;
        }

        /**
         * Opens the staged file.
         *
         * @return the stream
         * @throws IOException           if the file cannot be opened
         * @throws IllegalStateException if the content was closed or committed
         */
        @NotNull
        @Override
        public InputStream open() throws IOException {
            return Files.newInputStream(this.require().path());
        }

        /**
         * Hands the staged file to a commit, after which closing does nothing.
         *
         * @return the file's path
         * @throws IllegalStateException if the content was closed or committed
         */
        @NotNull
        Path take() {
            final TemporaryFile taken = this.require();
            final Path path = taken.path();
            this.file = null;
            return path;
        }

        /**
         * Removes the staged file unless it was committed.
         */
        @Override
        public void close() {
            final TemporaryFile open = this.file;
            this.file = null;
            if (open != null) {
                open.close();
            }
        }

        /**
         * Returns the staged file.
         *
         * @return the file
         * @throws IllegalStateException if the content was closed or committed
         */
        @NotNull
        private TemporaryFile require() {
            final TemporaryFile open = this.file;
            if (open == null) {
                throw new IllegalStateException("The staged content " + this.hash + " was closed or committed");
            }
            return open;
        }

        /**
         * Describes the staged content.
         *
         * @return the hash and size
         */
        @NotNull
        @Override
        public String toString() {
            return "Staged[" + this.hash + ", " + this.size + " bytes]";
        }
    }
}
