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
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;

/**
 * The definitions of the active modules, read from the server's module registry.
 *
 * <p>The registry never changes while the server runs, so the list is read once.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class RegistryDefinitions implements ActiveDefinitions {

    /**
     * The definitions of the active modules.
     */
    @NotNull
    @Unmodifiable
    private final List<ModuleDefinition> definitions;

    /**
     * Reads the definitions of the active modules.
     *
     * @param registry the server's modules
     * @throws NullPointerException if {@code registry} is {@code null}
     */
    public RegistryDefinitions(@NotNull final ModuleRegistry registry) {
        this.definitions = Objects.requireNonNull(registry, "registry").active().stream()
                .map(InstalledModule::definition).filter(Objects::nonNull).toList();
    }

    /**
     * Returns the definitions of the active modules.
     *
     * @return the definitions, in the registry's order
     */
    @NotNull
    @Unmodifiable
    @Override
    public List<ModuleDefinition> active() {
        return this.definitions;
    }
}
