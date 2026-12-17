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

import de.splatgames.parison.map.api.extension.ObjectKind;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.map.api.object.MapObject;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * A location as {@link Maps} answers it: an object other modules may point at, with where it lies.
 *
 * <p>An object is a location when it has a name, or when its {@link MapObject#type()} is the Tiled type of a
 * contributed object kind that declares itself a location ({@link ObjectKind#location()}). Only
 * {@link Maps#object(LocationRef)} also answers an object that is neither.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param ref     the reference to store, which the reference index and "used in" know
 * @param mapName the map document's name
 * @param layer   the stable id of the object layer that holds the object
 * @param object  the object as stored
 * @param kind    the id of the contributed object kind the object is of, such as {@code acme.npc:npc-spot}, or empty
 * @param cell    the cell under the object's position, for the map's orientation
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Maps#locations(LocationQuery)
 */
public record Location(@NotNull LocationRef ref,
                       @NotNull String mapName,
                       @NotNull String layer,
                       @NotNull MapObject object,
                       @NotNull Optional<String> kind,
                       @NotNull CellPoint cell) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Location {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(mapName, "mapName");
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(object, "object");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(cell, "cell");
    }

    /**
     * Returns the location's name, the object's name.
     *
     * @return the name, empty for an unnamed object of a location kind
     */
    @NotNull
    public String name() {
        return this.object.name();
    }
}
