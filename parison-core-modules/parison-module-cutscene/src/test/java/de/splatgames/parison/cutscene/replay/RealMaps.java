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

package de.splatgames.parison.cutscene.replay;

import de.splatgames.parison.cutscene.replay.time.MapGround;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.layer.LayerKind;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.service.MapsService;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.service.ServiceCall;
import de.splatgames.parison.module.api.service.ServiceCaller;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;

/**
 * Maps as the Maps module knows them, for tests that need its ways.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RealMaps {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private RealMaps() {
    }

    /**
     * Returns the village alone, with walls on it.
     *
     * @param orientation how its cells lie
     * @param width       the columns
     * @param height      the rows
     * @param walls       the walls
     * @return the ground
     */
    @NotNull
    static MapGround village(@NotNull final String orientation, final int width, final int height,
                             @NotNull final List<MapObject> walls) {
        return new MapGround(maps(orientation, width, height, walls));
    }

    /**
     * Returns the maps of a project that has only the village, with walls on it.
     *
     * @param orientation how its cells lie
     * @param width       the columns
     * @param height      the rows
     * @param walls       the walls
     * @return the maps
     */
    @NotNull
    static MapsService maps(@NotNull final String orientation, final int width, final int height,
                            @NotNull final List<MapObject> walls) {
        final List<Layer> layers = List.of(Layer.of("ground", 1, LayerKind.TILES, "Ground"),
                Layer.of("walls", 2, LayerKind.OBJECTS, "Collision"));
        final MapHead head = new MapHead(Optional.of("1.10"), Optional.empty(), "", orientation,
                Optional.of("right-down"), -1, width, height, Stage.CELL, orientation.equals("isometric")
                        ? Stage.CELL / 2 : Stage.CELL, 0, Optional.empty(), Optional.empty(), 0.0, 0.0,
                Optional.empty(), false, 3, 1, List.of(), Optional.empty(), List.of(), layers, List.of(),
                Optional.empty(), FileForm.XML);
        final ObjectSet<MapObject> objects = new ObjectSet<>();
        for (int index = 0; index < walls.size(); index++) {
            objects.put(String.format("019a0000-0000-7000-8000-%012d", index), walls.get(index));
        }
        final TileMap map = new TileMap(head, new TreeMap<>(), new TreeMap<>(Map.of("walls", objects)),
                new TreeMap<>());
        return new MapsService(ServiceCall.of("p1", new ServiceCaller("person-1",
                ModuleId.of("core.cutscene")), ProjectDocuments.of(List.of(new ProjectDocument<>(MapApi.MAP,
                Stage.VILLAGE.id(), "Village", map)))));
    }

    /**
     * Returns a wall.
     *
     * @param number its number on the map
     * @param cellX  its first column
     * @param cellY  its first row
     * @param width  its columns
     * @param height its rows
     * @return the wall
     */
    @NotNull
    static MapObject wall(final int number, final int cellX, final int cellY, final int width, final int height) {
        return MapObject.rectangle(number, "", cellX * Stage.CELL, cellY * Stage.CELL, width * Stage.CELL,
                height * Stage.CELL);
    }
}
