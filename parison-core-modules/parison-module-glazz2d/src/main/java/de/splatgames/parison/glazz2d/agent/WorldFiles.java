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

import de.splatgames.parison.glazz2d.world.WorldExport;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.resource.ResourceCall;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Lists and reads the Glazz2D world of maps as resources: {@link Glazz2dAgent#WORLD_FILES} lists the files of a map's
 * world, {@link Glazz2dAgent#WORLD_FILE} reads one of them.
 *
 * <p>Both write the world as an export of the project writes it, from the maps the caller may read; a map the caller
 * may not read answers exactly like one that does not exist. Only maps the format writes are listed: a map the engine
 * cannot read, and a map too large to read whole, are left out, since reading their world would fail.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WorldFiles {

    /**
     * Writes the list of a world's files.
     */
    @NotNull
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * Media types by file extension.
     */
    @NotNull
    private static final Map<String, String> TYPES = Map.of("world", "application/json", "tmx", "application/xml",
            "png", "image/png");

    /**
     * Prevents instantiation; the class is a function.
     */
    private WorldFiles() {
    }

    /**
     * Lists the world of every map the caller may read whole and the format writes.
     *
     * @param call the call
     * @return one entry per map
     */
    @NotNull
    @Unmodifiable
    static List<ResourceEntry> list(@NotNull final ResourceCall call) {
        final List<ResourceEntry> entries = new ArrayList<>();
        for (final ProjectDocument<TileMap> map : MapSource.of(call).readable()) {
            if (WorldExport.refusalOf(map.content().head()).isEmpty()) {
                entries.add(new ResourceEntry(Glazz2dAgent.WORLD_FILES.uri(call.project(), Map.of("map", map.id())),
                        map.name() + " (Glazz2D world)", "The files of the map's Glazz2D world",
                        Glazz2dAgent.WORLD_FILES.mimeType()));
            }
        }
        return List.copyOf(entries);
    }

    /**
     * Reads the list of the files of a map's world, each with its size, media type and address.
     *
     * @param call      the call
     * @param variables the map's id
     * @return the list, as JSON
     * @throws ToolFailure if the caller may read no such map, the format refuses it, or it cannot be written
     */
    @NotNull
    static ResourceContent files(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
            throws ToolFailure {
        final String id = Objects.requireNonNull(variables.get("map"), "map");
        final FileSet files = written(call, id);
        final ObjectNode root = JsonNodeFactory.instance.objectNode();
        root.put("map", id);
        final ArrayNode list = root.putArray("files");
        for (final String path : files.paths()) {
            list.addObject()
                    .put("path", path)
                    .put("bytes", files.bytes(path).length)
                    .put("mimeType", mimeType(path))
                    .put("uri", Glazz2dAgent.WORLD_FILE.uri(call.project(), Map.of("map", id, "file", path))
                            .value());
        }
        return ResourceContent.text(JSON.writeValueAsString(root), Glazz2dAgent.WORLD_FILES.mimeType());
    }

    /**
     * Reads one file of a map's world.
     *
     * @param call      the call
     * @param variables the map's id and the file's path
     * @return the file: text for the world file and the chunks, bytes for the bitfields
     * @throws ToolFailure if the caller may read no such map, the format refuses it, it cannot be written, or its
     *                     world has no such file
     */
    @NotNull
    static ResourceContent file(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
            throws ToolFailure {
        final String id = Objects.requireNonNull(variables.get("map"), "map");
        final String path = Objects.requireNonNull(variables.get("file"), "file");
        final FileSet files = written(call, id);
        if (!files.contains(path)) {
            throw new ToolFailure("The Glazz2D world of the map " + id + " has no file " + path + "; its list of "
                    + "files names them all");
        }
        final String type = mimeType(path);
        return type.equals("image/png") ? ResourceContent.bytes(files.bytes(path), type)
                : ResourceContent.text(files.text(path), type);
    }

    /**
     * Writes a map's world for a resource.
     *
     * @param call the call
     * @param id   the map's id
     * @return the files
     * @throws ToolFailure if the caller may read no such map, the format refuses it, or it cannot be written
     */
    @NotNull
    private static FileSet written(@NotNull final ResourceCall call, @NotNull final String id) throws ToolFailure {
        final WorldRun.Written written = WorldRun.write(MapSource.of(call), call.services(), id);
        final FormatRefusal refusal = written.refusal();
        if (refusal != null) {
            throw new ToolFailure(refusal.reason().text());
        }
        return Objects.requireNonNull(written.files());
    }

    /**
     * Returns the media type of a file of the world by its extension.
     *
     * @param path the file's path
     * @return the media type
     */
    @NotNull
    private static String mimeType(@NotNull final String path) {
        return TYPES.getOrDefault(path.substring(path.lastIndexOf('.') + 1), "application/octet-stream");
    }
}
