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

import de.splatgames.parison.server.workspace.organization.service.TeamGroups;
import de.splatgames.parison.server.workspace.organization.service.TeamService;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A person in a team: the table {@code team_member}.
 *
 * <p>A membership a sign-in provider keeps in step with one of its groups is <em>managed</em>: it names the provider
 * and the group, and the provider may remove it when the person leaves the group. A membership added by hand is
 * managed by nobody and only a person removes it. Adding by hand a person the provider added makes the membership a
 * hand-made one.
 *
 * <p>The entity is mutable and confined to the transaction that loaded it; {@link TeamService} and {@link TeamGroups}
 * are the only code that changes it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TeamMemberRepository
 */
@Entity
@Table(name = "team_member")
public class TeamMemberEntity {

    /**
     * The row id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The team.
     */
    @Column(name = "team_id", nullable = false)
    @Nullable
    private UUID teamId;

    /**
     * The member.
     */
    @Column(name = "user_id", nullable = false)
    @Nullable
    private UUID userId;

    /**
     * The key of the provider that manages the membership, or {@code null} if it was added by hand.
     */
    @Column(name = "managed_by", length = 64)
    @Nullable
    private String managedBy;

    /**
     * The provider group the membership comes from, or {@code null} if it was added by hand.
     */
    @Column(name = "managed_group", length = 256)
    @Nullable
    private String managedGroup;

    /**
     * When the person joined the team.
     */
    @Column(name = "added_at", nullable = false)
    @Nullable
    private Instant addedAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected TeamMemberEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates a membership.
     *
     * @param id           the row id
     * @param teamId       the team
     * @param userId       the member
     * @param managedBy    the key of the provider that manages it, or {@code null} for one added by hand
     * @param managedGroup the provider group it comes from, or {@code null} for one added by hand
     * @param addedAt      when the person joined
     * @throws NullPointerException if {@code id}, {@code teamId}, {@code userId} or {@code addedAt} is {@code null}
     */
    public TeamMemberEntity(@NotNull final UUID id,
                            @NotNull final UUID teamId,
                            @NotNull final UUID userId,
                            @Nullable final String managedBy,
                            @Nullable final String managedGroup,
                            @NotNull final Instant addedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.teamId = Objects.requireNonNull(teamId, "teamId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.managedBy = managedBy;
        this.managedGroup = managedGroup;
        this.addedAt = Objects.requireNonNull(addedAt, "addedAt");
    }

    /**
     * Returns the team.
     *
     * @return the team id
     */
    @NotNull
    public UUID teamId() {
        return Objects.requireNonNull(this.teamId, "teamId");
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
     * Returns the provider that manages the membership.
     *
     * @return the provider key, or {@code null} if the membership was added by hand
     */
    @Nullable
    public String managedBy() {
        return this.managedBy;
    }

    /**
     * Returns the provider group the membership comes from.
     *
     * @return the group name, or {@code null} if the membership was added by hand
     */
    @Nullable
    public String managedGroup() {
        return this.managedGroup;
    }

    /**
     * Returns when the person joined the team.
     *
     * @return the time
     */
    @NotNull
    public Instant addedAt() {
        return Objects.requireNonNull(this.addedAt, "addedAt");
    }

    /**
     * Makes the membership one added by hand, which no provider removes.
     */
    public void keepByHand() {
        this.managedBy = null;
        this.managedGroup = null;
    }
}
