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

package de.splatgames.parison.server.content.suggestion.service;

import de.splatgames.parison.server.common.actor.dto.AgentView;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;

/**
 * Names the agent of each suggestion and the person it acts for, as the web contract's agent reference.
 *
 * <p>The agent's name is the one it had when it suggested; whether it appears as a participant of its own is read from
 * its connection, and a connection that is gone counts as one. A person whose account is gone is named "A former
 * member" with the nil id. The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SuggestionAgents {

    /**
     * The name of a person whose account is gone.
     */
    @NotNull
    public static final String FORMER_MEMBER = "A former member";

    /**
     * Finds the agents' connections.
     */
    @NotNull
    private final AgentConnections connections;

    /**
     * Finds the agents' persons.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Creates the namer.
     *
     * @param connections finds the agents' connections
     * @param users       finds the agents' persons
     * @throws NullPointerException if an argument is {@code null}
     */
    public SuggestionAgents(@NotNull final AgentConnections connections, @NotNull final UserRepository users) {
        this.connections = Objects.requireNonNull(connections, "connections");
        this.users = Objects.requireNonNull(users, "users");
    }

    /**
     * Names the agent of each suggestion, looking each connection and person up once.
     *
     * @param suggestions the suggestions
     * @return one agent reference per suggestion, in order
     * @throws NullPointerException if {@code suggestions} or one of them is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<AgentView> of(@NotNull final List<Suggestion> suggestions) {
        final Map<UUID, Boolean> own = new HashMap<>();
        final Map<UUID, String> names = new HashMap<>();
        final List<AgentView> views = new ArrayList<>(suggestions.size());
        for (final Suggestion suggestion : suggestions) {
            final boolean ownParticipant = own.computeIfAbsent(suggestion.connectionId(), id ->
                    this.connections.find(id).map(AgentConnection::ownParticipant).orElse(true));
            final UUID personId = suggestion.personId() == null ? new UUID(0L, 0L) : suggestion.personId();
            final String personName = names.computeIfAbsent(personId, id -> suggestion.personId() == null
                    ? FORMER_MEMBER : this.users.findById(id).map(UserEntity::displayName).orElse(FORMER_MEMBER));
            views.add(new AgentView(suggestion.connectionId(), suggestion.agentName(), ownParticipant, personId,
                    personName));
        }
        return List.copyOf(views);
    }
}
