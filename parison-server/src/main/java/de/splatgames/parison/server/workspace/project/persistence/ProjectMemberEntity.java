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

import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * A user's role in a project: the table {@code project_member}.
 *
 * <p>The entity is mutable and confined to the transaction that loaded it. {@link ProjectService} changes roles; the
 * people administration sets the last day of access, ends memberships whose last day is over, and removes the
 * memberships of a person who leaves the server.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectMemberRepository
 */
@Entity
@Table(name = "project_member")
public class ProjectMemberEntity {

    /**
     * The row id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The project.
     */
    @Column(name = "project_id", nullable = false)
    @Nullable
    private UUID projectId;

    /**
     * The member.
     */
    @Column(name = "user_id", nullable = false)
    @Nullable
    private UUID userId;

    /**
     * The member's role.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "role", nullable = false, length = 16)
    @Nullable
    private ProjectRole role;

    /**
     * The activities the person who added the member suggested, as a compact JSON array, or {@code null}.
     */
    @Column(name = "suggested_activities")
    @Nullable
    private String suggestedActivities;

    /**
     * The language the person who added the member suggested, or {@code null}.
     */
    @Column(name = "suggested_language")
    @Nullable
    private String suggestedLanguage;

    /**
     * The last day the membership gives access, inclusive; {@code null} for a membership without an end.
     */
    @Column(name = "access_until")
    @Nullable
    private LocalDate accessUntil;

    /**
     * When the owners were told that the access ends soon; {@code null} until then.
     */
    @Column(name = "access_notice_sent_at")
    @Nullable
    private Instant accessNoticeSentAt;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected ProjectMemberEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates a membership.
     *
     * @param id        the row id
     * @param projectId the project
     * @param userId    the member
     * @param role      the member's role
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectMemberEntity(@NotNull final UUID id,
                               @NotNull final UUID projectId,
                               @NotNull final UUID userId,
                               @NotNull final ProjectRole role) {
        this.id = Objects.requireNonNull(id, "id");
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.role = Objects.requireNonNull(role, "role");
    }

    /**
     * Returns the project.
     *
     * @return the project id
     */
    @NotNull
    public UUID projectId() {
        return Objects.requireNonNull(this.projectId, "projectId");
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
     * Returns the member's role.
     *
     * @return the role
     */
    @NotNull
    public ProjectRole role() {
        return Objects.requireNonNull(this.role, "role");
    }

    /**
     * Changes the member's role.
     *
     * @param newRole the new role
     */
    public void changeRole(@NotNull final ProjectRole newRole) {
        this.role = newRole;
    }

    /**
     * Returns the activities the person who added the member suggested.
     *
     * @return the qualified activity ids as a compact JSON array, or {@code null} if nobody suggested any
     */
    @Nullable
    public String suggestedActivities() {
        return this.suggestedActivities;
    }

    /**
     * Returns the language the person who added the member suggested.
     *
     * @return the BCP 47 tag, or {@code null} if nobody suggested one
     */
    @Nullable
    public String suggestedLanguage() {
        return this.suggestedLanguage;
    }

    /**
     * Replaces what the member was suggested to do.
     *
     * @param activities the qualified activity ids as a compact JSON array, or {@code null} for none
     * @param language   the BCP 47 tag, or {@code null} for none
     */
    public void suggest(@Nullable final String activities, @Nullable final String language) {
        this.suggestedActivities = activities;
        this.suggestedLanguage = language;
    }

    /**
     * Returns the last day the membership gives access.
     *
     * @return the day, inclusive, or {@code null} if the membership has no end
     */
    @Nullable
    public LocalDate accessUntil() {
        return this.accessUntil;
    }

    /**
     * Returns when the owners were told that the access ends soon.
     *
     * @return the time, or {@code null} if nobody was told yet
     */
    @Nullable
    public Instant accessNoticeSentAt() {
        return this.accessNoticeSentAt;
    }

    /**
     * Sets the last day the membership gives access; a new day is told about again.
     *
     * @param newAccessUntil the day, inclusive, or {@code null} for no end
     */
    public void changeAccessUntil(@Nullable final LocalDate newAccessUntil) {
        if (!Objects.equals(this.accessUntil, newAccessUntil)) {
            this.accessNoticeSentAt = null;
        }
        this.accessUntil = newAccessUntil;
    }

    /**
     * Records that the owners were told that the access ends soon.
     *
     * @param when when they were told
     */
    public void accessNoticeSent(@NotNull final Instant when) {
        this.accessNoticeSentAt = Objects.requireNonNull(when, "when");
    }
}
