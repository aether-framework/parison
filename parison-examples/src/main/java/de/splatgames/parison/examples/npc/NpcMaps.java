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

import de.splatgames.parison.examples.maps.api.MapsApi;
import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import org.jetbrains.annotations.NotNull;

/**
 * The integration of the example characters module with the example map editor: the only class of the module, with
 * {@link NpcSpawnKind}, that refers to the editor's API.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
// @start region="defineIntegration"
final class NpcMaps implements ModuleIntegration {

    /**
     * Creates the integration; the module's supplier calls it once the map editor loaded.
     */
    NpcMaps() {
    }

    /**
     * Contributes the NPC spawn kind.
     *
     * @param spec the specification to contribute into
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        spec.contribute(MapsApi.SPAWN_KINDS, new NpcSpawnKind());
    }
}
// @end
