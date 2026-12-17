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

import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * Links between documents as files name them: where another document's file lies relative to the file a format
 * writes, as a map names its tileset, and, while files are brought into a project, which new document a path names.
 *
 * <p>A format reaches it through {@link FormatContext#documents()}. Documents are named by their stable ids, which a
 * module keeps in its records as a {@link DocumentRef}, so an archive import that gives a document a new id points the
 * reference at it. Every answer is given for the person who exports or imports: a document the person does not see
 * behaves like one that does not exist. Paths start where those of {@link FormatAssets} start, at the format's own
 * place or at the file named by {@code from}.
 *
 * <h2>Writing</h2>
 * A document's path is the path of its first format in the export, the one its type's export settings name first: the
 * file of a one-file format, or the directory of a directory format. A document the export writes in no format, such
 * as a type exported as Parison's data only, has no path.
 * {@snippet lang=java id=linksWrite :
 * final String tileset = content.tileset().flatMap(ref -> context.documents().relativePath(ref.id()))
 *         .orElse(content.tilesetPath());
 * }
 *
 * <h2>Reading</h2>
 * While files are brought into a project, every document of the upload gets its id before any is read, so
 * {@link #byPath(String)} answers with the id of a document the same import creates from the file at that path, in
 * whatever order the documents are read. A path where the upload has no document is listed among the paths the
 * import could not resolve. After every document is read, {@link DocumentFormat#link(Object, FormatContext)} runs
 * for each, with the other documents' contents in {@link FormatContext#project()}.
 *
 * <h2>Thread safety</h2>
 * An instance belongs to one call of a format and must not be kept or shared.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FormatContext#documents()
 * @see FormatAssets
 */
@ApiStatus.NonExtendable
public interface DocumentLinks {

    /**
     * Returns the path of another document relative to the format's own place.
     *
     * @param documentId the document's id
     * @return the relative path, such as {@code ../Tilesets/forest.tsx}; empty if the document does not exist, the
     *         person does not see it, or the export writes it in no format
     * @throws NullPointerException if {@code documentId} is {@code null}
     */
    @NotNull
    Optional<String> relativePath(@NotNull final String documentId);

    /**
     * Returns the path of another document relative to one of the format's files.
     *
     * @param documentId the document's id
     * @param from       the path, in the format's {@link FileSet}, of the file the path is written into
     * @return the relative path, as {@link #relativePath(String)} answers
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code from} is not a path a {@link FileSet} allows
     */
    @NotNull
    Optional<String> relativePath(@NotNull final String documentId, @NotNull final String from);

    /**
     * Finds the document a relative path names, relative to the format's own place.
     *
     * @param relative the path as the file being read writes it, such as {@code forest.tsx}
     * @return the document's id; empty if no document lies there
     * @throws NullPointerException if {@code relative} is {@code null}
     */
    @NotNull
    Optional<String> byPath(@NotNull final String relative);

    /**
     * Finds the document a relative path names, relative to one of the format's files.
     *
     * @param relative the path as the file being read writes it
     * @param from     the path, in the format's {@link FileSet}, of the file that writes {@code relative}
     * @return the document's id; empty if no document lies there
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code from} is not a path a {@link FileSet} allows
     */
    @NotNull
    Optional<String> byPath(@NotNull final String relative, @NotNull final String from);

    /**
     * Returns a view without documents: every question answers empty.
     *
     * @return the empty view
     */
    @NotNull
    @Contract(pure = true)
    static DocumentLinks none() {
        return NoLinks.INSTANCE;
    }
}
