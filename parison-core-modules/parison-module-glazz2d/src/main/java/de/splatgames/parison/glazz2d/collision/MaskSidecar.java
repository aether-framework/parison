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
package de.splatgames.parison.glazz2d.collision;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.glazz2d.Glazz2dModule;
import de.splatgames.parison.glazz2d.world.JsonText;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.tileset.Tile;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.ExportShape;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The format "Glazz2D collision masks" of tilesets: the collision masks of a tileset's tiles, as the sidecar file
 * beside its TSX file that the engine's bitfield builder reads.
 *
 * <h2>The file</h2>
 * One JSON file, {@code <tileset name>.json} in an export, in the layout the engine's mask file has always had:
 * <pre>{@code
 * {
 *  "about": "Per tile kind, which pixels of a tile are solid.",
 *  "tile": 16,
 *  "solid": "#",
 *  "tilesets": {
 *   "bath59_tiles": {
 *    "13": {"kind": "deck", "rows": [
 *     "................",
 *     "..############.."]}
 *   }
 *  }
 * }
 * }</pre>
 * The tileset is named by its document's name, the TSX file's stem; its tiles follow by id. Reading takes the block
 * named like the document and refuses a file without one, so the masks of one tileset never land on another. Tile ids
 * are written as plain decimal numbers and read only so; a tileset of one image takes ids below its tile count. A mask
 * whose size is not the tileset's tile size is left out of the file.
 *
 * <p>Reading keeps everything of the tileset but the masks: a tile with a mask in the file gets it, a tile without one
 * loses its mask, and a tile that exists only for its mask is added or removed with it.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TileMask
 */
public final class MaskSidecar implements DocumentFormat<Tileset> {

    /**
     * The format's name.
     */
    @NotNull
    public static final String NAME = "glazz2d-masks";

    /**
     * The path of the one file.
     */
    @NotNull
    static final String FILE = "masks.json";

    /**
     * What the file says about itself.
     */
    @NotNull
    static final String ABOUT = "Per tile kind, which pixels of a tile are solid.";

    /**
     * The most bytes of a file read.
     */
    private static final int MAX_BYTES = 64 * 1024 * 1024;

    /**
     * The reader of the file.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Creates the format.
     */
    public MaskSidecar() {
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
     * @return {@code Glazz2D collision masks}
     */
    @NotNull
    @Override
    public String displayName() {
        return "Glazz2D collision masks";
    }

    /**
     * Returns the name in German and Japanese.
     *
     * @return the translations
     */
    @NotNull
    @Override
    public Map<String, String> displayNameTranslations() {
        return Map.of("de", "Glazz2D-Kollisionsmasken", "ja", "Glazz2D 当たり判定マスク");
    }

    /**
     * Describes the format.
     *
     * @return the description
     */
    @NotNull
    @Override
    public Optional<String> description() {
        return Optional.of("Which pixels of each tile are solid, in a file beside the tileset for the Glazz2D engine");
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
                "de", "Welche Pixel jeder Kachel fest sind, in einer Datei neben dem Tileset für die Glazz2D-Engine",
                "ja", "各タイルのどのピクセルが通れないか（タイルセットの隣のファイル、Glazz2D エンジン用）");
    }

    /**
     * Returns the format's shape, one file.
     *
     * @return {@code masks.json}
     */
    @NotNull
    @Override
    public ExportShape shape() {
        return ExportShape.file(FILE);
    }

    /**
     * Writes the masks, naming the tileset by its own name.
     *
     * @param content the tileset
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final Tileset content) {
        return FileSet.builder().add(FILE, text(content.name(), content).getBytes(StandardCharsets.UTF_8)).build();
    }

    /**
     * Writes the masks, naming the tileset by its document's name.
     *
     * @param content the tileset
     * @param context the project
     * @return the one file
     */
    @NotNull
    @Override
    public FileSet write(@NotNull final Tileset content, @NotNull final FormatContext context) {
        final String name = documentName(content, context).orElse(content.name());
        return FileSet.builder().add(FILE, text(name, content).getBytes(StandardCharsets.UTF_8)).build();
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
     * Reads masks into a tileset.
     *
     * @param files   the one file
     * @param current the tileset
     * @return the tileset with the file's masks, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<Tileset> read(@NotNull final FileSet files, @NotNull final Tileset current) {
        return read(files, current, current.name());
    }

    /**
     * Reads masks into a tileset, finding it in the file by its document's name.
     *
     * @param files   the one file
     * @param current the tileset
     * @param context the project
     * @return the tileset with the file's masks, or an error naming the problem
     */
    @NotNull
    @Override
    public DataResult<Tileset> read(@NotNull final FileSet files,
                                    @NotNull final Tileset current,
                                    @NotNull final FormatContext context) {
        return read(files, current, documentName(current, context).orElse(current.name()));
    }

    /**
     * Names the format.
     *
     * @return {@code MaskSidecar[glazz2d-masks]}
     */
    @NotNull
    @Override
    public String toString() {
        return "MaskSidecar[" + NAME + "]";
    }

    /**
     * Writes the file's text.
     *
     * @param name    the tileset's name in the file
     * @param tileset the tileset
     * @return the text, ending with a line break
     */
    @NotNull
    static String text(@NotNull final String name, @NotNull final Tileset tileset) {
        final Map<Integer, TileMask> masks = new TreeMap<>();
        for (final Tile tile : tileset.tiles()) {
            TileMask.of(tile).filter(mask -> mask.width() == tileset.tileWidth()
                    && mask.height() == tileset.tileHeight()).ifPresent(mask -> masks.put(tile.id(), mask));
        }
        final StringBuilder out = new StringBuilder(1024 + masks.size() * 330);
        out.append("{\n");
        out.append(" \"about\": ").append(JsonText.quote(ABOUT)).append(",\n");
        out.append(" \"tile\": ").append(tileset.tileWidth()).append(",\n");
        out.append(" \"solid\": \"#\",\n");
        out.append(" \"tilesets\": {\n");
        out.append("  ").append(JsonText.quote(name)).append(": {\n");
        final Iterator<Map.Entry<Integer, TileMask>> entries = masks.entrySet().iterator();
        while (entries.hasNext()) {
            final Map.Entry<Integer, TileMask> entry = entries.next();
            out.append("   ").append(JsonText.quote(Integer.toString(entry.getKey()))).append(": {\"kind\": ")
                    .append(JsonText.quote(entry.getValue().kind())).append(", \"rows\": [\n");
            final List<String> rows = entry.getValue().rows();
            for (int index = 0; index < rows.size(); index++) {
                out.append("    \"").append(rows.get(index)).append('"');
                if (index < rows.size() - 1) {
                    out.append(",\n");
                }
            }
            out.append("]}").append(entries.hasNext() ? "," : "").append('\n');
        }
        out.append("  }\n");
        out.append(" }\n}\n");
        return out.toString();
    }

    /**
     * Reads masks into a tileset.
     *
     * @param files   the one file
     * @param current the tileset
     * @param name    the tileset's name in the file
     * @return the tileset with the file's masks, or an error naming the problem
     */
    @NotNull
    static DataResult<Tileset> read(@NotNull final FileSet files,
                                    @NotNull final Tileset current,
                                    @NotNull final String name) {
        Objects.requireNonNull(files, "files");
        Objects.requireNonNull(current, "current");
        if (!files.contains(FILE)) {
            return DataResult.error(FILE + " is missing");
        }
        final byte[] bytes = files.bytes(FILE);
        if (bytes.length > MAX_BYTES) {
            return DataResult.error(FILE + " has more than " + MAX_BYTES + " bytes");
        }
        final JsonNode root;
        try {
            root = JSON.readTree(bytes);
        } catch (final JacksonException exception) {
            return DataResult.error(FILE + " is not JSON: " + exception.getOriginalMessage());
        }
        if (root == null || !root.isObject() || !root.path("tilesets").isObject()) {
            return DataResult.error(FILE + " has no object \"tilesets\"");
        }
        final JsonNode tilesets = root.path("tilesets");
        final JsonNode masks = tilesets.get(name);
        if (masks == null) {
            return DataResult.error(FILE + " has no masks of the tileset \"" + name + "\"");
        }
        if (!masks.isObject()) {
            return DataResult.error(FILE + ": the masks of \"" + name + "\" are no object");
        }
        final Map<Integer, TileMask> read = new TreeMap<>();
        for (final Map.Entry<String, JsonNode> entry : masks.properties()) {
            final int id;
            try {
                id = Integer.parseInt(entry.getKey());
            } catch (final NumberFormatException exception) {
                return DataResult.error(FILE + ": \"" + entry.getKey() + "\" is no tile id");
            }
            if (!Integer.toString(id).equals(entry.getKey())) {
                return DataResult.error(FILE + ": \"" + entry.getKey() + "\" is no tile id; write it as " + id);
            }
            if (current.image().isPresent() && id >= current.tileCount()) {
                return DataResult.error(FILE + ": the tileset has " + current.tileCount() + " tiles, so there is no "
                        + "tile " + id);
            }
            final TileMask mask = mask(entry.getValue());
            if (id < 0 || mask == null) {
                return DataResult.error(FILE + ": the mask of tile " + entry.getKey() + " is not a kind with rows of "
                        + "# and . of one length");
            }
            if (mask.width() != current.tileWidth() || mask.height() != current.tileHeight()) {
                return DataResult.error(FILE + ": the mask of tile " + id + " is " + mask.width() + " by "
                        + mask.height() + " pixels, the tiles " + current.tileWidth() + " by "
                        + current.tileHeight());
            }
            read.put(id, mask);
        }
        return DataResult.success(withMasks(current, read));
    }

    /**
     * Returns a tileset whose tiles carry exactly the given masks.
     *
     * @param tileset the tileset
     * @param masks   the masks by tile id
     * @return the tileset
     */
    @NotNull
    static Tileset withMasks(@NotNull final Tileset tileset, @NotNull final Map<Integer, TileMask> masks) {
        final Map<Integer, Tile> tiles = new TreeMap<>();
        final List<Integer> order = new ArrayList<>();
        for (final Tile tile : tileset.tiles()) {
            tiles.put(tile.id(), tile);
            order.add(tile.id());
        }
        for (final Map.Entry<Integer, TileMask> mask : masks.entrySet()) {
            if (!tiles.containsKey(mask.getKey())) {
                tiles.put(mask.getKey(), new Tile(mask.getKey(), "", 1.0, Optional.empty(), List.of(),
                        Optional.empty(), Optional.empty(), List.of(), Optional.empty(), Optional.empty()));
                order.add(mask.getKey());
            }
        }
        order.sort(null);
        final List<Tile> result = new ArrayList<>();
        for (final int id : order) {
            final Tile tile = tiles.get(id);
            final List<ContributedPayload> payloads = new ArrayList<>();
            for (final ContributedPayload payload : tile.payloads()) {
                if (!payload.type().equals(Glazz2dModule.MASK)) {
                    payloads.add(payload);
                }
            }
            final TileMask mask = masks.get(id);
            if (mask != null) {
                payloads.add(mask.payload());
            }
            final Tile changed = tile.withPayloads(payloads);
            if (!isBare(changed)) {
                result.add(changed);
            }
        }
        return new Tileset(tileset.version(), tileset.tiledVersion(), tileset.name(), tileset.className(),
                tileset.tileWidth(), tileset.tileHeight(), tileset.spacing(), tileset.margin(), tileset.tileCount(),
                tileset.columns(), tileset.objectAlignment(), tileset.tileRenderSize(), tileset.fillMode(),
                tileset.backgroundColor(), tileset.image(), tileset.tileOffset(), tileset.grid(),
                tileset.properties(), tileset.wangSets(), tileset.transformations(), result, tileset.form(),
                tileset.file());
    }

    /**
     * Tells whether a tile carries nothing at all and was added only for a mask it no longer has.
     *
     * @param tile the tile
     * @return {@code true} if nothing is left of it
     */
    private static boolean isBare(@NotNull final Tile tile) {
        return tile.payloads().isEmpty() && tile.type().isEmpty() && tile.probability() == 1.0
                && tile.rect().isEmpty() && tile.properties().isEmpty() && tile.image().isEmpty()
                && tile.collision().isEmpty() && tile.animation().isEmpty() && tile.form().isEmpty()
                && tile.animationForm().isEmpty();
    }

    /**
     * Reads one mask of the file.
     *
     * @param node the mask's object
     * @return the mask, or {@code null} if it is not one
     */
    @Nullable
    private static TileMask mask(@NotNull final JsonNode node) {
        if (!node.isObject() || !node.path("kind").isString() || !node.path("rows").isArray()) {
            return null;
        }
        final List<String> rows = new ArrayList<>();
        for (final JsonNode row : node.path("rows")) {
            if (!row.isString()) {
                return null;
            }
            rows.add(row.asString());
        }
        try {
            return new TileMask(node.path("kind").asString(), rows);
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * Finds the name of a tileset's document.
     *
     * @param content the tileset
     * @param context the project
     * @return the name, or empty if no tileset document or more than one holds this content
     */
    @NotNull
    private static Optional<String> documentName(@NotNull final Tileset content,
                                                 @NotNull final FormatContext context) {
        String found = null;
        for (final ProjectDocument<Tileset> document : context.project().documents(MapApi.TILESET)) {
            if (document.content().equals(content)) {
                if (found != null && !found.equals(document.name())) {
                    return Optional.empty();
                }
                found = document.name();
            }
        }
        return Optional.ofNullable(found);
    }
}
