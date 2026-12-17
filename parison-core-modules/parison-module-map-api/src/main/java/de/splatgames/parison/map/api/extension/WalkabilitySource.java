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

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.Maps;
import de.splatgames.parison.map.api.VariantValues;
import de.splatgames.parison.map.api.Walker;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Marks cells a walker cannot enter, as another module contributes it to {@link MapApi#WALKABILITY}: an engine's pixel
 * collision, deep water for people, fences for animals.
 *
 * <p>{@link Maps#walkability} and {@link Maps#route} ask every source of the modules enabled in the project, area by
 * area: a route asks for the 32 by 32 cells around the cells it reaches, so a source marks only
 * {@link BlockedCells#area()}. A cell is blocked when the built-in sources or any contributed source blocks it; sources
 * only add blocks. A source that throws is contained and reported against its contributor, and its area counts as
 * marked by it with nothing. A question asked under {@link VariantValues} reaches the source through
 * {@link #mark(MapCheckContext, Walker, VariantValues, BlockedCells)}.
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=walkabilitySource :
 * spec.contribute(MapApi.WALKABILITY, (context, walker, cells) -> {
 *     if (!walker.kind().equals("boat")) {
 *         cells.block(cells.area().x(), cells.area().y());
 *     }
 * });
 * }
 *
 * <p>Implementations are thread-safe, quick and free of side effects.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see BlockedCells
 */
@FunctionalInterface
@ApiStatus.OverrideOnly
public interface WalkabilitySource {

    /**
     * Marks the blocked cells of an area.
     *
     * @param context the map and what the Map module knows about it
     * @param walker  who walks
     * @param cells   the area to mark; marks outside it are ignored
     */
    void mark(@NotNull final MapCheckContext context, @NotNull final Walker walker, @NotNull final BlockedCells cells);

    /**
     * Marks the blocked cells of an area under variant values, such as open water that winter freezes over.
     *
     * <p>{@link Maps} calls this overload for the questions asked with {@link VariantValues} and the one without
     * values for the others, so a source that knows no variants keeps working unchanged: by default this overload
     * marks as {@link #mark(MapCheckContext, Walker, BlockedCells)} does. A source whose blocks depend on a variant
     * overrides it; layers bound to a variant are left out by
     * {@link VariantValues#layersLeftOut(de.splatgames.parison.map.api.tilemap.MapHead)}.
     *
     * @param context the map and what the Map module knows about it
     * @param walker  who walks
     * @param values  the variant values the question is asked in; a dimension they do not name stands at its base
     * @param cells   the area to mark; marks outside it are ignored
     */
    default void mark(@NotNull final MapCheckContext context,
                      @NotNull final Walker walker,
                      @NotNull final VariantValues values,
                      @NotNull final BlockedCells cells) {
        this.mark(context, walker, cells);
    }
}
