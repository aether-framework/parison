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

package de.splatgames.parison.cutscene.api.export;

import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Where a spot of a scene lies: always in pixels, and as a cell, a named place or a layer if it is one.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ExportedSpot {

    /**
     * The map.
     */
    @NotNull
    private final DocumentRef map;

    /**
     * The x coordinate in pixels.
     */
    private final double x;

    /**
     * The y coordinate in pixels.
     */
    private final double y;

    /**
     * The cell, or {@code null}.
     */
    @Nullable
    private final CellPoint cell;

    /**
     * The name of the place, or {@code null}.
     */
    @Nullable
    private final String place;

    /**
     * The layer, or {@code null}.
     */
    @Nullable
    private final String layer;

    /**
     * Creates a spot.
     *
     * @param map   the map
     * @param x     the x coordinate in pixels
     * @param y     the y coordinate in pixels
     * @param cell  the cell, or {@code null}
     * @param place the name of the place, or {@code null}
     * @param layer the layer, or {@code null}
     */
    private ExportedSpot(@NotNull final DocumentRef map, final double x, final double y,
                         @Nullable final CellPoint cell, @Nullable final String place,
                         @Nullable final String layer) {
        this.map = map;
        this.x = x;
        this.y = y;
        this.cell = cell;
        this.place = place;
        this.layer = layer;
    }

    /**
     * Returns a spot that is no cell and no named place.
     *
     * @param map the map
     * @param x   the x coordinate in pixels
     * @param y   the y coordinate in pixels
     * @return the spot
     * @throws NullPointerException if {@code map} is {@code null}
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static ExportedSpot of(@NotNull final DocumentRef map, final double x, final double y) {
        return new ExportedSpot(Objects.requireNonNull(map, "map"), x, y, null, null, null);
    }

    /**
     * Returns this spot as a cell.
     *
     * @param at the cell
     * @return the copy
     * @throws NullPointerException if {@code at} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ExportedSpot withCell(@NotNull final CellPoint at) {
        return new ExportedSpot(this.map, this.x, this.y, Objects.requireNonNull(at, "at"), this.place, this.layer);
    }

    /**
     * Returns this spot as a named place.
     *
     * @param name the name the map's export gives the place
     * @return the copy
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ExportedSpot withPlace(@NotNull final String name) {
        return new ExportedSpot(this.map, this.x, this.y, this.cell, Objects.requireNonNull(name, "name"),
                this.layer);
    }

    /**
     * Returns this spot on a layer.
     *
     * @param name the name the map's export gives the layer
     * @return the copy
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ExportedSpot withLayer(@NotNull final String name) {
        return new ExportedSpot(this.map, this.x, this.y, this.cell, this.place, Objects.requireNonNull(name, "name"));
    }

    /**
     * Returns the map the spot lies on.
     *
     * @return the map
     */
    @NotNull
    public DocumentRef map() {
        return this.map;
    }

    /**
     * Returns the x coordinate.
     *
     * @return pixels from the left edge of the map
     */
    public double x() {
        return this.x;
    }

    /**
     * Returns the y coordinate.
     *
     * @return pixels from the upper edge of the map
     */
    public double y() {
        return this.y;
    }

    /**
     * Returns the cell, if the spot is one.
     *
     * @return the cell, or empty for a spot between cells; it is never rounded, so no export moves anybody unnoticed
     */
    @NotNull
    public Optional<CellPoint> cell() {
        return Optional.ofNullable(this.cell);
    }

    /**
     * Returns the named place, if the spot is one.
     *
     * @return the name the map's export gives the place, or empty
     */
    @NotNull
    public Optional<String> place() {
        return Optional.ofNullable(this.place);
    }

    /**
     * Returns the layer somebody chose for the spot.
     *
     * @return the name the map's export gives the layer, or empty for the usual one
     */
    @NotNull
    public Optional<String> layer() {
        return Optional.ofNullable(this.layer);
    }
}
