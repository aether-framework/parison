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
package de.splatgames.parison.server.platform.modules.agent;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The checked definitions of the modules that run on this server.
 *
 * <p>The server's bean reads them from the module registry; tests pass definitions of their own.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@FunctionalInterface
public interface ActiveDefinitions {

    /**
     * Returns the definitions of the active modules.
     *
     * @return the definitions, in the registry's order
     */
    @NotNull
    @Unmodifiable
    List<ModuleDefinition> active();

    /**
     * Returns the definition of one active module.
     *
     * @param moduleId the module's id text
     * @return the definition, or empty if no active module has that id
     * @throws NullPointerException if {@code moduleId} is {@code null}
     */
    @NotNull
    default Optional<ModuleDefinition> find(@NotNull final String moduleId) {
        Objects.requireNonNull(moduleId, "moduleId");
        return this.active().stream().filter(definition -> definition.id().value().equals(moduleId)).findFirst();
    }

    /**
     * Returns the definition of one active module.
     *
     * @param moduleId the module's id
     * @return the definition, or empty if no active module has that id
     * @throws NullPointerException if {@code moduleId} is {@code null}
     */
    @NotNull
    default Optional<ModuleDefinition> find(@NotNull final ModuleId moduleId) {
        return this.find(Objects.requireNonNull(moduleId, "moduleId").value());
    }
}
