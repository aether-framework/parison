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
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.map.tiled.xml.MapXml;
import de.splatgames.parison.map.tiled.xml.XmlIn;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileRecognition;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A map as Tiled's TMX file.
 *
 * <p>The format reads every TMX file Tiled writes: every orientation, finite and infinite maps, CSV, base64,
 * zlib and gzip data, every layer kind and object shape, embedded and external tilesets; a zstd-compressed layer is
 * refused with a message that says how to save the map instead. A file read is written back byte for byte. Paths to
 * tilesets and images are resolved to the documents and files the same import creates and written as the paths to
 * them; a path that names nothing keeps its text.
 *
 * <p>Three formats share the class: {@code tmx} writes every map in the format version it was read in and a new map
 * as Tiled 1.10 and later write it; {@code tmx-1-9} and {@code tmx-1-8} write for those older Tiled versions. Only
 * {@code tmx} recognizes files when they are brought into a project.
 *
 * <p>The format is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TmxFormat implements DocumentFormat<TileMap> {

    /**
     * The path of the one file the format writes.
     */
    @NotNull
    public static final String FILE = "map.tmx";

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
    public TmxFormat(@NotNull final Target target) {
        this.target = Objects.requireNonNull(target, "target");
    }

    /**
     * Returns the format's name.
     *
     * @return {@code tmx}, {@code tmx-1-9} or {@code tmx-1-8}
     */
    @NotNull
    @Override
    public String name() {
        return "tmx" + this.target.suffix();
    }

    /**
     * Returns the name people see.
     *
     * @return for example {@code Tiled map (TMX)}
     */
    @NotNull
    @Override
    public String displayName() {
        return this.target == Target.CURRENT ? "Tiled map (TMX)"
                : "Tiled map for Tiled " + this.target.version(Optional.empty()) + " (TMX)";
    }

    /**
     * Returns the name people see in German and Japanese.
     *
     * @return the translations
     */
    @NotNull
    @Override
    public Map<String, String> displayNameTranslations() {
        return this.target == Target.CURRENT ? Map.of("de", "Tiled-Karte (TMX)", "ja", "Tiled マップ (TMX)")
                : Map.of("de", "Tiled-Karte für Tiled " + this.target.version(Optional.empty()) + " (TMX)",
                        "ja", "Tiled " + this.target.version(Optional.empty()) + " 用 Tiled マップ (TMX)");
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
                ? "One file per map that Tiled opens, with paths to its tilesets and images"
                : "One file per map for an older Tiled, with paths to its tilesets and images");
    }

    /**
     * Writes a map without a view of the project, keeping every path as it was read.
     *
     * @param content the map
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final TileMap content) {
        return this.write(content, FormatContext.empty());
    }

    /**
     * Writes a map, with paths to the tilesets and images where the export places them.
     *
     * @param content the map
     * @param context the export's files and documents
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final TileMap content, @NotNull final FormatContext context) {
        final Io io = Io.of(context, this.target.version(content.head().version()));
        return FileSet.builder().add(FILE, MapXml.write(content, io)).build();
    }

    /**
     * Returns the one file the format writes.
     *
     * @return {@code map.tmx}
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
     * Recognizes {@code .tmx} files that hold a {@code <map>}, for the format {@code tmx} only.
     *
     * @return the recognition, or empty for the formats of older Tiled versions
     */
    @NotNull
    @Override
    public Optional<FileRecognition> recognition() {
        return this.target == Target.CURRENT
                ? Optional.of(FileRecognition.extensions("tmx").sniff(head -> head.text().contains("<map")))
                : Optional.empty();
    }

    /**
     * Reads a map without a view of the project: paths name no documents or files.
     *
     * @param files   the one file
     * @param current the current content, which the file replaces
     * @return the map, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<TileMap> read(@NotNull final FileSet files, @NotNull final TileMap current) {
        return this.read(files, current, FormatContext.empty());
    }

    /**
     * Reads a map, resolving its paths with the project's files and documents.
     *
     * @param files   the one file
     * @param current the current content, which the file replaces
     * @param context the project's files and documents, from the place of the file
     * @return the map, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<TileMap> read(@NotNull final FileSet files,
                                    @NotNull final TileMap current,
                                    @NotNull final FormatContext context) {
        final byte[] bytes = files.bytes(FILE);
        if (bytes == null) {
            return DataResult.error("The file " + FILE + " is missing");
        }
        try {
            return DataResult.success(MapXml.read(XmlIn.utf8(bytes), Io.of(context, "")));
        } catch (final TiledException | IllegalArgumentException exception) {
            return DataResult.error(FILE + ": " + exception.getMessage());
        }
    }

    /**
     * Reads a map brought into a project, resolving its paths to the documents and files the import creates.
     *
     * @param files   the one file
     * @param initial the content of a new map
     * @param context the import's files and documents
     * @return the map, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<TileMap> readNew(@NotNull final FileSet files,
                                       @NotNull final TileMap initial,
                                       @NotNull final FormatContext context) {
        return this.read(files, initial, context);
    }

    /**
     * Completes a map brought into a project with the tile counts of the tileset documents it names, which the map's
     * file does not carry, so the gids a live edit may write are known.
     *
     * @param content the map as read
     * @param context the import's documents, the tilesets among them
     * @return the map with the tile counts of its external tilesets
     */
    @NotNull
    @Override
    public DataResult<TileMap> link(@NotNull final TileMap content, @NotNull final FormatContext context) {
        final Map<String, Integer> counts = new HashMap<>();
        for (final ProjectDocument<Tileset> tileset : context.project().documents(MapApi.TILESET)) {
            counts.put(tileset.id(), tileset.content().tileCount());
        }
        final MapHead head = content.head();
        final List<TilesetUse> uses = new ArrayList<>();
        boolean changed = false;
        for (final TilesetUse use : head.tilesets()) {
            final Integer count = use.tileset().map(ref -> counts.get(ref.id())).orElse(null);
            if (count != null && count != use.tileCount()) {
                uses.add(use.withTileCount(count));
                changed = true;
            } else {
                uses.add(use);
            }
        }
        if (!changed) {
            return DataResult.success(content);
        }
        try {
            return DataResult.success(new TileMap(new MapHead(head.version(), head.tiledVersion(), head.className(),
                    head.orientation(), head.renderOrder(), head.compressionLevel(), head.width(), head.height(),
                    head.tileWidth(), head.tileHeight(), head.hexSideLength(), head.staggerAxis(), head.staggerIndex(),
                    head.parallaxOriginX(), head.parallaxOriginY(), head.backgroundColor(), head.infinite(),
                    head.nextLayerId(), head.nextObjectId(), head.properties(), head.editorSettings(), uses,
                    head.layers(), head.variants(), head.form(), head.file()), content.tiles(), content.objects(),
                    content.data()));
        } catch (final IllegalArgumentException exception) {
            return DataResult.error(FILE + ": " + exception.getMessage());
        }
    }

    /**
     * Reads a map brought into a project without a view of the project.
     *
     * @param files   the one file
     * @param initial the content of a new map
     * @return the map, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<TileMap> readNew(@NotNull final FileSet files, @NotNull final TileMap initial) {
        return this.read(files, initial, FormatContext.empty());
    }
}
