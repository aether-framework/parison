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

import de.splatgames.parison.server.workspace.organization.service.OrganizationRole;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.data.jpa.repository.JpaRepository;

/**
 * Stores who belongs to which organization.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OrganizationMemberEntity
 */
public interface OrganizationMemberRepository extends JpaRepository<OrganizationMemberEntity, UUID> {

    /**
     * Returns a person's membership in an organization.
     *
     * @param organizationId the organization
     * @param userId         the person
     * @return the membership, or empty if the person does not belong to it
     */
    @NotNull
    Optional<OrganizationMemberEntity> findByOrganizationIdAndUserId(@NotNull final UUID organizationId,
                                                                    @NotNull final UUID userId);

    /**
     * Returns the members of an organization.
     *
     * @param organizationId the organization
     * @return the memberships in no particular order
     */
    @NotNull
    List<OrganizationMemberEntity> findByOrganizationId(@NotNull final UUID organizationId);

    /**
     * Returns the organizations a person belongs to.
     *
     * @param userId the person
     * @return the memberships in no particular order
     */
    @NotNull
    List<OrganizationMemberEntity> findByUserId(@NotNull final UUID userId);

    /**
     * Counts the members of an organization with a role.
     *
     * @param organizationId the organization
     * @param role           the role
     * @return the number of members with that role
     */
    long countByOrganizationIdAndRole(@NotNull final UUID organizationId, @NotNull final OrganizationRole role);

    /**
     * Counts the members of an organization.
     *
     * @param organizationId the organization
     * @return the number of members
     */
    long countByOrganizationId(@NotNull final UUID organizationId);
}
