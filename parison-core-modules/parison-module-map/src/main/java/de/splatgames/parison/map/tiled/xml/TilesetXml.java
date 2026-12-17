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

import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.form.SourceForm;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tileset.Frame;
import de.splatgames.parison.map.api.tileset.Image;
import de.splatgames.parison.map.api.tileset.Tile;
import de.splatgames.parison.map.api.tileset.TileCollision;
import de.splatgames.parison.map.api.tileset.TileGrid;
import de.splatgames.parison.map.api.tileset.TileOffset;
import de.splatgames.parison.map.api.tileset.TileRect;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.Transformations;
import de.splatgames.parison.map.api.tileset.terrain.WangColor;
import de.splatgames.parison.map.api.tileset.terrain.WangSet;
import de.splatgames.parison.map.api.tileset.terrain.WangTile;
import de.splatgames.parison.map.tiled.Io;
import de.splatgames.parison.map.tiled.Target;
import de.splatgames.parison.map.tiled.TiledNumbers;
import de.splatgames.parison.module.api.reference.AssetRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;

/**
 * Reads and writes Tiled's {@code <tileset>}, as the root of a TSX file or embedded in a map, and its images.
 *
 * <p>Tiled writes a tileset's children in the order tile offset, grid, transformations, properties, image, tiles,
 * wang sets, and a tile's in the order properties, image, collision shapes, animation. An image of a tile is written
 * with its size first, an image of a tileset or image layer with its path first, as Tiled does.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TilesetXml {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private TilesetXml() {
    }

    /**
     * Reads a whole TSX file.
     *
     * @param text the file as text
     * @param io   the context; its version is replaced by the file's
     * @return the tileset
     */
    @NotNull
    public static Tileset readFile(@NotNull final String text, @NotNull final Io io) {
        final XmlIn in = new XmlIn(text);
        final XmlIn.Element root = in.root("tileset");
        final Optional<String> version = root.optional("version");
        return read(root, io.withVersion(version.orElse("1.10")), version, OptionalInt.empty(), () -> {
            in.finish();
            return in.file();
        });
    }

    /**
     * Writes a whole TSX file.
     *
     * @param tileset the tileset
     * @param io      the context, with the version to write
     * @return the file's bytes
     */
    @NotNull
    public static byte[] writeFile(@NotNull final Tileset tileset, @NotNull final Io io) {
        final XmlOut out = new XmlOut(tileset.file());
        write(out, tileset, io, OptionalInt.empty());
        return out.finish();
    }

    /**
     * Reads a {@code <tileset>} element whose attributes the caller may have read in part.
     *
     * @param element  the element
     * @param io       the context, with the version of the file
     * @param version  the format version the element names, for a TSX file
     * @param firstGid the first gid the element names, for a tileset embedded in a map
     * @param file     the layout of the file, asked once the element is read to its end: a TSX file's, or Tiled's for
     *                 an embedded tileset
     * @return the tileset
     */
    @NotNull
    static Tileset read(@NotNull final XmlIn.Element element,
                        @NotNull final Io io,
                        @NotNull final Optional<String> version,
                        @NotNull final OptionalInt firstGid,
                        @NotNull final Supplier<FileForm> file) {
        final Optional<String> tiledVersion = element.optional("tiledversion");
        final String name = element.string("name", "");
        final String className = element.string("class", "");
        final int tileWidth = element.integer("tilewidth", 0);
        final int tileHeight = element.integer("tileheight", 0);
        final int spacing = element.integer("spacing", 0);
        final int margin = element.integer("margin", 0);
        final int tileCount = element.integer("tilecount", 0);
        final int columns = element.integer("columns", 0);
        final Optional<String> background = element.optional("backgroundcolor");
        final Optional<String> alignment = element.optional("objectalignment");
        final Optional<String> renderSize = element.optional("tilerendersize");
        final Optional<String> fillMode = element.optional("fillmode");
        Optional<TileOffset> offset = Optional.empty();
        Optional<TileGrid> grid = Optional.empty();
        Optional<Transformations> transformations = Optional.empty();
        List<Property> properties = List.of();
        Optional<Image> image = Optional.empty();
        final List<Tile> tiles = new ArrayList<>();
        final List<WangSet> wangSets = new ArrayList<>();
        while (element.next()) {
            switch (element.childName()) {
                case "tileoffset" -> offset = Optional.of(readOffset(element.child()));
                case "grid" -> grid = Optional.of(readGrid(element.child()));
                case "transformations" -> transformations = Optional.of(readTransformations(element.child()));
                case "properties" -> {
                    element.expectProperties((offset.isPresent() ? 1 : 0) + (grid.isPresent() ? 1 : 0)
                            + (transformations.isPresent() ? 1 : 0));
                    properties = PropertiesXml.read(element.child(), io);
                }
                case "image" -> image = Optional.of(readImage(element.child(), io, false));
                case "tile" -> tiles.add(readTile(element.child(), io));
                case "wangsets" -> wangSets.addAll(readWangSets(element.child(), io));
                default -> element.keep();
            }
        }
        final Tileset plain = new Tileset(version, tiledVersion, name, className, tileWidth, tileHeight, spacing,
                margin, tileCount, columns, alignment, renderSize, fillMode, background, image, offset, grid,
                properties, wangSets, transformations, tiles, Optional.empty(), FileForm.XML);
        final Optional<SourceForm> form = element.form(attributes(plain, io, firstGid));
        return new Tileset(version, tiledVersion, name, className, tileWidth, tileHeight, spacing, margin, tileCount,
                columns, alignment, renderSize, fillMode, background, image, offset, grid, properties, wangSets,
                transformations, tiles, form, file.get());
    }

    /**
     * Writes a {@code <tileset>} element.
     *
     * @param out      the writer
     * @param tileset  the tileset
     * @param io       the context, with the version to write
     * @param firstGid the first gid, for a tileset embedded in a map
     */
    static void write(@NotNull final XmlOut out,
                      @NotNull final Tileset tileset,
                      @NotNull final Io io,
                      @NotNull final OptionalInt firstGid) {
        out.start("tileset", attributes(tileset, io, firstGid), tileset.form());
        tileset.tileOffset().ifPresent(offset -> out.empty("tileoffset", new Attr.Builder()
                .always("x", Integer.toString(offset.x())).always("y", Integer.toString(offset.y())).build(),
                offset.form()));
        tileset.grid().ifPresent(grid -> out.empty("grid", gridAttributes(grid), grid.form()));
        tileset.transformations().ifPresent(value -> out.empty("transformations", transformationAttributes(value),
                value.form()));
        PropertiesXml.write(out, tileset.properties(), io);
        tileset.image().ifPresent(image -> writeImage(out, image, io, false));
        for (final Tile tile : tileset.tiles()) {
            if (!onlyPayloads(tile)) {
                writeTile(out, tile, io);
            }
        }
        if (!tileset.wangSets().isEmpty()) {
            out.start("wangsets", List.of(), Optional.empty());
            for (final WangSet set : tileset.wangSets()) {
                writeWangSet(out, set, io);
            }
            out.end();
        }
        out.end();
    }

    /**
     * Lists the attributes Tiled writes for a tileset.
     *
     * @param tileset  the tileset
     * @param io       the context, with the version
     * @param firstGid the first gid of an embedded tileset
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> attributes(@NotNull final Tileset tileset,
                                         @NotNull final Io io,
                                         @NotNull final OptionalInt firstGid) {
        final boolean nineOrLater = Target.writesClasses(io.version());
        return new Attr.Builder()
                .unless("version", io.version(), tileset.version().isEmpty())
                .optional("tiledversion", tileset.tiledVersion())
                .unless("firstgid", firstGid.isPresent() ? Integer.toString(firstGid.getAsInt()) : "",
                        firstGid.isEmpty())
                .always("name", tileset.name())
                .unless("class", tileset.className(), !nineOrLater || tileset.className().isEmpty())
                .always("tilewidth", Integer.toString(tileset.tileWidth()))
                .always("tileheight", Integer.toString(tileset.tileHeight()))
                .integer("spacing", tileset.spacing(), 0)
                .integer("margin", tileset.margin(), 0)
                .always("tilecount", Integer.toString(tileset.tileCount()))
                .always("columns", Integer.toString(tileset.columns()))
                .optional("backgroundcolor", tileset.backgroundColor())
                .optional("objectalignment", tileset.objectAlignment())
                .unless("tilerendersize", tileset.tileRenderSize().orElse(""),
                        !nineOrLater || tileset.tileRenderSize().isEmpty())
                .unless("fillmode", tileset.fillMode().orElse(""), !nineOrLater || tileset.fillMode().isEmpty())
                .build();
    }

    /**
     * Reads an {@code <image>}.
     *
     * @param element the element
     * @param io      the context
     * @param ofTile  whether it is the image of one tile, which Tiled writes with its size first
     * @return the image
     */
    @NotNull
    static Image readImage(@NotNull final XmlIn.Element element, @NotNull final Io io, final boolean ofTile) {
        final Optional<String> format = element.optional("format");
        final String source = element.string("source", "");
        final Optional<String> trans = element.optional("trans");
        final int width = element.integer("width", 0);
        final int height = element.integer("height", 0);
        final Optional<AssetRef> file = io.asset(source);
        final Image plain = new Image(source, file, format, trans, width, height, List.of(), Optional.empty());
        final Optional<SourceForm> form = element.form(imageAttributes(plain, source, ofTile));
        return form.isEmpty() ? plain : new Image(source, file, format, trans, width, height, List.of(), form);
    }

    /**
     * Writes an {@code <image>}.
     *
     * @param out    the writer
     * @param image  the image
     * @param io     the context
     * @param ofTile whether it is the image of one tile
     */
    static void writeImage(@NotNull final XmlOut out,
                           @NotNull final Image image,
                           @NotNull final Io io,
                           final boolean ofTile) {
        out.empty("image", imageAttributes(image, io.assetPath(image.file(), image.source()), ofTile), image.form());
    }

    /**
     * Lists the attributes Tiled writes for an image.
     *
     * @param image  the image
     * @param source the path to write
     * @param ofTile whether it is the image of one tile
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> imageAttributes(@NotNull final Image image,
                                              @NotNull final String source,
                                              final boolean ofTile) {
        final Attr.Builder attrs = new Attr.Builder();
        if (ofTile) {
            attrs.integer("width", image.width(), 0).integer("height", image.height(), 0);
        }
        attrs.optional("format", image.format()).text("source", source).optional("trans", image.trans());
        if (!ofTile) {
            attrs.integer("width", image.width(), 0).integer("height", image.height(), 0);
        }
        return attrs.build();
    }

    /**
     * Reads a {@code <tile>} of a tileset.
     *
     * @param element the element
     * @param io      the context
     * @return the tile
     */
    @NotNull
    private static Tile readTile(@NotNull final XmlIn.Element element, @NotNull final Io io) {
        final int id = element.integer("id", 0);
        final String type = element.string(Target.classAttribute(io.version()), "");
        final double probability = element.number("probability", 1.0);
        final String x = element.raw("x");
        final String y = element.raw("y");
        final String width = element.raw("width");
        final String height = element.raw("height");
        Optional<TileRect> rect = Optional.empty();
        if (x != null || y != null || width != null || height != null) {
            try {
                rect = Optional.of(new TileRect(x == null ? 0 : TiledNumbers.parseInt(x),
                        y == null ? 0 : TiledNumbers.parseInt(y), width == null ? 0 : TiledNumbers.parseInt(width),
                        height == null ? 0 : TiledNumbers.parseInt(height)));
            } catch (final IllegalArgumentException exception) {
                throw element.problem("x", "the tile's rectangle is not four whole numbers of at least 0");
            }
        }
        List<Property> properties = List.of();
        Optional<Image> image = Optional.empty();
        Optional<TileCollision> collision = Optional.empty();
        final List<Frame> animation = new ArrayList<>();
        Optional<SourceForm> animationForm = Optional.empty();
        while (element.next()) {
            switch (element.childName()) {
                case "properties" -> properties = PropertiesXml.read(element.child(), io);
                case "image" -> image = Optional.of(readImage(element.child(), io, true));
                case "objectgroup" -> collision = Optional.of(readCollision(element.child(), io));
                case "animation" -> {
                    final XmlIn.Element frames = element.child();
                    while (frames.next()) {
                        if ("frame".equals(frames.childName())) {
                            animation.add(readFrame(frames.child()));
                        } else {
                            frames.keep();
                        }
                    }
                    animationForm = frames.form(List.of());
                }
                default -> element.keep();
            }
        }
        final Tile plain = new Tile(id, type, probability, rect, properties, image, collision, animation,
                Optional.empty(), animationForm);
        final Optional<SourceForm> form = element.form(tileAttributes(plain, io));
        return form.isEmpty() ? plain : new Tile(id, type, probability, rect, properties, image, collision, animation,
                form, animationForm);
    }

    /**
     * Tells whether a tile is in the tileset only for the payloads other modules keep on it, such as a collision mask
     * of a tile Tiled has nothing to say about. Tiled's files never carry payloads, so such a tile is not written, and
     * the file stays what Tiled would write.
     *
     * @param tile the tile
     * @return {@code true} if the tile has payloads and nothing a TSX file carries
     */
    static boolean onlyPayloads(@NotNull final Tile tile) {
        return !tile.payloads().isEmpty() && tile.type().isEmpty() && tile.probability() == 1.0
                && tile.rect().isEmpty() && tile.properties().isEmpty() && tile.image().isEmpty()
                && tile.collision().isEmpty() && tile.animation().isEmpty() && tile.form().isEmpty()
                && tile.animationForm().isEmpty();
    }

    /**
     * Writes a {@code <tile>} of a tileset.
     *
     * @param out  the writer
     * @param tile the tile
     * @param io   the context
     */
    private static void writeTile(@NotNull final XmlOut out, @NotNull final Tile tile, @NotNull final Io io) {
        out.start("tile", tileAttributes(tile, io), tile.form());
        PropertiesXml.write(out, tile.properties(), io);
        tile.image().ifPresent(image -> writeImage(out, image, io, true));
        tile.collision().ifPresent(collision -> LayersXml.writeObjectGroup(out, collision.layer(),
                collision.objects(), io));
        if (!tile.animation().isEmpty() || tile.animationForm().isPresent()) {
            out.start("animation", List.of(), tile.animationForm());
            for (final Frame frame : tile.animation()) {
                out.empty("frame", frameAttributes(frame), frame.form());
            }
            out.end();
        }
        out.end();
    }

    /**
     * Lists the attributes Tiled writes for a tile.
     *
     * @param tile the tile
     * @param io   the context
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> tileAttributes(@NotNull final Tile tile, @NotNull final Io io) {
        final boolean rect = tile.rect().isPresent() && Target.writesClasses(io.version());
        final TileRect area = tile.rect().orElse(new TileRect(0, 0, 0, 0));
        return new Attr.Builder()
                .always("id", Integer.toString(tile.id()))
                .text(Target.classAttribute(io.version()), tile.type())
                .number("probability", tile.probability(), 1.0)
                .unless("x", Integer.toString(area.x()), !rect)
                .unless("y", Integer.toString(area.y()), !rect)
                .unless("width", Integer.toString(area.width()), !rect)
                .unless("height", Integer.toString(area.height()), !rect)
                .build();
    }

    /**
     * Reads the collision shapes of a tile.
     *
     * @param element the {@code <objectgroup>}
     * @param io      the context
     * @return the shapes
     */
    @NotNull
    private static TileCollision readCollision(@NotNull final XmlIn.Element element, @NotNull final Io io) {
        final List<MapObject> objects = new ArrayList<>();
        final Layer layer = LayersXml.readObjectGroup(element, io, objects);
        return new TileCollision(layer, objects);
    }

    /**
     * Reads a {@code <frame>}.
     *
     * @param element the element
     * @return the frame
     */
    @NotNull
    private static Frame readFrame(@NotNull final XmlIn.Element element) {
        final int tileId = element.integer("tileid", 0);
        final int duration = element.integer("duration", 0);
        final Frame plain = new Frame(tileId, duration, Optional.empty());
        final Optional<SourceForm> form = element.form(frameAttributes(plain));
        return form.isEmpty() ? plain : new Frame(tileId, duration, form);
    }

    /**
     * Lists the attributes Tiled writes for a frame.
     *
     * @param frame the frame
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> frameAttributes(@NotNull final Frame frame) {
        return new Attr.Builder().always("tileid", Integer.toString(frame.tileId()))
                .always("duration", Integer.toString(frame.duration())).build();
    }

    /**
     * Reads a {@code <tileoffset>}.
     *
     * @param element the element
     * @return the offset
     */
    @NotNull
    private static TileOffset readOffset(@NotNull final XmlIn.Element element) {
        final int x = element.integer("x", 0);
        final int y = element.integer("y", 0);
        final Optional<SourceForm> form = element.form(new Attr.Builder().always("x", Integer.toString(x))
                .always("y", Integer.toString(y)).build());
        return new TileOffset(x, y, form);
    }

    /**
     * Reads a {@code <grid>}.
     *
     * @param element the element
     * @return the grid
     */
    @NotNull
    private static TileGrid readGrid(@NotNull final XmlIn.Element element) {
        final String orientation = element.string("orientation", "orthogonal");
        final int width = element.integer("width", 0);
        final int height = element.integer("height", 0);
        final TileGrid plain = new TileGrid(orientation, width, height, Optional.empty());
        return new TileGrid(orientation, width, height, element.form(gridAttributes(plain)));
    }

    /**
     * Lists the attributes Tiled writes for a grid.
     *
     * @param grid the grid
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> gridAttributes(@NotNull final TileGrid grid) {
        return new Attr.Builder().always("orientation", grid.orientation())
                .always("width", Integer.toString(grid.width())).always("height", Integer.toString(grid.height()))
                .build();
    }

    /**
     * Reads a {@code <transformations>}.
     *
     * @param element the element
     * @return the transformations
     */
    @NotNull
    private static Transformations readTransformations(@NotNull final XmlIn.Element element) {
        final boolean hflip = element.flag("hflip", false);
        final boolean vflip = element.flag("vflip", false);
        final boolean rotate = element.flag("rotate", false);
        final boolean prefer = element.flag("preferuntransformed", false);
        final Transformations plain = new Transformations(hflip, vflip, rotate, prefer, Optional.empty());
        return new Transformations(hflip, vflip, rotate, prefer, element.form(transformationAttributes(plain)));
    }

    /**
     * Lists the attributes Tiled writes for transformations.
     *
     * @param value the transformations
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> transformationAttributes(@NotNull final Transformations value) {
        return new Attr.Builder().always("hflip", value.hflip() ? "1" : "0").always("vflip", value.vflip() ? "1" : "0")
                .always("rotate", value.rotate() ? "1" : "0")
                .always("preferuntransformed", value.preferUntransformed() ? "1" : "0").build();
    }

    /**
     * Reads a {@code <wangsets>} element.
     *
     * @param element the element
     * @param io      the context
     * @return the wang sets
     */
    @NotNull
    private static List<WangSet> readWangSets(@NotNull final XmlIn.Element element, @NotNull final Io io) {
        final List<WangSet> sets = new ArrayList<>();
        while (element.next()) {
            if ("wangset".equals(element.childName())) {
                sets.add(readWangSet(element.child(), io));
            } else {
                element.keep();
            }
        }
        return sets;
    }

    /**
     * Reads a {@code <wangset>}.
     *
     * @param element the element
     * @param io      the context
     * @return the wang set
     */
    @NotNull
    private static WangSet readWangSet(@NotNull final XmlIn.Element element, @NotNull final Io io) {
        final String name = element.string("name", "");
        final String className = element.string("class", "");
        final String type = element.string("type", "corner");
        final int tile = element.integer("tile", -1);
        List<Property> properties = List.of();
        final List<WangColor> colors = new ArrayList<>();
        final List<WangTile> tiles = new ArrayList<>();
        while (element.next()) {
            switch (element.childName()) {
                case "properties" -> properties = PropertiesXml.read(element.child(), io);
                case "wangcolor" -> colors.add(readWangColor(element.child(), io));
                case "wangtile" -> {
                    final XmlIn.Element child = element.child();
                    final int tileId = child.integer("tileid", 0);
                    final String wangId = child.string("wangid", "");
                    final WangTile plain = new WangTile(tileId, wangId, Optional.empty());
                    tiles.add(new WangTile(tileId, wangId, child.form(wangTileAttributes(plain))));
                }
                default -> element.keep();
            }
        }
        final WangSet plain = new WangSet(name, className, type, tile, properties, colors, tiles, Optional.empty());
        // Tiled's place for the properties is after every color and tile.
        element.expectProperties(colors.size() + tiles.size());
        return new WangSet(name, className, type, tile, properties, colors, tiles,
                element.form(wangSetAttributes(plain, io)));
    }

    /**
     * Writes a {@code <wangset>}.
     *
     * @param out the writer
     * @param set the wang set
     * @param io  the context
     */
    private static void writeWangSet(@NotNull final XmlOut out, @NotNull final WangSet set, @NotNull final Io io) {
        out.start("wangset", wangSetAttributes(set, io), set.form());
        // Tiled writes a wang set's properties after its colors and tiles; a file that put them elsewhere keeps its
        // place through the form.
        final boolean placed = set.form().flatMap(SourceForm::propertiesAt).isPresent();
        if (placed) {
            PropertiesXml.write(out, set.properties(), io);
        }
        for (final WangColor color : set.colors()) {
            out.start("wangcolor", wangColorAttributes(color, io), color.form());
            PropertiesXml.write(out, color.properties(), io);
            out.end();
        }
        for (final WangTile tile : set.tiles()) {
            out.empty("wangtile", wangTileAttributes(tile), tile.form());
        }
        if (!placed) {
            PropertiesXml.write(out, set.properties(), io);
        }
        out.end();
    }

    /**
     * Reads a {@code <wangcolor>}.
     *
     * @param element the element
     * @param io      the context
     * @return the color
     */
    @NotNull
    private static WangColor readWangColor(@NotNull final XmlIn.Element element, @NotNull final Io io) {
        final String name = element.string("name", "");
        final String className = element.string("class", "");
        final String color = element.string("color", "");
        final int tile = element.integer("tile", -1);
        final double probability = element.number("probability", 1.0);
        List<Property> properties = List.of();
        while (element.next()) {
            if ("properties".equals(element.childName())) {
                properties = PropertiesXml.read(element.child(), io);
            } else {
                element.keep();
            }
        }
        final WangColor plain = new WangColor(name, className, color, tile, probability, properties,
                Optional.empty());
        return new WangColor(name, className, color, tile, probability, properties,
                element.form(wangColorAttributes(plain, io)));
    }

    /**
     * Lists the attributes Tiled writes for a wang set.
     *
     * @param set the wang set
     * @param io  the context
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> wangSetAttributes(@NotNull final WangSet set, @NotNull final Io io) {
        return new Attr.Builder().always("name", set.name())
                .unless("class", set.className(), !Target.writesClasses(io.version()) || set.className().isEmpty())
                .always("type", set.type()).always("tile", Integer.toString(set.tile())).build();
    }

    /**
     * Lists the attributes Tiled writes for a wang color.
     *
     * @param color the color
     * @param io    the context
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> wangColorAttributes(@NotNull final WangColor color, @NotNull final Io io) {
        return new Attr.Builder().always("name", color.name())
                .unless("class", color.className(),
                        !Target.writesClasses(io.version()) || color.className().isEmpty())
                .always("color", color.color()).always("tile", Integer.toString(color.tile()))
                .always("probability", TiledNumbers.format(color.probability())).build();
    }

    /**
     * Lists the attributes Tiled writes for a wang tile.
     *
     * @param tile the wang tile
     * @return the attributes, in Tiled's order
     */
    @NotNull
    private static List<Attr> wangTileAttributes(@NotNull final WangTile tile) {
        return new Attr.Builder().always("tileid", Integer.toString(tile.tileId())).always("wangid", tile.wangId())
                .build();
    }
}
