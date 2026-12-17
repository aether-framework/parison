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

package de.splatgames.parison.server.workspace.project.permission.model;

import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.workspace.project.permission.ModuleRule;
import de.splatgames.parison.server.workspace.project.permission.ScopeRule;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Everything the permission model needs to know about one actor in one project.
 *
 * @param projectId      the project
 * @param administrator  whether the person is a server administrator
 * @param ways           the person's ways into the project; empty if they do not reach it
 * @param moduleRules    the module rules of the project; rules of other ways are ignored
 * @param scopeRules     the scope rules of the project; rules of other ways are ignored
 * @param enabledModules the ids of the modules the project has turned on
 * @param lens           the person's own folder lens, computed with their role and folder rules
 * @param agent          the agent's facts, or {@code null} for a person acting themselves
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record AccessFacts(@NotNull UUID projectId,
                          boolean administrator,
                          @NotNull @Unmodifiable List<PersonWay> ways,
                          @NotNull @Unmodifiable List<ModuleRule> moduleRules,
                          @NotNull @Unmodifiable List<ScopeRule> scopeRules,
                          @NotNull @Unmodifiable Set<String> enabledModules,
                          @NotNull FolderLens lens,
                          @Nullable AgentFacts agent) {

    /**
     * Validates the components and copies the collections.
     *
     * @throws NullPointerException     if a component other than {@code agent}, or an element, is {@code null}
     * @throws IllegalArgumentException if the lens is of another project
     */
    @SuppressWarnings("RequireJavadocComplete")
    public AccessFacts {
        Objects.requireNonNull(projectId, "projectId");
        ways = List.copyOf(ways);
        moduleRules = List.copyOf(moduleRules);
        scopeRules = List.copyOf(scopeRules);
        enabledModules = Set.copyOf(enabledModules);
        Objects.requireNonNull(lens, "lens");
        if (!lens.projectId().equals(projectId)) {
            throw new IllegalArgumentException("The lens is of the project " + lens.projectId() + ", not "
                    + projectId);
        }
    }
}
