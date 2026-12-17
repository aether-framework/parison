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

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.payload.PayloadType;
import de.splatgames.parison.module.api.tool.ToolIntent;
import org.jetbrains.annotations.NotNull;

/**
 * An example module of characters that adds an NPC spawn kind to the example map editor when that editor is
 * installed, and works alone when it is not.
 *
 * <p>The module class never refers to the map editor's API: it names the editor by its id text and creates the
 * integration with a lambda, so it loads without the editor. What it keeps on the editor's spawn points is its own
 * payload type {@link #SPOT}, versioned by {@link SpotData}, so it declares the type here, independent of the editor.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NpcModule implements ParisonModule {

    /**
     * The module id.
     */
    public static final ModuleId ID = ModuleId.of("acme.npc");

    /**
     * The characters module's data on a spawn point of a map: a {@link Spot}.
     */
    public static final PayloadType SPOT = PayloadType.of(ID, "spot");

    /**
     * Creates the module; Parison calls it when it loads the module.
     */
    public NpcModule() {
    }

    /**
     * Declares the module with its payload type, its optional dependency on the map editor, the integration with it
     * and its agent tool, which reads the editor's maps.
     *
     * @param module the specification to declare into
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(ID)
                .version("1.0.0")
                .requiresHost("^0.1")
                .displayName("Characters");
        // @start region="declarePayload"
        module.payload(SPOT, SpotData.CURRENT, new SpotData());
        // @end
        // @start region="declareIntegration"
        final ModuleId maps = ModuleId.of("acme.maps");
        module.optionalDependency(maps, "^1.0")
                .integration(maps, () -> new NpcMaps());
        // @end
        module.tool(NpcAgent.SPOTS_READ, call -> NpcSpotsTool.read(call))
                .title("Read NPC spawn points")
                .description("Lists the NPC spawn points of a map of the map editor; it changes nothing.")
                .intent(ToolIntent.READ);
    }
}
