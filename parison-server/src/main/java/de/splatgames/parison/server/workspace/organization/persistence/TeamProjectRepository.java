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

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores the roles teams have in projects.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TeamProjectEntity
 */
public interface TeamProjectRepository extends JpaRepository<TeamProjectEntity, UUID> {

    /**
     * Returns a team's role in a project.
     *
     * @param teamId    the team
     * @param projectId the project
     * @return the record, or empty if the team has no role in the project
     */
    @NotNull
    Optional<TeamProjectEntity> findByTeamIdAndProjectId(@NotNull final UUID teamId, @NotNull final UUID projectId);

    /**
     * Returns the teams that have a role in a project.
     *
     * @param projectId the project
     * @return the records in no particular order
     */
    @NotNull
    List<TeamProjectEntity> findByProjectId(@NotNull final UUID projectId);

    /**
     * Returns the projects some teams have a role in.
     *
     * @param teamIds the teams
     * @return the records in no particular order
     */
    @NotNull
    List<TeamProjectEntity> findByTeamIdIn(@NotNull final Collection<UUID> teamIds);
}
