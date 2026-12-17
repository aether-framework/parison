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

package de.splatgames.parison.server.content.document.patch;

import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.content.history.service.ContentPaths;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.module.api.document.DocumentPath;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Names who changed a value: the person's display name, and the agent with its connection's details when one acted.
 *
 * <p>A row whose person is gone, or a change the server made itself, names {@link #NOBODY} with the display name
 * {@value #UNKNOWN}. Every method runs in the caller's transaction, if any. The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ChangedBy
 */
@Component
public class ChangedByLookup {

    /**
     * The person id named when a row names no person.
     */
    @NotNull
    public static final UUID NOBODY = new UUID(0L, 0L);

    /**
     * The display name used when a row names no person.
     */
    public static final String UNKNOWN = "Unknown";

    /**
     * The client id named for an agent whose connection is gone.
     */
    private static final String GONE_CLIENT = "unknown";

    /**
     * The newest history row of a document at, above or below a path.
     */
    private static final String NEWEST_NEAR = "select user_id, changed_at, " + Attribution.COLUMNS
            + " from content_change where document_id = :document and (path in (:paths) or (path >= :floor and "
            + "path < :upper)) order by changed_at desc, id desc fetch first 1 rows only";

    /**
     * The details of agent connections.
     */
    private static final String CONNECTIONS = "select id, own_participant, client_id from agent_connection where id "
            + "in (:ids)";

    /**
     * Runs the queries.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Finds the persons.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Creates the lookup.
     *
     * @param jdbc  runs the queries
     * @param users finds the persons
     * @throws NullPointerException if an argument is {@code null}
     */
    public ChangedByLookup(@NotNull final NamedParameterJdbcTemplate jdbc, @NotNull final UserRepository users) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
        this.users = Objects.requireNonNull(users, "users");
    }

    /**
     * Returns who last changed a value of a document or anything above or below it, from the content history.
     *
     * @param documentId the document
     * @param path       the value's path, not the root
     * @return who made the newest such change, or {@code null} if the history has none
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public ChangedBy newestNear(@NotNull final UUID documentId, @NotNull final DocumentPath path) {
        Objects.requireNonNull(documentId, "documentId");
        final String text = Objects.requireNonNull(path, "path").toString();
        final List<String> above = new ArrayList<>();
        for (int length = 1; length <= path.segments().size(); length++) {
            above.add(new DocumentPath(path.segments().subList(0, length)).toString());
        }
        final List<Row> found = this.jdbc.query(NEWEST_NEAR, new MapSqlParameterSource("document", documentId)
                .addValue("paths", above).addValue("floor", ContentPaths.childFloor(text))
                .addValue("upper", ContentPaths.upperBound(text)), (result, number) -> new Row(
                result.getObject("user_id", UUID.class), instant(result.getObject("changed_at")),
                Attribution.read(result)));
        if (found.isEmpty()) {
            return null;
        }
        final Row row = found.getFirst();
        return this.of(row.person(), row.attribution(), row.at());
    }

    /**
     * Names one author.
     *
     * @param person      the person, or {@code null} for none
     * @param attribution the agent that acted for the person, or {@link Attribution#NONE}
     * @param at          when the change was stored
     * @return who changed it
     * @throws NullPointerException if {@code attribution} or {@code at} is {@code null}
     */
    @NotNull
    public ChangedBy of(@Nullable final UUID person,
                        @NotNull final Attribution attribution,
                        @NotNull final Instant at) {
        return this.names().of(person, attribution, at);
    }

    /**
     * Starts naming many authors, caching what was looked up.
     *
     * @return a fresh cache, to be used in one piece of work on one thread
     */
    @NotNull
    public Names names() {
        return new Names();
    }

    /**
     * Reads a time column as the drivers return it.
     *
     * @param value the column value
     * @return the instant
     * @throws IllegalStateException if the value is no time
     */
    @NotNull
    static Instant instant(@Nullable final Object value) {
        return switch (value) {
            case final OffsetDateTime time -> time.toInstant();
            case final Timestamp time -> time.toInstant();
            case final Instant time -> time;
            case null, default -> throw new IllegalStateException("A time column holds " + value);
        };
    }

    /**
     * A history row's author and time.
     *
     * @param person      the person, or {@code null}
     * @param at          when the row was stored
     * @param attribution the agent of the row
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Row(@Nullable UUID person, @NotNull Instant at, @NotNull Attribution attribution) {
    }

    /**
     * Names authors, looking up each person and connection once.
     *
     * <p>Not thread-safe.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public final class Names {

        /**
         * The display names found so far, by person.
         */
        @NotNull
        private final Map<UUID, String> people = new HashMap<>();

        /**
         * The agent details found so far, by connection.
         */
        @NotNull
        private final Map<UUID, Details> connections = new HashMap<>();

        /**
         * Creates an empty cache.
         */
        Names() {
        }

        /**
         * Names one author.
         *
         * @param person      the person, or {@code null} for none
         * @param attribution the agent that acted for the person, or {@link Attribution#NONE}
         * @param at          when the change was stored
         * @return who changed it
         * @throws NullPointerException if {@code attribution} or {@code at} is {@code null}
         */
        @NotNull
        public ChangedBy of(@Nullable final UUID person,
                            @NotNull final Attribution attribution,
                            @NotNull final Instant at) {
            Objects.requireNonNull(attribution, "attribution");
            Objects.requireNonNull(at, "at");
            final UUID id = person == null ? NOBODY : person;
            final String name = person == null ? UNKNOWN : this.people.computeIfAbsent(person,
                    key -> ChangedByLookup.this.users.findById(key).map(UserEntity::displayName).orElse(UNKNOWN));
            final UUID connection = attribution.connectionId();
            if (connection == null) {
                return new ChangedBy(id, name, null, at);
            }
            final Details details = this.connections.computeIfAbsent(connection, this::details);
            return new ChangedBy(id, name, new AgentRef(connection, Objects.requireNonNull(attribution.name()),
                    details.ownParticipant(), details.clientId(), attribution.callId()), at);
        }

        /**
         * Looks up a connection's details.
         *
         * @param connection the connection
         * @return the details; not its own participant and the client {@code unknown} for a connection that is gone
         */
        @NotNull
        private Details details(@NotNull final UUID connection) {
            final List<Details> found = ChangedByLookup.this.jdbc.query(CONNECTIONS, new MapSqlParameterSource("ids",
                    List.of(connection)), (result, number) -> new Details(result.getBoolean("own_participant"),
                    Objects.requireNonNull(result.getString("client_id"))));
            return found.isEmpty() ? new Details(false, GONE_CLIENT) : found.getFirst();
        }
    }

    /**
     * What a connection row tells about its agent.
     *
     * @param ownParticipant whether the agent appears as its own participant
     * @param clientId       the client's id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Details(boolean ownParticipant, @NotNull String clientId) {
    }
}
