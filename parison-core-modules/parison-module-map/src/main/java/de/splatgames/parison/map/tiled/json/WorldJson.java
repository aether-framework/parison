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

package de.splatgames.parison.map.tiled.json;

import de.splatgames.parison.map.api.form.JsonForm;
import de.splatgames.parison.map.api.form.JsonValue;
import de.splatgames.parison.map.api.world.World;
import de.splatgames.parison.map.api.world.WorldMap;
import de.splatgames.parison.map.tiled.Io;
import de.splatgames.parison.map.tiled.TiledException;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Reads and writes Tiled's {@code .world} file: its maps with their positions, its patterns, and whatever else it
 * says.
 *
 * <p>Tiled writes {@code maps} (each with {@code fileName}, {@code x}, {@code y} and, if known, {@code width} and
 * {@code height}), {@code patterns} when there are any, {@code onlyShowAdjacentMaps} and {@code type}, every object's
 * members sorted by name. A map's file name is resolved to the map document the same import creates and written as the
 * path to it.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorldJson {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private WorldJson() {
    }

    /**
     * Reads a world file.
     *
     * @param text the file as text
     * @param io   the context
     * @return the world
     * @throws TiledException if the file is not a world
     */
    @NotNull
    public static World read(@NotNull final String text, @NotNull final Io io) {
        final QtJson.Parsed parsed = QtJson.parse(text);
        final JsonFields.Reader root = new JsonFields.Reader(parsed.value(), "The world");
        final List<WorldMap> maps = new ArrayList<>();
        for (final JsonValue item : root.array("maps")) {
            maps.add(readMap(item, io));
        }
        final List<JsonValue> patterns = root.array("patterns");
        final Optional<Boolean> adjacent = root.bool("onlyShowAdjacentMaps");
        final Optional<String> type = root.string("type");
        final World plain = new World(maps, patterns, adjacent, type, root.unknown(), Optional.empty(),
                parsed.file());
        final Optional<JsonForm> form = root.form(fields(plain, io));
        return form.isEmpty() ? plain : new World(maps, patterns, adjacent, type, plain.unknown(), form,
                parsed.file());
    }

    /**
     * Writes a world file.
     *
     * @param world the world
     * @param io    the context
     * @return the file's bytes
     */
    @NotNull
    public static byte[] write(@NotNull final World world, @NotNull final Io io) {
        return QtJson.write(JsonFields.write(fields(world, io), world.unknown(), world.form()), world.file());
    }

    /**
     * Lists the members Tiled writes for a world.
     *
     * @param world the world
     * @param io    the context
     * @return the members
     */
    @NotNull
    private static List<JsonFields.Field> fields(@NotNull final World world, @NotNull final Io io) {
        final List<JsonValue> maps = new ArrayList<>();
        for (final WorldMap map : world.maps()) {
            maps.add(writeMap(map, io));
        }
        return List.of(new JsonFields.Field("maps", JsonValue.array(maps), false),
                new JsonFields.Field("patterns", JsonValue.array(world.patterns()), world.patterns().isEmpty()),
                new JsonFields.Field("onlyShowAdjacentMaps",
                        JsonValue.bool(world.onlyShowAdjacentMaps().orElse(Boolean.FALSE)),
                        world.onlyShowAdjacentMaps().isEmpty()),
                new JsonFields.Field("type", JsonValue.string(world.type().orElse("")), world.type().isEmpty()));
    }

    /**
     * Reads one map of a world.
     *
     * @param value the map's object
     * @param io    the context
     * @return the map
     */
    @NotNull
    private static WorldMap readMap(@NotNull final JsonValue value, @NotNull final Io io) {
        final JsonFields.Reader reader = new JsonFields.Reader(value, "A map of the world");
        final String fileName = reader.string("fileName").orElse("");
        final double x = reader.number("x").orElse(0.0);
        final double y = reader.number("y").orElse(0.0);
        final Optional<Double> width = reader.number("width");
        final Optional<Double> height = reader.number("height");
        final Optional<DocumentRef> map = io.document(fileName);
        final WorldMap plain = new WorldMap(fileName, map, x, y, width, height, reader.unknown(), Optional.empty());
        final Optional<JsonForm> form = reader.form(mapFields(plain, fileName));
        return form.isEmpty() ? plain : new WorldMap(fileName, map, x, y, width, height, plain.unknown(), form);
    }

    /**
     * Writes one map of a world.
     *
     * @param map the map
     * @param io  the context
     * @return the map's object
     */
    @NotNull
    private static JsonValue writeMap(@NotNull final WorldMap map, @NotNull final Io io) {
        return JsonFields.write(mapFields(map, io.documentPath(map.map(), map.fileName())), map.unknown(), map.form());
    }

    /**
     * Lists the members Tiled writes for a map of a world.
     *
     * @param map      the map
     * @param fileName the path to write
     * @return the members
     */
    @NotNull
    private static List<JsonFields.Field> mapFields(@NotNull final WorldMap map, @NotNull final String fileName) {
        return List.of(new JsonFields.Field("fileName", JsonValue.string(fileName), false),
                new JsonFields.Field("x", JsonValue.number(QtJson.number(map.x())), false),
                new JsonFields.Field("y", JsonValue.number(QtJson.number(map.y())), false),
                new JsonFields.Field("width", JsonValue.number(QtJson.number(map.width().orElse(0.0))),
                        map.width().isEmpty()),
                new JsonFields.Field("height", JsonValue.number(QtJson.number(map.height().orElse(0.0))),
                        map.height().isEmpty()));
    }
}
