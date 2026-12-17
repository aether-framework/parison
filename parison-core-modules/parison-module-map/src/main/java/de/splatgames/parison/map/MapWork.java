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

package de.splatgames.parison.map;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.module.api.ModuleSpec;
import org.jetbrains.annotations.NotNull;

/**
 * The work people do with the Map module, as Parison asks them about it.
 *
 * <p>Two activities so far: painting maps, with its picture and the live demo its card plays, and placing objects,
 * with its picture; terrain comes with the terrain tools. The browser code contributes the demo under the same
 * name.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MapWork {

    /**
     * The activity of painting maps.
     */
    @NotNull
    static final String PAINT_MAPS = "paint-maps";

    /**
     * The activity of placing objects on maps.
     */
    @NotNull
    static final String PLACE_OBJECTS = "place-objects";

    /**
     * The live demo of painting a path, contributed by the module's browser code to {@code shell/demo@1}.
     */
    @NotNull
    static final String PAINT_PATH_DEMO = "paint-path";

    /**
     * Not instantiated.
     */
    private MapWork() {
    }

    /**
     * Declares the activities of painting maps and placing objects and their pictures.
     *
     * @param module the module's specification
     */
    static void declare(@NotNull final ModuleSpec module) {
        module.illustration(PAINT_MAPS)
                .pointTo("way")
                .click()
                .layerIn("path")
                .still()
                .hold(1800);
        module.activity(PAINT_MAPS)
                .displayName("Paint maps")
                .displayName("de", "Karten malen")
                .displayName("ja", "マップを描く")
                .description("Paint the tiles of the game's maps with the tools and keys of Tiled")
                .description("de", "Die Kacheln der Karten des Spiels malen, mit den Werkzeugen und Tasten von Tiled")
                .description("ja", "Tiled と同じツールとキーで、ゲームのマップのタイルを描きます")
                .areas(MapApi.MAP, MapApi.TILESET)
                .illustration(PAINT_MAPS)
                .demo(PAINT_PATH_DEMO);
        module.illustration(PLACE_OBJECTS)
                .pointTo("spot")
                .click()
                .layerIn("placed")
                .still()
                .hold(1800);
        module.activity(PLACE_OBJECTS)
                .displayName("Place objects")
                .displayName("de", "Objekte setzen")
                .displayName("ja", "オブジェクトを置く")
                .description("Place doors, spots, areas and markers on the game's maps, with the object tools of Tiled")
                .description("de", "Türen, Punkte, Bereiche und Markierungen auf die Karten des Spiels setzen, mit "
                        + "den Objektwerkzeugen von Tiled")
                .description("ja", "Tiled と同じオブジェクトツールで、ゲームのマップに扉、地点、範囲、目印を置きます")
                .areas(MapApi.MAP)
                .illustration(PLACE_OBJECTS);
    }
}
