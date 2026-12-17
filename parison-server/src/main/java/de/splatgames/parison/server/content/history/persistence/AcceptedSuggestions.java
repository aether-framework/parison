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

package de.splatgames.parison.server.content.history.persistence;

import de.splatgames.parison.server.common.actor.Attribution;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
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
import org.springframework.stereotype.Repository;

/**
 * Reads who suggested and who accepted the suggestions that history rows name.
 *
 * <p>A history row written by accepting a suggestion names it in {@code suggestion_id}; the suggestion row keeps the
 * agent's connection and name, the person it suggested for and the person who accepted it. Read by primary key, a
 * bounded number of ids per statement.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class AcceptedSuggestions {

    /**
     * The most ids one statement reads.
     */
    private static final int PER_QUERY = 500;

    /**
     * Runs the statements.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the lookup.
     *
     * @param jdbc runs the statements
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public AcceptedSuggestions(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Reads the origins of some suggestions.
     *
     * @param ids the suggestions; {@code null} entries are skipped
     * @return the origin of each suggestion that still exists, by id
     * @throws NullPointerException if {@code ids} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Map<UUID, Origin> of(@NotNull final Collection<UUID> ids) {
        Objects.requireNonNull(ids, "ids");
        final Set<UUID> wanted = new LinkedHashSet<>();
        for (final UUID id : ids) {
            if (id != null) {
                wanted.add(id);
            }
        }
        if (wanted.isEmpty()) {
            return Map.of();
        }
        final List<UUID> all = List.copyOf(wanted);
        final Map<UUID, Origin> found = new HashMap<>();
        for (int start = 0; start < all.size(); start += PER_QUERY) {
            this.jdbc.query("select id, connection_id, agent_name, call_id, person_id, decided_by from suggestion "
                    + "where id in (:ids)", new MapSqlParameterSource("ids", all.subList(start,
                    Math.min(all.size(), start + PER_QUERY))), result -> {
                        final UUID id = Objects.requireNonNull(result.getObject("id", UUID.class));
                        final String name = Objects.requireNonNull(result.getString("agent_name"));
                        found.put(id, new Origin(id, new Attribution(result.getObject("connection_id", UUID.class),
                                name.length() > Attribution.NAME_LENGTH ? name.substring(0, Attribution.NAME_LENGTH)
                                        : name, result.getObject("call_id", UUID.class)),
                                result.getObject("person_id", UUID.class),
                                result.getObject("decided_by", UUID.class)));
                    });
        }
        return Map.copyOf(found);
    }

    /**
     * Who suggested and who accepted one suggestion.
     *
     * @param id         the suggestion
     * @param agent      the agent that suggested it, with its call
     * @param personId   the person the agent suggested it for, or {@code null} once their account is gone
     * @param acceptedBy who accepted it, or {@code null} once their account is gone
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Origin(@NotNull UUID id,
                         @NotNull Attribution agent,
                         @Nullable UUID personId,
                         @Nullable UUID acceptedBy) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException     if {@code id} or {@code agent} is {@code null}
         * @throws IllegalArgumentException if {@code agent} names no agent
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Origin {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(agent, "agent");
            if (agent.isNone()) {
                throw new IllegalArgumentException("A suggestion was made by an agent");
            }
        }
    }
}
