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
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Reads the entries of an uploaded archive within a {@link Budget}, so a malicious archive cannot exhaust the server.
 *
 * <p>The archive is read from a temporary file, and every entry kept is unpacked into a temporary file of its own;
 * nothing of an entry is held in memory beyond a copy buffer. The budget bounds the number of entries, the size of
 * one entry after decompression, the size of the entries kept, and the size of all entries decompressed, kept or not,
 * so a small archive that inflates to much more is refused while it is read, before it fills the disk or keeps a
 * thread busy. Entries that are not kept are counted, never written. Entry names must be relative paths without
 * {@code ..} segments, backslashes or empty segments, and appear once. The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ArchiveReader {

    /**
     * The most entries of an archive.
     */
    static final int MAX_ENTRIES = 10_000;

    /**
     * The most bytes of the entries kept, after decompression, unless a budget says otherwise: 2 GiB.
     */
    static final long MAX_KEPT_BYTES = 2L << 30;

    /**
     * The most bytes of all entries after decompression, kept or not, unless a budget says otherwise: 4 GiB.
     */
    static final long MAX_TOTAL_BYTES = 4L << 30;

    /**
     * The size of the buffer that counts the bytes of entries that are not kept.
     */
    private static final int SKIP_BUFFER = 64 * 1024;

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ArchiveReader() {
    }

    /**
     * Reads the entries an import needs.
     *
     * @param archive   the archive
     * @param wanted    selects the entries to keep by name; others are checked and skipped
     * @param budget    the limits
     * @param temporary creates the files the kept entries are unpacked into
     * @return the kept entries by name, in archive order; the caller closes them
     * @throws ApiException with status 422 if the archive is not a ZIP, breaks a limit or has an unsafe or repeated
     *                      entry name; every file unpacked so far is removed then
     */
    @NotNull
    static Entries read(@NotNull final TemporaryFile archive,
                        @NotNull final Predicate<String> wanted,
                        @NotNull final Budget budget,
                        @NotNull final TemporaryFiles temporary) {
        final Entries entries = new Entries();
        boolean done = false;
        try {
            read(archive, wanted, budget, temporary, entries);
            done = true;
            return entries;
        } finally {
            if (!done) {
                entries.close();
            }
        }
    }

    /**
     * Reads the entries an import needs into a collection the caller closes on failure.
     *
     * @param archive   the archive
     * @param wanted    selects the entries to keep
     * @param budget    the limits
     * @param temporary creates the files of the kept entries
     * @param entries   receives the kept entries
     * @throws ApiException with status 422 as {@link #read(TemporaryFile, Predicate, Budget, TemporaryFiles)} does
     */
    private static void read(@NotNull final TemporaryFile archive,
                             @NotNull final Predicate<String> wanted,
                             @NotNull final Budget budget,
                             @NotNull final TemporaryFiles temporary,
                             @NotNull final Entries entries) {
        final Set<String> seen = new HashSet<>();
        int count = 0;
        long kept = 0;
        long total = 0;
        try (ZipInputStream zip = new ZipInputStream(new BufferedInputStream(archive.open()))) {
            ZipEntry entry = zip.getNextEntry();
            while (entry != null) {
                count++;
                if (count > budget.entries()) {
                    throw ApiException.invalid("The archive has more than " + budget.entries() + " entries");
                }
                final String name = entry.getName();
                checkName(name);
                if (!seen.add(name)) {
                    throw ApiException.invalid("The archive has the entry " + name + " twice");
                }
                if (entry.isDirectory()) {
                    requireNoData(zip, name);
                } else {
                    final long size;
                    if (wanted.test(name)) {
                        final TemporaryFile file = temporary.copy(zip, budget.entryBytes());
                        entries.put(name, file);
                        size = file.size();
                        kept += size;
                        if (size <= budget.entryBytes() && kept > budget.keptBytes()) {
                            throw ApiException.invalid("The archive holds more than " + budget.keptBytes()
                                    + " bytes of project data after unpacking");
                        }
                    } else {
                        size = skip(zip, budget.entryBytes());
                    }
                    if (size > budget.entryBytes()) {
                        throw ApiException.invalid("The entry " + name + " is larger than " + budget.entryBytes()
                                + " bytes");
                    }
                    total += size;
                    if (total > budget.totalBytes()) {
                        throw ApiException.invalid("The archive is larger than " + budget.totalBytes()
                                + " bytes after unpacking");
                    }
                }
                entry = zip.getNextEntry();
            }
        } catch (final IOException exception) {
            throw ApiException.invalid("The archive is not a readable ZIP file: " + exception.getMessage());
        }
        if (count == 0) {
            throw ApiException.invalid("The archive is empty or not a ZIP file");
        }
    }

    /**
     * Refuses a directory entry that carries data.
     *
     * <p>A ZIP reader inflates whatever an entry holds when it moves to the next entry, so data hidden in a directory
     * entry would be inflated without being counted against any budget. At most one buffer of it is read here.
     *
     * @param zip  the archive, at the start of the entry's data
     * @param name the entry's name
     * @throws ApiException with status 422 if the entry has data
     * @throws IOException  if the archive cannot be read
     */
    static void requireNoData(@NotNull final InputStream zip, @NotNull final String name) throws IOException {
        if (zip.read() >= 0) {
            throw ApiException.invalid("The directory entry " + name + " carries data; a directory has none");
        }
    }

    /**
     * Reads past the current entry without keeping it.
     *
     * @param zip  the archive, at the start of an entry's bytes
     * @param most the most bytes an entry may have
     * @return how many bytes the entry has, at most one buffer more than {@code most}
     * @throws IOException if the archive cannot be read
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
     * Checks that an entry name is a safe relative path.
     *
     * @param name the entry name
     * @throws ApiException with status 422 if the name is absolute, has {@code ..}, a backslash or an empty segment
     */
    private static void checkName(@NotNull final String name) {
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
            throw ApiException.invalid("The archive has an unsafe entry name: " + name);
        }
    }

    /**
     * The limits an archive is read within.
     *
     * @param entries    the most entries, directories included
     * @param entryBytes the most bytes of one entry after decompression
     * @param keptBytes  the most bytes of the entries kept, together after decompression
     * @param totalBytes the most bytes of all entries, together after decompression
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Budget(int entries, long entryBytes, long keptBytes, long totalBytes) {

        /**
         * Validates the limits.
         *
         * @throws IllegalArgumentException if a limit is not positive
         */
        @SuppressWarnings("RequireJavadocComplete")
        Budget {
            if (entries < 1 || entryBytes < 1 || keptBytes < 1 || totalBytes < 1) {
                throw new IllegalArgumentException("Every limit of an archive must be positive");
            }
        }

        /**
         * Returns the budget of an import whose entries may each be as large as a file.
         *
         * <p>An archive's entries become documents and files, so one entry may be as large as one file may be; the
         * other limits are {@value ArchiveReader#MAX_ENTRIES} entries, {@link ArchiveReader#MAX_KEPT_BYTES} kept
         * and {@link ArchiveReader#MAX_TOTAL_BYTES} in all.
         *
         * @param fileBytes the most bytes of one file
         * @return the budget
         * @throws IllegalArgumentException if {@code fileBytes} is not positive
         */
        @NotNull
        static Budget forFiles(final long fileBytes) {
            return new Budget(MAX_ENTRIES, fileBytes, MAX_KEPT_BYTES, MAX_TOTAL_BYTES);
        }
    }

    /**
     * The entries of an archive that were kept, each unpacked into a temporary file.
     *
     * <p>Closing removes every file; it is idempotent. Instances are confined to the thread of one import.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Entries implements AutoCloseable {

        /**
         * The files by entry name, in archive order.
         */
        @NotNull
        private final Map<String, TemporaryFile> files = new LinkedHashMap<>();

        /**
         * Creates an empty collection.
         */
        Entries() {
        }

        /**
         * Adds an entry.
         *
         * @param name the entry name
         * @param file the unpacked entry, owned by the collection from now on
         */
        void put(@NotNull final String name, @NotNull final TemporaryFile file) {
            final TemporaryFile replaced = this.files.put(Objects.requireNonNull(name, "name"),
                    Objects.requireNonNull(file, "file"));
            if (replaced != null) {
                replaced.close();
            }
        }

        /**
         * Returns an entry.
         *
         * @param name the entry name
         * @return the unpacked entry, or {@code null} if the archive has no such entry or it was not kept
         */
        @Nullable
        TemporaryFile get(@NotNull final String name) {
            return this.files.get(name);
        }

        /**
         * Returns the kept entries.
         *
         * @return the unpacked entries by name, in archive order
         */
        @NotNull
        @Unmodifiable
        Map<String, TemporaryFile> files() {
            return Collections.unmodifiableMap(this.files);
        }

        /**
         * Removes every unpacked entry.
         */
        @Override
        public void close() {
            this.files.values().forEach(TemporaryFile::close);
        }

        /**
         * Describes the collection.
         *
         * @return the number of entries
         */
        @NotNull
        @Override
        public String toString() {
            return "Entries[" + this.files.size() + "]";
        }
    }
}
