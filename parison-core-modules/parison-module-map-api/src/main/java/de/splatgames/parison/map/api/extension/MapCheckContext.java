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

package de.splatgames.parison.map.api.extension;

import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.api.tileset.Tileset;
import de.splatgames.parison.map.api.tileset.TilesetUse;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * What a {@link MapCheck} or a {@link WalkabilitySource} sees: one map, and what the Map module knows about it from the
 * project.
 *
 * <p>Everything is read as the person who asked may see it: a tileset in a hidden folder answers like a missing one.
 * Instances are confined to the call that hands them over; Parison implements the interface.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.NonExtendable
public interface MapCheckContext {

    /**
     * Returns the map document's id.
     *
     * @return the id
     */
    @NotNull
    String mapId();

    /**
     * Returns the map document's name.
     *
     * @return the name
     */
    @NotNull
    String mapName();

    /**
     * Returns the map.
     *
     * @return the whole map
     */
    @NotNull
    TileMap map();

    /**
     * Returns the contributed object kind an object is of.
     *
     * @param object the object
     * @return the kind's id, such as {@code acme.npc:npc-spot}, or empty if its type names no enabled kind
     * @throws NullPointerException if {@code object} is {@code null}
     */
    @NotNull
    Optional<String> kindOf(@NotNull final MapObject object);

    /**
     * Returns the role a layer has, built in or contributed.
     *
     * @param layer the layer
     * @return the role's id, such as {@code core.map:collision}, or empty
     * @throws NullPointerException if {@code layer} is {@code null}
     */
    @NotNull
    Optional<String> roleOf(@NotNull final Layer layer);

    /**
     * Returns the tileset a map uses: the embedded one, or the tileset document it names.
     *
     * @param use the use of the map's head
     * @return the tileset, or empty if its document is missing or hidden
     * @throws NullPointerException if {@code use} is {@code null}
     */
    @NotNull
    Optional<Tileset> tileset(@NotNull final TilesetUse use);

    /**
     * Finds a tileset of the project by the path a property names it by, such as an engine's rule
     * {@code ambient.bird.tileset = birds.tsx} for a tileset the map itself does not use.
     *
     * <p>The tileset is the document the person sees whose name is the path's last segment without its extension:
     * one the map uses if it uses such a tileset, else the only document of that name. Folders in the path are not
     * compared, since a document's place in the project is not a file's place on disk.
     *
     * @param path the path, such as {@code critters/birds.tsx}
     * @return the tileset, or empty if no document has that name, several do and the map uses none of them, or the
     *         person does not see it; empty from a context that cannot look tilesets up by path
     * @throws NullPointerException if {@code path} is {@code null}
     */
    @NotNull
    default Optional<Tileset> tilesetAt(@NotNull final String path) {
        Objects.requireNonNull(path, "path");
        return Optional.empty();
    }
}
