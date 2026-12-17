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

package de.splatgames.parison.server.content.folder.service;

import de.splatgames.parison.module.api.document.write.OwnerChange;
import de.splatgames.parison.server.common.change.DocumentsChanged;
import de.splatgames.parison.server.common.change.FilesPlaced;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.common.names.ExportPaths;
import de.splatgames.parison.server.common.names.PathProblem;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.Names;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.asset.service.OrphanRevisions;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.release.HeldDocuments;
import de.splatgames.parison.server.content.document.service.OwnerFollowing;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.content.folder.persistence.FolderRepository;
import de.splatgames.parison.server.content.folder.persistence.FolderRuleEntity;
import de.splatgames.parison.server.content.folder.persistence.FolderRuleRepository;
import de.splatgames.parison.server.content.folder.persistence.FolderTrash;
import de.splatgames.parison.server.content.reference.service.ReferenceService;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.UserReferences;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.workspace.activity.service.ActivityRecorder;
import de.splatgames.parison.server.workspace.activity.service.ChangeKind;
import de.splatgames.parison.server.workspace.organization.persistence.TeamEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamProjectEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamProjectRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamRepository;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectRepository;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Changes a project's folder tree: creates, renames, moves and deletes folders, undoes deletions, sets access per
 * folder, and keeps the limits on exported paths.
 *
 * <h2>Consistency</h2>
 *
 * <p>Every change of the tree, and every create, rename or move of a document, first takes the project's row lock
 * ({@link #lock(UUID)}), so two of them never interleave. Under that lock names stay unique per folder across folders
 * and documents, which no index can express across two tables, and two moves cannot together form a cycle: the
 * second one checks against the committed first. A change also carries the version it was based on, and a stale
 * version is a {@code 409} with {@link ProblemType#VERSION_CONFLICT}.
 *
 * <h2>What a person learns</h2>
 *
 * <p>A folder the person does not see answers {@code 404}, like one that does not exist. Name clashes are judged among
 * what the person sees, so a clash never reveals a hidden folder; two entries can then share a name, and the export
 * keeps both apart. A deletion that would touch something the person may not change is refused with one sentence that
 * names nothing inside.
 *
 * <h2>Widening</h2>
 *
 * <p>A move out from under a folder that restricts who sees it, and deleting such a folder while keeping its contents,
 * shows what moves to more people. Only the project's owners and administrators may do that; everyone else gets
 * {@code 403}.
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderAccess
 */
@Service
public class FolderService {

    /**
     * How long a deletion can be undone.
     */
    public static final Duration UNDO_WINDOW = Duration.ofDays(1);

    /**
     * The mode that moves a deleted folder's contents to its parent.
     */
    public static final String KEEP = "KEEP";

    /**
     * The mode that deletes a folder with everything in it.
     */
    public static final String EVERYTHING = "EVERYTHING";

    /**
     * The mode of a deletion of several folders, documents and files chosen together.
     */
    public static final String ENTRIES = "ENTRIES";

    /**
     * How many entries one request may move or delete together.
     */
    public static final int MAX_ENTRIES = 500;

    /**
     * Stands in for "no document to leave out" in name checks; no document has this id.
     */
    @NotNull
    private static final UUID NOBODY = new UUID(0L, 0L);

    /**
     * What a violation names when a folder breaks the limits.
     */
    @NotNull
    private static final String FOLDER_ENTRY = "folder";

    /**
     * What a violation names when a document breaks the limits.
     */
    @NotNull
    private static final String DOCUMENT_ENTRY = "document";

    /**
     * What a violation names when a file breaks the limits.
     */
    @NotNull
    private static final String FILE_ENTRY = "file";

    /**
     * The subject a folder deletion records for a file it moved to the parent.
     */
    private static final String KEPT_FILE = "FILE";

    /**
     * Stores folders.
     */
    @NotNull
    private final FolderRepository folders;

    /**
     * Stores access rules.
     */
    @NotNull
    private final FolderRuleRepository rules;

    /**
     * Keeps deletions for their undo.
     */
    @NotNull
    private final FolderTrash trash;

    /**
     * Decides who sees and changes what.
     */
    @NotNull
    private final FolderAccess access;

    /**
     * Stores documents.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Checks project roles.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Locks and changes projects.
     */
    @NotNull
    private final ProjectRepository projectRepository;

    /**
     * Records the project's activity.
     */
    @NotNull
    private final ActivityRecorder activity;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Finds people by username.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Describes people.
     */
    @NotNull
    private final UserReferences references;

    /**
     * Reads teams.
     */
    @NotNull
    private final TeamRepository teams;

    /**
     * Reads the teams that have a role in a project.
     */
    @NotNull
    private final TeamProjectRepository teamProjects;

    /**
     * Flushes changes before the trash copies rows with SQL.
     */
    @NotNull
    private final EntityManager entityManager;

    /**
     * Stores the files the projects keep as they are, which sit in folders like documents.
     */
    @NotNull
    private final AssetStore keptFiles;

    /**
     * Releases the content of files whose deletion can no longer be undone.
     */
    @NotNull
    private final OrphanRevisions orphans;

    /**
     * Guards deletions of files that documents use.
     */
    @NotNull
    private final ReferenceService uses;

    /**
     * The source of ids and times.
     */
    @NotNull
    private final Clock clock;

    /**
     * Tells the live channel about documents that went to the trash or came back.
     */
    @NotNull
    private final ApplicationEventPublisher changes;

    /**
     * Asks whether the actor may delete the documents a deletion takes.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Tells the documents that hold rows for others when those go to the trash, come back or are gone for good.
     */
    @NotNull
    private final OwnerFollowing owners;

    /**
     * Keeps documents whole when others they are built on are deleted.
     */
    @NotNull
    private final HeldDocuments held;

    /**
     * Creates the service.
     *
     * @param folders           stores folders
     * @param rules             stores access rules
     * @param trash             keeps deletions for their undo
     * @param access            decides who sees and changes what
     * @param documents         stores documents
     * @param projects          checks project roles
     * @param projectRepository locks and changes projects
     * @param activity          records the project's activity
     * @param events            writes the security log
     * @param users             finds people by username
     * @param references        describes people
     * @param teams             reads teams
     * @param teamProjects      reads the teams that have a role in a project
     * @param entityManager     flushes changes before SQL copies
     * @param keptFiles         stores the files of the projects' trees
     * @param orphans           releases the content of files whose deletion can no longer be undone
     * @param uses              guards deletions of files that documents use
     * @param clock             the source of ids and times
     * @param changes           tells the live channel about documents that went to the trash or came back
     * @param guard             asks whether the actor may delete the documents a deletion takes
     * @param owners            tells the documents that hold rows for others when those go to the trash, come back
     *                          or are gone for good
     * @param held              keeps documents whole when others they are built on are deleted
     * @throws NullPointerException if an argument is {@code null}
     */
    public FolderService(@NotNull final FolderRepository folders,
                         @NotNull final FolderRuleRepository rules,
                         @NotNull final FolderTrash trash,
                         @NotNull final FolderAccess access,
                         @NotNull final DocumentRepository documents,
                         @NotNull final ProjectService projects,
                         @NotNull final ProjectRepository projectRepository,
                         @NotNull final ActivityRecorder activity,
                         @NotNull final SecurityEvents events,
                         @NotNull final UserRepository users,
                         @NotNull final UserReferences references,
                         @NotNull final TeamRepository teams,
                         @NotNull final TeamProjectRepository teamProjects,
                         @NotNull final EntityManager entityManager,
                         @NotNull final AssetStore keptFiles,
                         @NotNull final OrphanRevisions orphans,
                         @NotNull final ReferenceService uses,
                         @NotNull final Clock clock,
                         @NotNull final ApplicationEventPublisher changes,
                         @NotNull final DocumentGuard guard,
                         @NotNull final OwnerFollowing owners,
                         @NotNull final HeldDocuments held) {
        this.held = Objects.requireNonNull(held, "held");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.owners = Objects.requireNonNull(owners, "owners");
        this.changes = Objects.requireNonNull(changes, "changes");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.rules = Objects.requireNonNull(rules, "rules");
        this.trash = Objects.requireNonNull(trash, "trash");
        this.access = Objects.requireNonNull(access, "access");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.projectRepository = Objects.requireNonNull(projectRepository, "projectRepository");
        this.activity = Objects.requireNonNull(activity, "activity");
        this.events = Objects.requireNonNull(events, "events");
        this.users = Objects.requireNonNull(users, "users");
        this.references = Objects.requireNonNull(references, "references");
        this.teams = Objects.requireNonNull(teams, "teams");
        this.teamProjects = Objects.requireNonNull(teamProjects, "teamProjects");
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager");
        this.keptFiles = Objects.requireNonNull(keptFiles, "keptFiles");
        this.orphans = Objects.requireNonNull(orphans, "orphans");
        this.uses = Objects.requireNonNull(uses, "uses");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    // ----------------------------------------------------------------------------------------------------- reading

    /**
     * Returns the tree a person sees.
     *
     * @param projectId the project
     * @param user      the person, at least {@code VIEWER}
     * @return the visible folders, whether the person may change the top, and the limits
     * @throws ApiException with status 404 if the project does not exist or the person cannot reach it
     */
    @NotNull
    @Transactional(readOnly = true)
    public FolderViews.Tree tree(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        final ProjectEntity project = this.projects.require(projectId, user, ProjectRole.VIEWER);
        final FolderLens lens = this.access.lens(projectId, user);
        return new FolderViews.Tree(lens.visibleFolders().stream().map(folder -> view(folder, lens)).toList(),
                lens.changes(null), this.limitsOf(project));
    }

    /**
     * Counts what a folder holds, for the question before a deletion.
     *
     * @param projectId the project
     * @param folderId  the folder
     * @param user      the person
     * @return the documents, folders and files below it that the person sees
     * @throws ApiException with status 404 if the project or the folder does not exist or the person does not see it
     */
    @NotNull
    @Transactional(readOnly = true)
    public FolderViews.Contents contents(@NotNull final UUID projectId,
                                         @NotNull final UUID folderId,
                                         @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final FolderLens lens = this.access.lens(projectId, user);
        lens.requireVisible(folderId);
        final List<UUID> below = descendants(lens.all(), folderId).stream().filter(lens::sees).toList();
        final List<UUID> holding = new ArrayList<>(below);
        holding.add(folderId);
        return new FolderViews.Contents(this.documents.findByFolderIdInOrderByIdAsc(holding).size(), below.size(),
                this.keptFiles.inFolders(holding).size());
    }

    /**
     * Returns a person's lens on a project, for the services that list or change documents.
     *
     * @param projectId the project
     * @param user      the person
     * @return the lens
     * @throws ApiException with status 404 if the project does not exist or the person cannot reach it
     */
    @NotNull
    @Transactional(readOnly = true)
    public FolderLens lens(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        return this.access.lens(projectId, user);
    }

    // ---------------------------------------------------------------------------------------------------- changing

    /**
     * Creates an empty folder.
     *
     * @param projectId the project
     * @param parentId  the folder to create it in, or {@code null} for the top
     * @param name      the name
     * @param user      the person, at least {@code EDITOR} and allowed to change the parent
     * @return the new folder as the person sees it
     * @throws ApiException with status 404 if the project or the parent does not exist or is hidden from the person,
     *                      403 if the person may not change the parent, 409 if the name is taken, 422 if the name is
     *                      invalid or the folder would break the path limits
     */
    @NotNull
    @Transactional
    public FolderViews.Folder create(@NotNull final UUID projectId,
                                     @Nullable final UUID parentId,
                                     @Nullable final String name,
                                     @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final ProjectEntity project = this.lock(projectId);
        final FolderLens lens = this.access.lens(projectId, user);
        lens.requireChange(parentId);
        final String checked = EntryNames.require("folder name", name);
        this.requireFree(lens, parentId, checked, null);
        final List<String> names = new ArrayList<>(lens.names(parentId));
        names.add(checked);
        this.requireWithinLimits(project, names, true, "The folder");
        final Instant now = this.clock.instant();
        final FolderEntity created = this.folders.saveAndFlush(new FolderEntity(UUID.fromString(OrderedIds.next(
                this.clock)), projectId, parentId, checked, now, user.id()));
        this.activity.folderChanged(created, ChangeKind.FOLDER_CREATED, null, null, user, now);
        return view(created, this.access.lens(projectId, user));
    }

    /**
     * Renames a folder, moves it, or both, as one change.
     *
     * @param projectId the project
     * @param folderId  the folder
     * @param name      the new name, or {@code null} to keep it
     * @param move      whether to move it
     * @param parentId  where to move it, or {@code null} for the top; ignored unless {@code move}
     * @param version   the version the change is based on
     * @param user      the person
     * @return the folder after the change
     * @throws ApiException with status 404 if the project, the folder or the new parent is hidden or does not exist,
     *                      403 if the person may not change the folder or the new parent, or the move would show its
     *                      contents to more people, 409 for an outdated version, a taken name or a move into itself,
     *                      422 for an invalid name or a change beyond the path limits
     */
    @NotNull
    @Transactional
    public FolderViews.Folder change(@NotNull final UUID projectId,
                                     @NotNull final UUID folderId,
                                     @Nullable final String name,
                                     final boolean move,
                                     @Nullable final UUID parentId,
                                     @Nullable final Long version,
                                     @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final long expected = Names.requireVersion(version);
        final ProjectEntity project = this.lock(projectId);
        final FolderLens lens = this.access.lens(projectId, user);
        final FolderEntity folder = this.loaded(lens.requireVisible(folderId));
        lens.requireChange(folderId);
        requireVersion(folder, expected);
        final String newName = name == null ? folder.name() : EntryNames.require("folder name", name);
        final UUID from = folder.parentId();
        final UUID target = move ? parentId : from;
        final boolean moving = !Objects.equals(from, target);
        final boolean renaming = !newName.equals(folder.name());
        if (!moving && !renaming) {
            return view(folder, lens);
        }
        if (moving) {
            lens.requireChange(target);
            for (final FolderEntity above : lens.path(target)) {
                if (above.id().equals(folderId)) {
                    throw ApiException.conflict(ProblemType.MOVE_CYCLE, "The folder \"" + folder.name() + "\" "
                            + "cannot move into itself or a folder inside it; reload the tree, someone may have "
                            + "moved the target into it");
                }
            }
            this.requireNotWidening(lens, from, target);
        }
        if (moving || !EntryNames.key(newName).equals(folder.nameKey())) {
            this.requireFree(lens, target, newName, folderId);
        }
        final List<String> names = new ArrayList<>(lens.names(target));
        names.add(newName);
        this.requireSubtreeWithinLimits(project, lens, folderId, names);
        final String previousName = folder.name();
        final Instant now = this.clock.instant();
        if (renaming) {
            folder.rename(newName, now, user.id());
        }
        if (moving) {
            folder.moveTo(target, now, user.id());
        }
        final FolderEntity saved = this.saveRacing(folder);
        if (renaming) {
            this.activity.folderChanged(saved, ChangeKind.FOLDER_RENAMED, previousName, null, user, now);
        }
        if (moving) {
            this.activity.folderChanged(saved, ChangeKind.FOLDER_MOVED, null, from, user, now);
        }
        if (renaming || moving) {
            this.changes.publishEvent(FilesPlaced.below(projectId, saved.id()));
        }
        return view(saved, this.access.lens(projectId, user));
    }

    /**
     * Deletes a folder, moving its contents to its parent or deleting them with it.
     *
     * @param projectId the project
     * @param folderId  the folder
     * @param mode      {@value #KEEP} (the default for {@code null}) or {@value #EVERYTHING}
     * @param version   the version the deletion is based on
     * @param user      the person
     * @return what the deletion did, with the id that undoes it
     * @throws ApiException with status 404 if the project or the folder is hidden or does not exist, 403 if the person
     *                      may not change the folder or everything inside it, or keeping the contents would show them
     *                      to more people, 409 for an outdated version or, with {@value #EVERYTHING}, files inside
     *                      that documents outside use, 422 for an unknown mode
     */
    @NotNull
    @Transactional
    public FolderViews.Deleted delete(@NotNull final UUID projectId,
                                      @NotNull final UUID folderId,
                                      @Nullable final String mode,
                                      @Nullable final Long version,
                                      @NotNull final UserEntity user) {
        return this.delete(projectId, folderId, mode, version, false, user);
    }

    /**
     * Deletes a folder, moving its contents to its parent or deleting them with it, even with files inside that
     * documents outside use when the person forces it.
     *
     * <p>With {@value #EVERYTHING}, a file inside that a document outside the folder uses refuses the deletion with
     * {@link ProblemType#FILE_IN_USE}, unless {@code force} is set by an owner
     * or administrator. With {@value #KEEP} no file is deleted, so nothing is checked.
     *
     * @param projectId the project
     * @param folderId  the folder
     * @param mode      {@value #KEEP} (the default for {@code null}) or {@value #EVERYTHING}
     * @param version   the version the deletion is based on
     * @param force     whether to delete files that documents outside use
     * @param user      the person
     * @return what the deletion did, with the id that undoes it
     * @throws ApiException with status 404 if the project or the folder is hidden or does not exist, 403 if the person
     *                      may not change the folder or everything inside it, keeping the contents would show them to
     *                      more people, or {@code force} is set by someone who is not an owner or administrator, 409
     *                      for an outdated version or files in use, 422 for an unknown mode
     */
    @NotNull
    @Transactional
    public FolderViews.Deleted delete(@NotNull final UUID projectId,
                                      @NotNull final UUID folderId,
                                      @Nullable final String mode,
                                      @Nullable final Long version,
                                      final boolean force,
                                      @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final String checkedMode = mode == null ? KEEP : mode.toUpperCase(Locale.ROOT);
        if (!checkedMode.equals(KEEP) && !checkedMode.equals(EVERYTHING)) {
            throw ApiException.invalid("There is no mode \"" + mode + "\"; use KEEP to move the contents to the "
                    + "folder above, or EVERYTHING to delete them too");
        }
        final long expected = Names.requireVersion(version);
        this.lock(projectId);
        final FolderLens lens = this.access.lens(projectId, user);
        final FolderEntity folder = this.loaded(lens.requireVisible(folderId));
        lens.requireChange(folderId);
        requireVersion(folder, expected);
        final List<UUID> below = descendants(lens.all(), folderId);
        if (!lens.exempt() && below.stream().anyMatch(id -> !lens.changes(id))) {
            throw ApiException.forbidden("You may not delete this folder; ask a project administrator");
        }
        final List<UUID> subtree = new ArrayList<>(below);
        subtree.add(folderId);
        if (checkedMode.equals(EVERYTHING)) {
            final List<DocumentEntity> inside = this.documents.findByFolderIdInOrderByIdAsc(subtree);
            this.requireDeletable(projectId, inside, user);
            this.uses.requireDeletable(lens, user, this.keptFiles.inFolders(subtree), ReferenceService.idsOf(inside),
                    force);
            // The answer of a folder deletion has no room for decisions; the client deletes the folder as an entry.
            this.held.require(lens, user, inside, null);
        } else {
            this.requireMovable(projectId, this.documents.findByFolderIdInOrderByIdAsc(List.of(folderId)),
                    folder.parentId(), user);
        }
        final Instant now = this.clock.instant();
        this.prune(now, user);
        this.orphans.release();
        final UUID deletion = UUID.fromString(OrderedIds.next(this.clock));
        this.entityManager.flush();
        this.trash.begin(new FolderTrash.Deletion(deletion, projectId, folderId, user.id(), checkedMode, now));
        final boolean restricted = folder.viewRestricted() || folder.changeRestricted();
        final FolderViews.Deleted result = checkedMode.equals(KEEP)
                ? this.deleteKeeping(lens, folder, deletion, user, now)
                : this.deleteEverything(lens, folder, subtree, deletion, user, now);
        if (restricted || (checkedMode.equals(EVERYTHING) && below.stream().map(lens::folder)
                .anyMatch(inner -> inner != null && (inner.viewRestricted() || inner.changeRestricted())))) {
            this.events.event(SecurityEventKind.FOLDER_ACCESS_CHANGED).actor(user).detail("project", projectId)
                    .detail("folder", String.join("/", lens.names(folderId))).detail("change", "deleted").record();
        }
        return result;
    }

    /**
     * Deletes a folder and moves what it holds to its parent.
     *
     * @param lens     the person's lens before the deletion
     * @param folder   the folder
     * @param deletion the deletion id
     * @param user     the person
     * @param now      the time of the deletion
     * @return what happened
     */
    @NotNull
    private FolderViews.Deleted deleteKeeping(@NotNull final FolderLens lens,
                                              @NotNull final FolderEntity folder,
                                              @NotNull final UUID deletion,
                                              @NotNull final UserEntity user,
                                              @NotNull final Instant now) {
        final UUID parent = folder.parentId();
        this.requireNotWidening(lens, folder.id(), parent);
        this.trash.keepFolder(deletion, folder.id(), 0);
        final Set<String> taken = new HashSet<>();
        for (final FolderEntity sibling : lens.all().values()) {
            if (Objects.equals(sibling.parentId(), parent) && !sibling.id().equals(folder.id())
                    && lens.sees(sibling.id())) {
                taken.add(sibling.nameKey());
            }
        }
        final List<DocumentEntity> topDocuments = parent == null
                ? this.documents.findByProjectIdAndFolderIdIsNullOrderByIdAsc(folder.projectId())
                : this.documents.findByFolderIdInOrderByIdAsc(List.of(parent));
        topDocuments.forEach(document -> taken.add(document.nameKey()));
        this.keptFiles.in(folder.projectId(), parent).forEach(file -> taken.add(file.nameKey()));
        final List<FolderViews.Renamed> renamed = new ArrayList<>();
        int notListed = 0;
        final List<FolderEntity> childFolders = lens.all().values().stream()
                .filter(child -> folder.id().equals(child.parentId())).sorted(Comparator.comparing(FolderEntity::id))
                .map(this::loaded).toList();
        for (final FolderEntity child : childFolders) {
            final String former = child.name();
            final String name = free(former, taken);
            if (!name.equals(former)) {
                child.rename(name, now, user.id());
                if (lens.sees(child.id())) {
                    renamed.add(new FolderViews.Renamed(child.id(), true, former, name));
                } else {
                    notListed++;
                }
            }
            child.moveTo(parent, now, user.id());
            this.folders.save(child);
            this.trash.recordMove(deletion, "FOLDER", child.id(), name.equals(former) ? null : former, name);
            this.activity.folderChanged(child, ChangeKind.FOLDER_MOVED, null, folder.id(), user, now);
        }
        final List<DocumentEntity> inside = this.documents.findByFolderIdInOrderByIdAsc(List.of(folder.id()));
        for (final DocumentEntity document : inside) {
            final String former = document.name();
            final String name = free(former, taken);
            if (!name.equals(former)) {
                document.rename(name, now, user.id());
                renamed.add(new FolderViews.Renamed(document.id(), false, former, name));
            }
            document.moveTo(parent, now, user.id());
            this.documents.save(document);
            this.trash.recordMove(deletion, "DOCUMENT", document.id(), name.equals(former) ? null : former,
                    name);
            this.activity.moved(document, folder.id(), user, now);
        }
        this.entityManager.flush();
        for (final AssetStore.Asset file : this.keptFiles.in(folder.projectId(), folder.id())) {
            final String name = free(file.name(), taken);
            this.keptFiles.change(file.id(), name, EntryNames.key(name), parent, now, user.id(), file.version());
            this.trash.recordMove(deletion, KEPT_FILE, file.id(), name.equals(file.name()) ? null : file.name(),
                    name);
            this.activity.fileChanged(file.projectId(), file.id(), name, parent, ChangeKind.FILE_MOVED, null,
                    folder.id(), user, now);
        }
        this.activity.folderChanged(folder, ChangeKind.FOLDER_DELETED, null, null, user, now);
        if (!folder.viewRestricted()) {
            this.activity.relocate(List.of(folder.id()), parent);
        }
        this.entityManager.flush();
        this.rules.deleteByFolder(folder.id());
        this.folders.delete(folder);
        this.entityManager.flush();
        this.changes.publishEvent(FilesPlaced.below(folder.projectId(), parent));
        return new FolderViews.Deleted(deletion, KEEP, inside.size(), childFolders.size(), renamed,
                notListed);
    }

    /**
     * Deletes a folder with everything in it.
     *
     * @param lens     the person's lens before the deletion
     * @param folder   the folder
     * @param subtree  the folder and every folder below it
     * @param deletion the deletion id
     * @param user     the person
     * @param now      the time of the deletion
     * @return what happened
     */
    @NotNull
    private FolderViews.Deleted deleteEverything(@NotNull final FolderLens lens,
                                                 @NotNull final FolderEntity folder,
                                                 @NotNull final List<UUID> subtree,
                                                 @NotNull final UUID deletion,
                                                 @NotNull final UserEntity user,
                                                 @NotNull final Instant now) {
        final Map<UUID, Integer> depths = new HashMap<>();
        for (final UUID id : subtree) {
            depths.put(id, depthBelow(lens.all(), id, folder.id()));
        }
        for (final UUID id : subtree) {
            this.trash.keepFolder(deletion, id, depths.get(id));
        }
        final List<DocumentEntity> inside = this.documents.findByFolderIdInOrderByIdAsc(subtree);
        this.trash.keepDocuments(deletion, inside.stream().map(DocumentEntity::id).toList());
        for (final DocumentEntity document : inside) {
            this.activity.changed(document, ChangeKind.DELETED, user, now);
        }
        this.activity.folderChanged(folder, ChangeKind.FOLDER_DELETED, null, null, user, now);
        final List<UUID> open = subtree.stream().filter(id -> lens.path(id).stream()
                .dropWhile(above -> !above.id().equals(folder.id())).noneMatch(FolderEntity::viewRestricted))
                .toList();
        this.activity.relocate(open, folder.parentId());
        this.entityManager.flush();
        this.keptFiles.keepInTrash(deletion, subtree);
        this.documents.deleteAll(inside);
        this.documents.flush();
        this.changes.publishEvent(new DocumentsChanged(inside.stream().map(DocumentEntity::id).toList(), null));
        this.owners.follow(folder.projectId(), inside.stream().map(DocumentEntity::id).toList(),
                OwnerChange.Fate.TRASHED,
                user);
        final List<UUID> deepestFirst = subtree.stream()
                .sorted(Comparator.comparing((UUID id) -> depths.get(id)).reversed()).toList();
        for (final UUID id : deepestFirst) {
            this.rules.deleteByFolder(id);
            this.folders.deleteById(id);
            this.folders.flush();
        }
        return new FolderViews.Deleted(deletion, EVERYTHING, inside.size(), subtree.size() - 1, List.of(), 0);
    }

    /**
     * Undoes a folder deletion: brings back the folder with its rules, and its contents.
     *
     * <p>A folder deleted with {@value #KEEP} comes back empty, and what moved out of it moves back if it is still in
     * the parent; a folder deleted with {@value #EVERYTHING} comes back with every folder and document below it, with
     * their ids, versions and history. If the parent no longer exists, the folder comes back at the top; if its name
     * was taken in the meantime, it comes back with a number added. Someone who is not exempt from access per folder
     * cannot bring a folder back at the top when a folder it was in was seen only by some people, since that would
     * show it to more people; the same goes when it can no longer be told which folders it was in.
     *
     * <p>What the deletion moved up and was changed since keeps that change and is listed by name where the person
     * sees it; the rest of it is only counted.
     *
     * @param projectId the project
     * @param deletionId the deletion
     * @param user      the person who deleted the folder, or an owner or administrator of the project
     * @return the folder, back again
     * @throws ApiException with status 404 if the project or the deletion does not exist, was undone already, is
     *                      older than a day or belongs to someone else, 403 if the person may no longer change the
     *                      parent or the folder would come back at the top out of a restricted folder
     */
    @NotNull
    @Transactional
    public FolderViews.Restored undo(@NotNull final UUID projectId,
                                     @NotNull final UUID deletionId,
                                     @NotNull final UserEntity user) {
        return this.undo(projectId, deletionId, user, null);
    }

    /**
     * Undoes a folder deletion as {@link #undo(UUID, UUID, UserEntity)} does, for someone who sees less than the
     * person, such as an agent: the answer names only what that narrower lens sees of what was changed since.
     *
     * @param projectId  the project
     * @param deletionId the deletion
     * @param user       the person who deleted the folder, or an owner or administrator of the project
     * @param reader     the lens whose sight decides what the answer names, from before the undo, or {@code null}
     *                   for the person's
     * @return the folder, back again
     * @throws ApiException with status 404 if the project or the deletion does not exist, was undone already, is
     *                      older than a day or belongs to someone else, 403 if the person may no longer change the
     *                      parent or the folder would come back at the top out of a restricted folder
     */
    @NotNull
    @Transactional
    public FolderViews.Restored undo(@NotNull final UUID projectId,
                                     @NotNull final UUID deletionId,
                                     @NotNull final UserEntity user,
                                     @Nullable final FolderLens reader) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        this.lock(projectId);
        final Instant now = this.clock.instant();
        final FolderLens lens = this.access.lens(projectId, user);
        final FolderTrash.Deletion deletion = this.trash.find(deletionId, projectId)
                .filter(found -> found.deletedAt().isAfter(now.minus(UNDO_WINDOW)))
                .filter(found -> lens.exempt() || user.id().equals(found.userId()))
                .filter(found -> found.folderId() != null)
                .orElseThrow(() -> ApiException.notFound("Project " + projectId + " has no deletion " + deletionId
                        + " to undo; a deletion can be undone once, for a day"));
        final UUID deleted = Objects.requireNonNull(deletion.folderId(), "folderId");
        final Map<String, Object> root = this.trash.rootOf(deletionId, deleted);
        final UUID formerParent = (UUID) root.get("parent_id");
        final UUID parent = formerParent != null && lens.folder(formerParent) != null ? formerParent : null;
        lens.requireChange(parent);
        if (formerParent != null && parent == null && !lens.exempt() && this.restrictedAbove(lens, formerParent)) {
            throw ApiException.forbidden("The folder this was in is gone, and bringing it back at the top would show "
                    + "it to more people; ask a project administrator");
        }
        final String formerName = Objects.requireNonNull((String) root.get("name"), "name");
        final Set<String> taken = new HashSet<>();
        // A hidden folder may share the name, as when the folder was created; numbering past it would reveal it.
        lens.all().values().stream().filter(folder -> Objects.equals(folder.parentId(), parent))
                .filter(folder -> lens.sees(folder.id()))
                .forEach(folder -> taken.add(folder.nameKey()));
        (parent == null ? this.documents.findByProjectIdAndFolderIdIsNullOrderByIdAsc(projectId)
                : this.documents.findByFolderIdInOrderByIdAsc(List.of(parent)))
                .forEach(document -> taken.add(document.nameKey()));
        this.keptFiles.in(projectId, parent).forEach(file -> taken.add(file.nameKey()));
        final List<FolderTrash.Move> moves = this.trash.moves(deletionId);
        if (deletion.mode().equals(KEEP)) {
            moves.forEach(move -> taken.remove(this.currentKey(move, parent)));
        }
        final String name = free(formerName, taken);
        this.entityManager.flush();
        this.trash.restoreFolders(deletionId, deleted, parent, name, EntryNames.key(name));
        int documentCount = 0;
        MovedBack back = new MovedBack(0, List.of(), 0);
        if (deletion.mode().equals(EVERYTHING)) {
            final List<UUID> restored = this.trash.restoreDocuments(deletionId);
            this.changes.publishEvent(new DocumentsChanged(restored, null));
            this.keptFiles.restoreFromTrash(deletionId);
            documentCount = restored.size();
            this.entityManager.clear();
            for (final DocumentEntity document : this.documents.findAllById(restored)) {
                this.activity.changed(document, ChangeKind.RESTORED, user, now);
            }
            this.owners.follow(projectId, restored, OwnerChange.Fate.RESTORED, user);
            this.held.undo(projectId, deletionId, restored, user);
            this.held.returned(projectId, restored, user);
        } else {
            this.entityManager.clear();
            back = this.moveBack(moves, parent, deleted, reader == null ? lens : reader, user, now);
            documentCount = back.documents();
        }
        final FolderEntity folder = this.folders.findById(deleted).orElseThrow(
                () -> new IllegalStateException("The restored folder " + deleted + " is missing"));
        this.activity.folderChanged(folder, ChangeKind.FOLDER_RESTORED, null, null, user, now);
        this.trash.drop(deletionId);
        if (folder.viewRestricted() || folder.changeRestricted() || !this.rules.findByFolderId(folder.id()).isEmpty()) {
            this.events.event(SecurityEventKind.FOLDER_ACCESS_CHANGED).actor(user).detail("project", projectId)
                    .detail("folder", name).detail("change", "restored").record();
        }
        this.changes.publishEvent(FilesPlaced.below(projectId, null));
        return new FolderViews.Restored(view(folder, this.access.lens(projectId, user)), documentCount,
                !name.equals(formerName), back.kept(), back.notListed());
    }

    /**
     * Deletes several folders, documents and files as one deletion that one undo brings back.
     *
     * <p>Every entry is checked before anything changes: the person must see it and may change it, a folder with
     * everything inside it, and its version must be the one the client read. One entry that fails refuses the whole
     * deletion, and the refusal names that entry in the problem members {@code entry} and {@code id}. An entry inside a
     * folder that is deleted too goes as part of that folder. Folders go with everything below them, as with
     * {@value #EVERYTHING}; documents keep their ids, versions and history in the trash, and files their bytes.
     *
     * @param projectId the project
     * @param entries   what to delete
     * @param user      the person
     * @return what went, with the id that undoes it
     * @throws ApiException with status 404 if the project or an entry is hidden or does not exist, 403 if the person
     *                      may not change an entry or something inside a folder, 409 for an outdated version or files
     *                      that documents outside the deletion use, 422 for an empty or too long list, an unknown
     *                      kind, a missing id or version, or an entry named twice
     */
    @NotNull
    @Transactional
    public FolderViews.EntriesDeleted deleteEntries(@NotNull final UUID projectId,
                                                    @NotNull final List<FolderViews.EntryReference> entries,
                                                    @NotNull final UserEntity user) {
        return this.deleteEntries(projectId, entries, false, null, user);
    }

    /**
     * Deletes several folders, documents and files as one deletion, even with files that documents outside the
     * deletion use when the person forces it.
     *
     * <p>As {@link #deleteEntries(UUID, List, UserEntity)}; a file of the deletion, chosen or inside a chosen folder,
     * that a document outside the deletion uses refuses it with
     * {@link ProblemType#FILE_IN_USE}, unless {@code force} is set by an owner
     * or administrator. A document of the deletion that a document outside it is built on refuses it with
     * {@link ProblemType#DOCUMENT_IN_USE}, unless the person confirmed each of those; they then take over what they
     * were given, in this transaction, and the undo takes that back.
     *
     * @param projectId the project
     * @param entries   what to delete
     * @param force     whether to delete files that documents outside the deletion use
     * @param confirmed the documents built on what goes that the person was shown, or {@code null} if none were
     * @param user      the person
     * @return what went, with the id that undoes it
     * @throws ApiException as {@link #deleteEntries(UUID, List, UserEntity)}, and with status 403 if {@code force} is
     *                      set by someone who is not an owner or administrator and a file is in use
     */
    @NotNull
    @Transactional
    public FolderViews.EntriesDeleted deleteEntries(@NotNull final UUID projectId,
                                                    @NotNull final List<FolderViews.EntryReference> entries,
                                                    final boolean force,
                                                    @Nullable final List<UUID> confirmed,
                                                    @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.EDITOR);
        requireEntries(entries.stream().map(entry -> new Named(entry.entry(), entry.id(), entry.version())).toList());
        this.lock(projectId);
        final FolderLens lens = this.access.lens(projectId, user);
        final List<FolderEntity> chosenFolders = new ArrayList<>();
        final List<DocumentEntity> chosenDocuments = new ArrayList<>();
        final List<AssetStore.Asset> chosenFiles = new ArrayList<>();
        for (final FolderViews.EntryReference entry : entries) {
            final UUID id = Objects.requireNonNull(entry.id(), "id");
            final long version = Objects.requireNonNull(entry.version(), "version");
            final String kind = Objects.requireNonNull(entry.entry(), "entry");
            try {
                switch (kind) {
                    case FOLDER_ENTRY -> chosenFolders.add(this.deletableFolder(lens, id, version));
                    case DOCUMENT_ENTRY -> {
                        final DocumentEntity document = this.documents.findByIdAndProjectId(id, projectId)
                                .filter(found -> lens.sees(found.folderId()))
                                .filter(found -> this.guard.allows(this.guard.access(projectId, user),
                                        DocumentGuard.place(found), Action.READ))
                                .orElseThrow(() -> ApiException.notFound("Project " + projectId + " has no document "
                                        + id));
                        lens.requireChange(document.folderId());
                        if (document.version() != version) {
                            throw Names.outdated(outdated("document", document.version(), version),
                                    document.version(), document.saveId());
                        }
                        chosenDocuments.add(document);
                    }
                    default -> {
                        final AssetStore.Asset file = this.keptFiles.find(projectId, id)
                                .filter(found -> lens.sees(found.folderId()))
                                .orElseThrow(() -> ApiException.notFound("Project " + projectId + " has no file "
                                        + id));
                        lens.requireChange(file.folderId());
                        if (file.version() != version) {
                            throw outdated("file", file.version(), version);
                        }
                        chosenFiles.add(file);
                    }
                }
            } catch (final ApiException refusal) {
                throw refusal.with("entry", kind).with("id", id.toString());
            }
        }
        // What lies inside a chosen folder goes with it, and is not taken a second time.
        final Set<UUID> chosen = chosenFolders.stream().map(FolderEntity::id).collect(Collectors.toSet());
        final List<FolderEntity> roots = chosenFolders.stream().filter(folder -> lens.path(folder.parentId()).stream()
                .noneMatch(above -> chosen.contains(above.id()))).toList();
        final List<UUID> taken = new ArrayList<>();
        final Map<UUID, List<UUID>> subtrees = new HashMap<>();
        for (final FolderEntity root : roots) {
            final List<UUID> subtree = new ArrayList<>(descendants(lens.all(), root.id()));
            subtree.add(root.id());
            subtrees.put(root.id(), subtree);
            taken.addAll(subtree);
        }
        final Set<UUID> inside = new HashSet<>(taken);
        final List<DocumentEntity> loose = chosenDocuments.stream()
                .filter(document -> document.folderId() == null || !inside.contains(document.folderId())).toList();
        final List<AssetStore.Asset> looseFiles = chosenFiles.stream()
                .filter(file -> file.folderId() == null || !inside.contains(file.folderId())).toList();
        final List<DocumentEntity> leavingDocuments = new ArrayList<>(taken.isEmpty() ? List.of()
                : this.documents.findByFolderIdInOrderByIdAsc(taken));
        leavingDocuments.addAll(loose);
        this.requireDeletable(projectId, leavingDocuments, user);
        final Set<UUID> leaving = new HashSet<>(ReferenceService.idsOf(leavingDocuments));
        final List<AssetStore.Asset> filesGoing = new ArrayList<>(this.keptFiles.inFolders(taken));
        filesGoing.addAll(looseFiles);
        this.uses.requireDeletable(lens, user, filesGoing, leaving, force);
        final HeldDocuments.Release release = this.held.require(lens, user, leavingDocuments, confirmed);

        final Instant now = this.clock.instant();
        this.prune(now, user);
        this.orphans.release();
        final UUID deletion = UUID.fromString(OrderedIds.next(this.clock));
        this.entityManager.flush();
        this.trash.begin(new FolderTrash.Deletion(deletion, projectId, null, user.id(), ENTRIES, now));
        // What stays copies from what goes while that is still there, and before its rows are marked as leaving.
        this.held.release(release, deletion, user);
        for (final FolderEntity root : roots) {
            for (final UUID id : subtrees.get(root.id())) {
                this.trash.keepFolder(deletion, id, depthBelow(lens.all(), id, root.id()));
            }
        }
        final Map<UUID, DocumentEntity> gone = new LinkedHashMap<>();
        (taken.isEmpty() ? List.<DocumentEntity>of() : this.documents.findByFolderIdInOrderByIdAsc(taken))
                .forEach(document -> gone.put(document.id(), document));
        loose.forEach(document -> gone.put(document.id(), document));
        this.trash.keepDocuments(deletion, List.copyOf(gone.keySet()));
        for (final DocumentEntity document : gone.values()) {
            this.activity.changed(document, ChangeKind.DELETED, user, now);
        }
        for (final FolderEntity root : roots) {
            this.activity.folderChanged(root, ChangeKind.FOLDER_DELETED, null, null, user, now);
            final List<UUID> open = subtrees.get(root.id()).stream().filter(id -> lens.path(id).stream()
                    .dropWhile(above -> !above.id().equals(root.id())).noneMatch(FolderEntity::viewRestricted))
                    .toList();
            this.activity.relocate(open, root.parentId());
        }
        this.entityManager.flush();
        final int filesInside = this.keptFiles.inFolders(taken).size();
        this.keptFiles.keepInTrash(deletion, taken);
        if (!this.keptFiles.moveToTrash(deletion, looseFiles)) {
            throw outdated("file", -1, -1);
        }
        for (final AssetStore.Asset file : looseFiles) {
            this.activity.fileChanged(projectId, file.id(), file.name(), file.folderId(), ChangeKind.FILE_DELETED,
                    null, null, user, now);
        }
        this.documents.deleteAll(List.copyOf(gone.values()));
        this.documents.flush();
        this.changes.publishEvent(new DocumentsChanged(List.copyOf(gone.keySet()), null));
        this.owners.follow(projectId, List.copyOf(gone.keySet()), OwnerChange.Fate.TRASHED, user);
        for (final FolderEntity root : roots) {
            final List<UUID> deepestFirst = subtrees.get(root.id()).stream()
                    .sorted(Comparator.comparingInt((UUID id) -> depthBelow(lens.all(), id, root.id())).reversed())
                    .toList();
            final boolean restricted = deepestFirst.stream().map(lens::folder)
                    .anyMatch(folder -> folder != null && (folder.viewRestricted() || folder.changeRestricted()));
            final String names = String.join("/", lens.names(root.id()));
            for (final UUID id : deepestFirst) {
                this.rules.deleteByFolder(id);
                this.folders.deleteById(id);
                this.folders.flush();
            }
            if (restricted) {
                this.events.event(SecurityEventKind.FOLDER_ACCESS_CHANGED).actor(user).detail("project", projectId)
                        .detail("folder", names).detail("change", "deleted").record();
            }
        }
        return new FolderViews.EntriesDeleted(deletion, taken.size(), gone.size(), filesInside + looseFiles.size());
    }

    /**
     * Removes the deletions that can no longer be undone, and tells the documents that held rows for the documents
     * they take that those are gone for good.
     *
     * @param now  the time of the deletion running
     * @param user the person whose deletion prunes the trash
     */
    private void prune(@NotNull final Instant now, @NotNull final UserEntity user) {
        final Instant cutoff = now.minus(UNDO_WINDOW);
        final Map<UUID, List<UUID>> gone = this.trash.documentsPrunedBefore(cutoff);
        this.trash.pruneBefore(cutoff);
        gone.forEach((project, documents) -> this.owners.follow(project, documents, OwnerChange.Fate.REMOVED, user));
    }

    /**
     * Moves one document to the trash, as {@link #deleteEntries(UUID, List, UserEntity)} does for a selection.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param version    the version the person read
     * @param user       the person
     * @return what went, with the id that undoes it
     * @throws ApiException as {@link #deleteEntries(UUID, List, UserEntity)}
     */
    @NotNull
    @Transactional
    public FolderViews.EntriesDeleted deleteDocument(@NotNull final UUID projectId,
                                                     @NotNull final UUID documentId,
                                                     final long version,
                                                     @NotNull final UserEntity user) {
        return this.deleteEntries(projectId, List.of(new FolderViews.EntryReference(DOCUMENT_ENTRY, documentId,
                version)), false, null, user);
    }

    /**
     * Moves one file to the trash, as {@link #deleteEntries(UUID, List, boolean, List, UserEntity)} does for a
     * selection.
     *
     * @param projectId the project
     * @param fileId    the file
     * @param version   the version the person read
     * @param force     whether to delete it even if documents use it
     * @param user      the person
     * @return what went, with the id that undoes it
     * @throws ApiException as {@link #deleteEntries(UUID, List, boolean, List, UserEntity)}
     */
    @NotNull
    @Transactional
    public FolderViews.EntriesDeleted deleteFile(@NotNull final UUID projectId,
                                                 @NotNull final UUID fileId,
                                                 final long version,
                                                 final boolean force,
                                                 @NotNull final UserEntity user) {
        return this.deleteEntries(projectId, List.of(new FolderViews.EntryReference(FILE_ENTRY, fileId, version)),
                force, null, user);
    }

    /**
     * Refuses a save that builds a document on one that was deleted in the meantime.
     *
     * @param projectId the project
     * @param missing   the documents the save newly builds on that the project does not have
     * @throws ApiException with status 422 if one of them is in the trash
     * @see HeldDocuments#requireNotDeleted(UUID, Collection)
     */
    public void requireNotDeleted(@NotNull final UUID projectId, @NotNull final Collection<UUID> missing) {
        this.held.requireNotDeleted(projectId, missing);
    }

    /**
     * Checks that the actor may move every document a deletion that keeps the contents moves to the folder above.
     *
     * <p>A move changes where a document is, so it needs change rights for the document where it is and where it
     * goes, module rules and an agent's grant included. Nothing is moved when one of them is refused.
     *
     * @param projectId the project
     * @param documents the documents that move
     * @param target    the folder they move to, or {@code null} for the top of the project
     * @param user      the acting user
     * @throws ApiException with status 403 naming the first document the actor may not move, or naming none when
     *                      the actor may not read it
     */
    private void requireMovable(@NotNull final UUID projectId,
                                @NotNull final Collection<DocumentEntity> documents,
                                @Nullable final UUID target,
                                @NotNull final UserEntity user) {
        if (documents.isEmpty()) {
            return;
        }
        final EffectiveAccess access = this.guard.access(projectId, user);
        for (final DocumentEntity document : documents) {
            final DocumentPlace place = DocumentGuard.place(document);
            final DocumentPlace there = DocumentGuard.place(projectId, document.id(), document.moduleId(),
                    document.typeName(), target);
            if (this.guard.allows(access, place, Action.CHANGE) && this.guard.allows(access, there, Action.CHANGE)) {
                continue;
            }
            if (!this.guard.allows(access, place, Action.READ)) {
                // A document the actor may not read is not named, not even in a refusal.
                throw ApiException.forbidden("You may not move everything this folder holds; ask a project "
                        + "administrator");
            }
            throw DocumentGuard.refusal(access, place, Action.CHANGE).with("entry", DOCUMENT_ENTRY)
                    .with("id", document.id().toString());
        }
    }

    /**
     * Checks that the actor may delete every document a deletion takes.
     *
     * <p>Folder rules are checked by the lens already; this adds what the actor's access says of each document's
     * module and, for an agent, its grant. A project without module rules passes whatever its folders allow.
     *
     * @param projectId the project
     * @param documents the documents the deletion takes
     * @param user      the acting user
     * @throws ApiException with status 403 naming the first document the actor may not delete, or naming none when
     *                      the actor may not read it
     */
    private void requireDeletable(@NotNull final UUID projectId,
                                  @NotNull final Collection<DocumentEntity> documents,
                                  @NotNull final UserEntity user) {
        if (documents.isEmpty()) {
            return;
        }
        final EffectiveAccess access = this.guard.access(projectId, user);
        for (final DocumentEntity document : documents) {
            final DocumentPlace place = DocumentGuard.place(document);
            if (this.guard.allows(access, place, Action.DELETE)) {
                continue;
            }
            if (!this.guard.allows(access, place, Action.READ)) {
                // A document the actor may not read is not named, not even in a refusal.
                throw ApiException.forbidden("You may not delete everything this takes; ask a project "
                        + "administrator");
            }
            throw DocumentGuard.refusal(access, place, Action.DELETE).with("entry", DOCUMENT_ENTRY)
                    .with("id", document.id().toString());
        }
    }

    /**
     * Checks that a folder of a selection may be deleted with everything inside it.
     *
     * @param lens     the person's lens
     * @param id       the folder
     * @param version  the version the client read
     * @return the folder
     * @throws ApiException with status 404 if the person does not see it, 403 if they may not change it or something
     *                      inside it, 409 for an outdated version
     */
    @NotNull
    private FolderEntity deletableFolder(@NotNull final FolderLens lens, @NotNull final UUID id, final long version) {
        final FolderEntity folder = this.loaded(lens.requireVisible(id));
        lens.requireChange(id);
        requireVersion(folder, version);
        if (!lens.exempt() && descendants(lens.all(), id).stream().anyMatch(below -> !lens.changes(below))) {
            throw ApiException.forbidden("You may not delete this folder; ask a project administrator");
        }
        return folder;
    }

    /**
     * Undoes a deletion of several entries: every folder with what was below it, every document and every file
     * comes back with its id, version and history.
     *
     * <p>Each chosen entry comes back into the folder it was in. If that folder is gone, it comes back at the top,
     * which someone who is not exempt from access per folder may not do when a folder it was in was seen only by
     * some people; if its name was taken meanwhile, it comes back with a number added. Only the person who deleted
     * them, or an owner or administrator, can undo it, once, for a day.
     *
     * @param projectId  the project
     * @param deletionId the deletion
     * @param user       the person
     * @return what came back
     * @throws ApiException with status 404 if the project or the deletion does not exist, was undone already, is older
     *                      than a day, belongs to someone else or is a deletion of one folder, 403 if the person may no
     *                      longer change a folder something comes back into, or something would come back at the top
     *                      out of a restricted folder that is gone
     */
    @NotNull
    @Transactional
    public FolderViews.EntriesRestored undoEntries(@NotNull final UUID projectId,
                                                   @NotNull final UUID deletionId,
                                                   @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        this.lock(projectId);
        final Instant now = this.clock.instant();
        final FolderLens lens = this.access.lens(projectId, user);
        if (this.trash.find(deletionId, projectId)
                .filter(found -> found.deletedAt().isAfter(now.minus(UNDO_WINDOW)))
                .filter(found -> lens.exempt() || user.id().equals(found.userId()))
                .filter(found -> found.mode().equals(ENTRIES)).isEmpty()) {
            throw ApiException.notFound("Project " + projectId + " has no deletion " + deletionId + " to undo; a "
                    + "deletion can be undone once, for a day");
        }
        final Map<UUID, Set<String>> taken = new HashMap<>();
        int renamed = 0;
        final List<FolderTrash.Loose> roots = this.trash.roots(deletionId);
        for (final FolderTrash.Loose root : roots) {
            final UUID parent = this.placeOf(lens, root.place());
            final String name = free(root.name(), taken.computeIfAbsent(parent == null ? NOBODY : parent,
                    key -> this.namesIn(lens, parent)));
            renamed += name.equals(root.name()) ? 0 : 1;
            this.trash.placeFolder(deletionId, root.id(), parent, name, EntryNames.key(name));
        }
        for (final FolderTrash.Loose document : this.trash.looseDocuments(deletionId)) {
            final UUID folder = this.placeOf(lens, document.place());
            final String name = free(document.name(), taken.computeIfAbsent(folder == null ? NOBODY : folder,
                    key -> this.namesIn(lens, folder)));
            renamed += name.equals(document.name()) ? 0 : 1;
            this.trash.placeDocument(deletionId, document.id(), folder, name, EntryNames.key(name));
        }
        for (final AssetStore.Asset file : this.keptFiles.looseInTrash(deletionId)) {
            final UUID folder = this.placeOf(lens, file.folderId());
            final String name = free(file.name(), taken.computeIfAbsent(folder == null ? NOBODY : folder,
                    key -> this.namesIn(lens, folder)));
            renamed += name.equals(file.name()) ? 0 : 1;
            this.keptFiles.placeInTrash(deletionId, file.id(), folder, name, EntryNames.key(name));
        }
        this.entityManager.flush();
        final int folderCount = this.trash.folderCount(deletionId);
        this.trash.restoreFolders(deletionId);
        final List<UUID> restored = this.trash.restoreDocuments(deletionId);
        this.changes.publishEvent(new DocumentsChanged(restored, null));
        final int files = this.keptFiles.restoreFromTrash(deletionId);
        this.entityManager.clear();
        for (final DocumentEntity document : this.documents.findAllById(restored)) {
            this.activity.changed(document, ChangeKind.RESTORED, user, now);
        }
        this.owners.follow(projectId, restored, OwnerChange.Fate.RESTORED, user);
        this.held.undo(projectId, deletionId, restored, user);
        final int kept = this.held.returned(projectId, restored, user);
        for (final FolderTrash.Loose root : roots) {
            final FolderEntity folder = this.folders.findById(root.id()).orElseThrow(
                    () -> new IllegalStateException("The restored folder " + root.id() + " is missing"));
            this.activity.folderChanged(folder, ChangeKind.FOLDER_RESTORED, null, null, user, now);
        }
        final FolderLens after = this.access.lens(projectId, user);
        final List<String> restricted = new ArrayList<>();
        for (final FolderTrash.Loose root : roots) {
            final List<UUID> subtree = new ArrayList<>(descendants(after.all(), root.id()));
            subtree.add(root.id());
            if (subtree.stream().map(after::folder).anyMatch(folder -> folder != null && (folder.viewRestricted()
                    || folder.changeRestricted()))) {
                restricted.add(String.join("/", after.names(root.id())));
            }
        }
        this.trash.drop(deletionId);
        for (final String names : restricted) {
            this.events.event(SecurityEventKind.FOLDER_ACCESS_CHANGED).actor(user).detail("project", projectId)
                    .detail("folder", names).detail("change", "restored").record();
        }
        this.changes.publishEvent(FilesPlaced.below(projectId, null));
        return new FolderViews.EntriesRestored(folderCount, restored.size(), files, renamed, kept);
    }

    /**
     * Decides where something a deletion of a selection took comes back: the folder it was in while that folder
     * exists, else the top of the project.
     *
     * @param lens   the person's lens
     * @param former the folder it was in, or {@code null} for the top
     * @return the folder, or {@code null} for the top
     * @throws ApiException with status 403 if the person may not change that place, or, not being exempt, would bring
     *                      it back at the top out of a restricted folder that is gone
     */
    @Nullable
    private UUID placeOf(@NotNull final FolderLens lens, @Nullable final UUID former) {
        final UUID place = former != null && lens.folder(former) != null ? former : null;
        if (former != null && place == null && !lens.exempt() && this.restrictedAbove(lens, former)) {
            throw ApiException.forbidden("A folder this was in is gone, and bringing it back at the top would show it "
                    + "to more people; ask a project administrator");
        }
        lens.requireChange(place);
        return place;
    }

    /**
     * Collects the keys of the names a person sees in a place, so what comes back there gets a free name.
     *
     * @param lens  the person's lens
     * @param place the folder, or {@code null} for the top
     * @return the keys, to add to
     */
    @NotNull
    private Set<String> namesIn(@NotNull final FolderLens lens, @Nullable final UUID place) {
        final Set<String> names = new HashSet<>();
        // A hidden folder may share the name, as when the folder was created; numbering past it would reveal it.
        lens.all().values().stream().filter(folder -> Objects.equals(folder.parentId(), place))
                .filter(folder -> lens.sees(folder.id())).forEach(folder -> names.add(folder.nameKey()));
        (place == null ? this.documents.findByProjectIdAndFolderIdIsNullOrderByIdAsc(lens.projectId())
                : this.documents.findByFolderIdInOrderByIdAsc(List.of(place)))
                .forEach(document -> names.add(document.nameKey()));
        this.keptFiles.in(lens.projectId(), place).forEach(file -> names.add(file.nameKey()));
        return names;
    }

    /**
     * Checks the entries of a request that names several of them: at least one, at most {@value #MAX_ENTRIES}, each a
     * known kind with an id and a version, and none twice.
     *
     * @param entries the entries
     * @throws ApiException with status 422 if a rule is broken
     */
    public static void requireEntries(@NotNull final List<Named> entries) {
        if (entries.isEmpty()) {
            throw ApiException.invalid("Name at least one folder, document or file");
        }
        if (entries.size() > MAX_ENTRIES) {
            throw ApiException.invalid("At most " + MAX_ENTRIES + " entries can change together; this request names "
                    + entries.size());
        }
        final Set<UUID> seen = new HashSet<>();
        for (final Named entry : entries) {
            if (entry.entry() == null || !Set.of(FOLDER_ENTRY, DOCUMENT_ENTRY, FILE_ENTRY).contains(entry.entry())) {
                throw ApiException.invalid("An entry is a folder, a document or a file, not " + entry.entry());
            }
            if (entry.id() == null || entry.version() == null) {
                throw ApiException.invalid("Every entry needs its id and the version the client read");
            }
            if (!seen.add(entry.id())) {
                throw ApiException.invalid("The entry " + entry.id() + " is named twice");
            }
        }
    }

    /**
     * Describes an entry that changed since the client read it.
     *
     * @param what     {@code document} or {@code file}
     * @param actual   its version now, or -1 if unknown
     * @param expected the version the client read, or -1 if unknown
     * @return the exception, with status 409 and {@link ProblemType#VERSION_CONFLICT}
     */
    @NotNull
    private static ApiException outdated(@NotNull final String what, final long actual, final long expected) {
        return ApiException.conflict(ProblemType.VERSION_CONFLICT, "The " + what + " was changed in the meantime"
                + (actual < 0 ? "" : " (version " + actual + ", expected " + expected + ")") + "; reload it and try "
                + "again");
    }

    /**
     * An entry a request names, as far as {@link #requireEntries(List)} checks it.
     *
     * @param entry   {@code folder}, {@code document} or {@code file}, or {@code null} if missing
     * @param id      its id, or {@code null} if missing
     * @param version the version the client read, or {@code null} if missing
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Named(@Nullable String entry, @Nullable UUID id, @Nullable Long version) {
    }

    /**
     * Tells whether a folder that no longer exists, or a folder above it, was seen only by some people.
     *
     * <p>The way up follows the copies that deletions keep until it reaches a folder that still exists, whose own path
     * then counts. A way that cannot be followed to its end, because a copy is gone, counts as restricted.
     *
     * @param lens   a lens on the project
     * @param former the folder the restored folder was in
     * @return {@code true} if a folder on the way up was restricted, or if the way is unknown
     */
    private boolean restrictedAbove(@NotNull final FolderLens lens, @NotNull final UUID former) {
        final Set<UUID> visited = new HashSet<>();
        UUID at = former;
        while (at != null && visited.add(at)) {
            if (lens.folder(at) != null) {
                return lens.path(at).stream().anyMatch(FolderEntity::viewRestricted);
            }
            final Optional<FolderTrash.Trashed> copy = this.trash.trashed(lens.projectId(), at);
            if (copy.isEmpty() || copy.get().viewRestricted()) {
                return true;
            }
            at = copy.get().parentId();
        }
        return at != null;
    }

    /**
     * Moves back into a restored folder what the deletion moved up and what is still where the deletion put it, without
     * undoing what was changed since.
     *
     * <p>What still carries the name the deletion gave it takes back its name from before; those names were all free
     * in the folder before it was deleted, so they come first, one at a time: if two of them would come back
     * under one name, the second takes the way of a renamed item. What was renamed since keeps its name, with a
     * number added if what came back first took it, and is listed as {@code RENAMED}. What was moved elsewhere
     * since stays there and is listed as {@code MOVED}. Only what the sight sees is listed, where it was moved
     * back from or where it is now; the rest of what was changed since, and what is gone, is only counted.
     *
     * @param moves  what the deletion moved
     * @param parent where the deletion put it
     * @param into   the restored folder
     * @param sight  the lens that decides what is listed, from before the undo
     * @param user   the person
     * @param now    the time of the undo
     * @return how many documents moved back, and what the undo left as it was changed
     */
    @NotNull
    private MovedBack moveBack(@NotNull final List<FolderTrash.Move> moves,
                               @Nullable final UUID parent,
                               @NotNull final UUID into,
                               @NotNull final FolderLens sight,
                               @NotNull final UserEntity user,
                               @NotNull final Instant now) {
        final List<FolderViews.Kept> kept = new ArrayList<>();
        int notListed = 0;
        final List<Moved> back = new ArrayList<>();
        for (final FolderTrash.Move move : moves) {
            final Moved found = this.moved(move, sight.projectId());
            if (found != null && Objects.equals(found.place(), parent)) {
                back.add(found);
            } else if (found != null && found.seenBy(sight, found.place())) {
                kept.add(new FolderViews.Kept(move.subjectId(), found.entry(), found.name(), "MOVED"));
            } else {
                notListed++;
            }
        }
        final Set<String> taken = new HashSet<>();
        final Set<UUID> keeps = new HashSet<>();
        for (final Moved found : back) {
            if (found.move().unchanged(found.name()) && taken.add(EntryNames.key(found.target()))) {
                keeps.add(found.move().subjectId());
            }
        }
        int documents = 0;
        for (final Moved found : back) {
            String name = found.target();
            if (!keeps.contains(found.move().subjectId())) {
                name = free(found.name(), taken);
                taken.add(EntryNames.key(name));
                if (found.seenBy(sight, parent)) {
                    kept.add(new FolderViews.Kept(found.move().subjectId(), found.entry(), name, "RENAMED"));
                } else {
                    notListed++;
                }
            }
            documents += this.putBack(found, name, parent, into, user, now) ? 1 : 0;
        }
        return new MovedBack(documents, kept, notListed);
    }

    /**
     * Finds what a deletion moved up, as it is now.
     *
     * @param move      what the deletion moved
     * @param projectId the project
     * @return the folder, document or file with its name and place now, or {@code null} if it is gone
     */
    @Nullable
    private Moved moved(@NotNull final FolderTrash.Move move, @NotNull final UUID projectId) {
        if (move.subject().equals(KEPT_FILE)) {
            return this.keptFiles.find(projectId, move.subjectId())
                    .map(file -> new Moved(move, "file", file.name(), file.folderId(), file)).orElse(null);
        }
        if (move.subject().equals("FOLDER")) {
            return this.folders.findById(move.subjectId())
                    .map(child -> new Moved(move, "folder", child.name(), child.parentId(), child)).orElse(null);
        }
        return this.documents.findById(move.subjectId())
                .map(document -> new Moved(move, "document", document.name(), document.folderId(), document))
                .orElse(null);
    }

    /**
     * Moves one thing back into a restored folder under a name.
     *
     * @param found  the thing, still where the deletion put it
     * @param name   the name it gets
     * @param parent where the deletion put it
     * @param into   the restored folder
     * @param user   the person
     * @param now    the time of the undo
     * @return {@code true} if a document moved back
     */
    private boolean putBack(@NotNull final Moved found,
                            @NotNull final String name,
                            @Nullable final UUID parent,
                            @NotNull final UUID into,
                            @NotNull final UserEntity user,
                            @NotNull final Instant now) {
        return switch (found.subject()) {
            case AssetStore.Asset file -> {
                this.keptFiles.change(file.id(), name, EntryNames.key(name), into, now, user.id(), file.version());
                yield false;
            }
            case FolderEntity child -> {
                if (!name.equals(child.name())) {
                    child.rename(name, now, user.id());
                }
                child.moveTo(into, now, user.id());
                this.folders.save(child);
                this.activity.folderChanged(child, ChangeKind.FOLDER_MOVED, null, parent, user, now);
                yield false;
            }
            case DocumentEntity document -> {
                if (!name.equals(document.name())) {
                    document.rename(name, now, user.id());
                }
                document.moveTo(into, now, user.id());
                this.documents.save(document);
                this.activity.moved(document, parent, user, now);
                yield true;
            }
            default -> throw new IllegalStateException("A deletion moved something unknown: " + found.subject());
        };
    }

    /**
     * Something a deletion moved up, as it is now.
     *
     * @param move    what the deletion recorded
     * @param entry   {@code folder}, {@code document} or {@code file}
     * @param name    its name now
     * @param place   the folder it is in now, {@code null} for the top
     * @param subject the {@link FolderEntity}, {@link DocumentEntity} or {@link AssetStore.Asset}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Moved(@NotNull FolderTrash.Move move,
                         @NotNull String entry,
                         @NotNull String name,
                         @Nullable UUID place,
                         @NotNull Object subject) {

        /**
         * Returns the name it goes back with if no one renamed it since: its name from before the deletion.
         *
         * @return the former name, or its name now if the deletion did not rename it
         */
        @NotNull
        String target() {
            return this.move.formerName() == null ? this.name : this.move.formerName();
        }

        /**
         * Tells whether a lens sees it in a place.
         *
         * @param sight the lens
         * @param place the folder it is in, {@code null} for the top
         * @return {@code true} if the lens sees the folder itself, or the document or file in that place
         */
        boolean seenBy(@NotNull final FolderLens sight, @Nullable final UUID place) {
            return switch (this.entry) {
                case "folder" -> sight.sees(this.move.subjectId());
                case "document" -> sight.seesDocument(place, this.move.subjectId());
                default -> sight.sees(place);
            };
        }
    }

    /**
     * What moving back the contents of a restored folder did.
     *
     * @param documents how many documents moved back
     * @param kept      what was changed since and is left so, as far as it is seen
     * @param notListed how many more things were changed since or are gone, unseen or without a place to name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record MovedBack(int documents, @NotNull @Unmodifiable List<FolderViews.Kept> kept, int notListed) {

        /**
         * Copies the list.
         */
        @SuppressWarnings("RequireJavadocComplete")
        private MovedBack {
            kept = List.copyOf(kept);
        }
    }

    /**
     * Returns the key a moved thing has where the deletion put it, so the restored folder does not clash with its own
     * contents.
     *
     * @param move   what moved
     * @param parent where it went
     * @return the key of its current name there, or an empty text if it is no longer there
     */
    @NotNull
    private String currentKey(@NotNull final FolderTrash.Move move, @Nullable final UUID parent) {
        if (move.subject().equals(KEPT_FILE)) {
            return "";
        }
        if (move.subject().equals("FOLDER")) {
            return this.folders.findById(move.subjectId()).filter(folder -> Objects.equals(folder.parentId(), parent))
                    .map(FolderEntity::nameKey).orElse("");
        }
        return this.documents.findById(move.subjectId())
                .filter(document -> Objects.equals(document.folderId(), parent)).map(DocumentEntity::nameKey)
                .orElse("");
    }

    // ------------------------------------------------------------------------------------------------------ access

    /**
     * Returns who sees and who changes a folder.
     *
     * @param projectId the project
     * @param folderId  the folder
     * @param user      an owner or administrator of the project
     * @return the folder's access
     * @throws ApiException with status 404 if the project or the folder does not exist or the person cannot reach
     *                      them, 403 if the person is not an owner or administrator of the project
     */
    @NotNull
    @Transactional(readOnly = true)
    public FolderViews.Access accessOf(@NotNull final UUID projectId,
                                       @NotNull final UUID folderId,
                                       @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final FolderLens lens = this.access.lens(projectId, user);
        final FolderEntity folder = lens.requireVisible(folderId);
        this.projects.require(projectId, user, ProjectRole.ADMIN);
        return this.accessView(lens, folder);
    }

    /**
     * Sets who sees and who changes a folder and everything below it.
     *
     * @param projectId the project
     * @param folderId  the folder
     * @param view      who sees it, or {@code null} to leave it open
     * @param change    who changes it, or {@code null} to leave it to the project role
     * @param version   the folder's version the change is based on
     * @param user      an owner or administrator of the project
     * @return the folder's access after the change
     * @throws ApiException with status 404 if the project or the folder does not exist, 403 if the person is not an
     *                      owner or administrator, 409 for an outdated version, 422 if a team has no role in the
     *                      project or a person cannot reach it
     */
    @NotNull
    @Transactional
    public FolderViews.Access setAccess(@NotNull final UUID projectId,
                                        @NotNull final UUID folderId,
                                        @Nullable final FolderViews.RestrictionRequest view,
                                        @Nullable final FolderViews.RestrictionRequest change,
                                        @Nullable final Long version,
                                        @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final long expected = Names.requireVersion(version);
        this.lock(projectId);
        final FolderLens lens = this.access.lens(projectId, user);
        final FolderEntity folder = this.loaded(lens.requireVisible(folderId));
        this.projects.require(projectId, user, ProjectRole.ADMIN);
        requireVersion(folder, expected);
        final Set<UUID> projectTeams = this.teamProjects.findByProjectId(projectId).stream()
                .map(TeamProjectEntity::teamId).collect(Collectors.toSet());
        final List<FolderRuleEntity> wanted = new ArrayList<>();
        final boolean viewRestricted = view != null && view.restricted();
        final boolean changeRestricted = change != null && change.restricted();
        if (viewRestricted) {
            wanted.addAll(this.rulesOf(folderId, FolderRuleEntity.Scope.VIEW, view, projectId, projectTeams));
        }
        if (changeRestricted) {
            wanted.addAll(this.rulesOf(folderId, FolderRuleEntity.Scope.CHANGE, change, projectId, projectTeams));
        }
        final Instant now = this.clock.instant();
        this.rules.deleteByFolder(folderId);
        this.rules.flush();
        this.rules.saveAll(wanted);
        folder.restrict(viewRestricted, changeRestricted, now, user.id());
        final FolderEntity saved = this.saveRacing(folder);
        final FolderLens after = this.access.lens(projectId, user);
        final FolderViews.Access result = this.accessView(after, saved);
        this.events.event(SecurityEventKind.FOLDER_ACCESS_CHANGED).actor(user).detail("project", projectId)
                .detail("folder", String.join("/", after.names(folderId))).detail("change", "set")
                .detail("view", viewRestricted ? "restricted" : "open")
                .detail("viewTeams", viewRestricted ? names(result.view()) : null)
                .detail("viewPeople", viewRestricted ? people(result.view()) : null)
                .detail("edit", changeRestricted ? "restricted" : "open")
                .detail("editTeams", changeRestricted ? names(result.change()) : null)
                .detail("editPeople", changeRestricted ? people(result.change()) : null).record();
        return result;
    }

    /**
     * Turns one side of an access request into rules, after checking whom it names.
     *
     * @param folderId     the folder
     * @param scope        the side
     * @param request      the request
     * @param projectId    the project
     * @param projectTeams the teams with a role in the project
     * @return the rules
     * @throws ApiException with status 422 if a team has no role in the project or a person cannot reach it
     */
    @NotNull
    private List<FolderRuleEntity> rulesOf(@NotNull final UUID folderId,
                                           @NotNull final FolderRuleEntity.Scope scope,
                                           @NotNull final FolderViews.RestrictionRequest request,
                                           @NotNull final UUID projectId,
                                           @NotNull final Set<UUID> projectTeams) {
        final List<FolderRuleEntity> result = new ArrayList<>();
        for (final UUID team : new LinkedHashSet<>(request.teams() == null ? List.of() : request.teams())) {
            if (team == null || !projectTeams.contains(team)) {
                throw ApiException.invalid("The team " + team + " has no role in the project; give it a role first");
            }
            result.add(new FolderRuleEntity(UUID.fromString(OrderedIds.next(this.clock)), folderId, scope,
                    FolderRuleEntity.PrincipalKind.TEAM, team));
        }
        for (final String username : new LinkedHashSet<>(request.people() == null ? List.of() : request.people())) {
            final UserEntity person = username == null ? null : this.users.findByUsername(username).orElse(null);
            if (person == null || this.projects.roleOf(projectId, person).isEmpty()) {
                throw ApiException.invalid("\"" + username + "\" is nobody who reaches the project; add them first");
            }
            result.add(new FolderRuleEntity(UUID.fromString(OrderedIds.next(this.clock)), folderId, scope,
                    FolderRuleEntity.PrincipalKind.USER, person.id()));
        }
        return result;
    }

    /**
     * Describes a folder's access.
     *
     * @param lens   the lens of an exempt person
     * @param folder the folder
     * @return the access
     */
    @NotNull
    private FolderViews.Access accessView(@NotNull final FolderLens lens, @NotNull final FolderEntity folder) {
        final List<FolderRuleEntity> own = this.rules.findByFolderId(folder.id());
        final List<FolderEntity> above = new ArrayList<>(lens.path(folder.parentId()));
        Collections.reverse(above);
        return new FolderViews.Access(view(folder, lens),
                this.restriction(folder.viewRestricted(), own, FolderRuleEntity.Scope.VIEW),
                this.restriction(folder.changeRestricted(), own, FolderRuleEntity.Scope.CHANGE),
                above.stream().filter(parent -> parent.viewRestricted() || parent.changeRestricted())
                        .map(parent -> view(parent, lens)).toList());
    }

    /**
     * Describes one side of a folder's access.
     *
     * @param restricted whether the side is restricted
     * @param own        the folder's rules
     * @param scope      the side
     * @return the restriction
     */
    @NotNull
    private FolderViews.Restriction restriction(final boolean restricted,
                                                @NotNull final List<FolderRuleEntity> own,
                                                @NotNull final FolderRuleEntity.Scope scope) {
        final List<FolderRuleEntity> side = own.stream().filter(rule -> rule.scope() == scope).toList();
        final List<UUID> teamIds = side.stream().filter(rule -> rule.principalKind()
                == FolderRuleEntity.PrincipalKind.TEAM).map(FolderRuleEntity::principalId).toList();
        final List<UUID> userIds = side.stream().filter(rule -> rule.principalKind()
                == FolderRuleEntity.PrincipalKind.USER).map(FolderRuleEntity::principalId).toList();
        final List<FolderViews.Team> teamViews = this.teams.findAllById(teamIds).stream()
                .sorted(Comparator.comparing(TeamEntity::nameKey))
                .map(team -> new FolderViews.Team(team.id(), team.name())).toList();
        final Map<UUID, AccountViews.UserReference> people = this.references.of(userIds);
        return new FolderViews.Restriction(restricted, teamViews, userIds.stream().map(people::get)
                .filter(Objects::nonNull).sorted(Comparator.comparing(AccountViews.UserReference::username))
                .toList());
    }

    /**
     * Joins the team names of a restriction, for the security log.
     *
     * @param restriction the restriction
     * @return the names, or {@code null} for none
     */
    @Nullable
    private static String names(@NotNull final FolderViews.Restriction restriction) {
        return restriction.teams().isEmpty() ? null
                : restriction.teams().stream().map(FolderViews.Team::name).collect(Collectors.joining(", "));
    }

    /**
     * Joins the usernames of a restriction, for the security log.
     *
     * @param restriction the restriction
     * @return the usernames, or {@code null} for none
     */
    @Nullable
    private static String people(@NotNull final FolderViews.Restriction restriction) {
        return restriction.people().isEmpty() ? null : restriction.people().stream()
                .map(AccountViews.UserReference::username).collect(Collectors.joining(", "));
    }

    // ------------------------------------------------------------------------------------------------------ limits

    /**
     * Returns a project's limits on exported paths.
     *
     * @param projectId the project
     * @param user      the person, at least {@code VIEWER}
     * @return the limits
     * @throws ApiException with status 404 if the project does not exist or the person cannot reach it
     */
    @NotNull
    @Transactional(readOnly = true)
    public FolderViews.Limits limits(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        return this.limitsOf(this.projects.require(projectId, user, ProjectRole.VIEWER));
    }

    /**
     * Lifts a project's limits on exported paths, or makes them apply again.
     *
     * @param projectId    the project
     * @param lifted       whether to lift them
     * @param acknowledged whether the person confirmed that an export may then fail on Windows
     * @param user         an owner or administrator of the project
     * @return the limits after the change
     * @throws ApiException with status 404 if the project does not exist or the person cannot reach it, 403 below
     *                      {@code ADMIN}, 409 if the limits cannot apply again because something breaks them, 422 if
     *                      lifting was not acknowledged
     */
    @NotNull
    @Transactional
    public FolderViews.Limits setLimits(@NotNull final UUID projectId,
                                        final boolean lifted,
                                        final boolean acknowledged,
                                        @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.ADMIN);
        final ProjectEntity project = this.lock(projectId);
        final boolean now = project.pathLimitsLiftedAt() != null;
        if (lifted == now) {
            return this.limitsOf(project);
        }
        if (lifted && !acknowledged) {
            throw ApiException.invalid("Lifting the limits needs your acknowledgment that an export of the project may "
                    + "then fail to unpack on Windows; send acknowledged true");
        }
        if (!lifted) {
            final List<Found> breaking = this.violationsOf(this.access.lens(projectId, user));
            if (!breaking.isEmpty()) {
                throw PathProblem.refusal(true, breaking.size() + (breaking.size() == 1 ? " folder, document or "
                        + "file breaks" : " folders, documents and files break") + " the limits; rename or move them "
                        + "first, then turn the limits on", breaking.stream().map(Found::limitPlace).toList());
            }
        }
        project.liftPathLimits(lifted, this.clock.instant(), user.id());
        final ProjectEntity saved = this.projectRepository.saveAndFlush(project);
        this.events.event(SecurityEventKind.PATH_LIMITS_CHANGED).actor(user).detail("project", projectId)
                .detail("lifted", lifted).record();
        return this.limitsOf(saved);
    }

    /**
     * Lists what breaks the limits on exported paths, whether the project lifted them or not.
     *
     * @param projectId the project
     * @param user      the person; only what they see is listed, by folder and by module
     * @return the folders and documents beyond the limits, ordered by their exported path
     * @throws ApiException with status 404 if the project does not exist or the person cannot reach it
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<FolderViews.Violation> violations(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final FolderLens lens = this.access.lens(projectId, user);
        final EffectiveAccess readable = this.guard.access(projectId, user);
        final Set<UUID> hidden = this.documents.findByProjectIdOrderByModuleIdAscTypeNameAscNameAsc(projectId).stream()
                .filter(document -> !this.guard.allows(readable, DocumentGuard.place(document), Action.READ))
                .map(DocumentEntity::id).collect(Collectors.toSet());
        // A document of a module the person's access does not read is not listed, like one in a hidden folder.
        return this.violationsOf(lens).stream().filter(violation -> lens.sees(violation.place()))
                .filter(violation -> !hidden.contains(violation.id())).map(Found::view).toList();
    }

    /**
     * Finds everything in a project beyond the limits.
     *
     * @param lens a lens on the project; every folder counts, seen or not
     * @return what breaks a limit, ordered by exported path
     */
    @NotNull
    private List<Found> violationsOf(@NotNull final FolderLens lens) {
        final List<Found> found = new ArrayList<>();
        for (final FolderEntity folder : lens.all().values()) {
            final List<String> names = lens.names(folder.id());
            final PathProblem problem = ExportPaths.check(names, true);
            if (problem != null) {
                found.add(new Found(folder.id(), FOLDER_ENTRY, folder.name(), folder.id(),
                        lens.location(folder.parentId()), ExportPaths.path(names), problem));
            }
        }
        for (final DocumentEntity document : this.documents.findByProjectIdOrderByModuleIdAscTypeNameAscNameAsc(
                lens.projectId())) {
            final List<String> names = new ArrayList<>(lens.names(document.folderId()));
            names.add(document.name());
            final PathProblem problem = ExportPaths.check(names, false);
            if (problem != null) {
                found.add(new Found(document.id(), DOCUMENT_ENTRY, document.name(), document.folderId(),
                        lens.location(document.folderId()), ExportPaths.path(names), problem));
            }
        }
        for (final AssetStore.Asset file : this.keptFiles.inProject(lens.projectId())) {
            final List<String> names = new ArrayList<>(lens.names(file.folderId()));
            names.add(file.name());
            final PathProblem problem = ExportPaths.check(names, false);
            if (problem != null) {
                found.add(new Found(file.id(), FILE_ENTRY, file.name(), file.folderId(),
                        lens.location(file.folderId()), ExportPaths.path(names), problem));
            }
        }
        found.sort(Comparator.comparing(Found::path).thenComparing(Found::id));
        return found;
    }

    /**
     * Something beyond the limits, with the place access is judged by.
     *
     * @param id       its id
     * @param entry    what it is: {@link #FOLDER_ENTRY}, {@link #DOCUMENT_ENTRY} or {@link #FILE_ENTRY}
     * @param name     its name
     * @param place    the folder access is judged by: the folder itself, or the folder of the document or file
     * @param location where it is, for people
     * @param path     its exported path
     * @param problem  the limit it breaks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Found(@NotNull UUID id,
                         @NotNull String entry,
                         @NotNull String name,
                         @Nullable UUID place,
                         @NotNull String location,
                         @NotNull String path,
                         @NotNull PathProblem problem) {

        /**
         * Describes it for the API.
         *
         * @return the violation
         */
        @NotNull
        FolderViews.Violation view() {
            return new FolderViews.Violation(this.id, this.entry.equals(FOLDER_ENTRY), this.entry, this.name,
                    this.location, this.path, this.problem.sentence(), this.problem.kind(), this.problem.value(),
                    this.problem.limit());
        }

        /**
         * Names it as a refusal lists it.
         *
         * @return the place
         */
        @NotNull
        PathProblem.Place limitPlace() {
            return this.problem.at(this.path);
        }
    }

    // ------------------------------------------------------------------------------------------- shared with documents

    /**
     * Locks a project for a change of its tree; see the class comment.
     *
     * @param projectId the project
     * @return the locked project
     * @throws ApiException with status 404 if the project does not exist
     */
    @NotNull
    public ProjectEntity lock(@NotNull final UUID projectId) {
        return this.projectRepository.lockById(projectId).orElseThrow(() -> ApiException.notFound(
                "There is no project " + projectId));
    }

    /**
     * Checks that a name is free in a folder, among what a person sees.
     *
     * @param lens     the person's lens
     * @param folderId the folder, or {@code null} for the top
     * @param name     the name
     * @param except   the folder, document or file being renamed or moved, or {@code null}
     * @throws ApiException with status 409 and {@link ProblemType#NAME_TAKEN} if the name is taken by a folder, a
     *                      document or a file
     */
    public void requireFree(@NotNull final FolderLens lens,
                            @Nullable final UUID folderId,
                            @NotNull final String name,
                            @Nullable final UUID except) {
        final String key = EntryNames.key(name);
        for (final FolderEntity folder : lens.all().values()) {
            if (Objects.equals(folder.parentId(), folderId) && folder.nameKey().equals(key)
                    && !folder.id().equals(except) && lens.sees(folder.id())) {
                throw taken(name, folder.name(), true, lens, folderId);
            }
        }
        final UUID leaveOut = except == null ? NOBODY : except;
        final boolean document = folderId == null
                ? this.documents.existsByProjectIdAndFolderIdIsNullAndNameKeyAndIdNot(lens.projectId(), key, leaveOut)
                : this.documents.existsByProjectIdAndFolderIdAndNameKeyAndIdNot(lens.projectId(), folderId, key,
                        leaveOut);
        if (document || this.keptFiles.exists(lens.projectId(), folderId, key, except)) {
            throw taken(name, name, false, lens, folderId);
        }
    }

    /**
     * Tells whether a name is free in a folder: no folder, document or kept file there has it, whoever sees them.
     *
     * <p>Unlike {@link #requireFree(FolderLens, UUID, String, UUID)} it counts entries hidden from the acting
     * person too, for names the server gives out itself.
     *
     * @param projectId the project
     * @param folderId  the folder, or {@code null} for the top
     * @param name      the name
     * @return {@code true} if nothing in the folder has the name
     */
    public boolean isFree(@NotNull final UUID projectId, @Nullable final UUID folderId, @NotNull final String name) {
        final String key = EntryNames.key(name);
        for (final FolderEntity folder : this.folders.findByProjectIdOrderByIdAsc(projectId)) {
            if (Objects.equals(folder.parentId(), folderId) && folder.nameKey().equals(key)) {
                return false;
            }
        }
        final boolean document = folderId == null
                ? this.documents.existsByProjectIdAndFolderIdIsNullAndNameKeyAndIdNot(projectId, key, NOBODY)
                : this.documents.existsByProjectIdAndFolderIdAndNameKeyAndIdNot(projectId, folderId, key, NOBODY);
        return !document && !this.keptFiles.exists(projectId, folderId, key, null);
    }

    /**
     * Checks that a new path keeps the project's limits, unless it lifted them.
     *
     * @param project  the project
     * @param names    the names from the top down to the entry
     * @param isFolder whether the entry is a folder
     * @param what     the start of the message, such as {@code "The document"}
     * @throws ApiException with status 422 and {@link ProblemType#PATH_LIMIT} if the path breaks a limit
     */
    public void requireWithinLimits(@NotNull final ProjectEntity project,
                                    @NotNull final List<String> names,
                                    final boolean isFolder,
                                    @NotNull final String what) {
        if (project.pathLimitsLiftedAt() != null) {
            return;
        }
        final PathProblem problem = ExportPaths.check(names, isFolder);
        if (problem != null) {
            throw beyondLimits(what + " " + problem.sentence(), List.of(problem.at(ExportPaths.path(names))));
        }
    }

    /**
     * Refuses a move that would show what moves to more people, unless the person is exempt.
     *
     * @param lens     the person's lens
     * @param from     the folder the thing leaves, or {@code null} for the top
     * @param to       the folder it goes to, or {@code null} for the top
     * @throws ApiException with status 403 if a view restriction on the way would no longer apply
     */
    public void requireNotWidening(@NotNull final FolderLens lens,
                                   @Nullable final UUID from,
                                   @Nullable final UUID to) {
        if (lens.exempt()) {
            return;
        }
        final Set<UUID> before = lens.path(from).stream().filter(FolderEntity::viewRestricted).map(FolderEntity::id)
                .collect(Collectors.toSet());
        final Set<UUID> after = lens.path(to).stream().filter(FolderEntity::viewRestricted).map(FolderEntity::id)
                .collect(Collectors.toSet());
        if (!after.containsAll(before)) {
            throw ApiException.forbidden("Moving this out of a folder only some people see would show it to more "
                    + "people; ask a project administrator");
        }
    }

    /**
     * Checks that a folder, everything below it, its documents and its files keep the limits at a new place.
     *
     * <p>What the person cannot see is checked as well, so a hidden entry never ends up beyond the limits, but the
     * refusal lists only the places the person sees: a hidden folder's or document's name never appears in it.
     *
     * @param project  the project
     * @param lens     a lens on the project
     * @param folderId the folder
     * @param names    the folder's names at the new place, from the top down
     * @throws ApiException with status 422 and {@link ProblemType#PATH_LIMIT} if anything breaks a limit
     */
    private void requireSubtreeWithinLimits(@NotNull final ProjectEntity project,
                                            @NotNull final FolderLens lens,
                                            @NotNull final UUID folderId,
                                            @NotNull final List<String> names) {
        if (project.pathLimitsLiftedAt() != null) {
            return;
        }
        final PathProblem own = ExportPaths.check(names, true);
        if (own != null) {
            throw beyondLimits("The folder " + own.sentence(), List.of(own.at(ExportPaths.path(names))));
        }
        final List<UUID> subtree = new ArrayList<>(descendants(lens.all(), folderId));
        subtree.add(folderId);
        final int base = lens.names(folderId).size();
        final List<PathProblem.Place> inside = new ArrayList<>();
        final List<PathProblem.Place> hidden = new ArrayList<>();
        for (final UUID id : subtree) {
            if (!id.equals(folderId)) {
                final List<String> moved = new ArrayList<>(names);
                moved.addAll(lens.names(id).subList(base, lens.names(id).size()));
                atNewPlace(moved, true, lens.sees(id) ? inside : hidden);
            }
        }
        for (final DocumentEntity document : this.documents.findByFolderIdInOrderByIdAsc(subtree)) {
            atNewPlace(movedNames(names, lens.names(document.folderId()), base, document.name()), false,
                    lens.seesDocument(document.folderId(), document.id()) ? inside : hidden);
        }
        for (final AssetStore.Asset file : this.keptFiles.inFolders(subtree)) {
            atNewPlace(movedNames(names, lens.names(file.folderId()), base, file.name()), false,
                    lens.sees(file.folderId()) ? inside : hidden);
        }
        if (!inside.isEmpty() || !hidden.isEmpty()) {
            throw beyondLimits("Something inside the folder would break the limits there", inside);
        }
    }

    /**
     * Returns the names of a document or file inside a moved or renamed folder at the folder's new place.
     *
     * @param names  the folder's names at the new place, from the top down
     * @param path   the names of the folder the entry sits in, at the old place
     * @param base   how many names the moved folder had at the old place
     * @param name   the entry's own name
     * @return the names from the top down to the entry
     */
    @NotNull
    private static List<String> movedNames(@NotNull final List<String> names,
                                           @NotNull final List<String> path,
                                           final int base,
                                           @NotNull final String name) {
        final List<String> moved = new ArrayList<>(names);
        moved.addAll(path.subList(base, path.size()));
        moved.add(name);
        return moved;
    }

    /**
     * Adds an entry to the places beyond the limits if it breaks one at its new place.
     *
     * @param names    the names from the top down to the entry at its new place
     * @param isFolder whether the entry is a folder
     * @param found    receives the place
     */
    private static void atNewPlace(@NotNull final List<String> names,
                                   final boolean isFolder,
                                   @NotNull final List<PathProblem.Place> found) {
        final PathProblem problem = ExportPaths.check(names, isFolder);
        if (problem != null) {
            found.add(problem.at(ExportPaths.path(names)));
        }
    }

    // ----------------------------------------------------------------------------------------------------- helpers

    /**
     * Describes a project's limits.
     *
     * @param project the project
     * @return the limits
     */
    @NotNull
    private FolderViews.Limits limitsOf(@NotNull final ProjectEntity project) {
        return new FolderViews.Limits(ExportPaths.MAX_DEPTH, ExportPaths.MAX_LENGTH,
                project.pathLimitsLiftedAt() != null, project.pathLimitsLiftedAt(),
                this.references.find(project.pathLimitsLiftedBy()));
    }

    /**
     * Returns the managed copy of a folder the lens read.
     *
     * @param folder the folder
     * @return the managed entity
     */
    @NotNull
    private FolderEntity loaded(@NotNull final FolderEntity folder) {
        return this.folders.findById(folder.id()).orElseThrow(() -> ApiException.notFound("There is no folder "
                + folder.id()));
    }

    /**
     * Stores a changed folder, turning a lost race into a conflict.
     *
     * @param folder the folder
     * @return the stored folder
     * @throws ApiException with status 409 if someone else changed it at the same time
     */
    @NotNull
    private FolderEntity saveRacing(@NotNull final FolderEntity folder) {
        try {
            return this.folders.saveAndFlush(folder);
        } catch (final ObjectOptimisticLockingFailureException exception) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "The folder was changed by someone else at the "
                    + "same time; reload it and try again");
        }
    }

    /**
     * Describes a folder for a person.
     *
     * @param folder the folder
     * @param lens   the person's lens
     * @return the description
     */
    @NotNull
    static FolderViews.Folder view(@NotNull final FolderEntity folder, @NotNull final FolderLens lens) {
        return new FolderViews.Folder(folder.id(), folder.parentId(), folder.name(), folder.version(),
                folder.viewRestricted(), folder.changeRestricted(), lens.changes(folder.id()));
    }

    /**
     * Lists every folder below one.
     *
     * @param all    every folder of the project
     * @param folder the folder
     * @return the folders below it, nearest first; not the folder itself
     */
    @NotNull
    static List<UUID> descendants(@NotNull final Map<UUID, FolderEntity> all, @NotNull final UUID folder) {
        final Map<UUID, List<UUID>> children = new HashMap<>();
        all.values().forEach(each -> {
            if (each.parentId() != null) {
                children.computeIfAbsent(each.parentId(), key -> new ArrayList<>()).add(each.id());
            }
        });
        final List<UUID> result = new ArrayList<>();
        final List<UUID> queue = new ArrayList<>(children.getOrDefault(folder, List.of()));
        while (!queue.isEmpty() && result.size() <= all.size()) {
            final UUID next = queue.removeFirst();
            if (!result.contains(next) && !next.equals(folder)) {
                result.add(next);
                queue.addAll(children.getOrDefault(next, List.of()));
            }
        }
        return result;
    }

    /**
     * Returns how far a folder sits below another.
     *
     * @param all    every folder of the project
     * @param folder the folder
     * @param top    the folder above it
     * @return 0 for {@code top} itself, 1 for a child, and so on
     */
    private static int depthBelow(@NotNull final Map<UUID, FolderEntity> all,
                                  @NotNull final UUID folder,
                                  @NotNull final UUID top) {
        int depth = 0;
        UUID current = folder;
        while (current != null && !current.equals(top) && depth <= all.size()) {
            final FolderEntity entity = all.get(current);
            current = entity == null ? null : entity.parentId();
            depth++;
        }
        return depth;
    }

    /**
     * Returns a name that is free among some keys, adding a number where needed, and takes it.
     *
     * @param name  the name wanted
     * @param taken the keys taken; the returned name's key is added
     * @return {@code name}, or {@code name} with the smallest number from 2 on that is free
     */
    @NotNull
    private static String free(@NotNull final String name, @NotNull final Set<String> taken) {
        String candidate = name;
        int number = 2;
        while (taken.contains(EntryNames.key(candidate))) {
            candidate = EntryNames.numbered(name, number);
            number++;
        }
        taken.add(EntryNames.key(candidate));
        return candidate;
    }

    /**
     * Checks the version a change is based on.
     *
     * @param folder   the folder
     * @param expected the version the client read
     * @throws ApiException with status 409 if the folder changed since
     */
    private static void requireVersion(@NotNull final FolderEntity folder, final long expected) {
        if (folder.version() != expected) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "The folder was changed in the meantime "
                    + "(version " + folder.version() + ", expected " + expected + "); reload it and try again");
        }
    }

    /**
     * Describes a name clash.
     *
     * @param wanted   the name wanted
     * @param existing the name in the folder
     * @param folder   whether the existing entry is a folder
     * @param lens     the person's lens, for the place's name
     * @param place    the folder the clash is in, or {@code null} for the top of the project
     * @return the exception
     */
    @NotNull
    private static ApiException taken(@NotNull final String wanted,
                                      @NotNull final String existing,
                                      final boolean folder,
                                      @NotNull final FolderLens lens,
                                      @Nullable final UUID place) {
        final FolderEntity holder = place == null ? null : lens.folder(place);
        return ApiException.conflict(ProblemType.NAME_TAKEN, (holder == null ? "The top of the project"
                : "The folder \"" + holder.name() + "\"") + " already holds a " + (folder ? "folder" : "document")
                + " named \"" + existing + "\"; names in a folder must differ, ignoring case, so \"" + wanted
                + "\" is taken");
    }

    /**
     * Describes a change beyond the limits.
     *
     * @param detail the sentence
     * @param places the places that would break them
     * @return the exception, with status 422, {@link ProblemType#PATH_LIMIT} and the places
     */
    @NotNull
    private static ApiException beyondLimits(@NotNull final String detail,
                                             @NotNull final List<PathProblem.Place> places) {
        return PathProblem.refusal(false, detail + "; a project administrator can lift the limits in the project "
                + "settings", places);
    }
}
