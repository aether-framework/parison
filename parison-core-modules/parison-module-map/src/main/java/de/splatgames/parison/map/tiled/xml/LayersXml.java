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

package de.splatgames.parison.map.tiled.xml;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.layer.ChunkRect;
import de.splatgames.parison.map.api.layer.KeptData;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.layer.TileData;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.OrderKeys;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Image;
import de.splatgames.parison.map.tiled.CellBudget;
import de.splatgames.parison.map.tiled.Cells;
import de.splatgames.parison.map.tiled.Io;
import de.splatgames.parison.map.tiled.Target;
import de.splatgames.parison.map.tiled.TiledException;
import de.splatgames.parison.map.tiled.TiledNumbers;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;

/**
 * Reads and writes the layers of a TMX map: {@code <layer>} with its {@code <data>}, {@code <objectgroup>} with its
 * objects, {@code <imagelayer>} and {@code <group>}.
 *
 * <p>Every layer gets a new stable id when it is read; Tiled's id is kept beside it. Cells go into a grid and objects
 * into an object set under that id, each object with a new stable id and an order key that keeps the order of the
 * file. Tiled writes an object layer's color and draw order before the attributes every layer has, and a layer's
 * properties before its content. Data layers are Parison's own and are not written into a TMX file.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LayersXml {

    /**
     * The chunk size Tiled uses for infinite maps that name none.
     */
    private static final int DEFAULT_CHUNK = 16;

    /**
     * The most cells a chunk of an infinite map has on each side, read or written.
     */
    static final int MAX_CHUNK = 4096;

    /**
     * The compressions of base64 data Tiled writes and Parison reads.
     */
    @NotNull
    private static final Set<String> COMPRESSIONS = Set.of("zlib", "gzip");

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private LayersXml() {
    }

    /**
     * The grids and object sets of a map being read, by layer id.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Contents {

        /**
         * The cells of the tile layers.
         */
        @NotNull
        final SortedMap<String, Grid> tiles = new TreeMap<>();

        /**
         * The objects of the object layers.
         */
        @NotNull
        final SortedMap<String, ObjectSet<MapObject>> objects = new TreeMap<>();

        /**
         * Whether the map is infinite.
         */
        private final boolean infinite;

        /**
         * The map's compression level, or -1 for the default.
         */
        private final int level;

        /**
         * Starts empty contents.
         *
         * @param infinite whether the map is infinite
         * @param level    the map's compression level, or -1 for the default
         */
        Contents(final boolean infinite, final int level) {
            this.infinite = infinite;
            this.level = level;
        }
    }

    /**
     * Tells whether an element is a layer.
     *
     * @param name the element's name
     * @return {@code true} for {@code layer}, {@code objectgroup}, {@code imagelayer} and {@code group}
     */
    static boolean isLayer(@NotNull final String name) {
        return switch (name) {
            case "layer", "objectgroup", "imagelayer", "group" -> true;
            default -> false;
        };
    }

    /**
     * Reads a layer of any kind.
     *
     * @param element  the element
     * @param io       the context
     * @param contents the grids and object sets read so far, which the layer's are added to
     * @return the layer
     */
    @NotNull
    static Layer read(@NotNull final XmlIn.Element element, @NotNull final Io io, @NotNull final Contents contents) {
        return switch (element.name()) {
            case "layer" -> readTiles(element, io, contents);
            case "objectgroup" -> {
                final List<MapObject> objects = new ArrayList<>();
                final Layer layer = readObjectGroup(element, io, objects);
                final ObjectSet<MapObject> set = new ObjectSet<>();
                for (final MapObject object : objects) {
                    set.put(StableIds.next(), object);
                }
                contents.objects.put(layer.id(), set);
                yield layer;
            }
            case "imagelayer", "group" -> readOther(element, io, contents);
            default -> throw new TiledException("<" + element.name() + "> is no layer");
        };
    }

    /**
     * Writes a layer of any kind but data, which Tiled has not.
     *
     * @param out   the writer
     * @param layer the layer
     * @param map   the map, for its cells and objects
     * @param io    the context
     */
    static void write(@NotNull final XmlOut out,
                      @NotNull final Layer layer,
                      @NotNull final TileMap map,
                      @NotNull final Io io) {
        switch (layer.kind()) {
            case TILES -> {
                out.start("layer", attributes(layer, io), layer.form());
                PropertiesXml.write(out, layer.properties(), io);
                writeData(out, layer, map.tilesOf(layer.id()).orElseGet(Grid::new), map.head());
                out.end();
            }
            case OBJECTS -> {
                final List<MapObject> objects = new ArrayList<>(map.objectsOf(layer.id())
                        .map(set -> set.objects().values()).orElse(List.of()));
                objects.sort(Comparator.comparing(MapObject::order));
                writeObjectGroup(out, layer, objects, io);
            }
            case IMAGE -> {
                out.start("imagelayer", attributes(layer, io), layer.form());
                PropertiesXml.write(out, layer.properties(), io);
                layer.image().ifPresent(image -> TilesetXml.writeImage(out, image, io, false));
                out.end();
            }
            case GROUP -> {
                out.start("group", attributes(layer, io), layer.form());
                PropertiesXml.write(out, layer.properties(), io);
                for (final Layer child : layer.layers()) {
                    write(out, child, map, io);
                }
                out.end();
            }
            default -> {
                // Data layers are Parison's own; a TMX file has no place for them.
            }
        }
    }

    /**
     * Reads an {@code <objectgroup>}, of a map or of a tile's collision shapes.
     *
     * @param element the element
     * @param io      the context
     * @param sink    the list the objects are added to, in the order written
     * @return the layer
     */
    @NotNull
    static Layer readObjectGroup(@NotNull final XmlIn.Element element,
                                 @NotNull final Io io,
                                 @NotNull final List<MapObject> sink) {
        final Common common = Common.read(element, false);
        final Optional<String> color = element.optional("color");
        final Optional<String> drawOrder = element.optional("draworder");
        List<Property> properties = List.of();
        while (element.next()) {
            switch (element.childName()) {
                case "properties" -> properties = PropertiesXml.read(element.child(), io);
                case "object" -> sink.add(ObjectsXml.read(element.child(), io, OrderKeys.at(sink.size())));
                default -> element.keep();
            }
        }
        final Layer plain = common.layer(LayerKind.OBJECTS, properties, Optional.empty(), color, drawOrder,
                Optional.empty(), false, false, List.of(), Optional.empty());
        return withForm(plain, element.form(attributes(plain, io)));
    }

    /**
     * Writes an {@code <objectgroup>}.
     *
     * @param out     the writer
     * @param layer   the layer
     * @param objects the objects, in their order
     * @param io      the context
     */
    static void writeObjectGroup(@NotNull final XmlOut out,
                                 @NotNull final Layer layer,
                                 @NotNull final List<MapObject> objects,
                                 @NotNull final Io io) {
        out.start("objectgroup", attributes(layer, io), layer.form());
        PropertiesXml.write(out, layer.properties(), io);
        for (final MapObject object : objects) {
            ObjectsXml.write(out, object, io);
        }
        out.end();
    }

    /**
     * Reads a {@code <layer>} and its cells.
     *
     * @param element  the element
     * @param io       the context
     * @param contents the contents the layer's grid is added to
     * @return the layer
     */
    @NotNull
    private static Layer readTiles(@NotNull final XmlIn.Element element,
                                   @NotNull final Io io,
                                   @NotNull final Contents contents) {
        final Common common = Common.read(element, true);
        if (!contents.infinite) {
            if (common.width > Grid.MAX_COORDINATE || common.height > Grid.MAX_COORDINATE) {
                throw new TiledException("<layer> " + common.name + " is " + common.width + " by " + common.height
                        + " cells, more than a grid holds");
            }
            io.cells().claim((long) common.width * common.height, "<layer> " + common.name);
        }
        List<Property> properties = List.of();
        TileData data = TileData.csv();
        boolean read = false;
        final Grid grid = new Grid();
        while (element.next()) {
            switch (element.childName()) {
                case "properties" -> properties = PropertiesXml.read(element.child(), io);
                case "data" -> {
                    if (read) {
                        throw new TiledException("<layer> " + common.name + " holds more than one <data>");
                    }
                    read = true;
                    data = readData(element.child(), grid, common.width, common.height, contents, io);
                }
                default -> element.keep();
            }
        }
        final Layer plain = common.layer(LayerKind.TILES, properties, Optional.of(data), Optional.empty(),
                Optional.empty(), Optional.empty(), false, false, List.of(), Optional.empty());
        contents.tiles.put(plain.id(), grid);
        return withForm(plain, element.form(attributes(plain, io)));
    }

    /**
     * Reads an {@code <imagelayer>} or a {@code <group>}.
     *
     * @param element  the element
     * @param io       the context
     * @param contents the contents the layers of a group add to
     * @return the layer
     */
    @NotNull
    private static Layer readOther(@NotNull final XmlIn.Element element,
                                   @NotNull final Io io,
                                   @NotNull final Contents contents) {
        final boolean group = "group".equals(element.name());
        final Common common = Common.read(element, false);
        final boolean repeatX = !group && element.flag("repeatx", false);
        final boolean repeatY = !group && element.flag("repeaty", false);
        List<Property> properties = List.of();
        Optional<Image> image = Optional.empty();
        final List<Layer> layers = new ArrayList<>();
        while (element.next()) {
            final String child = element.childName();
            if ("properties".equals(child)) {
                properties = PropertiesXml.read(element.child(), io);
            } else if (!group && "image".equals(child)) {
                image = Optional.of(TilesetXml.readImage(element.child(), io, false));
            } else if (group && isLayer(child)) {
                layers.add(read(element.child(), io, contents));
            } else {
                element.keep();
            }
        }
        final Layer plain = common.layer(group ? LayerKind.GROUP : LayerKind.IMAGE, properties, Optional.empty(),
                Optional.empty(), Optional.empty(), image, repeatX, repeatY, layers, Optional.empty());
        return withForm(plain, element.form(attributes(plain, io)));
    }

    /**
     * Lists the attributes Tiled writes for a layer.
     *
     * @param layer the layer
     * @param io    the context
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> attributes(@NotNull final Layer layer, @NotNull final Io io) {
        final Attr.Builder attrs = new Attr.Builder();
        if (layer.kind() == LayerKind.OBJECTS) {
            attrs.optional("color", layer.color()).optional("draworder", layer.drawOrder());
        }
        attrs.integer("id", layer.tmxId(), 0)
                .text("name", layer.name())
                .unless("class", layer.className(), !Target.writesClasses(io.version()) || layer.className().isEmpty());
        if (layer.kind() == LayerKind.TILES) {
            attrs.always("width", Integer.toString(layer.width())).always("height", Integer.toString(layer.height()));
        }
        final boolean offset = layer.offsetX() != 0.0 || layer.offsetY() != 0.0;
        attrs.flag("visible", layer.visible(), true)
                .flag("locked", layer.locked(), false)
                .number("opacity", layer.opacity(), 1.0)
                .optional("tintcolor", layer.tintColor())
                .unless("offsetx", TiledNumbers.format(layer.offsetX()), !offset)
                .unless("offsety", TiledNumbers.format(layer.offsetY()), !offset)
                .number("parallaxx", layer.parallaxX(), 1.0)
                .number("parallaxy", layer.parallaxY(), 1.0)
                .optional("mode", layer.mode());
        if (layer.kind() == LayerKind.IMAGE) {
            attrs.flag("repeatx", layer.repeatX(), false).flag("repeaty", layer.repeatY(), false);
        }
        return attrs.build();
    }

    /**
     * Reads a {@code <data>} element into a grid.
     *
     * <p>The cells of a finite layer were claimed with the layer; each chunk of an infinite map claims its own, after
     * its rectangle is checked and before its data is decoded. Tiles of the old {@code <tile>} form are placed as they
     * are read, so nothing is allocated ahead of the data.
     *
     * @param element  the element
     * @param grid     the grid to fill
     * @param width    the layer's columns
     * @param height   the layer's rows
     * @param contents the map's contents, for whether it is infinite and its compression level
     * @param io       the context, with the file's budget of cells
     * @return how the data is written
     */
    @NotNull
    private static TileData readData(@NotNull final XmlIn.Element element,
                                     @NotNull final Grid grid,
                                     final int width,
                                     final int height,
                                     @NotNull final Contents contents,
                                     @NotNull final Io io) {
        final Optional<String> encoding = element.optional("encoding");
        final Optional<String> compression = element.optional("compression");
        final String kind = encoding.orElse("xml");
        if (!"csv".equals(kind) && !"base64".equals(kind) && !"xml".equals(kind)) {
            throw element.problem("encoding", "\"" + kind + "\" is not an encoding Tiled writes");
        }
        if (compression.isPresent() && "zstd".equals(compression.get())) {
            throw element.problem("compression", "zstd is not supported; save the map in Tiled with zlib, gzip, "
                    + "uncompressed base64 or CSV and import it again");
        }
        if (compression.isPresent() && (!"base64".equals(kind) || !COMPRESSIONS.contains(compression.get()))) {
            throw element.problem("compression", "\"" + compression.get() + "\" is not a compression of base64 data "
                    + "Tiled writes");
        }
        final List<ChunkRect> chunks = new ArrayList<>();
        final List<KeptData> kept = new ArrayList<>();
        final long count = (long) width * height;
        final boolean tiles = "xml".equals(kind) && !contents.infinite;
        long placed = 0;
        while (element.next()) {
            switch (element.childName()) {
                case "chunk" -> {
                    if (!contents.infinite) {
                        element.keep();
                    } else {
                        chunks.add(readChunk(element.child(), grid, kind, compression, kept, contents.level, io));
                    }
                }
                case "tile" -> {
                    if (!tiles) {
                        element.keep();
                    } else {
                        if (placed >= count) {
                            throw new TiledException("<data> holds more than the " + count + " tiles of its layer");
                        }
                        final XmlIn.Element tile = element.child();
                        final int gid = (int) tile.unsigned("gid", 0L);
                        tile.close();
                        if (gid != 0) {
                            grid.set((int) (placed % width), (int) (placed / width), gid);
                        }
                        placed++;
                    }
                }
                default -> element.keep();
            }
        }
        if (contents.infinite) {
            return new TileData(kind, compression, chunks, kept, element.form(dataAttributes(encoding, compression)));
        }
        if (tiles) {
            if (placed != count) {
                throw new TiledException("<data> holds " + placed + " tiles, but its layer has " + count);
            }
            return new TileData(kind, compression, chunks, kept, element.form(dataAttributes(encoding, compression)));
        }
        final String text = element.text();
        final int[] cells = "csv".equals(kind) ? Cells.parseCsv(text, (int) count)
                : Cells.parseBase64(text, compression, (int) count);
        keep(kept, "", text, cells, kind, compression, width, contents.level);
        place(grid, cells, 0, 0, width);
        return new TileData(kind, compression, chunks, kept, element.textForm(dataAttributes(encoding, compression)));
    }

    /**
     * Reads one {@code <chunk>} of an infinite map's data into a grid.
     *
     * <p>The rectangle is checked first: 1 to {@value #MAX_CHUNK} cells on each side, inside the grid's coordinates,
     * so whatever is read can be written again; then its cells are claimed, then decoded.
     *
     * @param element     the element
     * @param grid        the grid to fill
     * @param kind        the data's encoding
     * @param compression the data's compression
     * @param kept        the kept texts, which the chunk's is added to if it differs from Parison's
     * @param level       the map's compression level, or -1 for the default
     * @param io          the context, with the file's budget of cells
     * @return the chunk's rectangle
     */
    @NotNull
    private static ChunkRect readChunk(@NotNull final XmlIn.Element element,
                                       @NotNull final Grid grid,
                                       @NotNull final String kind,
                                       @NotNull final Optional<String> compression,
                                       @NotNull final List<KeptData> kept,
                                       final int level,
                                       @NotNull final Io io) {
        final int x = element.integer("x", 0);
        final int y = element.integer("y", 0);
        final int width = element.integer("width", 0);
        final int height = element.integer("height", 0);
        if (width < 1 || height < 1 || width > MAX_CHUNK || height > MAX_CHUNK) {
            throw new TiledException("<chunk> at " + x + "," + y + " is " + width + " by " + height
                    + " cells; a chunk has 1 to " + MAX_CHUNK + " on each side");
        }
        if (!insideGrid(x, y, width, height)) {
            throw new TiledException("<chunk> at " + x + "," + y + " lies outside the grid, whose coordinates lie "
                    + "within " + Grid.MAX_COORDINATE + " cells of the origin");
        }
        final int count = width * height;
        io.cells().claim(count, "<chunk> at " + x + "," + y);
        final Optional<SourceForm> form;
        if ("xml".equals(kind)) {
            int index = 0;
            while (element.next()) {
                if (!"tile".equals(element.childName())) {
                    element.keep();
                    continue;
                }
                if (index >= count) {
                    throw new TiledException("<chunk> at " + x + "," + y + " holds more than its " + count
                            + " tiles");
                }
                final XmlIn.Element tile = element.child();
                final int gid = (int) tile.unsigned("gid", 0L);
                tile.close();
                if (gid != 0) {
                    grid.set(x + index % width, y + index / width, gid);
                }
                index++;
            }
            form = element.form(chunkAttributes(x, y, width, height));
        } else {
            final String text = element.text();
            final int[] cells = "csv".equals(kind) ? Cells.parseCsv(text, count)
                    : Cells.parseBase64(text, compression, count);
            keep(kept, x + "," + y, text, cells, kind, compression, width, level);
            form = element.textForm(chunkAttributes(x, y, width, height));
            place(grid, cells, x, y, width);
        }
        return new ChunkRect(x, y, width, height, form);
    }

    /**
     * Tells whether a rectangle of cells lies inside the coordinates a grid holds.
     *
     * @param x      the leftmost column
     * @param y      the top row
     * @param width  the columns
     * @param height the rows
     * @return {@code true} if every cell lies in {@code [-MAX_COORDINATE, MAX_COORDINATE)} on both axes
     */
    static boolean insideGrid(final int x, final int y, final int width, final int height) {
        final long max = Grid.MAX_COORDINATE;
        return x >= -max && y >= -max && (long) x + width <= max && (long) y + height <= max;
    }

    /**
     * Writes a tile layer's {@code <data>}.
     *
     * @param out   the writer
     * @param layer the layer
     * @param grid  the layer's cells
     * @param head  the map's head
     */
    private static void writeData(@NotNull final XmlOut out,
                                  @NotNull final Layer layer,
                                  @NotNull final Grid grid,
                                  @NotNull final MapHead head) {
        final TileData data = layer.data().orElse(TileData.csv());
        final Optional<String> encoding = "xml".equals(data.encoding()) ? Optional.empty()
                : Optional.of(data.encoding());
        out.start("data", dataAttributes(encoding, data.compression()), data.form());
        if (!head.infinite()) {
            writeCells(out, data, "", cellsOf(grid, 0, 0, layer.width(), layer.height()), layer.width(),
                    head.compressionLevel());
        } else {
            final List<int[]> covered = new ArrayList<>();
            for (final ChunkRect chunk : data.chunks()) {
                out.start("chunk", chunkAttributes(chunk.x(), chunk.y(), chunk.width(), chunk.height()), chunk.form());
                writeCells(out, data, chunk.x() + "," + chunk.y(),
                        cellsOf(grid, chunk.x(), chunk.y(), chunk.width(), chunk.height()), chunk.width(),
                        head.compressionLevel());
                out.end();
                covered.add(new int[] {chunk.x(), chunk.y(), chunk.width(), chunk.height()});
            }
            final int chunkWidth = head.editorSettings().map(settings -> settings.chunkWidth()).filter(size -> size > 0)
                    .orElse(DEFAULT_CHUNK);
            final int chunkHeight = head.editorSettings().map(settings -> settings.chunkHeight())
                    .filter(size -> size > 0).orElse(DEFAULT_CHUNK);
            for (final long packed : uncovered(grid, covered, chunkWidth, chunkHeight)) {
                final int x = (int) (packed >> 32) * chunkWidth;
                final int y = (int) packed * chunkHeight;
                out.start("chunk", chunkAttributes(x, y, chunkWidth, chunkHeight), Optional.empty());
                writeCells(out, data, "", cellsOf(grid, x, y, chunkWidth, chunkHeight), chunkWidth,
                        head.compressionLevel());
                out.end();
            }
        }
        out.end();
    }

    /**
     * Writes cells inside a {@code <data>} or {@code <chunk>}: a kept text while the cells are unchanged, else
     * Parison's own.
     *
     * @param out   the writer
     * @param data  how the layer writes its cells
     * @param at    the chunk's place, or empty for a finite layer
     * @param cells the cells, row by row
     * @param width the cells per row
     * @param level the compression level, or -1
     */
    private static void writeCells(@NotNull final XmlOut out,
                                   @NotNull final TileData data,
                                   @NotNull final String at,
                                   @NotNull final int[] cells,
                                   final int width,
                                   final int level) {
        if ("xml".equals(data.encoding())) {
            for (final int cell : cells) {
                out.empty("tile", cell == 0 ? List.of() : List.of(new Attr("gid", Integer.toUnsignedString(cell),
                        false)), Optional.empty());
            }
            return;
        }
        if (!at.isEmpty() || !data.kept().isEmpty()) {
            final String hash = Cells.hash(cells);
            for (final KeptData kept : data.kept()) {
                if (kept.at().equals(at) && kept.cells().equals(hash)) {
                    out.text(kept.text());
                    return;
                }
            }
        }
        out.text(render(cells, data.encoding(), data.compression(), width, level));
    }

    /**
     * Keeps the text of read data if Parison would write the same cells differently.
     *
     * @param kept        the kept texts
     * @param at          the chunk's place, or empty
     * @param text        the text as read
     * @param cells       the cells read from it
     * @param kind        the encoding
     * @param compression the compression
     * @param width       the cells per row
     * @param level       the compression level, or -1
     */
    private static void keep(@NotNull final List<KeptData> kept,
                             @NotNull final String at,
                             @NotNull final String text,
                             @NotNull final int[] cells,
                             @NotNull final String kind,
                             @NotNull final Optional<String> compression,
                             final int width,
                             final int level) {
        if (!text.equals(render(cells, kind, compression, width, level))) {
            kept.add(new KeptData(at, text, Cells.hash(cells)));
        }
    }

    /**
     * Renders cells as Parison writes them.
     *
     * @param cells       the cells
     * @param kind        the encoding, {@code csv} or {@code base64}
     * @param compression the compression
     * @param width       the cells per row
     * @param level       the compression level, or -1
     * @return the text between the tags
     */
    @NotNull
    private static String render(@NotNull final int[] cells,
                                 @NotNull final String kind,
                                 @NotNull final Optional<String> compression,
                                 final int width,
                                 final int level) {
        return "csv".equals(kind) ? Cells.csv(cells, Math.max(1, width)) : Cells.base64(cells, compression, level);
    }

    /**
     * Lists the attributes Tiled writes for {@code <data>}.
     *
     * @param encoding    the encoding, empty for one tile element per cell
     * @param compression the compression
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> dataAttributes(@NotNull final Optional<String> encoding,
                                             @NotNull final Optional<String> compression) {
        return new Attr.Builder().optional("encoding", encoding).optional("compression", compression).build();
    }

    /**
     * Lists the attributes Tiled writes for {@code <chunk>}.
     *
     * @param x      the leftmost column
     * @param y      the top row
     * @param width  the columns
     * @param height the rows
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> chunkAttributes(final int x, final int y, final int width, final int height) {
        return new Attr.Builder().always("x", Integer.toString(x)).always("y", Integer.toString(y))
                .always("width", Integer.toString(width)).always("height", Integer.toString(height)).build();
    }

    /**
     * Puts cells into a grid.
     *
     * @param grid  the grid
     * @param cells the cells, row by row
     * @param x     the column of the first cell
     * @param y     the row of the first cell
     * @param width the cells per row
     */
    private static void place(@NotNull final Grid grid,
                              @NotNull final int[] cells,
                              final int x,
                              final int y,
                              final int width) {
        for (int index = 0; index < cells.length; index++) {
            if (cells[index] != 0) {
                grid.set(x + index % width, y + index / width, cells[index]);
            }
        }
    }

    /**
     * Reads a rectangle of cells from a grid.
     *
     * @param grid   the grid
     * @param x      the leftmost column
     * @param y      the top row
     * @param width  the columns
     * @param height the rows
     * @return the cells, row by row
     */
    @NotNull
    private static int[] cellsOf(@NotNull final Grid grid,
                                 final int x,
                                 final int y,
                                 final int width,
                                 final int height) {
        final long count = (long) width * height;
        if (width < 0 || height < 0 || count > CellBudget.MAX_CELLS) {
            throw new IllegalStateException("The rectangle " + width + " by " + height + " holds more cells than a "
                    + "file may hold; the map's reader refuses such layers and chunks");
        }
        final int[] cells = new int[(int) count];
        for (int row = 0; row < height; row++) {
            for (int column = 0; column < width; column++) {
                cells[row * width + column] = grid.get(x + column, y + row);
            }
        }
        return cells;
    }

    /**
     * Finds the chunks of the map's chunk size that hold cells outside every chunk the file wrote.
     *
     * @param grid        the grid
     * @param covered     the rectangles written, each {x, y, width, height}
     * @param chunkWidth  the chunk width
     * @param chunkHeight the chunk height
     * @return the chunks, each packed as column in the high and row in the low half, by row, then column
     */
    @NotNull
    private static List<Long> uncovered(@NotNull final Grid grid,
                                        @NotNull final List<int[]> covered,
                                        final int chunkWidth,
                                        final int chunkHeight) {
        final PartedContent.Builder<String> parts = PartedContent.builder("");
        grid.toParts(parts, MapApi.TILES, "grid");
        final TreeSet<Long> found = new TreeSet<>(Comparator.comparingInt((Long packed) -> (int) packed.longValue())
                .thenComparingInt(packed -> (int) (packed >> 32)));
        for (final PartKey key : parts.build().keys()) {
            final int[] at = Grid.chunkOf(key, MapApi.TILES, "grid");
            if (at == null) {
                continue;
            }
            for (int row = 0; row < GridChunk.SIZE; row++) {
                for (int column = 0; column < GridChunk.SIZE; column++) {
                    final int x = at[0] * GridChunk.SIZE + column;
                    final int y = at[1] * GridChunk.SIZE + row;
                    if (grid.get(x, y) != 0 && !isCovered(covered, x, y)) {
                        found.add(((long) Math.floorDiv(x, chunkWidth) << 32)
                                | (Math.floorDiv(y, chunkHeight) & 0xFFFF_FFFFL));
                    }
                }
            }
        }
        return new ArrayList<>(found);
    }

    /**
     * Tells whether a cell lies in one of the rectangles written.
     *
     * @param covered the rectangles
     * @param x       the column
     * @param y       the row
     * @return {@code true} if one holds it
     */
    private static boolean isCovered(@NotNull final List<int[]> covered, final int x, final int y) {
        for (final int[] rect : covered) {
            if (x >= rect[0] && y >= rect[1] && x < rect[0] + rect[2] && y < rect[1] + rect[3]) {
                return true;
            }
        }
        return false;
    }

    /**
     * Returns a layer with a form.
     *
     * @param layer the layer without one
     * @param form  the form, possibly empty
     * @return the layer with the form
     */
    @NotNull
    private static Layer withForm(@NotNull final Layer layer, @NotNull final Optional<SourceForm> form) {
        if (form.isEmpty()) {
            return layer;
        }
        return new Layer(layer.id(), layer.tmxId(), layer.kind(), layer.name(), layer.className(), layer.width(),
                layer.height(), layer.visible(), layer.locked(), layer.opacity(), layer.tintColor(), layer.offsetX(),
                layer.offsetY(), layer.parallaxX(), layer.parallaxY(), layer.mode(), layer.properties(), layer.data(),
                layer.color(), layer.drawOrder(), layer.image(), layer.repeatX(), layer.repeatY(), layer.layers(),
                layer.spec(), layer.variant(), form);
    }

    /**
     * The attributes every layer has, as read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Common {

        /**
         * Tiled's id.
         */
        private final int tmxId;

        /**
         * The name.
         */
        @NotNull
        private final String name;

        /**
         * The class.
         */
        @NotNull
        private final String className;

        /**
         * The columns of a tile layer.
         */
        private final int width;

        /**
         * The rows of a tile layer.
         */
        private final int height;

        /**
         * Whether the layer is shown.
         */
        private final boolean visible;

        /**
         * Whether the layer is locked.
         */
        private final boolean locked;

        /**
         * The opacity.
         */
        private final double opacity;

        /**
         * The tint color.
         */
        @NotNull
        private final Optional<String> tint;

        /**
         * The horizontal offset.
         */
        private final double offsetX;

        /**
         * The vertical offset.
         */
        private final double offsetY;

        /**
         * The horizontal parallax factor.
         */
        private final double parallaxX;

        /**
         * The vertical parallax factor.
         */
        private final double parallaxY;

        /**
         * The blend mode.
         */
        @NotNull
        private final Optional<String> mode;

        /**
         * Reads the common attributes of an element.
         *
         * @param element the element
         * @param tiles   whether it is a tile layer, which has a size
         */
        private Common(@NotNull final XmlIn.Element element, final boolean tiles) {
            this.tmxId = element.integer("id", 0);
            this.name = element.string("name", "");
            this.className = element.string("class", "");
            this.width = tiles ? element.integer("width", 0) : 0;
            this.height = tiles ? element.integer("height", 0) : 0;
            this.visible = element.flag("visible", true);
            this.locked = element.flag("locked", false);
            this.opacity = element.number("opacity", 1.0);
            this.tint = element.optional("tintcolor");
            this.offsetX = element.number("offsetx", 0.0);
            this.offsetY = element.number("offsety", 0.0);
            this.parallaxX = element.number("parallaxx", 1.0);
            this.parallaxY = element.number("parallaxy", 1.0);
            this.mode = element.optional("mode");
            if (this.tmxId < 0 || this.width < 0 || this.height < 0) {
                throw new TiledException("<" + element.name() + "> has a negative id or size");
            }
            if (!(this.opacity >= 0.0 && this.opacity <= 1.0)) {
                throw element.problem("opacity", "it lies outside 0 to 1");
            }
        }

        /**
         * Reads the common attributes of an element.
         *
         * @param element the element
         * @param tiles   whether it is a tile layer
         * @return the attributes
         */
        @NotNull
        static Common read(@NotNull final XmlIn.Element element, final boolean tiles) {
            return new Common(element, tiles);
        }

        /**
         * Builds the layer with a new stable id.
         *
         * @param kind       the kind
         * @param properties the properties
         * @param data       a tile layer's data
         * @param color      an object layer's color
         * @param drawOrder  an object layer's draw order
         * @param image      an image layer's image
         * @param repeatX    whether an image layer repeats horizontally
         * @param repeatY    whether an image layer repeats vertically
         * @param layers     a group's layers
         * @param form       the form
         * @return the layer
         */
        @NotNull
        Layer layer(@NotNull final LayerKind kind,
                    @NotNull final List<Property> properties,
                    @NotNull final Optional<TileData> data,
                    @NotNull final Optional<String> color,
                    @NotNull final Optional<String> drawOrder,
                    @NotNull final Optional<Image> image,
                    final boolean repeatX,
                    final boolean repeatY,
                    @NotNull final List<Layer> layers,
                    @NotNull final Optional<SourceForm> form) {
            return new Layer(StableIds.next(), this.tmxId, kind, this.name, this.className, this.width, this.height,
                    this.visible, this.locked, this.opacity, this.tint, this.offsetX, this.offsetY, this.parallaxX,
                    this.parallaxY, this.mode, properties, data, color, drawOrder, image, repeatX, repeatY, layers,
                    Optional.empty(), Optional.empty(), form);
        }
    }
}
