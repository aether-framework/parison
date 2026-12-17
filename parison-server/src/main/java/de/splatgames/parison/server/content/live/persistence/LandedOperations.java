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

package de.splatgames.parison.server.content.live.persistence;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;

/**
 * Remembers which operations of the live channel landed and what their senders were told, table
 * {@code live_operation}, so an operation whose answer was lost can be sent again at any time and lands once.
 *
 * <p>An operation is known by its document, the person and the id the client gave it, so another person's operation of
 * the same id is one of its own, and so is one on another document.
 *
 * <p>The caller holds the document's row lock, so no two operations of one id pass {@link #find} side by side. The
 * class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class LandedOperations {

    /**
     * How long an operation is remembered: longer than anyone paints without a connection or leaves a browser closed
     * and still expects the painting to arrive.
     */
    public static final Duration RETENTION = Duration.ofDays(30);

    /**
     * Finds the answer of an operation.
     */
    static final String FIND = "select answer from live_operation where document_id = :document "
            + "and person_id = :person and op_id = :id";

    /**
     * Inserts an operation.
     */
    static final String INSERT = "insert into live_operation (document_id, person_id, op_id, landed_at, answer) "
            + "values (:document, :person, :id, :at, :answer)";

    /**
     * Deletes what is older than a time or belongs to a document that is gone for good.
     */
    static final String PRUNE = "delete from live_operation where landed_at < :cutoff or (not exists (select 1 from "
            + "document d where d.id = document_id) and not exists (select 1 from trashed_document t where t.id = "
            + "document_id))";

    /**
     * Executes the statements.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the store.
     *
     * @param jdbc executes the statements
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public LandedOperations(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Finds what the sender of an operation was told when it landed.
     *
     * @param documentId the document
     * @param personId   the person
     * @param id         the operation's id
     * @return the answer as JSON text, or empty if the operation did not land
     */
    @NotNull
    public Optional<String> find(@NotNull final UUID documentId,
                                 @NotNull final UUID personId,
                                 @NotNull final String id) {
        return this.jdbc.queryForList(FIND, new MapSqlParameterSource().addValue("document", documentId)
                .addValue("person", personId).addValue("id", id), String.class).stream().findFirst();
    }

    /**
     * Remembers an operation; part of the transaction that stores what it did.
     *
     * @param documentId the document
     * @param personId   the person
     * @param id         the operation's id
     * @param at         the time
     * @param answer     what the sender is told, as JSON text
     */
    public void insert(@NotNull final UUID documentId,
                       @NotNull final UUID personId,
                       @NotNull final String id,
                       @NotNull final Instant at,
                       @NotNull final String answer) {
        this.jdbc.update(INSERT, new MapSqlParameterSource().addValue("document", documentId)
                .addValue("person", personId).addValue("id", id).addValue("at", at.atOffset(ZoneOffset.UTC))
                .addValue("answer", answer));
    }

    /**
     * Forgets the operations older than {@link #RETENTION} and those of documents that are gone for good.
     *
     * @param now the current time
     * @return the number of operations forgotten
     */
    public int prune(@NotNull final Instant now) {
        return this.jdbc.update(PRUNE, new MapSqlParameterSource("cutoff", now.minus(RETENTION)
                .atOffset(ZoneOffset.UTC)));
    }
}
