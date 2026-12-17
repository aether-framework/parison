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
 * Stores teams.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TeamEntity
 */
public interface TeamRepository extends JpaRepository<TeamEntity, UUID> {

    /**
     * Returns the teams of an organization.
     *
     * @param organizationId the organization
     * @return the teams ordered by name
     */
    @NotNull
    List<TeamEntity> findByOrganizationIdOrderByNameKeyAsc(@NotNull final UUID organizationId);

    /**
     * Returns the team of an organization with a name, ignoring case.
     *
     * @param organizationId the organization
     * @param nameKey        the lower-case name
     * @return the team, or empty if the organization has none of that name
     */
    @NotNull
    Optional<TeamEntity> findByOrganizationIdAndNameKey(@NotNull final UUID organizationId,
                                                        @NotNull final String nameKey);
}
