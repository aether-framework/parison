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

package de.splatgames.parison.server.testing;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.workspace.project.permission.Action;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;

/**
 * Builds agents, actors, grants and connections for tests, with fixed ids and times so expected values can be
 * written as literals.
 *
 * <p>Nothing here touches a database: the values are plain records, for tests of permissions, routing, history,
 * suggestions and the agents' endpoint that need an agent without connecting one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentFixtures {

    /**
     * The time every fixture is created at.
     */
    @NotNull
    public static final Instant NOW = Instant.parse("2026-12-05T10:00:00Z");

    /**
     * The client id fixtures connect with.
     */
    @NotNull
    public static final String CLIENT_ID = "client-claude";

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private AgentFixtures() {
    }

    /**
     * Returns an active person who is no administrator.
     *
     * @param username the login name, also the display name with its first letter in upper case
     * @return the person, with an id derived from the name
     */
    @NotNull
    public static UserEntity person(@NotNull final String username) {
        final String display = username.substring(0, 1).toUpperCase(Locale.ROOT) + username.substring(1);
        return new UserEntity(UUID.nameUUIDFromBytes(username.getBytes(StandardCharsets.UTF_8)),
                username, display, "{noop}secret", false, NOW);
    }

    /**
     * Returns an agent that appears as a badge on its person, outside a tool call.
     *
     * @param name the agent's name, such as {@code Claude}
     * @return the agent, with a connection id derived from the name
     */
    @NotNull
    public static AgentRef agent(@NotNull final String name) {
        return new AgentRef(connectionId(name), name, false, CLIENT_ID, null);
    }

    /**
     * Returns an agent that appears as a participant of its own, outside a tool call.
     *
     * @param name the agent's name, such as {@code Lektor-Bot}
     * @return the agent, with a connection id derived from the name
     */
    @NotNull
    public static AgentRef ownParticipant(@NotNull final String name) {
        return new AgentRef(connectionId(name), name, true, CLIENT_ID, null);
    }

    /**
     * Returns the connection id fixtures derive from an agent's name.
     *
     * @param name the agent's name
     * @return the id
     */
    @NotNull
    public static UUID connectionId(@NotNull final String name) {
        return UUID.nameUUIDFromBytes(("connection:" + name).getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Returns a person acting through an agent.
     *
     * @param person the person
     * @param agent  the agent
     * @return the actor
     */
    @NotNull
    public static Actor actor(@NotNull final UserEntity person, @NotNull final AgentRef agent) {
        return new Actor(person, agent);
    }

    /**
     * Returns a grant of one project with one module, every document type, and the given actions.
     *
     * @param projectId the project
     * @param moduleId  the module
     * @param actions   the actions
     * @return the grant
     */
    @NotNull
    public static ConnectionGrant grant(@NotNull final UUID projectId,
                                        @NotNull final String moduleId,
                                        @NotNull final Action... actions) {
        return new ConnectionGrant(List.of(new ProjectGrant(projectId.toString(), Optional.empty(), Optional.empty(),
                Map.of(moduleId, new ModuleGrant(List.of(), List.of(actions), Map.of(), false)), false)));
    }

    /**
     * Returns a grant of one project's translation module that may change only one language.
     *
     * @param projectId the project
     * @param language  the language, such as {@code ja}
     * @return the grant
     */
    @NotNull
    public static ConnectionGrant languageGrant(@NotNull final UUID projectId, @NotNull final String language) {
        return new ConnectionGrant(List.of(new ProjectGrant(projectId.toString(), Optional.empty(), Optional.empty(),
                Map.of("translation", new ModuleGrant(List.of(), List.of(Action.READ, Action.CHANGE),
                        Map.of("language", List.of(language)), false)), false)));
    }

    /**
     * Returns a working connection of a person for an agent, connected at {@link #NOW}.
     *
     * @param person the person
     * @param agent  the agent, whose id, name, appearance and client the connection takes
     * @param mode   the mode
     * @param grant  the grant
     * @return the connection
     */
    @NotNull
    public static AgentConnection connection(@NotNull final UserEntity person,
                                             @NotNull final AgentRef agent,
                                             @NotNull final AgentMode mode,
                                             @NotNull final ConnectionGrant grant) {
        return new AgentConnection(agent.connectionId(), person.id(), agent.clientId(), "Claude", "claude.ai",
                agent.name(), agent.ownParticipant(), mode, grant, NOW, null, null);
    }
}
