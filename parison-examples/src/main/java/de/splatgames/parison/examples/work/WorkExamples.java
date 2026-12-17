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

package de.splatgames.parison.examples.work;

import static de.splatgames.parison.examples.tilemap.TilemapModule.MAP;
import static de.splatgames.parison.examples.tilemap.TilemapModule.TILESET;

import de.splatgames.parison.examples.tilemap.TileMap;
import de.splatgames.parison.examples.tilemap.TilemapData;
import de.splatgames.parison.examples.tilemap.TilemapModule;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.activity.ActivitySpec;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.work.ProgressState;
import de.splatgames.parison.module.api.work.WorkCount;
import de.splatgames.parison.module.api.work.WorkQueue;
import de.splatgames.parison.module.api.work.WorkScope;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * Examples for activities, work queues and work counts: {@link ActivitySpec}, {@link WorkQueue}, {@link WorkCount},
 * {@link WorkScope} and {@link DocumentSpec#work(java.util.function.Function)}, shown with a map editor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorkExamples {

    /**
     * Prevents instantiation; the class only holds examples.
     */
    private WorkExamples() {
    }

    /**
     * Declares what people do with the map editor.
     *
     * @param module the specification to declare into; it must declare the map and the tileset as well
     */
    public static void declareActivities(@NotNull final ModuleSpec module) {
        // @start region="declareActivities"
        module.activity("paint-maps")
                .displayName("Paint maps")
                .displayName("de", "Karten malen")
                .displayName("ja", "マップを描く")
                .description("Lay out terrain and decoration on the tile layers")
                .areas(MAP, TILESET);
        module.activity("place-objects")
                .displayName("Place objects")
                .displayName("de", "Objekte platzieren")
                .description("Put spawn points, items and triggers on the maps")
                .areas(MAP);
        module.activity("letter-signs")
                .displayName("Letter signs")
                .description("Write the texts on signs and boards, one language at a time")
                .areas(MAP)
                .perLanguage();
        // @end
    }

    /**
     * Declares the map with two named queues, each serving one activity.
     *
     * @param module the specification to declare into; it must declare the activities of
     *               {@link #declareActivities(ModuleSpec)}
     */
    public static void declareQueues(@NotNull final ModuleSpec module) {
        // @start region="declareQueues"
        module.document(MAP)
                .data(TilemapData.CURRENT, new TilemapData())
                .initial(TileMap::empty)
                .queue(WorkQueue.of("unplaced-spawns", ProgressState.PROBLEM, "Unplaced spawn points")
                        .named("de", "Nicht platzierte Spawnpunkte")
                        .named("ja", "未配置のスポーン地点")
                        .forActivities("place-objects"))
                .queue(WorkQueue.of("empty-chunks", ProgressState.MISSING, "Chunks to paint")
                        .named("de", "Zu malende Abschnitte")
                        .named("ja", "未描画のチャンク")
                        .forActivities("paint-maps"))
                .work(TileMap::openWork);
        // @end
    }

    /**
     * Declares the map with a work function written in place, counting one region.
     *
     * @param module the specification to declare into
     */
    public static void declareWork(@NotNull final ModuleSpec module) {
        // @start region="declareWork"
        module.document(MAP)
                .data(TilemapData.CURRENT, new TilemapData())
                .initial(TileMap::empty)
                .queue(WorkQueue.of("unplaced-spawns", ProgressState.PROBLEM, "Unplaced spawn points"))
                .queue(WorkQueue.of("empty-chunks", ProgressState.MISSING, "Chunks to paint"))
                .work(map -> List.of(
                        WorkCount.of("unplaced-spawns", map.unplacedSpawns()),
                        WorkCount.of("empty-chunks", WorkScope.of("Cave"), map.emptyChunks("Cave"))));
        // @end
    }

    /**
     * Builds a language scope and a plain scope.
     *
     * @return the two scopes, the language first
     */
    @NotNull
    public static List<WorkScope> workScopes() {
        // @start region="workScopes"
        final WorkScope japanese = WorkScope.language("ja");
        final WorkScope cave = WorkScope.of("Cave");
        // @end
        return List.of(japanese, cave);
    }

    /**
     * Builds the counts of a map with two unplaced spawn points and five unpainted chunks in the cave.
     *
     * @return the counts
     */
    @NotNull
    public static List<WorkCount> workCounts() {
        // @start region="workCounts"
        final List<WorkCount> counts = List.of(
                WorkCount.of("unplaced-spawns", 2),
                WorkCount.of("empty-chunks", WorkScope.of("Cave"), 5));
        // @end
        return counts;
    }

    /**
     * Returns the work a module's test checks for a map.
     *
     * @param definition the checked definition of a module that declares the map with work
     * @param map        the map
     * @return the counts of the map
     */
    @NotNull
    public static List<WorkCount> checkWork(@NotNull final ModuleDefinition definition, @NotNull final TileMap map) {
        // @start region="checkWork"
        final List<WorkCount> work = definition.document(TilemapModule.MAP).orElseThrow()
                .workOf(map);
        // @end
        return work;
    }
}
