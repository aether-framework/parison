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

package de.splatgames.parison.server.content.comment.persistence;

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
 * Stores the comments on documents: the rows of {@code document_comment}.
 *
 * <p>A thread is its first comment and the replies to it. The first comment's {@code thread_id} is its own id; it alone
 * carries the anchor and the resolved state. Statements are plain SQL that run on PostgreSQL and on H2 in PostgreSQL
 * mode. The store applies no access rules; the service does.
 *
 * <p>The store is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class CommentStore {

    /**
     * The columns of a row, in the order {@link #MAPPER} reads them.
     */
    private static final String COLUMNS = "id, project_id, document_id, thread_id, author_id, body, anchor, images, "
            + "created_at, edited_at, deleted, resolved_at, resolved_by, " + Attribution.COLUMNS;

    /**
     * Orders the first comment of a thread before its replies. A reply may carry the time of its first comment, as
     * imports from tools that keep whole seconds do, and ids made in one millisecond are in no fixed order, so
     * neither the time nor the id tells which comment came first.
     */
    private static final String FIRST_FIRST = "case when id = thread_id then 0 else 1 end";

    /**
     * Reads a row.
     */
    @NotNull
    private static final RowMapper<Row> MAPPER = CommentStore::row;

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
    public CommentStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Adds a comment, with the agent acting for its author if there is one; the row's own attribution is not read.
     *
     * @param row the comment
     */
    public void insert(@NotNull final Row row) {
        this.jdbc.update("insert into document_comment (" + COLUMNS + ") values (:id, :project, :document, :thread, "
                + ":author, :body, :anchor, :images, :created, :edited, :deleted, :resolved, :resolvedBy, "
                + Attribution.VALUES + ")", Attribution.forPerson(row.authorId()).bind(new MapSqlParameterSource())
                        .addValue("id", row.id()).addValue("project", row.projectId())
                        .addValue("document", row.documentId()).addValue("thread", row.threadId())
                        .addValue("author", row.authorId()).addValue("body", row.body())
                        .addValue("anchor", row.anchor()).addValue("images", row.images())
                        .addValue("created", time(row.createdAt())).addValue("edited", time(row.editedAt()))
                        .addValue("deleted", row.deleted()).addValue("resolved", time(row.resolvedAt()))
                        .addValue("resolvedBy", row.resolvedBy()));
    }

    /**
     * Finds a comment of a document.
     *
     * @param documentId the document
     * @param id         the comment
     * @return the comment, or empty if the document has no such comment
     */
    @NotNull
    public Optional<Row> find(@NotNull final UUID documentId, @NotNull final UUID id) {
        return this.jdbc.query("select " + COLUMNS + " from document_comment where document_id = :document and id = "
                + ":id", new MapSqlParameterSource("document", documentId).addValue("id", id), MAPPER).stream()
                .findFirst();
    }

    /**
     * Finds the first comment of a thread and locks it until the transaction ends, so replies, deletions and changes
     * of the state of one thread happen one after another.
     *
     * @param documentId the document
     * @param threadId   the thread
     * @return the first comment, or empty if the document has no such thread
     */
    @NotNull
    public Optional<Row> lockThread(@NotNull final UUID documentId, @NotNull final UUID threadId) {
        return this.jdbc.query("select " + COLUMNS + " from document_comment where document_id = :document and id = "
                + ":id and thread_id = :id for update", new MapSqlParameterSource("document", documentId)
                .addValue("id", threadId), MAPPER).stream().findFirst();
    }

    /**
     * Lists the comments of one thread.
     *
     * @param documentId the document
     * @param threadId   the thread
     * @return the comments, the first one first and the replies in the order they were written
     */
    @NotNull
    @Unmodifiable
    public List<Row> thread(@NotNull final UUID documentId, @NotNull final UUID threadId) {
        return List.copyOf(this.jdbc.query("select " + COLUMNS + " from document_comment where document_id = "
                + ":document and thread_id = :thread order by " + FIRST_FIRST + ", created_at, id",
                new MapSqlParameterSource("document", documentId).addValue("thread", threadId), MAPPER));
    }

    /**
     * Lists the comments of a document.
     *
     * @param documentId the document
     * @return the comments, ordered by thread and in each thread the first one first
     */
    @NotNull
    @Unmodifiable
    public List<Row> ofDocument(@NotNull final UUID documentId) {
        return List.copyOf(this.jdbc.query("select " + COLUMNS + " from document_comment where document_id = "
                + ":document order by thread_id, " + FIRST_FIRST + ", created_at, id", new MapSqlParameterSource(
                "document", documentId), MAPPER));
    }

    /**
     * Counts the open and the resolved threads of every document of a project that has any.
     *
     * @param projectId the project
     * @return the counts, one per document with threads, ordered by document id
     */
    @NotNull
    @Unmodifiable
    public List<Count> counts(@NotNull final UUID projectId) {
        return List.copyOf(this.jdbc.query("select document_id, sum(case when resolved_at is null then 1 else 0 end), "
                + "sum(case when resolved_at is null then 0 else 1 end) from document_comment where project_id = "
                + ":project and id = thread_id group by document_id order by document_id",
                new MapSqlParameterSource("project", projectId), (result, number) -> new Count(
                        Objects.requireNonNull(result.getObject(1, UUID.class)), result.getLong(2),
                        result.getLong(3))));
    }

    /**
     * Locks the row of a document until the transaction ends, so the changes that add comments to one document and
     * check its room for them run one after another.
     *
     * @param documentId the document
     * @return whether the document exists
     */
    public boolean lockDocument(@NotNull final UUID documentId) {
        return !this.jdbc.queryForList("select id from document where id = :document for update",
                new MapSqlParameterSource("document", documentId), UUID.class).isEmpty();
    }

    /**
     * Measures what a document's comments take: how many there are and how much text they hold.
     *
     * @param documentId the document
     * @return the number of comments, deleted first comments included, and the characters of their texts and anchors
     */
    @NotNull
    public Room room(@NotNull final UUID documentId) {
        final Room room = this.jdbc.queryForObject("select count(*), coalesce(sum(length(body) + coalesce("
                + "length(anchor), 0)), 0) from document_comment where document_id = :document",
                new MapSqlParameterSource("document", documentId), (result, number) -> new Room(result.getLong(1),
                        result.getLong(2)));
        return room == null ? new Room(0, 0) : room;
    }

    /**
     * Counts the replies of a thread.
     *
     * @param documentId the document
     * @param threadId   the thread
     * @return the number of comments of the thread but its first
     */
    public int replies(@NotNull final UUID documentId, @NotNull final UUID threadId) {
        final Integer count = this.jdbc.queryForObject("select count(*) from document_comment where document_id = "
                + ":document and thread_id = :thread and id <> :thread", new MapSqlParameterSource("document",
                documentId).addValue("thread", threadId), Integer.class);
        return count == null ? 0 : count;
    }

    /**
     * Changes what a comment says, and records the agent acting for its author now, or none: the agent columns name
     * who wrote the text as it stands.
     *
     * @param id       the comment
     * @param body     the new text
     * @param images   the new images, as JSON
     * @param editedAt when
     */
    public void edit(@NotNull final UUID id,
                     @NotNull final String body,
                     @NotNull final String images,
                     @NotNull final Instant editedAt) {
        final UUID author = this.jdbc.query("select author_id from document_comment where id = :id",
                new MapSqlParameterSource("id", id), (result, number) -> result.getObject(1, UUID.class)).stream()
                .filter(Objects::nonNull).findFirst().orElse(null);
        this.jdbc.update("update document_comment set body = :body, images = :images, edited_at = :edited, "
                + Attribution.ASSIGN + " where id = :id", Attribution.forPerson(author).bind(
                new MapSqlParameterSource("id", id))
                .addValue("body", body).addValue("images", images).addValue("edited", time(editedAt)));
    }

    /**
     * Sets the resolved state of a thread.
     *
     * @param threadId   the thread
     * @param resolvedAt when it was resolved, or {@code null} to reopen it
     * @param resolvedBy who resolved it, or {@code null} to reopen it
     * @param connection the agent connection that resolved it for {@code resolvedBy}, or {@code null} when the
     *                   person resolved it themselves or it is reopened
     */
    public void resolve(@NotNull final UUID threadId,
                        @Nullable final Instant resolvedAt,
                        @Nullable final UUID resolvedBy,
                        @Nullable final UUID connection) {
        this.jdbc.update("update document_comment set resolved_at = :resolved, resolved_by = :by, "
                        + "resolved_connection = :connection where id = :id",
                new MapSqlParameterSource("id", threadId).addValue("resolved", time(resolvedAt))
                        .addValue("by", resolvedBy).addValue("connection", connection));
    }

    /**
     * Returns the agent connection that resolved a thread.
     *
     * @param threadId the thread
     * @return the connection, or empty if the thread is open, a person resolved it, or it does not exist
     */
    @NotNull
    public Optional<UUID> resolvedBy(@NotNull final UUID threadId) {
        return this.jdbc.query("select resolved_connection from document_comment where id = :id",
                new MapSqlParameterSource("id", threadId), (result, number) ->
                        result.getObject("resolved_connection", UUID.class)).stream()
                .filter(Objects::nonNull).findFirst();
    }

    /**
     * Keeps the first comment of a thread as deleted: its text and images go, the thread stays.
     *
     * @param id the first comment
     */
    public void markDeleted(@NotNull final UUID id) {
        this.jdbc.update("update document_comment set deleted = true, body = '', images = '[]' where id = :id",
                new MapSqlParameterSource("id", id));
    }

    /**
     * Removes a comment.
     *
     * @param id the comment
     */
    public void delete(@NotNull final UUID id) {
        this.jdbc.update("delete from document_comment where id = :id", new MapSqlParameterSource("id", id));
    }

    /**
     * Removes the first comment of a thread, kept as deleted, once its last reply is gone.
     *
     * @param threadId the thread
     */
    public void deleteThread(@NotNull final UUID threadId) {
        this.jdbc.update("delete from document_comment where thread_id = :thread", new MapSqlParameterSource("thread",
                threadId));
    }

    /**
     * Reads a row.
     *
     * @param result the result set at the row
     * @param number the row's number
     * @return the row
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Row row(@NotNull final ResultSet result, final int number) throws SQLException {
        return new Row(result.getObject(1, UUID.class), result.getObject(2, UUID.class),
                result.getObject(3, UUID.class), result.getObject(4, UUID.class), result.getObject(5, UUID.class),
                Objects.requireNonNull(result.getString(6)), result.getString(7),
                Objects.requireNonNull(result.getString(8)), instant(result.getObject(9, OffsetDateTime.class)),
                instantOrNull(result.getObject(10, OffsetDateTime.class)), result.getBoolean(11),
                instantOrNull(result.getObject(12, OffsetDateTime.class)), result.getObject(13, UUID.class),
                Attribution.read(result));
    }

    /**
     * Turns a stored time into an instant.
     *
     * @param time the time
     * @return the instant
     */
    @NotNull
    private static Instant instant(@Nullable final OffsetDateTime time) {
        return Objects.requireNonNull(time, "time").toInstant();
    }

    /**
     * Turns a stored time that may be missing into an instant.
     *
     * @param time the time, or {@code null}
     * @return the instant, or {@code null}
     */
    @Nullable
    private static Instant instantOrNull(@Nullable final OffsetDateTime time) {
        return time == null ? null : time.toInstant();
    }

    /**
     * Turns an instant into the time the database stores.
     *
     * @param instant the instant, or {@code null}
     * @return the time in UTC, or {@code null}
     */
    @Nullable
    private static OffsetDateTime time(@Nullable final Instant instant) {
        return instant == null ? null : OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    /**
     * How many threads of one document are open and resolved.
     *
     * @param documentId the document
     * @param open       its open threads
     * @param resolved   its resolved threads
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Count(@NotNull UUID documentId, long open, long resolved) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code documentId} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Count {
            Objects.requireNonNull(documentId, "documentId");
        }
    }

    /**
     * What the comments of a document take.
     *
     * @param comments   how many comments there are, deleted first comments included
     * @param characters the characters of their texts and anchors together
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Room(long comments, long characters) {
    }

    /**
     * One comment as stored.
     *
     * @param id         the comment's id
     * @param projectId  the project
     * @param documentId the document it is on
     * @param threadId   its thread: its own id for the first comment of a thread
     * @param authorId   who wrote it, or {@code null} once the account is gone
     * @param body       what it says; empty for a first comment kept as deleted
     * @param anchor     where in the document it points, the module's payload as JSON; {@code null} for the whole
     *                   document and for every reply
     * @param images     the files it shows, as a JSON array of file references
     * @param createdAt  when it was written
     * @param editedAt   when its author last changed it, or {@code null}
     * @param deleted    whether it is a first comment kept as deleted while replies remain
     * @param resolvedAt when its thread was resolved, or {@code null} while it is open; only on a first comment
     * @param resolvedBy  who resolved it, or {@code null}
     * @param attribution the agent that wrote it for its author, or {@link Attribution#NONE}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Row(@NotNull UUID id,
                      @NotNull UUID projectId,
                      @NotNull UUID documentId,
                      @NotNull UUID threadId,
                      @Nullable UUID authorId,
                      @NotNull String body,
                      @Nullable String anchor,
                      @NotNull String images,
                      @NotNull Instant createdAt,
                      @Nullable Instant editedAt,
                      boolean deleted,
                      @Nullable Instant resolvedAt,
                      @Nullable UUID resolvedBy,
                      @NotNull Attribution attribution) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code attribution} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Row {
            Objects.requireNonNull(attribution, "attribution");
        }

        /**
         * Creates a comment row that names no agent.
         *
         * @param id         the comment's id
         * @param projectId  the project
         * @param documentId the document it is on
         * @param threadId   its thread: its own id for the first comment of a thread
         * @param authorId   who wrote it, or {@code null} once the account is gone
         * @param body       what it says
         * @param anchor     where in the document it points, or {@code null}
         * @param images     the files it shows, as a JSON array of file references
         * @param createdAt  when it was written
         * @param editedAt   when its author last changed it, or {@code null}
         * @param deleted    whether it is a first comment kept as deleted while replies remain
         * @param resolvedAt when its thread was resolved, or {@code null}
         * @param resolvedBy who resolved it, or {@code null}
         */
        public Row(@NotNull final UUID id,
                   @NotNull final UUID projectId,
                   @NotNull final UUID documentId,
                   @NotNull final UUID threadId,
                   @Nullable final UUID authorId,
                   @NotNull final String body,
                   @Nullable final String anchor,
                   @NotNull final String images,
                   @NotNull final Instant createdAt,
                   @Nullable final Instant editedAt,
                   final boolean deleted,
                   @Nullable final Instant resolvedAt,
                   @Nullable final UUID resolvedBy) {
            this(id, projectId, documentId, threadId, authorId, body, anchor, images, createdAt, editedAt, deleted,
                    resolvedAt, resolvedBy, Attribution.NONE);
        }

        /**
         * Tells whether the comment starts its thread.
         *
         * @return {@code true} for the first comment of a thread
         */
        public boolean first() {
            return this.id.equals(this.threadId);
        }
    }
}
