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

package de.splatgames.parison.server.content.archive.persistence;

import de.splatgames.parison.server.content.archive.service.export.ExportLog;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One recorded export of a project: the table {@code project_export}.
 *
 * <p>Rows are written once by {@link ExportLog} and never changed. The token name is a copy, so an entry still says
 * which token pulled the data after the token was revoked. The entity is confined to the transaction that loaded it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectExportRepository
 */
@Entity
@Table(name = "project_export")
public class ProjectExportEntity {

    /**
     * The export id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The exported project.
     */
    @Column(name = "project_id", nullable = false)
    @Nullable
    private UUID projectId;

    /**
     * The user who exported, or {@code null} if the account was removed.
     */
    @Column(name = "user_id")
    @Nullable
    private UUID userId;

    /**
     * Whether the request was authenticated with an API token rather than a browser session.
     */
    @Column(name = "via_token", nullable = false)
    private boolean viaToken;

    /**
     * The name of the API token, or {@code null} for a browser session.
     */
    @Column(name = "token_name", length = 100)
    @Nullable
    private String tokenName;

    /**
     * The format used per document type, as a compact JSON object.
     */
    @Column(name = "formats", nullable = false)
    @Nullable
    private String formats;

    /**
     * When the export happened.
     */
    @Column(name = "exported_at", nullable = false)
    @Nullable
    private Instant exportedAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ProjectExportEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Records an export.
     *
     * @param id         the export id
     * @param projectId  the exported project
     * @param userId     the user who exported
     * @param tokenName  the name of the API token, or {@code null} for a browser session
     * @param formats    the format per document type as a compact JSON object
     * @param exportedAt when the export happened
     * @throws NullPointerException if an argument other than {@code tokenName} is {@code null}
     */
    public ProjectExportEntity(@NotNull final UUID id,
                               @NotNull final UUID projectId,
                               @NotNull final UUID userId,
                               @Nullable final String tokenName,
                               @NotNull final String formats,
                               @NotNull final Instant exportedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.viaToken = tokenName != null;
        this.tokenName = tokenName;
        this.formats = Objects.requireNonNull(formats, "formats");
        this.exportedAt = Objects.requireNonNull(exportedAt, "exportedAt");
    }

    /**
     * Returns the export id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the exported project.
     *
     * @return the project id
     */
    @NotNull
    public UUID projectId() {
        return Objects.requireNonNull(this.projectId, "projectId");
    }

    /**
     * Returns the user who exported.
     *
     * @return the user id, or {@code null} if the account was removed
     */
    @Nullable
    public UUID userId() {
        return this.userId;
    }

    /**
     * Tells whether the export was made with an API token.
     *
     * @return {@code true} for a token, {@code false} for a browser session
     */
    public boolean viaToken() {
        return this.viaToken;
    }

    /**
     * Returns the name of the API token.
     *
     * @return the token name at the time of the export, or {@code null} for a browser session
     */
    @Nullable
    public String tokenName() {
        return this.tokenName;
    }

    /**
     * Returns the format used per document type.
     *
     * @return a compact JSON object from {@code <module>:<type>} to a format name or {@code none}
     */
    @NotNull
    public String formats() {
        return Objects.requireNonNull(this.formats, "formats");
    }

    /**
     * Returns when the export happened.
     *
     * @return the time of the export
     */
    @NotNull
    public Instant exportedAt() {
        return Objects.requireNonNull(this.exportedAt, "exportedAt");
    }
}
