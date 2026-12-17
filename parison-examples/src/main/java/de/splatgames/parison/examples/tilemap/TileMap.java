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

package de.splatgames.parison.examples.tilemap;

import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.module.api.work.WorkScope;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;

/**
 * The content of the example map: how many chunks of each region are still unpainted, and how many spawn points wait
 * to be placed.
 *
 * @param emptyChunks    the number of unpainted chunks by region name, for example {@code Cave}
 * @param unplacedSpawns the number of spawn points that have no position on the map yet
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record TileMap(@NotNull Map<String, Integer> emptyChunks, int unplacedSpawns) {

    /**
     * Returns a map with no regions and nothing to place.
     *
     * @return the content of a new map
     */
    @NotNull
    public static TileMap empty() {
        return new TileMap(Map.of(), 0);
    }

    /**
     * Returns the number of unpainted chunks of one region.
     *
     * @param region the region name
     * @return the number, 0 for a region the map does not have
     */
    public int emptyChunks(@NotNull final String region) {
        return this.emptyChunks.getOrDefault(region, 0);
    }

    /**
     * Counts the open work of the map: the unplaced spawn points of the whole map, and the unpainted chunks per
     * region.
     *
     * @return the counts, the regions in the order of their names
     */
    @NotNull
    public List<WorkCount> openWork() {
        final List<WorkCount> counts = new ArrayList<>();
        counts.add(WorkCount.of("unplaced-spawns", this.unplacedSpawns));
        new TreeMap<>(this.emptyChunks).forEach((region, chunks) ->
                counts.add(WorkCount.of("empty-chunks", WorkScope.of(region), chunks)));
        return counts;
    }
}
