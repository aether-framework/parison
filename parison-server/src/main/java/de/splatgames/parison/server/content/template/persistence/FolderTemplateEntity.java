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

package de.splatgames.parison.server.content.template.persistence;

import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.content.template.service.FolderTemplates;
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
 * A folder template a server administrator uploaded: its YAML as uploaded, and whether it is offered.
 *
 * <p>The source is checked before it is stored and again whenever it is read, so a template that a newer server
 * reads differently is shown with its problems instead of being applied.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderTemplates
 */
@Entity
@Table(name = "folder_template")
public class FolderTemplateEntity {

    /**
     * The id.
     */
    @Id
    @Column(name = "id")
    @Nullable
    private UUID id;

    /**
     * The template's name as written in it, for sorting.
     */
    @Column(name = "name", nullable = false)
    @Nullable
    private String name;

    /**
     * The YAML as uploaded.
     */
    @Column(name = "source", nullable = false)
    @Nullable
    private String source;

    /**
     * Whether people creating a project are offered it.
     */
    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    /**
     * When it was uploaded.
     */
    @Column(name = "created_at", nullable = false)
    @Nullable
    private Instant createdAt;

    /**
     * Who uploaded it, or {@code null} once that account is gone.
     */
    @Column(name = "created_by")
    @Nullable
    private UUID createdBy;

    /**
     * When it last changed.
     */
    @Column(name = "updated_at", nullable = false)
    @Nullable
    private Instant updatedAt;

    /**
     * Who changed it last, or {@code null} once that account is gone.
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
    protected FolderTemplateEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates an uploaded template, offered from the start.
     *
     * @param id     the id
     * @param name   the template's name as written in it
     * @param source the YAML, already checked
     * @param at     when it is uploaded
     * @param by     who uploads it
     * @throws NullPointerException if an argument is {@code null}
     */
    public FolderTemplateEntity(@NotNull final UUID id,
                                @NotNull final String name,
                                @NotNull final String source,
                                @NotNull final Instant at,
                                @NotNull final UUID by) {
        this.id = Objects.requireNonNull(id, "id");
        this.name = Objects.requireNonNull(name, "name");
        this.source = Objects.requireNonNull(source, "source");
        this.enabled = true;
        this.createdAt = Objects.requireNonNull(at, "at");
        this.createdBy = Objects.requireNonNull(by, "by");
        this.updatedAt = at;
        this.updatedBy = by;
        this.attribute(this.updatedBy);
    }

    /**
     * Returns the id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the template's name as written in it.
     *
     * @return the name
     */
    @NotNull
    public String name() {
        return Objects.requireNonNull(this.name, "name");
    }

    /**
     * Returns the YAML as uploaded.
     *
     * @return the source
     */
    @NotNull
    public String source() {
        return Objects.requireNonNull(this.source, "source");
    }

    /**
     * Tells whether people creating a project are offered the template.
     *
     * @return {@code true} if it is offered
     */
    public boolean enabled() {
        return this.enabled;
    }

    /**
     * Returns when the template was uploaded.
     *
     * @return the instant
     */
    @NotNull
    public Instant createdAt() {
        return Objects.requireNonNull(this.createdAt, "createdAt");
    }

    /**
     * Returns who uploaded the template.
     *
     * @return the account id, or {@code null} once that account is gone
     */
    @Nullable
    public UUID createdBy() {
        return this.createdBy;
    }

    /**
     * Returns when the template last changed.
     *
     * @return the instant
     */
    @NotNull
    public Instant updatedAt() {
        return Objects.requireNonNull(this.updatedAt, "updatedAt");
    }

    /**
     * Returns who changed the template last.
     *
     * @return the account id, or {@code null} once that account is gone
     */
    @Nullable
    public UUID updatedBy() {
        return this.updatedBy;
    }

    /**
     * Returns the optimistic lock version.
     *
     * @return the version
     */
    public long version() {
        return this.version;
    }

    /**
     * Replaces the source with a corrected one.
     *
     * @param newName   the template's name as written in the new source
     * @param newSource the new YAML, already checked
     * @param at        when it changes
     * @param by        who changes it
     * @throws NullPointerException if an argument is {@code null}
     */
    public void replace(@NotNull final String newName,
                        @NotNull final String newSource,
                        @NotNull final Instant at,
                        @NotNull final UUID by) {
        this.name = Objects.requireNonNull(newName, "newName");
        this.source = Objects.requireNonNull(newSource, "newSource");
        this.touch(at, by);
    }

    /**
     * Turns the offer on or off.
     *
     * @param on whether people creating a project are offered the template
     * @param at when it changes
     * @param by who changes it
     * @throws NullPointerException if {@code at} or {@code by} is {@code null}
     */
    public void enable(final boolean on, @NotNull final Instant at, @NotNull final UUID by) {
        this.enabled = on;
        this.touch(at, by);
    }

    /**
     * Records a change.
     *
     * @param at when it changes
     * @param by who changes it
     */
    private void touch(@NotNull final Instant at, @NotNull final UUID by) {
        this.updatedAt = Objects.requireNonNull(at, "at");
        this.updatedBy = Objects.requireNonNull(by, "by");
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
