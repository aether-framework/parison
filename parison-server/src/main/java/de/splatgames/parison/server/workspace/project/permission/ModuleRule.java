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
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Narrows what one access way allows in one module of a project.
 *
 * <p>A way has at most one rule per module. The rule only narrows: a rule of {@link ModuleAccess#CHANGE} on a way whose
 * role only reads still only reads.
 *
 * @param id        the rule's id
 * @param projectId the project
 * @param way       the way the rule narrows
 * @param moduleId  the module's id
 * @param access    the most the way allows in the module
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PermissionRules
 */
public record ModuleRule(@NotNull UUID id,
                         @NotNull UUID projectId,
                         @NotNull AccessWay way,
                         @NotNull String moduleId,
                         @NotNull ModuleAccess access) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModuleRule {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(way, "way");
        Objects.requireNonNull(moduleId, "moduleId");
        Objects.requireNonNull(access, "access");
    }
}
