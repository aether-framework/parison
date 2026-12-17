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

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.tiled.xml.TilesetXml;
import de.splatgames.parison.map.tiled.xml.XmlIn;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A tileset as Tiled's TSX file.
 *
 * <p>The format reads every TSX file Tiled writes: image-based tilesets and image collections, tile properties,
 * classes, sub-rectangles, collision shapes and animations, wang sets, transformations, tile offsets and grids. A file
 * read is written back byte for byte. Image paths are resolved to the files the same import creates and written as the
 * paths to them; a path that names nothing, such as one that leaves the folder brought in, keeps its text.
 *
 * <p>Three formats share the class: {@code tsx} writes every tileset in the format version it was read in and a new
 * tileset as Tiled 1.10 and later write it; {@code tsx-1-9} and {@code tsx-1-8} write for those older Tiled versions.
 * Only {@code tsx} recognizes files when they are brought into a project.
 *
 * <p>The format is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TsxFormat implements DocumentFormat<Tileset> {

    /**
     * The path of the one file the format writes.
     */
    @NotNull
    public static final String FILE = "tileset.tsx";

    /**
     * The Tiled version the format writes for.
     */
    @NotNull
    private final Target target;

    /**
     * Creates the format for a target.
     *
     * @param target the Tiled version to write for
     */
    public TsxFormat(@NotNull final Target target) {
        this.target = Objects.requireNonNull(target, "target");
    }

    /**
     * Returns the format's name.
     *
     * @return {@code tsx}, {@code tsx-1-9} or {@code tsx-1-8}
     */
    @NotNull
    @Override
    public String name() {
        return "tsx" + this.target.suffix();
    }

    /**
     * Returns the name people see.
     *
     * @return for example {@code Tiled tileset (TSX)}
     */
    @NotNull
    @Override
    public String displayName() {
        return this.target == Target.CURRENT ? "Tiled tileset (TSX)"
                : "Tiled tileset for Tiled " + this.target.version(Optional.empty()) + " (TSX)";
    }

    /**
     * Returns the name people see in German and Japanese.
     *
     * @return the translations
     */
    @NotNull
    @Override
    public Map<String, String> displayNameTranslations() {
        return this.target == Target.CURRENT ? Map.of("de", "Tiled-Tileset (TSX)", "ja", "Tiled タイルセット (TSX)")
                : Map.of("de", "Tiled-Tileset für Tiled " + this.target.version(Optional.empty()) + " (TSX)",
                        "ja", "Tiled " + this.target.version(Optional.empty()) + " 用 Tiled タイルセット (TSX)");
    }

    /**
     * Describes the format.
     *
     * @return the description
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of(this.target == Target.CURRENT
                ? "One file per tileset that Tiled opens, with paths to its images"
                : "One file per tileset for an older Tiled, with paths to its images");
    }

    /**
     * Writes a tileset without a view of the project, keeping every path as it was read.
     *
     * @param content the tileset
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final Tileset content) {
        return this.write(content, FormatContext.empty());
    }

    /**
     * Writes a tileset, with paths to the images where the export places them.
     *
     * @param content the tileset
     * @param context the export's files and documents
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final Tileset content, @NotNull final FormatContext context) {
        final Io io = Io.of(context, this.target.version(content.version()));
        return FileSet.builder().add(FILE, TilesetXml.writeFile(content, io)).build();
    }

    /**
     * Returns the one file the format writes.
     *
     * @return {@code tileset.tsx}
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.file(FILE);
    }

    /**
     * Tells that the format reads its files back.
     *
     * @return {@code true}
     */
    @Override
    public boolean canRead() {
        return true;
    }

    /**
     * Recognizes {@code .tsx} files that hold a {@code <tileset>}, for the format {@code tsx} only.
     *
     * @return the recognition, or empty for the formats of older Tiled versions
     */
    @NotNull
    @Override
    public Optional<FileRecognition> recognition() {
        return this.target == Target.CURRENT
                ? Optional.of(FileRecognition.extensions("tsx").sniff(head -> head.text().contains("<tileset")))
                : Optional.empty();
    }

    /**
     * Reads a tileset without a view of the project: paths name no files.
     *
     * @param files   the one file
     * @param current the current content, which the file replaces
     * @return the tileset, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<Tileset> read(@NotNull final FileSet files, @NotNull final Tileset current) {
        return this.read(files, current, FormatContext.empty());
    }

    /**
     * Reads a tileset, resolving its paths with the project's files.
     *
     * @param files   the one file
     * @param current the current content, which the file replaces
     * @param context the project's files and documents, from the place of the file
     * @return the tileset, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<Tileset> read(@NotNull final FileSet files,
                                    @NotNull final Tileset current,
                                    @NotNull final FormatContext context) {
        final byte[] bytes = files.bytes(FILE);
        if (bytes == null) {
            return DataResult.error("The file " + FILE + " is missing");
        }
        try {
            return DataResult.success(TilesetXml.readFile(XmlIn.utf8(bytes),
                    Io.of(context, "")));
        } catch (final TiledException | IllegalArgumentException exception) {
            return DataResult.error(FILE + ": " + exception.getMessage());
        }
    }

    /**
     * Reads a tileset brought into a project, resolving its paths to the files the import creates.
     *
     * @param files   the one file
     * @param initial the content of a new tileset
     * @param context the import's files and documents
     * @return the tileset, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<Tileset> readNew(@NotNull final FileSet files,
                                       @NotNull final Tileset initial,
                                       @NotNull final FormatContext context) {
        return this.read(files, initial, context);
    }

    /**
     * Reads a tileset brought into a project without a view of the project.
     *
     * @param files   the one file
     * @param initial the content of a new tileset
     * @return the tileset, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<Tileset> readNew(@NotNull final FileSet files, @NotNull final Tileset initial) {
        return this.read(files, initial, FormatContext.empty());
    }
}
