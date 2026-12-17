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
package de.splatgames.parison.server.platform.legal.agreement.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes {@code legal_agreement}, the agreements people gave to versions of the legal documents.
 *
 * <p>An agreement counts for a document's current version when it was given to a version of the same document whose
 * agreement round is at least the current version's. Every query here applies that one rule.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class LegalAgreementQueries {

    /**
     * The current versions that need agreement and that a person, named by the condition on {@code u}, has no
     * counting agreement for.
     */
    private static final String PENDING = "SELECT d.id AS document_id, d.slug, d.kind, v.id AS version_id, v.label, "
            + "v.effective_on, v.change_note, EXISTS (SELECT 1 FROM legal_agreement e WHERE e.user_id = u.id "
            + "AND e.document_id = d.id) AS agreed_before "
            + "FROM legal_document d JOIN legal_document_version v ON v.id = d.current_version_id "
            + "JOIN app_user u ON %s "
            + "WHERE d.needs_agreement AND NOT EXISTS (SELECT 1 FROM legal_agreement a "
            + "JOIN legal_document_version av ON av.id = a.version_id "
            + "WHERE a.user_id = u.id AND a.document_id = d.id AND av.agreement_epoch >= v.agreement_epoch) "
            + "ORDER BY d.position, d.slug";

    /**
     * The database.
     */
    @NotNull
    private final JdbcClient jdbc;

    /**
     * Creates the queries.
     *
     * @param jdbc the database
     * @throws NullPointerException if {@code jdbc} is {@code null}
     */
    public LegalAgreementQueries(@NotNull final JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Returns the current versions a person still has to agree to.
     *
     * @param userId the person
     * @return the versions, in the order of the documents
     */
    @NotNull
    @Unmodifiable
    public List<PendingRow> pending(@NotNull final UUID userId) {
        return this.jdbc.sql(PENDING.formatted("u.id = ?")).param(userId).query(LegalAgreementQueries::pending)
                .list();
    }

    /**
     * Returns the current versions a person, named by account name, still has to agree to.
     *
     * @param username the account name
     * @return the versions, in the order of the documents; empty for an unknown name
     */
    @NotNull
    @Unmodifiable
    public List<PendingRow> pendingByUsername(@NotNull final String username) {
        return this.jdbc.sql(PENDING.formatted("u.username = ?")).param(username)
                .query(LegalAgreementQueries::pending).list();
    }

    /**
     * Locks an active account until the transaction ends, so it cannot be deleted while an agreement of it is
     * recorded.
     *
     * @param userId the person
     * @return {@code true} if the account exists and is active; {@code false} also after waiting for its deletion
     */
    public boolean lockActivePerson(@NotNull final UUID userId) {
        return this.jdbc.sql("SELECT id FROM app_user WHERE id = ? AND state = 'ACTIVE' FOR UPDATE").param(userId)
                .query(UUID.class).optional().isPresent();
    }

    /**
     * Tells whether a person agreed to a version already.
     *
     * @param userId    the person
     * @param versionId the version
     * @return {@code true} if an agreement exists
     */
    public boolean exists(@NotNull final UUID userId, @NotNull final UUID versionId) {
        return this.jdbc.sql("SELECT COUNT(*) FROM legal_agreement WHERE user_id = ? AND version_id = ?")
                .params(userId, versionId).query(Long.class).single() > 0;
    }

    /**
     * Records an agreement.
     *
     * @param row the agreement
     */
    public void insert(@NotNull final AgreementRow row) {
        this.jdbc.sql("INSERT INTO legal_agreement (id, user_id, document_id, version_id, label, language, "
                        + "body_sha256, accepted_at, via) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(row.id(), row.userId(), row.documentId(), row.versionId(), row.label(), row.language(),
                        row.sha256(), Timestamp.from(row.acceptedAt()), row.via())
                .update();
    }

    /**
     * Returns every agreement of a person, with whether it counts for the document's current version.
     *
     * @param userId the person
     * @return the agreements, newest first
     */
    @NotNull
    @Unmodifiable
    public List<MineRow> mine(@NotNull final UUID userId) {
        return this.jdbc.sql("SELECT d.slug, a.label, a.language, a.body_sha256, a.accepted_at, "
                        + "(cv.id IS NOT NULL AND av.agreement_epoch >= cv.agreement_epoch) AS valid "
                        + "FROM legal_agreement a JOIN legal_document d ON d.id = a.document_id "
                        + "JOIN legal_document_version av ON av.id = a.version_id "
                        + "LEFT JOIN legal_document_version cv ON cv.id = d.current_version_id "
                        + "WHERE a.user_id = ? ORDER BY a.accepted_at DESC, d.slug")
                .param(userId)
                .query((row, number) -> new MineRow(row.getString("slug"), row.getString("label"),
                        row.getString("language"), row.getString("body_sha256"),
                        row.getTimestamp("accepted_at").toInstant(), row.getBoolean("valid")))
                .list();
    }

    /**
     * Returns the agreements that count for a round of a document, newest first.
     *
     * @param documentId the document
     * @param epoch      the round of the version asked about
     * @return the agreements with the account they belong to; a person may appear more than once
     */
    @NotNull
    @Unmodifiable
    public List<AgreedRow> agreed(@NotNull final UUID documentId, final int epoch) {
        return this.jdbc.sql("SELECT u.username, u.display_name, a.label, a.language, a.body_sha256, a.accepted_at "
                        + "FROM legal_agreement a JOIN app_user u ON u.id = a.user_id "
                        + "JOIN legal_document_version av ON av.id = a.version_id "
                        + "WHERE a.document_id = ? AND av.agreement_epoch >= ? "
                        + "ORDER BY a.accepted_at DESC, u.username")
                .params(documentId, epoch)
                .query((row, number) -> new AgreedRow(row.getString("username"), row.getString("display_name"),
                        row.getString("label"), row.getString("language"), row.getString("body_sha256"),
                        row.getTimestamp("accepted_at").toInstant()))
                .list();
    }

    /**
     * Returns the active accounts.
     *
     * @return account name and display name of every active account, by account name
     */
    @NotNull
    @Unmodifiable
    public List<PersonRow> activePeople() {
        return this.jdbc.sql("SELECT username, display_name FROM app_user WHERE state = 'ACTIVE' ORDER BY username")
                .query((row, number) -> new PersonRow(row.getString("username"), row.getString("display_name")))
                .list();
    }

    /**
     * Reads a pending row.
     *
     * @param row    the result
     * @param number the row's number
     * @return the pending version
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static PendingRow pending(@NotNull final ResultSet row, final int number) throws SQLException {
        return new PendingRow(row.getObject("document_id", UUID.class), row.getString("slug"),
                row.getString("kind"), row.getObject("version_id", UUID.class), row.getString("label"),
                row.getObject("effective_on", LocalDate.class), row.getString("change_note"),
                row.getBoolean("agreed_before"));
    }

    /**
     * A current version a person still has to agree to.
     *
     * @param documentId   the document
     * @param slug         the document's slug
     * @param kind         the document's kind
     * @param versionId    the current version
     * @param label        its label
     * @param effectiveAt  the day it applies from, or {@code null}
     * @param changeNote   its change note, or {@code null}
     * @param agreedBefore whether the person agreed to an earlier version of the document
     */
    public record PendingRow(@NotNull UUID documentId, @NotNull String slug, @NotNull String kind,
                             @NotNull UUID versionId, @NotNull String label,
                             @Nullable LocalDate effectiveAt,
                             @Nullable String changeNote, boolean agreedBefore) {
    }

    /**
     * An agreement to record.
     *
     * @param id         the id
     * @param userId     the person
     * @param documentId the document
     * @param versionId  the version
     * @param label      the version's label at the time
     * @param language   the language read
     * @param sha256     the hash of the text read
     * @param acceptedAt when
     * @param via        how: {@code SESSION}, {@code TOKEN}, {@code AGENT} or {@code SERVER}
     */
    public record AgreementRow(@NotNull UUID id, @NotNull UUID userId, @NotNull UUID documentId,
                               @NotNull UUID versionId, @NotNull String label, @NotNull String language,
                               @NotNull String sha256, @NotNull Instant acceptedAt, @NotNull String via) {
    }

    /**
     * An agreement of the asking person.
     *
     * @param slug       the document's slug
     * @param label      the label
     * @param language   the language
     * @param sha256     the hash
     * @param acceptedAt when
     * @param valid      whether it counts for the current version
     */
    public record MineRow(@NotNull String slug, @NotNull String label, @NotNull String language,
                          @NotNull String sha256, @NotNull Instant acceptedAt, boolean valid) {
    }

    /**
     * An agreement with its account.
     *
     * @param username    the account name
     * @param displayName the display name
     * @param label       the label
     * @param language    the language
     * @param sha256      the hash
     * @param acceptedAt  when
     */
    public record AgreedRow(@NotNull String username, @NotNull String displayName, @NotNull String label,
                            @NotNull String language, @NotNull String sha256, @NotNull Instant acceptedAt) {
    }

    /**
     * An active account.
     *
     * @param username    the account name
     * @param displayName the display name
     */
    public record PersonRow(@NotNull String username, @NotNull String displayName) {
    }
}
