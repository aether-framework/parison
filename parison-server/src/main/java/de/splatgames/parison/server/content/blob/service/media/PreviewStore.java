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

import de.splatgames.parison.server.common.files.DataDirectory;
import de.splatgames.parison.server.content.blob.service.BlobCollector;
import de.splatgames.parison.server.content.blob.service.BlobHash;
import de.splatgames.parison.server.content.blob.service.FileSystemBlobStore;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Keeps the previews of images beside the stored content, keyed by the content's hash and the preview's size.
 *
 * <p>A preview depends only on the bytes of its image, so images with identical bytes share one preview, whichever
 * files and projects hold them. Each size of each content has one entry below {@code blobs/previews/ab/cd/}, named
 * {@code <hash>-<size>} with a suffix that says what it is:
 * <ul>
 *   <li>{@code .png}: the preview, a PNG.</li>
 *   <li>{@code .original}: an empty marker; the original is no larger than a preview would be, so the original is
 *       served instead.</li>
 *   <li>{@code .failed}: an empty marker; the image could not be decoded within the bounds, so it has no preview and
 *       is not decoded again.</li>
 * </ul>
 * Entries are written to a temporary file and renamed into place, so a reader never sees half a preview. They are
 * removed with their content by the {@link BlobCollector}, which also removes entries whose content is gone.
 *
 * <p>The store is thread-safe: two requests that make the same preview at once both write it, and the second rename
 * replaces the first with the same bytes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ImagePreviews
 */
@Component
public class PreviewStore {

    /**
     * The directory below the blob directory that holds the previews.
     */
    static final String DIRECTORY = "previews";

    /**
     * The suffix of a preview.
     */
    private static final String PNG = ".png";

    /**
     * The suffix of the marker that the original stands in for the preview.
     */
    private static final String ORIGINAL = ".original";

    /**
     * The suffix of the marker that the image has no preview.
     */
    private static final String FAILED = ".failed";

    /**
     * The directory of the previews.
     */
    @NotNull
    private final Path root;

    /**
     * Creates the store and its directory.
     *
     * @param data the data directory
     * @throws NullPointerException if {@code data} is {@code null}
     * @throws UncheckedIOException if the directory cannot be created
     */
    public PreviewStore(@NotNull final DataDirectory data) {
        this.root = Objects.requireNonNull(data, "data").directory(FileSystemBlobStore.DIRECTORY).resolve(DIRECTORY);
        try {
            Files.createDirectories(this.root);
        } catch (final IOException exception) {
            throw new UncheckedIOException("The preview directory " + this.root + " cannot be created", exception);
        }
    }

    /**
     * Finds what is kept for a size of an image.
     *
     * @param hash the image's content
     * @param size the preview's longest side
     * @return the entry, or empty if none was made yet
     * @throws NullPointerException if {@code hash} is {@code null}
     */
    @NotNull
    public Optional<Entry> find(@NotNull final BlobHash hash, final int size) {
        final Path base = this.base(Objects.requireNonNull(hash, "hash"), size);
        final Path png = sibling(base, PNG);
        if (Files.isRegularFile(png, LinkOption.NOFOLLOW_LINKS)) {
            return Optional.of(new Entry(Kind.PREVIEW, png));
        }
        if (Files.isRegularFile(sibling(base, ORIGINAL), LinkOption.NOFOLLOW_LINKS)) {
            return Optional.of(new Entry(Kind.ORIGINAL, null));
        }
        if (Files.isRegularFile(sibling(base, FAILED), LinkOption.NOFOLLOW_LINKS)) {
            return Optional.of(new Entry(Kind.FAILED, null));
        }
        return Optional.empty();
    }

    /**
     * Keeps a preview.
     *
     * @param hash  the image's content
     * @param size  the preview's longest side
     * @param bytes the preview, a PNG
     * @return where it is kept
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if it cannot be written
     */
    @NotNull
    public Path putPreview(@NotNull final BlobHash hash, final int size, @NotNull final byte[] bytes) {
        Objects.requireNonNull(bytes, "bytes");
        return this.write(sibling(this.base(Objects.requireNonNull(hash, "hash"), size), PNG), bytes);
    }

    /**
     * Notes that the original stands in for a size's preview, because it is no larger.
     *
     * @param hash the image's content
     * @param size the preview's longest side
     * @throws NullPointerException if {@code hash} is {@code null}
     * @throws UncheckedIOException if the marker cannot be written
     */
    public void putOriginal(@NotNull final BlobHash hash, final int size) {
        this.write(sibling(this.base(Objects.requireNonNull(hash, "hash"), size), ORIGINAL), new byte[0]);
    }

    /**
     * Notes that an image has no preview of a size, so it is not decoded again.
     *
     * @param hash the image's content
     * @param size the preview's longest side
     * @throws NullPointerException if {@code hash} is {@code null}
     * @throws UncheckedIOException if the marker cannot be written
     */
    public void putFailed(@NotNull final BlobHash hash, final int size) {
        this.write(sibling(this.base(Objects.requireNonNull(hash, "hash"), size), FAILED), new byte[0]);
    }

    /**
     * Removes everything kept for an image, of every size.
     *
     * @param hash the image's content
     * @throws NullPointerException if {@code hash} is {@code null}
     * @throws UncheckedIOException if an entry cannot be removed
     */
    public void deleteAll(@NotNull final BlobHash hash) {
        final Path directory = this.directoryOf(Objects.requireNonNull(hash, "hash"));
        if (!Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory, hash.hex() + "-*")) {
            for (final Path entry : entries) {
                Files.deleteIfExists(entry);
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Removes the entries of content that is gone, written before a time.
     *
     * @param before only entries last written before this time are removed, so a preview made for content stored
     *               just now is kept
     * @param exists tells whether the content of a hash is still stored
     * @return how many entries were removed
     * @throws NullPointerException if an argument is {@code null}
     * @throws UncheckedIOException if the directory cannot be listed or an entry cannot be removed
     */
    public int sweep(@NotNull final Instant before, @NotNull final Predicate<BlobHash> exists) {
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(exists, "exists");
        int removed = 0;
        try (DirectoryStream<Path> level1 = Files.newDirectoryStream(this.root)) {
            for (final Path first : level1) {
                if (!Files.isDirectory(first, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                try (DirectoryStream<Path> level2 = Files.newDirectoryStream(first)) {
                    for (final Path second : level2) {
                        if (Files.isDirectory(second, LinkOption.NOFOLLOW_LINKS)) {
                            removed += sweepDirectory(second, before, exists);
                        }
                    }
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return removed;
    }

    /**
     * Removes the entries of one directory whose content is gone.
     *
     * @param directory the directory
     * @param before    only entries written before this time are removed
     * @param exists    tells whether content is still stored
     * @return how many were removed
     * @throws IOException if the directory cannot be listed or an entry cannot be removed
     */
    private static int sweepDirectory(@NotNull final Path directory,
                                      @NotNull final Instant before,
                                      @NotNull final Predicate<BlobHash> exists) throws IOException {
        int removed = 0;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (final Path entry : entries) {
                final String name = entry.getFileName().toString();
                final int dash = name.indexOf('-');
                final BlobHash hash = dash < 0 ? null : BlobHash.tryParse(name.substring(0, dash));
                if (hash == null || !Files.isRegularFile(entry, LinkOption.NOFOLLOW_LINKS)) {
                    continue;
                }
                if (Files.getLastModifiedTime(entry, LinkOption.NOFOLLOW_LINKS).toInstant().isBefore(before)
                        && !exists.test(hash)) {
                    Files.deleteIfExists(entry);
                    removed++;
                }
            }
        }
        return removed;
    }

    /**
     * Writes an entry through a temporary file and an atomic rename.
     *
     * @param target the entry's path
     * @param bytes  its bytes
     * @return the entry's path
     * @throws UncheckedIOException if it cannot be written
     */
    @NotNull
    private Path write(@NotNull final Path target, @NotNull final byte[] bytes) {
        try {
            Files.createDirectories(target.getParent());
            final Path temporary = Files.createTempFile(target.getParent(), "preview-", ".tmp");
            try {
                Files.write(temporary, bytes);
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } finally {
                Files.deleteIfExists(temporary);
            }
            return target;
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Returns the directory that holds the entries of a content.
     *
     * @param hash the content
     * @return the directory, which may not exist
     */
    @NotNull
    private Path directoryOf(@NotNull final BlobHash hash) {
        final String hex = hash.hex();
        return this.root.resolve(hex.substring(0, 2)).resolve(hex.substring(2, 4));
    }

    /**
     * Returns the path of an entry without its suffix.
     *
     * @param hash the content
     * @param size the preview's longest side
     * @return the path
     * @throws IllegalArgumentException if {@code size} is not positive
     */
    @NotNull
    private Path base(@NotNull final BlobHash hash, final int size) {
        if (size < 1) {
            throw new IllegalArgumentException("A preview's size must be positive, not " + size);
        }
        return this.directoryOf(hash).resolve(hash.hex() + "-" + size);
    }

    /**
     * Adds a suffix to a path.
     *
     * @param base   the path without a suffix
     * @param suffix the suffix
     * @return the path with it
     */
    @NotNull
    private static Path sibling(@NotNull final Path base, @NotNull final String suffix) {
        return base.resolveSibling(base.getFileName() + suffix);
    }

    /**
     * Describes the store for logs.
     *
     * @return the directory
     */
    @NotNull
    @Override
    public String toString() {
        return "PreviewStore[" + this.root + "]";
    }

    /**
     * What is kept for a size of an image.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * A preview, a PNG.
         */
        PREVIEW,

        /**
         * The original stands in for the preview.
         */
        ORIGINAL,

        /**
         * The image has no preview.
         */
        FAILED
    }

    /**
     * An entry the store keeps.
     *
     * @param kind what it is
     * @param path the preview's file for {@link Kind#PREVIEW}, {@code null} for a marker
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Entry(@NotNull Kind kind, @Nullable Path path) {
    }
}
