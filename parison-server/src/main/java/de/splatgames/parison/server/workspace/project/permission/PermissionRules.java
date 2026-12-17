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

import de.splatgames.parison.server.common.actor.Actor;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Reads and changes a project's module and scope rules, for the people screens of a project.
 *
 * <p>Only the project's owners and administrators change rules; every change goes to the security log. A rule is
 * deleted together with the way it narrows.
 *
 * <p>Implementations are thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleRule
 * @see ScopeRule
 */
public interface PermissionRules {

    /**
     * Returns a project's module rules.
     *
     * @param projectId the project
     * @return the rules, by way and module
     */
    @NotNull
    @Unmodifiable
    List<ModuleRule> moduleRules(@NotNull final UUID projectId);

    /**
     * Returns a project's scope rules.
     *
     * @param projectId the project
     * @return the rules, by way, module and scope
     */
    @NotNull
    @Unmodifiable
    List<ScopeRule> scopeRules(@NotNull final UUID projectId);

    /**
     * Sets how far a way may go in a module; {@link ModuleAccess#CHANGE} on a way removes its rule, since the role
     * then decides alone.
     *
     * @param by       who changes the rule
     * @param way      the way
     * @param moduleId the module
     * @param access   the most the way allows in the module
     */
    void setModuleAccess(@NotNull final Actor by,
                         @NotNull final AccessWay way,
                         @NotNull final String moduleId,
                         @NotNull final ModuleAccess access);

    /**
     * Sets or removes the values of a module scope a way may change.
     *
     * @param by       who changes the rule
     * @param way      the way
     * @param moduleId the module
     * @param scopeId  the scope, declared by the module
     * @param values   the values the way may change, or {@code null} to remove the rule
     */
    void setScope(@NotNull final Actor by,
                  @NotNull final AccessWay way,
                  @NotNull final String moduleId,
                  @NotNull final String scopeId,
                  @Nullable final Set<String> values);
}
