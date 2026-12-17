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

package de.splatgames.parison.map.agent;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.layer.DataLayerSpec;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.object.ObjectShape;
import de.splatgames.parison.map.api.object.OrderKeys;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;

/**
 * Maps for the agent tool tests: a small village with a group of two tile layers, an object layer, a locked layer and
 * a data layer, and an infinite map with cells far from the origin.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapFixtures {

    /**
     * The village's id.
     */
    static final String VILLAGE = "019a0000-0000-7000-8000-000000000001";

    /**
     * The infinite map's id.
     */
    static final String WILDS = "019a0000-0000-7000-8000-000000000002";

    /**
     * The id of the bush on the village's object layer.
     */
    static final String BUSH = "019a0000-0000-7000-8000-0000000000b1";

    /**
     * The id of the house on the village's object layer.
     */
    static final String HOUSE = "019a0000-0000-7000-8000-0000000000b2";

    /**
     * The columns of the village.
     */
    static final int WIDTH = 64;

    /**
     * The rows of the village.
     */
    static final int HEIGHT = 48;

    /**
     * The tiles of the village's one tileset: gids 1 to 64.
     */
    static final int TILES = 64;

    /**
     * Prevents instantiation; the class only offers fixtures.
     */
    private MapFixtures() {
    }

    /**
     * Returns the village: ground painted with tile 1 on its top rows, a path of tile 2, decoration empty but for one
     * flower, a bush and a house.
     *
     * @return the village's document
     */
    @NotNull
    static ProjectDocument<TileMap> village() {
        final Grid ground = new Grid();
        ground.fill(0, 0, WIDTH, 4, 1);
        ground.fill(0, 10, WIDTH, 1, 2);
        final Grid decoration = new Grid();
        decoration.set(5, 9, 7);
        final Grid walk = new Grid();
        walk.set(3, 3, 2);
        final ObjectSet<MapObject> objects = new ObjectSet<>();
        objects.put(BUSH, object(1, OrderKeys.at(0), "Bush", "plant", 32, 32, 5));
        objects.put(HOUSE, object(2, OrderKeys.at(1), "House", "building", 160, 96, 0));
        final TileMap map = new TileMap(head(false), new TreeMap<>(Map.of("ground", ground, "decoration", decoration)),
                new TreeMap<>(Map.of("objects", objects)), new TreeMap<>(Map.of("walk", walk)));
        return new ProjectDocument<>(MapApi.MAP, VILLAGE, "Village", map);
    }

    /**
     * Returns an infinite map whose decoration has cells around the origin and far from it.
     *
     * @return the map's document
     */
    @NotNull
    static ProjectDocument<TileMap> wilds() {
        final Grid decoration = new Grid();
        decoration.set(-1, -1, 3);
        decoration.set(0, 0, 4);
        decoration.set(100_000, -100_000, 5);
        final TileMap map = new TileMap(head(true), new TreeMap<>(Map.of("decoration", decoration)), new TreeMap<>(),
                new TreeMap<>());
        return new ProjectDocument<>(MapApi.MAP, WILDS, "Wilds", map);
    }

    /**
     * Returns a map document with other content under the same id and name.
     *
     * @param document the document
     * @param content  the new content
     * @return the document with the content
     */
    @NotNull
    static ProjectDocument<TileMap> with(@NotNull final ProjectDocument<TileMap> document,
                                         @NotNull final TileMap content) {
        return new ProjectDocument<>(MapApi.MAP, document.id(), document.name(), content);
    }

    /**
     * Returns a map with one cell of a tile layer painted, as a person's stroke leaves it.
     *
     * @param map   the map
     * @param layer the tile layer
     * @param x     the column
     * @param y     the row
     * @param value the value
     * @return the changed copy
     */
    @NotNull
    static TileMap painted(@NotNull final TileMap map, @NotNull final String layer, final int x, final int y,
                           final int value) {
        final SortedMap<String, Grid> tiles = new TreeMap<>();
        map.tiles().forEach((id, grid) -> tiles.put(id, grid.copy()));
        tiles.get(layer).set(x, y, value);
        return new TileMap(map.head(), tiles, copyObjects(map), map.data());
    }

    /**
     * Returns a map with one object replaced, as a person's edit leaves it.
     *
     * @param map    the map
     * @param layer  the object layer
     * @param id     the object's id
     * @param object the new object
     * @return the changed copy
     */
    @NotNull
    static TileMap placed(@NotNull final TileMap map, @NotNull final String layer, @NotNull final String id,
                          @NotNull final MapObject object) {
        final SortedMap<String, ObjectSet<MapObject>> objects = copyObjects(map);
        objects.get(layer).put(id, object);
        return new TileMap(map.head(), map.tiles(), objects, map.data());
    }

    /**
     * Returns a rectangle object, a tile object when it has a gid.
     *
     * @param tmxId the Tiled id
     * @param order the order key
     * @param name  the name
     * @param type  the class
     * @param x     the horizontal position
     * @param y     the vertical position
     * @param gid   the tile, or 0
     * @return the object
     */
    @NotNull
    static MapObject object(final int tmxId, @NotNull final String order, @NotNull final String name,
                            @NotNull final String type, final double x, final double y, final long gid) {
        return new MapObject(x, y, tmxId, order, name, type, ObjectShape.RECTANGLE, 16, 16, 0, gid, true, 1.0,
                Optional.empty(), List.of(), Optional.empty(), List.of(new Property("height", "int", Optional.empty(),
                "2", List.of(), List.of(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty())),
                Optional.empty());
    }

    /**
     * Returns the head of a village-like map.
     *
     * @param infinite whether the map has no fixed size
     * @return the head
     */
    @NotNull
    static MapHead head(final boolean infinite) {
        final Layer ground = sized(Layer.of("ground", 2, LayerKind.TILES, "Ground"), false, List.of(), null);
        final Layer decoration = sized(Layer.of("decoration", 3, LayerKind.TILES, "Decoration"), false, List.of(),
                null);
        final Layer terrain = sized(Layer.of("terrain", 1, LayerKind.GROUP, "Terrain"), false,
                infinite ? List.of(decoration) : List.of(ground, decoration), null);
        final Layer objects = sized(Layer.of("objects", 4, LayerKind.OBJECTS, "Objects"), false, List.of(), null);
        final Layer locked = sized(Layer.of("locked", 5, LayerKind.TILES, "Sketch"), true, List.of(), null);
        final Layer walk = sized(Layer.of("walk", 6, LayerKind.DATA, "Walk"), false, List.of(),
                new DataLayerSpec(2, 2, List.of()));
        return new MapHead(Optional.of("1.10"), Optional.empty(), "", "orthogonal", Optional.of("right-down"), -1,
                infinite ? 0 : WIDTH, infinite ? 0 : HEIGHT, 16, 16, 0, Optional.empty(), Optional.empty(), 0.0, 0.0,
                Optional.empty(), infinite, 7, 3, List.of(), Optional.empty(),
                List.of(new TilesetUse(1, "terrain.tsx", Optional.empty(), Optional.empty(), TILES,
                        Optional.empty())),
                infinite ? List.of(terrain) : List.of(terrain, objects, locked, walk), List.of(), Optional.empty(),
                FileForm.XML);
    }

    /**
     * Returns a layer with the village's size, a lock, children and a data spec.
     *
     * @param layer    the layer
     * @param isLocked whether it is locked
     * @param children a group's layers
     * @param spec     a data layer's spec, or {@code null}
     * @return the layer
     */
    @NotNull
    private static Layer sized(@NotNull final Layer layer, final boolean isLocked, @NotNull final List<Layer> children,
                               @org.jetbrains.annotations.Nullable final DataLayerSpec spec) {
        final boolean tiles = layer.kind() == LayerKind.TILES;
        return new Layer(layer.id(), layer.tmxId(), layer.kind(), layer.name(), layer.className(),
                tiles ? WIDTH : 0, tiles ? HEIGHT : 0, layer.visible(), isLocked, layer.opacity(), layer.tintColor(),
                layer.offsetX(), layer.offsetY(), layer.parallaxX(), layer.parallaxY(), layer.mode(),
                layer.properties(), layer.data(), layer.color(), layer.drawOrder(), layer.image(), layer.repeatX(),
                layer.repeatY(), children, Optional.ofNullable(spec), layer.variant(), layer.form());
    }

    /**
     * Copies a map's object sets.
     *
     * @param map the map
     * @return the copies by layer
     */
    @NotNull
    private static SortedMap<String, ObjectSet<MapObject>> copyObjects(@NotNull final TileMap map) {
        final SortedMap<String, ObjectSet<MapObject>> objects = new TreeMap<>();
        map.objects().forEach((id, set) -> objects.put(id, set.copy()));
        return objects;
    }
}
