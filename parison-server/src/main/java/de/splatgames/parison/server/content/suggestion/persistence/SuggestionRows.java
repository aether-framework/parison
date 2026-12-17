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

package de.splatgames.parison.server.content.suggestion.persistence;

import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import de.splatgames.parison.server.content.suggestion.service.SuggestionStatus;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.MissingNode;

/**
 * Stores suggestions in the table {@code suggestion}.
 *
 * <p>{@code target}, {@code base} and {@code proposed} are kept as JSON text. A {@code base} of "no value" is SQL
 * {@code NULL}; a {@code proposed} of "no value", the removal of a leaf, is the empty text, because the column cannot
 * be {@code NULL} and the empty text is never JSON. JSON {@code null} is the text {@code null} in both, so "no value"
 * and "the value null" never mix.
 *
 * <p>Every statement that decides a suggestion names the status it expects, so two requests racing on one suggestion
 * never both decide it. Every statement runs in the caller's transaction. The store is thread-safe.
 *
 * <h2>Being accepted</h2>
 * A suggestion that is being written by an accept is stored with the status {@value #ACCEPTING}, which only this
 * store knows: {@link #claim(UUID)} sets it on an open suggestion before the write, and {@link #settle} or
 * {@link #release(UUID)} ends it once the write is done. While it lasts no other statement here decides, deletes or
 * replaces the suggestion, since each expects another status; reads see it as {@link SuggestionStatus#OPEN}, and lists
 * of open or stale suggestions leave it out. A claim that outlived its process, because the server stopped during the
 * write, is released at the next start ({@link #releaseAll()}), and the stale tracking then decides whether the write
 * landed.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class SuggestionRows {

    /**
     * The status stored while an accept writes a suggestion; see the class comment.
     */
    @NotNull
    static final String ACCEPTING = "ACCEPTING";

    /**
     * The statuses a claimed suggestion is settled from.
     */
    @NotNull
    private static final List<String> ACCEPTING_ONLY = List.of(ACCEPTING);

    /**
     * The columns every read selects, in the order {@link #suggestion(ResultSet)} reads them.
     */
    @NotNull
    private static final String COLUMNS = "id, project_id, document_id, connection_id, person_id, agent_name, call_id, "
            + "kind, target, base, proposed, reason, status, created_at, decided_by, decided_at, accepted_version, "
            + "withdrawn";

    /**
     * The order of every list: oldest first, the id breaking ties.
     */
    @NotNull
    private static final String OLDEST_FIRST = " order by created_at, id";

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
    public SuggestionRows(@NotNull final NamedParameterJdbcTemplate jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Stores a new suggestion.
     *
     * @param suggestion the suggestion
     * @throws NullPointerException if {@code suggestion} is {@code null}
     */
    public void insert(@NotNull final Suggestion suggestion) {
        Objects.requireNonNull(suggestion, "suggestion");
        this.jdbc.update("insert into suggestion (" + COLUMNS + ") values (:id, :project, :document, :connection, "
                        + ":person, :agent, :call, :kind, :target, :base, :proposed, :reason, :status, :created, :by, "
                        + ":at, :version, :withdrawn)",
                new MapSqlParameterSource("id", suggestion.id()).addValue("project", suggestion.projectId())
                        .addValue("document", suggestion.documentId())
                        .addValue("connection", suggestion.connectionId())
                        .addValue("person", suggestion.personId()).addValue("agent", suggestion.agentName())
                        .addValue("call", suggestion.callId()).addValue("kind", suggestion.kind().name())
                        .addValue("target", JsonText.write(suggestion.target()))
                        .addValue("base", suggestion.base() == null || suggestion.base().isMissingNode() ? null
                                : JsonText.write(suggestion.base()))
                        .addValue("proposed", proposedText(suggestion.proposed()))
                        .addValue("reason", suggestion.reason()).addValue("status", suggestion.status().name())
                        .addValue("created", time(suggestion.created()))
                        .addValue("by", suggestion.decidedBy())
                        .addValue("at", suggestion.decidedAt() == null ? null : time(suggestion.decidedAt()))
                        .addValue("version", suggestion.acceptedVersion())
                        .addValue("withdrawn", suggestion.withdrawn()));
    }

    /**
     * Finds a suggestion.
     *
     * @param id the suggestion's id
     * @return the suggestion, or empty if there is none
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<Suggestion> find(@NotNull final UUID id) {
        Objects.requireNonNull(id, "id");
        return this.jdbc.query("select " + COLUMNS + " from suggestion where id = :id",
                new MapSqlParameterSource("id", id), (row, number) -> suggestion(row)).stream().findFirst();
    }

    /**
     * Lists the suggestions of a project in some statuses, oldest first.
     *
     * @param projectId  the project
     * @param documentId one document, or {@code null} for every document of the project and the proposed creations
     * @param statuses   the statuses
     * @param limit      the most to return
     * @return the suggestions
     * @throws NullPointerException if {@code projectId} or {@code statuses} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Suggestion> of(@NotNull final UUID projectId,
                               @Nullable final UUID documentId,
                               @NotNull final Collection<SuggestionStatus> statuses,
                               final int limit) {
        Objects.requireNonNull(projectId, "projectId");
        final MapSqlParameterSource parameters = new MapSqlParameterSource("project", projectId)
                .addValue("statuses", names(statuses)).addValue("limit", limit);
        final String document = documentId == null ? "" : " and document_id = :document";
        if (documentId != null) {
            parameters.addValue("document", documentId);
        }
        return List.copyOf(this.jdbc.query("select " + COLUMNS + " from suggestion where project_id = :project"
                + document + " and status in (:statuses)" + OLDEST_FIRST + " limit :limit", parameters,
                (row, number) -> suggestion(row)));
    }

    /**
     * Lists the open suggestions of a document, of every project, oldest first.
     *
     * @param documentId the document
     * @return the open suggestions
     * @throws NullPointerException if {@code documentId} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Suggestion> openOf(@NotNull final UUID documentId) {
        Objects.requireNonNull(documentId, "documentId");
        return List.copyOf(this.jdbc.query("select " + COLUMNS + " from suggestion where document_id = :document and "
                        + "status = 'OPEN'" + OLDEST_FIRST, new MapSqlParameterSource("document", documentId),
                (row, number) -> suggestion(row)));
    }

    /**
     * Lists the suggestions of one tool call in some statuses, oldest first.
     *
     * @param callId   the call
     * @param statuses the statuses
     * @return the suggestions
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Suggestion> ofCall(@NotNull final UUID callId, @NotNull final Collection<SuggestionStatus> statuses) {
        Objects.requireNonNull(callId, "callId");
        return List.copyOf(this.jdbc.query("select " + COLUMNS + " from suggestion where call_id = :call and status "
                        + "in (:statuses)" + OLDEST_FIRST, new MapSqlParameterSource("call", callId)
                        .addValue("statuses", names(statuses)), (row, number) -> suggestion(row)));
    }

    /**
     * Lists the suggestions of a connection in some statuses, oldest first.
     *
     * @param connectionId the connection
     * @param statuses     the statuses
     * @return the suggestions
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Suggestion> ofConnection(@NotNull final UUID connectionId,
                                         @NotNull final Collection<SuggestionStatus> statuses) {
        Objects.requireNonNull(connectionId, "connectionId");
        return List.copyOf(this.jdbc.query("select " + COLUMNS + " from suggestion where connection_id = :connection "
                        + "and status in (:statuses)" + OLDEST_FIRST, new MapSqlParameterSource("connection",
                        connectionId).addValue("statuses", names(statuses)), (row, number) -> suggestion(row)));
    }

    /**
     * Lists the open suggestions of one connection on one document and kind, the candidates a new one replaces.
     *
     * @param connectionId the connection
     * @param projectId    the project
     * @param documentId   the document, or {@code null} for proposed creations
     * @param kind         the kind
     * @return the open suggestions, oldest first
     * @throws NullPointerException if an argument other than {@code documentId} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<Suggestion> openOf(@NotNull final UUID connectionId,
                                   @NotNull final UUID projectId,
                                   @Nullable final UUID documentId,
                                   @NotNull final SuggestionKind kind) {
        final MapSqlParameterSource parameters = new MapSqlParameterSource("connection", connectionId)
                .addValue("project", projectId).addValue("kind", kind.name());
        final String document;
        if (documentId == null) {
            document = "document_id is null";
        } else {
            document = "document_id = :document";
            parameters.addValue("document", documentId);
        }
        return List.copyOf(this.jdbc.query("select " + COLUMNS + " from suggestion where connection_id = :connection "
                        + "and project_id = :project and " + document + " and kind = :kind and status = 'OPEN'"
                        + OLDEST_FIRST, parameters, (row, number) -> suggestion(row)));
    }

    /**
     * Lists the documents that have open suggestions.
     *
     * @return the documents' ids
     */
    @NotNull
    @Unmodifiable
    public List<UUID> documentsWithOpen() {
        return List.copyOf(this.jdbc.query("select distinct document_id from suggestion where status = 'OPEN' and "
                + "document_id is not null", new MapSqlParameterSource(), (row, number) -> row.getObject(1,
                UUID.class)));
    }

    /**
     * Claims an open suggestion for an accept, so no other statement decides, deletes or replaces it until the accept
     * {@link #settle settles} or {@link #release(UUID) releases} it.
     *
     * @param id the suggestion's id
     * @return whether it was open and is claimed now
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public boolean claim(@NotNull final UUID id) {
        Objects.requireNonNull(id, "id");
        return this.jdbc.update("update suggestion set status = '" + ACCEPTING + "' where id = :id and status = "
                + "'OPEN'", new MapSqlParameterSource("id", id)) == 1;
    }

    /**
     * Decides a claimed suggestion once its accept wrote or found it stale.
     *
     * @param id         the suggestion's id
     * @param status     the new status, {@link SuggestionStatus#ACCEPTED} or {@link SuggestionStatus#STALE}
     * @param by         who accepted, or {@code null} when it turned stale
     * @param at         when, or {@code null} with {@code by}
     * @param version    the document's version after accepting, or {@code null}
     * @param documentId the document it now names, or {@code null} to keep the one it has
     * @return whether it was claimed and changed
     * @throws NullPointerException if {@code id} or {@code status} is {@code null}
     */
    public boolean settle(@NotNull final UUID id,
                          @NotNull final SuggestionStatus status,
                          @Nullable final UUID by,
                          @Nullable final Instant at,
                          @Nullable final Long version,
                          @Nullable final UUID documentId) {
        return this.update(id, ACCEPTING_ONLY, status, by, at, version, documentId, false);
    }

    /**
     * Gives a claimed suggestion back as open, when its accept wrote nothing.
     *
     * @param id the suggestion's id
     * @return whether it was claimed and is open again
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public boolean release(@NotNull final UUID id) {
        Objects.requireNonNull(id, "id");
        return this.jdbc.update("update suggestion set status = 'OPEN' where id = :id and status = '" + ACCEPTING
                + "'", new MapSqlParameterSource("id", id)) == 1;
    }

    /**
     * Gives every claimed suggestion back as open, for a start after a server stopped during an accept.
     *
     * @return how many were claimed
     */
    public int releaseAll() {
        return this.jdbc.update("update suggestion set status = 'OPEN' where status = '" + ACCEPTING + "'",
                new MapSqlParameterSource());
    }

    /**
     * Records that a suggestion's own agent took it back: rejected, with no person as who decided it.
     *
     * @param id       the suggestion's id
     * @param expected the statuses it must be in
     * @param at       when
     * @return whether it was in an expected status and is withdrawn now
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean withdraw(@NotNull final UUID id,
                            @NotNull final Collection<SuggestionStatus> expected,
                            @NotNull final Instant at) {
        Objects.requireNonNull(at, "at");
        return this.update(id, names(expected), SuggestionStatus.REJECTED, null, at, null, null, true);
    }

    /**
     * Removes an open suggestion that a newer one of the same connection replaces.
     *
     * @param id the suggestion's id
     * @return whether it was open and is gone
     * @throws NullPointerException if {@code id} is {@code null}
     */
    public boolean deleteOpen(@NotNull final UUID id) {
        Objects.requireNonNull(id, "id");
        return this.jdbc.update("delete from suggestion where id = :id and status = 'OPEN'",
                new MapSqlParameterSource("id", id)) == 1;
    }

    /**
     * Decides a suggestion in one of the statuses it is expected in.
     *
     * @param id         the suggestion's id
     * @param expected   the statuses it must be in
     * @param status     the new status
     * @param by         who decided, or {@code null} for a change nobody decided, such as turning stale
     * @param at         when, or {@code null} with {@code by}
     * @param version    the document's version after accepting, or {@code null}
     * @param documentId the document it now names, or {@code null} to keep the one it has
     * @return whether it was in an expected status and changed
     * @throws NullPointerException if {@code id}, {@code expected} or {@code status} is {@code null}
     */
    public boolean decide(@NotNull final UUID id,
                          @NotNull final Collection<SuggestionStatus> expected,
                          @NotNull final SuggestionStatus status,
                          @Nullable final UUID by,
                          @Nullable final Instant at,
                          @Nullable final Long version,
                          @Nullable final UUID documentId) {
        return this.update(id, names(expected), status, by, at, version, documentId, false);
    }

    /**
     * Changes a suggestion's status when it is in one of the statuses it is expected in.
     *
     * @param id         the suggestion's id
     * @param expected   the names of the statuses it must be in
     * @param status     the new status
     * @param by         who decided, or {@code null}
     * @param at         when, or {@code null}
     * @param version    the document's version after accepting, or {@code null}
     * @param documentId the document it now names, or {@code null} to keep the one it has
     * @param withdrawn  whether its own agent took it back
     * @return whether it was in an expected status and changed
     */
    private boolean update(@NotNull final UUID id,
                           @NotNull final List<String> expected,
                           @NotNull final SuggestionStatus status,
                           @Nullable final UUID by,
                           @Nullable final Instant at,
                           @Nullable final Long version,
                           @Nullable final UUID documentId,
                           final boolean withdrawn) {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(status, "status");
        final MapSqlParameterSource parameters = new MapSqlParameterSource("id", id)
                .addValue("expected", expected).addValue("status", status.name()).addValue("by", by)
                .addValue("at", at == null ? null : time(at)).addValue("version", version)
                .addValue("withdrawn", withdrawn);
        final String document;
        if (documentId == null) {
            document = "";
        } else {
            document = ", document_id = :document";
            parameters.addValue("document", documentId);
        }
        return this.jdbc.update("update suggestion set status = :status, decided_by = :by, decided_at = :at, "
                + "accepted_version = :version, withdrawn = :withdrawn" + document + " where id = :id and status in "
                + "(:expected)",
                parameters) == 1;
    }

    /**
     * Reads a suggestion from a row.
     *
     * @param row the row, positioned
     * @return the suggestion
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static Suggestion suggestion(@NotNull final ResultSet row) throws SQLException {
        final String base = row.getString(10);
        final String proposed = row.getString(11);
        final OffsetDateTime decided = row.getObject(16, OffsetDateTime.class);
        final Long version = row.getObject(17, Long.class);
        return new Suggestion(row.getObject(1, UUID.class), row.getObject(2, UUID.class), row.getObject(3, UUID.class),
                row.getObject(4, UUID.class), row.getObject(5, UUID.class), row.getString(6),
                row.getObject(7, UUID.class), SuggestionKind.valueOf(row.getString(8)),
                JsonText.read(row.getString(9)), base == null ? null : JsonText.read(base),
                proposed == null || proposed.isEmpty() ? MissingNode.getInstance() : JsonText.read(proposed),
                row.getString(12), status(row.getString(13)),
                row.getObject(14, OffsetDateTime.class).toInstant(), row.getObject(15, UUID.class),
                decided == null ? null : decided.toInstant(), version, row.getBoolean(18));
    }

    /**
     * Reads a stored status; a suggestion being accepted is open to every reader.
     *
     * @param stored the stored status
     * @return the status
     */
    @NotNull
    private static SuggestionStatus status(@NotNull final String stored) {
        return stored.equals(ACCEPTING) ? SuggestionStatus.OPEN : SuggestionStatus.valueOf(stored);
    }

    /**
     * Writes a proposal as text: the empty text for "no value".
     *
     * @param proposed the proposal
     * @return the text
     */
    @NotNull
    private static String proposedText(@NotNull final JsonNode proposed) {
        return proposed.isMissingNode() ? "" : JsonText.write(proposed);
    }

    /**
     * Names statuses for an {@code in} list.
     *
     * @param statuses the statuses
     * @return their names
     */
    @NotNull
    private static List<String> names(@NotNull final Collection<SuggestionStatus> statuses) {
        return statuses.stream().map(Enum::name).toList();
    }

    /**
     * Converts a time for a statement.
     *
     * @param instant the time
     * @return the time in UTC
     */
    @NotNull
    private static OffsetDateTime time(@NotNull final Instant instant) {
        return instant.atOffset(ZoneOffset.UTC);
    }
}
