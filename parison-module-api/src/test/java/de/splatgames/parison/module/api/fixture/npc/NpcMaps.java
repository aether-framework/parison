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

package de.splatgames.parison.module.api.fixture.npc;

import de.splatgames.parison.module.api.extension.IntegrationSpec;
import de.splatgames.parison.module.api.extension.ModuleIntegration;
import de.splatgames.parison.module.api.fixture.maps.api.MapsApi;
import de.splatgames.parison.module.api.fixture.maps.api.SpawnKind;
import java.util.concurrent.atomic.AtomicInteger;
import org.jetbrains.annotations.NotNull;

/**
 * The integration of the fixture NPC module with the map editor. It is the spawn kind it contributes as well, so the
 * class implements a type of the map editor's API, which a constructor reference to it loads early.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class NpcMaps implements ModuleIntegration, SpawnKind {

    /**
     * Counts the integrations created, to show when the supplier runs.
     */
    public static final AtomicInteger CREATED = new AtomicInteger();

    /**
     * Creates the integration.
     */
    public NpcMaps() {
        CREATED.incrementAndGet();
    }

    /**
     * Contributes the NPC spawn kind.
     *
     * @param spec the specification
     */
    @Override
    public void define(@NotNull final IntegrationSpec spec) {
        spec.contribute(MapsApi.SPAWN_KINDS, this);
    }

    /**
     * Returns the label of the spawn kind.
     *
     * @return {@code NPC}
     */
    @NotNull
    @Override
    public String label() {
        return "NPC";
    }
}
