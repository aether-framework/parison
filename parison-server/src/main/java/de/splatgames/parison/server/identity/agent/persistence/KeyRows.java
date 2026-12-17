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

import de.splatgames.parison.server.identity.agent.service.AgentKey;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Stores connection keys in {@code agent_key}: a hash of each secret, never the secret itself.
 *
 * <p>A key is found by the hash of the secret a client sends; the hash column is unique. Revoking a key that is
 * revoked already changes nothing. Every statement runs in the caller's transaction. The store is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class KeyRows {

    /**
     * The columns every read selects, in the order {@link #key(ResultSet)} reads them.
     */
    @NotNull
    private static final String COLUMNS = "id, connection_id, hint, created_at, expires_at, last_used_at, revoked_at";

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
    public KeyRows(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Stores a new key.
     *
     * @param key        the key, neither used nor revoked
     * @param secretHash the hash of its secret
     * @param createdBy  who issued it
     */
    public void insert(@NotNull final AgentKey key, @NotNull final String secretHash, @NotNull final UUID createdBy) {
        this.jdbc.update("insert into agent_key (id, connection_id, secret_hash, hint, created_at, created_by, "
                        + "expires_at) values (:id, :connection, :hash, :hint, :created, :by, :expires)",
                new MapSqlParameterSource("id", key.id()).addValue("connection", key.connectionId())
                        .addValue("hash", secretHash).addValue("hint", key.hint())
                        .addValue("created", ConnectionRows.time(key.created())).addValue("by", createdBy)
                        .addValue("expires", ConnectionRows.time(key.expires())));
    }

    /**
     * Finds a key by the hash of its secret.
     *
     * @param secretHash the hash
     * @return the key, revoked and expired ones included, or empty if there is none
     */
    @NotNull
    public Optional<AgentKey> byHash(@NotNull final String secretHash) {
        return this.jdbc.query("select " + COLUMNS + " from agent_key where secret_hash = :hash",
                new MapSqlParameterSource("hash", secretHash), (row, number) -> key(row)).stream().findFirst();
    }

    /**
     * Finds a key.
     *
     * @param id the key
     * @return the key, or empty if there is none
     */
    @NotNull
    public Optional<AgentKey> find(@NotNull final UUID id) {
        return this.jdbc.query("select " + COLUMNS + " from agent_key where id = :id",
                new MapSqlParameterSource("id", id), (row, number) -> key(row)).stream().findFirst();
    }

    /**
     * Reads a connection's keys.
     *
     * @param connectionId the connection
     * @return the keys, newest first
     */
    @NotNull
    @Unmodifiable
    public List<AgentKey> of(@NotNull final UUID connectionId) {
        return List.copyOf(this.jdbc.query("select " + COLUMNS + " from agent_key where connection_id = :connection "
                        + "order by created_at desc, id desc", new MapSqlParameterSource("connection", connectionId),
                (row, number) -> key(row)));
    }

    /**
     * Tells whether a connection has a key that is neither revoked nor expired.
     *
     * @param connectionId the connection
     * @param now          the current time
     * @return whether it has one
     */
    public boolean hasLive(@NotNull final UUID connectionId, @NotNull final Instant now) {
        final Integer count = this.jdbc.queryForObject("select count(*) from agent_key where connection_id = "
                        + ":connection and revoked_at is null and expires_at > :now",
                new MapSqlParameterSource("connection", connectionId).addValue("now", ConnectionRows.time(now)),
                Integer.class);
        return count != null && count > 0;
    }

    /**
     * Revokes a key that is not revoked yet.
     *
     * @param id  the key
     * @param now when
     * @return whether this call revoked it
     */
    public boolean revoke(@NotNull final UUID id, @NotNull final Instant now) {
        return this.jdbc.update("update agent_key set revoked_at = :now where id = :id and revoked_at is null",
                new MapSqlParameterSource("id", id).addValue("now", ConnectionRows.time(now))) == 1;
    }

    /**
     * Revokes every key of a connection that is not revoked yet.
     *
     * @param connectionId the connection
     * @param now          when
     * @return how many keys this call revoked
     */
    public int revokeAll(@NotNull final UUID connectionId, @NotNull final Instant now) {
        return this.jdbc.update("update agent_key set revoked_at = :now where connection_id = :connection and "
                        + "revoked_at is null",
                new MapSqlParameterSource("connection", connectionId).addValue("now", ConnectionRows.time(now)));
    }

    /**
     * Records a use of a key, unless one was recorded after a time.
     *
     * @param id    the key
     * @param at    when it was used
     * @param since the time after which an earlier recorded use makes this one unnecessary
     */
    public void touch(@NotNull final UUID id, @NotNull final Instant at, @NotNull final Instant since) {
        this.jdbc.update("update agent_key set last_used_at = :at where id = :id and (last_used_at is null or "
                        + "last_used_at < :since)", new MapSqlParameterSource("id", id)
                .addValue("at", ConnectionRows.time(at)).addValue("since", ConnectionRows.time(since)));
    }

    /**
     * Reads a row.
     *
     * @param row the row, its columns as {@link #COLUMNS} names them
     * @return the key
     * @throws SQLException if the row cannot be read
     */
    @NotNull
    private static AgentKey key(@NotNull final ResultSet row) throws SQLException {
        return new AgentKey(row.getObject(1, UUID.class), row.getObject(2, UUID.class),
                Objects.requireNonNull(row.getString(3)), Objects.requireNonNull(ConnectionRows.instant(row, 4)),
                Objects.requireNonNull(ConnectionRows.instant(row, 5)), ConnectionRows.instant(row, 6),
                ConnectionRows.instant(row, 7));
    }
}
