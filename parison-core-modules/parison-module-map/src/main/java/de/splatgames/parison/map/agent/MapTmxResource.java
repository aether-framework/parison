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

package de.splatgames.parison.map.agent;

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.agent.MapAgent;
import de.splatgames.parison.map.api.tilemap.TileMap;
import de.splatgames.parison.map.tiled.Target;
import de.splatgames.parison.map.tiled.TmxFormat;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.resource.ResourceCall;
import de.splatgames.parison.module.api.resource.ResourceContent;
import de.splatgames.parison.module.api.resource.ResourceEntry;
import de.splatgames.parison.module.api.resource.ResourceProvider;
import de.splatgames.parison.module.api.tool.ToolFailure;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The resource {@link MapAgent#MAP_TMX}: a whole map as the TMX file Tiled opens, written as the editor's export
 * writes it for the current Tiled.
 *
 * <p>Every map the caller may read is listed, a large one too, since listing reads no content. Reading one needs the
 * whole map; a map too large to read whole is answered as missing, with a hint to read it by region with the tools.
 *
 * <p>Instances are stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapTmxResource implements ResourceProvider {

    /**
     * Creates the resource.
     */
    public MapTmxResource() {
        // Stateless.
    }

    /**
     * Lists the TMX file of every map the caller may read.
     *
     * @param call the call
     * @return one entry per map, by the map's name
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ResourceEntry> list(@NotNull final ResourceCall call) {
        final List<ResourceEntry> entries = new ArrayList<>();
        for (final ListedDocument map : call.listed(MapApi.MAP)) {
            entries.add(new ResourceEntry(MapAgent.MAP_TMX.uri(call.project(), Map.of("map", map.id())),
                    map.name() + ".tmx", "The map " + map.name() + " as a Tiled TMX file",
                    MapAgent.MAP_TMX.mimeType()));
        }
        return List.copyOf(entries);
    }

    /**
     * Writes one map as a TMX file.
     *
     * @param call      the call
     * @param variables the template's variables: {@code map}, the map's id
     * @return the file as text
     * @throws ToolFailure if the caller has no such map to read, or it is too large to read whole
     */
    @NotNull
    @Override
    public ResourceContent read(@NotNull final ResourceCall call, @NotNull final Map<String, String> variables)
            throws ToolFailure {
        final String id = variables.getOrDefault("map", "");
        for (final ProjectDocument<TileMap> map : call.documents().documents(MapApi.MAP)) {
            if (map.id().equals(id)) {
                final byte[] file = new TmxFormat(Target.CURRENT).write(map.content()).bytes(TmxFormat.FILE);
                return ResourceContent.text(new String(file, StandardCharsets.UTF_8), MapAgent.MAP_TMX.mimeType());
            }
        }
        throw new ToolFailure("There is no map " + id + " you may read, or it is too large to send whole; read "
                + "it by region with map__cells_read and map__objects_read");
    }
}
