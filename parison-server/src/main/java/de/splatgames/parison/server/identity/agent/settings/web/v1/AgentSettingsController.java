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
package de.splatgames.parison.server.identity.agent.settings.web.v1;

import de.splatgames.parison.server.common.actor.Actors;
import de.splatgames.parison.server.identity.agent.authorization.PublicOrigin;
import de.splatgames.parison.server.identity.agent.settings.dto.AgentSettingsViews;
import de.splatgames.parison.server.identity.agent.settings.service.AgentServerSettings;
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The agent settings: for administrators, how the installation lets agents in beyond the two switches; for everyone,
 * the address to connect an agent to.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Agents (administration)", description = "Every agent on the server and the switches that let agents "
        + "in.")
@RestController
public class AgentSettingsController {

    /**
     * Reads and changes the settings.
     */
    @NotNull
    private final AgentServerSettings agentSettings;

    /**
     * Knows the public address.
     */
    @NotNull
    private final ServerSettings settings;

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
     * @param agentSettings reads and changes the settings
     * @param settings      knows the public address
     * @param factors       checks the fresh proof
     * @param actors        tells who asks
     */
    public AgentSettingsController(@NotNull final AgentServerSettings agentSettings,
                                   @NotNull final ServerSettings settings,
                                   @NotNull final SecondFactors factors,
                                   @NotNull final Actors actors) {
        this.agentSettings = Objects.requireNonNull(agentSettings, "agentSettings");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.factors = Objects.requireNonNull(factors, "factors");
        this.actors = Objects.requireNonNull(actors, "actors");
    }

    /**
     * Shows the agent settings.
     *
     * @param request the request, for the address agents reach the server at
     * @return the settings
     */
    @NotNull
    @Operation(summary = "Shows the agent settings", description = "Self-registration of client programs, the "
            + "addresses a sign-in may return to, the limits per agent, the address agents connect to and the "
            + "public address it comes from.")
    @ApiResponse(responseCode = "200", description = "The settings.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "Only administrators see the agent settings.")
    @GetMapping(path = "/api/v1/server/agents/settings", produces = MediaType.APPLICATION_JSON_VALUE)
    public AgentSettingsViews.Settings settings(@NotNull final HttpServletRequest request) {
        return this.agentSettings.settings(this.actors.current(), PublicOrigin.origin(this.settings, request));
    }

    /**
     * Changes the agent settings.
     *
     * @param change  what changes
     * @param request the request, for the address agents reach the server at
     * @return the settings after the change
     */
    @NotNull
    @Operation(summary = "Changes the agent settings", description = "Values that are absent stay. Nothing is "
            + "stored when one value is refused. A change applies at the next sign-in or call. Needs a sign-in or "
            + "confirmation in the last minutes from a browser.")
    @ApiResponse(responseCode = "200", description = "The settings after the change.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "Only administrators change the agent settings, from a browser "
            + "with a recent sign-in.")
    @ApiResponse(responseCode = "422", description = "A limit is out of range, or an allowlist entry is no plain "
            + "address; the detail names it.")
    @PatchMapping(path = "/api/v1/server/agents/settings", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public AgentSettingsViews.Settings change(@NotNull @RequestBody final AgentSettingsViews.Change change,
                                              @NotNull final HttpServletRequest request) {
        this.factors.requireSensitiveAdministration();
        return this.agentSettings.change(this.actors.current(), change, PublicOrigin.origin(this.settings, request));
    }

    /**
     * Shows what a person needs to connect an agent.
     *
     * @param request the request, for the address agents reach the server at
     * @return whether agents and keys work, and the address
     */
    @NotNull
    @Operation(tags = "Agents", summary = "Shows how to connect an agent", description = "Whether agents and "
            + "connection keys are switched on, and the address to give the agent's program.")
    @ApiResponse(responseCode = "200", description = "What the person needs.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "An agent asked; agents never connect agents.")
    @GetMapping(path = "/api/v1/agents/connect", produces = MediaType.APPLICATION_JSON_VALUE)
    public AgentSettingsViews.Connect connect(@NotNull final HttpServletRequest request) {
        return this.agentSettings.connect(this.actors.current(), PublicOrigin.origin(this.settings, request));
    }
}
