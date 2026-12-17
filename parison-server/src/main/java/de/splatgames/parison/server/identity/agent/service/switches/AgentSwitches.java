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

package de.splatgames.parison.server.identity.agent.service.switches;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.agent.dto.AgentViews;
import de.splatgames.parison.server.identity.agent.persistence.ConnectionRows;
import de.splatgames.parison.server.identity.agent.persistence.KeyRows;
import de.splatgames.parison.server.identity.agent.persistence.SwitchRows;
import de.splatgames.parison.server.identity.agent.service.connection.Callers;
import de.splatgames.parison.server.identity.agent.service.signal.LiveSignals;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.service.AgentSettings;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The switches that let agents in or keep them out: "may agents work here at all?".
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>The installation has two switches, both for administrators: agents (off after installation) and connection
 *       keys. Switching agents off stops every connection at its next call and takes every agent out of presence;
 *       switching keys off stops every key and takes the agents that have a working key out of presence.</li>
 *   <li>A project has one switch, for its owners: whether agents may work in it. Switching it off takes the agents
 *       whose grant names the project out of presence; either way the project checks access again.</li>
 *   <li>An agent never flips a switch. Every change that changes something writes the security log; switching to
 *       the state a switch is in changes nothing.</li>
 * </ul>
 *
 * <p>The live channel hears of a switch after it commits. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class AgentSwitches {

    /**
     * Writes the switches.
     */
    @NotNull
    private final SwitchRows switches;

    /**
     * Finds the agents a switch stops.
     */
    @NotNull
    private final ConnectionRows connections;

    /**
     * Tells which agents have a working key.
     */
    @NotNull
    private final KeyRows keys;

    /**
     * Reads the installation's switches.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Checks a project owner's role.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Tells the live channel.
     */
    @NotNull
    private final LiveSignals signals;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param switches    writes the switches
     * @param connections finds the agents a switch stops
     * @param keys        tells which agents have a working key
     * @param settings    reads the installation's switches
     * @param projects    checks a project owner's role
     * @param events      writes the security log
     * @param signals     tells the live channel
     * @param clock       tells the time
     */
    public AgentSwitches(@NotNull final SwitchRows switches,
                         @NotNull final ConnectionRows connections,
                         @NotNull final KeyRows keys,
                         @NotNull final ServerSettings settings,
                         @NotNull final ProjectService projects,
                         @NotNull final SecurityEvents events,
                         @NotNull final LiveSignals signals,
                         @NotNull final Clock clock) {
        this.switches = Objects.requireNonNull(switches, "switches");
        this.connections = Objects.requireNonNull(connections, "connections");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.events = Objects.requireNonNull(events, "events");
        this.signals = Objects.requireNonNull(signals, "signals");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the installation's switches.
     *
     * @param by who asks; an administrator
     * @return the switches
     * @throws ApiException with status 403 if {@code by} is not an administrator acting in person
     */
    @NotNull
    @Transactional(readOnly = true)
    public AgentViews.Switches installation(@NotNull final Actor by) {
        requireAdministrator(by);
        final AgentSettings agents = this.settings.agents();
        return new AgentViews.Switches(agents.agentsEnabled(), agents.connectionKeysAllowed());
    }

    /**
     * Changes the installation's switches.
     *
     * @param by     who changes them; an administrator
     * @param change what changes; an absent switch stays as it is
     * @return the switches after the change
     * @throws ApiException with status 403 if {@code by} is not an administrator acting in person
     */
    @NotNull
    @Transactional
    public AgentViews.Switches installation(@NotNull final Actor by, @NotNull final AgentViews.SwitchChange change) {
        requireAdministrator(by);
        final AgentSettings before = this.settings.agents();
        final Instant now = this.clock.instant();
        final Boolean agents = change.agentsEnabled();
        if (agents != null && agents != before.agentsEnabled()) {
            this.switches.setting(SwitchRows.AGENTS_ENABLED, agents, now, by.person().id());
            this.events.event(SecurityEventKind.AGENTS_SWITCHED).actor(by.person()).detail("what", "agents")
                    .detail("on", agents).record();
            if (!agents) {
                this.signals.gone(this.connections.live().stream().map(stored -> stored.connection().id()).toList());
            }
            this.signals.accessChangedEverywhere();
        }
        final Boolean keysOn = change.keysAllowed();
        if (keysOn != null && keysOn != before.connectionKeysAllowed()) {
            this.switches.setting(SwitchRows.KEYS_ALLOWED, keysOn, now, by.person().id());
            this.events.event(SecurityEventKind.AGENTS_SWITCHED).actor(by.person()).detail("what", "keys")
                    .detail("on", keysOn).record();
            if (!keysOn) {
                this.signals.gone(this.connections.live().stream().map(stored -> stored.connection().id())
                        .filter(id -> this.keys.hasLive(id, now)).toList());
            }
        }
        final AgentSettings after = this.settings.agents();
        return new AgentViews.Switches(after.agentsEnabled(), after.connectionKeysAllowed());
    }

    /**
     * Returns a project's agent switch.
     *
     * @param by        who asks; someone who reaches the project
     * @param projectId the project
     * @return the switch
     * @throws ApiException with status 403 if {@code by} is an agent, 404 if {@code by} cannot reach the project
     */
    @NotNull
    @Transactional(readOnly = true)
    public AgentViews.ProjectSwitch project(@NotNull final Actor by, @NotNull final UUID projectId) {
        Callers.requirePerson(by);
        this.projects.require(projectId, by.person(), ProjectRole.VIEWER);
        return new AgentViews.ProjectSwitch(this.switches.project(projectId).orElse(false));
    }

    /**
     * Switches agents on or off for a project.
     *
     * @param by        who switches; an owner of the project
     * @param projectId the project
     * @param on        whether agents may work in it
     * @return the switch after the change
     * @throws ApiException with status 403 if {@code by} is an agent or not an owner, 404 if {@code by} cannot reach
     *                      the project
     */
    @NotNull
    @Transactional
    public AgentViews.ProjectSwitch project(@NotNull final Actor by, @NotNull final UUID projectId, final boolean on) {
        Callers.requirePerson(by);
        this.projects.require(projectId, by.person(), ProjectRole.OWNER);
        if (this.switches.project(projectId, on)) {
            this.events.event(SecurityEventKind.AGENTS_SWITCHED).actor(by.person()).detail("what", "agents")
                    .detail("on", on).detail("project", projectId).record();
            if (!on) {
                this.signals.gone(this.connections.liveIn(projectId).stream().map(stored -> stored.connection().id())
                        .toList());
            }
            this.signals.accessChanged(List.of(projectId));
        }
        return new AgentViews.ProjectSwitch(on);
    }

    /**
     * Refuses anyone but an administrator acting in person.
     *
     * @param by who acts
     * @throws ApiException with status 403 otherwise
     */
    private static void requireAdministrator(@NotNull final Actor by) {
        if (!Callers.isAdministrator(by)) {
            throw ApiException.forbidden("Only administrators switch agents for the server");
        }
    }
}
