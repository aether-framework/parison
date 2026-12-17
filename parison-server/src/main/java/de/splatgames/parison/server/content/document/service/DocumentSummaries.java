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

package de.splatgames.parison.server.content.document.service;

import de.splatgames.parison.server.common.actor.AgentReferences;
import de.splatgames.parison.server.content.document.dto.DocumentViews;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.content.folder.persistence.FolderRepository;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.service.UserReferences;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Describes documents for the API: their fields, who last changed them and their progress and open work.
 *
 * <p>A list resolves its users with one query, and the folders of its documents' projects with another. A document's
 * location names only folders above it, which anyone who sees the document sees too, so it never names a folder
 * hidden from the reader. Progress comes from the stored column; documents without one get it
 * computed and stored here, see {@link DocumentProgress#of(DocumentEntity)}, which is why the methods run in a
 * read-write transaction.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentViews.Summary
 */
@Component
public class DocumentSummaries {

    /**
     * Resolves who changed documents.
     */
    @NotNull
    private final UserReferences users;

    /**
     * Reads and computes progress.
     */
    @NotNull
    private final DocumentProgress progress;

    /**
     * Reads the folders documents sit in.
     */
    @NotNull
    private final FolderRepository folders;

    /**
     * Names the agents that made documents' latest changes.
     */
    @NotNull
    private final AgentReferences agents;

    /**
     * Creates the component.
     *
     * @param users    resolves who changed documents
     * @param progress reads and computes progress
     * @param folders  reads the folders documents sit in
     * @param agents   names the agents that made documents' latest changes
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentSummaries(@NotNull final UserReferences users,
                             @NotNull final DocumentProgress progress,
                             @NotNull final FolderRepository folders,
                             @NotNull final AgentReferences agents) {
        this.users = Objects.requireNonNull(users, "users");
        this.progress = Objects.requireNonNull(progress, "progress");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.agents = Objects.requireNonNull(agents, "agents");
    }

    /**
     * Describes documents.
     *
     * @param documents the documents
     * @return the summaries in the same order
     */
    @NotNull
    @Unmodifiable
    @Transactional
    public List<DocumentViews.Summary> of(@NotNull final List<DocumentEntity> documents) {
        final Map<UUID, AccountViews.UserReference> references = this.users.of(documents.stream()
                .map(DocumentEntity::updatedBy).filter(Objects::nonNull).toList());
        final Map<UUID, FolderEntity> places = this.foldersOf(documents);
        final AgentReferences.Lookup lookup = this.agents.lookup(documents.stream()
                .map(DocumentEntity::attribution).toList());
        return documents.stream().map(document -> this.summary(document,
                document.updatedBy() == null ? null : references.get(document.updatedBy()), lookup, places))
                .toList();
    }

    /**
     * Describes one document.
     *
     * @param document the document
     * @return the summary
     */
    @NotNull
    @Transactional
    public DocumentViews.Summary of(@NotNull final DocumentEntity document) {
        return this.summary(document, this.users.find(document.updatedBy()),
                this.agents.lookup(List.of(document.attribution())), this.foldersOf(List.of(document)));
    }

    /**
     * Describes a document with its content.
     *
     * @param read the document and its content
     * @return the description
     */
    @NotNull
    @Transactional
    public DocumentViews.Document of(@NotNull final DocumentContent read) {
        return new DocumentViews.Document(this.of(read.document()), read.content(),
                read.headOnly() ? "head" : null);
    }

    /**
     * Describes a document whose user is resolved.
     *
     * <p>An agent that made the latest change for that person is named in the reference, so a client tells it from a
     * change the person made themselves.</p>
     *
     * @param document  the document
     * @param person    who last changed it, or {@code null} if nobody is recorded
     * @param agents    names the agent of the latest change
     * @param places    the folders of the document's project, by id
     * @return the summary
     */
    @NotNull
    private DocumentViews.Summary summary(@NotNull final DocumentEntity document,
                                          @Nullable final AccountViews.UserReference person,
                                          @NotNull final AgentReferences.Lookup agents,
                                          @NotNull final Map<UUID, FolderEntity> places) {
        final AccountViews.UserReference updatedBy = person == null || document.updatedBy() == null ? person
                : person.via(agents.view(document.attribution(), document.updatedBy(), person.displayName()));
        final DocumentProgress.Report report = this.progress.of(document);
        return new DocumentViews.Summary(document.id(), document.moduleId(), document.typeName(), document.name(),
                document.dataVersion(), document.updatedAt(), updatedBy, document.version(),
                report.progress().stream().map(DocumentViews.Progress::of).toList(),
                report.work().stream().map(DocumentViews.Work::of).toList(), document.folderId(),
                location(document.folderId(), places), document.saveId());
    }

    /**
     * Reads the folders of the projects some documents belong to.
     *
     * @param documents the documents
     * @return the folders, by id; empty if every document is at the top of its project
     */
    @NotNull
    private Map<UUID, FolderEntity> foldersOf(@NotNull final List<DocumentEntity> documents) {
        if (documents.stream().allMatch(document -> document.folderId() == null)) {
            return Map.of();
        }
        final Map<UUID, FolderEntity> byId = new HashMap<>();
        for (final FolderEntity folder : this.folders.findByProjectIdIn(documents.stream()
                .map(DocumentEntity::projectId).collect(Collectors.toSet()))) {
            byId.put(folder.id(), folder);
        }
        return byId;
    }

    /**
     * Returns where a folder is, for people.
     *
     * @param folderId the folder, or {@code null} for the top
     * @param places   the folders of the project, by id
     * @return the folder names from the top down, joined by {@link FolderLens#SEPARATOR}; empty at the top
     */
    @NotNull
    static String location(@Nullable final UUID folderId,
                           @NotNull final Map<UUID, FolderEntity> places) {
        final List<String> names = new ArrayList<>();
        UUID current = folderId;
        while (current != null && names.size() <= places.size()) {
            final FolderEntity folder = places.get(current);
            if (folder == null) {
                break;
            }
            names.add(folder.name());
            current = folder.parentId();
        }
        Collections.reverse(names);
        return String.join(FolderLens.SEPARATOR, names);
    }
}
