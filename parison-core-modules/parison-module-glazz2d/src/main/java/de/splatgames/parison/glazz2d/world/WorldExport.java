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

import de.splatgames.parison.glazz2d.Glazz2dRoles;
import de.splatgames.parison.glazz2d.collision.Bitfields;
import de.splatgames.parison.glazz2d.collision.CollisionPixels;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.map.api.world.WorldMap;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.FormatRefusedException;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.grid.Grid;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The format "Glazz2D world" of maps: the map split into chunk files of 64 by 64 tiles, the world file that places
 * them, and the collision bitfields of every chunk, base and per season.
 *
 * <h2>Files</h2>
 * <ul>
 *   <li>{@code <stem>.world}: Tiled's world file with every chunk at its offset.</li>
 *   <li>{@code world/<stem>_<cx>_<cy>.tmx}: the chunks, split by the rules of {@link ChunkSplit} from the TMX file the
 *       Map module writes for the map.</li>
 *   <li>{@code world/collision/<cx>_<cy>.png}: each chunk's bitfield, the union of its collision rectangles and the
 *       cells of collision data layers; {@code world/collision/<season>/<cx>_<cy>.png} for every season whose season
 *       collision layer holds an object in some chunk, with that season's rectangles added, for every chunk.</li>
 * </ul>
 * <h2>Layers by role</h2>
 * Which layers are clipped, and which make the base and the season bitfields, follows the module's layer roles rather
 * than fixed names: on Starely's maps they are the same layers ({@code Collision}, {@code Ambient},
 * {@code Collision <Season>}), and the files are the same bytes. Beyond them, a layer of the collision role under
 * another name or class is collision too, every layer of a season counts for that season, and data layers of both
 * roles add their cells, a season that only a data layer has included. The names count on every map here, with or
 * without the contract's marker, as they do for the engine's own splitter: choosing this format says the map is the
 * engine's.
 *
 * <p>The files are laid out as they lie beside the map in the engine's project: the chunks name their tilesets one
 * folder up, where the map's TMX file names them, and name the map as {@code <document name>.tmx}. A pipeline
 * places the directory's content beside the map's TMX file.
 *
 * <h2>Infinite maps</h2>
 * The world of an infinite map covers the smallest rectangle of tiles that holds a painted tile, a painted cell of a
 * data layer or a placed object ({@link ContentBounds}), as Tiled does when it writes an infinite map to a format of
 * fixed size. The rectangle is split as a finite map of its size whose first tile is the rectangle's, and its offset
 * is kept in two places, so every tile and object stays where it was drawn:
 * <ul>
 *   <li>the world file places each chunk at its first tile's position in the map's own pixels, which is negative
 *       left of and above the map's origin;</li>
 *   <li>each chunk file carries the rectangle's first column and row in the map's tile coordinates as the map
 *       properties {@code origin_x} and {@code origin_y}, see {@link ChunkSplit}.</li>
 * </ul>
 * An infinite map with nothing on it gives a world file without maps and no chunks. Finite maps carry neither
 * property, so their files stay as they were.
 *
 * <h2>Refusals</h2>
 * The engine reads orthogonal maps only; for a map of another orientation {@link #refusal(TileMap)} says so in
 * English, German and Japanese and names the format {@code tmx} instead, before anyone exports.
 *
 * <h2>The stem</h2>
 * The map's own stem is the last part of its name after a {@code " - "}, in lower case with every character outside
 * letters, digits, {@code _} and {@code -} replaced by {@code _}. When exactly one world document of that name lays
 * its maps out as {@code world/<stem>_<x>_<y>.tmx}, its stem is taken; a world of another map is never used.
 *
 * <h2>Determinism</h2>
 * The same map gives the same files, byte for byte: the chunks are written from the same TMX bytes the format
 * {@code tmx} writes, and the bitfields are compressed by zlib at level 9.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorldExport implements DocumentFormat<TileMap> {

    /**
     * The format's name.
     */
    @NotNull
    public static final String NAME = "glazz2d-world";

    /**
     * The folder of the chunk files, beside the world file.
     */
    @NotNull
    public static final String CHUNKS = "world";

    /**
     * The folder of the bitfields, below the chunk folder.
     */
    @NotNull
    public static final String BITFIELDS = CHUNKS + "/collision";

    /**
     * A chunk file of a world document: its stem, column and row.
     */
    @NotNull
    private static final Pattern CHUNK_FILE = Pattern.compile(CHUNKS + "/([A-Za-z0-9_.-]+)_(-?\\d+)_(-?\\d+)\\.tmx");

    /**
     * What a path segment may not hold.
     */
    @NotNull
    private static final Pattern UNSAFE = Pattern.compile("[^a-z0-9_-]");

    /**
     * The name of the Map module's own format of maps, which writes every map and is named instead of this one.
     */
    @NotNull
    private static final String TMX = "tmx";

    /**
     * The orientations of Tiled's maps in English, German and Japanese, as a refusal names them.
     */
    @NotNull
    private static final Map<String, String[]> ORIENTATIONS = Map.of(
            "isometric", new String[] {"isometric", "isometrisch", "アイソメトリック"},
            "staggered", new String[] {"staggered", "versetzt", "スタッガード"},
            "hexagonal", new String[] {"hexagonal", "hexagonal", "六角形"});

    /**
     * Creates the format.
     */
    public WorldExport() {
        // Stateless.
    }

    /**
     * Returns the format's name.
     *
     * @return {@value #NAME}
     */
    @NotNull
    @Override
    public String name() {
        return NAME;
    }

    /**
     * Returns the name people pick the format by.
     *
     * @return {@code Glazz2D world}
     */
    @NotNull
    @Override
    public String displayName() {
        return "Glazz2D world";
    }

    /**
     * Returns the name in German and Japanese.
     *
     * @return the translations
     */
    @NotNull
    @Override
    public Map<String, String> displayNameTranslations() {
        return Map.of("de", "Glazz2D-Welt", "ja", "Glazz2D ワールド");
    }

    /**
     * Describes the format.
     *
     * @return the description
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("The map in chunks of 64 tiles with collision bitfields, as the Glazz2D engine loads it");
    }

    /**
     * Describes the format in German and Japanese.
     *
     * @return the translations
     */
    @NotNull
    @Override
    public Map<String, String> descriptionTranslations() {
        return Map.of(
                "de", "Die Karte in Chunks zu 64 Kacheln mit Kollisions-Bitfeldern, wie die Glazz2D-Engine sie lädt",
                "ja", "64 タイルのチャンクと当たり判定ビットフィールドに分けたマップ（Glazz2D エンジン用）");
    }

    /**
     * Returns the format's shape, a directory.
     *
     * @return {@link ExportShape#directory()}
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.directory();
    }

    /**
     * Refuses to write without a project: the chunks are split from the TMX file the Map module writes, which a
     * format reaches only through the project's services.
     *
     * @param content the map
     * @return never
     * @throws IllegalStateException always
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final TileMap content) {
        throw new IllegalStateException("The Glazz2D world is written from the Map module's TMX file, which needs the "
                + "project's services; export the project instead");
    }

    /**
     * Refuses a map the engine cannot read: one that is not orthogonal.
     *
     * @param content the map
     * @return why the world cannot be written, naming TMX instead; empty for an orthogonal map, finite or infinite
     */
    @NotNull
    @Override
    public Optional<FormatRefusal> refusal(@NotNull final TileMap content) {
        return refusalOf(content.head());
    }

    /**
     * Refuses a map the engine cannot read, from its head alone: the refusal of {@link #refusal(TileMap)}, decided
     * without the map's cells and objects, so a large map is judged without reading it whole.
     *
     * @param head the map's head
     * @return why the world cannot be written, naming TMX instead; empty for an orthogonal map, finite or infinite
     * @throws NullPointerException if {@code head} is {@code null}
     */
    @NotNull
    public static Optional<FormatRefusal> refusalOf(@NotNull final MapHead head) {
        final String orientation = Objects.requireNonNull(head, "head").orientation();
        if ("orthogonal".equals(orientation)) {
            return Optional.empty();
        }
        final String[] names = ORIENTATIONS.getOrDefault(orientation, new String[] {orientation, orientation,
                orientation});
        return Optional.of(FormatRefusal.of("The Glazz2D world needs an orthogonal map; this map is " + names[0] + ".",
                Map.of("de", "Die Glazz2D-Welt braucht eine orthogonale Karte; diese Karte ist " + names[1] + ".",
                        "ja", "Glazz2D ワールドには直交マップが必要です。このマップは" + names[2] + "です。"))
                .instead(TMX));
    }

    /**
     * Writes the world of a map.
     *
     * @param content the map
     * @param context the project, its services and documents
     * @return the world file, the chunks and the bitfields
     * @throws NullPointerException if an argument is {@code null}
     * @throws FormatRefusedException if the map is not orthogonal, with the refusal of {@link #refusal(TileMap)}
     * @throws IllegalStateException if the Map module's service 1.2 is not available or cannot write the map
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final TileMap content, @NotNull final FormatContext context) {
        final Optional<FormatRefusal> refused = this.refusal(content);
        if (refused.isPresent()) {
            throw new FormatRefusedException(refused.get());
        }
        final Maps maps = context.services().find(MapApi.MAPS, "^1.2").orElseThrow(() ->
                new IllegalStateException("The Map module's service maps 1.2 is not available"));
        final byte[] tmx = maps.tmx(content).orElseThrow(() ->
                new IllegalStateException("The Map module cannot write the map as TMX"));
        final Optional<String> document = documentName(content, context);
        final String name = document.orElse("map");
        return write(content, tmx, name + ".tmx", stem(context, name));
    }

    /**
     * Writes the world of a map from its TMX file.
     *
     * @param content    the map
     * @param tmx        the map's TMX file as the Map module writes it
     * @param masterName the map's file name, which every chunk names as its master
     * @param stem       the chunk files' stem
     * @return the world file, the chunks and the bitfields
     * @throws IllegalArgumentException if the TMX file cannot be read
     */
    @NotNull
    static FileSet write(@NotNull final TileMap content,
                         @NotNull final byte[] tmx,
                         @NotNull final String masterName,
                         @NotNull final String stem) {
        final XmlTree.Element master = XmlTree.parse(tmx);
        final ContentBounds origin;
        if (content.head().infinite()) {
            final Optional<ContentBounds> bounds = ContentBounds.of(content);
            if (bounds.isEmpty()) {
                return FileSet.builder().add(stem + ".world", ChunkSplit.world(List.of(), CHUNKS)
                        .getBytes(StandardCharsets.UTF_8)).build();
            }
            origin = bounds.get();
            finite(master, content, origin);
        } else {
            origin = null;
        }
        final Set<String> base = new LinkedHashSet<>();
        final Set<String> clipped = new LinkedHashSet<>();
        final Map<String, String> seasonLayers = new LinkedHashMap<>();
        final List<Layer> dataLayers = new ArrayList<>();
        final Set<String> dataSeasons = new TreeSet<>();
        for (final Layer layer : content.head().allLayers()) {
            final String role = Glazz2dRoles.roleOf(content.head(), layer, true).orElse("");
            if (layer.kind() == LayerKind.DATA) {
                if (role.equals(Glazz2dRoles.COLLISION)) {
                    dataLayers.add(layer);
                } else if (role.equals(Glazz2dRoles.SEASON_COLLISION)) {
                    dataLayers.add(layer);
                    Glazz2dRoles.seasonOf(layer).filter(WorldExport::isSegment).filter(season -> content.dataOf(
                            layer.id()).map(grid -> !grid.isEmpty()).orElse(false)).ifPresent(dataSeasons::add);
                }
                continue;
            }
            if (layer.kind() != LayerKind.OBJECTS) {
                continue;
            }
            switch (role) {
                case Glazz2dRoles.COLLISION -> {
                    base.add(layer.name());
                    clipped.add(layer.name());
                }
                case Glazz2dRoles.SEASON_COLLISION -> {
                    clipped.add(layer.name());
                    Glazz2dRoles.seasonOf(layer).ifPresent(season -> seasonLayers.put(layer.name(), season));
                }
                case Glazz2dRoles.AMBIENT -> clipped.add(layer.name());
                default -> {
                    // Every other layer's objects go whole to one chunk.
                }
            }
        }
        final List<ChunkSplit.Chunk> chunks = new ChunkSplit(clipped).split(master, masterName, stem,
                element -> cellsOf(content, element), origin);
        final FileSet.Builder files = FileSet.builder();
        files.add(stem + ".world", ChunkSplit.world(chunks, CHUNKS).getBytes(StandardCharsets.UTF_8));
        for (final ChunkSplit.Chunk chunk : chunks) {
            files.add(CHUNKS + "/" + chunk.fileName(), XmlTree.write(chunk.root()));
        }
        final Set<String> seasons = new TreeSet<>(dataSeasons);
        for (final ChunkSplit.Chunk chunk : chunks) {
            for (final XmlTree.Element group : chunk.root().children("objectgroup")) {
                final String season = seasonLayers.get(group.attribute("name"));
                if (season != null && group.child("object") != null && isSegment(season)) {
                    seasons.add(season);
                }
            }
        }
        final List<String> order = new ArrayList<>();
        order.add(null);
        order.addAll(seasons);
        for (final String season : order) {
            final Set<String> groups = new LinkedHashSet<>(base);
            if (season != null) {
                seasonLayers.forEach((layer, value) -> {
                    if (value.equals(season)) {
                        groups.add(layer);
                    }
                });
            }
            for (final ChunkSplit.Chunk chunk : chunks) {
                final Bitfields field = Bitfields.of(chunk.root(), groups);
                if (!dataLayers.isEmpty()) {
                    final CollisionPixels pixels = CollisionPixels.of(content, season, chunk.x(), chunk.y(),
                            field.width(), field.height(), false);
                    for (int y = 0; y < field.height(); y++) {
                        for (int x = 0; x < field.width(); x++) {
                            if (pixels.solid(chunk.x() + x, chunk.y() + y)) {
                                field.set(x, y);
                            }
                        }
                    }
                }
                files.add(BITFIELDS + (season == null ? "" : "/" + season) + "/" + chunk.column() + "_" + chunk.row()
                        + ".png", field.png());
            }
        }
        return files.build();
    }

    /**
     * Names the format.
     *
     * @return {@code WorldExport[glazz2d-world]}
     */
    @NotNull
    @Override
    public String toString() {
        return "WorldExport[" + NAME + "]";
    }

    /**
     * Finds the name of the document being written: the map of the project whose head is the content's.
     *
     * @param content the map
     * @param context the project
     * @return the document's name, or empty if no map or more than one has this head
     */
    @NotNull
    static Optional<String> documentName(@NotNull final TileMap content, @NotNull final FormatContext context) {
        String found = null;
        for (final ProjectDocument<TileMap> document : context.project().documents(MapApi.MAP)) {
            if (document.content().head().equals(content.head())) {
                if (found != null && !found.equals(document.name())) {
                    return Optional.empty();
                }
                found = document.name();
            }
        }
        return Optional.ofNullable(found);
    }

    /**
     * Chooses the chunk files' stem: that of the world document of this map, named like the map's own stem, else
     * the map's own stem.
     *
     * <p>A world of another map never lends its stem: its files would be written over by this map's.
     *
     * @param context the project
     * @param name    the map's name
     * @return the stem
     */
    @NotNull
    static String stem(@NotNull final FormatContext context, @NotNull final String name) {
        final String own = stemOf(name);
        final Set<String> stems = new TreeSet<>();
        for (final ProjectDocument<World> document : context.project().documents(MapApi.WORLD)) {
            final String stem = worldStem(document.content());
            if (stem != null && stemOf(document.name()).equals(own)) {
                stems.add(stem);
            }
        }
        if (stems.size() == 1) {
            return stems.iterator().next();
        }
        return own;
    }

    /**
     * Makes a stem from a map's name: the part after its last {@code " - "}, in lower case, with every character
     * outside letters, digits, {@code _} and {@code -} replaced by {@code _}.
     *
     * @param name the map's name
     * @return the stem, {@code map} for a name that leaves nothing
     */
    @NotNull
    static String stemOf(@NotNull final String name) {
        final int dash = name.lastIndexOf(" - ");
        final String last = (dash < 0 ? name : name.substring(dash + 3)).strip().toLowerCase(Locale.ROOT);
        final String safe = UNSAFE.matcher(last).replaceAll("_");
        return safe.isEmpty() || safe.chars().allMatch(character -> character == '_') ? "map" : safe;
    }

    /**
     * Returns the stem a world uses when every map of it is a chunk file of this layout with one stem.
     *
     * @param world the world
     * @return the stem, or {@code null}
     */
    @Nullable
    private static String worldStem(@NotNull final World world) {
        String stem = null;
        for (final WorldMap map : world.maps()) {
            final Matcher matcher = CHUNK_FILE.matcher(map.fileName());
            if (!matcher.matches() || (stem != null && !stem.equals(matcher.group(1)))) {
                return null;
            }
            stem = matcher.group(1);
        }
        return stem;
    }

    /**
     * Tells whether a season can name a folder.
     *
     * @param season the season
     * @return {@code true} if it is one safe path segment
     */
    private static boolean isSegment(@NotNull final String season) {
        return season.matches("[A-Za-z0-9_.-]+") && !season.equals(".") && !season.equals("..");
    }

    /**
     * Turns the TMX tree of an infinite map into the finite map of the rectangle that holds its content: the map's
     * size becomes the rectangle's, every tile layer, groups' included, gets the rectangle's cells as CSV, and every
     * object, groups' included, moves by the rectangle's offset, so the rectangle's first tile is tile (0, 0).
     *
     * @param master  the map's TMX tree, changed in place
     * @param content the map
     * @param bounds  the rectangle
     */
    private static void finite(@NotNull final XmlTree.Element master,
                               @NotNull final TileMap content,
                               @NotNull final ContentBounds bounds) {
        master.attributes.put("width", Integer.toString(bounds.width()));
        master.attributes.put("height", Integer.toString(bounds.height()));
        master.attributes.put("infinite", "0");
        final BigDecimal shiftX = BigDecimal.valueOf(bounds.pixelLeft(content.head().tileWidth()));
        final BigDecimal shiftY = BigDecimal.valueOf(bounds.pixelTop(content.head().tileHeight()));
        finiteLayers(master, content, bounds, shiftX, shiftY);
    }

    /**
     * Turns the layers below one element into the rectangle's, see {@link #finite}.
     *
     * @param parent  the map or a group
     * @param content the map
     * @param bounds  the rectangle
     * @param shiftX  the rectangle's left edge in pixels, which every object moves left by
     * @param shiftY  the rectangle's top edge in pixels, which every object moves up by
     */
    private static void finiteLayers(@NotNull final XmlTree.Element parent,
                                     @NotNull final TileMap content,
                                     @NotNull final ContentBounds bounds,
                                     @NotNull final BigDecimal shiftX,
                                     @NotNull final BigDecimal shiftY) {
        for (final XmlTree.Element element : parent.children) {
            switch (element.tag) {
                case "layer" -> {
                    element.attributes.put("width", Integer.toString(bounds.width()));
                    element.attributes.put("height", Integer.toString(bounds.height()));
                    final Grid grid = gridOf(content, element).orElse(null);
                    element.children.removeIf(child -> child.tag.equals("data"));
                    final XmlTree.Element data = new XmlTree.Element("data");
                    data.attributes.put("encoding", "csv");
                    data.text = csv(grid, bounds);
                    element.children.add(data);
                }
                case "objectgroup" -> {
                    for (final XmlTree.Element object : element.children("object")) {
                        object.attributes.put("x", ChunkSplit.format(coordinate(object, "x").subtract(shiftX)));
                        object.attributes.put("y", ChunkSplit.format(coordinate(object, "y").subtract(shiftY)));
                    }
                }
                case "group" -> finiteLayers(element, content, bounds, shiftX, shiftY);
                default -> {
                    // Image layers and the map's other elements do not move.
                }
            }
        }
    }

    /**
     * Reads an object's coordinate, zero when Tiled left it out.
     *
     * @param object the object
     * @param name   {@code x} or {@code y}
     * @return the coordinate
     * @throws IllegalArgumentException if it is not a number
     */
    @NotNull
    private static BigDecimal coordinate(@NotNull final XmlTree.Element object, @NotNull final String name) {
        final String text = object.attribute(name);
        if (text == null) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(text.strip());
        } catch (final NumberFormatException exception) {
            throw new IllegalArgumentException("\"" + text + "\" is no number", exception);
        }
    }

    /**
     * Writes the rectangle's cells of a tile layer as CSV.
     *
     * @param grid   the layer's cells, or {@code null} for a layer without any
     * @param bounds the rectangle
     * @return the CSV text, a row per line
     */
    @NotNull
    private static String csv(@Nullable final Grid grid, @NotNull final ContentBounds bounds) {
        final StringBuilder csv = new StringBuilder(bounds.width() * bounds.height() * 2 + 2);
        csv.append('\n');
        for (int row = 0; row < bounds.height(); row++) {
            if (row > 0) {
                csv.append(",\n");
            }
            for (int column = 0; column < bounds.width(); column++) {
                if (column > 0) {
                    csv.append(',');
                }
                final int value = grid == null ? 0 : grid.get(bounds.left() + column, bounds.top() + row);
                csv.append(Integer.toUnsignedString(value));
            }
        }
        return csv.append('\n').toString();
    }

    /**
     * Finds the cells of the tile layer an element of the TMX tree writes, groups' layers included.
     *
     * @param content the map
     * @param element the layer's element
     * @return the cells, or empty if the layer is not found or has none
     */
    @NotNull
    private static Optional<Grid> gridOf(@NotNull final TileMap content, @NotNull final XmlTree.Element element) {
        final String id = element.attribute("id");
        final String name = element.attribute("name");
        for (final Layer layer : content.head().allLayers()) {
            if (layer.kind() == LayerKind.TILES && (id != null ? Integer.toString(layer.tmxId()).equals(id)
                    : layer.name().equals(name))) {
                return content.tilesOf(layer.id());
            }
        }
        return Optional.empty();
    }

    /**
     * Reads a tile layer's cells from the map, for a layer whose TMX data is not CSV.
     *
     * @param content the map
     * @param element the layer's element
     * @return the cells row by row, or {@code null} if the layer is not found
     */
    @Nullable
    private static int[] cellsOf(@NotNull final TileMap content, @NotNull final XmlTree.Element element) {
        final String id = element.attribute("id");
        final String name = element.attribute("name");
        for (final Layer layer : content.head().layers()) {
            if (layer.kind() != LayerKind.TILES) {
                continue;
            }
            final boolean same = id != null ? Integer.toString(layer.tmxId()).equals(id) : layer.name().equals(name);
            if (same) {
                final Optional<Grid> grid = content.tilesOf(layer.id());
                final int width = content.head().width();
                final int height = content.head().height();
                final int[] cells = new int[width * height];
                grid.ifPresent(found -> {
                    for (int y = 0; y < height; y++) {
                        for (int x = 0; x < width; x++) {
                            cells[y * width + x] = found.get(x, y);
                        }
                    }
                });
                return cells;
            }
        }
        return null;
    }
}
