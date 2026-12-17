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

package de.splatgames.parison.module.api.extension;

import de.splatgames.parison.module.api.ModuleSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * The part of a module that talks to another module: it contributes to that module's extension points, and it is
 * created only when that module is loaded.
 *
 * <p>A module declares an integration with
 * {@link ModuleSpec#integration(de.splatgames.parison.module.api.ModuleId, java.util.function.Supplier)
 * ModuleSpec.integration}, naming the target module and a supplier that creates the integration. The integration class
 * is the only class of the module that may refer to the target's API types:
 * {@snippet lang=java id=defineIntegration :
 * final class NpcMaps implements ModuleIntegration {
 *
 *     NpcMaps() {
 *     }
 *
 *     @Override
 *     public void define(@NotNull final IntegrationSpec spec) {
 *         spec.contribute(MapsApi.SPAWN_KINDS, new NpcSpawnKind());
 *     }
 * }
 * }
 *
 * <h2>Lifecycle</h2>
 * <ol>
 *   <li>The server loads every module and runs its {@code define}; that is the first phase, and it never creates an
 *       integration.</li>
 *   <li>In the second phase, for every integration whose target module loaded, it calls the supplier once and then
 *       {@link #define(IntegrationSpec)} once. An integration whose target is not installed, failed, or is installed in
 *       a version outside the declared range is never created.</li>
 *   <li>The contributions are checked against the extension points the target declares; a contribution that does not
 *       fit is refused with a reason, the others are kept.</li>
 *   <li>If the supplier or {@code define} throws, the integration is refused as a whole: none of its contributions are
 *       kept, and the module itself stays loaded. The module list shows the reason.</li>
 * </ol>
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>{@code define} only contributes: it must not start threads, open files or connections, or keep the
 *       specification.</li>
 *   <li>A contribution is used by the target for as long as the server runs, from any thread; it must be thread-safe
 *       and should be stateless.</li>
 * </ul>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see IntegrationSpec
 * @see ExtensionPoint
 */
@ApiStatus.OverrideOnly
public interface ModuleIntegration {

    /**
     * Contributes to the target module's extension points.
     *
     * @param spec the specification to contribute into, valid only during this call
     */
    void define(@NotNull final IntegrationSpec spec);
}
