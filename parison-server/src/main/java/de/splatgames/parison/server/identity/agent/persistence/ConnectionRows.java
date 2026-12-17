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
package de.splatgames.parison.server.identity.agent.persistence;

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ConnectionGrant;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Stores agent connections in {@code agent_connection} and reads the counts of their calls from {@code agent_call}.
 *
 * <p>A connection's grant is stored as the canonical JSON of {@link ConnectionGrant#CODEC}. Every statement that
 * changes a row names the condition it relies on, so two requests racing on one connection never both win: a revoked
 * connection is never changed, revoked twice or touched, and an expiry or notice whose conditions no longer hold
 * changes nothing. Every statement runs in the caller's transaction. The store is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class ConnectionRows {

    /**
     * The columns every read selects, in the order {@link #connection(ResultSet)} reads them.
     */
    @NotNull
    private static final String COLUMNS = "id, person_id, client_id, client_name, redirect_host, name, "
            + "own_participant, mode, grant_json, created_at, last_used_at, revoked_at, expiry_noticed_at, "
            + "notice_language, coalesce(tools_approved_at, created_at)";

    /**
     * The methods of the call log that count as work: tool calls, resource reads and prompts rendered.
     */
    @NotNull
    public static final List<String> WORK = List.of("tools/call", "resources/read", "prompts/get");

    /**
     * When a connection was last used, or made if it never was.
     */
    @NotNull
    private static final String UNUSED_SINCE = "coalesce(last_used_at, created_at)";

    /**
     * Runs the statements.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc runs the statements
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public ConnectionRows(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Stores a new connection.
     *
     * @param connection the connection, neither used nor revoked
     * @param language   the language of its notices, or {@code null} for English
     */
    public void insert(@NotNull final AgentConnection connection, @Nullable final String language) {
        this.jdbc.update("insert into agent_connection (id, person_id, client_id, client_name, redirect_host, name, "
                        + "own_participant, mode, grant_json, created_at, notice_language, tools_approved_at) values "
                        + "(:id, :person, :client, :clientName, :host, :name, :own, :mode, :grant, :created, "
                        + ":language, :approved)",
                new MapSqlParameterSource("id", connection.id()).addValue("person", connection.personId())
                        .addValue("client", connection.clientId()).addValue("clientName", connection.clientName())
                        .addValue("host", connection.redirectHost()).addValue("name", connection.name())
                        .addValue("own", connection.ownParticipant()).addValue("mode", connection.mode().name())
                        .addValue("grant", grantJson(connection.grant()))
                        .addValue("created", time(connection.created())).addValue("language", language)
                        .addValue("approved", time(connection.toolsApproved())));
    }

    /**
     * Sets the language of a connection's notices.
     *
     * @param id       the connection
     * @param language the language, or {@code null} for English
     * @return whether the connection exists
     */
    public boolean language(@NotNull final UUID id, @Nullable final String language) {
        return this.jdbc.update("update agent_connection set notice_language = :language where id = :id",
                new MapSqlParameterSource("id", id).addValue("language", language)) == 1;
    }

    /**
     * Reads a connection.
     *
     * @param id the connection
     * @return the connection, or empty if there is none
     */
    @NotNull
    public Optional<Stored> find(@NotNull final UUID id) {
        return this.jdbc.query("select " + COLUMNS + " from agent_connection where id = :id",
                new MapSqlParameterSource("id", id), (row, number) -> stored(row)).stream().findFirst();
    }

    /**
     * Reads a connection and locks its row until the transaction ends, so changes to one connection run one after
     * the other.
     *
     * @param id the connection
     * @return the connection, or empty if there is none
     */
    @NotNull
    public Optional<Stored> lock(@NotNull final UUID id) {
        return this.jdbc.query("select " + COLUMNS + " from agent_connection where id = :id for update",
                new MapSqlParameterSource("id", id), (row, number) -> stored(row)).stream().findFirst();
    }

    /**
     * Reads a person's connections.
     *
     * @param personId the person
     * @return the connections, newest first, revoked ones included
     */
    @NotNull
    @Unmodifiable
    public List<Stored> ofPerson(@NotNull final UUID personId) {
        return List.copyOf(this.jdbc.query("select " + COLUMNS + " from agent_connection where person_id = :person "
                        + "order by created_at desc, id desc", new MapSqlParameterSource("person", personId),
                (row, number) -> stored(row)));
    }

    /**
     * Reads one page of every connection, newest first.
     *
     * @param before the id the page starts after, or {@code null} for the first page
     * @param limit  the most connections to read
     * @return the connections
     */
    @NotNull
    @Unmodifiable
    public List<Stored> page(@Nullable final UUID before, final int limit) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("limit", limit).addValue("before", before);
        return List.copyOf(this.jdbc.query("select " + COLUMNS + " from agent_connection"
                + (before == null ? "" : " where id < :before") + " order by id desc limit :limit", parameters,
                (row, number) -> stored(row)));
    }

    /**
     * Changes what the person chose for a connection that is not revoked.
     *
     * @param id             the connection
     * @param name           the name
     * @param ownParticipant whether it appears as its own participant
     * @param mode           the mode
     * @param grant          the grant
     * @param toolsApproved  when the person approved the writing tools offered now, because the grant changed; or
     *                       {@code null} to keep the time
     * @return whether the connection was changed; {@code false} if there is none or it is revoked
     */
    public boolean change(@NotNull final UUID id,
                          @NotNull final String name,
                          final boolean ownParticipant,
                          @NotNull final AgentMode mode,
                          @NotNull final ConnectionGrant grant,
                          @Nullable final Instant toolsApproved) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("id", id).addValue("name", name)
                .addValue("own", ownParticipant).addValue("mode", mode.name()).addValue("grant", grantJson(grant));
        if (toolsApproved != null) {
            parameters.addValue("approved", time(toolsApproved));
        }
        return this.jdbc.update("update agent_connection set name = :name, own_participant = :own, mode = :mode, "
                + "grant_json = :grant" + (toolsApproved == null ? "" : ", tools_approved_at = :approved")
                + " where id = :id and revoked_at is null", parameters) == 1;
    }

    /**
     * Revokes a connection that is not revoked yet.
     *
     * @param id  the connection
     * @param now when
     * @return whether this call revoked it
     */
    public boolean revoke(@NotNull final UUID id, @NotNull final Instant now) {
        return this.jdbc.update("update agent_connection set revoked_at = :now where id = :id and revoked_at is null",
                new MapSqlParameterSource("id", id).addValue("now", time(now))) == 1;
    }

    /**
     * Records a use of a connection that is not revoked, unless one was recorded less than a gap before; a use
     * withdraws a notice of expiry.
     *
     * @param id    the connection
     * @param at    when it was used
     * @param since the time after which an earlier recorded use makes this one unnecessary
     * @return whether a use was recorded
     */
    public boolean touch(@NotNull final UUID id, @NotNull final Instant at, @NotNull final Instant since) {
        return this.jdbc.update("update agent_connection set last_used_at = :at, expiry_noticed_at = null "
                        + "where id = :id and revoked_at is null and (last_used_at is null or last_used_at < :since)",
                new MapSqlParameterSource("id", id).addValue("at", time(at)).addValue("since", time(since))) == 1;
    }

    /**
     * Lists the connections that are not revoked, whose person was not told yet, and that have been unused since a
     * time.
     *
     * @param unusedSince the latest last use that is due for a notice
     * @return the connections
     */
    @NotNull
    @Unmodifiable
    public List<Stored> dueForNotice(@NotNull final Instant unusedSince) {
        return List.copyOf(this.jdbc.query("select " + COLUMNS + " from agent_connection where revoked_at is null "
                        + "and expiry_noticed_at is null and " + UNUSED_SINCE + " <= :unused order by id",
                new MapSqlParameterSource("unused", time(unusedSince)), (row, number) -> stored(row)));
    }

    /**
     * Records that a connection's person was told of its expiry, if it is still due.
     *
     * @param id          the connection
     * @param now         when
     * @param unusedSince the latest last use that is due for a notice
     * @return whether the notice was recorded
     */
    public boolean noticed(@NotNull final UUID id, @NotNull final Instant now, @NotNull final Instant unusedSince) {
        return this.jdbc.update("update agent_connection set expiry_noticed_at = :now where id = :id and revoked_at is "
                        + "null and expiry_noticed_at is null and " + UNUSED_SINCE + " <= :unused",
                new MapSqlParameterSource("id", id).addValue("now", time(now))
                        .addValue("unused", time(unusedSince))) == 1;
    }

    /**
     * Lists the connections that are due to expire: not revoked, unused since a time, and told of it before
     * another time.
     *
     * @param unusedSince  the latest last use that expires
     * @param noticedSince the latest notice that lets a connection expire
     * @return the connections
     */
    @NotNull
    @Unmodifiable
    public List<Stored> dueForExpiry(@NotNull final Instant unusedSince, @NotNull final Instant noticedSince) {
        return List.copyOf(this.jdbc.query("select " + COLUMNS + " from agent_connection where revoked_at is null "
                        + "and expiry_noticed_at <= :noticed and " + UNUSED_SINCE + " <= :unused order by id",
                new MapSqlParameterSource("unused", time(unusedSince)).addValue("noticed", time(noticedSince)),
                (row, number) -> stored(row)));
    }

    /**
     * Expires a connection, if it is still due.
     *
     * @param id           the connection
     * @param now          when
     * @param unusedSince  the latest last use that expires
     * @param noticedSince the latest notice that lets a connection expire
     * @return whether this call expired it
     */
    public boolean expire(@NotNull final UUID id,
                          @NotNull final Instant now,
                          @NotNull final Instant unusedSince,
                          @NotNull final Instant noticedSince) {
        return this.jdbc.update("update agent_connection set revoked_at = :now where id = :id and revoked_at is null "
                        + "and expiry_noticed_at <= :noticed and " + UNUSED_SINCE + " <= :unused",
                new MapSqlParameterSource("id", id).addValue("now", time(now)).addValue("unused", time(unusedSince))
                        .addValue("noticed", time(noticedSince))) == 1;
    }

    /**
     * Lists the connections that are not revoked.
     *
     * @return the connections
     */
    @NotNull
    @Unmodifiable
    public List<Stored> live() {
        return List.copyOf(this.jdbc.query("select " + COLUMNS + " from agent_connection where revoked_at is null "
                + "order by id", new MapSqlParameterSource(), (row, number) -> stored(row)));
    }

    /**
     * Lists the connections that are not revoked and whose grant names a project.
     *
     * @param projectId the project
     * @return the connections
     */
    @NotNull
    @Unmodifiable
    public List<Stored> liveIn(@NotNull final UUID projectId) {
        return this.jdbc.query("select " + COLUMNS + " from agent_connection where revoked_at is null and grant_json "
                        + "like :pattern order by id", new MapSqlParameterSource("pattern", "%" + projectId + "%"),
                (row, number) -> stored(row)).stream()
                .filter(stored -> stored.connection().grant().project(projectId).isPresent()).toList();
    }

    /**
     * Counts the calls of connections that did work, the changes they stored and their open suggestions.
     *
     * <p>Work is a tool call, a resource read or a prompt rendered. What a client does when it connects, such as the
     * handshake, listing tools, prompts and resources and completing arguments, stays in the call log but is no
     * work: an agent client that connects to every server it knows at its start would otherwise look busy without
     * having done anything.
     *
     * @param ids the connections
     * @return the counts by connection; a connection without work and open suggestions is missing
     */
    @NotNull
    @Unmodifiable
    public Map<UUID, Usage> usage(@NotNull final Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return Map.of();
        }
        final Map<UUID, Usage> usage = new HashMap<>();
        this.jdbc.query("select connection_id, count(*), coalesce(sum(stored), 0), max(called_at) from agent_call "
                + "where connection_id in (:ids) and method in (:work) group by connection_id",
                new MapSqlParameterSource("ids", ids).addValue("work", WORK), row -> {
                    final OffsetDateTime last = row.getObject(4, OffsetDateTime.class);
                    usage.put(row.getObject(1, UUID.class), new Usage(row.getLong(2), row.getLong(3), 0,
                            last == null ? null : last.toInstant()));
                });
        this.jdbc.query("select connection_id, count(*) from suggestion where connection_id in (:ids) and status = "
                + "'OPEN' group by connection_id", new MapSqlParameterSource("ids", ids), row -> {
                    final UUID id = row.getObject(1, UUID.class);
                    final Usage calls = usage.getOrDefault(id, Usage.NONE);
                    usage.put(id, new Usage(calls.calls(), calls.changes(), row.getLong(2), calls.lastWork()));
                });
        return Map.copyOf(usage);
    }

    /**
     * Writes a grant as stored.
     *
     * @param grant the grant
     * @return its canonical JSON
     */
    @NotNull
    private static String grantJson(@NotNull final ConnectionGrant grant) {
        return JsonText.write(ConnectionGrant.CODEC.encodeStart(JsonNodeOps.INSTANCE, grant)
                .getOrThrow(problem -> new IllegalStateException("A grant always encodes: " + problem)));
    }

    /**
     * Reads a stored grant.
     *
     * @param json the stored JSON
     * @return the grant
     * @throws IllegalStateException if the stored text is not a grant
     */
    @NotNull
    private static ConnectionGrant grant(@NotNull final String json) {
        return ConnectionGrant.CODEC.parse(JsonNodeOps.INSTANCE, JsonText.read(json))
                .getOrThrow(problem -> new IllegalStateException("A stored grant does not decode: " + problem));
    }

    /**
     * Reads a row.
     *
     * @param row the row, its columns as {@link #COLUMNS} names them
     * @return the connection with its notice
     * @throws SQLException if the row cannot be read
     */
    @NotNull
    private static Stored stored(@NotNull final ResultSet row) throws SQLException {
        return new Stored(connection(row), instant(row, 13), row.getString(14));
    }

    /**
     * Reads the connection of a row.
     *
     * @param row the row, its columns as {@link #COLUMNS} names them
     * @return the connection
     * @throws SQLException if the row cannot be read
     */
    @NotNull
    private static AgentConnection connection(@NotNull final ResultSet row) throws SQLException {
        return new AgentConnection(row.getObject(1, UUID.class), row.getObject(2, UUID.class),
                Objects.requireNonNull(row.getString(3)), Objects.requireNonNull(row.getString(4)),
                Objects.requireNonNull(row.getString(5)), Objects.requireNonNull(row.getString(6)), row.getBoolean(7),
                AgentMode.valueOf(row.getString(8)), grant(Objects.requireNonNull(row.getString(9))),
                Objects.requireNonNull(instant(row, 10)), instant(row, 11), instant(row, 12),
                Objects.requireNonNull(instant(row, 15)));
    }

    /**
     * Reads a time column.
     *
     * @param row    the row
     * @param column the column, from one
     * @return the time, or {@code null} if the column is empty
     * @throws SQLException if the column cannot be read
     */
    @Nullable
    static Instant instant(@NotNull final ResultSet row, final int column) throws SQLException {
        final OffsetDateTime time = row.getObject(column, OffsetDateTime.class);
        return time == null ? null : time.toInstant();
    }

    /**
     * Converts a time for a statement.
     *
     * @param instant the time
     * @return the time at UTC
     */
    @NotNull
    static OffsetDateTime time(@NotNull final Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }

    /**
     * A stored connection with what only the store keeps.
     *
     * @param connection     the connection
     * @param expiryNoticed  when its person was told it expires for lack of use, or {@code null} if they were not or
     *                       it was used since
     * @param noticeLanguage the language of its notices, or {@code null} for English
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Stored(@NotNull AgentConnection connection,
                         @Nullable Instant expiryNoticed,
                         @Nullable String noticeLanguage) {

        /**
         * Checks the parts.
         *
         * @throws NullPointerException if {@code connection} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Stored {
            Objects.requireNonNull(connection, "connection");
        }
    }

    /**
     * How much a connection was used.
     *
     * @param calls           its calls
     * @param changes         the changes its calls stored
     * @param openSuggestions its suggestions nobody decided yet
     * @param lastWork        when it last did work, or {@code null} if it never did
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Usage(long calls, long changes, long openSuggestions, @Nullable Instant lastWork) {

        /**
         * No use at all.
         */
        @NotNull
        public static final Usage NONE = new Usage(0, 0, 0, null);

        /**
         * Creates a use without a time of the last work.
         *
         * @param calls           its calls
         * @param changes         the changes its calls stored
         * @param openSuggestions its suggestions nobody decided yet
         */
        public Usage(final long calls, final long changes, final long openSuggestions) {
            this(calls, changes, openSuggestions, null);
        }
    }
}
