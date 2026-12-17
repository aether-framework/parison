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

package de.splatgames.parison.module.api.service;

import de.splatgames.parison.module.api.ModuleSpec;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Creates a host's service for one call: the host's side of a service, which binds the service to the project, the
 * caller and the documents the caller's person may see.
 *
 * <p>A host publishes its provider with
 * {@link ModuleSpec#service(ServiceRef, String, ServiceProvider)}, usually as the constructor of the implementation:
 * {@snippet lang=java id=publishService :
 * module.service(MapsApi.SPAWNS, "1.0", MapSpawns::new);
 * }
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Parison calls {@link #open(ServiceCall)} each time a module asks for the service in a context, and hands the
 *       caller a guard around the result, never the result itself.</li>
 *   <li>The service reads the host's documents only through {@link ServiceCall#documents()}, so a document the
 *       caller's person may not see behaves as missing.</li>
 *   <li>A provider that throws a {@link RuntimeException} or a {@link LinkageError}, or returns {@code null}, gives
 *       the caller no service, and the failure is reported against the host.</li>
 * </ul>
 *
 * <h2>Thread safety</h2>
 * The provider is called from any thread and must be thread-safe; a constructor reference is. The service it returns
 * is used by one caller on one thread.
 *
 * @param <S> the interface of the service
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServiceRef
 * @see ServiceCall
 */
@ApiStatus.OverrideOnly
@FunctionalInterface
public interface ServiceProvider<S> {

    /**
     * Returns the service bound to one call.
     *
     * @param call the project, the caller and the host's documents the caller's person may see
     * @return the service
     */
    @NotNull
    S open(@NotNull final ServiceCall call);
}
