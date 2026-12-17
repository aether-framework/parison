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

import de.splatgames.parison.server.content.document.following.ContentFollowing;
import de.splatgames.parison.server.content.document.patch.DocumentPatches;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.live.agent.AgentLive;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import de.splatgames.parison.server.identity.agent.policy.AgentModes;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicyService;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.platform.mcp.audit.AgentCalls;
import de.splatgames.parison.server.platform.mcp.tool.budget.CallBudgets;
import de.splatgames.parison.server.platform.mcp.tool.core.CoreTool;
import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import de.splatgames.parison.server.platform.mcp.tool.persistence.ToolQueries;
import de.splatgames.parison.server.platform.modules.action.ActionRunner;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.platform.modules.agent.tool.ModuleTools;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import java.time.Clock;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.transaction.PlatformTransactionManager;
import tools.jackson.databind.json.JsonMapper;

/**
 * Wires the tools agents call: the budgets, the edit router, the registry and the dispatcher.
 *
 * <p>The beans other lanes provide ({@link Permissions}, {@link AgentConnections}, {@link AgentModes},
 * {@link DocumentPatches}, {@link AgentLive}, {@link Suggestions}, {@link AgentCalls}) are looked up per call, so the
 * tools fail closed while one is missing and start working the moment it is installed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class ToolConfiguration {

    /**
     * Creates the configuration.
     */
    public ToolConfiguration() {
    }

    /**
     * Returns the connections' budgets, read from the server settings at every check.
     *
     * @param clock    tells the time
     * @param settings the server settings
     * @return the budgets
     */
    @NotNull
    @Bean
    public CallBudgets callBudgets(@NotNull final Clock clock, @NotNull final ServerSettings settings) {
        return new CallBudgets(clock, settings::agents);
    }

    /**
     * Returns the router of agents' edits.
     *
     * @param queries     finds where documents lie
     * @param modes       routes edits by mode, grant and policy
     * @param patches     applies base-checked path patches
     * @param live        applies live operations as the agent
     * @param suggestions holds suggestions
     * @param documents   creates, deletes, renames and moves documents
     * @param budgets      keeps connections within their budget
     * @param following    brings what follows a document up to date
     * @param transactions runs the transaction a call is stored in
     * @return the router
     */
    @NotNull
    @Bean
    public ToolEditRouter toolEditRouter(@NotNull final ToolQueries queries,
                                         @NotNull final ObjectProvider<AgentModes> modes,
                                         @NotNull final ObjectProvider<DocumentPatches> patches,
                                         @NotNull final ObjectProvider<AgentLive> live,
                                         @NotNull final ObjectProvider<Suggestions> suggestions,
                                         @NotNull final DocumentService documents,
                                         @NotNull final CallBudgets budgets,
                                         @NotNull final ObjectProvider<ContentFollowing> following,
                                         @NotNull final PlatformTransactionManager transactions) {
        return new ToolEditRouter(queries, modes, patches, live, suggestions, documents, budgets, following,
                transactions);
    }

    /**
     * Returns the registry of the tools agents may use.
     *
     * @param modules     the tools of the active modules
     * @param cores       Parison's own tools
     * @param permissions computes the caller's access
     * @param connections finds the connection and its grant
     * @param calls       tells which modules a project offers the caller
     * @param queries     reads project names
     * @param offers      tells when each module tool was first offered
     * @param policies    reads the projects' agent policies
     * @return the registry
     */
    @NotNull
    @Bean
    public HostToolRegistry hostToolRegistry(@NotNull final ModuleTools modules,
                                             @NotNull final ObjectProvider<CoreTool> cores,
                                             @NotNull final ObjectProvider<Permissions> permissions,
                                             @NotNull final ObjectProvider<AgentConnections> connections,
                                             @NotNull final ModuleCalls calls,
                                             @NotNull final ToolQueries queries,
                                             @NotNull final ToolOffers offers,
                                             @NotNull final ObjectProvider<AgentPolicyService> policies) {
        return new HostToolRegistry(modules, cores, permissions, connections, calls, queries, offers, policies);
    }

    /**
     * Returns the dispatcher of tool calls.
     *
     * @param registry finds the tool
     * @param calls    opens module calls
     * @param router   routes and applies edits
     * @param budgets  keeps connections within their call budget
     * @param log      logs calls
     * @param actions  runs the actions a module's tool runs
     * @param clock    tells the time
     * @param json     writes structured results as text
     * @return the dispatcher
     */
    @NotNull
    @Bean
    public HostToolDispatcher hostToolDispatcher(@NotNull final HostToolRegistry registry,
                                                 @NotNull final ModuleCalls calls,
                                                 @NotNull final ToolEditRouter router,
                                                 @NotNull final CallBudgets budgets,
                                                 @NotNull final ObjectProvider<AgentCalls> log,
                                                 @NotNull final ObjectProvider<ActionRunner> actions,
                                                 @NotNull final Clock clock,
                                                 @NotNull final JsonMapper json) {
        return new HostToolDispatcher(registry, calls, router, budgets, log, actions, clock, json);
    }
}
