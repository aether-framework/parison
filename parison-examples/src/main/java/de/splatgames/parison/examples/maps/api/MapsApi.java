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

package de.splatgames.parison.examples.maps.api;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import de.splatgames.parison.module.api.service.ServiceRef;

/**
 * The API of the example map editor: its id, its extension point and its service, which other modules compile
 * against.
 *
 * <p>A host publishes this package as a thin artifact of interfaces and records, packs it into its own jar, and
 * contributors depend on it with {@code provided} scope.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapsApi {

    // @start region="declareExtensionPoint"
    /**
     * The id of the map editor.
     */
    public static final ModuleId ID = ModuleId.of("acme.maps");

    /**
     * Kinds of spawn points other modules add to maps.
     */
    public static final ExtensionPoint<SpawnKind> SPAWN_KINDS =
            ExtensionPoint.of(ID, "spawn-kinds", 1, SpawnKind.class);
    // @end

    // @start region="declareServiceRef"
    /**
     * The spawn points of the maps the caller's person may see, for other modules.
     */
    public static final ServiceRef<Spawns> SPAWNS = ServiceRef.of(ID, "spawns", 1, Spawns.class);
    // @end

    /**
     * Prevents instantiation; the class only holds constants.
     */
    private MapsApi() {
    }
}
