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
package de.splatgames.parison.glazz2d.fixture;

import de.splatgames.parison.glazz2d.Glazz2dRoles;
import de.splatgames.parison.glazz2d.contract.ContractChecks;
import de.splatgames.parison.map.api.layer.DataLayerSpec;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.StableIds;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;

/**
 * Builds small maps for the tests: an orthogonal grid of 16-pixel tiles with object and data layers.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class TestMaps {

    /**
     * The layers so far.
     */
    @NotNull
    private final List<Layer> layers = new ArrayList<>();

    /**
     * The objects of the object layers so far.
     */
    @NotNull
    private final SortedMap<String, ObjectSet<MapObject>> objects = new TreeMap<>();

    /**
     * The cells of the data layers so far.
     */
    @NotNull
    private final SortedMap<String, Grid> data = new TreeMap<>();

    /**
     * The cells of the tile layers so far.
     */
    @NotNull
    private final SortedMap<String, Grid> tiles = new TreeMap<>();

    /**
     * The map's width in tiles.
     */
    private final int width;

    /**
     * The map's height in tiles.
     */
    private final int height;

    /**
     * The map's orientation.
     */
    @NotNull
    private String orientation = "orthogonal";

    /**
     * Whether the map carries the contract's marker property, which makes it an engine map.
     */
    private boolean engine = true;

    /**
     * Whether the map has no fixed size.
     */
    private boolean infinite;

    /**
     * The map's class.
     */
    @NotNull
    private String mapClass = "";

    /**
     * Leaves out the contract's marker property, so the map is no engine map unless its class makes it one.
     *
     * @return this builder
     */
    @NotNull
    public TestMaps plain() {
        this.engine = false;
        return this;
    }

    /**
     * Gives the map a class.
     *
     * @param value the class
     * @return this builder
     */
    @NotNull
    public TestMaps mapClass(@NotNull final String value) {
        this.mapClass = value;
        return this;
    }

    /**
     * Starts a map.
     *
     * @param width  the width in tiles
     * @param height the height in tiles
     */
    public TestMaps(final int width, final int height) {
        this.width = width;
        this.height = height;
    }

    /**
     * Makes the map infinite: its width and height mean nothing, its cells and objects may lie anywhere.
     *
     * @return this builder
     */
    @NotNull
    public TestMaps infinite() {
        this.infinite = true;
        return this;
    }

    /**
     * Gives the map another orientation.
     *
     * @param value the orientation
     * @return this builder
     */
    @NotNull
    public TestMaps orientation(@NotNull final String value) {
        this.orientation = value;
        return this;
    }

    /**
     * Adds an object layer of rectangles, each given as x, y, width and height.
     *
     * @param name       the layer's name
     * @param properties the layer's properties
     * @param rectangles the rectangles
     * @return this builder
     */
    @NotNull
    public TestMaps objects(@NotNull final String name,
                     @NotNull final List<Property> properties,
                     @NotNull final double[]... rectangles) {
        final String id = "layer-" + (this.layers.size() + 1);
        final Layer plain = Layer.of(id, this.layers.size() + 1, LayerKind.OBJECTS, name);
        this.layers.add(with(plain, "", properties, Optional.empty()));
        final ObjectSet<MapObject> set = new ObjectSet<>();
        int tmxId = 1 + this.objects.values().stream().mapToInt(ObjectSet::size).sum();
        for (final double[] rectangle : rectangles) {
            set.put(StableIds.next(), MapObject.rectangle(tmxId, String.format("%05d", tmxId),
                    rectangle[0], rectangle[1], rectangle[2], rectangle[3]));
            tmxId++;
        }
        this.objects.put(id, set);
        return this;
    }

    /**
     * Adds an object layer of given objects.
     *
     * @param name    the layer's name
     * @param members the objects
     * @return this builder
     */
    @NotNull
    public TestMaps shapes(@NotNull final String name, @NotNull final MapObject... members) {
        final String id = "layer-" + (this.layers.size() + 1);
        this.layers.add(Layer.of(id, this.layers.size() + 1, LayerKind.OBJECTS, name));
        final ObjectSet<MapObject> set = new ObjectSet<>();
        for (final MapObject member : members) {
            set.put(StableIds.next(), member);
        }
        this.objects.put(id, set);
        return this;
    }

    /**
     * Adds a tile layer whose given cells hold the gid 1.
     *
     * @param name  the layer's name
     * @param cells the filled cells, each as x and y
     * @return this builder
     */
    @NotNull
    public TestMaps tiles(@NotNull final String name, @NotNull final int[]... cells) {
        final String id = "layer-" + (this.layers.size() + 1);
        this.layers.add(Layer.of(id, this.layers.size() + 1, LayerKind.TILES, name));
        final Grid grid = new Grid();
        for (final int[] cell : cells) {
            grid.set(cell[0], cell[1], 1);
        }
        this.tiles.put(id, grid);
        return this;
    }

    /**
     * Adds a data layer with the collision role by its class, whose given cells are 1.
     *
     * @param subdivision the cells per tile
     * @param cells       the non-zero cells, each as x and y
     * @return this builder
     */
    @NotNull
    public TestMaps collisionData(final int subdivision, @NotNull final int[]... cells) {
        final String id = "layer-" + (this.layers.size() + 1);
        final Layer plain = Layer.of(id, this.layers.size() + 1, LayerKind.DATA, "Painted collision");
        this.layers.add(with(plain, Glazz2dRoles.id(Glazz2dRoles.COLLISION), List.of(),
                Optional.of(new DataLayerSpec(1, subdivision, List.of()))));
        final Grid grid = new Grid();
        for (final int[] cell : cells) {
            grid.set(cell[0], cell[1], 1);
        }
        this.data.put(id, grid);
        return this;
    }

    /**
     * Adds a data layer with the season collision role by its class, at one cell per pixel.
     *
     * @param season the season
     * @param cells  the non-zero cells, each as x and y
     * @return this builder
     */
    @NotNull
    public TestMaps seasonData(@NotNull final String season, @NotNull final int[]... cells) {
        final String id = "layer-" + (this.layers.size() + 1);
        final Layer plain = Layer.of(id, this.layers.size() + 1, LayerKind.DATA, "Painted " + season);
        this.layers.add(with(plain, Glazz2dRoles.id(Glazz2dRoles.SEASON_COLLISION),
                List.of(Property.string(Glazz2dRoles.SEASON_PROPERTY, season)),
                Optional.of(new DataLayerSpec(1, 16, List.of()))));
        final Grid grid = new Grid();
        for (final int[] cell : cells) {
            grid.set(cell[0], cell[1], 1);
        }
        this.data.put(id, grid);
        return this;
    }

    /**
     * Builds the map.
     *
     * @return the map
     */
    @NotNull
    public TileMap build() {
        final MapHead plain = MapHead.orthogonal(this.width, this.height, 16, 16);
        final MapHead head = new MapHead(plain.version(), plain.tiledVersion(), this.mapClass, this.orientation,
                plain.renderOrder(), plain.compressionLevel(), plain.width(), plain.height(), plain.tileWidth(),
                plain.tileHeight(), plain.hexSideLength(), plain.staggerAxis(), plain.staggerIndex(),
                plain.parallaxOriginX(), plain.parallaxOriginY(), plain.backgroundColor(), this.infinite,
                this.layers.size() + 1, 1000, this.engine ? List.of(Property.string(ContractChecks.MARKER,
                "0.27,0.5,0.77,1.0")) : plain.properties(), plain.editorSettings(), plain.tilesets(),
                this.layers, plain.variants(), plain.form(), plain.file());
        return new TileMap(head, this.tiles, this.objects, this.data);
    }

    /**
     * Copies a layer with a class, properties and a data layer's spec.
     *
     * @param plain      the layer
     * @param className  the class
     * @param properties the properties
     * @param spec       the spec
     * @return the copy
     */
    @NotNull
    public static Layer with(@NotNull final Layer plain,
                      @NotNull final String className,
                      @NotNull final List<Property> properties,
                      @NotNull final Optional<DataLayerSpec> spec) {
        return new Layer(plain.id(), plain.tmxId(), plain.kind(), plain.name(), className, plain.width(),
                plain.height(), plain.visible(), plain.locked(), plain.opacity(), plain.tintColor(), plain.offsetX(),
                plain.offsetY(), plain.parallaxX(), plain.parallaxY(), plain.mode(), properties, plain.data(),
                plain.color(), plain.drawOrder(), plain.image(), plain.repeatX(), plain.repeatY(), plain.layers(),
                spec, plain.variant(), plain.form());
    }
}
