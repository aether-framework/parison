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
package de.splatgames.parison.map.create;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.map.MapModule;
import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.create.CreateMap;
import de.splatgames.parison.map.api.create.CreatedMap;
import de.splatgames.parison.map.api.object.MapObject;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.tiled.Target;
import de.splatgames.parison.map.tiled.TmxFormat;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.action.ActionCall;
import de.splatgames.parison.module.api.action.ActionFailure;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolIntent;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * Makes a map, {@code core.map.map_create}: empty, or from the Tiled file a module ships, named as typed.
 *
 * <p>The file is read as an import reads a map, without a view of the project; a file that uses a tileset is refused,
 * since the tileset's files would not be in the project. The answer names every named object by its stable id.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapCreation {

    /**
     * Reads the Tiled file of a request.
     */
    @NotNull
    private static final TmxFormat TMX = new TmxFormat(Target.CURRENT);

    /**
     * Not instantiable.
     */
    private MapCreation() {
    }

    /**
     * Declares the action.
     *
     * @param module the module specification
     * @throws NullPointerException if {@code module} is {@code null}
     */
    public static void declare(@NotNull final ModuleSpec module) {
        Objects.requireNonNull(module, "module");
        module.action(CreateMap.ACTION, MapCreation::create)
                .title("Make a map, empty or from a Tiled file")
                .intent(ToolIntent.ADD)
                .documents(MapApi.MAP);
    }

    /**
     * Makes the map.
     *
     * @param call the call
     * @return the new map's id and its named objects
     * @throws ActionFailure if the name is blank, or the file is no map or uses a tileset
     */
    @NotNull
    static CreatedMap create(@NotNull final ActionCall<CreateMap> call) throws ActionFailure {
        final CreateMap input = call.input();
        final String name = input.name().strip();
        if (name.isEmpty()) {
            throw new ActionFailure("A map needs a name, so nothing was made.");
        }
        final TileMap map;
        if (input.tmx().isEmpty()) {
            map = TileMap.empty();
        } else {
            final FileSet file = FileSet.builder()
                    .add(TmxFormat.FILE, input.tmx().get().getBytes(StandardCharsets.UTF_8)).build();
            final DataResult<TileMap> read = TMX.readNew(file, TileMap.empty());
            if (read.isError()) {
                throw new ActionFailure("The map \"" + name + "\" could not be read, so nothing was made: "
                        + read.error().orElse("unknown problem"));
            }
            map = read.result().orElseThrow();
            if (!map.head().tilesets().isEmpty()) {
                throw new ActionFailure("The map \"" + name + "\" uses a tileset whose files are not in the "
                        + "project, so nothing was made.");
            }
        }
        final JsonNode json = MapModule.MAP_PARTS.toJson(map).getOrThrow(IllegalStateException::new);
        final DocumentRef created = call.edits().createDocumentAs(MapApi.MAP, input.folder().orElse(null), name,
                json);
        return new CreatedMap(created.id(), places(map));
    }

    /**
     * Returns the named objects of a map.
     *
     * @param map the map
     * @return the stable id of each named object by its name, the smallest stable id of a shared name
     */
    @NotNull
    private static Map<String, String> places(@NotNull final TileMap map) {
        final Map<String, String> places = new TreeMap<>();
        for (final ObjectSet<MapObject> layer : map.objects().values()) {
            layer.objects().forEach((id, object) -> {
                if (!object.name().isBlank()) {
                    places.merge(object.name(), id, (first, second) -> first.compareTo(second) <= 0 ? first : second);
                }
            });
        }
        return places;
    }
}
