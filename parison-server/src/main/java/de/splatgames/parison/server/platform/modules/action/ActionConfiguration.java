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

package de.splatgames.parison.server.platform.modules.action;

import de.splatgames.parison.server.platform.mcp.tool.edit.ToolEditRouter;
import de.splatgames.parison.server.platform.modules.agent.ActiveDefinitions;
import de.splatgames.parison.server.platform.modules.agent.ModuleCalls;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import java.time.Duration;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the action runner.
 *
 * <p>{@code parison.actions.budget} sets how long the code of one action, with the actions it runs, may take; five
 * seconds unless it says otherwise. {@code parison.actions.busy-per-person}, {@code parison.actions.busy-per-project}
 * and {@code parison.actions.busy-total} set how many runs may be busy at once for one person in a project, in one
 * project and on the server; sixteen, thirty-two and sixty-four unless they say
 * otherwise.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Configuration(proxyBeanMethods = false)
public class ActionConfiguration {

    /**
     * Creates the configuration.
     */
    public ActionConfiguration() {
    }

    /**
     * Creates the action runner.
     *
     * @param definitions the definitions of the active modules
     * @param calls       opens the calls module code reads through
     * @param permissions computes a person's access to a project
     * @param router      stores a unit's edits
     * @param budget      how long the code of one action may run
     * @param perPerson   how many runs one person may have busy in a project
     * @param perProject  how many runs may be busy in a project
     * @param total       how many runs may be busy on the server
     * @return the runner
     */
    @NotNull
    @Bean
    public ActionRunner actionRunner(@NotNull final ActiveDefinitions definitions,
                                     @NotNull final ModuleCalls calls,
                                     @NotNull final Permissions permissions,
                                     @NotNull final ToolEditRouter router,
                                     @NotNull @Value("${parison.actions.budget:5s}") final Duration budget,
                                     @Value("${parison.actions.busy-per-person:16}") final int perPerson,
                                     @Value("${parison.actions.busy-per-project:32}") final int perProject,
                                     @Value("${parison.actions.busy-total:64}") final int total) {
        return new ActionRunner(definitions, calls, permissions, router, budget,
                new ActionRunner.Limits(perPerson, perProject, total));
    }
}
