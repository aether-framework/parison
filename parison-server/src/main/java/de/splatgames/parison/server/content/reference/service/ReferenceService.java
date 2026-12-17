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

package de.splatgames.parison.server.content.reference.service;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.blob.service.media.MediaInfo;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.folder.service.FolderAccess;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.content.reference.dto.ReferenceViews;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Answers where things are used and guards deletions of files that documents use, through folder access.
 *
 * <h2>What a person learns</h2>
 * <ul>
 *   <li>Lists name only documents the person sees. When documents they do not see use something, they learn that it is
 *       in use and nothing more: no names, no count. Owners and administrators see every document anyway.</li>
 *   <li>A file the person does not see is answered exactly like a missing one: 404 for its uses, "not available" for a
 *       reference to it. A reference never grants access to what it points at.</li>
 *   <li>For a module's own kind, whose targets the core cannot judge, only documents the person sees tell that a target
 *       is used; a target only hidden documents use reads as unused. Only declared kinds are answered.</li>
 * </ul>
 *
 * <h2>Deleting a file that documents use</h2>
 * Every path that deletes files or moves them to the trash calls {@link #requireDeletable}: deleting a file that a
 * document uses is refused with {@link ProblemType#FILE_IN_USE}, naming each such file with the documents the person
 * sees, unless the documents go in the same deletion. Documents in the trash, which an undo may bring back, count too.
 * The images comments show do not count: a comment is no content, so a file it shows is deleted like an unused one,
 * and the comment shows the image as no longer there. An owner or administrator may force it; the references then
 * point at nothing, and {@link #unavailable(UUID, UserEntity)} lists them. The files are locked before the index is
 * read, and saves lock the files their new references point at, so a save and a deletion running at the same time
 * never miss each other. While the start-up rebuild has not reached a project yet, deletions of its files are answered
 * with 503.
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReferenceIndex
 */
@Service
public class ReferenceService {

    /**
     * The kind id of references to files.
     */
    static final String ASSET = ReferenceKind.ASSET.id();

    /**
     * How long a client waits before it tries a deletion again while the start-up rebuild runs.
     */
    static final Duration RETRY_DURING_REBUILD = Duration.ofSeconds(5);

    /**
     * Reads the index.
     */
    @NotNull
    private final ReferenceStore store;

    /**
     * Checks project membership.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Decides who sees which folders.
     */
    @NotNull
    private final FolderAccess access;

    /**
     * Reads files.
     */
    @NotNull
    private final AssetStore assets;

    /**
     * Reads documents.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * The installed modules, for the kinds of reference they declare.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Tells which projects the start-up rebuild has not finished yet.
     */
    @NotNull
    private final ReferenceRebuild rebuild;

    /**
     * Asks whether the person may read a document, module rules included.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Creates the service.
     *
     * @param store     reads the index
     * @param projects  checks project membership
     * @param access    decides who sees which folders
     * @param assets    reads files
     * @param documents reads documents
     * @param registry  the installed modules
     * @param rebuild   tells which projects the start-up rebuild has not finished yet
     * @param guard     asks whether the person may read a document, module rules included
     * @throws NullPointerException if an argument is {@code null}
     */
    public ReferenceService(@NotNull final ReferenceStore store,
                            @NotNull final ProjectService projects,
                            @NotNull final FolderAccess access,
                            @NotNull final AssetStore assets,
                            @NotNull final DocumentRepository documents,
                            @NotNull final ModuleRegistry registry,
                            @NotNull final ReferenceRebuild rebuild,
                            @NotNull final DocumentGuard guard) {
        this.guard = Objects.requireNonNull(guard, "guard");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.rebuild = Objects.requireNonNull(rebuild, "rebuild");
        this.store = Objects.requireNonNull(store, "store");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.access = Objects.requireNonNull(access, "access");
        this.assets = Objects.requireNonNull(assets, "assets");
        this.documents = Objects.requireNonNull(documents, "documents");
    }

    /**
     * Returns where a file is used.
     *
     * @param projectId the project
     * @param fileId    the file
     * @param user      the person, at least a viewer
     * @return the uses, as far as the person may know them
     * @throws ApiException with status 404 if the project does not exist, the person is no member, or the file does
     *                      not exist or sits in a folder they do not see
     */
    @NotNull
    @Transactional(readOnly = true)
    public ReferenceViews.Uses usesOfFile(@NotNull final UUID projectId,
                                          @NotNull final UUID fileId,
                                          @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final FolderLens lens = this.access.lens(projectId, user);
        if (this.assets.find(projectId, fileId).filter(file -> lens.sees(file.folderId())).isEmpty()) {
            throw ApiException.notFound("Project " + projectId + " has no file " + fileId);
        }
        final String target = fileId.toString();
        final List<ReferenceStore.Use> uses = this.store.users(projectId, ASSET, List.of(target));
        final boolean inTrash = !this.store.trashedTargets(projectId, ASSET, List.of(target)).isEmpty();
        return new ReferenceViews.Uses(!uses.isEmpty() || inTrash, visibleUsers(lens,
                this.guard.access(projectId, user), uses), inTrash);
    }

    /**
     * Returns where a target of any kind is used.
     *
     * @param projectId the project
     * @param kind      the kind's id, such as {@code asset} or {@code acme.maps/location}
     * @param target    the target's id
     * @param user      the person, at least a viewer
     * @return the uses, as far as the person may know them
     * @throws ApiException with status 404 if the project does not exist, the person is no member, the kind is
     *                      neither {@code asset} nor declared by an installed module, or the kind is {@code asset} and
     *                      the file does not exist or is hidden from them; 422 if the kind or the target is missing,
     *                      blank or too long
     */
    @NotNull
    @Transactional(readOnly = true)
    public ReferenceViews.Uses uses(@NotNull final UUID projectId,
                                    @Nullable final String kind,
                                    @Nullable final String target,
                                    @NotNull final UserEntity user) {
        if (kind == null || kind.isBlank() || kind.length() > 160) {
            throw ApiException.invalid("Name the kind of what is referred to, such as asset");
        }
        if (target == null || target.isBlank() || target.length() > ReferenceKind.MAX_TARGET_LENGTH) {
            throw ApiException.invalid("Name the id of what is referred to, at most "
                    + ReferenceKind.MAX_TARGET_LENGTH + " characters");
        }
        if (kind.equals(ASSET)) {
            final UUID fileId;
            try {
                fileId = UUID.fromString(target);
            } catch (final IllegalArgumentException exception) {
                throw ApiException.notFound("Project " + projectId + " has no file " + target);
            }
            return this.usesOfFile(projectId, fileId, user);
        }
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        if (!this.declared(kind)) {
            throw ApiException.notFound("No installed module declares the kind of reference " + kind);
        }
        // The core cannot tell who may see a module's target, so only documents the person sees tell that it is used:
        // a target only hidden documents use answers like an unused one, and nothing is learned about it. A document
        // they may delete is different: its deletion would be refused because of the hidden ones.
        final FolderLens lens = this.access.lens(projectId, user);
        final EffectiveAccess allowed = this.guard.access(projectId, user);
        final List<ReferenceStore.Use> uses = this.store.users(projectId, kind, List.of(target));
        final List<ReferenceViews.User> visible = visibleUsers(lens, allowed, uses);
        return new ReferenceViews.Uses(!visible.isEmpty()
                || this.refusedDeletion(projectId, kind, target, uses, lens, allowed), visible, false);
    }

    /**
     * Tells whether uses keep a person from deleting a document they could delete otherwise.
     *
     * @param projectId the project
     * @param kind      the kind's id
     * @param target    the target's id
     * @param uses      the uses of the target, seen by the person or not
     * @param lens      what the person sees
     * @param allowed   what the person may do
     * @return {@code true} if the target is a document the person sees and may delete, its type is held by the kind,
     *         and another document uses it
     */
    private boolean refusedDeletion(@NotNull final UUID projectId,
                                    @NotNull final String kind,
                                    @NotNull final String target,
                                    @NotNull final List<ReferenceStore.Use> uses,
                                    @NotNull final FolderLens lens,
                                    @NotNull final EffectiveAccess allowed) {
        final UUID id;
        try {
            id = UUID.fromString(target);
        } catch (final IllegalArgumentException exception) {
            return false;
        }
        return uses.stream().anyMatch(use -> !use.documentId().equals(id))
                && this.documents.findByIdAndProjectId(id, projectId)
                .filter(found -> lens.seesDocument(found.folderId(), found.id()))
                .filter(found -> allowed.may(Action.DELETE, DocumentGuard.place(found)))
                .filter(found -> this.holds(found, kind)).isPresent();
    }

    /**
     * Tells whether references of a kind keep a document from being deleted.
     *
     * @param document the document
     * @param kind     the kind's id
     * @return {@code true} if its type declares to be held by the kind
     */
    private boolean holds(@NotNull final DocumentEntity document, @NotNull final String kind) {
        return this.registry.find(ModuleId.of(document.moduleId())).map(InstalledModule::definition).stream()
                .flatMap(definition -> definition.documents().stream())
                .filter(definition -> definition.type().name().equals(document.typeName()))
                .anyMatch(definition -> definition.heldBy().stream().anyMatch(held -> held.id().equals(kind)));
    }

    /**
     * Tells whether an installed module declares a kind of reference.
     *
     * @param kind the kind's id
     * @return {@code true} if an active module declares it
     */
    private boolean declared(@NotNull final String kind) {
        return this.registry.active().stream().map(InstalledModule::definition).filter(Objects::nonNull)
                .flatMap(definition -> definition.referenceKinds().stream())
                .anyMatch(declared -> declared.id().equals(kind));
    }

    /**
     * Lists the references a document holds, with whether the person can follow each.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the person, at least a viewer
     * @return the references, ordered by part and path
     * @throws ApiException with status 404 if the project or the document does not exist, the person is no member or
     *                      does not see the document
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<ReferenceViews.Reference> ofDocument(@NotNull final UUID projectId,
                                                     @NotNull final UUID documentId,
                                                     @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final FolderLens lens = this.access.lens(projectId, user);
        final EffectiveAccess readable = this.guard.access(projectId, user);
        if (this.documents.findByIdAndProjectId(documentId, projectId)
                .filter(found -> lens.seesDocument(found.folderId(), found.id()))
                .filter(found -> readable.may(Action.READ, DocumentGuard.place(found))).isEmpty()) {
            throw ApiException.notFound("Project " + projectId + " has no document " + documentId);
        }
        final List<ReferenceStore.Row> rows = this.store.ofDocument(documentId);
        final Map<String, AssetStore.Asset> reachable = this.reachableFiles(lens, rows.stream()
                .filter(row -> row.kind().equals(ASSET)).map(ReferenceStore.Row::target).toList());
        final List<ReferenceViews.Reference> references = new ArrayList<>(rows.size());
        for (final ReferenceStore.Row row : rows) {
            final String status;
            final String name;
            if (row.kind().equals(ASSET)) {
                final AssetStore.Asset file = reachable.get(row.target());
                status = file == null ? "not-available" : "available";
                name = file == null ? null : file.name();
            } else {
                status = "unknown";
                name = null;
            }
            references.add(new ReferenceViews.Reference(row.kind(), row.target(), row.revision(), row.partKey(),
                    row.path(), status, name));
        }
        return List.copyOf(references);
    }

    /**
     * Lists the references to files the person cannot reach, in documents they see.
     *
     * <p>A file that does not exist and a file the person does not see are listed alike, so the list never tells
     * which hidden files exist.
     *
     * @param projectId the project
     * @param user      the person, at least a viewer
     * @return the references, ordered by file id and document name
     * @throws ApiException with status 404 if the project does not exist or the person is no member
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<ReferenceViews.Unavailable> unavailable(@NotNull final UUID projectId,
                                                        @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final FolderLens lens = this.access.lens(projectId, user);
        final Set<String> reachable = new HashSet<>();
        for (final AssetStore.Asset file : this.assets.inProject(projectId)) {
            if (lens.sees(file.folderId())) {
                reachable.add(file.id().toString());
            }
        }
        final EffectiveAccess readable = this.guard.access(projectId, user);
        final List<ReferenceViews.Unavailable> found = new ArrayList<>();
        for (final ReferenceStore.Located row : this.store.located(projectId, ASSET)) {
            if (!reachable.contains(row.target()) && lens.seesDocument(row.folderId(), row.documentId())
                    && readable.may(Action.READ,
                    DocumentGuard.place(projectId, row.documentId(), row.moduleId(), row.typeName(),
                            row.folderId()))) {
                found.add(new ReferenceViews.Unavailable(user(lens, row.documentId(), row.folderId(), row.name(),
                        row.moduleId(), row.typeName()), row.target(), row.partKey(), row.path()));
            }
        }
        return List.copyOf(found);
    }

    /**
     * Returns, per file, the documents the person sees that use it.
     *
     * <p>A document of a module the person's access does not read is left out like one in a hidden folder.
     *
     * @param lens  the person's lens
     * @param user  the person, whose access decides which modules they read
     * @param files the files to look at, or {@code null} for every file of the project
     * @return the document ids by file id, each list ordered by document name; files no visible document uses are
     *         missing
     */
    @NotNull
    @Unmodifiable
    public Map<UUID, List<UUID>> usedBy(@NotNull final FolderLens lens,
                                        @NotNull final UserEntity user,
                                        @Nullable final Collection<UUID> files) {
        final EffectiveAccess readable = this.guard.access(lens.projectId(), user);
        final Map<UUID, List<UUID>> used = new LinkedHashMap<>();
        final List<ReferenceStore.Use> uses = files == null ? this.store.uses(lens.projectId(), ASSET)
                : this.store.users(lens.projectId(), ASSET, files.stream().map(UUID::toString).toList());
        for (final ReferenceStore.Use use : uses) {
            if (!sees(lens, readable, use)) {
                continue;
            }
            final UUID fileId;
            try {
                fileId = UUID.fromString(use.target());
            } catch (final IllegalArgumentException exception) {
                continue;
            }
            final List<UUID> users = used.computeIfAbsent(fileId, key -> new ArrayList<>());
            if (!users.contains(use.documentId())) {
                users.add(use.documentId());
            }
        }
        final Map<UUID, List<UUID>> copied = new LinkedHashMap<>();
        used.forEach((file, users) -> copied.put(file, List.copyOf(users)));
        return copied;
    }

    /**
     * Refuses to delete files that documents use, unless the documents go in the same deletion or the person forces
     * it. The images of comments are no use that holds a file.
     *
     * @param lens    the lens of the person deleting
     * @param user    the person deleting; documents of modules their access does not read are neither named nor
     *                counted
     * @param files   the files the deletion removes or moves to the trash
     * @param leaving the documents the same deletion removes or moves to the trash
     * @param force   whether the person asked to delete the files even if documents use them
     * @throws ApiException with status 409 {@link ProblemType#FILE_IN_USE} and the member {@code files} if a
     *                      remaining document uses one of the files and {@code force} is not set, 403 if
     *                      {@code force} is set by someone who is not an owner or administrator of the project
     */
    public void requireDeletable(@NotNull final FolderLens lens,
                                 @NotNull final UserEntity user,
                                 @NotNull final Collection<AssetStore.Asset> files,
                                 @NotNull final Collection<UUID> leaving,
                                 final boolean force) {
        if (files.isEmpty()) {
            return;
        }
        if (this.rebuild.pending(lens.projectId())) {
            throw ApiException.unavailable("The server is still finding where the files of this project are used; "
                    + "try again in a moment", RETRY_DURING_REBUILD);
        }
        // Saves that add references lock the files they point at; locking them here first means a save running now
        // either commits before this check sees the index, or waits and then finds the files gone.
        this.store.lockFiles(lens.projectId(), files.stream().map(AssetStore.Asset::id).toList());
        final Set<UUID> gone = new HashSet<>(leaving);
        final List<String> targets = files.stream().map(file -> file.id().toString()).toList();
        final Map<String, List<ReferenceStore.Use>> byFile = new LinkedHashMap<>();
        // The images of comments do not hold a file: a comment shows a deleted image as no longer there.
        for (final ReferenceStore.Use use : this.store.users(lens.projectId(), ASSET, targets, false)) {
            if (!gone.contains(use.documentId())) {
                byFile.computeIfAbsent(use.target(), key -> new ArrayList<>()).add(use);
            }
        }
        final Set<String> trashed = this.store.trashedTargets(lens.projectId(), ASSET, targets, false);
        trashed.forEach(target -> byFile.computeIfAbsent(target, key -> new ArrayList<>()));
        if (byFile.isEmpty()) {
            return;
        }
        if (force) {
            if (!lens.exempt()) {
                throw ApiException.forbidden("Only an owner or administrator of the project can delete a file that "
                        + "documents use");
            }
            return;
        }
        final EffectiveAccess readable = this.guard.access(lens.projectId(), user);
        final Map<UUID, AssetStore.Asset> byId = files.stream().collect(Collectors.toMap(AssetStore.Asset::id,
                file -> file, (first, second) -> first, HashMap::new));
        final List<ReferenceViews.InUse> blocked = new ArrayList<>();
        final List<String> named = new ArrayList<>();
        for (final AssetStore.Asset file : files) {
            final List<ReferenceStore.Use> uses = byFile.get(file.id().toString());
            if (uses == null || !byId.containsKey(file.id())) {
                continue;
            }
            final List<ReferenceViews.User> visible = visibleUsers(lens, readable, uses);
            blocked.add(new ReferenceViews.InUse(file.id(), file.name(), visible,
                    trashed.contains(file.id().toString())));
            // Documents the person may not see are neither named nor counted; they read as "other documents".
            final boolean others = uses.stream().anyMatch(use -> !sees(lens, readable, use));
            named.add("\"" + file.name() + "\"" + (visible.isEmpty() ? "" : " (used in "
                    + visible.stream().map(ReferenceViews.User::name).collect(Collectors.joining(", "))
                    + (others ? " and other documents" : "") + ")"));
        }
        throw ApiException.conflict(ProblemType.FILE_IN_USE, (blocked.size() == 1 ? "The file " : "The files ")
                + String.join(", ", named) + (blocked.size() == 1 ? " is" : " are") + " in use; remove the "
                + "references first, or ask an owner or administrator to delete anyway")
                .with("files", List.copyOf(blocked));
    }

    /**
     * Describes a replacement that changed the size of an image documents show.
     *
     * @param lens   the lens of the person replacing
     * @param user   the person replacing; documents of modules their access does not read are left out
     * @param fileId the file
     * @param before what the file was before
     * @param after  what it is now
     * @return the change, or {@code null} if the width and height stayed or no document shows the current revision
     */
    @Nullable
    public ReferenceViews.SizeChange sizeChange(@NotNull final FolderLens lens,
                                                @NotNull final UserEntity user,
                                                @NotNull final UUID fileId,
                                                @NotNull final MediaInfo before,
                                                @NotNull final MediaInfo after) {
        if (Objects.equals(before.width(), after.width()) && Objects.equals(before.height(), after.height())) {
            return null;
        }
        final List<ReferenceStore.Use> following = this.store.uses(lens.projectId(), ASSET,
                List.of(fileId.toString())).stream().filter(use -> use.revision() == null).toList();
        if (following.isEmpty()) {
            return null;
        }
        return new ReferenceViews.SizeChange(before.width(), before.height(), after.width(), after.height(),
                visibleUsers(lens, this.guard.access(lens.projectId(), user), following));
    }

    /**
     * Returns the files among some ids that exist and that the person sees.
     *
     * @param lens    the person's lens
     * @param targets the file ids as text
     * @return the reachable files by id text
     */
    @NotNull
    private Map<String, AssetStore.Asset> reachableFiles(@NotNull final FolderLens lens,
                                                         @NotNull final List<String> targets) {
        final List<UUID> ids = new ArrayList<>();
        for (final String target : new HashSet<>(targets)) {
            try {
                ids.add(UUID.fromString(target));
            } catch (final IllegalArgumentException exception) {
                // Not a file id; such a reference reaches nothing.
            }
        }
        final Map<String, AssetStore.Asset> reachable = new HashMap<>();
        if (ids.isEmpty()) {
            return reachable;
        }
        for (final AssetStore.Asset file : this.assets.findAll(lens.projectId(), ids)) {
            if (lens.sees(file.folderId())) {
                reachable.put(file.id().toString(), file);
            }
        }
        return reachable;
    }

    /**
     * Tells whether a person sees the document of a use: its folder and its module.
     *
     * @param lens     the person's lens
     * @param readable the person's access
     * @param use      the use
     * @return {@code true} if they see it
     */
    private static boolean sees(@NotNull final FolderLens lens,
                                @NotNull final EffectiveAccess readable,
                                @NotNull final ReferenceStore.Use use) {
        return lens.seesDocument(use.folderId(), use.documentId()) && readable.may(Action.READ,
                DocumentGuard.place(lens.projectId(), use.documentId(), use.moduleId(), use.typeName(),
                        use.folderId()));
    }

    /**
     * Returns the documents among some uses that a person sees, each once, in the order of the uses.
     *
     * @param lens     the person's lens
     * @param readable the person's access, which leaves out documents of modules it does not read
     * @param uses     the uses
     * @return the documents
     */
    @NotNull
    @Unmodifiable
    public static List<ReferenceViews.User> visibleUsers(@NotNull final FolderLens lens,
                                                         @NotNull final EffectiveAccess readable,
                                                         @NotNull final List<ReferenceStore.Use> uses) {
        final Map<UUID, ReferenceViews.User> users = new LinkedHashMap<>();
        for (final ReferenceStore.Use use : uses) {
            if (sees(lens, readable, use)) {
                users.putIfAbsent(use.documentId(), user(lens, use.documentId(), use.folderId(), use.name(),
                        use.moduleId(), use.typeName()));
            }
        }
        return List.copyOf(users.values());
    }

    /**
     * Describes a document the person sees.
     *
     * @param lens       the person's lens
     * @param documentId the document
     * @param folderId   its folder, or {@code null}
     * @param name       its name
     * @param moduleId   its module
     * @param typeName   its type
     * @return the view
     */
    @NotNull
    private static ReferenceViews.User user(@NotNull final FolderLens lens,
                                            @NotNull final UUID documentId,
                                            @Nullable final UUID folderId,
                                            @NotNull final String name,
                                            @NotNull final String moduleId,
                                            @NotNull final String typeName) {
        return new ReferenceViews.User(documentId, moduleId, typeName, name, folderId, lens.location(folderId));
    }

    /**
     * Returns the ids of some documents, for callers that hold entities.
     *
     * @param documents the documents
     * @return their ids
     */
    @NotNull
    @Unmodifiable
    public static Set<UUID> idsOf(@NotNull final Collection<DocumentEntity> documents) {
        return documents.stream().map(DocumentEntity::id).collect(Collectors.toUnmodifiableSet());
    }
}
