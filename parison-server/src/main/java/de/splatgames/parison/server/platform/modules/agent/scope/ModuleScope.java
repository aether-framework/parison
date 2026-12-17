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
package de.splatgames.parison.server.platform.modules.agent.scope;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A scope a module declares, as the rule pickers list it.
 *
 * @param moduleId the module that declares it
 * @param scopeId  the scope's id within the module, as rules store it
 * @param title    the name people see, such as {@code Language}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleScopes
 */
public record ModuleScope(@NotNull String moduleId, @NotNull String scopeId, @NotNull String title) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleScope {
        Objects.requireNonNull(moduleId, "moduleId");
        Objects.requireNonNull(scopeId, "scopeId");
        Objects.requireNonNull(title, "title");
    }
}
