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

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores which provider groups fill which teams.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TeamGroupEntity
 */
public interface TeamGroupRepository extends JpaRepository<TeamGroupEntity, UUID> {

    /**
     * Returns the groups of a provider that fill teams.
     *
     * @param provider the provider key
     * @return the mappings in no particular order
     */
    @NotNull
    List<TeamGroupEntity> findByProvider(@NotNull final String provider);

    /**
     * Returns the provider groups that fill a team.
     *
     * @param teamId the team
     * @return the mappings ordered by provider, then by group
     */
    @NotNull
    List<TeamGroupEntity> findByTeamIdOrderByProviderAscGroupNameAsc(@NotNull final UUID teamId);

    /**
     * Returns one mapping.
     *
     * @param provider  the provider key
     * @param groupName the group
     * @param teamId    the team
     * @return the mapping, or empty if the group does not fill the team
     */
    @NotNull
    Optional<TeamGroupEntity> findByProviderAndGroupNameAndTeamId(@NotNull final String provider,
                                                                  @NotNull final String groupName,
                                                                  @NotNull final UUID teamId);
}
