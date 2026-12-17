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

package de.splatgames.parison.server.workspace.project.persistence;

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
 * A module a project uses: the table {@code project_module}.
 *
 * <p>The entity never changes after it is created; disabling the module deletes it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectModuleRepository
 */
@Entity
@Table(name = "project_module")
public class ProjectModuleEntity {

    /**
     * The row id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The project that uses the module.
     */
    @Column(name = "project_id", nullable = false)
    @Nullable
    private UUID projectId;

    /**
     * The id of the module.
     */
    @Column(name = "module_id", nullable = false, length = 64)
    @Nullable
    private String moduleId;

    /**
     * When the module was enabled.
     */
    @Column(name = "enabled_at", nullable = false)
    @Nullable
    private Instant enabledAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ProjectModuleEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates the record that a project uses a module.
     *
     * @param id        the row id
     * @param projectId the project
     * @param moduleId  the module id
     * @param enabledAt when the module was enabled
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectModuleEntity(@NotNull final UUID id,
                               @NotNull final UUID projectId,
                               @NotNull final String moduleId,
                               @NotNull final Instant enabledAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.moduleId = Objects.requireNonNull(moduleId, "moduleId");
        this.enabledAt = Objects.requireNonNull(enabledAt, "enabledAt");
    }

    /**
     * Returns the project that uses the module.
     *
     * @return the project id
     */
    @NotNull
    public UUID projectId() {
        return Objects.requireNonNull(this.projectId, "projectId");
    }

    /**
     * Returns the id of the module.
     *
     * @return the module id, for example {@code acme.quests}
     */
    @NotNull
    public String moduleId() {
        return Objects.requireNonNull(this.moduleId, "moduleId");
    }

    /**
     * Returns when the module was enabled.
     *
     * @return the time
     */
    @NotNull
    public Instant enabledAt() {
        return Objects.requireNonNull(this.enabledAt, "enabledAt");
    }
}
