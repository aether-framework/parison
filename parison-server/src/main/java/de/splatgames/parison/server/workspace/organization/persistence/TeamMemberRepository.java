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
 * Stores who belongs to which team.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TeamMemberEntity
 */
public interface TeamMemberRepository extends JpaRepository<TeamMemberEntity, UUID> {

    /**
     * Returns a person's membership in a team.
     *
     * @param teamId the team
     * @param userId the person
     * @return the membership, or empty if the person is not in the team
     */
    @NotNull
    Optional<TeamMemberEntity> findByTeamIdAndUserId(@NotNull final UUID teamId, @NotNull final UUID userId);

    /**
     * Returns the members of a team.
     *
     * @param teamId the team
     * @return the memberships in no particular order
     */
    @NotNull
    List<TeamMemberEntity> findByTeamId(@NotNull final UUID teamId);

    /**
     * Returns the members of several teams.
     *
     * @param teamIds the teams
     * @return the memberships in no particular order
     */
    @NotNull
    List<TeamMemberEntity> findByTeamIdIn(@NotNull final Collection<UUID> teamIds);

    /**
     * Returns a person's team memberships.
     *
     * @param userId the person
     * @return the memberships in no particular order
     */
    @NotNull
    List<TeamMemberEntity> findByUserId(@NotNull final UUID userId);
}
