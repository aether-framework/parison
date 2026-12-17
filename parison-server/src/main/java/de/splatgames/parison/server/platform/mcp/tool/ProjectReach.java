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

package de.splatgames.parison.server.platform.mcp.tool;

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One project an agent connection reaches at this moment, with what it may do there.
 *
 * <p>A connection reaches a project when its grant names the project and the person may still work in it; the
 * access is computed for this request and never kept.
 *
 * @param projectId the project
 * @param name      the project's name, for the agent
 * @param access    the agent's access, computed for this request
 * @param modules   the modules turned on in the project that the agent may see, by id
 * @param grant     what the connection's grant allows in the project
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HostToolRegistry
 */
public record ProjectReach(@NotNull UUID projectId,
                           @NotNull String name,
                           @NotNull EffectiveAccess access,
                           @NotNull @Unmodifiable Set<String> modules,
                           @NotNull ProjectGrant grant) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProjectReach {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(access, "access");
        modules = Set.copyOf(modules);
        Objects.requireNonNull(grant, "grant");
    }

    /**
     * Tells whether a module's tool of an intent may run here.
     *
     * <p>The module must be turned on and visible, granted to the connection, and the grant must allow an action
     * the intent covers: reading for a reading tool, adding for an adding tool, adding or changing for a changing
     * tool, and any of the three for a deleting tool. A writing tool also needs the right to change the module. Every
     * single edit is checked again when the tool returns it.
     *
     * @param moduleId the module
     * @param intent   the tool's intent
     * @return {@code true} if the tool may run here
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean allows(@NotNull final String moduleId, @NotNull final ToolIntent intent) {
        Objects.requireNonNull(moduleId, "moduleId");
        Objects.requireNonNull(intent, "intent");
        final ModuleGrant module = this.grant.modules().get(moduleId);
        if (module == null || !this.modules.contains(moduleId)) {
            return false;
        }
        final ModuleAccess access = this.access.module(moduleId);
        return switch (intent) {
            case READ -> access != ModuleAccess.NONE && module.allows(Action.READ);
            case ADD -> access == ModuleAccess.CHANGE && module.allows(Action.ADD);
            case CHANGE -> access == ModuleAccess.CHANGE && (module.allows(Action.ADD) || module.allows(Action.CHANGE));
            case DELETE -> access == ModuleAccess.CHANGE && (module.allows(Action.ADD) || module.allows(Action.CHANGE)
                    || module.allows(Action.DELETE));
        };
    }
}
