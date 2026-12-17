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
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes the stroke journal, table {@code document_stroke}.
 *
 * <p>Plain JDBC, as the content history: the journal is written in the transaction of each live edit and read in
 * pages, and needs nothing of an entity's lifecycle. The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class StrokeStore {

    /**
     * The columns in the order the row mapper reads them.
     */
    static final String COLUMNS = "id, project_id, document_id, stroke, user_id, kind, target, cell_count, min_x, "
            + "min_y, max_x, max_y, revision, first_revision, started_at, changed_at, " + Attribution.COLUMNS
            + ", suggestion_id";

    /**
     * Finds the row of a person's stroke on a document.
     */
    static final String FIND = "select " + COLUMNS + " from document_stroke where document_id = :document "
            + "and stroke = :stroke and user_id = :user and kind = :kind and target = :target and " + Attribution.SAME
            + " and suggestion_id is not distinct from :suggestion";

    /**
     * Inserts a row.
     */
    static final String INSERT = "insert into document_stroke (" + COLUMNS + ") values (:id, :project, :document, "
            + ":stroke, :user, :kind, :target, :count, :minX, :minY, :maxX, :maxY, :revision, :firstRevision, "
            + ":startedAt, :changedAt, " + Attribution.VALUES + ", :suggestion)";

    /**
     * Extends a row by a slice.
     */
    static final String EXTEND = "update document_stroke set cell_count = :count, min_x = :minX, min_y = :minY, "
            + "max_x = :maxX, max_y = :maxY, revision = :revision, changed_at = :changedAt where id = :id";

    /**
     * Reads a page, newest first.
     */
    static final String PAGE = "select " + COLUMNS + " from document_stroke where document_id = :document";

    /**
     * Narrows a page to the rows of one agent's connection.
     */
    static final String BY_AGENT = " and agent_connection_id = :byAgent";

    /**
     * Narrows a page to the rows before a cursor.
     */
    static final String BEFORE_CURSOR = " and (started_at < :beforeAt or (started_at = :beforeAt and id < :beforeId))";

    /**
     * Orders and bounds a page.
     */
    static final String NEWEST_FIRST = " order by started_at desc, id desc limit :limit";

    /**
     * Finds one row of a document.
     */
    static final String ONE = "select " + COLUMNS + " from document_stroke where id = :id and document_id = :document";

    /**
     * Deletes the rows older than a time.
     */
    static final String DELETE_OLDER = "delete from document_stroke where changed_at < :cutoff";

    /**
     * Reads a row.
     */
    private static final RowMapper<StrokeRow> ROW = StrokeStore::row;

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
    public StrokeStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Finds the row of a person's stroke on a document that did one kind of thing to one part kind and layer.
     *
     * @param documentId the document
     * @param stroke     the stroke id
     * @param userId      the person
     * @param attribution the agent acting for the person, or {@link Attribution#NONE}: only a row of the same
     *                    author is found
     * @param suggestionId the accepted suggestion the stroke writes, or {@code null}: only a row of the same
     *                     suggestion is found
     * @param kind        what the stroke did
     * @param target      the part kind and layer
     * @return the row, or empty if the stroke has none yet
     */
    @NotNull
    public Optional<StrokeRow> find(@NotNull final UUID documentId,
                                    @NotNull final String stroke,
                                    @NotNull final UUID userId,
                                    @NotNull final Attribution attribution,
                                    @Nullable final UUID suggestionId,
                                    @NotNull final String kind,
                                    @NotNull final String target) {
        return this.jdbc.query(FIND, attribution.bind(new MapSqlParameterSource()).addValue("document", documentId)
                .addValue("stroke", stroke).addValue("user", userId).addValue("kind", kind)
                .addValue("target", target).addValue("suggestion", suggestionId), ROW).stream().findFirst();
    }

    /**
     * Finds one row of a document.
     *
     * @param documentId the document
     * @param id         the row id
     * @return the row, or empty if the document has none with this id
     */
    @NotNull
    public Optional<StrokeRow> one(@NotNull final UUID documentId, @NotNull final UUID id) {
        return this.jdbc.query(ONE, new MapSqlParameterSource().addValue("document", documentId).addValue("id", id),
                ROW).stream().findFirst();
    }

    /**
     * Inserts a row.
     *
     * @param row the row
     */
    public void insert(@NotNull final StrokeRow row) {
        this.jdbc.update(INSERT, row.attribution().bind(new MapSqlParameterSource()).addValue("id", row.id())
                .addValue("project", row.projectId()).addValue("document", row.documentId())
                .addValue("stroke", row.stroke()).addValue("user", row.userId()).addValue("kind", row.kind())
                .addValue("target", row.target()).addValue("count", row.count()).addValue("minX", row.minX())
                .addValue("minY", row.minY()).addValue("maxX", row.maxX()).addValue("maxY", row.maxY())
                .addValue("revision", row.revision()).addValue("firstRevision", row.firstRevision())
                .addValue("startedAt", time(row.startedAt()))
                .addValue("changedAt", time(row.changedAt())).addValue("suggestion", row.suggestionId()));
    }

    /**
     * Writes a row's count, box, revision and time.
     *
     * @param row the row as it is now
     */
    public void extend(@NotNull final StrokeRow row) {
        this.jdbc.update(EXTEND, new MapSqlParameterSource().addValue("id", row.id()).addValue("count", row.count())
                .addValue("minX", row.minX()).addValue("minY", row.minY()).addValue("maxX", row.maxX())
                .addValue("maxY", row.maxY()).addValue("revision", row.revision())
                .addValue("changedAt", time(row.changedAt())));
    }

    /**
     * Reads a page of a document's strokes, newest first by the time they started, then by id; a slice that extends a
     * stroke never moves it.
     *
     * @param documentId the document
     * @param cursor     the last row of the previous page, or {@code null} for the first page
     * @param limit      the page size
     * @return the rows
     */
    @NotNull
    @Unmodifiable
    public List<StrokeRow> page(@NotNull final UUID documentId, @Nullable final StrokeRow cursor, final int limit) {
        return this.page(documentId, null, cursor, limit);
    }

    /**
     * Reads a page of a document's strokes, newest first, optionally only those of one agent's connection.
     *
     * @param documentId the document
     * @param agent      only the strokes of this connection, or {@code null} for strokes with or without an agent
     * @param cursor     the last row of the previous page, or {@code null} for the first page
     * @param limit      the page size
     * @return the rows
     */
    @NotNull
    @Unmodifiable
    public List<StrokeRow> page(@NotNull final UUID documentId,
                                @Nullable final UUID agent,
                                @Nullable final StrokeRow cursor,
                                final int limit) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource().addValue("document", documentId)
                .addValue("limit", limit);
        String sql = PAGE;
        if (agent != null) {
            sql += BY_AGENT;
            parameters.addValue("byAgent", agent);
        }
        sql = cursor == null ? sql : sql + BEFORE_CURSOR;
        if (cursor != null) {
            parameters.addValue("beforeAt", time(cursor.startedAt())).addValue("beforeId", cursor.id());
        }
        return List.copyOf(this.jdbc.query(sql + NEWEST_FIRST, parameters, ROW));
    }

    /**
     * Deletes the rows whose latest slice is older than a time.
     *
     * @param cutoff the time
     * @return the number of rows deleted
     */
    public int deleteOlderThan(@NotNull final Instant cutoff) {
        return this.jdbc.update(DELETE_OLDER, new MapSqlParameterSource("cutoff", time(cutoff)));
    }

    /**
     * Converts a time for a {@code timestamp with time zone} column.
     *
     * @param instant the time
     * @return the time in UTC
     */
    @NotNull
    private static OffsetDateTime time(@NotNull final Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    /**
     * Reads a row.
     *
     * @param result the result set on the row
     * @param number the row number
     * @return the row
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static StrokeRow row(@NotNull final ResultSet result, final int number) throws SQLException {
        return new StrokeRow(Objects.requireNonNull(result.getObject("id", UUID.class)),
                Objects.requireNonNull(result.getObject("project_id", UUID.class)),
                Objects.requireNonNull(result.getObject("document_id", UUID.class)),
                Objects.requireNonNull(result.getString("stroke")), result.getObject("user_id", UUID.class),
                Objects.requireNonNull(result.getString("kind")), Objects.requireNonNull(result.getString("target")),
                result.getInt("cell_count"), result.getLong("min_x"), result.getLong("min_y"),
                result.getLong("max_x"), result.getLong("max_y"), result.getLong("revision"),
                result.getLong("first_revision"),
                Objects.requireNonNull(result.getObject("started_at", OffsetDateTime.class)).toInstant(),
                Objects.requireNonNull(result.getObject("changed_at", OffsetDateTime.class)).toInstant(),
                Attribution.read(result), result.getObject("suggestion_id", UUID.class));
    }
}
