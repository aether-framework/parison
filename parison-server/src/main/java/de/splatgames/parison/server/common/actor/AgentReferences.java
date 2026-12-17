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

package de.splatgames.parison.server.common.actor;

import de.splatgames.parison.server.common.actor.dto.AgentView;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Turns the agent columns of stored rows into the agent references responses carry.
 *
 * <p>A row keeps the connection and the agent's name; whether the agent appears as a participant of its own is read
 * from the connection, which may be gone: then it counts as a badge on its person.
 *
 * <pre>{@code
 * AgentReferences.Lookup lookup = references.lookup(rows.stream().map(Row::attribution).toList());
 * AgentView agent = lookup.view(row.attribution(), person.id(), person.displayName());
 * }</pre>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class AgentReferences {

    /**
     * How many connections one query names at most.
     */
    private static final int PER_QUERY = 500;

    /**
     * Reads the connections.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the component.
     *
     * @param jdbc reads the connections
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public AgentReferences(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Reads what the references of some rows need, in one query per {@value #PER_QUERY} connections.
     *
     * @param attributions the rows' attributions; those without an agent are skipped
     * @return the lookup
     * @throws NullPointerException if {@code attributions} is {@code null}
     */
    @NotNull
    public Lookup lookup(@NotNull final Collection<Attribution> attributions) {
        Objects.requireNonNull(attributions, "attributions");
        final Set<UUID> wanted = new HashSet<>();
        for (final Attribution attribution : attributions) {
            if (attribution.connectionId() != null) {
                wanted.add(attribution.connectionId());
            }
        }
        if (wanted.isEmpty()) {
            return new Lookup(Map.of());
        }
        final List<UUID> all = List.copyOf(wanted);
        final Map<UUID, Boolean> own = new HashMap<>();
        for (int start = 0; start < all.size(); start += PER_QUERY) {
            this.jdbc.query("select id, own_participant from agent_connection where id in (:ids)",
                    new MapSqlParameterSource("ids", all.subList(start, Math.min(all.size(), start + PER_QUERY))),
                    result -> {
                        own.put(result.getObject("id", UUID.class), result.getBoolean("own_participant"));
                    });
        }
        return new Lookup(Map.copyOf(own));
    }

    /**
     * What the references of some rows need: whether each connection appears as a participant of its own.
     *
     * @param ownParticipant the connections that still exist, mapped to their flag
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Lookup(@NotNull @Unmodifiable Map<UUID, Boolean> ownParticipant) {

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException if {@code ownParticipant} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Lookup {
            ownParticipant = Map.copyOf(ownParticipant);
        }

        /**
         * Returns the reference of a row's agent.
         *
         * @param attribution the row's attribution
         * @param personId    the person the row names
         * @param personName  the name people see for that person
         * @return the reference, or {@code null} for a row the person wrote themselves
         * @throws NullPointerException if {@code attribution}, {@code personId} or {@code personName} is {@code null}
         */
        @Nullable
        public AgentView view(@NotNull final Attribution attribution,
                              @NotNull final UUID personId,
                              @NotNull final String personName) {
            Objects.requireNonNull(attribution, "attribution");
            Objects.requireNonNull(personId, "personId");
            Objects.requireNonNull(personName, "personName");
            final UUID connection = attribution.connectionId();
            if (connection == null) {
                return null;
            }
            return new AgentView(connection, Objects.requireNonNull(attribution.name()),
                    this.ownParticipant.getOrDefault(connection, false), personId, personName);
        }
    }
}
