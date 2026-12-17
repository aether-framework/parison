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

package de.splatgames.parison.server.platform.mcp.core.project;

import de.splatgames.parison.module.api.tool.ToolIntent;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.platform.mcp.core.CoreContext;
import de.splatgames.parison.server.platform.mcp.core.Schemas;
import de.splatgames.parison.server.platform.mcp.tool.ProjectReach;
import de.splatgames.parison.server.platform.mcp.tool.RegisteredTool;
import de.splatgames.parison.server.platform.mcp.tool.ToolOutcome;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreToolCall;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Component;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The core tool {@code projects_read}: the projects the agent may work in, and in each the modules it may use with
 * what it may do there.
 *
 * <p>The answer is what the connection may do now: its grant narrowed by the person's rights, the project's agent
 * policy and the modules the project uses. A module the agent may only read says so; the actions name what the agent
 * may do in principle, while each change is still routed by the connection's mode and may wait as a suggestion.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ProjectsReadTool implements CoreTool {

    /**
     * The tool's name.
     */
    @NotNull
    public static final String NAME = "projects_read";

    /**
     * The tool as agents see it.
     */
    @NotNull
    private final RegisteredTool tool = new RegisteredTool(NAME, "List projects",
            "Lists the projects this agent may work in, with the modules it may use in each, what it may do there "
                    + "(read, add, change, delete), and the folders or documents its access is limited to.",
            Schemas.object().build(), null, ToolIntent.READ, true, null);

    /**
     * What every core tool needs.
     */
    @NotNull
    private final CoreContext context;

    /**
     * Creates the tool.
     *
     * @param context what every core tool needs
     * @throws NullPointerException if {@code context} is {@code null}
     */
    public ProjectsReadTool(@NotNull final CoreContext context) {
        this.context = Objects.requireNonNull(context, "context");
    }

    /**
     * Returns the tool as agents see it.
     *
     * @return the tool
     */
    @NotNull
    @Override
    public RegisteredTool registered() {
        return this.tool;
    }

    /**
     * Lists the projects.
     *
     * @param call the call
     * @return the projects
     */
    @NotNull
    @Override
    public ToolOutcome call(@NotNull final CoreToolCall call) {
        final ObjectNode result = JsonNodeFactory.instance.objectNode();
        final ArrayNode projects = result.putArray("projects");
        for (final ProjectReach project : this.context.reach(call.actor())) {
            if (!call.projects().contains(project.projectId())) {
                continue;
            }
            final ObjectNode entry = projects.addObject();
            entry.put("id", project.projectId().toString());
            entry.put("name", project.name());
            final ArrayNode modules = entry.putArray("modules");
            for (final Map.Entry<String, ModuleGrant> granted : project.grant().modules().entrySet()) {
                final ModuleAccess access = project.access().module(granted.getKey());
                if (!project.modules().contains(granted.getKey()) || access == ModuleAccess.NONE) {
                    continue;
                }
                final ObjectNode module = modules.addObject();
                module.put("id", granted.getKey());
                module.put("access", access.name());
                final ArrayNode actions = module.putArray("actions");
                for (final Action action : granted.getValue().actions()) {
                    if (action == Action.READ || access == ModuleAccess.CHANGE) {
                        actions.add(action.name());
                    }
                }
                if (!granted.getValue().types().isEmpty()) {
                    final ArrayNode types = module.putArray("types");
                    granted.getValue().types().forEach(types::add);
                }
                if (granted.getValue().suggest()) {
                    module.put("changesWaitForReview", true);
                }
            }
            project.grant().folderIds().ifPresent(folders -> ids(entry.putArray("onlyFolders"), folders));
            project.grant().documentIds().ifPresent(documents -> ids(entry.putArray("onlyDocuments"), documents));
        }
        return this.context.answer(result);
    }

    /**
     * Writes ids into an array, sorted.
     *
     * @param array the array
     * @param ids   the ids
     */
    private static void ids(@NotNull final ArrayNode array, @NotNull final Set<UUID> ids) {
        ids.stream().map(UUID::toString).sorted().forEach(array::add);
    }
}
