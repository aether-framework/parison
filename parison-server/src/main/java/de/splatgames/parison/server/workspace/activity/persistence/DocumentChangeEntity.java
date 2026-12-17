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

package de.splatgames.parison.server.workspace.activity.persistence;

import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.workspace.activity.service.ActivityRecorder;
import de.splatgames.parison.server.workspace.activity.service.ChangeKind;
import de.splatgames.parison.server.workspace.activity.service.ChangeSubject;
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
 * One recorded change of a document or a folder: the table {@code document_change}.
 *
 * <p>The name, module and type are copied at the time of the change, so the row still reads after the document is
 * renamed or deleted; a folder's row carries the folder's id in {@link #documentId()} and no module or type. Only two
 * things change later: {@link #continueAt(Instant)} extends a run of saves, and {@link #folderId()}, the place access
 * is judged by, follows a document when it moves and the parent when a folder is deleted. Rows go when their project
 * is deleted.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActivityRecorder
 */
@Entity
@Table(name = "document_change")
public class DocumentChangeEntity {

    /**
     * The change id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The project of the document.
     */
    @Column(name = "project_id", nullable = false)
    @Nullable
    private UUID projectId;

    /**
     * The document; it may no longer exist.
     */
    @Column(name = "document_id", nullable = false)
    @Nullable
    private UUID documentId;

    /**
     * The document's name after the change.
     */
    @Column(name = "document_name", nullable = false, length = 100)
    @Nullable
    private String documentName;

    /**
     * The module that owns the document type.
     */
    @Column(name = "module_id", length = 64)
    @Nullable
    private String moduleId;

    /**
     * The document type within its module.
     */
    @Column(name = "type_name", length = 64)
    @Nullable
    private String typeName;

    /**
     * The user who made the change, or {@code null} if the account was removed.
     */
    @Column(name = "user_id")
    @Nullable
    private UUID userId;

    /**
     * The connection of the agent that made the change for the person in {@link #userId}, or {@code null} when the
     * person made it themselves.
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
     * What happened.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", nullable = false, length = 16)
    @Nullable
    private ChangeKind kind;

    /**
     * When it happened.
     */
    @Column(name = "changed_at", nullable = false)
    @Nullable
    private Instant changedAt;

    /**
     * Whether the row is about a document or a folder.
     */
    @Enumerated(EnumType.STRING)
    @Column(name = "subject", nullable = false, length = 16)
    @Nullable
    private ChangeSubject subject;

    /**
     * Where the subject is now, for access: a document's folder, or a folder itself; {@code null} at the top of the
     * project. It may name a folder that was deleted; such rows are left to the project's owners and administrators.
     */
    @Column(name = "folder_id")
    @Nullable
    private UUID folderId;

    /**
     * The name before a rename, or {@code null}.
     */
    @Column(name = "previous_name", length = 100)
    @Nullable
    private String previousName;

    /**
     * The folder a move started in, or {@code null} for the top of the project or a change other than a move.
     */
    @Column(name = "from_folder_id")
    @Nullable
    private UUID fromFolderId;

    /**
     * The folder a move ended in, or {@code null} for the top of the project or a change other than a move.
     */
    @Column(name = "to_folder_id")
    @Nullable
    private UUID toFolderId;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected DocumentChangeEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Records a change.
     *
     * @param id           the change id
     * @param projectId    the project of the document
     * @param documentId   the document
     * @param documentName the document's name after the change
     * @param moduleId     the module that owns the document type
     * @param typeName     the document type within its module
     * @param userId       the user who made the change
     * @param kind         what happened
     * @param changedAt    when it happened
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentChangeEntity(@NotNull final UUID id,
                                @NotNull final UUID projectId,
                                @NotNull final UUID documentId,
                                @NotNull final String documentName,
                                @NotNull final String moduleId,
                                @NotNull final String typeName,
                                @NotNull final UUID userId,
                                @NotNull final ChangeKind kind,
                                @NotNull final Instant changedAt) {
        this.id = Objects.requireNonNull(id, "id");
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.documentId = Objects.requireNonNull(documentId, "documentId");
        this.documentName = Objects.requireNonNull(documentName, "documentName");
        this.moduleId = Objects.requireNonNull(moduleId, "moduleId");
        this.typeName = Objects.requireNonNull(typeName, "typeName");
        this.userId = Objects.requireNonNull(userId, "userId");
        this.attribute(this.userId);
        this.kind = Objects.requireNonNull(kind, "kind");
        this.changedAt = Objects.requireNonNull(changedAt, "changedAt");
        this.subject = ChangeSubject.DOCUMENT;
    }

    /**
     * Creates a record of a change to a folder.
     *
     * @param id         the change id
     * @param projectId  the project
     * @param folderId   the folder
     * @param folderName the folder's name after the change
     * @param userId     who made the change
     * @param kind       what happened, one of the {@code FOLDER_} kinds
     * @param changedAt  when
     * @return the record, not yet stored, placed at the folder itself
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static DocumentChangeEntity ofFolder(@NotNull final UUID id,
                                                @NotNull final UUID projectId,
                                                @NotNull final UUID folderId,
                                                @NotNull final String folderName,
                                                @NotNull final UUID userId,
                                                @NotNull final ChangeKind kind,
                                                @NotNull final Instant changedAt) {
        final DocumentChangeEntity change = new DocumentChangeEntity();
        change.id = Objects.requireNonNull(id, "id");
        change.projectId = Objects.requireNonNull(projectId, "projectId");
        change.documentId = Objects.requireNonNull(folderId, "folderId");
        change.documentName = Objects.requireNonNull(folderName, "folderName");
        change.userId = Objects.requireNonNull(userId, "userId");
        change.attribute(change.userId);
        change.kind = Objects.requireNonNull(kind, "kind");
        change.changedAt = Objects.requireNonNull(changedAt, "changedAt");
        change.subject = ChangeSubject.FOLDER;
        change.folderId = folderId;
        return change;
    }

    /**
     * Creates the record of a change of a file.
     *
     * @param id        the change id
     * @param projectId the project
     * @param fileId    the file
     * @param fileName  the file's name at the time of the change
     * @param folderId  the folder the file is in after the change, or {@code null} for the top of the project
     * @param userId    the user who changed it
     * @param kind      what happened, one of the {@code FILE_} kinds
     * @param changedAt when
     * @return the record
     * @throws NullPointerException if an argument other than {@code folderId} is {@code null}
     */
    @NotNull
    public static DocumentChangeEntity ofFile(@NotNull final UUID id,
                                              @NotNull final UUID projectId,
                                              @NotNull final UUID fileId,
                                              @NotNull final String fileName,
                                              @Nullable final UUID folderId,
                                              @NotNull final UUID userId,
                                              @NotNull final ChangeKind kind,
                                              @NotNull final Instant changedAt) {
        final DocumentChangeEntity change = new DocumentChangeEntity();
        change.id = Objects.requireNonNull(id, "id");
        change.projectId = Objects.requireNonNull(projectId, "projectId");
        change.documentId = Objects.requireNonNull(fileId, "fileId");
        change.documentName = Objects.requireNonNull(fileName, "fileName");
        change.userId = Objects.requireNonNull(userId, "userId");
        change.attribute(change.userId);
        change.kind = Objects.requireNonNull(kind, "kind");
        change.changedAt = Objects.requireNonNull(changedAt, "changedAt");
        change.subject = ChangeSubject.FILE;
        change.folderId = folderId;
        return change;
    }

    /**
     * Sets where the subject is, for access.
     *
     * @param folder the folder, or {@code null} for the top of the project
     * @return this record
     */
    @NotNull
    public DocumentChangeEntity at(@Nullable final UUID folder) {
        this.folderId = folder;
        return this;
    }

    /**
     * Describes a rename.
     *
     * @param name the name before the rename
     * @return this record
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public DocumentChangeEntity renamedFrom(@NotNull final String name) {
        this.previousName = Objects.requireNonNull(name, "name");
        return this;
    }

    /**
     * Describes a move.
     *
     * @param from the folder the move started in, or {@code null} for the top of the project
     * @param to   the folder it ended in, or {@code null} for the top of the project
     * @return this record
     */
    @NotNull
    public DocumentChangeEntity movedBetween(@Nullable final UUID from, @Nullable final UUID to) {
        this.fromFolderId = from;
        this.toFolderId = to;
        return this;
    }

    /**
     * Returns the change id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the project of the document.
     *
     * @return the project id
     */
    @NotNull
    public UUID projectId() {
        return Objects.requireNonNull(this.projectId, "projectId");
    }

    /**
     * Returns the document, which may no longer exist.
     *
     * @return the document id
     */
    @NotNull
    public UUID documentId() {
        return Objects.requireNonNull(this.documentId, "documentId");
    }

    /**
     * Returns the document's name after the change.
     *
     * @return the name at the time of the change
     */
    @NotNull
    public String documentName() {
        return Objects.requireNonNull(this.documentName, "documentName");
    }

    /**
     * Returns the module that owns the document type.
     *
     * @return the module id, or {@code null} for a folder
     */
    @Nullable
    public String moduleId() {
        return this.moduleId;
    }

    /**
     * Returns the document type within its module.
     *
     * @return the type name, or {@code null} for a folder
     */
    @Nullable
    public String typeName() {
        return this.typeName;
    }

    /**
     * Returns whether the row is about a document or a folder.
     *
     * @return the subject
     */
    @NotNull
    public ChangeSubject subject() {
        return this.subject == null ? ChangeSubject.DOCUMENT : this.subject;
    }

    /**
     * Returns where the subject is now, for access.
     *
     * @return the folder, or {@code null} for the top of the project
     */
    @Nullable
    public UUID folderId() {
        return this.folderId;
    }

    /**
     * Returns the name before a rename.
     *
     * @return the name, or {@code null} if the change is no rename or was recorded without it
     */
    @Nullable
    public String previousName() {
        return this.previousName;
    }

    /**
     * Returns the folder a move started in.
     *
     * @return the folder, or {@code null} for the top of the project or a change other than a move
     */
    @Nullable
    public UUID fromFolderId() {
        return this.fromFolderId;
    }

    /**
     * Returns the folder a move ended in.
     *
     * @return the folder, or {@code null} for the top of the project or a change other than a move
     */
    @Nullable
    public UUID toFolderId() {
        return this.toFolderId;
    }

    /**
     * Returns the user who made the change.
     *
     * @return the user id, or {@code null} if the account was removed
     */
    @Nullable
    public UUID userId() {
        return this.userId;
    }

    /**
     * Returns what happened.
     *
     * @return the kind of change
     */
    @NotNull
    public ChangeKind kind() {
        return Objects.requireNonNull(this.kind, "kind");
    }

    /**
     * Returns when it happened.
     *
     * @return the time of the change
     */
    @NotNull
    public Instant changedAt() {
        return Objects.requireNonNull(this.changedAt, "changedAt");
    }

    /**
     * Moves the change to a later time, when a further save by the same user continues it.
     *
     * @param at the time of the further save
     * @throws NullPointerException if {@code at} is {@code null}
     * @throws IllegalArgumentException if {@code at} is before the change's time
     * @see ActivityRecorder#COALESCE_WINDOW
     */
    public void continueAt(@NotNull final Instant at) {
        Objects.requireNonNull(at, "at");
        if (at.isBefore(this.changedAt())) {
            throw new IllegalArgumentException("A change cannot move back in time, from " + this.changedAt() + " to "
                    + at);
        }
        this.changedAt = at;
    }

    /**
     * Returns the agent that made the change for the person in {@link #userId}.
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
