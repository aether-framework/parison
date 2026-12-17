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

import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.Walker;
import de.splatgames.parison.map.api.extension.BlockedCells;
import de.splatgames.parison.map.api.extension.MapCheckContext;
import de.splatgames.parison.map.api.extension.WalkabilitySource;
import de.splatgames.parison.map.api.geometry.CellRect;
import de.splatgames.parison.map.api.tilemap.TileMap;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Blocks the cells where the player cannot stand: a cell is blocked when the player's foot box, 10 by 4 pixels with
 * its bottom edge at the feet, centered on the cell's center, touches a solid pixel of the collision.
 *
 * <p>The pixels are those of {@link CollisionPixels}: the collision layers' rectangles and the collision data layers'
 * cells, without a season's extra collision. Asked with variant values, the layers the values leave out count no
 * more and the chosen season's collision is added. The foot box is the soles of the walking sprite, the same box the
 * engine tests against its bitfields, so a route the Map module finds over these cells is one the player can walk at
 * the cells' centers. Maps of other orientations than orthogonal are left alone.
 *
 * <p>The area is read in bands of rows, so a large area never holds more than one band's pixels at once.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class FootWalkability implements WalkabilitySource {

    /**
     * The rows of cells read at once.
     */
    private static final int BAND_ROWS = 32;

    /**
     * The id of the variant dimension whose value names the season.
     */
    @NotNull
    private static final String SEASON = "season";

    /**
     * Creates the source.
     */
    public FootWalkability() {
        // Stateless.
    }

    /**
     * Blocks the cells of the asked area where the foot box touches solid pixels.
     *
     * @param context the map
     * @param walker  who walks; every walker stands on the player's feet
     * @param cells   the area and the cells blocked so far
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void mark(@NotNull final MapCheckContext context,
                     @NotNull final Walker walker,
                     @NotNull final BlockedCells cells) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(walker, "walker");
        Objects.requireNonNull(cells, "cells");
        mark(context.map(), null, Set.of(), cells);
    }

    /**
     * Blocks the cells of the asked area where the foot box touches solid pixels under variant values: the layers the
     * values leave out add nothing, and the season the values choose adds its season collision.
     *
     * <p>The season is the value chosen for the map's variant dimension {@value #SEASON}, its base when the values
     * name none; on a map without that dimension it is the value the values name for it, if any.
     *
     * @param context the map
     * @param walker  who walks; every walker stands on the player's feet
     * @param values  the variant values
     * @param cells   the area and the cells blocked so far
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    public void mark(@NotNull final MapCheckContext context,
                     @NotNull final Walker walker,
                     @NotNull final VariantValues values,
                     @NotNull final BlockedCells cells) {
        Objects.requireNonNull(context, "context");
        Objects.requireNonNull(walker, "walker");
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(cells, "cells");
        final TileMap map = context.map();
        final String season = map.head().variants().stream().filter(dimension -> dimension.id().equals(SEASON))
                .findFirst().map(values::chosen).orElseGet(() -> values.value(SEASON).orElse(null));
        mark(map, season, values.layersLeftOut(map.head()), cells);
    }

    /**
     * Blocks the cells of the asked area where the foot box touches solid pixels.
     *
     * @param map     the map
     * @param season  the season whose collision is added, or {@code null} for the base collision
     * @param leftOut the ids of the layers that add nothing
     * @param cells   the area and the cells blocked so far
     */
    private static void mark(@NotNull final TileMap map,
                             @Nullable final String season,
                             @NotNull final Set<String> leftOut,
                             @NotNull final BlockedCells cells) {
        if (!"orthogonal".equals(map.head().orientation())) {
            return;
        }
        final int tileWidth = map.head().tileWidth();
        final int tileHeight = map.head().tileHeight();
        if (tileWidth < 1 || tileHeight < 1) {
            return;
        }
        final CellRect area = cells.area();
        for (int bandTop = area.y(); bandTop < area.y() + area.height(); bandTop += BAND_ROWS) {
            final int bandRows = Math.min(BAND_ROWS, area.y() + area.height() - bandTop);
            final int left = area.x() * tileWidth - CollisionPixels.FOOT_WIDTH;
            final int top = bandTop * tileHeight - CollisionPixels.FOOT_HEIGHT;
            final long width = (long) area.width() * tileWidth + 2L * CollisionPixels.FOOT_WIDTH;
            final long height = (long) bandRows * tileHeight + 2L * CollisionPixels.FOOT_HEIGHT;
            if (width * height > CollisionPixels.MAX_PIXELS) {
                return;
            }
            final CollisionPixels pixels = CollisionPixels.of(map, season, left, top, (int) width, (int) height, true,
                    leftOut);
            if (pixels.count() == 0) {
                continue;
            }
            for (int row = bandTop; row < bandTop + bandRows; row++) {
                for (int column = area.x(); column < area.x() + area.width(); column++) {
                    final int feetX = column * tileWidth + tileWidth / 2;
                    final int feetY = row * tileHeight + tileHeight / 2 + CollisionPixels.FOOT_HEIGHT / 2;
                    if (pixels.footSolid(feetX, feetY)) {
                        cells.block(column, row);
                    }
                }
            }
        }
    }

    /**
     * Names the source.
     *
     * @return {@code FootWalkability[10 x 4]}
     */
    @NotNull
    @Override
    public String toString() {
        return "FootWalkability[" + CollisionPixels.FOOT_WIDTH + " x " + CollisionPixels.FOOT_HEIGHT + "]";
    }
}
