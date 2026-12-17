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
package de.splatgames.parison.server.platform.legal.document.persistence;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Reads and writes the tables of the operator's legal documents: {@code legal_document},
 * {@code legal_document_version} and {@code legal_document_text}.
 *
 * <p>Plain SQL that runs on PostgreSQL and on H2 in its PostgreSQL mode. The callers run every method inside their
 * transaction; {@link #lockDocument(String)} takes the row lock that orders a publish against an agreement to the
 * same document.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Repository
public class LegalDocumentQueries {

    /**
     * The columns of a document row.
     */
    private static final String DOCUMENT_COLUMNS = "id, slug, kind, needs_agreement, public_reading, position, "
            + "current_version_id, created_at";

    /**
     * The columns of a version row.
     */
    private static final String VERSION_COLUMNS = "id, document_id, label, state, reagree, agreement_epoch, "
            + "effective_on, change_note, created_at, published_at, revision, first_current_at";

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
    public LegalDocumentQueries(@NotNull final JdbcClient jdbc) {
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Tells whether a text can be stored. PostgreSQL refuses U+0000 and half a surrogate pair with an error, so no
     * stored row can hold them and a search for them finds nothing.
     *
     * @param text the text
     * @return {@code false} if the text holds U+0000 or an unpaired surrogate
     */
    public static boolean storable(@NotNull final String text) {
        return text.codePoints().noneMatch(point -> point == 0
                || (point >= Character.MIN_SURROGATE && point <= Character.MAX_SURROGATE));
    }

    /**
     * Returns every document in its order.
     *
     * @return the documents, by position and then slug
     */
    @NotNull
    @Unmodifiable
    public List<DocumentRow> documents() {
        return this.jdbc.sql("SELECT " + DOCUMENT_COLUMNS + " FROM legal_document ORDER BY position, slug")
                .query(LegalDocumentQueries::document).list();
    }

    /**
     * Finds a document by slug.
     *
     * @param slug the slug
     * @return the document, or empty
     */
    @NotNull
    public Optional<DocumentRow> document(@NotNull final String slug) {
        if (!storable(slug)) {
            return Optional.empty();
        }
        return this.jdbc.sql("SELECT " + DOCUMENT_COLUMNS + " FROM legal_document WHERE slug = ?").param(slug)
                .query(LegalDocumentQueries::document).optional();
    }

    /**
     * Finds a document by slug and locks its row until the transaction ends, so publishing and agreeing to the same
     * document take turns.
     *
     * @param slug the slug
     * @return the document, or empty
     */
    @NotNull
    public Optional<DocumentRow> lockDocument(@NotNull final String slug) {
        if (!storable(slug)) {
            return Optional.empty();
        }
        return this.jdbc.sql("SELECT " + DOCUMENT_COLUMNS + " FROM legal_document WHERE slug = ? FOR UPDATE")
                .param(slug).query(LegalDocumentQueries::document).optional();
    }

    /**
     * Returns the largest position of any document.
     *
     * @return the largest position, or {@code -1} without documents
     */
    public int maxPosition() {
        return this.jdbc.sql("SELECT COALESCE(MAX(position), -1) FROM legal_document").query(Integer.class).single();
    }

    /**
     * Inserts a document.
     *
     * @param row       the document, without a current version
     * @param createdBy the account that created it
     */
    public void insertDocument(@NotNull final DocumentRow row, @NotNull final UUID createdBy) {
        this.jdbc.sql("INSERT INTO legal_document (id, slug, kind, needs_agreement, public_reading, position, "
                        + "current_version_id, created_at, created_by) VALUES (?, ?, ?, ?, ?, ?, NULL, ?, ?)")
                .params(row.id(), row.slug(), row.kind(), row.needsAgreement(), row.publicReading(), row.position(),
                        Timestamp.from(row.createdAt()), createdBy)
                .update();
    }

    /**
     * Updates the properties of a document.
     *
     * @param row the document with its new properties
     */
    public void updateDocument(@NotNull final DocumentRow row) {
        this.jdbc.sql("UPDATE legal_document SET kind = ?, needs_agreement = ?, public_reading = ?, position = ? "
                        + "WHERE id = ?")
                .params(row.kind(), row.needsAgreement(), row.publicReading(), row.position(), row.id()).update();
    }

    /**
     * Makes a version the current one of its document, and remembers when it became that for the first time.
     *
     * @param documentId the document
     * @param versionId  the version
     * @param now        the time
     */
    public void setCurrent(@NotNull final UUID documentId, @NotNull final UUID versionId,
                           @NotNull final Instant now) {
        this.jdbc.sql("UPDATE legal_document_version SET first_current_at = ? WHERE id = ? "
                + "AND first_current_at IS NULL").params(Timestamp.from(now), versionId).update();
        this.jdbc.sql("UPDATE legal_document SET current_version_id = ? WHERE id = ?").params(versionId, documentId)
                .update();
    }

    /**
     * Deletes a document with its versions and texts.
     *
     * @param documentId the document
     */
    public void deleteDocument(@NotNull final UUID documentId) {
        this.jdbc.sql("DELETE FROM legal_document WHERE id = ?").param(documentId).update();
    }

    /**
     * Tells whether any document needs agreement and has a current version, the condition under which the gate has
     * anything to ask.
     *
     * @return {@code true} if such a document exists
     */
    public boolean anyAgreementNeeded() {
        return this.jdbc.sql("SELECT COUNT(*) FROM legal_document WHERE needs_agreement "
                + "AND current_version_id IS NOT NULL").query(Long.class).single() > 0;
    }

    /**
     * Returns the versions of a document.
     *
     * @param documentId the document
     * @return its versions, oldest first
     */
    @NotNull
    @Unmodifiable
    public List<VersionRow> versions(@NotNull final UUID documentId) {
        return this.jdbc.sql("SELECT " + VERSION_COLUMNS + " FROM legal_document_version WHERE document_id = ? "
                        + "ORDER BY created_at, label")
                .param(documentId).query(LegalDocumentQueries::version).list();
    }

    /**
     * Finds a version of a document by label.
     *
     * @param documentId the document
     * @param label      the label
     * @return the version, or empty
     */
    @NotNull
    public Optional<VersionRow> version(@NotNull final UUID documentId, @NotNull final String label) {
        if (!storable(label)) {
            return Optional.empty();
        }
        return this.jdbc.sql("SELECT " + VERSION_COLUMNS + " FROM legal_document_version WHERE document_id = ? "
                        + "AND label = ?")
                .params(documentId, label).query(LegalDocumentQueries::version).optional();
    }

    /**
     * Finds a version by id.
     *
     * @param versionId the version
     * @return the version, or empty
     */
    @NotNull
    public Optional<VersionRow> version(@NotNull final UUID versionId) {
        return this.jdbc.sql("SELECT " + VERSION_COLUMNS + " FROM legal_document_version WHERE id = ?")
                .param(versionId).query(LegalDocumentQueries::version).optional();
    }

    /**
     * Returns the highest agreement round of the published versions of a document.
     *
     * @param documentId the document
     * @return the highest round, or {@code 0} without published versions
     */
    public int maxEpoch(@NotNull final UUID documentId) {
        return this.jdbc.sql("SELECT COALESCE(MAX(agreement_epoch), 0) FROM legal_document_version "
                        + "WHERE document_id = ? AND state = 'PUBLISHED'")
                .param(documentId).query(Integer.class).single();
    }

    /**
     * Inserts a draft.
     *
     * @param row       the draft
     * @param createdBy the account that created it
     */
    public void insertVersion(@NotNull final VersionRow row, @NotNull final UUID createdBy) {
        this.jdbc.sql("INSERT INTO legal_document_version (id, document_id, label, state, reagree, agreement_epoch, "
                        + "effective_on, change_note, created_at, created_by, revision) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")
                .params(row.id(), row.documentId(), row.label(), row.state(), row.reagree(), row.agreementEpoch(),
                        row.effectiveAt(), row.changeNote(), Timestamp.from(row.createdAt()), createdBy,
                        row.revision())
                .update();
    }

    /**
     * Sets the change note of a draft and the revision its new texts have.
     *
     * @param versionId  the draft
     * @param changeNote the note, or {@code null}
     * @param revision   the new revision
     */
    public void updateDraft(@NotNull final UUID versionId, @Nullable final String changeNote,
                            @NotNull final UUID revision) {
        this.jdbc.sql("UPDATE legal_document_version SET change_note = ?, revision = ? WHERE id = ? "
                + "AND state = 'DRAFT'").params(changeNote, revision, versionId).update();
    }

    /**
     * Publishes a draft. Only a draft changes; a published version is left as it is.
     *
     * @param versionId   the draft
     * @param reagree     whether everyone must agree again
     * @param epoch       its agreement round
     * @param effectiveAt the day it applies from, or {@code null}
     * @param publishedAt when it is published
     * @param publishedBy who publishes it
     * @return whether a draft was published
     */
    public boolean publish(@NotNull final UUID versionId, final boolean reagree, final int epoch,
                           @Nullable final LocalDate effectiveAt, @NotNull final Instant publishedAt,
                           @NotNull final UUID publishedBy) {
        return this.jdbc.sql("UPDATE legal_document_version SET state = 'PUBLISHED', reagree = ?, "
                        + "agreement_epoch = ?, effective_on = ?, published_at = ?, published_by = ? "
                        + "WHERE id = ? AND state = 'DRAFT'")
                .params(reagree, epoch, effectiveAt, Timestamp.from(publishedAt), publishedBy, versionId)
                .update() == 1;
    }

    /**
     * Deletes a draft with its texts. A published version is never deleted.
     *
     * @param versionId the draft
     * @return whether a draft was deleted
     */
    public boolean deleteDraft(@NotNull final UUID versionId) {
        return this.jdbc.sql("DELETE FROM legal_document_version WHERE id = ? AND state = 'DRAFT'").param(versionId)
                .update() == 1;
    }

    /**
     * Returns the texts of a version.
     *
     * @param versionId the version
     * @return its texts, by language
     */
    @NotNull
    @Unmodifiable
    public List<TextRow> texts(@NotNull final UUID versionId) {
        return this.jdbc.sql("SELECT version_id, language, title, summary, body_md, body_sha256 "
                        + "FROM legal_document_text WHERE version_id = ? ORDER BY language")
                .param(versionId).query((row, number) -> new TextRow(row.getObject("version_id", UUID.class),
                        row.getString("language"), row.getString("title"), row.getString("summary"),
                        row.getString("body_md"), row.getString("body_sha256")))
                .list();
    }

    /**
     * Replaces all texts of a draft.
     *
     * @param versionId the draft
     * @param texts     the new texts
     */
    public void replaceTexts(@NotNull final UUID versionId, @NotNull final List<TextRow> texts) {
        this.jdbc.sql("DELETE FROM legal_document_text WHERE version_id = ?").param(versionId).update();
        for (final TextRow text : texts) {
            this.jdbc.sql("INSERT INTO legal_document_text (version_id, language, title, summary, body_md, "
                            + "body_sha256) VALUES (?, ?, ?, ?, ?, ?)")
                    .params(versionId, text.language(), text.title(), text.summary(), text.body(), text.sha256())
                    .update();
        }
    }

    /**
     * Reads a time that may be absent.
     *
     * @param row    the row
     * @param column the column
     * @return the time, or {@code null}
     * @throws SQLException if the column cannot be read
     */
    @Nullable
    private static Instant instant(@NotNull final ResultSet row, @NotNull final String column) throws SQLException {
        final Timestamp value = row.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    /**
     * Reads a document row.
     *
     * @param row    the result
     * @param number the row's number
     * @return the document
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static DocumentRow document(@NotNull final ResultSet row, final int number) throws SQLException {
        return new DocumentRow(row.getObject("id", UUID.class), row.getString("slug"), row.getString("kind"),
                row.getBoolean("needs_agreement"), row.getBoolean("public_reading"), row.getInt("position"),
                row.getObject("current_version_id", UUID.class),
                Objects.requireNonNull(instant(row, "created_at"), "created_at"));
    }

    /**
     * Reads a version row.
     *
     * @param row    the result
     * @param number the row's number
     * @return the version
     * @throws SQLException if a column cannot be read
     */
    @NotNull
    private static VersionRow version(@NotNull final ResultSet row, final int number) throws SQLException {
        return new VersionRow(row.getObject("id", UUID.class), row.getObject("document_id", UUID.class),
                row.getString("label"), row.getString("state"), row.getBoolean("reagree"),
                row.getInt("agreement_epoch"), row.getObject("effective_on", LocalDate.class),
                row.getString("change_note"), Objects.requireNonNull(instant(row, "created_at"), "created_at"),
                instant(row, "published_at"), row.getObject("revision", UUID.class),
                instant(row, "first_current_at"));
    }

    /**
     * A row of {@code legal_document}.
     *
     * @param id               the id
     * @param slug             the slug
     * @param kind             the kind's name
     * @param needsAgreement   whether people must agree
     * @param publicReading    whether it is public
     * @param position         its place in the order
     * @param currentVersionId the current version, or {@code null}
     * @param createdAt        when it was created
     */
    public record DocumentRow(@NotNull UUID id, @NotNull String slug, @NotNull String kind, boolean needsAgreement,
                              boolean publicReading, int position, @Nullable UUID currentVersionId,
                              @NotNull Instant createdAt) {
    }

    /**
     * A row of {@code legal_document_version}.
     *
     * @param id             the id
     * @param documentId     the document
     * @param label          the label
     * @param state          {@code DRAFT} or {@code PUBLISHED}
     * @param reagree        whether publishing asked everyone again
     * @param agreementEpoch the agreement round, {@code 0} for a draft
     * @param effectiveAt    the day it applies from, or {@code null}
     * @param changeNote     the change note, or {@code null}
     * @param createdAt      when the draft was created
     * @param publishedAt    when it was published, or {@code null}
     * @param revision       names the texts a draft holds: a new random value at every save
     * @param firstCurrentAt when it became current for the first time, or {@code null} if it never was
     */
    public record VersionRow(@NotNull UUID id, @NotNull UUID documentId, @NotNull String label,
                             @NotNull String state, boolean reagree, int agreementEpoch,
                             @Nullable LocalDate effectiveAt, @Nullable String changeNote, @NotNull Instant createdAt,
                             @Nullable Instant publishedAt, @NotNull UUID revision,
                             @Nullable Instant firstCurrentAt) {

        /**
         * Tells whether the version is published.
         *
         * @return {@code true} once published
         */
        public boolean published() {
            return "PUBLISHED".equals(this.state);
        }
    }

    /**
     * A row of {@code legal_document_text}.
     *
     * @param versionId the version
     * @param language  the language
     * @param title     the title
     * @param summary   the summary, or {@code null}
     * @param body      the Markdown text
     * @param sha256    the hash of the normalized text
     */
    public record TextRow(@NotNull UUID versionId, @NotNull String language, @NotNull String title,
                          @Nullable String summary, @NotNull String body, @NotNull String sha256) {
    }
}
