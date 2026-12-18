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

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Creates the temporary files that uploads, archive imports and exports stream through, below the data directory.
 *
 * <p>Files are created in {@value #DIRECTORY} below the {@link DataDirectory}, named {@value #PREFIX}{@code
 * <random>}{@value #SUFFIX}, readable and writable by the server's account only where the file system has POSIX
 * permissions. The servlet container spools multipart uploads into {@link #multipartDirectory()} beside them. A
 * {@link TemporaryFile} removes its file when it is closed, so every caller closes it in a {@code try} block.
 *
 * <h2>Leftovers</h2>
 * A crash, a kill or a power loss can leave files behind. When the server starts, this component removes every
 * regular file directly in {@link #directory()} whose name has the form above, and every regular file directly in
 * {@link #multipartDirectory()}, by the exact path it lists. It never follows a link, never descends into a directory
 * and never touches anything outside those two directories. A recovery command removes nothing: with PostgreSQL it runs
 * beside the server, whose uploads and exports have their files here.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TemporaryFile
 */
@Component
public class TemporaryFiles {

    /**
     * The directory below the data directory that holds the temporary files.
     */
    public static final String DIRECTORY = "tmp";

    /**
     * The directory below {@link #DIRECTORY} that the servlet container spools multipart uploads into.
     */
    public static final String MULTIPART = "multipart";

    /**
     * The start of every temporary file's name.
     */
    static final String PREFIX = "parison-";

    /**
     * The end of every temporary file's name.
     */
    static final String SUFFIX = ".tmp";

    /**
     * The size of the buffer that copies streams into files.
     */
    private static final int BUFFER = 64 * 1024;

    /**
     * Logs the leftovers removed at start.
     */
    private static final Logger LOG = LoggerFactory.getLogger(TemporaryFiles.class);

    /**
     * The directory of the temporary files.
     */
    @NotNull
    private final Path directory;

    /**
     * The directory of the multipart spool.
     */
    @NotNull
    private final Path multipart;

    /**
     * Creates the directories and removes what an earlier run left behind, as the server does when it starts.
     *
     * @param data the data directory
     * @throws NullPointerException if {@code data} is {@code null}
     * @throws UncheckedIOException  if a directory cannot be created or listed
     * @throws IllegalStateException if a temporary directory is a symbolic link
     */
    public TemporaryFiles(@NotNull final DataDirectory data) {
        this(data, false);
    }

    /**
     * Creates the directories and, unless a recovery command asks for them, removes what an earlier run left behind.
     *
     * @param data        the data directory
     * @param hostCommand whether a recovery command runs rather than the server; the files can then belong to a
     *                    running server and are left alone
     * @throws NullPointerException if {@code data} is {@code null}
     * @throws UncheckedIOException  if a directory cannot be created or listed
     * @throws IllegalStateException if a temporary directory is a symbolic link
     */
    @Autowired
    public TemporaryFiles(@NotNull final DataDirectory data,
                          @Value("${parison.host-command:false}") final boolean hostCommand) {
        Objects.requireNonNull(data, "data");
        this.directory = data.directory(DIRECTORY);
        this.multipart = this.directory.resolve(MULTIPART);
        try {
            Files.createDirectories(this.multipart);
        } catch (final IOException exception) {
            throw new UncheckedIOException("The directory " + this.multipart + " cannot be created", exception);
        }
        for (final Path own : new Path[] {this.directory, this.multipart}) {
            if (Files.isSymbolicLink(own) || !Files.isDirectory(own, LinkOption.NOFOLLOW_LINKS)) {
                throw new IllegalStateException("The temporary directory " + own + " is a link or no directory; the "
                        + "server removes what it finds there at start, so it must be a directory of its own");
            }
        }
        if (hostCommand) {
            return;
        }
        final int removed = sweep(this.directory, true) + sweep(this.multipart, false);
        if (removed > 0) {
            LOG.info("Removed {} temporary files an earlier run left in {}", removed, this.directory);
        }
    }

    /**
     * Returns the directory of the temporary files.
     *
     * @return the absolute path
     */
    @NotNull
    public Path directory() {
        return this.directory;
    }

    /**
     * Returns the directory the servlet container spools multipart uploads into.
     *
     * @return the absolute path, inside {@link #directory()}
     */
    @NotNull
    public Path multipartDirectory() {
        return this.multipart;
    }

    /**
     * Creates an empty temporary file.
     *
     * @return the file, removed when it is closed
     * @throws UncheckedIOException if the file cannot be created
     */
    @NotNull
    public TemporaryFile create() {
        try {
            return new TemporaryFile(Files.createTempFile(this.directory, PREFIX, SUFFIX));
        } catch (final IOException exception) {
            throw new UncheckedIOException("A temporary file cannot be created in " + this.directory, exception);
        }
    }

    /**
     * Copies a stream into a new temporary file, at most one byte more than a limit.
     *
     * <p>The copy stops after {@code limit + 1} bytes, so a caller tells a stream over the limit by
     * {@code file.size() > limit} without the stream ever being read to its end. The stream is not closed.
     *
     * @param input the stream
     * @param limit the most bytes the caller accepts; not negative
     * @return the file, removed when it is closed
     * @throws NullPointerException     if {@code input} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is negative
     * @throws IOException              if the stream cannot be read; the file is removed then
     * @throws UncheckedIOException     if the file cannot be created or written; the file is removed then
     */
    @NotNull
    public TemporaryFile copy(@NotNull final InputStream input, final long limit) throws IOException {
        Objects.requireNonNull(input, "input");
        if (limit < 0) {
            throw new IllegalArgumentException("The limit must not be negative; it is " + limit);
        }
        final TemporaryFile file = this.create();
        boolean done = false;
        try {
            try (OutputStream output = file.output()) {
                copy(input, output, limit + 1);
            }
            done = true;
            return file;
        } finally {
            if (!done) {
                file.close();
            }
        }
    }

    /**
     * Copies at most a number of bytes from one stream to another.
     *
     * @param input  the source
     * @param output the target
     * @param most   the most bytes to copy
     * @return the bytes copied
     * @throws IOException if a stream fails
     */
    static long copy(@NotNull final InputStream input, @NotNull final OutputStream output, final long most)
            throws IOException {
        final byte[] buffer = new byte[BUFFER];
        long copied = 0;
        while (copied < most) {
            final int read = input.read(buffer, 0, (int) Math.min(buffer.length, most - copied));
            if (read < 0) {
                break;
            }
            output.write(buffer, 0, read);
            copied += read;
        }
        return copied;
    }

    /**
     * Removes the leftover regular files directly in one directory, each by its exact path.
     *
     * @param directory the directory
     * @param named     {@code true} to remove only files named like the temporary files, {@code false} for every
     *                  regular file
     * @return how many files were removed
     * @throws UncheckedIOException if the directory cannot be listed
     */
    private static int sweep(@NotNull final Path directory, final boolean named) {
        final List<Path> leftovers = new ArrayList<>();
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (final Path entry : entries) {
                final String name = entry.getFileName().toString();
                final BasicFileAttributes attributes = Files.readAttributes(entry, BasicFileAttributes.class,
                        LinkOption.NOFOLLOW_LINKS);
                if (attributes.isRegularFile() && directory.equals(entry.getParent())
                        && (!named || (name.startsWith(PREFIX) && name.endsWith(SUFFIX)))) {
                    leftovers.add(entry);
                }
            }
        } catch (final IOException exception) {
            throw new UncheckedIOException("The directory " + directory + " cannot be listed", exception);
        }
        int removed = 0;
        for (final Path leftover : leftovers) {
            try {
                if (Files.deleteIfExists(leftover)) {
                    removed++;
                }
            } catch (final IOException exception) {
                LOG.warn("The leftover temporary file {} cannot be removed", leftover, exception);
            }
        }
        return removed;
    }

    /**
     * Describes the component.
     *
     * @return the directory
     */
    @NotNull
    @Override
    public String toString() {
        return "TemporaryFiles[" + this.directory + "]";
    }
}
