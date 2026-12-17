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
package de.splatgames.parison.glazz2d.agent;

import de.splatgames.parison.module.api.tool.ToolField;
import java.util.List;
import java.util.Optional;

/**
 * The input and output of {@link Glazz2dAgent#WORLD_EXPORT_READ}: what the format "Glazz2D world" writes for a map,
 * or why it refuses the map.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class WorldReading {

    /**
     * The most files one answer lists.
     */
    public static final int MAX_FILES = 2000;

    /**
     * Prevents instantiation; the class only holds records.
     */
    private WorldReading() {
    }

    /**
     * The input of {@link Glazz2dAgent#WORLD_EXPORT_READ}.
     *
     * @param map the map's id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ReadWorld(@ToolField(value = "Id of the map", maxLength = 200) String map) {
    }

    /**
     * The output of {@link Glazz2dAgent#WORLD_EXPORT_READ}.
     *
     * @param map             the map's id
     * @param name            the map's name
     * @param refused         why the export refuses the map, in English; empty when it writes the map
     * @param instead         the format to use instead of a refused export, such as {@code tmx}; empty for none
     * @param chunks          how many chunk files the export writes
     * @param seasons         the seasons that get collision bitfields of their own, sorted
     * @param collisionLayers the ids of the layers the collision bitfields are made from, in the map's order
     * @param files           the files the export writes, in its order, at most {@value #MAX_FILES}
     * @param more            whether the export writes more files than the answer lists
     * @param address         the resource address that lists the files to read, empty for a refused export
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record WorldRead(@ToolField("Id of the map") String map,
                            @ToolField("Name of the map") String name,
                            @ToolField("Why the export refuses the map; absent when it writes it")
                            Optional<String> refused,
                            @ToolField("The format to use instead of a refused export; absent for none")
                            Optional<String> instead,
                            @ToolField("How many chunk files the export writes") int chunks,
                            @ToolField("Seasons with collision bitfields of their own") List<String> seasons,
                            @ToolField("Ids of the layers the collision bitfields are made from")
                            List<String> collisionLayers,
                            @ToolField("The files the export writes, in its order") List<WorldFile> files,
                            @ToolField("Whether the export writes more files than listed") boolean more,
                            @ToolField("Resource address listing the files to read; absent for a refused export")
                            Optional<String> address) {
    }

    /**
     * One file of the export.
     *
     * @param path   the file's path in the export, such as {@code world/sonnenbach_0_0.tmx}
     * @param kind   {@code world} for the world file, {@code chunk} for a chunk of the map, {@code bitfield} for a
     *               collision bitfield
     * @param season the season of a bitfield of one season; empty for every other file
     * @param bytes  the file's size in bytes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record WorldFile(@ToolField("Path of the file in the export") String path,
                            @ToolField("world, chunk or bitfield") String kind,
                            @ToolField("Season of a bitfield of one season; absent otherwise") Optional<String> season,
                            @ToolField("Size of the file in bytes") long bytes) {
    }
}
