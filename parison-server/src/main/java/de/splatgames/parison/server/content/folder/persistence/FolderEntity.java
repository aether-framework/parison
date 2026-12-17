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

package de.splatgames.parison.server.content.folder.persistence;

import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.common.names.EntryNames;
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
 * A folder of a project: the table {@code folder}.
 *
 * <p>The id never changes; the name and the parent do. Two restriction flags say whether the folder's
 * {@linkplain FolderRuleEntity rules} limit who sees or changes it and everything below it. The entity is mutable and
 * confined to the transaction that loaded it; {@link #version()} is Hibernate's optimistic lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderRepository
 */
@Entity
@Table(name = "folder")
public class FolderEntity {

    /**
     * The folder id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The project the folder belongs to.
     */
    @Column(name = "project_id", nullable = false)
    @Nullable
    private UUID projectId;

    /**
     * The folder this one sits in, or {@code null} at the top of the project.
     */
    @Column(name = "parent_id")
    @Nullable
    private UUID parentId;

    /**
     * The name people see.
     */
    @Column(name = "name", nullable = false, length = 100)
    @Nullable
    private String name;

    /**
     * The name's {@linkplain EntryNames#key(String) key}.
     */
    @Column(name = "name_key", nullable = false, length = 400)
    @Nullable
    private String nameKey;

    /**
     * Whether only the people the rules name, and the project's owners and administrators, see the folder.
     */
    @Column(name = "view_restricted", nullable = false)
    private boolean viewRestricted;

    /**
     * Whether only the people the rules name, and the project's owners and administrators, change the folder.
     */
    @Column(name = "change_restricted", nullable = false)
    private boolean changeRestricted;

    /**
     * When the folder was created.
     */
    @Column(name = "created_at", nullable = false)
    @Nullable
    private Instant createdAt;

    /**
     * When the folder was last renamed, moved or given other access.
     */
    @Column(name = "updated_at", nullable = false)
    @Nullable
    private Instant updatedAt;

    /**
     * Who made the last change, or {@code null} if the account was removed.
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
     * The optimistic lock version, raised by every saved change.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected FolderEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates a new folder without restrictions.
     *
     * @param id        the folder id
     * @param projectId the project
     * @param parentId  the parent folder, or {@code null} for the top of the project
     * @param name      the checked name
     * @param now       the creation time
     * @param user      who creates the folder
     * @throws NullPointerException if an argument other than {@code parentId} is {@code null}
     */
    public FolderEntity(@NotNull final UUID id,
                        @NotNull final UUID projectId,
                        @Nullable final UUID parentId,
                        @NotNull final String name,
                        @NotNull final Instant now,
                        @NotNull final UUID user) {
        this.id = Objects.requireNonNull(id, "id");
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.parentId = parentId;
        this.name = Objects.requireNonNull(name, "name");
        this.nameKey = EntryNames.key(name);
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
        this.updatedBy = Objects.requireNonNull(user, "user");
        this.attribute(this.updatedBy);
    }

    /**
     * Returns the folder id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the project the folder belongs to.
     *
     * @return the project id
     */
    @NotNull
    public UUID projectId() {
        return Objects.requireNonNull(this.projectId, "projectId");
    }

    /**
     * Returns the folder this one sits in.
     *
     * @return the parent id, or {@code null} at the top of the project
     */
    @Nullable
    public UUID parentId() {
        return this.parentId;
    }

    /**
     * Returns the name people see.
     *
     * @return the name
     */
    @NotNull
    public String name() {
        return Objects.requireNonNull(this.name, "name");
    }

    /**
     * Returns the key the name is compared by.
     *
     * @return the key
     */
    @NotNull
    public String nameKey() {
        return Objects.requireNonNull(this.nameKey, "nameKey");
    }

    /**
     * Tells whether the folder limits who sees it.
     *
     * @return {@code true} if only the people its view rules name, and owners and administrators, see it
     */
    public boolean viewRestricted() {
        return this.viewRestricted;
    }

    /**
     * Tells whether the folder limits who changes it.
     *
     * @return {@code true} if only the people its change rules name, and owners and administrators, change it
     */
    public boolean changeRestricted() {
        return this.changeRestricted;
    }

    /**
     * Returns when the folder was created.
     *
     * @return the creation time
     */
    @NotNull
    public Instant createdAt() {
        return Objects.requireNonNull(this.createdAt, "createdAt");
    }

    /**
     * Returns when the folder was last changed.
     *
     * @return the time of the last change
     */
    @NotNull
    public Instant updatedAt() {
        return Objects.requireNonNull(this.updatedAt, "updatedAt");
    }

    /**
     * Returns who last changed the folder.
     *
     * @return the user id, or {@code null} if the account was removed
     */
    @Nullable
    public UUID updatedBy() {
        return this.updatedBy;
    }

    /**
     * Returns the optimistic lock version.
     *
     * @return the version to send with a change
     */
    public long version() {
        return this.version;
    }

    /**
     * Renames the folder.
     *
     * @param newName the checked new name
     * @param now     the time of the change
     * @param user    who renames it
     */
    public void rename(@NotNull final String newName, @NotNull final Instant now, @NotNull final UUID user) {
        this.name = newName;
        this.nameKey = EntryNames.key(newName);
        this.touch(now, user);
    }

    /**
     * Moves the folder into another one.
     *
     * @param parent the new parent, or {@code null} for the top of the project
     * @param now    the time of the change
     * @param user   who moves it
     */
    public void moveTo(@Nullable final UUID parent, @NotNull final Instant now, @NotNull final UUID user) {
        this.parentId = parent;
        this.touch(now, user);
    }

    /**
     * Sets whether the folder limits who sees and who changes it.
     *
     * @param view   whether only the people the view rules name see it
     * @param change whether only the people the change rules name change it
     * @param now    the time of the change
     * @param user   who changes it
     */
    public void restrict(final boolean view,
                         final boolean change,
                         @NotNull final Instant now,
                         @NotNull final UUID user) {
        this.viewRestricted = view;
        this.changeRestricted = change;
        this.touch(now, user);
    }

    /**
     * Records a change.
     *
     * @param now  the time of the change
     * @param user who made it
     */
    private void touch(@NotNull final Instant now, @NotNull final UUID user) {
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
