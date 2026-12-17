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

import de.splatgames.parison.server.common.actor.Attribution;
import java.sql.ResultSet;
import java.sql.SQLException;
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
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.stereotype.Repository;

/**
 * Keeps which documents are still to be followed, and who caused it.
 *
 * <p>An owner has one row however often it is owed. A row is never waited for: one that another transaction holds is
 * passed over, and a second row stands beside it until the owner is owed or settled the next time. Owing an owner
 * again gives its row a new id, so a transaction that settles what it read before cannot remove the newer debt.
 *
 * <p>Every method runs in the caller's transaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class DebtStore {

    /**
     * How many ids one statement names at most.
     */
    private static final int CHUNK = 500;

    /**
     * What every read of a debt selects.
     */
    @NotNull
    private static final String DEBT = "select id, document_id, user_id, " + Attribution.COLUMNS
            + " from owed_following where ";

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
    DebtStore(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Notes that documents are to be followed later.
     *
     * @param projectId the project
     * @param documents the documents
     * @param cause     who caused it; if it names nobody, a debt that is there keeps who caused it before
     */
    public void owe(@NotNull final UUID projectId, @NotNull final Collection<UUID> documents,
                    @NotNull final Cause cause) {
        this.write(projectId, documents, cause, false);
    }

    /**
     * Notes that documents are to be followed again because everything in their project is; a debt that is there keeps
     * who caused it.
     *
     * @param projectId the project
     * @param documents the documents
     * @param cause     who caused it for a document that was owed nothing
     */
    public void oweAgain(@NotNull final UUID projectId, @NotNull final Collection<UUID> documents,
                         @NotNull final Cause cause) {
        this.write(projectId, documents, cause, true);
    }

    /**
     * Notes that every document of a project is to be followed again.
     *
     * @param projectId the project
     * @param cause     who caused it
     */
    public void oweAll(@NotNull final UUID projectId, @NotNull final Cause cause) {
        this.write(projectId, null, this.jdbc.query(DEBT + "project_id = :project and document_id is null order by id "
                + "for update skip locked", new MapSqlParameterSource("project", projectId), DebtStore::debt), cause,
                false);
    }

    /**
     * Returns the debts of some documents.
     *
     * @param documents the documents
     * @return the ids of the rows, by document; a document that is owed nothing is absent
     */
    @NotNull
    public Map<UUID, List<UUID>> owed(@NotNull final Collection<UUID> documents) {
        final Map<UUID, List<UUID>> owed = new HashMap<>();
        for (final List<UUID> piece : pieces(documents)) {
            this.jdbc.query(DEBT + "document_id in (:documents)", new MapSqlParameterSource("documents", piece),
                    DebtStore::debt).forEach(debt -> owed.computeIfAbsent(debt.documentId(), id -> new ArrayList<>())
                    .add(debt.id()));
        }
        return owed;
    }

    /**
     * Returns who caused the debt of a document.
     *
     * @param documentId the document
     * @return who caused it, or empty if the document is owed nothing
     */
    @NotNull
    public Optional<Cause> cause(@NotNull final UUID documentId) {
        return this.jdbc.query(DEBT + "document_id = :document", new MapSqlParameterSource("document", documentId),
                DebtStore::debt).stream().map(Debt::cause).reduce((first, second) -> first.or(second));
    }

    /**
     * Returns the rows that owe every document of a project.
     *
     * @param projectId the project
     * @return the rows
     */
    @NotNull
    public List<Debt> owedAll(@NotNull final UUID projectId) {
        return this.jdbc.query(DEBT + "project_id = :project and document_id is null",
                new MapSqlParameterSource("project", projectId), DebtStore::debt);
    }

    /**
     * Returns the documents of a project that are owed.
     *
     * @param projectId the project
     * @return the ids, each once
     */
    @NotNull
    public List<UUID> documents(@NotNull final UUID projectId) {
        return this.jdbc.queryForList("select distinct document_id from owed_following where project_id = :project "
                + "and document_id is not null order by document_id", new MapSqlParameterSource("project", projectId),
                UUID.class);
    }

    /**
     * Returns the projects that are owed anything.
     *
     * @return the ids, each once
     */
    @NotNull
    public List<UUID> projects() {
        return this.jdbc.queryForList("select distinct project_id from owed_following order by project_id", Map.of(),
                UUID.class);
    }

    /**
     * Removes debts that are settled. One that another transaction holds stays; it is being renewed.
     *
     * @param rows the ids of the rows
     */
    public void settled(@NotNull final Collection<UUID> rows) {
        for (final List<UUID> piece : pieces(rows)) {
            this.delete(this.jdbc.queryForList("select id from owed_following where id in (:ids) order by id "
                    + "for update skip locked", new MapSqlParameterSource("ids", piece), UUID.class));
        }
    }

    /**
     * Drops what deleted projects left behind.
     */
    public void forget() {
        this.jdbc.update("delete from owed_following where not exists (select 1 from project "
                + "where project.id = owed_following.project_id)", Map.of());
    }

    /**
     * Writes the debts of some documents.
     *
     * @param projectId the project
     * @param documents the documents
     * @param cause     who caused it
     * @param keep      whether a debt that is there keeps who caused it
     */
    private void write(@NotNull final UUID projectId, @NotNull final Collection<UUID> documents,
                       @NotNull final Cause cause, final boolean keep) {
        for (final List<UUID> piece : pieces(documents)) {
            final Map<UUID, List<Debt>> known = new HashMap<>();
            this.jdbc.query(DEBT + "document_id in (:documents) order by id for update skip locked",
                    new MapSqlParameterSource("documents", piece), DebtStore::debt).forEach(debt -> known
                    .computeIfAbsent(debt.documentId(), id -> new ArrayList<>()).add(debt));
            final List<SqlParameterSource> added = new ArrayList<>();
            for (final UUID document : piece) {
                final List<Debt> debts = known.getOrDefault(document, List.of());
                if (debts.isEmpty()) {
                    added.add(row(projectId, document, cause));
                } else {
                    this.write(projectId, document, debts, cause, keep);
                }
            }
            if (!added.isEmpty()) {
                this.insert(added);
            }
        }
    }

    /**
     * Writes one debt over the rows that are there.
     *
     * @param projectId  the project
     * @param documentId the document, or {@code null} for every document of the project
     * @param known      the rows, held by this transaction
     * @param cause      who caused it
     * @param keep       whether a debt that is there keeps who caused it
     */
    private void write(@NotNull final UUID projectId, @Nullable final UUID documentId, @NotNull final List<Debt> known,
                       @NotNull final Cause cause, final boolean keep) {
        Cause first = keep ? Cause.SERVER : cause;
        for (final Debt debt : known) {
            first = first.or(debt.cause());
        }
        this.delete(known.stream().map(Debt::id).toList());
        this.insert(List.of(row(projectId, documentId, first.or(cause))));
    }

    /**
     * Adds rows.
     *
     * @param rows the rows
     */
    private void insert(@NotNull final List<SqlParameterSource> rows) {
        this.jdbc.batchUpdate("insert into owed_following (id, project_id, document_id, user_id, "
                + Attribution.COLUMNS + ") values (:id, :project, :document, :user, " + Attribution.VALUES + ")",
                rows.toArray(SqlParameterSource[]::new));
    }

    /**
     * Removes rows this transaction holds.
     *
     * @param rows their ids
     */
    private void delete(@NotNull final List<UUID> rows) {
        if (!rows.isEmpty()) {
            this.jdbc.update("delete from owed_following where id in (:ids)", new MapSqlParameterSource("ids", rows));
        }
    }

    /**
     * Returns the values of a new row.
     *
     * @param projectId  the project
     * @param documentId the document, or {@code null} for every document of the project
     * @param cause      who caused it
     * @return the values
     */
    @NotNull
    private static SqlParameterSource row(@NotNull final UUID projectId, @Nullable final UUID documentId,
                                          @NotNull final Cause cause) {
        return cause.agent().bind(new MapSqlParameterSource("id", UUID.randomUUID()).addValue("project", projectId)
                .addValue("document", documentId).addValue("user", cause.userId()));
    }

    /**
     * Reads a row.
     *
     * @param result the result
     * @param number the number of the row
     * @return the debt
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Debt debt(@NotNull final ResultSet result, final int number) throws SQLException {
        return new Debt(result.getObject("id", UUID.class), result.getObject("document_id", UUID.class),
                new Cause(result.getObject("user_id", UUID.class), Attribution.read(result)));
    }

    /**
     * Cuts ids into pieces one statement can name.
     *
     * @param ids the ids
     * @return the pieces, each id once
     */
    @NotNull
    private static List<List<UUID>> pieces(@NotNull final Collection<UUID> ids) {
        final List<UUID> all = ids.stream().distinct().sorted().toList();
        final List<List<UUID>> pieces = new ArrayList<>();
        for (int from = 0; from < all.size(); from += CHUNK) {
            pieces.add(all.subList(from, Math.min(all.size(), from + CHUNK)));
        }
        return pieces;
    }

    /**
     * A row that owes something.
     *
     * @param id         its id
     * @param documentId the document, or {@code null} for every document of the project
     * @param cause      who caused it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Debt(@NotNull UUID id, @Nullable UUID documentId, @NotNull Cause cause) {
    }
}
