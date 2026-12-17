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

package de.splatgames.parison.map.tiled;

import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectPaths;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What reading or writing one Tiled file knows besides the file: the project's files and documents, and the format
 * version.
 *
 * <p>Paths turn into references when a file is read, and references into paths when it is written. A path is written
 * back as the file wrote it whenever the reference still names the same place, so letter case, {@code ./} and other
 * spellings Tiled accepts survive; a reference to a file that moved writes its new path, and one that names nothing
 * the person may see writes the path it was read with.
 *
 * <p>Instances are immutable and belong to one call of a format.
 *
 * @param context the project's files and documents, from the place of the file
 * @param version the TMX or TSX format version the file is read or written in
 * @param cells   the cells the file may still decode
 * @param tmxIds  the Tiled ids of the map's objects by stable id, for writing {@code object} properties; empty while
 *                reading and for files without objects
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Io(@NotNull FormatContext context,
                 @NotNull String version,
                 @NotNull CellBudget cells,
                 @NotNull @Unmodifiable Map<String, Integer> tmxIds) {

    /**
     * A directory deep enough to resolve any relative path Tiled writes against, to compare two paths.
     */
    @NotNull
    private static final String DEEP = "a/b/c/d/e/f/g/h/i/j/k/l/m/n/o/p/q/r/s/t/u/v/w/x";

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Io {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(version, "version");
        Objects.requireNonNull(cells, "cells");
        tmxIds = Map.copyOf(tmxIds);
    }

    /**
     * Returns the context of one call of a format, with a fresh budget of cells for its file.
     *
     * @param context the project's files and documents
     * @param version the format version
     * @return the context
     */
    @NotNull
    static Io of(@NotNull final FormatContext context, @NotNull final String version) {
        return new Io(context, version, new CellBudget(context.decoding()), Map.of());
    }

    /**
     * Returns the same context for another format version.
     *
     * @param newVersion the version
     * @return the copy
     */
    @NotNull
    public Io withVersion(@NotNull final String newVersion) {
        return new Io(this.context, newVersion, this.cells, this.tmxIds);
    }

    /**
     * Returns the context with the Tiled ids of a map's objects, for writing its {@code object} properties.
     *
     * @param ids the Tiled ids by stable id
     * @return the context
     */
    @NotNull
    public Io withTmxIds(@NotNull final Map<String, Integer> ids) {
        return new Io(this.context, this.version, this.cells, ids);
    }

    /**
     * Returns the file a path names.
     *
     * @param path the path as written, relative to the file
     * @return the file, a pending file for a place in the project where none lies yet, or empty
     */
    @NotNull
    public Optional<AssetRef> asset(@NotNull final String path) {
        return path.isEmpty() ? Optional.empty() : this.context.assets().byPath(path);
    }

    /**
     * Returns the document a path names.
     *
     * @param path the path as written, relative to the file
     * @return the document, or empty
     */
    @NotNull
    public Optional<DocumentRef> document(@NotNull final String path) {
        return path.isEmpty() ? Optional.empty() : this.context.documents().byPath(path).map(DocumentRef::of);
    }

    /**
     * Returns the path to write for a file.
     *
     * @param file   the file, if the value names one
     * @param source the path the value was read with
     * @return the path to the file where it lies now, or {@code source}
     */
    @NotNull
    public String assetPath(@NotNull final Optional<AssetRef> file, @NotNull final String source) {
        return file.flatMap(ref -> this.context.assets().relativePath(ref)).map(path -> spelled(path, source))
                .orElse(source);
    }

    /**
     * Returns the path to write for a document.
     *
     * @param document the document, if the value names one
     * @param source   the path the value was read with
     * @return the path to the document's file in the export, or {@code source}
     */
    @NotNull
    public String documentPath(@NotNull final Optional<DocumentRef> document, @NotNull final String source) {
        return document.flatMap(ref -> this.context.documents().relativePath(ref.id()))
                .map(path -> spelled(path, source)).orElse(source);
    }

    /**
     * Returns the path a file wrote when it names the same place as a computed one, else the computed one.
     *
     * @param computed the path to the place now
     * @param source   the path as the file wrote it
     * @return {@code source} if both name the same place, else {@code computed}
     */
    @NotNull
    private static String spelled(@NotNull final String computed, @NotNull final String source) {
        if (computed.equals(source)) {
            return source;
        }
        final Optional<String> left = ProjectPaths.resolve(DEEP, computed);
        final Optional<String> right = ProjectPaths.resolve(DEEP, source);
        return left.isPresent() && right.isPresent()
                && ProjectPaths.key(left.get()).equals(ProjectPaths.key(right.get())) ? source : computed;
    }
}
