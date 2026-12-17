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

import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A stored project: the table {@code project}.
 *
 * <p>The entity is mutable and confined to the transaction that loaded it; {@link ProjectService} is the only code
 * that changes it. {@link #version()} is Hibernate's optimistic lock: a change saved against an outdated version
 * fails instead of overwriting someone else's change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectRepository
 */
@Entity
@Table(name = "project")
public class ProjectEntity {

    /**
     * The project id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The name users see.
     */
    @Column(name = "name", nullable = false, length = 100)
    @Nullable
    private String name;

    /**
     * What the project is, in one line, or {@code null} if it has no description.
     */
    @Column(name = "description", length = 200)
    @Nullable
    private String description;

    /**
     * When the project was created.
     */
    @Column(name = "created_at", nullable = false)
    @Nullable
    private Instant createdAt;

    /**
     * When the project was last changed.
     */
    @Column(name = "updated_at", nullable = false)
    @Nullable
    private Instant updatedAt;

    /**
     * The user who created the project or last changed its name or modules, or {@code null} if none is recorded.
     */
    @Column(name = "updated_by")
    @Nullable
    private UUID updatedBy;

    /**
     * The connection of the agent that made the latest change for the person in {@link #updatedBy}, or {@code null}
     * when the person made it themselves.
     */
    @Nullable
    @Column(name = "agent_connection_id")
    private UUID agentConnectionId;

    /**
     * The agent's name at that time, or {@code null} without an agent.
     */
    @Nullable
    @Column(name = "agent_name", length = Attribution.NAME_LENGTH)
    private String agentName;

    /**
     * The agent's tool call, or {@code null} without an agent or outside a tool call.
     */
    @Nullable
    @Column(name = "agent_call_id")
    private UUID agentCallId;

    /**
     * The organization the project belongs to, or {@code null} if it belongs to the people who own it.
     */
    @Column(name = "organization_id")
    @Nullable
    private UUID organizationId;

    /**
     * The optimistic lock version, raised by every saved change.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * When the project lifted the depth and length limits for exported paths, or {@code null} while they apply.
     */
    @Column(name = "path_limits_lifted_at")
    @Nullable
    private Instant pathLimitsLiftedAt;

    /**
     * Who lifted the limits, or {@code null} while they apply or if the account was removed.
     */
    @Column(name = "path_limits_lifted_by")
    @Nullable
    private UUID pathLimitsLiftedBy;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ProjectEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates a new project.
     *
     * @param id      the project id
     * @param name        the name users see
     * @param description the checked description, or {@code null} for none
     * @param now         the creation time
     * @param creator     the user who creates the project
     * @throws NullPointerException if an argument other than {@code description} is {@code null}
     */
    public ProjectEntity(@NotNull final UUID id,
                         @NotNull final String name,
                         @Nullable final String description,
                         @NotNull final Instant now,
                         @NotNull final UUID creator) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.description = description;
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
        this.updatedBy = Objects.requireNonNull(creator, "creator");
        this.attribute(this.updatedBy);
    }

    /**
     * Returns the project id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the name users see.
     *
     * @return the name
     */
    @NotNull
    public String name() {
        return Objects.requireNonNull(this.name, "name");
    }

    /**
     * Returns what the project is.
     *
     * @return the description, or {@code null} if the project has none
     */
    @Nullable
    public String description() {
        return this.description;
    }

    /**
     * Returns when the project was created.
     *
     * @return the creation time
     */
    @NotNull
    public Instant createdAt() {
        return Objects.requireNonNull(this.createdAt, "createdAt");
    }

    /**
     * Returns when the project was last changed.
     *
     * @return the time of the last change
     */
    @NotNull
    public Instant updatedAt() {
        return Objects.requireNonNull(this.updatedAt, "updatedAt");
    }

    /**
     * Returns the user who created the project or last changed its name or modules.
     *
     * @return the user id, or {@code null} if none is recorded
     */
    @Nullable
    public UUID updatedBy() {
        return this.updatedBy;
    }

    /**
     * Returns the optimistic lock version.
     *
     * @return the version, starting at 0
     */
    public long version() {
        return this.version;
    }

    /**
     * Changes the name and the description of the project.
     *
     * @param newName        the new name
     * @param newDescription the new description, or {@code null} for none
     * @param now            the time of the change
     * @param user           the user who makes the change
     */
    public void change(@NotNull final String newName,
                       @Nullable final String newDescription,
                       @NotNull final Instant now,
                       @NotNull final UUID user) {
        this.name = newName;
        this.description = newDescription;
        this.updatedAt = now;
        this.updatedBy = user;
        this.attribute(this.updatedBy);
    }

    /**
     * Records that the project changed, for example because a module was enabled.
     *
     * @param now  the time of the change
     * @param user the user who made the change
     */
    public void touch(@NotNull final Instant now, @NotNull final UUID user) {
        this.updatedAt = now;
        this.updatedBy = user;
        this.attribute(this.updatedBy);
    }

    /**
     * Returns the organization the project belongs to.
     *
     * @return the organization id, or {@code null} if the project belongs to the people who own it
     */
    @Nullable
    public UUID organizationId() {
        return this.organizationId;
    }

    /**
     * Gives the project to an organization, or to the people who own it.
     *
     * @param organization the organization id, or {@code null} for the people who own it
     * @param now          the time of the change
     * @param user         the user who makes the change
     */
    public void moveTo(@Nullable final UUID organization, @NotNull final Instant now, @NotNull final UUID user) {
        this.organizationId = organization;
        this.updatedAt = now;
        this.updatedBy = user;
        this.attribute(this.updatedBy);
    }

    /**
     * Returns when the project lifted the depth and length limits for exported paths.
     *
     * @return the time, or {@code null} while the limits apply
     */
    @Nullable
    public Instant pathLimitsLiftedAt() {
        return this.pathLimitsLiftedAt;
    }

    /**
     * Returns who lifted the depth and length limits for exported paths.
     *
     * @return the user id, or {@code null} while the limits apply or if the account was removed
     */
    @Nullable
    public UUID pathLimitsLiftedBy() {
        return this.pathLimitsLiftedBy;
    }

    /**
     * Lifts the depth and length limits for exported paths, or makes them apply again.
     *
     * @param lifted whether the limits are lifted
     * @param now    the time of the change
     * @param user   the user who makes the change
     */
    public void liftPathLimits(final boolean lifted, @NotNull final Instant now, @NotNull final UUID user) {
        this.pathLimitsLiftedAt = lifted ? now : null;
        this.pathLimitsLiftedBy = lifted ? user : null;
        this.updatedAt = now;
        this.updatedBy = user;
        this.attribute(this.updatedBy);
    }

    /**
     * Returns the agent that made the latest change for the person in {@link #updatedBy}.
     *
     * @return the attribution; {@link Attribution#NONE} when the person made it themselves
     */
    @NotNull
    public Attribution attribution() {
        return this.agentConnectionId == null || this.agentName == null ? Attribution.NONE
                : new Attribution(this.agentConnectionId, this.agentName, this.agentCallId);
    }

    /**
     * Records the agent acting for a person now, or none, next to that person; called wherever the person column is
     * written, so the two always describe the same change.
     *
     * @param person the person just written, or {@code null}
     */
    private void attribute(@Nullable final UUID person) {
        final Attribution attribution = Attribution.forPerson(person);
        this.agentConnectionId = attribution.connectionId();
        this.agentName = attribution.name();
        this.agentCallId = attribution.callId();
    }
}
