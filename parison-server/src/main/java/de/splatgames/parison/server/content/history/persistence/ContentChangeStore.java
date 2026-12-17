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
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.history.service.ContentPaths;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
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
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes the rows of the content history, table {@code content_change}.
 *
 * <h2>Why plain SQL</h2>
 * A save writes one row per changed property and an import thousands, so rows are inserted in JDBC batches rather
 * than one entity at a time; and the queries are fixed text, so the tests can ask the database for the plan of
 * exactly the statement the server runs and check that it reads an index.
 *
 * <h2>Indexes and ordering</h2>
 * Pages of the whole document can read {@code ix_content_change_document_time} in time order and stop at the limit.
 * Pages and latest changes under a path read one range of {@code ix_content_change_document_path}, from the prefix
 * to {@link ContentPaths#upperBound}; the condition {@code path = :prefix or path >= :floor} then drops siblings such
 * as {@code /a-b} under {@code /a} that sort inside the range. The range is correct because PostgreSQL stores the
 * column in the {@code C} collation and H2 compares text by character, so the order is that of bytes or characters,
 * never a language's collation. Newest first means by time, then by id, both descending.
 *
 * <p>Every method runs in the caller's transaction; JDBC joins the JPA transaction of the save. The store is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContentChangeRow
 */
@Repository
public class ContentChangeStore {

    /**
     * The columns of a row, in the order {@link #ROW} reads them.
     */
    static final String COLUMNS = "id, project_id, document_id, revision, data_version, path, old_value, old_size, "
            + "new_value, new_size, user_id, changed_at, kind, " + Attribution.COLUMNS + ", suggestion_id";

    /**
     * The condition that keeps the rows at or below {@code :prefix}, served by one range of the path index.
     */
    static final String UNDER_PREFIX = " and path >= :prefix and path < :upper and (path = :prefix or path >= :floor)";

    /**
     * The condition that keeps the rows older than the cursor row.
     */
    static final String BEFORE_CURSOR = " and (changed_at < :beforeAt or (changed_at = :beforeAt and id < :beforeId))";

    /**
     * The condition that keeps the rows of one person.
     */
    static final String BY_USER = " and user_id = :byUser";

    /**
     * Keeps the rows one agent's connection wrote.
     */
    static final String BY_AGENT = " and agent_connection_id = :byAgent";

    /**
     * The condition that keeps the rows strictly after a time.
     */
    static final String AFTER_SINCE = " and changed_at > :since";

    /**
     * The condition that keeps the rows at or before a time.
     */
    static final String UNTIL = " and changed_at <= :until";

    /**
     * The order of every page: newest first.
     */
    static final String NEWEST_FIRST = " order by changed_at desc, id desc limit :limit";

    /**
     * A page of the whole document.
     */
    static final String PAGE = "select " + COLUMNS + " from content_change where document_id = :document";

    /**
     * The latest row of each path under a prefix.
     */
    static final String LATEST = "select path, user_id, changed_at, " + Attribution.COLUMNS + " from (select path, "
            + "user_id, changed_at, " + Attribution.COLUMNS + ", "
            + "row_number() over (partition by path order by changed_at desc, id desc) as place from content_change "
            + "where document_id = :document" + UNDER_PREFIX + ") ranked where place = 1";

    /**
     * The rows of some paths since a time, newest first per path; the candidates for merging a save.
     */
    static final String RECENT = "select " + COLUMNS + " from content_change where document_id = :document "
            + "and path in (:paths) and changed_at >= :since order by path, changed_at desc, id desc";

    /**
     * The id of a document's row that began last, of those since a time that another connection, or the person
     * without one, wrote.
     */
    static final String NEWEST_OF_OTHERS = "select id from content_change where document_id = :document and "
            + "changed_at >= :since and agent_connection_id is distinct from :agentConnection order by id desc "
            + "fetch first 1 rows only";

    /**
     * The changes of a project after a time by people other than one, counted per document and person; read through
     * {@code ix_content_change_project_time}.
     */
    static final String CHANGED_SINCE = "select document_id, user_id, count(distinct path) as paths, "
            + "max(changed_at) as latest from content_change where project_id = :project and changed_at > :since "
            + "and (user_id is null or user_id <> :except) group by document_id, user_id "
            + "order by max(changed_at) desc, document_id, user_id";

    /**
     * The properties of a document one person changed after a time, each with its latest change.
     */
    static final String PATHS_SINCE = "select path, max(changed_at) as latest from content_change "
            + "where document_id = :document and changed_at > :since and user_id = :user group by path";

    /**
     * The properties of a document accounts deleted since changed after a time, each with its latest change.
     */
    static final String PATHS_SINCE_GONE = "select path, max(changed_at) as latest from content_change "
            + "where document_id = :document and changed_at > :since and user_id is null group by path";

    /**
     * One row of a document.
     */
    static final String ONE = "select " + COLUMNS + " from content_change where id = :id and document_id = :document";

    /**
     * Adds a row.
     */
    static final String INSERT = "insert into content_change (" + COLUMNS + ") values (:id, :project, :document, "
            + ":revision, :dataVersion, :path, :oldValue, :oldSize, :newValue, :newSize, :user, :changedAt, :kind, "
            + Attribution.VALUES + ", :suggestion)";

    /**
     * Moves a row's new value and time forward.
     */
    static final String CONTINUE = "update content_change set new_value = :newValue, new_size = :newSize, "
            + "revision = :revision, changed_at = :changedAt where id = :id";

    /**
     * Removes a row.
     */
    static final String DELETE = "delete from content_change where id = :id";

    /**
     * Counts the changed properties of a project after a time per document and person, leaving out one person.
     *
     * <p>A property counts once however often it changed. Changes of an account that was deleted since are one
     * group per document with no person.
     *
     * @param projectId the project
     * @param since     only changes strictly after this time
     * @param except    the person whose changes are left out, normally the one asking
     * @return one entry per document and person, the most recently changed first
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Changed> changedSince(@NotNull final UUID projectId,
                                      @NotNull final Instant since,
                                      @NotNull final UUID except) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(since, "since");
        Objects.requireNonNull(except, "except");
        return List.copyOf(this.jdbc.query(CHANGED_SINCE, new MapSqlParameterSource().addValue("project", projectId)
                .addValue("since", time(since)).addValue("except", except), (result, number) -> new Changed(
                Objects.requireNonNull(result.getObject("document_id", UUID.class)),
                result.getObject("user_id", UUID.class), result.getInt("paths"), instant(result, "latest"))));
    }

    /**
     * Lists the properties of a document one person changed after a time, each once with its latest change; the
     * detail behind one entry of {@link #changedSince(UUID, Instant, UUID)}.
     *
     * @param documentId the document
     * @param userId     the person, or {@code null} for the changes of accounts deleted since
     * @param since      only changes strictly after this time
     * @return the changed properties, in no particular order
     * @throws NullPointerException if {@code documentId} or {@code since} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ChangedPath> pathsSince(@NotNull final UUID documentId,
                                        @Nullable final UUID userId,
                                        @NotNull final Instant since) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(since, "since");
        final MapSqlParameterSource parameters = new MapSqlParameterSource().addValue("document", documentId)
                .addValue("since", time(since));
        if (userId != null) {
            parameters.addValue("user", userId);
        }
        return List.copyOf(this.jdbc.query(userId != null ? PATHS_SINCE : PATHS_SINCE_GONE, parameters,
                (result, number) -> new ChangedPath(Objects.requireNonNull(result.getString("path")),
                        instant(result, "latest"))));
    }

    /**
     * Removes the rows older than a time.
     */
    static final String DELETE_OLDER = "delete from content_change where changed_at < :cutoff";

    /**
     * Removes every row beyond the newest {@code :max} of its document and path.
     */
    static final String DELETE_BEYOND = "delete from content_change where id in (select id from (select id, "
            + "row_number() over (partition by document_id, path order by changed_at desc, id desc) as place "
            + "from content_change) ranked where place > :max)";

    /**
     * How many paths one query of {@link #RECENT} names at most, to keep the statement small.
     */
    static final int PATHS_PER_QUERY = 500;

    /**
     * Reads a row.
     */
    private static final RowMapper<ContentChangeRow> ROW = ContentChangeStore::row;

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
    public ContentChangeStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Adds rows in one batch.
     *
     * @param rows the rows
     * @throws NullPointerException if {@code rows} is {@code null}
     */
    public void insert(@NotNull final Collection<ContentChangeRow> rows) {
        Objects.requireNonNull(rows, "rows");
        if (rows.isEmpty()) {
            return;
        }
        final SqlParameterSource[] batch = new SqlParameterSource[rows.size()];
        int index = 0;
        for (final ContentChangeRow row : rows) {
            batch[index++] = row.attribution().bind(new MapSqlParameterSource()).addValue("id", row.id())
                    .addValue("project", row.projectId()).addValue("document", row.documentId())
                    .addValue("revision", row.revision()).addValue("dataVersion", row.dataVersion())
                    .addValue("path", row.path()).addValue("oldValue", row.oldValue())
                    .addValue("oldSize", row.oldSize()).addValue("newValue", row.newValue())
                    .addValue("newSize", row.newSize()).addValue("user", row.userId())
                    .addValue("changedAt", time(row.changedAt())).addValue("kind", row.kind().label())
                    .addValue("suggestion", row.suggestionId());
        }
        this.jdbc.batchUpdate(INSERT, batch);
    }

    /**
     * Returns the rows of some paths of a document at or after a time, the candidates a save may continue.
     *
     * @param documentId the document
     * @param paths      the paths
     * @param since      the earliest time
     * @return the rows ordered by path, then newest first
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<ContentChangeRow> recent(@NotNull final UUID documentId,
                                         @NotNull final Collection<String> paths,
                                         @NotNull final Instant since) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(paths, "paths");
        Objects.requireNonNull(since, "since");
        final List<String> all = List.copyOf(paths);
        final List<ContentChangeRow> rows = new ArrayList<>();
        for (int start = 0; start < all.size(); start += PATHS_PER_QUERY) {
            rows.addAll(this.jdbc.query(RECENT, new MapSqlParameterSource().addValue("document", documentId)
                    .addValue("paths", all.subList(start, Math.min(all.size(), start + PATHS_PER_QUERY)))
                    .addValue("since", time(since)), ROW));
        }
        return List.copyOf(rows);
    }

    /**
     * Finds the row of a document that began last of those another writer stored: an agent's for a person, anyone's
     * but its own connection's for an agent.
     *
     * @param documentId  the document
     * @param attribution the agent acting in the save that asks, or {@link Attribution#NONE}
     * @param since       the earliest time of the row's latest save
     * @return the row's id, which orders rows by when they began; empty if there is none
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<UUID> newestOfOthers(@NotNull final UUID documentId,
                                         @NotNull final Attribution attribution,
                                         @NotNull final Instant since) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(attribution, "attribution");
        Objects.requireNonNull(since, "since");
        return this.jdbc.queryForList(NEWEST_OF_OTHERS, attribution.bind(new MapSqlParameterSource("document",
                documentId).addValue("since", time(since))), UUID.class).stream().findFirst();
    }

    /**
     * Moves a row's new value and time forward, for a save that continues it.
     *
     * @param id        the row
     * @param newValue  the new JSON text, or {@code null} if absent or omitted
     * @param newSize   the UTF-8 length of an omitted new value, or {@code null}
     * @param revision  the document's version after the save
     * @param changedAt the time of the save
     * @throws NullPointerException if {@code id} or {@code changedAt} is {@code null}
     */
    public void continueRow(@NotNull final UUID id,
                            @Nullable final String newValue,
                            @Nullable final Integer newSize,
                            final long revision,
                            @NotNull final Instant changedAt) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(changedAt, "changedAt");
        this.jdbc.update(CONTINUE, new MapSqlParameterSource().addValue("id", id).addValue("newValue", newValue)
                .addValue("newSize", newSize).addValue("revision", revision).addValue("changedAt", time(changedAt)));
    }

    /**
     * Removes a row.
     *
     * @param id the row
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public void delete(@NotNull final UUID id) {
        Objects.requireNonNull(id, "id");
        this.jdbc.update(DELETE, new MapSqlParameterSource("id", id));
    }

    /**
     * Returns one row of a document.
     *
     * @param documentId the document
     * @param id         the row
     * @return the row; empty if the document has no such row
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<ContentChangeRow> find(@NotNull final UUID documentId, @NotNull final UUID id) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(id, "id");
        return this.jdbc.query(ONE, new MapSqlParameterSource().addValue("id", id).addValue("document", documentId),
                ROW).stream().findFirst();
    }

    /**
     * Returns the newest row of one path of a document.
     *
     * @param documentId the document
     * @param path       the path, exactly; rows below it do not count
     * @return the row; empty if the path has no row, for example because it was never changed or was pruned
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public Optional<ContentChangeRow> newestAt(@NotNull final UUID documentId, @NotNull final String path) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(path, "path");
        return this.jdbc.query("select " + COLUMNS + " from content_change where document_id = :document and path = "
                + ":path order by changed_at desc, id desc fetch first 1 rows only", new MapSqlParameterSource()
                .addValue("document", documentId).addValue("path", path), ROW).stream().findFirst();
    }

    /**
     * Returns a page of a document's rows, newest first.
     *
     * @param documentId the document
     * @param prefix     only rows at or below this path, or {@code null} for every row
     * @param filter     only rows of this person and time range; {@link Filter#NONE} for every row
     * @param cursor     only rows older than this row, or {@code null} for the first page
     * @param limit      the most rows to return
     * @return the rows, newest first
     * @throws NullPointerException     if {@code documentId} or {@code filter} is {@code null}
     * @throws IllegalArgumentException if {@code limit} is not positive
     */
    @NotNull
    @Unmodifiable
    public List<ContentChangeRow> page(@NotNull final UUID documentId,
                                       @Nullable final String prefix,
                                       @NotNull final Filter filter,
                                       @Nullable final ContentChangeRow cursor,
                                       final int limit) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(filter, "filter");
        if (limit < 1) {
            throw new IllegalArgumentException("A page has at least one row; the limit is " + limit);
        }
        final MapSqlParameterSource parameters = new MapSqlParameterSource().addValue("document", documentId)
                .addValue("limit", limit);
        return List.copyOf(this.jdbc.query(pageSql(prefix, filter, cursor, parameters), parameters, ROW));
    }

    /**
     * Writes the statement of an unfiltered page and adds its parameters.
     *
     * @param prefix     only rows at or below this path, or {@code null} for every row
     * @param cursor     only rows older than this row, or {@code null} for the first page
     * @param parameters the parameters to add to
     * @return the statement
     */
    @NotNull
    static String pageSql(@Nullable final String prefix,
                          @Nullable final ContentChangeRow cursor,
                          @NotNull final MapSqlParameterSource parameters) {
        return pageSql(prefix, Filter.NONE, cursor, parameters);
    }

    /**
     * Writes the statement of a page and adds its parameters.
     *
     * <p>The person and the times are conditions of the statement, so a page holds {@code limit} matching rows
     * whenever that many exist, and the cursor pages through the matching rows only.
     *
     * @param prefix     only rows at or below this path, or {@code null} for every row
     * @param filter     only rows of this person and time range
     * @param cursor     only rows older than this row, or {@code null} for the first page
     * @param parameters the parameters to add to
     * @return the statement
     */
    @NotNull
    static String pageSql(@Nullable final String prefix,
                          @NotNull final Filter filter,
                          @Nullable final ContentChangeRow cursor,
                          @NotNull final MapSqlParameterSource parameters) {
        final StringBuilder sql = new StringBuilder(PAGE);
        if (prefix != null) {
            sql.append(UNDER_PREFIX);
            under(prefix, parameters);
        }
        if (filter.userId() != null) {
            sql.append(BY_USER);
            parameters.addValue("byUser", filter.userId());
        }
        if (filter.agentId() != null) {
            sql.append(BY_AGENT);
            parameters.addValue("byAgent", filter.agentId());
        }
        if (filter.since() != null) {
            sql.append(AFTER_SINCE);
            parameters.addValue("since", time(filter.since()));
        }
        if (filter.until() != null) {
            sql.append(UNTIL);
            parameters.addValue("until", time(filter.until()));
        }
        if (cursor != null) {
            sql.append(BEFORE_CURSOR);
            parameters.addValue("beforeAt", time(cursor.changedAt())).addValue("beforeId", cursor.id());
        }
        return sql.append(NEWEST_FIRST).toString();
    }

    /**
     * Returns the latest row of each path at or below a prefix.
     *
     * @param documentId the document
     * @param prefix     the prefix; {@link ContentPaths#ROOT} for every path
     * @return the latest change of each path, in no particular order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Latest> latest(@NotNull final UUID documentId, @NotNull final String prefix) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(prefix, "prefix");
        final MapSqlParameterSource parameters = new MapSqlParameterSource("document", documentId);
        under(prefix, parameters);
        return List.copyOf(this.jdbc.query(LATEST, parameters, (result, number) -> new Latest(
                Objects.requireNonNull(result.getString("path")), result.getObject("user_id", UUID.class),
                instant(result, "changed_at"), Attribution.read(result))));
    }

    /**
     * Removes the rows older than a time.
     *
     * @param cutoff the oldest time to keep
     * @return the number of rows removed
     * @throws NullPointerException if {@code cutoff} is {@code null}
     */
    public int deleteOlderThan(@NotNull final Instant cutoff) {
        Objects.requireNonNull(cutoff, "cutoff");
        return this.jdbc.update(DELETE_OLDER, new MapSqlParameterSource("cutoff", time(cutoff)));
    }

    /**
     * Removes every row beyond the newest ones of its document and path.
     *
     * @param maxPerPath how many rows to keep per document and path
     * @return the number of rows removed
     * @throws IllegalArgumentException if {@code maxPerPath} is not positive
     */
    public int deleteBeyond(final int maxPerPath) {
        if (maxPerPath < 1) {
            throw new IllegalArgumentException("At least one row per path is kept; the maximum is " + maxPerPath);
        }
        return this.jdbc.update(DELETE_BEYOND, new MapSqlParameterSource("max", maxPerPath));
    }

    /**
     * Adds the parameters of {@link #UNDER_PREFIX}.
     *
     * @param prefix     the prefix
     * @param parameters the parameters to add to
     */
    private static void under(@NotNull final String prefix, @NotNull final MapSqlParameterSource parameters) {
        parameters.addValue("prefix", prefix).addValue("upper", ContentPaths.upperBound(prefix))
                .addValue("floor", ContentPaths.childFloor(prefix));
    }

    /**
     * Converts a time to the type both databases bind to {@code timestamp with time zone}.
     *
     * @param instant the time
     * @return the time at offset zero
     */
    @NotNull
    private static OffsetDateTime time(@NotNull final Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    /**
     * Reads a {@code timestamp with time zone} column.
     *
     * @param result the result set
     * @param column the column
     * @return the time
     * @throws SQLException if the column cannot be read
     */
    @NotNull
    private static Instant instant(@NotNull final ResultSet result, @NotNull final String column)
            throws SQLException {
        return Objects.requireNonNull(result.getObject(column, OffsetDateTime.class), column).toInstant();
    }

    /**
     * Reads a row.
     *
     * @param result the result set at the row
     * @param number the row number
     * @return the row
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static ContentChangeRow row(@NotNull final ResultSet result, final int number) throws SQLException {
        return new ContentChangeRow(Objects.requireNonNull(result.getObject("id", UUID.class)),
                Objects.requireNonNull(result.getObject("project_id", UUID.class)),
                Objects.requireNonNull(result.getObject("document_id", UUID.class)), result.getLong("revision"),
                result.getInt("data_version"), Objects.requireNonNull(result.getString("path")),
                result.getString("old_value"), result.getObject("old_size", Integer.class),
                result.getString("new_value"), result.getObject("new_size", Integer.class),
                result.getObject("user_id", UUID.class), instant(result, "changed_at"),
                ContentChangeKind.ofStored(Objects.requireNonNull(result.getString("kind"))),
                Attribution.read(result), result.getObject("suggestion_id", UUID.class));
    }

    /**
     * The latest change of one path.
     *
     * @param path      the path
     * @param userId    the person who changed it, or {@code null} after the account was deleted
     * @param changedAt   when it changed
     * @param attribution the agent that changed it for the person, or {@link Attribution#NONE}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Latest(@NotNull String path,
                         @Nullable UUID userId,
                         @NotNull Instant changedAt,
                         @NotNull Attribution attribution) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code path} or {@code changedAt} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Latest {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(changedAt, "changedAt");
            Objects.requireNonNull(attribution, "attribution");
        }
    }

    /**
     * What one person changed in one document after a time.
     *
     * @param documentId the document
     * @param userId     the person, or {@code null} for accounts deleted since
     * @param paths      how many different properties changed
     * @param latestAt   when the latest of the changes happened
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Changed(@NotNull UUID documentId, @Nullable UUID userId, int paths, @NotNull Instant latestAt) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code documentId} or {@code latestAt} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Changed {
            Objects.requireNonNull(documentId, "documentId");
            Objects.requireNonNull(latestAt, "latestAt");
        }
    }

    /**
     * One property one person changed after a time.
     *
     * @param path     the property's normalized path
     * @param latestAt when its latest change happened
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ChangedPath(@NotNull String path, @NotNull Instant latestAt) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ChangedPath {
            Objects.requireNonNull(path, "path");
            Objects.requireNonNull(latestAt, "latestAt");
        }
    }

    /**
     * Which rows of a page to keep besides the path: one person's, one agent's, and those in a time range.
     *
     * @param userId  the person whose rows to keep, or {@code null} for everyone's
     * @param agentId the connection whose rows to keep, or {@code null} for rows with or without an agent
     * @param since   keep only rows strictly after this time, or {@code null} for no lower bound
     * @param until   keep only rows at or before this time, or {@code null} for no upper bound
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Filter(@Nullable UUID userId, @Nullable UUID agentId, @Nullable Instant since,
                         @Nullable Instant until) {

        /**
         * Keeps every row.
         */
        @NotNull
        public static final Filter NONE = new Filter(null, null, null, null);

        /**
         * Creates a filter that keeps rows with or without an agent.
         *
         * @param userId the person whose rows to keep, or {@code null} for everyone's
         * @param since  keep only rows strictly after this time, or {@code null} for no lower bound
         * @param until  keep only rows at or before this time, or {@code null} for no upper bound
         */
        public Filter(@Nullable final UUID userId, @Nullable final Instant since, @Nullable final Instant until) {
            this(userId, null, since, until);
        }
    }
}
