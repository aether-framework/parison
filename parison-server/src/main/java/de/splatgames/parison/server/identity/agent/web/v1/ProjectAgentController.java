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

package de.splatgames.parison.server.identity.agent.web.v1;

import de.splatgames.parison.server.common.actor.Actors;
import de.splatgames.parison.server.identity.agent.dto.AgentViews;
import de.splatgames.parison.server.identity.agent.service.connection.ConnectionService;
import de.splatgames.parison.server.identity.agent.service.switches.AgentSwitches;
import de.splatgames.parison.server.workspace.project.permission.dto.ScopeChoiceViews;
import de.splatgames.parison.server.workspace.project.permission.service.ScopeChoiceService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * A project's agents: the agents that may work in it, listed apart from its members, and the switch that lets them
 * in at all.
 *
 * <p>An agent is never a member and never has a role; the list shows whose it is, how it appears and how it stores
 * its changes, never a key or a grant's details.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Agents", description = "Connecting AI agents to the own account.")
@RestController
@RequestMapping(path = "/api/v1/projects/{project}/agents", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProjectAgentController {

    /**
     * Flips the switch.
     */
    @NotNull
    private final AgentSwitches switches;

    /**
     * Lists the project's agents.
     */
    @NotNull
    private final ConnectionService connections;

    /**
     * Tells who asks.
     */
    @NotNull
    private final Actors actors;

    /**
     * Lists the scope values a person may give their agents.
     */
    @NotNull
    private final ScopeChoiceService scopeChoices;

    /**
     * Creates the controller.
     *
     * @param switches     flips the switch
     * @param connections  lists the project's agents
     * @param actors       tells who asks
     * @param scopeChoices lists the scope values a person may give their agents
     */
    public ProjectAgentController(@NotNull final AgentSwitches switches,
                                  @NotNull final ConnectionService connections,
                                  @NotNull final Actors actors,
                                  @NotNull final ScopeChoiceService scopeChoices) {
        this.switches = Objects.requireNonNull(switches, "switches");
        this.connections = Objects.requireNonNull(connections, "connections");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.scopeChoices = Objects.requireNonNull(scopeChoices, "scopeChoices");
    }

    /**
     * Lists the agents that may work in a project.
     *
     * @param project the project
     * @return the agents, newest first
     */
    @NotNull
    @Operation(summary = "Lists a project's agents", description = "Every agent that is not revoked, whose grant "
            + "names the project and whose person still reaches it: its name, whose it is, how it appears and how it "
            + "stores its changes, its client's claimed name and when it was last used. Agents are listed apart from "
            + "members: an agent never has a role of its own, its rights are always its person's. For everyone who "
            + "reaches the project; never shows keys.")
    @ApiResponse(responseCode = "200", description = "The agents.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "404", description = "The caller cannot reach the project.")
    @GetMapping
    @Unmodifiable
    public List<AgentViews.ProjectAgent> list(@Parameter(description = "The project's id.") @NotNull
                                              @PathVariable("project") final UUID project) {
        return this.connections.projectAgents(this.actors.current(), project);
    }

    /**
     * Lists the scope values the caller may give an agent of theirs in a project.
     *
     * @param project the project
     * @return the scopes with the values the caller may change
     */
    @NotNull
    @Operation(summary = "Lists the scope values the caller may give their agents in a project", description = "The "
            + "scopes the project's turned-on modules declare (such as the languages of the translation module), each "
            + "with only the values the caller may change themselves; a scope without such a value is left out. "
            + "Narrowing an agent to some of them, say to Japanese, keeps it from changing anything else of that "
            + "scope. Unlike the rules' listing, it needs no role beyond reaching the project, and an agent never "
            + "gets it.")
    @ApiResponse(responseCode = "200", description = "The scopes, module by module in the project's order.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The request comes from an agent.")
    @ApiResponse(responseCode = "404", description = "The caller cannot reach the project.")
    @GetMapping("/scopes")
    @Unmodifiable
    public List<ScopeChoiceViews.ScopeChoiceView> scopes(@Parameter(description = "The project's id.") @NotNull
                                                         @PathVariable("project") final UUID project) {
        return this.scopeChoices.grantable(project, this.actors.current()).stream().map(choice ->
                new ScopeChoiceViews.ScopeChoiceView(choice.moduleId(), choice.scopeId(), choice.title(),
                        choice.values().stream().map(value -> new ScopeChoiceViews.ScopeValueView(value.id(),
                                value.displayName())).toList())).toList();
    }

    /**
     * Shows a project's agent switch.
     *
     * @param project the project
     * @return the switch
     */
    @NotNull
    @Operation(summary = "Shows whether agents may work in a project")
    @ApiResponse(responseCode = "200", description = "The switch.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "404", description = "The caller cannot reach the project.")
    @GetMapping("/switch")
    public AgentViews.ProjectSwitch show(@Parameter(description = "The project's id.") @NotNull
                                         @PathVariable("project") final UUID project) {
        return this.switches.project(this.actors.current(), project);
    }

    /**
     * Switches agents on or off for a project.
     *
     * @param project the project
     * @param change  the switch
     * @return the switch after the change
     */
    @NotNull
    @Operation(summary = "Switches agents on or off for a project", description = "Off stops every agent in the "
            + "project at its next call and takes it out of the project's open documents at once. Only owners.")
    @ApiResponse(responseCode = "200", description = "The switch after the change.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "Only the project's owners switch agents.")
    @ApiResponse(responseCode = "404", description = "The caller cannot reach the project.")
    @PutMapping(path = "/switch", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AgentViews.ProjectSwitch change(@Parameter(description = "The project's id.") @NotNull
                                           @PathVariable("project") final UUID project,
                                           @NotNull @RequestBody final AgentViews.ProjectSwitch change) {
        return this.switches.project(this.actors.current(), project, change.enabled());
    }
}
