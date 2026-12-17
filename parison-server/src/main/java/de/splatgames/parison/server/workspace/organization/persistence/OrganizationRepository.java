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
 * Stores organizations.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OrganizationEntity
 */
public interface OrganizationRepository extends JpaRepository<OrganizationEntity, UUID> {

    /**
     * Returns the organization with a slug.
     *
     * @param slug the slug
     * @return the organization, or empty if none has the slug
     */
    @NotNull
    Optional<OrganizationEntity> findBySlug(@NotNull final String slug);

    /**
     * Locks an organization's row until the transaction ends, so two changes that each check "another owner is left"
     * cannot both pass.
     *
     * @param id the organization id
     * @return the organization, or empty if it does not exist
     */
    @NotNull
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select o from OrganizationEntity o where o.id = :id")
    Optional<OrganizationEntity> lockById(@NotNull @Param("id") final UUID id);

    /**
     * Returns every organization.
     *
     * @return the organizations ordered by name, then by slug
     */
    @NotNull
    List<OrganizationEntity> findAllByOrderByNameAscSlugAsc();

    /**
     * Returns the organizations a person belongs to.
     *
     * @param userId the person
     * @return the organizations ordered by name, then by slug
     */
    @NotNull
    @Query("select o from OrganizationEntity o where o.id in "
            + "(select m.organizationId from OrganizationMemberEntity m where m.userId = :userId) "
            + "order by o.name asc, o.slug asc")
    List<OrganizationEntity> findByMember(@NotNull @Param("userId") final UUID userId);
}
