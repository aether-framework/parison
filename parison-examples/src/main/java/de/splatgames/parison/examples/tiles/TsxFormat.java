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

package de.splatgames.parison.examples.tiles;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * A tileset as a small TSX-like file, {@code <tileset name="...">} with one {@code <image source="..."/>} whose
 * source is the image's path relative to the file.
 *
 * <p>The format is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TsxFormat implements DocumentFormat<Tileset> {

    /**
     * Finds the image's source in a file.
     */
    @NotNull
    private static final Pattern SOURCE = Pattern.compile("<image source=\"([^\"]*)\"");

    /**
     * Creates the format.
     */
    public TsxFormat() {
    }

    /**
     * Returns the format's name.
     *
     * @return {@code tsx}
     */
    @NotNull
    @Override
    public String name() {
        return "tsx";
    }

    /**
     * Returns the name users see.
     *
     * @return {@code Tileset (TSX)}
     */
    @NotNull
    @Override
    public String displayName() {
        return "Tileset (TSX)";
    }

    /**
     * Writes the tileset without a view of the project, naming the image by the path it came with.
     *
     * @param content the tileset
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final Tileset content) {
        return this.write(content, FormatContext.empty());
    }

    // @start region="assetsWrite"
    /**
     * Writes the tileset, naming its image by the path the export gives it.
     *
     * @param content the tileset
     * @param context the export's files
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final Tileset content, @NotNull final FormatContext context) {
        final String image = context.assets().relativePath(content.image()).orElse(content.imagePath());
        return FileSet.builder().text("tileset.tsx", "<tileset name=\"" + content.name() + "\">\n"
                + " <image source=\"" + image + "\"/>\n</tileset>\n").build();
    }
    // @end

    /**
     * Returns the one file the format always writes.
     *
     * @return {@code tileset.tsx}
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.file("tileset.tsx");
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
     * Recognizes {@code .tsx} files that start a tileset.
     *
     * @return the recognition
     */
    @NotNull
    @Override
    public Optional<FileRecognition> recognition() {
        return Optional.of(FileRecognition.extensions("tsx").sniff(head -> head.text().contains("<tileset")));
    }

    /**
     * Reads a tileset without a view of the project, which cannot resolve its image.
     *
     * @param files   the files
     * @param current the current content
     * @return always an error, since the image's path names no file
     */
    @NotNull
    @Override
    public DataResult<Tileset> read(@NotNull final FileSet files, @NotNull final Tileset current) {
        return DataResult.error("A tileset is read with the files of its project, to find its image");
    }

    // @start region="assetsRead"
    /**
     * Reads a tileset, turning its image's path into a reference to the file the import created from it.
     *
     * @param files   the one file
     * @param initial the content of a new tileset
     * @param context the import's files
     * @return the tileset, or an error if the image's path leaves the project
     */
    @NotNull
    @Override
    public DataResult<Tileset> readNew(@NotNull final FileSet files,
                                       @NotNull final Tileset initial,
                                       @NotNull final FormatContext context) {
        final String source = imageSource(files);
        return context.assets().byPath(source)
                .map(image -> DataResult.success(new Tileset(initial.name(), image, source)))
                .orElseGet(() -> DataResult.error("The image path " + source + " leaves the project"));
    }
    // @end

    /**
     * Returns the image's source a tileset file names.
     *
     * @param files the one file
     * @return the source as written, or the empty text if the file names none
     */
    @NotNull
    private static String imageSource(@NotNull final FileSet files) {
        final String text = files.text("tileset.tsx");
        if (text == null) {
            return "";
        }
        final Matcher found = SOURCE.matcher(text);
        return found.find() ? found.group(1) : "";
    }
}
