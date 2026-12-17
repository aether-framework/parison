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
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.connection.ConnectionService;
import de.splatgames.parison.server.identity.agent.service.switches.AgentSwitches;
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The administrators' view of agents: every connection on the server with revoke, and the installation's switches
 * for agents and connection keys.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Agents (administration)", description = "Every agent on the server and the switches that let agents "
        + "in.")
@RestController
@RequestMapping(path = "/api/v1/server/agents", produces = MediaType.APPLICATION_JSON_VALUE)
public class AgentAdminController {

    /**
     * Keeps the connections.
     */
    @NotNull
    private final ConnectionService connections;

    /**
     * Flips the switches.
     */
    @NotNull
    private final AgentSwitches switches;

    /**
     * Checks the fresh proof.
     */
    @NotNull
    private final SecondFactors factors;

    /**
     * Tells who asks.
     */
    @NotNull
    private final Actors actors;

    /**
     * Creates the controller.
     *
     * @param connections keeps the connections
     * @param switches    flips the switches
     * @param factors     checks the fresh proof
     * @param actors      tells who asks
     */
    public AgentAdminController(@NotNull final ConnectionService connections,
                                @NotNull final AgentSwitches switches,
                                @NotNull final SecondFactors factors,
                                @NotNull final Actors actors) {
        this.connections = Objects.requireNonNull(connections, "connections");
        this.switches = Objects.requireNonNull(switches, "switches");
        this.factors = Objects.requireNonNull(factors, "factors");
        this.actors = Objects.requireNonNull(actors, "actors");
    }

    /**
     * Lists every agent on the server.
     *
     * @param cursor the cursor of the page, from the previous page's {@code next}
     * @param limit  the most agents on the page
     * @return the page
     */
    @NotNull
    @Operation(summary = "Lists every agent on the server", description = "Newest first, revoked and expired ones "
            + "included: whose it is, its client, when it was last used, and how many calls and stored changes it "
            + "made.")
    @ApiResponse(responseCode = "200", description = "One page of agents.")
    @ApiResponse(responseCode = "400", description = "The cursor is not one this server gave out.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "Only administrators see every agent.")
    @GetMapping
    public AgentViews.OverviewPage list(
            @Parameter(description = "The cursor of the page, from the previous page's next.")
            @Nullable @RequestParam(name = "cursor", required = false) final String cursor,
            @Parameter(description = "The most agents on the page, 1 to 200.")
            @RequestParam(name = "limit", defaultValue = "50") final int limit) {
        return this.connections.overview(this.actors.current(), cursor, limit);
    }

    /**
     * Revokes an agent.
     *
     * @param id the agent
     * @return the agent, revoked
     */
    @NotNull
    @Operation(summary = "Revokes an agent", description = "The agent stops at its next call, its keys stop and it "
            + "leaves every document at once. Undoing what it did is left to its person.")
    @ApiResponse(responseCode = "200", description = "The agent is revoked.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "404", description = "There is no such agent, or the caller is no administrator.")
    @PostMapping("/{id}/revoke")
    public AgentViews.Overview revoke(@Parameter(description = "The agent's id.") @NotNull @PathVariable("id")
                                      final UUID id) {
        final AgentConnection revoked = this.connections.revoke(this.actors.current(), id, false, false)
                .connection();
        return new AgentViews.Overview(revoked.id(), revoked.name(), null, new AgentViews.Client(revoked.clientId(),
                revoked.clientName(), revoked.redirectHost()), revoked.created(), revoked.lastUsed(),
                revoked.revoked(), 0, 0);
    }

    /**
     * Shows the installation's agent switches.
     *
     * @return the switches
     */
    @NotNull
    @Operation(summary = "Shows the agent switches")
    @ApiResponse(responseCode = "200", description = "The switches.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "Only administrators see the switches.")
    @GetMapping("/switches")
    public AgentViews.Switches switches() {
        return this.switches.installation(this.actors.current());
    }

    /**
     * Changes the installation's agent switches.
     *
     * @param change what changes
     * @return the switches after the change
     */
    @NotNull
    @Operation(summary = "Changes the agent switches", description = "Agents off stops every agent at its next call; "
            + "keys off stops every connection key. Needs a sign-in or confirmation in the last minutes from a "
            + "browser.")
    @ApiResponse(responseCode = "200", description = "The switches after the change.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "Only administrators switch agents, from a browser with a "
            + "recent sign-in.")
    @PutMapping(path = "/switches", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AgentViews.Switches changeSwitches(@NotNull @RequestBody final AgentViews.SwitchChange change) {
        this.factors.requireSensitiveAdministration();
        return this.switches.installation(this.actors.current(), change);
    }
}
