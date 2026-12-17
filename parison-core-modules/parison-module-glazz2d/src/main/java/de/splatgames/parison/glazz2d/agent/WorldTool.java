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

import de.splatgames.parison.glazz2d.Glazz2dRoles;
import de.splatgames.parison.glazz2d.world.WorldExport;
import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.tilemap.MapHead;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatRefusal;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The tool {@link Glazz2dAgent#WORLD_EXPORT_READ}: what the format "Glazz2D world" writes for a map, or why it refuses
 * the map. It changes nothing; the files themselves are read through {@link Glazz2dAgent#WORLD_FILES}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class WorldTool {

    /**
     * The prefix of every bitfield's path.
     */
    @NotNull
    private static final String BITFIELDS = WorldExport.BITFIELDS + "/";

    /**
     * Prevents instantiation; the tool is a function.
     */
    private WorldTool() {
    }

    /**
     * Reads what the export of a map writes.
     *
     * @param call the call
     * @return the files and what they hold, or the refusal
     * @throws ToolFailure if the caller may read no map of the id, the map is too large to read whole, or the world
     *                     cannot be written
     */
    @NotNull
    static ToolResult<WorldReading.WorldRead> read(@NotNull final ToolCall<WorldReading.ReadWorld> call)
            throws ToolFailure {
        final WorldRun.Written written = WorldRun.write(MapSource.of(call), call.services(),
                call.input().map());
        final MapSource.OpenMap map = written.map();
        final FormatRefusal refusal = written.refusal();
        if (refusal != null) {
            return ToolResult.of(new WorldReading.WorldRead(map.id(), map.name(), Optional.of(refusal.reason().text()),
                    refusal.instead(), 0, List.of(), List.of(), List.of(), false, Optional.empty()));
        }
        final FileSet files = Objects.requireNonNull(written.files());
        final List<WorldReading.WorldFile> listed = new ArrayList<>();
        final Set<String> seasons = new TreeSet<>();
        int chunks = 0;
        for (final String path : files.paths()) {
            final WorldReading.WorldFile file = describe(path, files.bytes(path).length);
            if (file.kind().equals("chunk")) {
                chunks++;
            }
            file.season().ifPresent(seasons::add);
            if (listed.size() < WorldReading.MAX_FILES) {
                listed.add(file);
            }
        }
        return ToolResult.of(new WorldReading.WorldRead(map.id(), map.name(), Optional.empty(), Optional.empty(),
                chunks, List.copyOf(seasons), collisionLayers(map.head()), List.copyOf(listed),
                files.size() > listed.size(), Optional.of(Glazz2dAgent.WORLD_FILES.uri(call.project(),
                        Map.of("map", map.id())).value())));
    }

    /**
     * Describes one file of the export by its path.
     *
     * @param path  the file's path
     * @param bytes the file's size
     * @return the description
     */
    @NotNull
    static WorldReading.WorldFile describe(@NotNull final String path, final long bytes) {
        if (path.startsWith(BITFIELDS)) {
            final String rest = path.substring(BITFIELDS.length());
            final int slash = rest.indexOf('/');
            return new WorldReading.WorldFile(path, "bitfield",
                    slash < 0 ? Optional.empty() : Optional.of(rest.substring(0, slash)), bytes);
        }
        return new WorldReading.WorldFile(path, path.endsWith(".world") ? "world" : "chunk", Optional.empty(),
                bytes);
    }

    /**
     * Returns the layers the export makes the collision bitfields from: those it gives the collision roles, by class
     * or by name on any map.
     *
     * @param head the map's head
     * @return the layers' ids, in the map's order
     */
    @NotNull
    @Unmodifiable
    private static List<String> collisionLayers(@NotNull final MapHead head) {
        final List<String> ids = new ArrayList<>();
        for (final Layer layer : head.allLayers()) {
            final String role = Glazz2dRoles.roleOf(head, layer, true).orElse("");
            if (role.equals(Glazz2dRoles.COLLISION) || role.equals(Glazz2dRoles.SEASON_COLLISION)) {
                ids.add(layer.id());
            }
        }
        return List.copyOf(ids);
    }
}
