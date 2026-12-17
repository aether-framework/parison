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
import de.splatgames.parison.server.workspace.organization.service.OrganizationService;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A person in an organization, with their role there: the table {@code organization_member}.
 *
 * <p>The entity is mutable and confined to the transaction that loaded it; {@link OrganizationService} is the only
 * code that changes it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OrganizationMemberRepository
 */
@Entity
@Table(name = "organization_member")
public class OrganizationMemberEntity {

    /**
     * The row id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The organization.
     */
    @Column(name = "organization_id", nullable = false)
    @Nullable
    private UUID organizationId;

    /**
     * The member.
     */
    @Column(name = "user_id", nullable = false)
    @Nullable
    private UUID userId;

    /**
     * The member's role in the organization.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 16)
    @Nullable
    private OrganizationRole role;

    /**
     * When the person joined the organization.
     */
    @Column(name = "added_at", nullable = false)
    @Nullable
    private Instant addedAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected OrganizationMemberEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates a membership.
     *
     * @param id             the row id
     * @param organizationId the organization
     * @param userId         the member
     * @param role           the member's role
     * @param addedAt        when the person joined
     * @throws NullPointerException if an argument is {@code null}
     */
    public OrganizationMemberEntity(@NotNull final UUID id,
                                    @NotNull final UUID organizationId,
                                    @NotNull final UUID userId,
                                    @NotNull final OrganizationRole role,
                                    @NotNull final Instant addedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.organizationId = Objects.requireNonNull(organizationId, "organizationId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.role = Objects.requireNonNull(role, "role");
        this.addedAt = Objects.requireNonNull(addedAt, "addedAt");
    }

    /**
     * Returns the organization.
     *
     * @return the organization id
     */
    @NotNull
    public UUID organizationId() {
        return Objects.requireNonNull(this.organizationId, "organizationId");
    }

    /**
     * Returns the member.
     *
     * @return the user id
     */
    @NotNull
    public UUID userId() {
        return Objects.requireNonNull(this.userId, "userId");
    }

    /**
     * Returns the member's role in the organization.
     *
     * @return the role
     */
    @NotNull
    public OrganizationRole role() {
        return Objects.requireNonNull(this.role, "role");
    }

    /**
     * Returns when the person joined the organization.
     *
     * @return the time
     */
    @NotNull
    public Instant addedAt() {
        return Objects.requireNonNull(this.addedAt, "addedAt");
    }

    /**
     * Changes the member's role.
     *
     * @param newRole the new role
     */
    public void changeRole(@NotNull final OrganizationRole newRole) {
        this.role = newRole;
    }
}
