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

package de.splatgames.parison.server.content.history.revert;

import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.ConnectionRequest;
import de.splatgames.parison.server.testing.InMemoryAgentConnections;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Real agent connections for the undo tests: an agent reaches a document only through a connection the server knows,
 * with a grant of one module of the project, while agents are switched on for the installation.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class RevertAgents {

    /**
     * Prevents instantiation; the class only has static members.
     */
    private RevertAgents() {
    }

    /**
     * Connects an agent for a person with every action on one module of one project.
     *
     * @param connections the connections the server knows
     * @param person      the person
     * @param projectId   the project granted
     * @param moduleId    the module granted
     * @param name        the agent's name
     * @return the agent, without a tool call
     */
    @NotNull
    static AgentRef connect(@NotNull final InMemoryAgentConnections connections,
                            @NotNull final UserEntity person,
                            @NotNull final String projectId,
                            @NotNull final String moduleId,
                            @NotNull final String name) {
        return connect(connections, person, projectId, Set.of(moduleId), name);
    }

    /**
     * Connects an agent for a person with every action on one module of one project.
     *
     * @param connections the connections the server knows
     * @param person      the person
     * @param projectId   the project granted
     * @param moduleIds   the modules granted
     * @param name        the agent's name
     * @return the agent, without a tool call
     */
    @NotNull
    static AgentRef connect(@NotNull final InMemoryAgentConnections connections,
                            @NotNull final UserEntity person,
                            @NotNull final String projectId,
                            @NotNull final Set<String> moduleIds,
                            @NotNull final String name) {
        final boolean ownParticipant = false;
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(projectId, Optional.empty(),
                Optional.empty(), moduleIds.stream().collect(Collectors.toMap(Function.identity(),
                ignored -> new ModuleGrant(List.of(), List.of(Action.READ, Action.ADD, Action.CHANGE,
                        Action.DELETE), Map.of(), false))), false)));
        final AgentConnection connection = connections.connect(new ConnectionRequest(person.id(), "test-client",
                "Claude", "claude.ai", name, ownParticipant, AgentMode.ACCEPT_ALL, grant));
        return new AgentRef(connection.id(), name, ownParticipant, "test-client", null);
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
        InMemoryAgentConnections revertAgentConnections() {
            return new InMemoryAgentConnections();
        }
    }
}
