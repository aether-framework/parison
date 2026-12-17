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

package de.splatgames.parison.server.workspace.project.permission;

import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Narrows the changes one access way allows in one module to some values of one of the module's scopes.
 *
 * <p>A way may change only what touches the listed values, such as the texts of the language {@code ja}; reads are
 * not narrowed. An empty set allows no change at all in the module. A way has at most one rule per module and scope.
 *
 * @param id        the rule's id
 * @param projectId the project
 * @param way       the way the rule narrows
 * @param moduleId  the module's id
 * @param scopeId   the scope's id, declared by the module
 * @param values    the scope values the way may change
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PermissionRules
 */
public record ScopeRule(@NotNull UUID id,
                        @NotNull UUID projectId,
                        @NotNull AccessWay way,
                        @NotNull String moduleId,
                        @NotNull String scopeId,
                        @NotNull @Unmodifiable Set<String> values) {

    /**
     * Validates the components and copies the values.
     *
     * @throws NullPointerException if a component or a value is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ScopeRule {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(way, "way");
        Objects.requireNonNull(moduleId, "moduleId");
        Objects.requireNonNull(scopeId, "scopeId");
        values = Set.copyOf(values);
    }
}
