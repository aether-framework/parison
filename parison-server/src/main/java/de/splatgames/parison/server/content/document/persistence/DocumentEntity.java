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

package de.splatgames.parison.server.content.document.persistence;

import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.content.document.service.DocumentProgress;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.DocumentWork;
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
 * A stored document: the table {@code document}.
 *
 * <p>The content is the module's data as compact JSON in the data version {@link #dataVersion()} names. The entity is
 * mutable and confined to the transaction that loaded it; {@link DocumentService} is the only code that changes it.
 * {@link #version()} is Hibernate's optimistic lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentRepository
 */
@Entity
@Table(name = "document")
public class DocumentEntity {

    /**
     * The document id, a version 7 UUID.
     */
    @Id
    @Nullable
    private UUID id;

    /**
     * The project the document belongs to.
     */
    @Column(name = "project_id", nullable = false)
    @Nullable
    private UUID projectId;

    /**
     * The id of the module that owns the document type.
     */
    @Column(name = "module_id", nullable = false, length = 64)
    @Nullable
    private String moduleId;

    /**
     * The name of the document type within its module.
     */
    @Column(name = "type_name", nullable = false, length = 64)
    @Nullable
    private String typeName;

    /**
     * The name users see.
     */
    @Column(name = "name", nullable = false, length = 100)
    @Nullable
    private String name;

    /**
     * The name's {@linkplain EntryNames#key(String) key}, which names are compared by.
     */
    @Column(name = "name_key", nullable = false, length = 400)
    @Nullable
    private String nameKey;

    /**
     * The folder the document sits in, or {@code null} at the top of the project.
     */
    @Column(name = "folder_id")
    @Nullable
    private UUID folderId;

    /**
     * The data version of {@link #content}.
     */
    @Column(name = "data_version", nullable = false)
    private int dataVersion;

    /**
     * The module's data as compact JSON.
     */
    @Column(name = "content", nullable = false)
    @Nullable
    private String content;

    /**
     * When the document was created.
     */
    @Column(name = "created_at", nullable = false)
    @Nullable
    private Instant createdAt;

    /**
     * When the document was last changed.
     */
    @Column(name = "updated_at", nullable = false)
    @Nullable
    private Instant updatedAt;

    /**
     * The user who last created, changed or renamed the document, or {@code null} if no user did: rows written before
     * users were recorded, and accounts that were removed.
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
     * The progress the module reported for {@link #content}, as the compact JSON {@link DocumentProgress} writes, or
     * {@code null} while it has not been computed.
     */
    @Column(name = "progress")
    @Nullable
    private String progress;

    /**
     * The open work the module reported for {@link #content}, as the compact JSON
     * {@link DocumentWork} writes, or {@code null} while it has not
     * been computed.
     */
    @Column(name = "work")
    @Nullable
    private String work;

    /**
     * The optimistic lock version, raised by every saved change.
     */
    @Version
    @Column(name = "version", nullable = false)
    private long version;

    /**
     * The version of the save that last changed the head of a document stored in parts; 0 until one does, and for
     * documents stored whole.
     */
    @Column(name = "head_revision", nullable = false)
    private long headRevision;

    /**
     * The id its client gave the save recorded in {@link #saveVersion}, or {@code null} if it gave none.
     */
    @Nullable
    @Column(name = "save_id", length = 64)
    private String saveId;

    /**
     * The version the save named by {@link #saveId} produced, or {@code null} if none is recorded. The id stands for
     * the current content only while this is {@link #version}.
     */
    @Nullable
    @Column(name = "save_version")
    private Long saveVersion;

    /**
     * The id its client gave the save that last changed the head of a document stored in parts, or {@code null} if it
     * gave none or something else changed the head last.
     */
    @Nullable
    @Column(name = "head_save_id", length = 64)
    private String headSaveId;

    /**
     * Creates an empty entity; used by Hibernate only.
     */
    protected DocumentEntity() {
        // Hibernate fills the fields.
    }

    /**
     * Creates a new document without a recorded user or progress, as documents stored before either was recorded.
     *
     * @param id          the document id
     * @param projectId   the project
     * @param moduleId    the module that owns the document type
     * @param typeName    the document type name
     * @param name        the name users see
     * @param dataVersion the data version of the content
     * @param content     the content as compact JSON
     * @param now         the creation time
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentEntity(@NotNull final UUID id,
                          @NotNull final UUID projectId,
                          @NotNull final String moduleId,
                          @NotNull final String typeName,
                          @NotNull final String name,
                          final int dataVersion,
                          @NotNull final String content,
                          @NotNull final Instant now) {
        this.id = Objects.requireNonNull(id, "id");
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.moduleId = Objects.requireNonNull(moduleId, "moduleId");
        this.typeName = Objects.requireNonNull(typeName, "typeName");
        this.name = Objects.requireNonNull(name, "name");
        this.nameKey = EntryNames.key(name);
        this.dataVersion = dataVersion;
        this.content = Objects.requireNonNull(content, "content");
        this.createdAt = Objects.requireNonNull(now, "now");
        this.updatedAt = now;
    }

    /**
     * Creates a new document by a user.
     *
     * @param id          the document id
     * @param projectId   the project
     * @param moduleId    the module that owns the document type
     * @param typeName    the document type name
     * @param name        the name users see
     * @param dataVersion the data version of the content
     * @param content     the content as compact JSON
     * @param progress    the progress of the content as compact JSON, or {@code null} if it is not known
     * @param now         the creation time
     * @param user        the user who creates the document, or {@code null} for the server itself
     * @throws NullPointerException if a {@code @NotNull} argument is {@code null}
     */
    public DocumentEntity(@NotNull final UUID id,
                          @NotNull final UUID projectId,
                          @NotNull final String moduleId,
                          @NotNull final String typeName,
                          @NotNull final String name,
                          final int dataVersion,
                          @NotNull final String content,
                          @Nullable final String progress,
                          @NotNull final Instant now,
                          @Nullable final UUID user) {
        this(id, projectId, moduleId, typeName, name, dataVersion, content, progress, null, now, user);
    }

    /**
     * Creates a new document by a user, with its progress and its open work.
     *
     * @param id          the document id
     * @param projectId   the project
     * @param moduleId    the module that owns the document type
     * @param typeName    the document type name
     * @param name        the name users see
     * @param dataVersion the data version of the content
     * @param content     the content as compact JSON
     * @param progress    the progress of the content as compact JSON, or {@code null} if it is not known
     * @param work        the open work of the content as compact JSON, or {@code null} if it is not known
     * @param now         the creation time
     * @param user        the user who creates the document, or {@code null} for the server itself
     * @throws NullPointerException if a {@code @NotNull} argument is {@code null}
     */
    public DocumentEntity(@NotNull final UUID id,
                          @NotNull final UUID projectId,
                          @NotNull final String moduleId,
                          @NotNull final String typeName,
                          @NotNull final String name,
                          final int dataVersion,
                          @NotNull final String content,
                          @Nullable final String progress,
                          @Nullable final String work,
                          @NotNull final Instant now,
                          @Nullable final UUID user) {
        this(id, projectId, moduleId, typeName, name, dataVersion, content, now);
        this.progress = progress;
        this.work = work;
        this.updatedBy = user;
        this.attribute(this.updatedBy);
    }

    /**
     * Returns the document id.
     *
     * @return the id
     */
    @NotNull
    public UUID id() {
        return Objects.requireNonNull(this.id, "id");
    }

    /**
     * Returns the project the document belongs to.
     *
     * @return the project id
     */
    @NotNull
    public UUID projectId() {
        return Objects.requireNonNull(this.projectId, "projectId");
    }

    /**
     * Returns the id of the module that owns the document type.
     *
     * @return the module id
     */
    @NotNull
    public String moduleId() {
        return Objects.requireNonNull(this.moduleId, "moduleId");
    }

    /**
     * Returns the name of the document type within its module.
     *
     * @return the type name
     */
    @NotNull
    public String typeName() {
        return Objects.requireNonNull(this.typeName, "typeName");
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
     * Returns the data version of the content.
     *
     * @return the data version
     */
    public int dataVersion() {
        return this.dataVersion;
    }

    /**
     * Returns the content as compact JSON.
     *
     * @return the content
     */
    @NotNull
    public String content() {
        return Objects.requireNonNull(this.content, "content");
    }

    /**
     * Returns when the document was created.
     *
     * @return the creation time
     */
    @NotNull
    public Instant createdAt() {
        return Objects.requireNonNull(this.createdAt, "createdAt");
    }

    /**
     * Returns when the document was last changed.
     *
     * @return the time of the last change
     */
    @NotNull
    public Instant updatedAt() {
        return Objects.requireNonNull(this.updatedAt, "updatedAt");
    }

    /**
     * Returns the user who last created, changed or renamed the document.
     *
     * @return the user id, or {@code null} if no user is recorded
     */
    @Nullable
    public UUID updatedBy() {
        return this.updatedBy;
    }

    /**
     * Returns the stored progress of the content.
     *
     * @return the progress as compact JSON, or {@code null} while it has not been computed
     */
    @Nullable
    public String progress() {
        return this.progress;
    }

    /**
     * Returns the stored open work of the content.
     *
     * @return the work counts as compact JSON, or {@code null} while they have not been computed
     */
    @Nullable
    public String work() {
        return this.work;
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
     * Replaces the content on behalf of a user.
     *
     * @param newDataVersion the data version of the new content
     * @param newContent     the new content as compact JSON
     * @param newProgress    the progress of the new content as compact JSON, or {@code null} if it is not known
     * @param newWork        the open work of the new content as compact JSON, or {@code null} if it is not known
     * @param now            the time of the change
     * @param user           the user who changes the document, or {@code null} for the server itself
     */
    public void replaceContent(final int newDataVersion,
                               @NotNull final String newContent,
                               @Nullable final String newProgress,
                               @Nullable final String newWork,
                               @NotNull final Instant now,
                               @Nullable final UUID user) {
        this.dataVersion = newDataVersion;
        this.content = newContent;
        this.progress = newProgress;
        this.work = newWork;
        this.updatedAt = now;
        this.updatedBy = user;
        this.attribute(this.updatedBy);
    }

    /**
     * Returns the revision of the head of a document stored in parts: the version of the save that last changed it.
     *
     * @return the head's revision; 0 for a head no save has changed since the document was created, and always 0 for
     *         a document stored whole
     */
    public long headRevision() {
        return this.headRevision;
    }

    /**
     * Records a save of a document stored in parts on behalf of a user: the time, the user, and, if the save changed
     * the head, the head's new content and revision.
     *
     * <p>Every save changes the row, so the optimistic lock raises the version, which becomes the revision of every
     * part the save writes.
     *
     * @param newHead     the head's new content as compact JSON, or {@code null} if the save leaves the head
     * @param newRevision the revision of a changed head: the version the row will have after this save
     * @param now         the time of the save
     * @param user        the user who saves, or {@code null} for the server itself
     */
    public void saveParts(@Nullable final String newHead,
                          final long newRevision,
                          @NotNull final Instant now,
                          @Nullable final UUID user) {
        if (newHead != null) {
            this.content = newHead;
            this.headRevision = newRevision;
            this.headSaveId = null;
        }
        this.updatedAt = now;
        this.updatedBy = user;
        this.attribute(this.updatedBy);
    }

    /**
     * Returns the id its client gave the save that produced the current version.
     *
     * <p>The id is recorded with the version its save produced and counts only while the document has that version.
     * Whatever raises the version afterwards, such as a rename, a move, a live edit or a save without an id, makes
     * it absent without having to clear it.
     *
     * @return the id, or {@code null} if the current version comes from a save without an id or from another change
     */
    @Nullable
    public String saveId() {
        return this.saveVersion != null && this.saveVersion == this.version ? this.saveId : null;
    }

    /**
     * Records the id of the save that is about to be stored; call it with the other changes of that save, before the
     * row is written.
     *
     * @param id the id the client gave the save, or {@code null} if it gave none
     */
    public void savedAs(@Nullable final String id) {
        this.saveId = id;
        this.saveVersion = id == null ? null : this.version + 1;
    }

    /**
     * Returns the id its client gave the save that last changed the head of a document stored in parts.
     *
     * @return the id, or {@code null} if that save had none or something else changed the head last
     */
    @Nullable
    public String headSaveId() {
        return this.headSaveId;
    }

    /**
     * Records the id of the save that changes the head; call it after {@link #saveParts} with a new head.
     *
     * @param id the id the client gave the save, or {@code null} if it gave none
     */
    public void headSavedAs(@Nullable final String id) {
        this.headSaveId = id;
    }

    /**
     * Stores content the module migrated to a newer data version. The meaning stays, so the user who last changed the
     * document stays recorded.
     *
     * @param newDataVersion the data version of the migrated content
     * @param newContent     the migrated content as compact JSON
     * @param newProgress    the progress of the migrated content as compact JSON, or {@code null} if it is not known
     * @param newWork        the open work of the migrated content as compact JSON, or {@code null} if it is not
     *                       known
     * @param now            the time of the migration
     */
    public void migrateContent(final int newDataVersion,
                               @NotNull final String newContent,
                               @Nullable final String newProgress,
                               @Nullable final String newWork,
                               @NotNull final Instant now) {
        this.dataVersion = newDataVersion;
        this.content = newContent;
        this.progress = newProgress;
        this.work = newWork;
        this.updatedAt = now;
    }

    /**
     * Renames the document on behalf of a user.
     *
     * @param newName the new name
     * @param now     the time of the change
     * @param user    the user who renames the document
     */
    public void rename(@NotNull final String newName, @NotNull final Instant now, @NotNull final UUID user) {
        this.name = newName;
        this.nameKey = EntryNames.key(newName);
        this.updatedAt = now;
        this.updatedBy = user;
        this.attribute(this.updatedBy);
    }

    /**
     * Returns the key the document's name is compared by.
     *
     * @return the {@linkplain EntryNames#key(String) key} of {@link #name()}
     */
    @NotNull
    public String nameKey() {
        return Objects.requireNonNull(this.nameKey, "nameKey");
    }

    /**
     * Returns the folder the document sits in.
     *
     * @return the folder id, or {@code null} at the top of the project
     */
    @Nullable
    public UUID folderId() {
        return this.folderId;
    }

    /**
     * Moves the document into another folder on behalf of a user.
     *
     * <p>A move is a change of the document like a rename: it raises {@link #version()}, so a client that read the
     * document before learns of it.
     *
     * @param folder the folder, or {@code null} for the top of the project
     * @param now    the time of the change
     * @param user   the user who moves the document
     */
    public void moveTo(@Nullable final UUID folder, @NotNull final Instant now, @NotNull final UUID user) {
        this.folderId = folder;
        this.updatedAt = now;
        this.updatedBy = user;
        this.attribute(this.updatedBy);
    }

    /**
     * Places a new document in a folder before it is first stored.
     *
     * @param folder the folder, or {@code null} for the top of the project
     * @return this document
     */
    @NotNull
    public DocumentEntity placedIn(@Nullable final UUID folder) {
        this.folderId = folder;
        return this;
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
