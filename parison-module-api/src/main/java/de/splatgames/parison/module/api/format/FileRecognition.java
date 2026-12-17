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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.Predicate;
import org.jetbrains.annotations.CheckReturnValue;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Range;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Which files a format can read as a new document, so Parison can bring a team's existing files into a project.
 *
 * <p>When someone imports a directory layout that was not exported by Parison, such as a game repository's
 * {@code localization/} and {@code levels/} directories, Parison asks every format of the modules installed on the
 * server whether it recognizes each file and each directory. A format declares what it recognizes with
 * {@link DocumentFormat#recognition()}; what it recognizes becomes a document of the format's type, read with
 * {@link DocumentFormat#readNew(FileSet, Object)}. The person sees the result before anything is created: which
 * module takes each file, and where several claim the same file, they choose.
 *
 * <h2>Two kinds, after the format's shape</h2>
 * <ul>
 *   <li>A format of the shape {@link ExportShape#file(String)} recognizes single files, by
 *       {@linkplain #extensions(String, String...) extension}. Parison hands the recognized file to the format at the
 *       format's declared path, so a format reads {@code translations.csv} whether the file was called
 *       {@code Signposts.csv} or {@code ui.csv}; the document is named after the file, without its extension.</li>
 *   <li>A format of the shape {@link ExportShape#directory()} recognizes whole directories,
 *       {@linkplain #directoryOf(Predicate) by the paths of the files in them}: a directory is the format's when it
 *       holds at least one file and every file below it passes. Parison hands the files to the format at their paths
 *       below the directory; the document is named after the directory. Directories are tried from the top down, and
 *       the files of a recognized directory are not tried on their own.</li>
 * </ul>
 * Either kind can also {@linkplain #sniff(int, Predicate) look into} the files, at most the first
 * {@value #MAX_SNIFF_BYTES} bytes of each, to tell its files from others with the same extension; a recognition that
 * sniffs claims only the files whose head passes. Parison never asks a format that is not
 * {@linkplain DocumentFormat#canRead() readable}, and the module declaration check rejects a recognition on such a
 * format, or one whose kind does not fit the format's shape.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=fileRecognition :
 * @NotNull
 * @Override
 * public Optional<FileRecognition> recognition() {
 *     return Optional.of(FileRecognition.extensions("txt")
 *             .sniff(head -> head.firstLine().matches("\\S+ \\S+( .*)?")));
 * }
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Extensions are compared without regard to letter case; {@code csv} recognizes {@code Signposts.CSV}. An
 *       extension may have several parts, {@code cast.json} recognizes {@code harbor.cast.json} but not
 *       {@code harbor.json}. A file named only by its extension, such as {@code .csv}, is not recognized.</li>
 *   <li>The predicates are called from any thread and must be stateless and quick. A predicate that throws counts as
 *       "not recognized", so a sniff that trips over an unexpected file never breaks an import.</li>
 *   <li>Recognizing is a guess, reading decides: a recognized file that {@link DocumentFormat#readNew(FileSet, Object)}
 *       rejects stops the import with the format's message, before anything is created.</li>
 * </ul>
 *
 * <p>Instances are immutable and thread-safe; {@link #sniff(int, Predicate)} returns a new instance.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentFormat#recognition()
 * @see FileHead
 */
public final class FileRecognition {

    /**
     * The most bytes of each file a sniff may look at.
     */
    public static final int MAX_SNIFF_BYTES = 65_536;

    /**
     * The bytes of each file a sniff looks at unless it asks for another number.
     */
    public static final int DEFAULT_SNIFF_BYTES = 4_096;

    /**
     * The most characters of one extension.
     */
    private static final int MAX_EXTENSION_LENGTH = 32;

    /**
     * Whether the recognition is of directories.
     */
    private final boolean directory;

    /**
     * The extensions of single files, lower case, without the leading dot; empty for directories.
     */
    @NotNull
    @Unmodifiable
    private final List<String> extensions;

    /**
     * The test of each file's path inside a directory, or {@code null} for single files.
     */
    @Nullable
    private final Predicate<? super String> member;

    /**
     * How many bytes of each file the sniff sees; 0 without a sniff.
     */
    private final int budget;

    /**
     * The test of each file's head, or {@code null} without a sniff.
     */
    @Nullable
    private final Predicate<? super FileHead> sniff;

    /**
     * Creates a recognition from checked parts.
     *
     * @param directory  whether it recognizes directories
     * @param extensions the extensions, for single files
     * @param member     the test of member paths, for directories
     * @param budget     the bytes the sniff sees
     * @param sniff      the sniff, or {@code null}
     */
    private FileRecognition(final boolean directory,
                            @NotNull final List<String> extensions,
                            @Nullable final Predicate<? super String> member,
                            final int budget,
                            @Nullable final Predicate<? super FileHead> sniff) {
        this.directory = directory;
        this.extensions = extensions;
        this.member = member;
        this.budget = budget;
        this.sniff = sniff;
    }

    /**
     * Recognizes single files by their extensions.
     *
     * @param first the first extension, without the leading dot, for example {@code csv} or {@code cast.json}
     * @param more  further extensions
     * @return the recognition, without a sniff
     * @throws NullPointerException     if an argument or an extension is {@code null}
     * @throws IllegalArgumentException if an extension is not one or more parts of ASCII letters and digits, with
     *                                  single hyphens inside a part, separated by single dots, such as
     *                                  {@code tiled-project}, is longer than 32 characters, or is given twice
     */
    @NotNull
    @Contract("_, _ -> new")
    public static FileRecognition extensions(@NotNull final String first, @NotNull final String... more) {
        Objects.requireNonNull(first, "first");
        Objects.requireNonNull(more, "more");
        final List<String> all = new ArrayList<>();
        all.add(first);
        for (final String extension : more) {
            all.add(Objects.requireNonNull(extension, "extension"));
        }
        final List<String> checked = new ArrayList<>();
        for (final String extension : all) {
            if (!isValidExtension(extension)) {
                throw new IllegalArgumentException("Invalid extension \"" + extension + "\"; use ASCII letters and "
                        + "digits, single hyphens inside a part, parts separated by single dots, without the leading "
                        + "dot, at most " + MAX_EXTENSION_LENGTH + " characters, for example csv, cast.json or "
                        + "tiled-project");
            }
            final String lowerCase = extension.toLowerCase(Locale.ROOT);
            if (checked.contains(lowerCase)) {
                throw new IllegalArgumentException("The extension " + extension + " is given twice");
            }
            checked.add(lowerCase);
        }
        return new FileRecognition(false, List.copyOf(checked), null, 0, null);
    }

    /**
     * Recognizes directories whose files all have paths the test accepts.
     *
     * @param member tests the path of each file below the directory, relative to it, such as {@code de.yaml} or
     *               {@code sprites/hero.png}
     * @return the recognition, without a sniff
     * @throws NullPointerException if {@code member} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static FileRecognition directoryOf(@NotNull final Predicate<? super String> member) {
        return new FileRecognition(true, List.of(), Objects.requireNonNull(member, "member"), 0, null);
    }

    /**
     * Returns this recognition with a sniff that sees the first {@value #DEFAULT_SNIFF_BYTES} bytes of each file.
     *
     * @param test tells from a file's head whether the file is the format's
     * @return a new recognition; a sniff declared before is replaced
     * @throws NullPointerException if {@code test} is {@code null}
     */
    @NotNull
    @CheckReturnValue
    public FileRecognition sniff(@NotNull final Predicate<? super FileHead> test) {
        return this.sniff(DEFAULT_SNIFF_BYTES, test);
    }

    /**
     * Returns this recognition with a sniff that sees the first bytes of each file.
     *
     * @param bytes how many bytes of each file the sniff sees, from 1 to {@value #MAX_SNIFF_BYTES}
     * @param test  tells from a file's head whether the file is the format's
     * @return a new recognition; a sniff declared before is replaced
     * @throws NullPointerException     if {@code test} is {@code null}
     * @throws IllegalArgumentException if {@code bytes} is out of range
     */
    @NotNull
    @CheckReturnValue
    public FileRecognition sniff(@Range(from = 1, to = MAX_SNIFF_BYTES) final int bytes,
                                 @NotNull final Predicate<? super FileHead> test) {
        Objects.requireNonNull(test, "test");
        if (bytes < 1 || bytes > MAX_SNIFF_BYTES) {
            throw new IllegalArgumentException("A sniff sees from 1 to " + MAX_SNIFF_BYTES + " bytes, not " + bytes);
        }
        return new FileRecognition(this.directory, this.extensions, this.member, bytes, test);
    }

    /**
     * Tells whether the recognition is of directories.
     *
     * @return {@code true} for {@link #directoryOf(Predicate)}, {@code false} for {@link #extensions(String,
     *         String...)}
     */
    public boolean isDirectory() {
        return this.directory;
    }

    /**
     * Returns the extensions of single files.
     *
     * @return the extensions in lower case, without the leading dot, in declaration order; empty for directories
     */
    @NotNull
    @Unmodifiable
    public List<String> extensions() {
        return this.extensions;
    }

    /**
     * Returns how many bytes of each file the sniff sees.
     *
     * @return the budget, or 0 if the recognition does not sniff
     */
    public int sniffBytes() {
        return this.budget;
    }

    /**
     * Tells whether a single file is the format's.
     *
     * <p>The file's name must end in one of the {@linkplain #extensions() extensions}, after at least one other
     * character, and its head must pass the sniff if there is one. Parison calls this with a head of
     * {@link #sniffBytes()} bytes; a longer head is fine.
     *
     * @param file the head of the file, its path as found
     * @return {@code true} if the format recognizes the file; always {@code false} for a recognition of directories
     * @throws NullPointerException if {@code file} is {@code null}
     */
    public boolean matches(@NotNull final FileHead file) {
        Objects.requireNonNull(file, "file");
        if (this.directory) {
            return false;
        }
        final String name = file.name().toLowerCase(Locale.ROOT);
        final boolean named = this.extensions.stream().anyMatch(extension -> name.length() > extension.length() + 1
                && name.endsWith("." + extension));
        return named && this.sniffs(file);
    }

    /**
     * Tells whether a directory is the format's.
     *
     * <p>The directory must hold at least one file, and every file's path, relative to the directory, must pass the
     * member test and its head the sniff if there is one.
     *
     * @param files the heads of every file below the directory, their paths relative to it
     * @return {@code true} if the format recognizes the directory; always {@code false} for a recognition of single
     *         files
     * @throws NullPointerException if {@code files} or one of its elements is {@code null}
     */
    public boolean matches(@NotNull final List<FileHead> files) {
        Objects.requireNonNull(files, "files");
        if (!this.directory || files.isEmpty()) {
            return false;
        }
        for (final FileHead file : files) {
            Objects.requireNonNull(file, "file");
            if (!this.accepts(file.path()) || !this.sniffs(file)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Describes the recognition.
     *
     * @return for example {@code FileRecognition[extensions csv, sniff 4096 bytes]}
     */
    @NotNull
    @Override
    public String toString() {
        final String kind = this.directory ? "directory" : "extensions " + String.join(", ", this.extensions);
        return "FileRecognition[" + kind + (this.sniff == null ? "" : ", sniff " + this.budget + " bytes") + "]";
    }

    /**
     * Runs the member test, taking an exception for "no".
     *
     * @param path the path below the directory
     * @return whether the test accepts it
     */
    private boolean accepts(@NotNull final String path) {
        try {
            return Objects.requireNonNull(this.member).test(path);
        } catch (final RuntimeException exception) {
            return false;
        }
    }

    /**
     * Runs the sniff, taking an exception for "no".
     *
     * @param file the head
     * @return whether the head passes; {@code true} without a sniff
     */
    private boolean sniffs(@NotNull final FileHead file) {
        if (this.sniff == null) {
            return true;
        }
        try {
            return this.sniff.test(file);
        } catch (final RuntimeException exception) {
            return false;
        }
    }

    /**
     * Tells whether a text is a valid extension.
     *
     * @param extension the text
     * @return {@code true} for parts of ASCII letters and digits, with single hyphens inside a part, separated by
     *         single dots, at most 32 characters
     */
    private static boolean isValidExtension(@NotNull final String extension) {
        if (extension.isEmpty() || extension.length() > MAX_EXTENSION_LENGTH) {
            return false;
        }
        for (final String part : extension.split("\\.", -1)) {
            if (part.isEmpty()) {
                return false;
            }
            for (int index = 0; index < part.length(); index++) {
                final char character = part.charAt(index);
                final boolean hyphen = character == '-' && index > 0 && index < part.length() - 1
                        && part.charAt(index - 1) != '-';
                if (!hyphen && !((character >= 'a' && character <= 'z') || (character >= 'A' && character <= 'Z')
                        || (character >= '0' && character <= '9'))) {
                    return false;
                }
            }
        }
        return true;
    }
}
