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
package de.splatgames.parison.glazz2d.world;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Splits a map's TMX file into the chunk files of a Glazz2D world: 64 by 64 tiles each, with the map's tilesets,
 * layers and properties, and every object placed by its kind.
 *
 * <h2>Placement</h2>
 * <ul>
 *   <li>Chunk (cx, cy) covers the tiles {@code [64 cx, 64 cx + 64) × [64 cy, 64 cy + 64)}. Only chunks with a tile or
 *       an object are written; a chunk file is always 64 by 64 tiles, the part beyond the map stays empty.</li>
 *   <li>Every chunk has the map's tilesets with the same first gids (their sources relative to the chunk folder), the
 *       same layers in the same order with the same ids, attributes and properties, object layers even when empty.</li>
 *   <li>Tile objects go whole to the chunk of their foot pixel, the bottom center {@code (x + w/2, y - 1)}, and may
 *       overhang into the neighbors.</li>
 *   <li>Rectangles of the clipped layers (collision, the season collision and the ambient zones) are cut at the chunk
 *       lines. The first piece keeps the object's id; further pieces get fresh ids from {@value #SPLIT_ID_BASE} up,
 *       or from the map's next object id if that is higher. Parts outside the map stay with the border chunk.</li>
 *   <li>Every other object goes whole to the chunk of its center: a trigger cut in two would fire twice.</li>
 *   <li>Coordinates are local to the chunk; numbers are written exactly, without a trailing zero or exponent.</li>
 *   <li>A chunk's map properties are {@code chunk_x}, {@code chunk_y}, {@code master} (the map's file name),
 *       {@code master_width}, {@code master_height} and {@code split_id_base}, then, for the part of an infinite map,
 *       {@code origin_x} and {@code origin_y}, then the map's own, in its order.</li>
 * </ul>
 *
 * <h2>The part of an infinite map</h2>
 * An infinite map is split from the smallest rectangle that holds something ({@link ContentBounds}), given as a
 * finite master whose tile (0, 0) is the rectangle's first tile. The chunks are cut from that tile on, so
 * {@code chunk_x} and {@code chunk_y} count from the rectangle, and {@code master_width} and {@code master_height} are
 * its size. {@code origin_x} and {@code origin_y} (type {@code int}) are the rectangle's first column and row in the
 * map's own tile coordinates, so a tile at column {@code c} of chunk {@code cx} lies at column
 * {@code origin_x + 64 cx + c} of the map. The world file places every chunk where its first tile lies in the map's
 * own pixels, which may be negative.
 * The rules, the attribute order and the number forms are those the engine's world has always been built with, so a
 * map that has not changed gives the same chunk files byte for byte.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ChunkSplit {

    /**
     * The tiles per side of a chunk.
     */
    static final int CHUNK_TILES = 64;

    /**
     * The first fresh id of a clipped piece, far above every id a map gives its objects, so adding objects does not
     * shift the pieces' ids.
     */
    static final int SPLIT_ID_BASE = 1_000_000;

    /**
     * A millionth of a pixel, which the right and bottom edges of a clipped rectangle are moved in by, so a rectangle
     * that ends on a chunk line is not cut into an empty piece.
     */
    @NotNull
    private static final BigDecimal EPSILON = new BigDecimal("0.000001");

    /**
     * Two, which halves a size exactly.
     */
    @NotNull
    private static final BigDecimal TWO = BigDecimal.valueOf(2);

    /**
     * The names of the object layers whose rectangles are clipped.
     */
    @NotNull
    private final Set<String> clipped;

    /**
     * Creates a split.
     *
     * @param clipped the names of the object layers whose rectangles are cut at the chunk lines
     * @throws NullPointerException if {@code clipped} is {@code null}
     */
    ChunkSplit(@NotNull final Set<String> clipped) {
        this.clipped = Set.copyOf(Objects.requireNonNull(clipped, "clipped"));
    }

    /**
     * Splits a map.
     *
     * @param master     the map's TMX file as a tree
     * @param masterName the map's file name, written as {@code master}
     * @param stem       the chunk files' stem, {@code <stem>_<cx>_<cy>.tmx}
     * @param cells      the cells of a tile layer whose data is not CSV, by its element, as {@code width × height}
     *                   unsigned values row by row; or {@code null} when it has none
     * @return the chunks, by row, then by column
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if the map's size or a number is not readable, or a layer's cells are missing
     */
    @NotNull
    List<Chunk> split(@NotNull final XmlTree.Element master,
                      @NotNull final String masterName,
                      @NotNull final String stem,
                      @NotNull final Function<XmlTree.Element, int @Nullable []> cells) {
        return this.split(master, masterName, stem, cells, null);
    }

    /**
     * Splits a map, or the part of an infinite map that holds something.
     *
     * @param master     the map's TMX file as a tree; for the part of an infinite map a finite tree of the part's
     *                   size whose tile (0, 0) is the part's first tile
     * @param masterName the map's file name, written as {@code master}
     * @param stem       the chunk files' stem, {@code <stem>_<cx>_<cy>.tmx}
     * @param cells      the cells of a tile layer whose data is not CSV, by its element, as {@code width × height}
     *                   unsigned values row by row; or {@code null} when it has none
     * @param origin     where the part lies in the infinite map, or {@code null} for a finite map
     * @return the chunks, by row, then by column, each at its place in the map's own pixels
     * @throws NullPointerException if an argument but {@code origin} is {@code null}
     * @throws IllegalArgumentException if the map's size or a number is not readable, or a layer's cells are missing
     */
    @NotNull
    List<Chunk> split(@NotNull final XmlTree.Element master,
                      @NotNull final String masterName,
                      @NotNull final String stem,
                      @NotNull final Function<XmlTree.Element, int @Nullable []> cells,
                      @Nullable final ContentBounds origin) {
        Objects.requireNonNull(master, "master");
        Objects.requireNonNull(masterName, "masterName");
        Objects.requireNonNull(stem, "stem");
        Objects.requireNonNull(cells, "cells");
        final int tileWidth = integer(master, "tilewidth");
        final int tileHeight = integer(master, "tileheight");
        final int width = integer(master, "width");
        final int height = integer(master, "height");
        final int columns = -Math.floorDiv(-width, CHUNK_TILES);
        final int rows = -Math.floorDiv(-height, CHUNK_TILES);
        final int chunkPixelsX = CHUNK_TILES * tileWidth;
        final int chunkPixelsY = CHUNK_TILES * tileHeight;
        final BigDecimal pixelsX = BigDecimal.valueOf(chunkPixelsX);
        final BigDecimal pixelsY = BigDecimal.valueOf(chunkPixelsY);
        final long baseId = Math.max(SPLIT_ID_BASE, Long.parseLong(attribute(master, "nextobjectid")));
        long fresh = baseId;

        final Map<Long, Content> content = new HashMap<>();
        final Map<String, int[]> layers = new HashMap<>();
        for (final XmlTree.Element element : master.children) {
            if (element.tag.equals("layer")) {
                final int[] values = layerCells(element, width, height, cells);
                layers.put(element.attribute("name"), values);
                for (int index = 0; index < values.length; index++) {
                    if (values[index] != 0) {
                        content(content, (index % width) / CHUNK_TILES, (index / width) / CHUNK_TILES);
                    }
                }
            } else if (element.tag.equals("objectgroup")) {
                final String group = element.attribute("name");
                for (final XmlTree.Element object : element.children("object")) {
                    final BigDecimal x = number(object, "x", null);
                    final BigDecimal y = number(object, "y", null);
                    final BigDecimal w = number(object, "width", BigDecimal.ZERO);
                    final BigDecimal h = number(object, "height", BigDecimal.ZERO);
                    if (object.attribute("gid") != null) {
                        final BigDecimal footX = x.add(w.divide(TWO));
                        final BigDecimal footY = y.subtract(BigDecimal.ONE);
                        content(content, clamp(footX, pixelsX, columns), clamp(footY, pixelsY, rows))
                                .add(group, object);
                    } else if (this.isClipped(group) && object.child("polygon") == null
                            && object.child("ellipse") == null && object.child("point") == null
                            && w.signum() > 0 && h.signum() > 0) {
                        final int c0 = clamp(x, pixelsX, columns);
                        final int c1 = clamp(x.add(w).subtract(EPSILON), pixelsX, columns);
                        final int r0 = clamp(y, pixelsY, rows);
                        final int r1 = clamp(y.add(h).subtract(EPSILON), pixelsY, rows);
                        boolean first = true;
                        for (int cy = r0; cy <= r1; cy++) {
                            for (int cx = c0; cx <= c1; cx++) {
                                final BigDecimal a = cx == c0 ? x : BigDecimal.valueOf((long) cx * chunkPixelsX);
                                final BigDecimal b = cx == c1 ? x.add(w)
                                        : BigDecimal.valueOf((long) (cx + 1) * chunkPixelsX);
                                final BigDecimal c = cy == r0 ? y : BigDecimal.valueOf((long) cy * chunkPixelsY);
                                final BigDecimal d = cy == r1 ? y.add(h)
                                        : BigDecimal.valueOf((long) (cy + 1) * chunkPixelsY);
                                final XmlTree.Element piece = object.copy();
                                if (!first) {
                                    piece.attributes.put("id", Long.toString(fresh));
                                    fresh++;
                                }
                                first = false;
                                piece.attributes.put("x", format(a));
                                piece.attributes.put("y", format(c));
                                piece.attributes.put("width", format(b.subtract(a)));
                                piece.attributes.put("height", format(d.subtract(c)));
                                content(content, cx, cy).add(group, piece);
                            }
                        }
                    } else {
                        final int cx = clamp(x.add(w.divide(TWO)), pixelsX, columns);
                        final int cy = clamp(y.add(h.divide(TWO)), pixelsY, rows);
                        content(content, cx, cy).add(group, object);
                    }
                }
            }
        }

        final String nextObjectId = Long.toString(fresh);
        final XmlTree.Element masterProperties = master.child("properties");
        final List<Long> keys = new ArrayList<>(content.keySet());
        keys.sort(Comparator.<Long>comparingInt(key -> (int) (key >> 32)).thenComparingInt(key -> (int) (long) key));
        final List<Chunk> chunks = new ArrayList<>();
        for (final long key : keys) {
            final int cx = (int) key;
            final int cy = (int) (key >> 32);
            final Content placed = content.get(key);
            final XmlTree.Element root = XmlTree.Element.withAttributes("map", master.attributes);
            root.attributes.put("width", Integer.toString(CHUNK_TILES));
            root.attributes.put("height", Integer.toString(CHUNK_TILES));
            root.attributes.put("nextobjectid", nextObjectId);
            final XmlTree.Element properties = new XmlTree.Element("properties");
            root.children.add(properties);
            properties.children.add(property("chunk_x", "int", Integer.toString(cx)));
            properties.children.add(property("chunk_y", "int", Integer.toString(cy)));
            properties.children.add(property("master", null, masterName));
            properties.children.add(property("master_width", "int", Integer.toString(width)));
            properties.children.add(property("master_height", "int", Integer.toString(height)));
            properties.children.add(property("split_id_base", "int", Long.toString(baseId)));
            if (origin != null) {
                properties.children.add(property("origin_x", "int", Integer.toString(origin.left())));
                properties.children.add(property("origin_y", "int", Integer.toString(origin.top())));
            }
            if (masterProperties != null) {
                properties.children.addAll(masterProperties.children);
            }
            final BigDecimal offsetX = BigDecimal.valueOf((long) cx * chunkPixelsX);
            final BigDecimal offsetY = BigDecimal.valueOf((long) cy * chunkPixelsY);
            for (final XmlTree.Element element : master.children) {
                switch (element.tag) {
                    case "tileset" -> {
                        final XmlTree.Element tileset = XmlTree.Element.withAttributes("tileset", element.attributes);
                        final String source = tileset.attribute("source");
                        if (source != null && !source.isEmpty()) {
                            tileset.attributes.put("source", sourceInChunkFolder(source));
                        }
                        tileset.children.addAll(element.children);
                        root.children.add(tileset);
                    }
                    case "layer" -> root.children.add(this.chunkLayer(element, layers.get(element.attribute("name")),
                            width, height, cx, cy));
                    case "objectgroup" -> {
                        final XmlTree.Element group = XmlTree.Element.withAttributes("objectgroup",
                                element.attributes);
                        for (final XmlTree.Element child : element.children) {
                            if (!child.tag.equals("object")) {
                                group.children.add(child);
                            }
                        }
                        for (final XmlTree.Element object : placed.objects(element.attribute("name"))) {
                            final XmlTree.Element moved = object.copy();
                            moved.attributes.put("x", format(number(moved, "x", null).subtract(offsetX)));
                            moved.attributes.put("y", format(number(moved, "y", null).subtract(offsetY)));
                            group.children.add(moved);
                        }
                        root.children.add(group);
                    }
                    case "properties" -> {
                        // The map's properties follow the chunk's own, above.
                    }
                    default -> root.children.add(element);
                }
            }
            final long placeX = offsetX.longValueExact() + (origin == null ? 0 : origin.pixelLeft(tileWidth));
            final long placeY = offsetY.longValueExact() + (origin == null ? 0 : origin.pixelTop(tileHeight));
            chunks.add(new Chunk(cx, cy, stem + "_" + cx + "_" + cy + ".tmx", root, Math.toIntExact(placeX),
                    Math.toIntExact(placeY), chunkPixelsX, chunkPixelsY));
        }
        return chunks;
    }

    /**
     * Writes the world file that places the chunks, as the engine's world has always been written: JSON indented by
     * four spaces, members in the order {@code maps}, {@code onlyShowAdjacentMaps}, {@code type}, and each map's in
     * the order {@code fileName}, {@code height}, {@code width}, {@code x}, {@code y}.
     *
     * @param chunks the chunks, in their order
     * @param folder the folder of the chunk files relative to the world file, such as {@code world}
     * @return the world file's text, ending with a line break
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static String world(@NotNull final List<Chunk> chunks, @NotNull final String folder) {
        Objects.requireNonNull(chunks, "chunks");
        Objects.requireNonNull(folder, "folder");
        final StringBuilder out = new StringBuilder();
        out.append("{\n    \"maps\": [");
        for (int index = 0; index < chunks.size(); index++) {
            final Chunk chunk = chunks.get(index);
            out.append(index == 0 ? "\n" : ",\n");
            out.append("        {\n");
            out.append("            \"fileName\": ").append(JsonText.quote(folder + "/" + chunk.fileName()))
                    .append(",\n");
            out.append("            \"height\": ").append(chunk.pixelHeight()).append(",\n");
            out.append("            \"width\": ").append(chunk.pixelWidth()).append(",\n");
            out.append("            \"x\": ").append(chunk.x()).append(",\n");
            out.append("            \"y\": ").append(chunk.y()).append('\n');
            out.append("        }");
        }
        out.append(chunks.isEmpty() ? "],\n" : "\n    ],\n");
        out.append("    \"onlyShowAdjacentMaps\": false,\n    \"type\": \"world\"\n}\n");
        return out.toString();
    }

    /**
     * Writes a number as the chunk files write it: exactly, an integral value without a fraction, any other without
     * trailing zeros, never with an exponent, and zero without a sign.
     *
     * @param value the number
     * @return the text, such as {@code 210.5} or {@code 0}
     */
    @NotNull
    @Contract(pure = true)
    static String format(@NotNull final BigDecimal value) {
        final BigDecimal integral = value.setScale(0, RoundingMode.DOWN);
        final String text = integral.compareTo(value) == 0 ? integral.toPlainString()
                : value.stripTrailingZeros().toPlainString();
        return text.equals("-0") || text.isEmpty() ? "0" : text;
    }

    /**
     * Returns a tileset's source as seen from the chunk folder {@code world} beside the map: the map's own path,
     * normalized, one folder up, or without the folder when it lies in it.
     *
     * @param source the path the map writes
     * @return the path the chunks write
     */
    @NotNull
    @Contract(pure = true)
    static String sourceInChunkFolder(@NotNull final String source) {
        if (source.startsWith("/")) {
            return source;
        }
        final List<String> segments = new ArrayList<>();
        for (final String segment : source.split("/", -1)) {
            if (segment.isEmpty() || segment.equals(".")) {
                continue;
            }
            if (segment.equals("..") && !segments.isEmpty() && !segments.getLast().equals("..")) {
                segments.removeLast();
            } else {
                segments.add(segment);
            }
        }
        if (segments.size() > 1 && segments.getFirst().equals("world")) {
            segments.removeFirst();
            return String.join("/", segments);
        }
        segments.addFirst("..");
        return String.join("/", segments);
    }

    /**
     * Tells whether a layer's rectangles are clipped.
     *
     * @param group the layer's name
     * @return {@code true} for a clipped layer
     */
    private boolean isClipped(@Nullable final String group) {
        return group != null && this.clipped.contains(group);
    }

    /**
     * Makes one chunk's slice of a tile layer.
     *
     * @param element the map's layer
     * @param values  the layer's cells
     * @param width   the map's width in tiles
     * @param height  the map's height in tiles
     * @param cx      the chunk's column
     * @param cy      the chunk's row
     * @return the chunk's layer
     */
    @NotNull
    private XmlTree.Element chunkLayer(@NotNull final XmlTree.Element element,
                                       @Nullable final int[] values,
                                       final int width,
                                       final int height,
                                       final int cx,
                                       final int cy) {
        final XmlTree.Element layer = XmlTree.Element.withAttributes("layer", element.attributes);
        layer.attributes.put("width", Integer.toString(CHUNK_TILES));
        layer.attributes.put("height", Integer.toString(CHUNK_TILES));
        for (final XmlTree.Element child : element.children) {
            if (!child.tag.equals("data")) {
                layer.children.add(child);
            }
        }
        final StringBuilder csv = new StringBuilder(CHUNK_TILES * CHUNK_TILES * 4);
        csv.append('\n');
        for (int y = cy * CHUNK_TILES; y < cy * CHUNK_TILES + CHUNK_TILES; y++) {
            if (y > cy * CHUNK_TILES) {
                csv.append(",\n");
            }
            for (int x = cx * CHUNK_TILES; x < cx * CHUNK_TILES + CHUNK_TILES; x++) {
                if (x > cx * CHUNK_TILES) {
                    csv.append(',');
                }
                final int value = values != null && x < width && y < height ? values[y * width + x] : 0;
                csv.append(Integer.toUnsignedString(value));
            }
        }
        csv.append('\n');
        final XmlTree.Element data = new XmlTree.Element("data");
        data.attributes.put("encoding", "csv");
        data.text = csv.toString();
        layer.children.add(data);
        return layer;
    }

    /**
     * Reads a tile layer's cells from its CSV text, or from the map's model when the text is not CSV.
     *
     * @param element the layer
     * @param width   the map's width in tiles
     * @param height  the map's height in tiles
     * @param cells   the model's cells by layer
     * @return the cells, row by row
     * @throws IllegalArgumentException if the cells cannot be read
     */
    @NotNull
    private static int[] layerCells(@NotNull final XmlTree.Element element,
                                              final int width,
                                              final int height,
                                              @NotNull final Function<XmlTree.Element, int @Nullable []> cells) {
        final XmlTree.Element data = element.child("data");
        if (data != null && "csv".equals(data.attribute("encoding")) && data.attribute("compression") == null
                && data.children.isEmpty()) {
            final int[] values = new int[width * height];
            final String text = data.text == null ? "" : data.text;
            int index = 0;
            int start = 0;
            for (int at = 0; at <= text.length(); at++) {
                if (at == text.length() || text.charAt(at) == ',') {
                    final String item = text.substring(start, at).replace("\n", "");
                    start = at + 1;
                    if (!XmlTree.hasContent(item)) {
                        continue;
                    }
                    if (index < values.length) {
                        values[index] = Integer.parseUnsignedInt(item.strip());
                    }
                    index++;
                }
            }
            return values;
        }
        final int[] model = cells.apply(element);
        if (model == null || model.length != width * height) {
            throw new IllegalArgumentException("The cells of the layer \"" + element.attribute("name")
                    + "\" cannot be read");
        }
        return model;
    }

    /**
     * Returns the content of a chunk, created when it has none yet.
     *
     * @param content the chunks' content by key
     * @param cx      the chunk's column
     * @param cy      the chunk's row
     * @return the content
     */
    @NotNull
    private static Content content(@NotNull final Map<Long, Content> content, final int cx, final int cy) {
        return content.computeIfAbsent(((long) cy << 32) | (cx & 0xffffffffL), key -> new Content());
    }

    /**
     * Returns the chunk an offset lies in, truncated towards zero and kept inside the map's chunks.
     *
     * @param offset the offset in pixels
     * @param size   a chunk's size in pixels
     * @param count  the chunks along the axis
     * @return the chunk's index
     */
    private static int clamp(@NotNull final BigDecimal offset, @NotNull final BigDecimal size, final int count) {
        final BigDecimal quotient = offset.divideToIntegralValue(size);
        final int index = quotient.compareTo(BigDecimal.valueOf(Integer.MAX_VALUE)) > 0 ? Integer.MAX_VALUE
                : quotient.compareTo(BigDecimal.valueOf(Integer.MIN_VALUE)) < 0 ? Integer.MIN_VALUE
                : quotient.intValue();
        return Math.min(Math.max(index, 0), count - 1);
    }

    /**
     * Reads a number attribute.
     *
     * @param element  the element
     * @param name     the attribute's name
     * @param fallback the value of a missing attribute, or {@code null} if it is required
     * @return the number
     * @throws IllegalArgumentException if the attribute is required and missing, or not a number
     */
    @NotNull
    private static BigDecimal number(@NotNull final XmlTree.Element element,
                                     @NotNull final String name,
                                     @Nullable final BigDecimal fallback) {
        final String text = element.attribute(name);
        if (text == null) {
            if (fallback == null) {
                throw new IllegalArgumentException("An object has no " + name);
            }
            return fallback;
        }
        try {
            return new BigDecimal(text.strip());
        } catch (final NumberFormatException exception) {
            throw new IllegalArgumentException("\"" + text + "\" is no number", exception);
        }
    }

    /**
     * Reads an integer attribute of the map.
     *
     * @param element the map
     * @param name    the attribute's name
     * @return the value
     * @throws IllegalArgumentException if the attribute is missing or not an integer
     */
    private static int integer(@NotNull final XmlTree.Element element, @NotNull final String name) {
        try {
            return Integer.parseInt(attribute(element, name).strip());
        } catch (final NumberFormatException exception) {
            throw new IllegalArgumentException("The map's " + name + " is no integer", exception);
        }
    }

    /**
     * Reads a required attribute.
     *
     * @param element the element
     * @param name    the attribute's name
     * @return the value
     * @throws IllegalArgumentException if the attribute is missing
     */
    @NotNull
    private static String attribute(@NotNull final XmlTree.Element element, @NotNull final String name) {
        final String value = element.attribute(name);
        if (value == null) {
            throw new IllegalArgumentException("The map has no " + name);
        }
        return value;
    }

    /**
     * Makes a chunk's property.
     *
     * @param name  the name
     * @param type  the Tiled type, or {@code null} for a string
     * @param value the value
     * @return the {@code <property>}
     */
    @NotNull
    private static XmlTree.Element property(@NotNull final String name,
                                            @Nullable final String type,
                                            @NotNull final String value) {
        final XmlTree.Element property = new XmlTree.Element("property");
        property.attributes.put("name", name);
        if (type != null) {
            property.attributes.put("type", type);
        }
        property.attributes.put("value", value);
        return property;
    }

    /**
     * Names the split.
     *
     * @return for example {@code ChunkSplit[clipped [Collision, Ambient]]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ChunkSplit[clipped " + this.clipped.stream().sorted().toList() + "]";
    }

    /**
     * One chunk of the world: its place, its file name and its tree.
     *
     * @param column      the chunk's column
     * @param row         the chunk's row
     * @param fileName    the file's name, such as {@code sonnenbach_0_0.tmx}
     * @param root        the file's tree
     * @param x           the chunk's left edge in the map's own pixels, negative for a chunk left of an infinite
     *                    map's origin
     * @param y           the chunk's top edge in the map's own pixels
     * @param pixelWidth  the chunk's width in pixels
     * @param pixelHeight the chunk's height in pixels
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Chunk(int column,
                 int row,
                 @NotNull String fileName,
                 @NotNull XmlTree.Element root,
                 int x,
                 int y,
                 int pixelWidth,
                 int pixelHeight) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        Chunk {
            Objects.requireNonNull(fileName, "fileName");
            Objects.requireNonNull(root, "root");
        }
    }

    /**
     * The objects placed in one chunk, by layer name in the order they were placed.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Content {

        /**
         * The objects by layer name.
         */
        @NotNull
        private final Map<String, List<XmlTree.Element>> objects = new LinkedHashMap<>();

        /**
         * Creates empty content.
         */
        Content() {
            // Filled by add.
        }

        /**
         * Places an object.
         *
         * @param group  the layer's name
         * @param object the object
         */
        void add(@Nullable final String group, @NotNull final XmlTree.Element object) {
            this.objects.computeIfAbsent(group == null ? "" : group, key -> new ArrayList<>()).add(object);
        }

        /**
         * Returns the objects of a layer.
         *
         * @param group the layer's name
         * @return the objects, or none
         */
        @NotNull
        List<XmlTree.Element> objects(@Nullable final String group) {
            return this.objects.getOrDefault(group == null ? "" : group, List.of());
        }
    }
}
