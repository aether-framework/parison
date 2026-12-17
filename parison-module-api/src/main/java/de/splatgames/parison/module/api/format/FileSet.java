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

package de.splatgames.parison.module.api.format;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The files one document becomes in an export format, by relative path, such as {@code en.yaml} and {@code de.yaml}.
 *
 * <p>A {@link DocumentFormat} writes a document into a file set and may read one back. Paths are relative to the
 * place the host chooses for the document in an archive or export, so a format never decides where its files end up,
 * only how they are named and laid out below that place.
 *
 * <p>In a project archive that place follows the project's folder tree. A set of several files lands below a
 * directory named after the document, {@code <folders>/<document name>/en.yaml}. A set of exactly one file becomes
 * {@code <folders>/<document name>.<extension>}: only the extension of its last segment is kept, so its own name and
 * any directories above it are not. A format whose file names carry meaning, such as one file per language, therefore
 * keeps that meaning only while it writes more than one file.
 *
 * <h2>Paths</h2>
 * A path is one or more segments separated by {@code /}. A segment consists of ASCII letters, digits, {@code .},
 * {@code _} and {@code -}, is not {@code .} or {@code ..}, and the whole path has at most {@value #MAX_PATH_LENGTH}
 * characters. These rules keep every path safe to extract on every operating system and impossible to point outside
 * its place. Two paths that differ only in letter case are rejected too, because they collide on case-insensitive
 * file systems.
 *
 * <h2>Order and equality</h2>
 * Files keep the order they were added in, so a format that writes in a fixed order produces the same archive on
 * every run. Two file sets are equal when they hold the same paths in the same order with the same bytes.
 *
 * <p>Instances are immutable and thread-safe; their byte arrays are copied in and out.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentFormat
 */
public final class FileSet {

    /**
     * The maximum number of characters of a path.
     */
    public static final int MAX_PATH_LENGTH = 255;

    /**
     * The empty file set.
     */
    private static final FileSet EMPTY = new FileSet(new LinkedHashMap<>());

    /**
     * The file contents by path, in insertion order; never exposed.
     */
    @NotNull
    private final Map<String, byte[]> files;

    /**
     * Creates a file set from checked, already copied entries.
     *
     * @param files the entries in insertion order, a {@link LinkedHashMap}; owned by the new instance
     */
    private FileSet(@NotNull final Map<String, byte[]> files) {
        this.files = files;
    }

    /**
     * Returns the empty file set.
     *
     * @return a file set without files
     */
    @NotNull
    public static FileSet empty() {
        return EMPTY;
    }

    /**
     * Returns a new builder.
     *
     * @return an empty builder
     */
    @NotNull
    @Contract("-> new")
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Returns the paths in insertion order.
     *
     * @return the paths
     */
    @NotNull
    @Unmodifiable
    public List<String> paths() {
        return List.copyOf(this.files.keySet());
    }

    /**
     * Tells whether the set holds a file at the path.
     *
     * @param path the path
     * @return {@code true} if a file exists at {@code path}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    public boolean contains(@NotNull final String path) {
        return this.files.containsKey(Objects.requireNonNull(path, "path"));
    }

    /**
     * Returns a copy of the bytes of a file.
     *
     * @param path the path
     * @return the bytes, or {@code null} if there is no file at {@code path}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    public byte[] bytes(@NotNull final String path) {
        final byte[] content = this.files.get(Objects.requireNonNull(path, "path"));
        return content == null ? null : content.clone();
    }

    /**
     * Returns the content of a file decoded as UTF-8.
     *
     * <p>Malformed UTF-8 is replaced by U+FFFD rather than rejected; a format that must reject it decodes
     * {@link #bytes(String)} itself.
     *
     * @param path the path
     * @return the text, or {@code null} if there is no file at {@code path}
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @Nullable
    public String text(@NotNull final String path) {
        final byte[] content = this.files.get(Objects.requireNonNull(path, "path"));
        return content == null ? null : new String(content, StandardCharsets.UTF_8);
    }

    /**
     * Returns the number of files.
     *
     * @return the number of files
     */
    public int size() {
        return this.files.size();
    }

    /**
     * Returns the number of bytes of all files together, without copying them.
     *
     * @return the sum of the files' lengths
     */
    public long byteCount() {
        long count = 0;
        for (final byte[] content : this.files.values()) {
            count += content.length;
        }
        return count;
    }

    /**
     * Compares paths, order and bytes.
     *
     * @param other the object to compare with
     * @return {@code true} if {@code other} is a file set with the same paths in the same order and the same bytes
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof final FileSet that) || this.files.size() != that.files.size()) {
            return false;
        }
        final List<String> paths = this.paths();
        if (!paths.equals(that.paths())) {
            return false;
        }
        for (final String path : paths) {
            if (!Arrays.equals(this.files.get(path), that.files.get(path))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Hashes paths and bytes, consistent with {@link #equals(Object)}.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        int hash = 1;
        for (final Map.Entry<String, byte[]> file : this.files.entrySet()) {
            hash = 31 * hash + file.getKey().hashCode();
            hash = 31 * hash + Arrays.hashCode(file.getValue());
        }
        return hash;
    }

    /**
     * Lists the paths with their sizes, never the contents.
     *
     * @return for example {@code FileSet[en.yaml (12 bytes), de.yaml (14 bytes)]}
     */
    @NotNull
    @Override
    public String toString() {
        final StringBuilder text = new StringBuilder("FileSet[");
        boolean first = true;
        for (final Map.Entry<String, byte[]> file : this.files.entrySet()) {
            if (!first) {
                text.append(", ");
            }
            first = false;
            text.append(file.getKey()).append(" (").append(file.getValue().length).append(" bytes)");
        }
        return text.append(']').toString();
    }

    /**
     * Finds the first violation of the path rules described on {@link FileSet}.
     *
     * @param path the path to check
     * @return a description of the violation, or {@code null} if the path is valid
     */
    @Nullable
    static String pathProblem(@NotNull final String path) {
        if (path.isEmpty()) {
            return "the path is empty";
        }
        if (path.length() > MAX_PATH_LENGTH) {
            return "the path is " + path.length() + " characters long, the maximum is " + MAX_PATH_LENGTH;
        }
        for (final String segment : path.split("/", -1)) {
            if (segment.isEmpty()) {
                return "the path has an empty segment; do not start, end or double a '/'";
            }
            if (segment.equals(".") || segment.equals("..")) {
                return "the path has a '" + segment + "' segment";
            }
            for (int index = 0; index < segment.length(); index++) {
                final char character = segment.charAt(index);
                final boolean allowed = (character >= 'a' && character <= 'z') || (character >= 'A' && character <= 'Z')
                        || (character >= '0' && character <= '9') || character == '.' || character == '_'
                        || character == '-';
                if (!allowed) {
                    return "the path contains '" + character + "'; use ASCII letters, digits, '.', '_', '-' and '/'";
                }
            }
        }
        return null;
    }

    /**
     * Collects the files of a new {@link FileSet}.
     *
     * <p>A builder is confined to one thread. Building does not reset it: further files can be added after
     * {@link #build()}, and a later build returns a larger set without changing the earlier one.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Builder {

        /**
         * The collected files in insertion order.
         */
        @NotNull
        private final Map<String, byte[]> files = new LinkedHashMap<>();

        /**
         * The lower-case form of every collected path, to detect paths that differ only in case.
         */
        @NotNull
        private final Map<String, String> lowerCasePaths = new LinkedHashMap<>();

        /**
         * Creates an empty builder; use {@link FileSet#builder()}.
         */
        private Builder() {
        }

        /**
         * Adds a file with the given bytes.
         *
         * @param path    the path, following the rules described on {@link FileSet}
         * @param content the bytes; copied
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the path breaks the rules, or the builder already holds the path or
         *                                  one that differs only in letter case
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder add(@NotNull final String path, @NotNull final byte[] content) {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(content, "content");
            final String problem = pathProblem(path);
            if (problem != null) {
                throw new IllegalArgumentException("Invalid path \"" + path + "\": " + problem);
            }
            final String lowerCase = path.toLowerCase(Locale.ROOT);
            final String existing = this.lowerCasePaths.putIfAbsent(lowerCase, path);
            if (existing != null) {
                throw new IllegalArgumentException(existing.equals(path)
                        ? "The path \"" + path + "\" is added twice"
                        : "The paths \"" + existing + "\" and \"" + path + "\" differ only in letter case");
            }
            this.files.put(path, content.clone());
            return this;
        }

        /**
         * Adds a text file, encoded as UTF-8 without a byte order mark.
         *
         * @param path the path, following the rules described on {@link FileSet}
         * @param text the content
         * @return this builder
         * @throws NullPointerException if an argument is {@code null}
         * @throws IllegalArgumentException if the path breaks the rules or is already taken
         */
        @NotNull
        @Contract("_, _ -> this")
        public Builder text(@NotNull final String path, @NotNull final String text) {
            return this.add(path, Objects.requireNonNull(text, "text").getBytes(StandardCharsets.UTF_8));
        }

        /**
         * Builds the file set from the files added so far.
         *
         * @return the file set
         */
        @NotNull
        @CheckReturnValue
        public FileSet build() {
            if (this.files.isEmpty()) {
                return EMPTY;
            }
            final Map<String, byte[]> copy = new LinkedHashMap<>();
            for (final Map.Entry<String, byte[]> file : this.files.entrySet()) {
                copy.put(file.getKey(), file.getValue().clone());
            }
            return new FileSet(copy);
        }

        /**
         * Lists the collected paths, for debugging.
         *
         * @return for example {@code FileSet.Builder[en.yaml, de.yaml]}
         */
        @NotNull
        @Override
        public String toString() {
            return "FileSet.Builder" + Collections.unmodifiableSet(this.files.keySet());
        }
    }
}
