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
 * The saved export settings of one project: the table {@code project_export_profile}.
 *
 * <p>A project has a row once someone saved its export settings; a project without one exports each document type in
 * its first format. The formats are kept as written, also the names of formats whose contributing module is disabled
 * in the project or no longer installed, so they come back when the module does. The entity is confined to the
 * transaction that loaded it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExportProfileRepository
 */
@Entity
@Table(name = "project_export_profile")
public class ExportProfileEntity {

    /**
     * The project the settings belong to.
     */
    @Id
    @Column(name = "project_id")
    @Nullable
    private UUID projectId;

    /**
     * The format names per document type, as a compact JSON object of lists keyed {@code <module>:<type>}.
     */
    @Column(name = "formats", nullable = false)
    @Nullable
    private String formats;

    /**
     * When the settings were last saved.
     */
    @Column(name = "updated_at", nullable = false)
    @Nullable
    private Instant updatedAt;

    /**
     * Who saved them last, or {@code null} if the account was removed.
     */
    @Column(name = "updated_by")
    @Nullable
    private UUID updatedBy;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ExportProfileEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates the settings of a project.
     *
     * @param projectId the project
     * @param formats   the format names per document type as a compact JSON object
     * @param updatedAt when they were saved
     * @param updatedBy who saved them
     * @throws NullPointerException if an argument is {@code null}
     */
    public ExportProfileEntity(@NotNull final UUID projectId,
                               @NotNull final String formats,
                               @NotNull final Instant updatedAt,
                               @NotNull final UUID updatedBy) {
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.formats = Objects.requireNonNull(formats, "formats");
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
        this.updatedBy = Objects.requireNonNull(updatedBy, "updatedBy");
    }

    /**
     * Returns the project the settings belong to.
     *
     * @return the project id
     */
    @NotNull
    public UUID projectId() {
        return Objects.requireNonNull(this.projectId, "projectId");
    }

    /**
     * Returns the format names per document type.
     *
     * @return the compact JSON object
     */
    @NotNull
    public String formats() {
        return Objects.requireNonNull(this.formats, "formats");
    }

    /**
     * Returns when the settings were last saved.
     *
     * @return the time
     */
    @NotNull
    public Instant updatedAt() {
        return Objects.requireNonNull(this.updatedAt, "updatedAt");
    }

    /**
     * Returns who saved the settings last.
     *
     * @return the user id, or {@code null} if the account was removed
     */
    @Nullable
    public UUID updatedBy() {
        return this.updatedBy;
    }

    /**
     * Replaces the settings.
     *
     * @param newFormats the format names per document type as a compact JSON object
     * @param now        when they are saved
     * @param user       who saves them
     * @throws NullPointerException if an argument is {@code null}
     */
    public void change(@NotNull final String newFormats, @NotNull final Instant now, @NotNull final UUID user) {
        this.formats = Objects.requireNonNull(newFormats, "newFormats");
        this.updatedAt = Objects.requireNonNull(now, "now");
        this.updatedBy = Objects.requireNonNull(user, "user");
    }
}
