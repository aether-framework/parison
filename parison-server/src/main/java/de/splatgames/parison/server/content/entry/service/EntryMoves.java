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

package de.splatgames.parison.server.content.entry.service;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.asset.dto.AssetViews;
import de.splatgames.parison.server.content.asset.service.AssetService;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves several folders, documents and files as one change: all of them move, or none does.
 *
 * <p>Each move is the same change a single move makes, with the same checks: the person sees the entry and may change
 * it and the folder it goes into, the version is the one the client read, the name is free there, a folder does not go
 * into itself, the path limits hold, and nothing leaves a folder that only some people see unless the person is
 * exempt. The moves run in the order of the request inside one transaction under the project's lock, so a later move
 * is judged against the earlier ones; the first that is refused rolls all of them back, and the refusal names it in
 * the problem members {@code entry} and {@code id}. The answer gives every entry's place before and after and its new
 * version, so sending the places before back undoes the change in one request.
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderService
 */
@Service
public class EntryMoves {

    /**
     * Moves folders and takes the project's lock.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Moves documents.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Moves files.
     */
    @NotNull
    private final AssetService keptFiles;

    /**
     * Checks the person's role.
     */
    @NotNull
    private final ProjectService projects;


    /**
     * Writes each move out before the next one is judged, since files are checked in plain SQL.
     */
    @NotNull
    private final EntityManager entityManager;

    /**
     * Creates the service.
     *
     * @param folders       moves folders and takes the project's lock
     * @param documents     moves documents
     * @param keptFiles     moves files
     * @param projects      checks the person's role
     * @param entityManager writes each move out before the next one is judged
     * @throws NullPointerException if an argument is {@code null}
     */
    public EntryMoves(@NotNull final FolderService folders,
                      @NotNull final DocumentService documents,
                      @NotNull final AssetService keptFiles,
                      @NotNull final ProjectService projects,
                      @NotNull final EntityManager entityManager) {
        this.folders = Objects.requireNonNull(folders, "folders");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.keptFiles = Objects.requireNonNull(keptFiles, "keptFiles");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager");
    }

    /**
     * Moves several entries as one change.
     *
     * @param projectId the project
     * @param moves     the moves, in the order they are made
     * @param user      the person
     * @return every entry after the move, in the order of the request
     * @throws ApiException with the status of the first move that is refused, as a single move would answer, naming
     *                      that entry in the members {@code entry} and {@code id}; 403 for a role below EDITOR; 422 for
     *                      an empty or too long list, an unknown kind, a missing id or version, or an entry named twice
     */
    @NotNull
    @Transactional
    public FolderViews.EntriesMoved move(@NotNull final UUID projectId,
                                         @NotNull final List<FolderViews.EntryMove> moves,
                                         @NotNull final UserEntity user) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(moves, "moves");
        Objects.requireNonNull(user, "user");
        this.projects.require(projectId, user, ProjectRole.EDITOR);
        FolderService.requireEntries(moves.stream().map(move -> new FolderService.Named(move.entry(), move.id(),
                move.version())).toList());
        this.folders.lock(projectId);
        final List<FolderViews.MovedEntry> moved = new ArrayList<>();
        for (final FolderViews.EntryMove move : moves) {
            final String entry = Objects.requireNonNull(move.entry(), "entry");
            final UUID id = Objects.requireNonNull(move.id(), "id");
            try {
                moved.add(this.moveOne(projectId, entry, id, move.folder(),
                        Objects.requireNonNull(move.version(), "version"), user));
                this.entityManager.flush();
            } catch (final ApiException refusal) {
                throw refusal.with("entry", entry).with("id", id.toString());
            }
        }
        this.entityManager.flush();
        return new FolderViews.EntriesMoved(moved);
    }

    /**
     * Makes one move of several.
     *
     * @param projectId the project
     * @param entry     {@code folder}, {@code document} or {@code file}
     * @param id        the entry
     * @param target    the folder it goes into, or {@code null} for the top
     * @param version   the version the client read
     * @param user      the person
     * @return the entry after the move
     * @throws ApiException as the single move of that kind
     */
    @NotNull
    private FolderViews.MovedEntry moveOne(@NotNull final UUID projectId,
                                           @NotNull final String entry,
                                           @NotNull final UUID id,
                                           @Nullable final UUID target,
                                           final long version,
                                           @NotNull final UserEntity user) {
        return switch (entry) {
            case "folder" -> {
                // A change that changes nothing checks the entry and the version and reads where it is.
                final UUID from = this.folders.change(projectId, id, null, false, null, version, user).parent();
                final FolderViews.Folder folder = this.folders.change(projectId, id, null, true, target, version, user);
                yield new FolderViews.MovedEntry(entry, id, folder.parent(), from, folder.name(), folder.version());
            }
            case "document" -> {
                final DocumentEntity before = this.documents.change(projectId, id, null, false, null, version, user);
                final UUID from = before.folderId();
                final DocumentEntity document = this.documents.change(projectId, id, null, true, target, version,
                        user);
                yield new FolderViews.MovedEntry(entry, id, document.folderId(), from, document.name(),
                        document.version());
            }
            default -> {
                final AssetViews.Asset before = this.keptFiles.change(projectId, id, null, false, null, version,
                        user);
                final AssetViews.Asset file = this.keptFiles.change(projectId, id, null, true, target, version,
                        user);
                yield new FolderViews.MovedEntry(entry, id, file.folder(), before.folder(), file.name(),
                        file.version());
            }
        };
    }
}
