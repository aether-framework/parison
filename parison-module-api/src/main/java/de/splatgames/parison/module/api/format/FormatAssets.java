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

import de.splatgames.parison.module.api.reference.AssetRef;
import java.io.IOException;
import java.io.InputStream;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The files of the project as a format sees them while it writes or reads: where a file lies relative to the file the
 * format writes, what it is, its bytes, and, while files are brought into a project, which file a relative path in
 * them names.
 *
 * <p>A format reaches it through {@link FormatContext#assets()}. Every answer is given for the person who exports or
 * imports: a file in a folder the person does not see behaves exactly like a file that does not exist.
 *
 * <h2>Paths</h2>
 * Relative paths start from the file being written or read. Without a {@code from} argument that is the format's own
 * place: the folder that holds the file of a one-file format ({@link ExportShape#file(String)}), or the directory of a
 * directory format. With {@code from}, it is the file at that path of the format's {@link FileSet}, so a directory
 * format can write paths for files at any depth. Paths use {@code /} and {@code ..}, as Tiled and most tools write
 * them; {@link ProjectPaths} has the rules. Two paths that differ only in letter case or Unicode normalization name the
 * same place, as in the project's tree.
 *
 * <h2>Writing</h2>
 * In an export, every file lies at its place in the folder tree, so {@link #relativePath(AssetRef)} answers with the
 * path the archive really has, and the exported files open in other tools unchanged:
 * {@snippet lang=java id=assetsWrite :
 * @NotNull
 * @Override
 * public FileSet write(@NotNull final Tileset content, @NotNull final FormatContext context) {
 *     final String image = context.assets().relativePath(content.image()).orElse(content.imagePath());
 *     return FileSet.builder().text("tileset.tsx", "<tileset name=\"" + content.name() + "\">\n"
 *             + " <image source=\"" + image + "\"/>\n</tileset>\n").build();
 * }
 * }
 * A reference that pins an older revision still answers with the file's place, where the export holds the current
 * revision; {@link #info(AssetRef)} and {@link #open(AssetRef)} answer for the pinned revision.
 *
 * <h2>Reading</h2>
 * While files are brought into a project, the files of the upload are created before any document is read, and
 * {@link #byPath(String)} turns a path a file names into a reference to the file created from it:
 * {@snippet lang=java id=assetsRead :
 * @NotNull
 * @Override
 * public DataResult<Tileset> readNew(@NotNull final FileSet files,
 *                                    @NotNull final Tileset initial,
 *                                    @NotNull final FormatContext context) {
 *     final String source = imageSource(files);
 *     return context.assets().byPath(source)
 *             .map(image -> DataResult.success(new Tileset(initial.name(), image, source)))
 *             .orElseGet(() -> DataResult.error("The image path " + source + " leaves the project"));
 * }
 * }
 * A path that names a place inside the project where the upload has no file answers with a <em>pending</em>
 * reference: a reference to a file that does not exist yet. The import lists the path among those it could not
 * resolve, and a file that is later uploaded or moved to exactly that place in the tree becomes the file the reference
 * names, in every document that holds it. Until then {@link #info(AssetRef)} answers empty for it and
 * {@link #relativePath(AssetRef)} answers with the path where the file is expected. Outside an import,
 * {@link #byPath(String)} finds the files the export holds and answers empty for a path where none lies.
 *
 * <h2>Thread safety</h2>
 * An instance belongs to one call of a format and must not be kept or shared; it may refuse to answer after the call
 * returns.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FormatContext#assets()
 * @see FormatFixture
 */
@ApiStatus.NonExtendable
public interface FormatAssets {

    /**
     * The most bytes all streams of the formats of one export or one import may read together: 1 GiB.
     */
    long MAX_OPEN_BYTES = 1L << 30;

    /**
     * Returns the path of a file relative to the format's own place.
     *
     * @param file the file
     * @return the relative path, such as {@code ../Images/forest.png}; empty if the file does not exist or the person
     *         does not see it
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    Optional<String> relativePath(@NotNull final AssetRef file);

    /**
     * Returns the path of a file relative to one of the format's files.
     *
     * @param file the file
     * @param from the path, in the format's {@link FileSet}, of the file the path is written into
     * @return the relative path; empty if the file does not exist or the person does not see it
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code from} is not a path a {@link FileSet} allows
     */
    @NotNull
    Optional<String> relativePath(@NotNull final AssetRef file, @NotNull final String from);

    /**
     * Returns what is known about the revision of a file that a reference names.
     *
     * @param file the file; a pinned reference describes its pinned revision
     * @return the facts; empty if the file or the revision does not exist, the person does not see the file, or the
     *         reference is pending
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    Optional<AssetInfo> info(@NotNull final AssetRef file);

    /**
     * Opens the bytes of the revision of a file that a reference names.
     *
     * <p>The caller closes the stream. All streams of all formats of one export or one import together read at most
     * {@link #MAX_OPEN_BYTES} bytes, facts the server reads for {@link #info(AssetRef)} included; a read beyond it
     * fails with an {@link IOException}, so formats cannot keep the server busy with the project's files.
     *
     * @param file the file; a pinned reference opens its pinned revision
     * @return the bytes; empty under the conditions of {@link #info(AssetRef)}
     * @throws IOException if the bytes cannot be opened
     * @throws NullPointerException if {@code file} is {@code null}
     */
    @NotNull
    Optional<InputStream> open(@NotNull final AssetRef file) throws IOException;

    /**
     * Finds the file a relative path names, relative to the format's own place.
     *
     * @param relative the path as the file being read writes it, such as {@code ../Images/forest.png}
     * @return the file; while files are brought into a project, a pending reference for a place inside the project
     *         where no file lies; empty if the path names nothing inside the project, or, outside an import, if no
     *         file the person sees lies there
     * @throws NullPointerException if {@code relative} is {@code null}
     */
    @NotNull
    Optional<AssetRef> byPath(@NotNull final String relative);

    /**
     * Finds the file a relative path names, relative to one of the format's files.
     *
     * @param relative the path as the file being read writes it
     * @param from     the path, in the format's {@link FileSet}, of the file that writes {@code relative}
     * @return the file, as {@link #byPath(String)} answers
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code from} is not a path a {@link FileSet} allows
     */
    @NotNull
    Optional<AssetRef> byPath(@NotNull final String relative, @NotNull final String from);

    /**
     * Returns a view without files: every question answers empty.
     *
     * @return the empty view
     */
    @NotNull
    @Contract(pure = true)
    static FormatAssets none() {
        return NoAssets.INSTANCE;
    }
}
