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
package de.splatgames.parison.examples.npc;

import de.splatgames.parison.examples.maps.MapsModule;
import de.splatgames.parison.examples.maps.SpawnMap;
import de.splatgames.parison.examples.maps.api.Spawn;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.ToolCall;
import de.splatgames.parison.module.api.tool.ToolFailure;
import de.splatgames.parison.module.api.tool.ToolResult;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * The code of {@link NpcAgent#SPOTS_READ}: it reads a map of the example map editor through the call, which holds the
 * documents of the modules the characters module depends on, and returns no edits.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class NpcSpotsTool {

    /**
     * Prevents instantiation; the tool is a function.
     */
    private NpcSpotsTool() {
    }

    /**
     * Lists the NPC spawn points of a map.
     *
     * @param call the call
     * @return the spawn points
     * @throws ToolFailure if the caller may read no map of the id
     */
    @NotNull
    static ToolResult<NpcAgent.NpcSpots> read(@NotNull final ToolCall<NpcAgent.ReadSpots> call) throws ToolFailure {
        final ProjectDocument<SpawnMap> map = call.find(MapsModule.MAP, DocumentRef.of(call.input().map()))
                .orElseThrow(() -> new ToolFailure("There is no map " + call.input().map() + " you may read"));
        final List<String> spots = map.content().spawns().stream()
                .filter(spawn -> spawn.kind().equals("NPC"))
                .map(Spawn::id)
                .toList();
        return ToolResult.of(new NpcAgent.NpcSpots(map.id(), spots));
    }
}
