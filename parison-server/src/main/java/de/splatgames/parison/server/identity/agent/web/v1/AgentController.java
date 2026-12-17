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
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.agent.dto.AgentViews;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentKey;
import de.splatgames.parison.server.identity.agent.service.ConnectionChange;
import de.splatgames.parison.server.identity.agent.service.IssuedKey;
import de.splatgames.parison.server.identity.agent.service.connection.ConnectionService;
import de.splatgames.parison.server.identity.agent.service.connection.Revocation;
import de.splatgames.parison.server.identity.agent.service.key.KeyService;
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * The person's own agents: listing, changing and revoking them, and their connection keys.
 *
 * <p>Every request acts for the signed-in person on their own agents; someone else's agent answers {@code 404}.
 * Changing what an agent may reach or how it stores its changes, and issuing a key, need a sign-in or confirmation in
 * the last minutes from a browser. Revoking never waits for one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Agents", description = "Connecting AI agents to the own account.")
@RestController
@RequestMapping(path = "/api/v1/agents", produces = MediaType.APPLICATION_JSON_VALUE)
public class AgentController {

    /**
     * Keeps the connections.
     */
    @NotNull
    private final ConnectionService connections;

    /**
     * Keeps the keys.
     */
    @NotNull
    private final KeyService keys;

    /**
     * Checks the fresh proof.
     */
    @NotNull
    private final SecondFactors factors;

    /**
     * Reads the default key lifetime.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Tells who asks.
     */
    @NotNull
    private final Actors actors;

    /**
     * Creates the controller.
     *
     * @param connections keeps the connections
     * @param keys        keeps the keys
     * @param factors     checks the fresh proof
     * @param settings    reads the default key lifetime
     * @param actors      tells who asks
     */
    public AgentController(@NotNull final ConnectionService connections,
                           @NotNull final KeyService keys,
                           @NotNull final SecondFactors factors,
                           @NotNull final ServerSettings settings,
                           @NotNull final Actors actors) {
        this.connections = Objects.requireNonNull(connections, "connections");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.factors = Objects.requireNonNull(factors, "factors");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.actors = Objects.requireNonNull(actors, "actors");
    }

    /**
     * Lists the person's agents.
     *
     * @return the agents, newest first
     */
    @NotNull
    @Operation(summary = "Lists the own agents", description = "Every agent the person connected, newest first, "
            + "revoked and expired ones included: its client, name, appearance, mode and grant, when it was last "
            + "used, how many calls and changes it made, and when it expires unless it is used again. "
            + "expiryNoticed is true once the person was told that it expires soon.")
    @ApiResponse(responseCode = "200", description = "The agents.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @GetMapping
    @Unmodifiable
    public List<AgentViews.Agent> list() {
        return this.connections.agents(this.actors.current());
    }

    /**
     * Shows one of the person's agents.
     *
     * @param id the agent
     * @return the agent
     */
    @NotNull
    @Operation(summary = "Shows one own agent")
    @ApiResponse(responseCode = "200", description = "The agent.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "404", description = "The person has no such agent.")
    @GetMapping("/{id}")
    public AgentViews.Agent show(@Parameter(description = "The agent's id.") @NotNull @PathVariable("id")
                                 final UUID id) {
        return this.connections.agent(this.actors.current(), id);
    }

    /**
     * Changes one of the person's agents.
     *
     * @param id     the agent
     * @param change what changes
     * @return the agent after the change
     */
    @NotNull
    @Operation(summary = "Changes one own agent", description = "Changes its name, appearance, mode, grant or the "
            + "language of its expiry notice; what is absent stays. A new mode or grant needs a sign-in or "
            + "confirmation in the last minutes from a browser, and takes effect with the agent's next call.")
    @ApiResponse(responseCode = "200", description = "The agent after the change.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "An API token was used, or a new mode or grant came without a "
            + "recent sign-in (problem type urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "404", description = "The person has no such agent.")
    @ApiResponse(responseCode = "409", description = "The agent is revoked.")
    @ApiResponse(responseCode = "422", description = "The name, mode, grant or language is not valid, or the grant "
            + "names a project the person cannot reach.")
    @PatchMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AgentViews.Agent change(@Parameter(description = "The agent's id.") @NotNull @PathVariable("id")
                                   final UUID id,
                                   @NotNull @RequestBody final AgentViews.Change change) {
        if (change.mode() != null || change.grant() != null) {
            this.factors.requireSensitive();
        }
        final AgentConnection changed = this.connections.change(this.actors.current(), id, new ConnectionChange(
                change.name(), change.ownParticipant(), change.mode(),
                change.grant() == null ? null : ConnectionService.grant(change.grant())));
        if (change.language() != null) {
            this.connections.language(this.actors.current(), id, change.language());
        }
        return this.connections.view(changed);
    }

    /**
     * Revokes one of the person's agents.
     *
     * @param id     the agent
     * @param revoke what revoking should also do
     * @return what revoking did
     */
    @NotNull
    @Operation(summary = "Revokes one own agent", description = "The agent stops at its next call, its keys stop and "
            + "it leaves every document at once. Revoking a revoked agent changes nothing but may still run the "
            + "follow-ups. Asked for, it also undoes everything the agent did as far as nobody built on it (which "
            + "rejects its open suggestions too), and rejects its open suggestions; notRun names a follow-up this "
            + "server cannot run yet.")
    @ApiResponse(responseCode = "200", description = "The agent is revoked.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "404", description = "The person has no such agent.")
    @ApiResponse(responseCode = "409", description = "The agent is revoked, but what it did kept changing while it "
            + "was undone.")
    @PostMapping(path = "/{id}/revoke", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AgentViews.Revoked revoke(@Parameter(description = "The agent's id.") @NotNull @PathVariable("id")
                                     final UUID id,
                                     @NotNull @RequestBody final AgentViews.Revoke revoke) {
        final Revocation revocation = this.connections.revokeWithReport(this.actors.current(), id, revoke.undo(),
                revoke.rejectSuggestions());
        return new AgentViews.Revoked(this.connections.agent(this.actors.current(), id),
                revocation.result().undone(), revocation.result().leftAlone(),
                revocation.result().rejectedSuggestions(),
                revocation.notRun().stream().map(Revocation.FollowUp::wire).sorted().toList());
    }

    /**
     * Lists the keys of one of the person's agents.
     *
     * @param id the agent
     * @return the keys, newest first, without their secrets
     */
    @NotNull
    @Operation(summary = "Lists an own agent's keys", description = "Newest first, revoked and expired ones "
            + "included, without their secrets.")
    @ApiResponse(responseCode = "200", description = "The keys.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "404", description = "The person has no such agent.")
    @GetMapping("/{id}/keys")
    @Unmodifiable
    public List<AgentViews.Key> keys(@Parameter(description = "The agent's id.") @NotNull @PathVariable("id")
                                     final UUID id) {
        return this.keys.of(this.actors.current(), id).stream().map(AgentController::key).toList();
    }

    /**
     * Issues a key for one of the person's agents.
     *
     * @param id      the agent
     * @param request how long the key works
     * @return the key with its secret, shown once
     */
    @NotNull
    @Operation(summary = "Issues a key for an own agent", description = "For a client without a browser sign-in: "
            + "the secret, starting with mcp_key_, is returned once and never shown again; paste it into the client "
            + "as a bearer token for the agents' endpoint. The key acts as the agent, with its grant, mode and "
            + "history. Needs a sign-in or confirmation in the last minutes from a browser.")
    @ApiResponse(responseCode = "201", description = "The key with its secret.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "An API token was used, the last sign-in is not recent (problem "
            + "type urn:parison:problem:confirm-identity), or agents or keys are switched off.")
    @ApiResponse(responseCode = "404", description = "The person has no such agent.")
    @ApiResponse(responseCode = "409", description = "The agent is revoked.")
    @ApiResponse(responseCode = "422", description = "The days are not 1 to 365.")
    @PostMapping(path = "/{id}/keys", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AgentViews.IssuedKey issue(@Parameter(description = "The agent's id.") @NotNull @PathVariable("id")
                                      final UUID id,
                                      @NotNull @RequestBody final AgentViews.KeyRequest request) {
        this.factors.requireSensitive();
        final Duration lifetime = request.days() == null ? this.settings.agents().keyLifetime()
                : Duration.ofDays(request.days());
        final IssuedKey issued = this.keys.issue(this.actors.current(), id, lifetime);
        final AgentKey key = this.keys.of(id).stream().filter(found -> found.id().equals(issued.keyId())).findFirst()
                .orElseThrow();
        return new AgentViews.IssuedKey(key(key), issued.secret());
    }

    /**
     * Revokes a key of one of the person's agents.
     *
     * @param id    the agent
     * @param keyId the key
     */
    @Operation(summary = "Revokes an own agent's key", description = "The key stops at once; revoking it twice "
            + "changes nothing.")
    @ApiResponse(responseCode = "204", description = "The key is revoked.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "404", description = "The person has no such agent or key.")
    @DeleteMapping("/{id}/keys/{key}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void revokeKey(@Parameter(description = "The agent's id.") @NotNull @PathVariable("id") final UUID id,
                          @Parameter(description = "The key's id.") @NotNull @PathVariable("key") final UUID keyId) {
        if (this.keys.of(this.actors.current(), id).stream().noneMatch(found -> found.id().equals(keyId))) {
            throw ApiException.notFound("There is no key " + keyId);
        }
        this.keys.revoke(this.actors.current(), keyId);
    }

    /**
     * Shows a key.
     *
     * @param key the key
     * @return the view, without the secret
     */
    @NotNull
    static AgentViews.Key key(@NotNull final AgentKey key) {
        return new AgentViews.Key(key.id(), key.hint(), key.created(), key.expires(), key.lastUsed(), key.revoked());
    }
}
