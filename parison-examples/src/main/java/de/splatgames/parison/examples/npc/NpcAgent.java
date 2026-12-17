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

import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolRef;
import java.util.List;
import org.jetbrains.annotations.NotNull;

/**
 * The agent tool of the example characters module: it reads the maps of the example map editor, a module it depends
 * on, and never changes them.
 *
 * <p>The records name nothing of the map editor's API, so declaring the tool loads none of it while the editor is
 * missing.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NpcAgent {

    /**
     * The tool that lists the NPC spawn points of a map.
     */
    @NotNull
    public static final ToolRef<ReadSpots, NpcSpots> SPOTS_READ =
            ToolRef.of(NpcModule.ID, "spots_read", 1, ReadSpots.class, NpcSpots.class);

    /**
     * Prevents instantiation; the class only holds the tool's reference and records.
     */
    private NpcAgent() {
    }

    /**
     * The input of {@link #SPOTS_READ}.
     *
     * @param map the map's id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ReadSpots(@ToolField(value = "Id of the map", maxLength = 200) String map) {
    }

    /**
     * The output of {@link #SPOTS_READ}.
     *
     * @param map   the map's id
     * @param spots the ids of the map's NPC spawn points, in the map's order
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record NpcSpots(@ToolField("Id of the map") String map,
                           @ToolField("Ids of the map's NPC spawn points") List<String> spots) {
    }
}
