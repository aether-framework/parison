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

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The shape a format's files always take: exactly one file, or a directory of files.
 *
 * <p>A {@link DocumentFormat} declares its shape with {@link DocumentFormat#shape()}. Parison places a document by its
 * format's shape, never by how many files one particular document happens to write, so a document keeps its exported
 * path whatever its content becomes, and a team that commits its exports to version control sees an edit as an edit,
 * not as one file deleted and another one added:
 * <ul>
 *   <li>{@link #file(String)}: the format always writes exactly one file, at the declared path. In a project archive
 *       the document becomes {@code <folders>/<document name>.<extension>}, the extension taken from the declared
 *       path; {@code translations.csv} gives {@code Signposts.csv}.</li>
 *   <li>{@link #directory()}: the format writes any number of files, at its own paths below a directory named after
 *       the document, {@code <folders>/<document name>/en.yaml}. A format whose files follow the content, such as one
 *       file per language, is a directory even when a document has only one language. A document that writes no
 *       file at all still gets its directory, as an empty directory entry.</li>
 * </ul>
 * Parison {@linkplain #problemWith(FileSet) checks} the files against the shape every time it exports; a format whose
 * files do not match fails the export with a message naming the format and what it wrote.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=exportShape :
 * @NotNull
 * @Override
 * public ExportShape shape() {
 *     return ExportShape.file("spawns.txt");
 * }
 * }
 *
 * <p>Instances are immutable and thread-safe. Two shapes are equal when they are of the same kind and, for a file,
 * declare the same path.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentFormat#shape()
 */
public final class ExportShape {

    /**
     * The shape of formats that write a directory of files.
     */
    @NotNull
    private static final ExportShape DIRECTORY = new ExportShape(null);

    /**
     * The most file paths a {@link #problemWith(FileSet)} message lists.
     */
    private static final int LISTED_PATHS = 5;

    /**
     * The path of the one file, or {@code null} for a directory.
     */
    @Nullable
    private final String file;

    /**
     * Creates a shape.
     *
     * @param file the path of the one file, already checked, or {@code null} for a directory
     */
    private ExportShape(@Nullable final String file) {
        this.file = file;
    }

    /**
     * Returns the shape of a format that always writes exactly one file, at the given path.
     *
     * <p>The path follows the path rules of {@link FileSet}. It is the path the format writes, and the path at which
     * it finds its file when Parison {@linkplain DocumentFormat#read(FileSet, Object) reads} one, whatever the file
     * was called where it came from. Only its extension, the part of its last segment from the last dot on, shows in
     * an archive; a path without one gives a document file without an extension.
     *
     * @param path the path of the file, for example {@code translations.csv}
     * @return the shape
     * @throws NullPointerException     if {@code path} is {@code null}
     * @throws IllegalArgumentException if the path breaks the path rules of {@link FileSet}
     */
    @NotNull
    @Contract("_ -> new")
    public static ExportShape file(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final String problem = FileSet.pathProblem(path);
        if (problem != null) {
            throw new IllegalArgumentException("Invalid path \"" + path + "\" of a one-file format: " + problem);
        }
        return new ExportShape(path);
    }

    /**
     * Returns the shape of a format that writes a directory of files.
     *
     * @return the shape
     */
    @NotNull
    public static ExportShape directory() {
        return DIRECTORY;
    }

    /**
     * Tells whether the format writes exactly one file.
     *
     * @return {@code true} for {@link #file(String)}, {@code false} for {@link #directory()}
     */
    public boolean isFile() {
        return this.file != null;
    }

    /**
     * Returns the path of the one file.
     *
     * @return the declared path, or empty for a directory
     */
    @NotNull
    public Optional<String> path() {
        return Optional.ofNullable(this.file);
    }

    /**
     * Returns the extension the one file gives a document in an archive.
     *
     * @return the extension with its dot, {@code .csv} for {@code data/translations.csv}; empty for a directory and
     *         for a file name without a dot after its first character
     */
    @NotNull
    public String extension() {
        if (this.file == null) {
            return "";
        }
        final String name = this.file.substring(this.file.lastIndexOf('/') + 1);
        final int dot = name.lastIndexOf('.');
        return dot <= 0 ? "" : name.substring(dot);
    }

    /**
     * Checks the files a format wrote against the shape.
     *
     * <p>A {@link #file(String)} shape needs exactly one file, at its path; a {@link #directory()} takes any files.
     *
     * @param files the files the format wrote
     * @return what is wrong, as the end of a sentence such as {@code wrote 2 files (en.yaml, de.yaml), but declares
     *         one file, translations.csv}; or {@code null} if the files match
     * @throws NullPointerException if {@code files} is {@code null}
     */
    @Nullable
    public String problemWith(@NotNull final FileSet files) {
        Objects.requireNonNull(files, "files");
        if (this.file == null) {
            return null;
        }
        final List<String> paths = files.paths();
        if (paths.size() == 1 && paths.getFirst().equals(this.file)) {
            return null;
        }
        final String wrote;
        if (paths.isEmpty()) {
            wrote = "wrote no file";
        } else if (paths.size() == 1) {
            wrote = "wrote the file " + paths.getFirst();
        } else {
            wrote = "wrote " + paths.size() + " files (" + String.join(", ", paths.subList(0,
                    Math.min(paths.size(), LISTED_PATHS))) + (paths.size() > LISTED_PATHS ? ", ..." : "") + ")";
        }
        return wrote + ", but declares one file, " + this.file;
    }

    /**
     * Compares kind and path.
     *
     * @param other the object to compare with
     * @return {@code true} if {@code other} is a shape of the same kind with the same path
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return other instanceof final ExportShape that && Objects.equals(this.file, that.file);
    }

    /**
     * Hashes the path, consistent with {@link #equals(Object)}.
     *
     * @return the hash code
     */
    @Override
    public int hashCode() {
        return Objects.hashCode(this.file);
    }

    /**
     * Names the shape.
     *
     * @return {@code ExportShape.file(translations.csv)} or {@code ExportShape.directory()}
     */
    @NotNull
    @Override
    public String toString() {
        return this.file == null ? "ExportShape.directory()" : "ExportShape.file(" + this.file + ")";
    }
}
