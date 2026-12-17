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

package de.splatgames.parison.module.api.fixture.maps;

import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.ParisonModule;
import de.splatgames.parison.module.api.fixture.maps.api.MapsApi;
import org.jetbrains.annotations.NotNull;

/**
 * The fixture map editor {@code acme.maps}, a host that opens one extension point in two majors.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class MapsModule implements ParisonModule {

    /**
     * Creates the module.
     */
    public MapsModule() {
    }

    /**
     * Declares the module with its extension points.
     *
     * @param module the specification
     */
    @Override
    public void define(@NotNull final ModuleSpec module) {
        module.id(MapsApi.ID).version("1.2.0").requiresHost("^0.1").displayName("Maps")
                .extensionPoint(MapsApi.SPAWN_KINDS)
                .extensionPoint(MapsApi.SPAWN_KINDS_2);
    }
}
