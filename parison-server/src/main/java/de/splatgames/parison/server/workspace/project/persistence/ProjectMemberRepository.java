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

import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores project memberships.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectMemberEntity
 */
public interface ProjectMemberRepository extends JpaRepository<ProjectMemberEntity, UUID> {

    /**
     * Returns a user's membership in a project.
     *
     * @param projectId the project
     * @param userId    the user
     * @return the membership, or empty if the user is no member
     */
    @NotNull
    Optional<ProjectMemberEntity> findByProjectIdAndUserId(@NotNull final UUID projectId, @NotNull final UUID userId);

    /**
     * Returns the members of a project.
     *
     * @param projectId the project
     * @return the memberships in no particular order
     */
    @NotNull
    List<ProjectMemberEntity> findByProjectId(@NotNull final UUID projectId);

    /**
     * Counts the members of a project with a role.
     *
     * @param projectId the project
     * @param role      the role
     * @return the number of members with that role
     */
    long countByProjectIdAndRole(@NotNull final UUID projectId, @NotNull final ProjectRole role);
}
