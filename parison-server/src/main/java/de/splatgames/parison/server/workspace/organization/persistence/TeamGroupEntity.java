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
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A group of a sign-in provider whose members belong to a team: the table {@code team_group}.
 *
 * <p>The provider is named by its key, the group by the name the provider sends at sign-in. The entity never changes
 * once stored; {@link TeamGroups} creates and deletes it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TeamGroupRepository
 */
@Entity
@Table(name = "team_group")
public class TeamGroupEntity {

    /**
     * The row id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The team the group's members belong to.
     */
    @Column(name = "team_id", nullable = false)
    @Nullable
    private UUID teamId;

    /**
     * The key of the provider.
     */
    @Column(name = "provider", nullable = false, length = 64)
    @Nullable
    private String provider;

    /**
     * The group as the provider names it.
     */
    @Column(name = "group_name", nullable = false, length = 256)
    @Nullable
    private String groupName;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected TeamGroupEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Maps a provider group to a team.
     *
     * @param id        the row id
     * @param teamId    the team
     * @param provider  the key of the provider
     * @param groupName the group as the provider names it
     * @throws NullPointerException if an argument is {@code null}
     */
    public TeamGroupEntity(@NotNull final UUID id,
                           @NotNull final UUID teamId,
                           @NotNull final String provider,
                           @NotNull final String groupName) {
        this.id = Objects.requireNonNull(id, "id");
        this.teamId = Objects.requireNonNull(teamId, "teamId");
        this.provider = Objects.requireNonNull(provider, "provider");
        this.groupName = Objects.requireNonNull(groupName, "groupName");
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
     * Returns the key of the provider.
     *
     * @return the provider key
     */
    @NotNull
    public String provider() {
        return Objects.requireNonNull(this.provider, "provider");
    }

    /**
     * Returns the group as the provider names it.
     *
     * @return the group name
     */
    @NotNull
    public String groupName() {
        return Objects.requireNonNull(this.groupName, "groupName");
    }
}
