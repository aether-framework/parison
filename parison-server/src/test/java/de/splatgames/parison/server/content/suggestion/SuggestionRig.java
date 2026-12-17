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

package de.splatgames.parison.server.content.suggestion;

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
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import org.jetbrains.annotations.NotNull;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Shared pieces of the suggestion tests: agents connected in a given mode, the installation switch, and reading an
 * exported archive as text.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SuggestionRig {

    /**
     * Prevents instantiation.
     */
    private SuggestionRig() {
    }

    /**
     * Connects an agent for a person, granted every action on one module of one project.
     *
     * @param connections the connections the server knows
     * @param person      the person
     * @param projectId   the project
     * @param moduleId    the module
     * @param name        the agent's name
     * @param mode        the connection's mode
     * @param perArea     whether the module is an area where the agent only suggests
     * @return the agent, without a call
     */
    @NotNull
    static AgentRef connect(@NotNull final InMemoryAgentConnections connections,
                            @NotNull final UserEntity person,
                            @NotNull final String projectId,
                            @NotNull final String moduleId,
                            @NotNull final String name,
                            @NotNull final AgentMode mode,
                            final boolean perArea) {
        final ConnectionGrant grant = new ConnectionGrant(List.of(new ProjectGrant(projectId, Optional.empty(),
                Optional.empty(), Map.of(moduleId, new ModuleGrant(List.of(), List.of(Action.READ, Action.ADD,
                Action.CHANGE, Action.DELETE), Map.of(), perArea)), false)));
        final AgentConnection connection = connections.connect(new ConnectionRequest(person.id(), "test-client",
                "Claude", "claude.ai", name, false, mode, grant));
        return new AgentRef(connection.id(), name, false, "test-client", null);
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
     * Reads every file of a ZIP archive as text, joined.
     *
     * @param archive the archive's bytes
     * @return the text of all its files
     */
    @NotNull
    static String text(@NotNull final byte[] archive) {
        final StringBuilder text = new StringBuilder();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(archive))) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                text.append(entry.getName()).append('\n')
                        .append(new String(zip.readAllBytes(), StandardCharsets.UTF_8)).append('\n');
            }
        } catch (final IOException broken) {
            throw new UncheckedIOException(broken);
        }
        return text.toString();
    }

    /**
     * The test's beans: the agent connections kept in memory.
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
         * Keeps agent connections in memory.
         *
         * @return the connections
         */
        @NotNull
        @Bean
        @Primary
        InMemoryAgentConnections suggestionAgentConnections() {
            return new InMemoryAgentConnections();
        }
    }
}
