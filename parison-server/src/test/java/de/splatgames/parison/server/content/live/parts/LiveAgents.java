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

package de.splatgames.parison.server.content.live.parts;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.platform.modules.loading.ContributorFixture;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Real agent connections for the live tests: an agent reaches a document only through a connection the server knows,
 * with a grant of the project's fixture module, while agents are switched on for the installation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LiveAgents {

    /**
     * Prevents instantiation; the class only has static members.
     */
    private LiveAgents() {
    }

    /**
     * Connects an agent for a person with every action on the fixture module of one project, and returns the person
     * acting through it inside a tool call.
     *
     * @param connections    the connections the server knows
     * @param person         the person
     * @param projectId      the project granted
     * @param name           the agent's name
     * @param ownParticipant whether it appears as its own participant
     * @return the actor
     */
    @NotNull
    static Actor connect(@NotNull final InMemoryAgentConnections connections,
                         @NotNull final UserEntity person,
                         @NotNull final String projectId,
                         @NotNull final String name,
                         final boolean ownParticipant) {
        return connect(connections, person, projectId, name, ownParticipant, AgentMode.ACCEPT_ALL);
    }

    /**
     * Connects an agent for a person with every action on the fixture module of one project in a mode, and returns
     * the person acting through it inside a tool call.
     *
     * @param connections    the connections the server knows
     * @param person         the person
     * @param projectId      the project granted
     * @param name           the agent's name
     * @param ownParticipant whether it appears as its own participant
     * @param mode           what the agent's edits become: stored, or suggestions for some or all
     * @return the actor
     */
    @NotNull
    static Actor connect(@NotNull final InMemoryAgentConnections connections,
                         @NotNull final UserEntity person,
                         @NotNull final String projectId,
                         @NotNull final String name,
                         final boolean ownParticipant,
                         @NotNull final AgentMode mode) {
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(projectId, Optional.empty(),
                Optional.empty(), Map.of(ContributorFixture.ID, new ModuleGrant(List.of(), List.of(Action.READ,
                Action.ADD, Action.CHANGE, Action.DELETE), Map.of(), false)), false)));
        final AgentConnection connection = connections.connect(new ConnectionRequest(person.id(), "test-client",
                "Claude", "claude.ai", name, ownParticipant, mode, grant));
        return new Actor(person, new AgentRef(connection.id(), name, ownParticipant, "test-client",
                UUID.randomUUID()));
    }

    /**
     * Switches agents on or off for the installation.
     *
     * @param jdbc the database
     * @param on   whether agents are on
     */
    static void switchAgents(@NotNull final JdbcTemplate jdbc, final boolean on) {
        final OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (jdbc.update("update server_setting set setting_value = ?, updated_at = ? where name = 'agents.enabled'",
                Boolean.toString(on), now) == 0) {
            jdbc.update("insert into server_setting (name, setting_value, updated_at) values ('agents.enabled', ?, ?)",
                    Boolean.toString(on), now);
        }
    }

    /**
     * Puts the agent connections in memory, so tests connect agents without the sign-in.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @TestConfiguration
    static class Beans {

        /**
         * Creates the configuration.
         */
        Beans() {
        }

        /**
         * Returns the connections.
         *
         * @return the connections in memory
         */
        @NotNull
        @Bean
        @Primary
        InMemoryAgentConnections liveAgentConnections() {
            return new InMemoryAgentConnections();
        }
    }
}
