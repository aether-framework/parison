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

package de.splatgames.parison.server.platform.mcp.audit.persistence;

import de.splatgames.parison.server.platform.mcp.audit.AgentCall;
import de.splatgames.parison.server.platform.mcp.audit.AgentCallPage;
import de.splatgames.parison.server.platform.mcp.audit.AgentCalls;
import de.splatgames.parison.server.platform.mcp.tool.EditCount;
import java.nio.charset.StandardCharsets;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Keeps the call log in the table {@code agent_call}.
 *
 * <p>Each entry is written in a transaction of its own, so a call that rolled back its writes is still logged, and a
 * log that cannot be written never undoes a call. Pages run newest first; a cursor is opaque to the reader and names
 * the last entry of the page before, by time and id, so entries written meanwhile never shift a page.
 *
 * <p>Thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class JdbcAgentCalls implements AgentCalls {

    /**
     * The most entries one page holds.
     */
    public static final int MAX_PAGE = 200;

    /**
     * The longest method and name the table keeps.
     */
    private static final int NAME_LENGTH = 128;

    /**
     * Runs the statements.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Creates the log.
     *
     * @param jdbc runs the statements
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public JdbcAgentCalls(@NotNull final JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Writes one entry, in a transaction of its own.
     *
     * @param call the entry
     * @throws NullPointerException if {@code call} is {@code null}
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(@NotNull final AgentCall call) {
        Objects.requireNonNull(call, "call");
        this.jdbc.sql("INSERT INTO agent_call (id, connection_id, person_id, client_id, method, name, project_id, "
                        + "outcome, stored, suggested, refused, took_ms, called_at) VALUES (:id, :connection, :person, "
                        + ":client, :method, :name, :project, :outcome, :stored, :suggested, :refused, :took, :at)")
                .param("id", call.id())
                .param("connection", call.connectionId())
                .param("person", call.personId())
                .param("client", cut(call.clientId(), 255))
                .param("method", cut(call.method(), 64))
                .param("name", call.name() == null ? null : cut(call.name(), NAME_LENGTH))
                .param("project", call.projectId())
                .param("outcome", cut(call.outcome(), 32))
                .param("stored", call.edits().stored())
                .param("suggested", call.edits().suggested())
                .param("refused", call.edits().refused())
                .param("took", call.took().toMillis())
                .param("at", OffsetDateTime.ofInstant(call.at(), ZoneOffset.UTC))
                .update();
    }

    /**
     * Returns a page of one connection's entries, newest first.
     *
     * @param connectionId the connection
     * @param cursor       the cursor of the page before, or {@code null} for the first page
     * @param limit        the most entries, 1 to {@value #MAX_PAGE}
     * @return the page and the cursor of the next one, {@code null} after the last
     * @throws IllegalArgumentException if {@code limit} is out of range or {@code cursor} is not one this log made
     * @throws NullPointerException     if {@code connectionId} is {@code null}
     */
    @NotNull
    @Override
    @Transactional(readOnly = true)
    public AgentCallPage of(@NotNull final UUID connectionId, @Nullable final String cursor, final int limit) {
        Objects.requireNonNull(connectionId, "connectionId");
        if (limit < 1 || limit > MAX_PAGE) {
            throw new IllegalArgumentException("A page holds 1 to " + MAX_PAGE + " entries, not " + limit);
        }
        final Cursor after = cursor == null ? null : Cursor.parse(cursor);
        final List<AgentCall> calls = (after == null
                ? this.jdbc.sql("SELECT * FROM agent_call WHERE connection_id = :connection "
                        + "ORDER BY called_at DESC, id DESC LIMIT :limit")
                : this.jdbc.sql("SELECT * FROM agent_call WHERE connection_id = :connection AND (called_at < :at "
                        + "OR (called_at = :at AND id < :id)) ORDER BY called_at DESC, id DESC LIMIT :limit")
                .param("at", OffsetDateTime.ofInstant(after.at(), ZoneOffset.UTC)).param("id", after.id()))
                .param("connection", connectionId)
                .param("limit", limit + 1)
                .query((row, number) -> read(row))
                .list();
        if (calls.size() <= limit) {
            return new AgentCallPage(calls, null);
        }
        final AgentCall last = calls.get(limit - 1);
        return new AgentCallPage(calls.subList(0, limit), new Cursor(last.at(), last.id()).text());
    }

    /**
     * Reads one entry.
     *
     * @param row the row
     * @return the entry
     * @throws SQLException if the row cannot be read
     */
    @NotNull
    private static AgentCall read(@NotNull final ResultSet row) throws SQLException {
        final Timestamp at = row.getTimestamp("called_at");
        return new AgentCall(row.getObject("id", UUID.class), row.getObject("connection_id", UUID.class),
                row.getObject("person_id", UUID.class), row.getString("client_id"), row.getString("method"),
                row.getString("name"), row.getObject("project_id", UUID.class), row.getString("outcome"),
                new EditCount(row.getInt("stored"), row.getInt("suggested"), row.getInt("refused")),
                Duration.ofMillis(row.getLong("took_ms")), at.toInstant());
    }

    /**
     * Shortens a text to what a column keeps.
     *
     * @param text   the text
     * @param length the column's length
     * @return the text, cut to at most {@code length} characters
     */
    @NotNull
    private static String cut(@NotNull final String text, final int length) {
        return text.length() <= length ? text : text.substring(0, length);
    }

    /**
     * Where a page ends: the time and id of its last entry.
     *
     * @param at the last entry's time
     * @param id the last entry's id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Cursor(@NotNull Instant at, @NotNull UUID id) {

        /**
         * Reads a cursor.
         *
         * @param text the cursor's text
         * @return the cursor
         * @throws IllegalArgumentException if the text is not one {@link #text()} made
         */
        @NotNull
        static Cursor parse(@NotNull final String text) {
            try {
                final String plain = new String(Base64.getUrlDecoder().decode(text), StandardCharsets.UTF_8);
                final int space = plain.indexOf(' ');
                return new Cursor(Instant.parse(plain.substring(0, space)), UUID.fromString(plain.substring(space
                        + 1)));
            } catch (final RuntimeException malformed) {
                throw new IllegalArgumentException("Not a cursor of the call log: " + text, malformed);
            }
        }

        /**
         * Writes the cursor.
         *
         * @return the opaque text
         */
        @NotNull
        String text() {
            return Base64.getUrlEncoder().withoutPadding().encodeToString((this.at + " " + this.id)
                    .getBytes(StandardCharsets.UTF_8));
        }
    }
}
