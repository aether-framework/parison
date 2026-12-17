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

package de.splatgames.parison.map.service;

import de.splatgames.parison.map.api.extension.MapCheckContext;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;

/**
 * One map as the service and the contributions see it: the document, the project's contributions and the tilesets
 * the person may see.
 *
 * <p>Instances are confined to the use of the service that made them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ServiceMap implements MapCheckContext {

    /**
     * The map document's id.
     */
    @NotNull
    private final String id;

    /**
     * The map document's name.
     */
    @NotNull
    private final String name;

    /**
     * The map.
     */
    @NotNull
    private final TileMap map;

    /**
     * The project's contributions.
     */
    @NotNull
    private final MapExtensions extensions;

    /**
     * Finds a tileset document the person may see by id.
     */
    @NotNull
    private final Function<String, Optional<Tileset>> tilesets;

    /**
     * The ids of the tileset documents the person sees with a name.
     */
    @NotNull
    private final Function<String, java.util.List<String>> named;

    /**
     * The map's geometry.
     */
    @NotNull
    private final MapGeometry geometry;

    /**
     * Creates the view of a map.
     *
     * @param id         the map document's id
     * @param name       the map document's name
     * @param map        the map
     * @param extensions the project's contributions
     * @param tilesets   finds a tileset document the person may see by id
     * @param named      finds the ids of the tileset documents the person may see with a name
     */
    ServiceMap(@NotNull final String id,
               @NotNull final String name,
               @NotNull final TileMap map,
               @NotNull final MapExtensions extensions,
               @NotNull final Function<String, Optional<Tileset>> tilesets,
               @NotNull final Function<String, java.util.List<String>> named) {
        this.id = id;
        this.name = name;
        this.map = map;
        this.extensions = extensions;
        this.tilesets = tilesets;
        this.named = named;
        this.geometry = new MapGeometry(map.head());
    }

    /**
     * Returns the map document's id.
     *
     * @return the id
     */
    @NotNull
    @Override
    public String mapId() {
        return this.id;
    }

    /**
     * Returns the map document's name.
     *
     * @return the name
     */
    @NotNull
    @Override
    public String mapName() {
        return this.name;
    }

    /**
     * Returns the map.
     *
     * @return the map
     */
    @NotNull
    @Override
    public TileMap map() {
        return this.map;
    }

    /**
     * Returns the contributed kind an object is of.
     *
     * @param object the object
     * @return the kind's id, or empty
     */
    @NotNull
    @Override
    public Optional<String> kindOf(@NotNull final MapObject object) {
        return this.extensions.kindIdOf(Objects.requireNonNull(object, "object"));
    }

    /**
     * Returns the role of a layer.
     *
     * @param layer the layer
     * @return the role's id, or empty
     */
    @NotNull
    @Override
    public Optional<String> roleOf(@NotNull final Layer layer) {
        return this.extensions.roleOf(this.map.head(), Objects.requireNonNull(layer, "layer"));
    }

    /**
     * Returns a tileset the map uses.
     *
     * @param use the use
     * @return the embedded tileset or the document's, or empty if the document is missing or hidden
     */
    @NotNull
    @Override
    public Optional<Tileset> tileset(@NotNull final TilesetUse use) {
        Objects.requireNonNull(use, "use");
        if (use.embedded().isPresent()) {
            return use.embedded();
        }
        return use.tileset().flatMap(ref -> this.tilesets.apply(ref.id()));
    }

    /**
     * Finds a tileset document by a path's file name, preferring one the map uses.
     *
     * @param path the path
     * @return the tileset, or empty
     */
    @NotNull
    @Override
    public Optional<Tileset> tilesetAt(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        final String file = path.substring(path.lastIndexOf('/') + 1);
        final int dot = file.lastIndexOf('.');
        final String name = dot > 0 ? file.substring(0, dot) : file;
        final java.util.List<String> ids = this.named.apply(name);
        for (final TilesetUse use : this.map.head().tilesets()) {
            if (use.tileset().isPresent() && ids.contains(use.tileset().get().id())) {
                return this.tilesets.apply(use.tileset().get().id());
            }
        }
        return ids.size() == 1 ? this.tilesets.apply(ids.getFirst()) : Optional.empty();
    }

    /**
     * Returns the project's contributions.
     *
     * @return the contributions
     */
    @NotNull
    MapExtensions extensions() {
        return this.extensions;
    }

    /**
     * Returns the map's geometry.
     *
     * @return the geometry
     */
    @NotNull
    MapGeometry geometry() {
        return this.geometry;
    }

    /**
     * Names the map.
     *
     * @return for example {@code ServiceMap[m1 Harbor]}
     */
    @NotNull
    @Override
    public String toString() {
        return "ServiceMap[" + this.id + " " + this.name + "]";
    }
}
