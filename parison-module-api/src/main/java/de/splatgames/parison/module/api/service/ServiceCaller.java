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

import de.splatgames.parison.module.api.ModuleId;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Who calls a service: the person on whose behalf Parison runs the calling code, and the module whose code calls.
 *
 * <p>A host reads it from {@link ServiceCall#caller()}. What the person may see is already applied to
 * {@link ServiceCall#documents()}, so a host does not decide visibility from the person itself; it uses the module to
 * hand each module only what belongs to it, such as the data a module contributed to the host's documents. The
 * caller is set by Parison for the code it runs; it keeps well-behaved modules apart and is no security boundary
 * between modules, which share the server's process.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param person the id of the person, stable for as long as the account exists
 * @param module the module whose code calls the service: the module of the format or contribution that runs
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ServiceCall
 */
public record ServiceCaller(@NotNull String person, @NotNull ModuleId module) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ServiceCaller {
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(module, "module");
    }
}
