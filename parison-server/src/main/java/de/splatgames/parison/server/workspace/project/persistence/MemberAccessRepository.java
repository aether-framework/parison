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
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Reads project memberships across projects: a person's memberships, and memberships by their last day.
 *
 * <p>It works on the same table as {@link ProjectMemberRepository}, for the people administration and the job that
 * ends memberships whose last day is over. Every method runs in the caller's transaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectMemberEntity
 */
public interface MemberAccessRepository extends JpaRepository<ProjectMemberEntity, UUID> {

    /**
     * Returns the memberships of a person.
     *
     * @param userId the person's account id
     * @return the memberships, in no particular order
     */
    @NotNull
    List<ProjectMemberEntity> findByUserId(@NotNull final UUID userId);

    /**
     * Returns the membership of a person in a project.
     *
     * @param projectId the project
     * @param userId    the person's account id
     * @return the membership, or empty if the person is no member
     */
    @NotNull
    Optional<ProjectMemberEntity> findByProjectIdAndUserId(@NotNull final UUID projectId, @NotNull final UUID userId);

    /**
     * Returns the members of a project with a role.
     *
     * @param projectId the project
     * @param role      the role
     * @return the memberships, in no particular order
     */
    @NotNull
    List<ProjectMemberEntity> findByProjectIdAndRole(@NotNull final UUID projectId, @NotNull final ProjectRole role);

    /**
     * Counts the members of a project with a role.
     *
     * @param projectId the project
     * @param role      the role
     * @return the number of members
     */
    long countByProjectIdAndRole(@NotNull final UUID projectId, @NotNull final ProjectRole role);

    /**
     * Returns the memberships whose last day is before a day: those that have ended.
     *
     * @param day the day
     * @return the memberships, in no particular order
     */
    @NotNull
    List<ProjectMemberEntity> findByAccessUntilBefore(@NotNull final LocalDate day);

    /**
     * Returns the memberships whose last day is on or before a day.
     *
     * @param day the day
     * @return the memberships, earliest last day first
     */
    @NotNull
    List<ProjectMemberEntity> findByAccessUntilLessThanEqualOrderByAccessUntilAsc(@NotNull final LocalDate day);
}
