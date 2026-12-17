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

package de.splatgames.parison.module.api.fixture.maps.api;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.ExtensionPoint;

/**
 * The API of the fixture map editor {@code acme.maps}: its id and its extension points, as a host would publish them
 * in a thin API artifact.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapsApi {

    /**
     * The id of the map editor.
     */
    public static final ModuleId ID = ModuleId.of("acme.maps");

    /**
     * Kinds of spawn points other modules add, major 1.
     */
    public static final ExtensionPoint<SpawnKind> SPAWN_KINDS = ExtensionPoint.of(ID, "spawn-kinds", 1,
            SpawnKind.class);

    /**
     * Kinds of spawn points, major 2, which a newer map editor offers instead of major 1.
     */
    public static final ExtensionPoint<SpawnKind> SPAWN_KINDS_2 = ExtensionPoint.of(ID, "spawn-kinds", 2,
            SpawnKind.class);

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private MapsApi() {
    }
}
