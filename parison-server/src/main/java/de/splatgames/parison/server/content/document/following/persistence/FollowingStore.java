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
package de.splatgames.parison.server.content.document.following.persistence;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.server.common.actor.Attribution;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Types;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes what following content needs: documents that are locked only if nobody else holds them, and the
 * modules a project was followed with. It also keeps a failure of the pass away from the transaction around it.
 *
 * <p>Every method runs in the caller's transaction and none waits for a lock another transaction holds on a document.
 * The class goes past JPA on purpose: it works right before another write commits, where a failed statement must be
 * undone without harming the session that write uses.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class FollowingStore {

    /**
     * How many milliseconds a statement waits for a lock where nothing may wait; no database takes 0 for "not at all".
     */
    private static final int IMPATIENCE = 20;

    /**
     * What every read of a document selects.
     */
    @NotNull
    private static final String DOCUMENT = "select module_id, type_name, data_version, version, content from document "
            + "where id = :id and project_id = :project";

    /**
     * The database.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc the database
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    FollowingStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Runs work that leaves nothing behind when it fails, without ending the transaction around it.
     *
     * @param <R>  what the work returns
     * @param work the work
     * @return what the work returned
     * @throws TransactionLost  if the work cannot be undone on its own, because the database ended the transaction; it
     *                          must reach whoever owns the transaction, or a commit would store nothing and say
     *                          nothing
     * @throws RuntimeException what the work threw; everything it wrote is undone
     */
    @NotNull
    public <R> R within(@NotNull final Supplier<R> work) {
        final JdbcOperations connection = this.jdbc.getJdbcOperations();
        final Savepoint savepoint;
        try {
            savepoint = Objects.requireNonNull(connection.execute(
                    (ConnectionCallback<Savepoint>) Connection::setSavepoint), "savepoint");
        } catch (final DataAccessException lost) {
            throw new TransactionLost(lost);
        }
        try {
            final R result = work.get();
            connection.execute((ConnectionCallback<Void>) current -> {
                current.releaseSavepoint(savepoint);
                return null;
            });
            return result;
        } catch (final RuntimeException | Error failed) {
            try {
                connection.execute((ConnectionCallback<Void>) current -> {
                    current.rollback(savepoint);
                    return null;
                });
            } catch (final DataAccessException gone) {
                failed.addSuppressed(gone);
                throw new TransactionLost(failed);
            }
            throw failed;
        }
    }

    /**
     * Runs work whose statements do not wait for a lock another transaction holds, but fail.
     *
     * <p>The pass asks for its locks without waiting. This catches what is left, such as an index entry another
     * transaction is adding. The waiting time of the connection is as before when the work ends.
     *
     * @param <R>  what the work returns
     * @param work the work
     * @return what the work returned
     * @throws RuntimeException what the work threw
     */
    @NotNull
    public <R> R impatiently(@NotNull final Supplier<R> work) {
        final JdbcOperations connection = this.jdbc.getJdbcOperations();
        final boolean postgres = Boolean.TRUE.equals(connection.execute((ConnectionCallback<Boolean>) current ->
                current.getMetaData().getDatabaseProductName().equals("PostgreSQL")));
        final String before = connection.queryForObject(postgres ? "select current_setting('lock_timeout')"
                : "select lock_timeout()", String.class);
        this.patience(postgres, postgres ? IMPATIENCE + "ms" : String.valueOf(IMPATIENCE));
        final R result;
        try {
            result = work.get();
        } catch (final RuntimeException | Error failed) {
            try {
                this.patience(postgres, before);
            } catch (final DataAccessException aborted) {
                // PostgreSQL takes the setting back with the transaction, which can only be rolled back now.
                failed.addSuppressed(aborted);
            }
            throw failed;
        }
        this.patience(postgres, before);
        return result;
    }

    /**
     * Sets how long statements of the connection wait for a lock.
     *
     * @param postgres whether the database is PostgreSQL
     * @param time     the time, as the database writes it
     */
    private void patience(final boolean postgres, @NotNull final String time) {
        if (postgres) {
            this.jdbc.getJdbcOperations().queryForObject("select set_config('lock_timeout', ?, true)", String.class,
                    time);
        } else {
            this.jdbc.getJdbcOperations().execute("set lock_timeout " + Integer.parseInt(time));
        }
    }

    /**
     * Returns the modules a project uses.
     *
     * @param projectId the project
     * @return the module ids
     */
    @NotNull
    public Set<ModuleId> modules(@NotNull final UUID projectId) {
        return this.jdbc.queryForList("select module_id from project_module where project_id = :project",
                project(projectId), String.class).stream().map(ModuleId::of).collect(Collectors.toSet());
    }

    /**
     * Reads a document as this transaction sees it.
     *
     * @param projectId  its project
     * @param documentId the document
     * @return the document, or empty if the project has none of this id
     */
    @NotNull
    public Optional<Row> read(@NotNull final UUID projectId, @NotNull final UUID documentId) {
        return this.document(DOCUMENT, projectId, documentId);
    }

    /**
     * Locks and reads a document unless another transaction holds it.
     *
     * @param projectId  its project
     * @param documentId the document
     * @return the document, or empty if another transaction holds it or the project has none of this id
     */
    @NotNull
    public Optional<Row> lock(@NotNull final UUID projectId, @NotNull final UUID documentId) {
        return this.document(DOCUMENT + " for update skip locked", projectId, documentId);
    }

    /**
     * Lists every document of a project.
     *
     * @param projectId the project
     * @return the ids, in order
     */
    @NotNull
    public List<UUID> documents(@NotNull final UUID projectId) {
        return this.jdbc.queryForList("select id from document where project_id = :project order by id",
                project(projectId), UUID.class);
    }

    /**
     * Lists the documents of a type in a project.
     *
     * @param projectId the project
     * @param moduleId  the id of the module whose type it is
     * @param typeName  the name of the type
     * @return the ids, in order
     */
    @NotNull
    public List<UUID> documents(@NotNull final UUID projectId, @NotNull final String moduleId,
                                @NotNull final String typeName) {
        return this.jdbc.queryForList("select id from document where project_id = :project and module_id = :module "
                + "and type_name = :type order by id", project(projectId).addValue("module", moduleId)
                .addValue("type", typeName), UUID.class);
    }

    /**
     * Stores the new content of a document this transaction locked.
     *
     * @param documentId  the document
     * @param dataVersion the data version of the content
     * @param content     the content
     * @param progress    its progress, or {@code null}
     * @param work        its work, or {@code null}
     * @param now         when
     * @param userId      the person whose action caused it, or {@code null}
     */
    public void store(@NotNull final UUID documentId,
                      final int dataVersion,
                      @NotNull final String content,
                      @Nullable final String progress,
                      @Nullable final String work,
                      @NotNull final Instant now,
                      @Nullable final UUID userId) {
        this.jdbc.update("update document set content = :content, data_version = :dataVersion, progress = :progress, "
                + "work = :work, updated_at = :now, updated_by = :user, " + Attribution.ASSIGN
                + ", version = version + 1 where id = :id", Attribution.forPerson(userId).bind(
                new MapSqlParameterSource("id", documentId)).addValue("content", content)
                .addValue("dataVersion", dataVersion).addValue("progress", progress, Types.VARCHAR)
                .addValue("work", work, Types.VARCHAR).addValue("now", now.atOffset(ZoneOffset.UTC))
                .addValue("user", userId));
    }

    /**
     * Returns every project.
     *
     * @return the ids
     */
    @NotNull
    public List<UUID> projects() {
        return this.jdbc.queryForList("select id from project order by id", Map.of(), UUID.class);
    }

    /**
     * Returns the modules a project's documents were last followed with.
     *
     * @param projectId the project
     * @return their digest, or empty if the project was never followed as a whole
     */
    @NotNull
    public Optional<String> followedWith(@NotNull final UUID projectId) {
        return this.jdbc.queryForList("select modules from followed_project where project_id = :project",
                project(projectId), String.class).stream().findFirst();
    }

    /**
     * Notes the modules a project's documents are followed with from now on.
     *
     * @param projectId the project
     * @param modules   their digest
     */
    public void followedWith(@NotNull final UUID projectId, @NotNull final String modules) {
        final MapSqlParameterSource parameters = project(projectId).addValue("modules", modules);
        if (this.jdbc.update("update followed_project set modules = :modules where project_id = :project",
                parameters) == 0) {
            this.jdbc.update("insert into followed_project (project_id, modules) values (:project, :modules)",
                    parameters);
        }
    }

    /**
     * Forgets what every project was followed with, or only what deleted projects were.
     *
     * @param all whether projects that exist are forgotten too, since no installed module follows content
     */
    public void forget(final boolean all) {
        this.jdbc.update("delete from followed_project" + (all ? "" : " where not exists "
                + "(select 1 from project where project.id = followed_project.project_id)"), Map.of());
    }

    /**
     * Reads one document.
     *
     * @param sql        the statement
     * @param projectId  its project
     * @param documentId the document
     * @return the document, or empty if the statement found none
     */
    @NotNull
    private Optional<Row> document(@NotNull final String sql, @NotNull final UUID projectId,
                                   @NotNull final UUID documentId) {
        return this.jdbc.query(sql, project(projectId).addValue("id", documentId), FollowingStore::row).stream()
                .findFirst();
    }

    /**
     * Reads a row of {@code document}.
     *
     * @param result the result
     * @param number the number of the row
     * @return the row
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Row row(@NotNull final ResultSet result, final int number) throws SQLException {
        return new Row(result.getString("module_id"), result.getString("type_name"), result.getInt("data_version"),
                result.getLong("version"), result.getString("content"));
    }

    /**
     * Returns the parameters of a statement about a project.
     *
     * @param projectId the project
     * @return the parameters, to add to
     */
    @NotNull
    private static MapSqlParameterSource project(@NotNull final UUID projectId) {
        return new MapSqlParameterSource("project", projectId);
    }

    /**
     * A stored document.
     *
     * @param moduleId    the id of the module whose type it has
     * @param typeName    the name of its type
     * @param dataVersion the data version its content is stored in
     * @param version     its version
     * @param content     its content, the head for a document stored in parts
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Row(@NotNull String moduleId, @NotNull String typeName, int dataVersion, long version,
                      @NotNull String content) {
    }
}
