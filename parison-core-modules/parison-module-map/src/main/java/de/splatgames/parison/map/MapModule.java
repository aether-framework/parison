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

package de.splatgames.parison.map;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.map.agent.LayerLocks;
import de.splatgames.parison.map.agent.MapAgentTools;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.extension.LayerRole;
import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.extension.PropertyContract;
import de.splatgames.parison.map.api.extension.TileDataKind;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.tilemap.CommentRegion;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.map.check.MapProblemCheck;
import de.splatgames.parison.map.create.MapCreation;
import de.splatgames.parison.map.service.MapReferences;
import de.splatgames.parison.map.service.MapsService;
import de.splatgames.parison.map.tiled.ProjectFormat;
import de.splatgames.parison.map.tiled.Target;
import de.splatgames.parison.map.tiled.TmxFormat;
import de.splatgames.parison.map.tiled.TsxFormat;
import de.splatgames.parison.map.tiled.WorldFormat;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.parts.DocumentParts;
import org.jetbrains.annotations.NotNull;

/**
 * The Map module: tile maps, tilesets, worlds and project types, read from and written to Tiled's files.
 *
 * <p>A map is one document stored in parts (its head, its cells in chunks of 32 by 32, its objects in buckets of 512
 * pixels); tilesets, worlds and project types are documents stored whole. Every type reads and writes Tiled's files
 * byte for byte: TMX for maps and TSX for tilesets, each also for Tiled 1.9 and 1.8, {@code .world} for worlds and
 * {@code .tiled-project} for project types. The module registers the reference kinds of maps, tilesets and locations
 * (and guards objects that documents refer to as locations against live deletes), publishes the service
 * {@link MapApi#MAPS}, and opens the extension points of {@link MapApi} to other modules: object kinds, property
 * contracts, layer roles and tile data, which the browser reads described, and checks and walkability sources, which
 * run on the server. Comments on maps point at regions, {@link CommentRegion}: marks on the map with the layer and
 * the view they were drawn in.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapModule implements ParisonModule {

    /**
     * The codec of tilesets, derived from the record.
     */
    @NotNull
    public static final Codec<Tileset> TILESET_CODEC = RecordCodecs.derive(Tileset.class);

    /**
     * The codec of worlds, derived from the record.
     */
    @NotNull
    public static final Codec<World> WORLD_CODEC = RecordCodecs.derive(World.class);

    /**
     * The codec of project types, derived from the record.
     */
    @NotNull
    public static final Codec<ProjectTypes> TYPES_CODEC = RecordCodecs.derive(ProjectTypes.class);

    /**
     * How a map is stored in parts: its head, its tile grids, its objects and its data grids.
     */
    @NotNull
    public static final DocumentParts<TileMap, MapHead> MAP_PARTS = DocumentParts.<TileMap, MapHead>of(MapHead.class,
                    MapRules::parts, TileMap::fromParts)
            .withGrid(MapApi.TILES, MapRules::tiles)
            .withObjects(MapApi.OBJECTS, MapRules::objects, MapRules::stamp)
            .withGuard(MapApi.OBJECTS, MapApi.LOCATION_KIND, MapRules::objectLayers)
            .withGrid(MapApi.DATA, MapRules::data)
            .withLayers(MapRules::layers)
            .withAgentHeadRule(LayerLocks::agentChange);

    /**
     * Creates the module.
     */
    public MapModule() {
        // Stateless.
    }

    /**
     * Declares the module, its activity and releases, its document types and formats, its reference kinds and its
     * service.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.legal().license("Apache-2.0").copyright("2026 Splatgames.de Software and Contributors");
        module.id(MapApi.ID)
                .version("0.1.0")
                .requiresHost("^0.1")
                .displayName("Maps")
                .displayName("de", "Karten")
                .displayName("ja", "マップ")
                .description("Tile maps, tilesets and worlds, read from and written to Tiled's files")
                .description("de", "Kachelkarten, Tilesets und Welten, gelesen aus und geschrieben in Tiled-Dateien")
                .description("ja", "タイルマップ、タイルセット、ワールドを Tiled のファイルで読み書きします")
                .icon("map");
        MapWork.declare(module);
        MapReleases.declare(module);
        MapAgentTools.declare(module);
        MapCreation.declare(module);
        module.referenceKind(MapApi.LOCATION_KIND);
        module.referenceKind(MapReferences.DEFAULT_LOCATION_KIND);
        module.referenceKind(MapApi.MAP_KIND);
        module.referenceKind(MapApi.TILESET_KIND);
        module.payload(CommentRegion.TYPE, CommentRegion.CURRENT, new CommentRegionData());
        module.service(MapApi.MAPS, "1.4", MapsService::new)
                .extensionPoint(MapApi.OBJECT_KINDS, ObjectKind::describe)
                .extensionPoint(MapApi.PROPERTY_CONTRACTS, PropertyContract::describe)
                .extensionPoint(MapApi.LAYER_ROLES, LayerRole::describe)
                .extensionPoint(MapApi.TILE_DATA, TileDataKind::describe)
                .extensionPoint(MapApi.CHECKS)
                .extensionPoint(MapApi.WALKABILITY)
                .extensionPoint(MapApi.PASSAGES);
        module.document(MapApi.MAP)
                .displayName("Map")
                .displayName("de", "Karte")
                .displayName("ja", "マップ")
                .description("A tile map with its layers, objects and properties")
                .description("de", "Eine Kachelkarte mit ihren Ebenen, Objekten und Eigenschaften")
                .description("ja", "レイヤー、オブジェクト、プロパティを持つタイルマップ")
                .data(MapData.CURRENT, new MapData())
                .initial(TileMap::empty)
                .parts(MAP_PARTS)
                .format(new TmxFormat(Target.CURRENT))
                .format(new TmxFormat(Target.V1_9))
                .format(new TmxFormat(Target.V1_8))
                .comments(CommentRegion.ANCHOR)
                .findsReferences(MapReferences.MAP)
                .check(new MapProblemCheck());
        module.document(MapApi.TILESET)
                .displayName("Tileset")
                .displayName("de", "Tileset")
                .displayName("ja", "タイルセット")
                .icon("grid-3x3")
                .description("The tiles of one image or of a collection of images, with their properties")
                .description("de", "Die Kacheln eines Bildes oder einer Bildsammlung, mit ihren Eigenschaften")
                .description("ja", "1 枚の画像または画像コレクションのタイルとそのプロパティ")
                .codec(TILESET_CODEC)
                .data(MapData.CURRENT, new MapData())
                .initial(Tileset::empty)
                .findsReferences(MapReferences.TILESET)
                .format(new TsxFormat(Target.CURRENT))
                .format(new TsxFormat(Target.V1_9))
                .format(new TsxFormat(Target.V1_8));
        module.document(MapApi.WORLD)
                .displayName("World")
                .displayName("de", "Welt")
                .displayName("ja", "ワールド")
                .description("Maps placed beside each other")
                .description("de", "Karten, nebeneinander angeordnet")
                .description("ja", "並べて配置したマップ")
                .codec(WORLD_CODEC)
                .data(MapData.CURRENT, new MapData())
                .initial(World::empty)
                .format(new WorldFormat());
        module.document(MapApi.TYPES)
                .displayName("Project types")
                .displayName("de", "Projekttypen")
                .displayName("ja", "プロジェクトの型")
                .description("The classes and enums the properties of maps and tilesets use")
                .description("de", "Die Klassen und Aufzählungen, die Eigenschaften von Karten und Tilesets nutzen")
                .description("ja", "マップやタイルセットのプロパティが使うクラスと列挙型")
                .codec(TYPES_CODEC)
                .data(MapData.CURRENT, new MapData())
                .initial(ProjectTypes::empty)
                .findsReferences(MapReferences.TYPES)
                .format(new ProjectFormat());
    }
}
