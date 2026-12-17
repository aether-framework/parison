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

import de.splatgames.parison.server.workspace.project.service.AccessSource;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serial;
import java.io.Serializable;
import java.util.Objects;
import java.util.UUID;
import org.hibernate.annotations.Immutable;
import org.hibernate.annotations.Synchronize;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One way a person reaches a project: a row of the database view {@code project_access}.
 *
 * <p>The view joins the direct memberships, the roles of teams with their members, and the owners of the organization
 * a project belongs to, who count as owners of the project. It is read only; it changes when those tables do. Queries
 * that limit something to "the projects a person may see" select from it, so a person who reaches a project only
 * through a team sees it as a direct member does. The entity names the tables behind the view, so a query on it first
 * writes pending changes to them, and a membership saved earlier in the same transaction counts.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectAccessRepository
 */
@Entity
@Immutable
@Synchronize({"project", "project_member", "team_project", "team_member", "organization_member"})
@Table(name = "project_access")
@IdClass(ProjectAccessEntity.Key.class)
public class ProjectAccessEntity {

    /**
     * The project.
     */
    @Id
    @Column(name = "project_id")
    @Nullable
    private UUID projectId;

    /**
     * The person.
     */
    @Id
    @Column(name = "user_id")
    @Nullable
    private UUID userId;

    /**
     * The row the access comes from: a project membership, a team's role, or an organization membership.
     */
    @Id
    @Column(name = "source_id")
    @Nullable
    private UUID sourceId;

    /**
     * The role this way gives.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "role")
    @Nullable
    private ProjectRole role;

    /**
     * The kind of way.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "source")
    @Nullable
    private AccessSource source;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ProjectAccessEntity() {
        // Hibernate fills the fields.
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
     * Returns the person.
     *
     * @return the user id
     */
    @NotNull
    public UUID userId() {
        return Objects.requireNonNull(this.userId, "userId");
    }

    /**
     * Returns the row the access comes from.
     *
     * @return the id of the project membership, the team's project role or the organization membership
     */
    @NotNull
    public UUID sourceId() {
        return Objects.requireNonNull(this.sourceId, "sourceId");
    }

    /**
     * Returns the role this way gives.
     *
     * @return the role
     */
    @NotNull
    public ProjectRole role() {
        return Objects.requireNonNull(this.role, "role");
    }

    /**
     * Returns the kind of way.
     *
     * @return the source
     */
    @NotNull
    public AccessSource source() {
        return Objects.requireNonNull(this.source, "source");
    }

    /**
     * The identity of a row: project, person and source row together, since one source row (a team's role) reaches
     * several people and one person reaches a project in several ways.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Key implements Serializable {

        /**
         * The serialization version; keys are never serialized by Parison, but Jakarta Persistence asks for it.
         */
        @Serial
        private static final long serialVersionUID = 1L;

        /**
         * The project.
         */
        @Nullable
        private UUID projectId;

        /**
         * The person.
         */
        @Nullable
        private UUID userId;

        /**
         * The source row.
         */
        @Nullable
        private UUID sourceId;

        /**
         * Creates an empty key; used by Hibernate only.
         */
        public Key() {
            // Hibernate fills the fields.
        }

        /**
         * Compares the three parts.
         *
         * @param other the other object
         * @return {@code true} if it is a key with the same parts
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final Key key && Objects.equals(this.projectId, key.projectId)
                    && Objects.equals(this.userId, key.userId) && Objects.equals(this.sourceId, key.sourceId);
        }

        /**
         * Hashes the three parts.
         *
         * @return the hash
         */
        @Override
        public int hashCode() {
            return Objects.hash(this.projectId, this.userId, this.sourceId);
        }
    }
}
