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
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * A map as a small TMX-like file, {@code <map>} with one {@code <tileset source="..."/>} whose source is the path of
 * the tileset's file relative to the map's.
 *
 * <p>The format is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TmxFormat implements DocumentFormat<TiledMap> {

    /**
     * Finds the tileset's source in a file.
     */
    @NotNull
    private static final Pattern SOURCE = Pattern.compile("<tileset source=\"([^\"]*)\"");

    /**
     * Creates the format.
     */
    public TmxFormat() {
    }

    /**
     * Returns the format's name.
     *
     * @return {@code tmx}
     */
    @NotNull
    @Override
    public String name() {
        return "tmx";
    }

    /**
     * Returns the name users see.
     *
     * @return {@code Map (TMX)}
     */
    @NotNull
    @Override
    public String displayName() {
        return "Map (TMX)";
    }

    /**
     * Writes the map without a view of the project, naming the tileset by the path it came with.
     *
     * @param content the map
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final TiledMap content) {
        return this.write(content, FormatContext.empty());
    }

    /**
     * Writes the map, naming its tileset by the path the export gives the tileset's file.
     *
     * @param content the map
     * @param context the export's documents
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final TiledMap content, @NotNull final FormatContext context) {
        // @start region="linksWrite"
        final String tileset = content.tileset().flatMap(ref -> context.documents().relativePath(ref.id()))
                .orElse(content.tilesetPath());
        // @end
        return FileSet.builder().text("map.tmx", "<map>\n <tileset source=\"" + tileset + "\"/>\n</map>\n").build();
    }

    /**
     * Returns the one file the format always writes.
     *
     * @return {@code map.tmx}
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.file("map.tmx");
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
     * Recognizes {@code .tmx} files that start a map.
     *
     * @return the recognition
     */
    @NotNull
    @Override
    public Optional<FileRecognition> recognition() {
        return Optional.of(FileRecognition.extensions("tmx").sniff(head -> head.text().contains("<map")));
    }

    /**
     * Reads a map without a view of the project, keeping the tileset's path.
     *
     * @param files   the one file
     * @param current the current content
     * @return the map, naming no tileset document
     */
    @NotNull
    @Override
    public DataResult<TiledMap> read(@NotNull final FileSet files, @NotNull final TiledMap current) {
        return DataResult.success(new TiledMap(Optional.empty(), tilesetSource(files)));
    }

    /**
     * Reads a map, turning its tileset's path into the id of the document the import creates from that file.
     *
     * @param files   the one file
     * @param initial the content of a new map
     * @param context the import's documents
     * @return the map; it names no tileset document if the path names none of the import
     */
    @NotNull
    @Override
    public DataResult<TiledMap> readNew(@NotNull final FileSet files,
                                        @NotNull final TiledMap initial,
                                        @NotNull final FormatContext context) {
        final String source = tilesetSource(files);
        return DataResult.success(new TiledMap(context.documents().byPath(source).map(DocumentRef::of), source));
    }

    /**
     * Returns the tileset's source a map file names.
     *
     * @param files the one file
     * @return the source as written, or the empty text if the file names none
     */
    @NotNull
    private static String tilesetSource(@NotNull final FileSet files) {
        final String text = files.text("map.tmx");
        if (text == null) {
            return "";
        }
        final Matcher found = SOURCE.matcher(text);
        return found.find() ? found.group(1) : "";
    }
}
