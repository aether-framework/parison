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

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * Stores projects.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectEntity
 */
public interface ProjectRepository extends JpaRepository<ProjectEntity, UUID> {

    /**
     * Returns every project, newest first.
     *
     * @return the projects ordered by creation time, descending, then by id
     */
    @NotNull
    List<ProjectEntity> findAllByOrderByCreatedAtDescIdDesc();

    /**
     * Returns the projects a user may see, newest first: those they are a member of, those a team of theirs has a
     * role in, and those of the organizations they own.
     *
     * @param userId the user
     * @return the projects ordered by creation time, descending, then by id
     */
    @NotNull
    @Query("select p from ProjectEntity p where p.id in "
            + "(select a.projectId from ProjectAccessEntity a where a.userId = :userId) "
            + "order by p.createdAt desc, p.id desc")
    List<ProjectEntity> findByMember(@NotNull @Param("userId") final UUID userId);

    /**
     * Returns the projects of an organization.
     *
     * @param organizationId the organization
     * @return the projects ordered by name, then by id
     */
    @NotNull
    List<ProjectEntity> findByOrganizationIdOrderByNameAscIdAsc(@NotNull final UUID organizationId);

    /**
     * Counts the projects of an organization.
     *
     * @param organizationId the organization
     * @return the number of projects
     */
    long countByOrganizationId(@NotNull final UUID organizationId);

    /**
     * Finds a project and locks its row until the transaction ends.
     *
     * <p>Changes to a project's folder tree take this lock first, so two of them never interleave: names stay unique
     * per folder across two tables, and two moves cannot together form a cycle.
     *
     * @param id the project id
     * @return the locked project, or empty if it does not exist
     */
    @NotNull
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select p from ProjectEntity p where p.id = :id")
    Optional<ProjectEntity> lockById(@NotNull @Param("id") final UUID id);
}
