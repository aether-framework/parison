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

package de.splatgames.parison.server.content.archive.service;

import de.splatgames.parison.server.common.files.TemporaryFile;
import de.splatgames.parison.server.common.files.TemporaryFiles;
import de.splatgames.parison.server.common.web.ApiException;
import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.SeekableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Reads a ZIP upload of files from elsewhere, such as a game repository's directories, within a {@link Budget}, so a
 * malicious upload cannot exhaust the server or reach outside the upload.
 *
 * <p>The upload is read from a temporary file, and every file in it is unpacked into a temporary file of its own;
 * only names, sizes and the heads that recognition asks for are ever in memory. Closing the instance removes the
 * unpacked files.
 *
 * <h2>Limits</h2>
 * By default at most {@value #MAX_ENTRIES} entries, as many bytes per file as one file may have, and
 * {@link #MAX_TOTAL_BYTES} bytes for all files together after decompression; a file is unpacked only up to the limit,
 * so a small upload that would decompress to more is refused while it is read. Entries that are left out are counted
 * as they are read past, at most as large as a file each and {@link #MAX_SKIPPED_BYTES} bytes together, so they cannot
 * keep a thread busy either. A path has at most {@value #MAX_SEGMENTS} segments. Entry names must be relative paths
 * without {@code ..} or {@code .} segments, backslashes, colons or empty segments, and appear once; anything else
 * refuses the whole upload, since it is not something a person zipped by hand.
 *
 * <h2>What is left out</h2>
 * <ul>
 *   <li>Symbolic links, which the ZIP's central directory marks as such, are listed as skipped and never read as
 *       files.</li>
 *   <li>Files operating systems and version control add on their own ({@code __MACOSX/}, {@code ._*},
 *       {@code .DS_Store}, {@code Thumbs.db}, {@code desktop.ini}, {@code .git/}, {@code .svn/}, {@code .hg/}) are
 *       left out and only counted.</li>
 *   <li>When everything lies in one directory, as when a person zips a folder, that directory is left out and its
 *       name is suggested as the project name.</li>
 * </ul>
 * An upload with Parison's {@code project.json} at its top is a project archive exported by Parison;
 * {@link #parisonArchive()} says so, and the caller steers the person to the archive import.
 *
 * <p>Instances are confined to the thread of one preview or import; apart from {@link #close()} they do not change
 * after creation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ForeignUpload implements AutoCloseable {

    /**
     * The most entries of an upload.
     */
    static final int MAX_ENTRIES = 10_000;

    /**
     * The most bytes of all files together after decompression, unless a budget says otherwise: 2 GiB.
     */
    static final long MAX_TOTAL_BYTES = 2L << 30;

    /**
     * The most bytes of all entries that are left out, together after decompression, unless a budget says otherwise:
     * 1 GiB.
     */
    static final long MAX_SKIPPED_BYTES = 1L << 30;

    /**
     * The most segments of an entry's path; far more than any project nests, and few enough to walk.
     */
    static final int MAX_SEGMENTS = 100;

    /**
     * The size of the buffer that reads past entries that are left out.
     */
    private static final int SKIP_BUFFER = 64 * 1024;

    /**
     * The most bytes of a central directory that the search for symbolic links reads: 10,000 entries with long names
     * and generous extra fields fit.
     */
    private static final int MAX_DIRECTORY_BYTES = 32 * 1024 * 1024;

    /**
     * The most bytes of a {@code project.json} that are searched for the Parison version: Parison writes it among
     * the first fields.
     */
    private static final int MANIFEST_HEAD = 1 << 20;

    /**
     * The size of the end record of the central directory without its comment.
     */
    private static final int END_RECORD = 22;

    /**
     * The signature of the end of the central directory.
     */
    private static final int END_SIGNATURE = 0x06054b50;

    /**
     * The signature of a central directory entry.
     */
    private static final int ENTRY_SIGNATURE = 0x02014b50;

    /**
     * The file type bits of a Unix mode.
     */
    private static final int TYPE_MASK = 0xF000;

    /**
     * The file type of a symbolic link in a Unix mode.
     */
    private static final int SYMLINK = 0xA000;

    /**
     * The host system of entries made on Unix, in the high byte of "version made by".
     */
    private static final int UNIX = 3;

    /**
     * The names of directories whose contents tools add on their own.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> SYSTEM_DIRECTORIES = Set.of("__MACOSX", ".git", ".svn", ".hg");

    /**
     * The names of files operating systems add on their own.
     */
    @NotNull
    @Unmodifiable
    private static final Set<String> SYSTEM_FILES = Set.of(".DS_Store", "Thumbs.db", "desktop.ini");

    /**
     * The unpacked files by path relative to the upload's top, in upload order.
     */
    @NotNull
    private final Map<String, TemporaryFile> files;

    /**
     * Every directory, explicit or implied by a file, by path, sorted.
     */
    @NotNull
    private final Set<String> directories;

    /**
     * The entries left out because they cannot be read as files.
     */
    @NotNull
    private final List<Skipped> skipped;

    /**
     * How many files tools added on their own were left out.
     */
    private final int systemFiles;

    /**
     * The directory everything lay in, which was left out, or {@code null}.
     */
    @Nullable
    private final String wrapper;

    /**
     * Creates the result of reading an upload.
     *
     * @param files       the files
     * @param directories the directories
     * @param skipped     the skipped entries
     * @param systemFiles the count of system files left out
     * @param wrapper     the wrapping directory, or {@code null}
     */
    private ForeignUpload(@NotNull final Map<String, TemporaryFile> files,
                          @NotNull final Set<String> directories,
                          @NotNull final List<Skipped> skipped,
                          final int systemFiles,
                          @Nullable final String wrapper) {
        this.files = files;
        this.directories = directories;
        this.skipped = skipped;
        this.systemFiles = systemFiles;
        this.wrapper = wrapper;
    }

    /**
     * Reads an upload.
     *
     * @param upload    the ZIP
     * @param budget    the limits
     * @param temporary creates the files the upload's files are unpacked into
     * @return what the upload holds; the caller closes it
     * @throws ApiException with status 422 if the upload is not a readable ZIP, is empty, breaks a limit, or has an
     *                      unsafe or repeated entry name; every file unpacked so far is removed then
     */
    @NotNull
    static ForeignUpload read(@NotNull final TemporaryFile upload,
                              @NotNull final Budget budget,
                              @NotNull final TemporaryFiles temporary) {
        final Map<String, TemporaryFile> read = new LinkedHashMap<>();
        boolean done = false;
        try {
            final ForeignUpload result = read(upload, budget, temporary, read);
            done = true;
            return result;
        } finally {
            if (!done) {
                read.values().forEach(TemporaryFile::close);
            }
        }
    }

    /**
     * Reads an upload into a map the caller empties on failure.
     *
     * @param upload    the ZIP
     * @param budget    the limits
     * @param temporary creates the files of the upload's files
     * @param read      receives the unpacked files by their path in the upload
     * @return what the upload holds
     * @throws ApiException with status 422 as {@link #read(TemporaryFile, Budget, TemporaryFiles)} does
     */
    @NotNull
    private static ForeignUpload read(@NotNull final TemporaryFile upload,
                                      @NotNull final Budget budget,
                                      @NotNull final TemporaryFiles temporary,
                                      @NotNull final Map<String, TemporaryFile> read) {
        final CentralDirectory central = centralDirectory(upload.path());
        final Set<String> explicit = new TreeSet<>();
        final List<Skipped> skipped = new ArrayList<>();
        final Set<String> seen = new HashSet<>();
        int count = 0;
        int system = 0;
        long total = 0;
        long left = 0;
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(upload.open()),
                StandardCharsets.UTF_8)) {
            ZipEntry entry = zip.getNextEntry();
            while (entry != null) {
                count++;
                if (central == null) {
                    throw ApiException.invalid("The upload is not a readable ZIP file: its central directory is "
                            + "missing, damaged or in the ZIP64 form");
                }
                if (count > budget.entries()) {
                    throw ApiException.invalid("The upload has more than " + budget.entries() + " entries; bring the "
                            + "files in in parts");
                }
                final String name = entry.getName();
                final String path = checked(name);
                if (!seen.add(name)) {
                    throw ApiException.invalid("The upload has the entry " + name + " twice");
                }
                if (!central.names().contains(name)) {
                    throw ApiException.invalid("The upload's entry " + name + " is missing from its central "
                            + "directory; the ZIP file is damaged or was made to hide something");
                }
                if (path.split("/", -1).length > MAX_SEGMENTS) {
                    throw ApiException.invalid("The entry " + name + " lies more than " + MAX_SEGMENTS + " folders "
                            + "deep");
                }
                if (entry.isDirectory()) {
                    ArchiveReader.requireNoData(zip, name);
                }
                if (isSystem(path) || central.links().contains(name)) {
                    if (isSystem(path)) {
                        system += entry.isDirectory() ? 0 : 1;
                    } else if (!entry.isDirectory()) {
                        skipped.add(new Skipped(path, Skipped.LINK));
                    }
                    final long size = skip(zip, budget.entryBytes());
                    left += size;
                    if (size > budget.entryBytes() || left > budget.skippedBytes()) {
                        throw ApiException.invalid("The entries the upload leaves out, such as " + path + ", are "
                                + "larger than " + budget.skippedBytes() + " bytes together; bring the files in "
                                + "without them");
                    }
                } else if (entry.isDirectory()) {
                    explicit.add(path);
                } else {
                    final TemporaryFile file = temporary.copy(zip, budget.entryBytes());
                    read.put(path, file);
                    final long size = file.size();
                    if (size > budget.entryBytes()) {
                        throw ApiException.invalid("The file " + path + " is larger than " + budget.entryBytes()
                                + " bytes");
                    }
                    total += size;
                    if (total > budget.totalBytes()) {
                        throw ApiException.invalid("The files of the upload are larger than " + budget.totalBytes()
                                + " bytes together; bring them in in parts");
                    }
                }
                entry = zip.getNextEntry();
            }
        } catch (final IOException | IllegalArgumentException exception) {
            throw ApiException.invalid("The upload is not a readable ZIP file: " + exception.getMessage());
        }
        if (count == 0) {
            throw ApiException.invalid("The upload is empty or not a ZIP file");
        }
        final String wrapper = wrapper(read.keySet(), explicit, skipped);
        final Map<String, TemporaryFile> files = new LinkedHashMap<>();
        read.forEach((path, file) -> files.put(strip(path, wrapper), file));
        final Set<String> directories = new TreeSet<>();
        for (final String directory : explicit) {
            final String stripped = strip(directory, wrapper);
            if (!stripped.isEmpty()) {
                addWithParents(stripped, directories);
            }
        }
        for (final String path : files.keySet()) {
            final int slash = path.lastIndexOf('/');
            if (slash > 0) {
                addWithParents(path.substring(0, slash), directories);
            }
        }
        final List<Skipped> stripped = skipped.stream().map(each -> new Skipped(strip(each.path(), wrapper),
                each.reason())).toList();
        return new ForeignUpload(files, directories, stripped, system, wrapper);
    }

    /**
     * Reads past the current entry without keeping it.
     *
     * @param zip  the upload, at the start of an entry's bytes
     * @param most the most bytes an entry may have
     * @return how many bytes the entry has, at most one buffer more than {@code most}
     * @throws IOException if the upload cannot be read
     */
    private static long skip(@NotNull final InputStream zip, final long most) throws IOException {
        final byte[] buffer = new byte[SKIP_BUFFER];
        long size = 0;
        int read = zip.read(buffer);
        while (read >= 0 && size <= most) {
            size += read;
            read = zip.read(buffer);
        }
        return size;
    }

    /**
     * Returns the files.
     *
     * @return the unpacked files by path relative to the upload's top, in upload order; they stay with this
     *         instance, which removes them when it is closed
     */
    @NotNull
    @Unmodifiable
    Map<String, TemporaryFile> files() {
        return Collections.unmodifiableMap(this.files);
    }

    /**
     * Returns every directory, explicit in the upload or implied by a file.
     *
     * @return the paths, sorted
     */
    @NotNull
    @Unmodifiable
    Set<String> directories() {
        return Collections.unmodifiableSet(this.directories);
    }

    /**
     * Returns the entries left out because they cannot be read as files.
     *
     * @return the entries, in upload order
     */
    @NotNull
    @Unmodifiable
    List<Skipped> skipped() {
        return List.copyOf(this.skipped);
    }

    /**
     * Returns how many files tools added on their own were left out.
     *
     * @return the count
     */
    int systemFiles() {
        return this.systemFiles;
    }

    /**
     * Returns the directory everything lay in.
     *
     * @return its name, or {@code null} if the upload's top held more than one entry
     */
    @Nullable
    String wrapper() {
        return this.wrapper;
    }

    /**
     * Tells whether the upload is a project archive exported by Parison.
     *
     * @return {@code true} if its top holds {@code project.json} and either a {@code .parison/} directory or, as the
     *         archive of a project without documents, a {@code project.json} that names the Parison version it was
     *         written by
     */
    boolean parisonArchive() {
        final TemporaryFile manifest = this.files.get(ArchiveManifest.PATH);
        if (manifest == null) {
            return false;
        }
        return this.directories.contains(ArchiveManifest.DATA)
                || this.files.keySet().stream().anyMatch(path -> path.startsWith(ArchiveManifest.DATA + "/"))
                || new String(manifest.head(MANIFEST_HEAD), StandardCharsets.UTF_8).contains("\"parisonVersion\"");
    }

    /**
     * Removes every unpacked file; a second call does nothing.
     */
    @Override
    public void close() {
        this.files.values().forEach(TemporaryFile::close);
    }

    /**
     * Checks an entry name and returns it as a path without a trailing slash.
     *
     * @param name the entry name
     * @return the path
     * @throws ApiException with status 422 if the name is absolute, has a {@code ..} or {@code .} segment, a
     *                      backslash, a colon or an empty segment
     */
    @NotNull
    private static String checked(@NotNull final String name) {
        final String path = name.endsWith("/") ? name.substring(0, name.length() - 1) : name;
        boolean safe = !path.isEmpty() && !path.startsWith("/") && path.indexOf('\\') < 0 && path.indexOf(':') < 0;
        if (safe) {
            for (final String segment : path.split("/", -1)) {
                if (segment.isEmpty() || segment.equals("..") || segment.equals(".")) {
                    safe = false;
                    break;
                }
            }
        }
        if (!safe) {
            throw ApiException.invalid("The upload has an unsafe entry name: " + name);
        }
        return path;
    }

    /**
     * Tells whether a path belongs to what tools add on their own.
     *
     * @param path the path
     * @return {@code true} for a path inside a system directory or a system file
     */
    private static boolean isSystem(@NotNull final String path) {
        final String[] segments = path.split("/", -1);
        for (int index = 0; index < segments.length - 1; index++) {
            if (SYSTEM_DIRECTORIES.contains(segments[index])) {
                return true;
            }
        }
        final String last = segments[segments.length - 1];
        return SYSTEM_DIRECTORIES.contains(last) || SYSTEM_FILES.contains(last) || last.startsWith("._");
    }

    /**
     * Finds the one directory everything lies in.
     *
     * @param files    the file paths
     * @param explicit the explicit directories
     * @param skipped  the skipped entries
     * @return the directory's name, or {@code null} if the top holds a file or several entries
     */
    @Nullable
    private static String wrapper(@NotNull final Set<String> files,
                                  @NotNull final Set<String> explicit,
                                  @NotNull final List<Skipped> skipped) {
        final Set<String> tops = new HashSet<>();
        final List<String> all = new ArrayList<>(files);
        all.addAll(explicit);
        skipped.forEach(each -> all.add(each.path()));
        for (final String path : all) {
            final int slash = path.indexOf('/');
            if (slash < 0 && files.contains(path)) {
                return null;
            }
            tops.add(slash < 0 ? path : path.substring(0, slash));
        }
        if (tops.size() != 1 || files.isEmpty()) {
            return null;
        }
        final String top = tops.iterator().next();
        return files.stream().allMatch(path -> path.startsWith(top + "/")) ? top : null;
    }

    /**
     * Removes the wrapping directory from a path.
     *
     * @param path    the path
     * @param wrapper the wrapping directory, or {@code null}
     * @return the path below it; empty for the wrapper itself
     */
    @NotNull
    private static String strip(@NotNull final String path, @Nullable final String wrapper) {
        if (wrapper == null) {
            return path;
        }
        return path.equals(wrapper) ? "" : path.substring(wrapper.length() + 1);
    }

    /**
     * Adds a directory and every directory above it.
     *
     * @param directory   the directory's path
     * @param directories receives the paths
     */
    private static void addWithParents(@NotNull final String directory, @NotNull final Set<String> directories) {
        String current = directory;
        while (directories.add(current)) {
            final int slash = current.lastIndexOf('/');
            if (slash < 0) {
                return;
            }
            current = current.substring(0, slash);
        }
    }

    /**
     * Reads the central directory of a ZIP file: the names of its entries and those it marks as symbolic links.
     *
     * <p>Only the end of the file and the central directory are read, never the entries' data: the end record is
     * searched for in the last 64 KiB and 22 bytes, and the directory it points at is read if it has at most
     * {@value #MAX_DIRECTORY_BYTES} bytes. ZIP64 archives, which only archives far beyond the upload's limits need,
     * are not read.
     *
     * @param zip the ZIP file
     * @return the central directory, or {@code null} if it cannot be found or read
     * @throws UncheckedIOException if the file cannot be read
     */
    @Nullable
    static CentralDirectory centralDirectory(@NotNull final Path zip) {
        try (SeekableByteChannel channel = Files.newByteChannel(zip)) {
            final long size = channel.size();
            final int tailLength = (int) Math.min(size, END_RECORD + 65_535L);
            final byte[] tail = readAt(channel, size - tailLength, tailLength);
            int end = -1;
            for (int index = tail.length - END_RECORD; index >= 0; index--) {
                if (int32(tail, index) == END_SIGNATURE) {
                    end = index;
                    break;
                }
            }
            if (end < 0) {
                return null;
            }
            final long directorySize = int32(tail, end + 12) & 0xFFFFFFFFL;
            final long directoryOffset = int32(tail, end + 16) & 0xFFFFFFFFL;
            if (directorySize > MAX_DIRECTORY_BYTES || directoryOffset + directorySize > size) {
                return null;
            }
            final byte[] directory = readAt(channel, directoryOffset, (int) directorySize);
            return walk(directory, 0, int16(tail, end + 10));
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Reads bytes at a position of a file, fewer only at its end.
     *
     * @param channel the file
     * @param at      the position
     * @param length  how many bytes
     * @return the bytes
     * @throws IOException if the file cannot be read
     */
    @NotNull
    private static byte[] readAt(@NotNull final SeekableByteChannel channel, final long at, final int length)
            throws IOException {
        final ByteBuffer buffer = ByteBuffer.allocate(length);
        channel.position(at);
        int read = 0;
        while (buffer.hasRemaining() && read >= 0) {
            read = channel.read(buffer);
        }
        return buffer.position() == length ? buffer.array() : Arrays.copyOf(buffer.array(), buffer.position());
    }

    /**
     * Finds the entries the ZIP's central directory marks as symbolic links.
     *
     * <p>Only entries made on Unix carry a file type; the central directory is read from its end record. An upload
     * whose central directory cannot be found or read has no entries marked, and its entries are read as files; the
     * reading that follows refuses an upload that is not a ZIP.
     *
     * @param zip the ZIP bytes
     * @return the entry names marked as links
     */
    @NotNull
    static Set<String> symlinks(@NotNull final byte[] zip) {
        int end = -1;
        for (int index = zip.length - 22; index >= Math.max(0, zip.length - 22 - 65_535); index--) {
            if (int32(zip, index) == END_SIGNATURE) {
                end = index;
                break;
            }
        }
        if (end < 0) {
            return new HashSet<>();
        }
        final CentralDirectory directory = walk(zip, int32(zip, end + 16) & 0xFFFFFFFFL, int16(zip, end + 10));
        return directory == null ? new HashSet<>() : new HashSet<>(directory.links());
    }

    /**
     * Walks a central directory and collects the names of its entries and those marked as symbolic links.
     *
     * @param zip     the bytes that hold the central directory
     * @param start   where the central directory starts in them
     * @param entries how many entries the end record announces
     * @return the directory, or {@code null} if it is damaged
     */
    @Nullable
    private static CentralDirectory walk(@NotNull final byte[] zip, final long start, final int entries) {
        final Set<String> names = new HashSet<>();
        final Set<String> links = new HashSet<>();
        long offset = start;
        for (int number = 0; number < entries; number++) {
            if (offset < 0 || offset + 46 > zip.length || int32(zip, (int) offset) != ENTRY_SIGNATURE) {
                return null;
            }
            final int at = (int) offset;
            final int madeBy = int16(zip, at + 4) >>> 8;
            final int nameLength = int16(zip, at + 28);
            final int extraLength = int16(zip, at + 30);
            final int commentLength = int16(zip, at + 32);
            final long attributes = int32(zip, at + 38) & 0xFFFFFFFFL;
            if (at + 46 + nameLength > zip.length) {
                return null;
            }
            final String name = new String(zip, at + 46, nameLength, StandardCharsets.UTF_8);
            names.add(name);
            if (madeBy == UNIX && ((attributes >>> 16) & TYPE_MASK) == SYMLINK) {
                links.add(name);
            }
            offset += 46L + nameLength + extraLength + commentLength;
        }
        return new CentralDirectory(names, links);
    }

    /**
     * Reads a little-endian 16-bit value.
     *
     * @param bytes the bytes
     * @param at    the position
     * @return the value, or 0 past the end
     */
    private static int int16(@NotNull final byte[] bytes, final int at) {
        if (at < 0 || at + 2 > bytes.length) {
            return 0;
        }
        return (bytes[at] & 0xFF) | (bytes[at + 1] & 0xFF) << 8;
    }

    /**
     * Reads a little-endian 32-bit value.
     *
     * @param bytes the bytes
     * @param at    the position
     * @return the value, or 0 past the end
     */
    private static int int32(@NotNull final byte[] bytes, final int at) {
        if (at < 0 || at + 4 > bytes.length) {
            return 0;
        }
        return (bytes[at] & 0xFF) | (bytes[at + 1] & 0xFF) << 8 | (bytes[at + 2] & 0xFF) << 16
                | (bytes[at + 3] & 0xFF) << 24;
    }

    /**
     * What the central directory of a ZIP file lists.
     *
     * @param names the names of all entries
     * @param links the names of the entries marked as symbolic links
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record CentralDirectory(@NotNull Set<String> names, @NotNull Set<String> links) {

        /**
         * Copies the sets.
         *
         * @throws NullPointerException if a set is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        CentralDirectory {
            names = Set.copyOf(names);
            links = Set.copyOf(links);
        }
    }

    /**
     * The limits an upload is read within.
     *
     * @param entries      the most entries, directories and left-out entries included
     * @param entryBytes   the most bytes of one file, and of one left-out entry, after decompression
     * @param totalBytes   the most bytes of all files together after decompression
     * @param skippedBytes the most bytes of all left-out entries together after decompression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Budget(int entries, long entryBytes, long totalBytes, long skippedBytes) {

        /**
         * Validates the limits.
         *
         * @throws IllegalArgumentException if a limit is not positive
         */
        @SuppressWarnings("RequireJavadocComplete")
        Budget {
            if (entries < 1 || entryBytes < 1 || totalBytes < 1 || skippedBytes < 1) {
                throw new IllegalArgumentException("Every limit of an upload must be positive");
            }
        }

        /**
         * Returns the budget of an upload whose files may each be as large as one file may be.
         *
         * <p>The other limits are {@value ForeignUpload#MAX_ENTRIES} entries, {@link ForeignUpload#MAX_TOTAL_BYTES}
         * for the files and {@link ForeignUpload#MAX_SKIPPED_BYTES} for what is left out.
         *
         * @param fileBytes the most bytes of one file
         * @return the budget
         * @throws IllegalArgumentException if {@code fileBytes} is not positive
         */
        @NotNull
        static Budget forFiles(final long fileBytes) {
            return new Budget(MAX_ENTRIES, fileBytes, MAX_TOTAL_BYTES, MAX_SKIPPED_BYTES);
        }

        /**
         * Returns a copy with another limit for the files together.
         *
         * @param bytes the most bytes of all files together
         * @return the copy
         * @throws IllegalArgumentException if {@code bytes} is not positive
         */
        @NotNull
        Budget withTotalBytes(final long bytes) {
            return new Budget(this.entries, this.entryBytes, bytes, this.skippedBytes);
        }
    }

    /**
     * An entry left out because it cannot be read as a file.
     *
     * @param path   the entry's path
     * @param reason why: {@value #LINK} for a symbolic link
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Skipped(@NotNull String path, @NotNull String reason) {

        /**
         * The reason of a symbolic link.
         */
        static final String LINK = "link";

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Skipped {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(reason, "reason");
        }
    }
}
