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

package de.splatgames.parison.server.content.history.revert;

import de.splatgames.parison.server.common.actor.Attribution;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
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
import org.springframework.stereotype.Component;

/**
 * Reads what an agent did to documents as a whole, and what the trash and the folders hold, from the project's
 * activity ({@code document_change}), the trash ({@code trashed_document}, {@code folder_deletion}) and the folders.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
class StepSources {

    /**
     * The kinds of activity that act on a document as a whole; a document made with content is recorded as
     * {@code IMPORTED}.
     */
    @NotNull
    static final List<String> KINDS = List.of("CREATED", "IMPORTED", "DELETED", "RENAMED", "MOVED");

    /**
     * The columns of an activity row.
     */
    private static final String ROW = "id, document_id, project_id, document_name, kind, previous_name, "
            + "from_folder_id, to_folder_id, user_id, changed_at, " + Attribution.COLUMNS;

    /**
     * The documents an agent created, deleted, renamed or moved since a time.
     */
    private static final String DOCUMENTS = "select distinct document_id from document_change where "
            + "agent_connection_id = :connection and user_id = :person and changed_at >= :since and subject = "
            + "'DOCUMENT' and kind in (:kinds)";

    /**
     * Every activity row of a document, oldest first.
     */
    private static final String ROWS = "select " + ROW + " from document_change where document_id = :document and "
            + "subject = 'DOCUMENT' order by changed_at, id";

    /**
     * Everything written to a document since a time: its content, its parts and its activity, newest first.
     */
    private static final String WRITES = "select user_id, changed_at, " + Attribution.COLUMNS + " from (select "
            + "user_id, changed_at, " + Attribution.COLUMNS + " from content_change where document_id = :document and "
            + "changed_at >= :since union all select user_id, changed_at, " + Attribution.COLUMNS + " from "
            + "document_part_revision where document_id = :document and changed_at >= :since union all select user_id, "
            + "changed_at, " + Attribution.COLUMNS + " from document_change where document_id = :document and "
            + "changed_at >= :since) t order by changed_at desc";

    /**
     * The deletions in the trash that hold a document, newest first.
     */
    private static final String TRASHED = "select d.deletion_id, d.project_id, d.name, d.folder_id, f.user_id, "
            + "f.mode, f.deleted_at, f." + String.join(", f.", Attribution.COLUMNS.split(", ")) + " from "
            + "trashed_document d join folder_deletion f on f.id = d.deletion_id where d.id = :document order by "
            + "f.deleted_at desc";

    /**
     * The folders a deletion keeps.
     */
    private static final String KEPT_FOLDERS = "select id, parent_id from trashed_folder where deletion_id = "
            + ":deletion";

    /**
     * The folders of a project.
     */
    private static final String FOLDERS = "select id, parent_id, name from folder where project_id = :project";

    /**
     * The projects of documents, from their activity.
     */
    private static final String PROJECTS = "select distinct document_id, project_id from document_change where "
            + "document_id in (:documents)";

    /**
     * Runs the statements.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the sources.
     *
     * @param jdbc runs the statements
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    StepSources(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Returns the documents an agent created, deleted, renamed or moved since a time.
     *
     * @param connectionId the connection
     * @param personId     the person behind it
     * @param since        the start of the window
     * @return the documents
     */
    @NotNull
    @Unmodifiable
    List<UUID> documents(@NotNull final UUID connectionId, @NotNull final UUID personId, @NotNull final Instant since) {
        return List.copyOf(this.jdbc.query(DOCUMENTS, new MapSqlParameterSource("connection", connectionId)
                .addValue("person", personId).addValue("since", time(since)).addValue("kinds", KINDS),
                (result, number) -> Objects.requireNonNull(result.getObject("document_id", UUID.class))));
    }

    /**
     * Returns every activity row of a document that acts on it as a whole or on its comments, oldest first.
     *
     * @param documentId the document
     * @return the rows
     */
    @NotNull
    @Unmodifiable
    List<Row> rows(@NotNull final UUID documentId) {
        return List.copyOf(this.jdbc.query(ROWS, new MapSqlParameterSource("document", documentId),
                (result, number) -> new Row(Objects.requireNonNull(result.getObject("id", UUID.class)),
                        Objects.requireNonNull(result.getObject("project_id", UUID.class)),
                        Objects.requireNonNull(result.getString("document_name")),
                        Objects.requireNonNull(result.getString("kind")), result.getString("previous_name"),
                        result.getObject("from_folder_id", UUID.class), result.getObject("to_folder_id", UUID.class),
                        result.getObject("user_id", UUID.class), Attribution.read(result),
                        instant(result, "changed_at"))));
    }

    /**
     * Returns the newest write to a document since a time that is not the agent's for its person.
     *
     * @param documentId   the document
     * @param connectionId the agent's connection
     * @param personId     the person behind it
     * @param since        the time
     * @return the write, or empty if only the agent wrote it since
     */
    @NotNull
    Optional<Written> newestOther(@NotNull final UUID documentId,
                                  @NotNull final UUID connectionId,
                                  @NotNull final UUID personId,
                                  @NotNull final Instant since) {
        final List<Written> found = new ArrayList<>();
        this.jdbc.query(WRITES, new MapSqlParameterSource("document", documentId).addValue("since", time(since)),
                result -> {
                    if (!found.isEmpty()) {
                        return;
                    }
                    final Written written = new Written(result.getObject("user_id", UUID.class),
                            Attribution.read(result), instant(result, "changed_at"));
                    if (!written.by(connectionId, personId)) {
                        found.add(written);
                    }
                });
        return found.stream().findFirst();
    }

    /**
     * Returns the deletions in the trash that hold a document, newest first.
     *
     * @param documentId the document
     * @return the deletions
     */
    @NotNull
    @Unmodifiable
    List<Trashed> trashed(@NotNull final UUID documentId) {
        return List.copyOf(this.jdbc.query(TRASHED, new MapSqlParameterSource("document", documentId),
                (result, number) -> new Trashed(Objects.requireNonNull(result.getObject("deletion_id", UUID.class)),
                        Objects.requireNonNull(result.getObject("project_id", UUID.class)),
                        Objects.requireNonNull(result.getString("name")), result.getObject("folder_id", UUID.class),
                        result.getObject("user_id", UUID.class), Objects.requireNonNull(result.getString("mode")),
                        instant(result, "deleted_at"), Attribution.read(result))));
    }

    /**
     * Returns the folders a deletion keeps, each with the folder it lay in.
     *
     * @param deletionId the deletion
     * @return the folder each kept folder lay in, empty for the top, by the kept folder's id
     */
    @NotNull
    Map<UUID, Optional<UUID>> keptFolders(@NotNull final UUID deletionId) {
        final Map<UUID, Optional<UUID>> kept = new HashMap<>();
        this.jdbc.query(KEPT_FOLDERS, new MapSqlParameterSource("deletion", deletionId), result -> {
            kept.put(Objects.requireNonNull(result.getObject("id", UUID.class)),
                    Optional.ofNullable(result.getObject("parent_id", UUID.class)));
        });
        return Map.copyOf(kept);
    }

    /**
     * Returns the folders of a project.
     *
     * @param projectId the project
     * @return each folder's parent and name, by id
     */
    @NotNull
    @Unmodifiable
    Map<UUID, Folder> folders(@NotNull final UUID projectId) {
        final Map<UUID, Folder> folders = new HashMap<>();
        this.jdbc.query(FOLDERS, new MapSqlParameterSource("project", projectId), result -> {
            final UUID id = Objects.requireNonNull(result.getObject("id", UUID.class));
            folders.put(id, new Folder(result.getObject("parent_id", UUID.class),
                    Objects.requireNonNull(result.getString("name"))));
        });
        return Map.copyOf(folders);
    }

    /**
     * Returns the projects of documents, as their activity names them, for documents no longer in the project.
     *
     * @param documentIds the documents
     * @return the project per document; a document without activity is missing
     */
    @NotNull
    @Unmodifiable
    Map<UUID, UUID> projects(@NotNull final Collection<UUID> documentIds) {
        if (documentIds.isEmpty()) {
            return Map.of();
        }
        final Map<UUID, UUID> projects = new HashMap<>();
        this.jdbc.query(PROJECTS, new MapSqlParameterSource("documents", List.copyOf(documentIds)), result -> {
            projects.put(Objects.requireNonNull(result.getObject("document_id", UUID.class)),
                    Objects.requireNonNull(result.getObject("project_id", UUID.class)));
        });
        return Map.copyOf(projects);
    }

    /**
     * Converts an instant for a {@code timestamp with time zone} parameter.
     *
     * @param instant the instant
     * @return the value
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
     * @return the instant
     * @throws SQLException if the column cannot be read
     */
    @NotNull
    private static Instant instant(@NotNull final ResultSet result, @NotNull final String column)
            throws SQLException {
        return Objects.requireNonNull(result.getObject(column, OffsetDateTime.class), column).toInstant();
    }

    /**
     * One activity row of a document.
     *
     * @param id           the row
     * @param projectId    the document's project
     * @param name         the document's name after the change
     * @param kind         what happened, a {@link de.splatgames.parison.server.workspace.activity.service.ChangeKind}
     *                     name
     * @param previousName for a rename, the name before
     * @param fromFolder   for a move, the folder it left, {@code null} for the top
     * @param toFolder     for a move, the folder it went to, {@code null} for the top
     * @param personId     who did it, or {@code null} for a deleted account
     * @param attribution  the agent that did it for the person, or {@link Attribution#NONE}
     * @param at           when
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Row(@NotNull UUID id,
               @NotNull UUID projectId,
               @NotNull String name,
               @NotNull String kind,
               @Nullable String previousName,
               @Nullable UUID fromFolder,
               @Nullable UUID toFolder,
               @Nullable UUID personId,
               @NotNull Attribution attribution,
               @NotNull Instant at) {

        /**
         * Tells whether the agent did it for its person within a window.
         *
         * @param connectionId the agent's connection
         * @param personId     the person behind it
         * @param since        the start of the window
         * @return {@code true} if the row is the agent's and in the window
         */
        boolean by(@NotNull final UUID connectionId, @NotNull final UUID personId, @NotNull final Instant since) {
            return connectionId.equals(this.attribution.connectionId()) && personId.equals(this.personId)
                    && !this.at.isBefore(since);
        }

        /**
         * Returns who did it, as a write.
         *
         * @return the write
         */
        @NotNull
        Written written() {
            return new Written(this.personId, this.attribution, this.at);
        }
    }

    /**
     * Who wrote something and when.
     *
     * @param personId    the person, or {@code null} for a deleted account
     * @param attribution the agent that wrote it for the person, or {@link Attribution#NONE}
     * @param at          when
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Written(@Nullable UUID personId, @NotNull Attribution attribution, @NotNull Instant at) {

        /**
         * Tells whether the agent wrote it for its person.
         *
         * @param connectionId the agent's connection
         * @param personId     the person behind it
         * @return {@code true} if it is the agent's
         */
        boolean by(@NotNull final UUID connectionId, @NotNull final UUID personId) {
            return connectionId.equals(this.attribution.connectionId()) && personId.equals(this.personId);
        }
    }

    /**
     * A deletion in the trash that holds a document.
     *
     * @param deletionId  the deletion
     * @param projectId   the project
     * @param name        the document's name in the trash
     * @param folderId    the folder it was in, {@code null} for the top
     * @param personId    who deleted it, or {@code null} for a deleted account
     * @param mode        the deletion's mode
     * @param deletedAt   when
     * @param attribution the agent that deleted it for the person, or {@link Attribution#NONE}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Trashed(@NotNull UUID deletionId,
                   @NotNull UUID projectId,
                   @NotNull String name,
                   @Nullable UUID folderId,
                   @Nullable UUID personId,
                   @NotNull String mode,
                   @NotNull Instant deletedAt,
                   @NotNull Attribution attribution) {
    }

    /**
     * A folder of a project.
     *
     * @param parentId the folder it sits in, {@code null} at the top
     * @param name     its name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Folder(@Nullable UUID parentId, @NotNull String name) {
    }
}
