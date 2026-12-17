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

package de.splatgames.parison.map.api;

import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.extension.MapCheck;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.extension.PassageKind;
import de.splatgames.parison.map.api.extension.PropertyContract;
import de.splatgames.parison.map.api.extension.TileDataKind;
import de.splatgames.parison.map.api.extension.WalkabilitySource;
import de.splatgames.parison.map.api.layer.DataLayerSpec;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectBucket;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.service.ServiceRef;
import java.util.Map;
import org.jetbrains.annotations.NotNull;

/**
 * The id, the document types, the part kinds, the reference kinds and the services of the Map module, for modules
 * that read maps or refer to them.
 *
 * <h2>Usage</h2>
 * A module that reads maps declares the Map module as a dependency, names it by its id text in its {@code define}
 * ({@code ModuleId.of("core.map")}), and asks for {@link #MAPS} where it runs, such as in a format, with the range
 * {@code ^1.0}. A record that names a map or tileset document holds a
 * {@link de.splatgames.parison.module.api.reference.DocumentRef}, which archives keep pointing at the right document.
 *
 * <h2>Contract</h2>
 * The constants never change their meaning; a part kind or service that has to change is added under a new name or
 * major.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TileMap
 * @see Maps
 */
public final class MapApi {

    /**
     * The id of the Map module, {@code core.map}.
     *
     * <p>A module's {@code define} names the Map module as {@code ModuleId.of("core.map")} instead, because reading
     * this constant loads this class, which is missing when the Map module is not installed.
     */
    @NotNull
    public static final ModuleId ID = ModuleId.of("core.map");

    /**
     * Tile maps, {@code core.map:map}: one document per map, stored in parts, see {@link TileMap}.
     */
    @NotNull
    public static final DocumentType<TileMap> MAP = DocumentType.of(ID, "map", TileMap.class);

    /**
     * Tilesets, {@code core.map:tileset}, see {@link Tileset}.
     */
    @NotNull
    public static final DocumentType<Tileset> TILESET = DocumentType.of(ID, "tileset", Tileset.class);

    /**
     * Worlds, {@code core.map:world}, see {@link World}.
     */
    @NotNull
    public static final DocumentType<World> WORLD = DocumentType.of(ID, "world", World.class);

    /**
     * A project's custom types, {@code core.map:types}, see {@link ProjectTypes}.
     */
    @NotNull
    public static final DocumentType<ProjectTypes> TYPES = DocumentType.of(ID, "types", ProjectTypes.class);

    /**
     * The chunks of a map's tile layers, the parts {@code tiles/<layer id>/<x>,<y>}: 32 by 32 cells, each a Tiled gid
     * with its flip bits.
     */
    @NotNull
    public static final PartKind<GridChunk> TILES = Grid.kind("tiles");

    /**
     * The buckets of a map's object layers, the parts {@code objects/<layer id>/<x>,<y>}: the {@link MapObject}s whose
     * position lies in one square of 512 by 512 pixels, by stable id.
     */
    @NotNull
    public static final PartKind<ObjectBucket<MapObject>> OBJECTS = ObjectSet.kind("objects", MapObject.CODEC);

    /**
     * The chunks of a map's data layers, the parts {@code data/<layer id>/<x>,<y>}: 32 by 32 cells of the values a
     * {@link DataLayerSpec} names.
     */
    @NotNull
    public static final PartKind<GridChunk> DATA = Grid.kind("data");

    /**
     * References to a location on a map, {@code core.map/location}: an object other modules point at, such as a spot
     * a character stands on. The target id is {@code <map document id>#<object's stable id>}.
     */
    @NotNull
    public static final ReferenceKind LOCATION_KIND = ReferenceKind.of(ID, "location",
            LocalizedText.of("Location", Map.of("de", "Ort", "ja", "場所")));

    /**
     * References to a map from another module's records, {@code core.map/map}; the target id is the map document's id.
     */
    @NotNull
    public static final ReferenceKind MAP_KIND = ReferenceKind.of(ID, "map",
            LocalizedText.of("Map", Map.of("de", "Karte", "ja", "マップ")));

    /**
     * References to a tileset from another module's records, {@code core.map/tileset}; the target id is the tileset
     * document's id.
     */
    @NotNull
    public static final ReferenceKind TILESET_KIND = ReferenceKind.of(ID, "tileset",
            LocalizedText.of("Tileset", Map.of("de", "Tileset", "ja", "タイルセット")));

    /**
     * The maps of the project, {@code core.map/maps@1}, as the caller's person may see them; see {@link Maps}.
     *
     * <p>The Map module publishes it in version {@code 1.4}. {@link Maps} says what each version added; a caller asks
     * with the range of the version it needs: one that needs only the maps with {@code ^1.0}, one that reads locations
     * or routes with {@code ^1.1}, one that asks for {@linkplain Maps#object(LocationRef) any object} with
     * {@code ^1.4}.
     */
    @NotNull
    public static final ServiceRef<Maps> MAPS = ServiceRef.of(ID, "maps", 1, Maps.class);

    /**
     * Typed kinds of objects, {@code core.map/object-kinds@1}: see {@link ObjectKind}. Described for the browser with
     * {@link ObjectKind#describe()}.
     */
    @NotNull
    public static final ExtensionPoint<ObjectKind> OBJECT_KINDS = ExtensionPoint.of(ID, "object-kinds", 1,
            ObjectKind.class);

    /**
     * Typed properties of maps, layers, tilesets and tiles, {@code core.map/property-contracts@1}: see
     * {@link PropertyContract}. Described for the browser with {@link PropertyContract#describe()}.
     */
    @NotNull
    public static final ExtensionPoint<PropertyContract> PROPERTY_CONTRACTS = ExtensionPoint.of(ID,
            "property-contracts", 1, PropertyContract.class);

    /**
     * What layers mean to an engine, {@code core.map/layer-roles@1}: see {@link LayerRole}. Described for the browser
     * with {@link LayerRole#describe()}.
     */
    @NotNull
    public static final ExtensionPoint<LayerRole> LAYER_ROLES = ExtensionPoint.of(ID, "layer-roles", 1,
            LayerRole.class);

    /**
     * Typed data per tile of a tileset, {@code core.map/tile-data@1}: see {@link TileDataKind}. Described for the
     * browser with {@link TileDataKind#describe()}.
     */
    @NotNull
    public static final ExtensionPoint<TileDataKind> TILE_DATA = ExtensionPoint.of(ID, "tile-data", 1,
            TileDataKind.class);

    /**
     * Checks of whole maps, {@code core.map/checks@1}: see {@link MapCheck}. Run on the server only.
     */
    @NotNull
    public static final ExtensionPoint<MapCheck> CHECKS = ExtensionPoint.of(ID, "checks", 1, MapCheck.class);

    /**
     * Cells a walker cannot enter, {@code core.map/walkability@1}: see {@link WalkabilitySource}. Run on the server
     * only.
     */
    @NotNull
    public static final ExtensionPoint<WalkabilitySource> WALKABILITY = ExtensionPoint.of(ID, "walkability", 1,
            WalkabilitySource.class);

    /**
     * Kinds of objects that lead somewhere else, such as doors and warps, {@code core.map/passages@1}: see
     * {@link PassageKind} and {@link Maps#passages(String)}. Run on the server only.
     */
    @NotNull
    public static final ExtensionPoint<PassageKind> PASSAGES = ExtensionPoint.of(ID, "passages", 1,
            PassageKind.class);

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private MapApi() {
    }
}
