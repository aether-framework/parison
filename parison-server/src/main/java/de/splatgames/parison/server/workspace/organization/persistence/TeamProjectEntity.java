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

package de.splatgames.parison.server.workspace.organization.persistence;

import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectTeams;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A team's role in a project of its organization: the table {@code team_project}.
 *
 * <p>Every member of the team has at least this role in the project. The entity is mutable and confined to the
 * transaction that loaded it; {@link ProjectTeams} is the only code that
 * changes it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TeamProjectRepository
 */
@Entity
@Table(name = "team_project")
public class TeamProjectEntity {

    /**
     * The row id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The team.
     */
    @Column(name = "team_id", nullable = false)
    @Nullable
    private UUID teamId;

    /**
     * The project.
     */
    @Column(name = "project_id", nullable = false)
    @Nullable
    private UUID projectId;

    /**
     * The role the team's members have in the project.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 16)
    @Nullable
    private ProjectRole role;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected TeamProjectEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Gives a team a role in a project.
     *
     * @param id        the row id
     * @param teamId    the team
     * @param projectId the project
     * @param role      the role
     * @throws NullPointerException if an argument is {@code null}
     */
    public TeamProjectEntity(@NotNull final UUID id,
                             @NotNull final UUID teamId,
                             @NotNull final UUID projectId,
                             @NotNull final ProjectRole role) {
        this.id = Objects.requireNonNull(id, "id");
        this.teamId = Objects.requireNonNull(teamId, "teamId");
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.role = Objects.requireNonNull(role, "role");
    }

    /**
     * Returns the row id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the team.
     *
     * @return the team id
     */
    @NotNull
    public UUID teamId() {
        return Objects.requireNonNull(this.teamId, "teamId");
    }

    /**
     * Returns the project.
     *
     * @return the project id
     */
    @NotNull
    public UUID projectId() {
        return Objects.requireNonNull(this.projectId, "projectId");
    }

    /**
     * Returns the role the team's members have in the project.
     *
     * @return the role
     */
    @NotNull
    public ProjectRole role() {
        return Objects.requireNonNull(this.role, "role");
    }

    /**
     * Changes the team's role.
     *
     * @param newRole the new role
     */
    public void changeRole(@NotNull final ProjectRole newRole) {
        this.role = newRole;
    }
}
