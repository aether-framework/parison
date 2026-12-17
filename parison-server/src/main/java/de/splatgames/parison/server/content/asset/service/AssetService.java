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

package de.splatgames.parison.server.content.asset.service;

import de.splatgames.parison.server.common.change.FilesPlaced;
import de.splatgames.parison.server.common.files.TemporaryFile;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.Names;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.asset.dto.AssetViews;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.blob.service.BlobHash;
import de.splatgames.parison.server.content.blob.service.BlobService;
import de.splatgames.parison.server.content.blob.service.media.ImagePreviews;
import de.splatgames.parison.server.content.blob.service.media.MediaInfo;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.content.reference.dto.ReferenceViews;
import de.splatgames.parison.server.content.reference.service.ReferenceService;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.service.UserReferences;
import de.splatgames.parison.server.platform.settings.service.FileLimits;
import de.splatgames.parison.server.workspace.activity.service.ActivityRecorder;
import de.splatgames.parison.server.workspace.activity.service.ChangeKind;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Adds, replaces, lists, hands out, renames, moves and deletes the files of a project's tree.
 *
 * <p>A file is everything in the tree that is not a document: an image, a sound, an artist's source file, anything.
 * It has a stable id, a name and a folder like a document, and a list of revisions; each revision holds stored
 * content ({@link BlobService}), so identical bytes are stored once, and replacing a file adds a revision while the
 * earlier ones stay restorable. Anything that refers to a file refers to its id, so a replacement changes what every
 * reference shows.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>Files follow the folder access of the tree: a person sees and reads a file only where they see its folder,
 *       and adds, replaces, renames, moves or deletes one only where they may change it, with the project role
 *       {@code EDITOR} or above. A file hidden from someone is answered with 404, the same as a file that does not
 *       exist, on every route.</li>
 *   <li>Names follow the rules of every name in the tree and are unique per folder among folders, documents and
 *       files, as far as the person sees. Moving a file out from under a folder only some people see needs an owner
 *       or administrator, and the path limits apply as to documents.</li>
 *   <li>Content is held to the server's file limits: its size, and for an image its pixels, sides and frames, read
 *       from its header before anything is decoded. An upload is streamed into the store before the transaction
 *       that adds the file begins, so no upload holds a database connection while it arrives.</li>
 *   <li>Changes carry the version the client read; an outdated one is refused with
 *       {@link ProblemType#VERSION_CONFLICT}.</li>
 * </ul>
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AssetStore
 */
@Service
public class AssetService {

    /**
     * The owner kind under which a revision uses its content.
     */
    public static final String OWNER_KIND = "file-revision";

    /**
     * How many files one upload may add.
     */
    public static final int MAX_FILES_PER_UPLOAD = 2000;

    /**
     * How many files one batch may ask for.
     */
    public static final int MAX_BATCH_FILES = 500;

    /**
     * The most bytes an original may have to travel in a batch; larger ones are fetched on their own.
     */
    public static final long MAX_BATCH_FILE_BYTES = 1L << 20;

    /**
     * The most bytes of originals and previews one batch carries together.
     */
    public static final long MAX_BATCH_BYTES = 32L << 20;

    /**
     * Stores the files.
     */
    @NotNull
    private final AssetStore store;

    /**
     * Checks projects and roles.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Gives the lens on a project's folders and the checks shared by everything in the tree.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Stores the content.
     */
    @NotNull
    private final BlobService blobs;

    /**
     * Makes the previews.
     */
    @NotNull
    private final ImagePreviews previews;

    /**
     * Records the activity.
     */
    @NotNull
    private final ActivityRecorder activity;

    /**
     * Resolves who added a revision.
     */
    @NotNull
    private final UserReferences users;

    /**
     * Answers where files are used and guards their deletion.
     */
    @NotNull
    private final ReferenceService references;

    /**
     * Gives an upload the id reserved for its place and heals references after files move.
     */
    @NotNull
    private final PendingFiles pending;

    /**
     * Tells, after a change committed, at which places files arrived.
     */
    @NotNull
    private final ApplicationEventPublisher changes;

    /**
     * The source of change times and ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * Runs the reading checks before content is stored.
     */
    @NotNull
    private final TransactionTemplate reads;

    /**
     * Runs the writes after content is stored.
     */
    @NotNull
    private final TransactionTemplate writes;

    /**
     * Creates the service.
     *
     * @param store        stores the files
     * @param projects     checks projects and roles
     * @param folders      gives the lens on a project's folders
     * @param blobs        stores the content
     * @param previews     makes the previews
     * @param activity     records the activity
     * @param users        resolves who added a revision
     * @param references   answers where files are used and guards their deletion
     * @param pending      gives an upload the id reserved for its place
     * @param changes      tells, after a change committed, at which places files arrived
     * @param clock        the source of change times and ids
     * @param transactions the transaction manager of uploads, which store their content first
     * @throws NullPointerException if an argument is {@code null}
     */
    public AssetService(@NotNull final AssetStore store,
                        @NotNull final ProjectService projects,
                        @NotNull final FolderService folders,
                        @NotNull final BlobService blobs,
                        @NotNull final ImagePreviews previews,
                        @NotNull final ActivityRecorder activity,
                        @NotNull final UserReferences users,
                        @NotNull final ReferenceService references,
                        @NotNull final PendingFiles pending,
                        @NotNull final ApplicationEventPublisher changes,
                        @NotNull final Clock clock,
                        @NotNull final PlatformTransactionManager transactions) {
        this.store = Objects.requireNonNull(store, "store");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.blobs = Objects.requireNonNull(blobs, "blobs");
        this.previews = Objects.requireNonNull(previews, "previews");
        this.activity = Objects.requireNonNull(activity, "activity");
        this.users = Objects.requireNonNull(users, "users");
        this.references = Objects.requireNonNull(references, "references");
        this.pending = Objects.requireNonNull(pending, "pending");
        this.changes = Objects.requireNonNull(changes, "changes");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.reads = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.reads.setReadOnly(true);
        this.writes = new TransactionTemplate(transactions);
    }

    /**
     * Lists the files a person sees.
     *
     * @param projectId the project
     * @param user      the person, a member of the project
     * @return the files in id order
     * @throws ApiException with status 404 if the project does not exist or the person is no member
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<AssetViews.Asset> list(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final FolderLens lens = this.folders.lens(projectId, user);
        final Map<UUID, List<UUID>> used = this.references.usedBy(lens, user, null);
        return this.visible(lens).stream().map(file -> view(file, lens, used.getOrDefault(file.id(), List.of()),
                null)).toList();
    }

    /**
     * Lists the files a lens sees, for exports and counts.
     *
     * @param lens the person's lens
     * @return the files in id order
     */
    @NotNull
    @Unmodifiable
    public List<AssetStore.Asset> visible(@NotNull final FolderLens lens) {
        return lens.filter(this.store.inProject(lens.projectId()), AssetStore.Asset::folderId);
    }

    /**
     * Adds one file to a folder.
     *
     * @param projectId the project
     * @param folderId  the folder, or {@code null} for the top
     * @param file      the file
     * @param user      the person
     * @return the new file
     * @throws ApiException         with status 404 if the project or the folder does not exist or is hidden, 403 if
     *                              the person may not change the folder, 409 if the name is taken there, 413 if the
     *                              file is larger than the limit, 422 for an invalid name, an image the limits or
     *                              checks refuse, or a path beyond the limits
     * @throws UncheckedIOException if the file cannot be read or stored
     */
    @NotNull
    public AssetViews.Asset upload(@NotNull final UUID projectId,
                                   @Nullable final UUID folderId,
                                   @NotNull final Incoming file,
                                   @NotNull final UserEntity user) {
        return this.uploadMany(projectId, folderId, List.of(file), user).getFirst();
    }

    /**
     * Adds files to a folder, all of them or none.
     *
     * <p>Each file's content is checked and stored before the files are added; a refusal names the file in the
     * problem member named "file". Names that are taken, also among the files of the upload, refuse the upload.
     *
     * @param projectId the project
     * @param folderId  the folder, or {@code null} for the top
     * @param files     the files, 1 to {@value #MAX_FILES_PER_UPLOAD}
     * @param user      the person
     * @return the new files, in the order given
     * @throws ApiException         as {@link #upload}, and with status 422 for no files or more than
     *                              {@value #MAX_FILES_PER_UPLOAD}
     * @throws UncheckedIOException if a file cannot be read or stored
     */
    @NotNull
    @Unmodifiable
    public List<AssetViews.Asset> uploadMany(@NotNull final UUID projectId,
                                             @Nullable final UUID folderId,
                                             @NotNull final List<Incoming> files,
                                             @NotNull final UserEntity user) {
        if (files.isEmpty() || files.size() > MAX_FILES_PER_UPLOAD) {
            throw ApiException.invalid("An upload adds 1 to " + MAX_FILES_PER_UPLOAD + " files, not "
                    + files.size());
        }
        final List<String> names = new ArrayList<>();
        final Set<String> keys = new HashSet<>();
        for (final Incoming file : files) {
            final String name = named(file, () -> EntryNames.require("file name", file.name()));
            if (!keys.add(EntryNames.key(name))) {
                throw ApiException.conflict(ProblemType.NAME_TAKEN, "The upload has two files named " + name)
                        .with("file", name);
            }
            names.add(name);
        }
        this.reads.executeWithoutResult(status -> {
            this.projects.require(projectId, user, ProjectRole.EDITOR);
            final FolderLens lens = this.folders.lens(projectId, user);
            lens.requireChange(folderId);
            for (final String name : names) {
                named(name, () -> {
                    this.folders.requireFree(lens, folderId, name, null);
                    return name;
                });
            }
        });
        final List<BlobService.Blob> stored = new ArrayList<>();
        for (int index = 0; index < files.size(); index++) {
            final Incoming file = files.get(index);
            stored.add(named(names.get(index), () -> this.storeContent(file)));
        }
        return Objects.requireNonNull(this.writes.execute(status -> {
            this.projects.require(projectId, user, ProjectRole.EDITOR);
            final ProjectEntity project = this.folders.lock(projectId);
            final FolderLens lens = this.folders.lens(projectId, user);
            lens.requireChange(folderId);
            final Instant now = this.clock.instant();
            final List<AssetViews.Asset> added = new ArrayList<>();
            for (int index = 0; index < files.size(); index++) {
                final String name = names.get(index);
                final BlobService.Blob blob = stored.get(index);
                named(name, () -> {
                    this.folders.requireFree(lens, folderId, name, null);
                    final List<String> path = new ArrayList<>(lens.names(folderId));
                    path.add(name);
                    this.folders.requireWithinLimits(project, path, false, "The file");
                    return name;
                });
                final List<String> place = new ArrayList<>(lens.names(folderId));
                place.add(name);
                // A file uploaded where documents wait for one becomes the file they refer to.
                final UUID reserved = this.pending.claim(projectId, place).orElse(null);
                final UUID id = this.add(projectId, folderId, name, files.get(index).name(), blob, user, now,
                        reserved);
                this.activity.fileChanged(projectId, id, name, folderId, ChangeKind.FILE_ADDED, null, null, user,
                        now);
                added.add(view(this.require(lens, id), lens, List.of(), null));
            }
            return List.copyOf(added);
        }));
    }

    /**
     * Adds an image a person attaches to a comment, beside the document the comment is on.
     *
     * <p>Commenting is allowed from the project role {@code COMMENTER} and wherever the person sees the document, so
     * the image is added where the document is, without the rights to change that folder: it is part of the comment.
     * The name is the one given, numbered when it is taken. Only images Parison shows are taken.
     *
     * @param projectId the project
     * @param folderId  the document's folder, or {@code null} for the top
     * @param name      the name to give the file, with its extension
     * @param file      the image
     * @param maxBytes  the most bytes the image may have; the server's limit for any file holds as well
     * @param user      the person, at least {@code COMMENTER}
     * @return the new file
     * @throws ApiException         with status 404 if the project or the folder does not exist or is hidden, 403 below
     *                              {@code COMMENTER}, 413 if the file is larger than either limit, 422 for an invalid
     *                              name, content that is no image, an image the limits or checks refuse, or a path
     *                              beyond the limits
     * @throws UncheckedIOException if the file cannot be read or stored
     */
    @NotNull
    public AssetViews.Asset attach(@NotNull final UUID projectId,
                                   @Nullable final UUID folderId,
                                   @NotNull final String name,
                                   @NotNull final Incoming file,
                                   final long maxBytes,
                                   @NotNull final UserEntity user) {
        final String checked = named(name, () -> EntryNames.require("file name", name));
        this.reads.executeWithoutResult(status -> {
            this.projects.require(projectId, user, ProjectRole.COMMENTER);
            final FolderLens lens = this.folders.lens(projectId, user);
            if (folderId != null) {
                lens.requireVisible(folderId);
            }
        });
        final BlobService.Blob blob = named(checked, () -> {
            try (InputStream input = file.content().open()) {
                return this.blobs.store(input, maxBytes);
            } catch (final IOException exception) {
                throw new UncheckedIOException(exception);
            }
        });
        if (!blob.media().mediaType().startsWith("image/")) {
            throw ApiException.invalid("A comment takes images (PNG, JPEG, GIF or WebP), and " + checked + " is none")
                    .with("file", checked);
        }
        return Objects.requireNonNull(this.writes.execute(status -> {
            this.projects.require(projectId, user, ProjectRole.COMMENTER);
            final ProjectEntity project = this.folders.lock(projectId);
            final FolderLens lens = this.folders.lens(projectId, user);
            if (folderId != null) {
                lens.requireVisible(folderId);
            }
            final String free = this.freeName(lens, folderId, checked);
            final List<String> path = new ArrayList<>(lens.names(folderId));
            path.add(free);
            named(free, () -> {
                this.folders.requireWithinLimits(project, path, false, "The file");
                return free;
            });
            final Instant now = this.clock.instant();
            final UUID id = this.add(projectId, folderId, free, file.name(), blob, user, now, null);
            this.activity.fileChanged(projectId, id, free, folderId, ChangeKind.FILE_ADDED, null, null, user, now);
            return view(this.require(lens, id), lens, List.of(), null);
        }));
    }

    /**
     * Returns a name that is free in a folder: the name itself, else the name numbered from 2 on.
     *
     * @param lens     the person's lens
     * @param folderId the folder, or {@code null} for the top
     * @param name     the wanted name
     * @return the free name
     * @throws ApiException with status 409 if a thousand numbers are taken as well
     */
    @NotNull
    private String freeName(@NotNull final FolderLens lens, @Nullable final UUID folderId, @NotNull final String name) {
        for (int number = 1; number <= 1000; number++) {
            final String candidate = number == 1 ? name : numbered(name, number);
            try {
                this.folders.requireFree(lens, folderId, candidate, null);
                return candidate;
            } catch (final ApiException taken) {
                if (number == 1000) {
                    throw taken;
                }
            }
        }
        throw new IllegalStateException("The loop returns or throws by its last number");
    }

    /**
     * Replaces a file's content with a new revision.
     *
     * @param projectId the project
     * @param fileId    the file
     * @param file      the new content; its name is kept as the revision's original name, the file keeps its own
     * @param version   the version the replacement is based on
     * @param user      the person
     * @return the file after the replacement
     * @throws ApiException         with status 404 if the project or the file does not exist or is hidden, 403 if
     *                              the person may not change it, 409 for an outdated version, 413 if the file is
     *                              larger than the limit, 422 for a missing version or an image the limits or checks
     *                              refuse
     * @throws UncheckedIOException if the file cannot be read or stored
     */
    @NotNull
    public AssetViews.Asset replace(@NotNull final UUID projectId,
                                    @NotNull final UUID fileId,
                                    @NotNull final Incoming file,
                                    @Nullable final Long version,
                                    @NotNull final UserEntity user) {
        final long expected = Names.requireVersion(version);
        final String original = file.name();
        this.reads.executeWithoutResult(status -> {
            this.projects.require(projectId, user, ProjectRole.EDITOR);
            final FolderLens lens = this.folders.lens(projectId, user);
            final AssetStore.Asset current = this.require(lens, fileId);
            lens.requireChange(current.folderId());
            requireVersion(current, expected);
        });
        final BlobService.Blob blob = this.storeContent(file);
        return Objects.requireNonNull(this.writes.execute(status -> this.addRevision(projectId, fileId, blob,
                original, expected, user)));
    }

    /**
     * Makes an earlier revision's content current again, as a new revision.
     *
     * @param projectId the project
     * @param fileId    the file
     * @param number    the revision to restore
     * @param version   the version the restore is based on
     * @param user      the person
     * @return the file after the restore
     * @throws ApiException with status 404 if the project, the file or the revision does not exist or the file is
     *                      hidden, 403 if the person may not change it, 409 for an outdated version, 422 for a
     *                      missing version
     */
    @NotNull
    @Transactional
    public AssetViews.Asset restore(@NotNull final UUID projectId,
                                    @NotNull final UUID fileId,
                                    final int number,
                                    @Nullable final Long version,
                                    @NotNull final UserEntity user) {
        final long expected = Names.requireVersion(version);
        this.projects.require(projectId, user, ProjectRole.EDITOR);
        final FolderLens lens = this.folders.lens(projectId, user);
        final AssetStore.Asset file = this.require(lens, fileId);
        final AssetStore.Revision revision = this.store.revision(file.id(), number)
                .orElseThrow(() -> ApiException.notFound("File " + fileId + " has no revision " + number));
        final BlobService.Blob blob = this.blobs.find(revision.hash()).orElseThrow(
                () -> new IllegalStateException("The content of revision " + number + " of " + fileId + " is gone"));
        return this.addRevision(projectId, fileId, blob, revision.originalName(), expected, user);
    }

    /**
     * Lists the revisions of a file the person sees.
     *
     * @param projectId the project
     * @param fileId    the file
     * @param user      the person
     * @return the revisions, newest first
     * @throws ApiException with status 404 if the project or the file does not exist or is hidden
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<AssetViews.Revision> revisions(@NotNull final UUID projectId,
                                               @NotNull final UUID fileId,
                                               @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final AssetStore.Asset file = this.require(this.folders.lens(projectId, user), fileId);
        final List<AssetStore.Revision> revisions = this.store.revisions(file.id());
        final Map<UUID, AccountViews.UserReference> people = this.users.of(revisions.stream()
                .map(AssetStore.Revision::createdBy).filter(Objects::nonNull).toList());
        // The earliest revision with the same content, so a restored revision can say where it came from.
        final Map<BlobHash, Integer> first = new HashMap<>();
        for (final AssetStore.Revision revision : revisions) {
            first.merge(revision.hash(), revision.number(), Math::min);
        }
        return revisions.stream().map(revision -> {
            final int earliest = first.getOrDefault(revision.hash(), revision.number());
            return new AssetViews.Revision(revision.number(), revision.number() == file.currentRevision(),
                    revision.size(), revision.media().mediaType(), revision.media().width(),
                    revision.media().height(), revision.media().frames(), revision.media().durationMs(),
                    revision.originalName(),
                    revision.createdAt(), revision.createdBy() == null ? null : people.get(revision.createdBy()),
                    earliest < revision.number() ? earliest : null);
        }).toList();
    }

    /**
     * Finds a revision's content for a person who sees the file.
     *
     * @param projectId the project
     * @param fileId    the file
     * @param number    the revision
     * @param user      the person
     * @return the content to hand out
     * @throws ApiException with status 404 if the project, the file or the revision does not exist or the file is
     *                      hidden
     */
    @NotNull
    @Transactional(readOnly = true)
    public Content content(@NotNull final UUID projectId,
                           @NotNull final UUID fileId,
                           final int number,
                           @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final AssetStore.Asset file = this.require(this.folders.lens(projectId, user), fileId);
        final AssetStore.Revision revision = this.store.revision(file.id(), number)
                .orElseThrow(() -> ApiException.notFound("File " + fileId + " has no revision " + number));
        return new Content(file.name(), StoredRevision.of(revision));
    }

    /**
     * Finds or makes the preview of a revision for a person who sees the file.
     *
     * @param projectId the project
     * @param fileId    the file
     * @param number    the revision
     * @param size      the preview's size, one of {@link ImagePreviews#SIZES}
     * @param user      the person
     * @return the preview, or empty if the revision has none: it is no image, or it cannot be decoded
     * @throws ApiException with status 404 if the project, the file or the revision does not exist or the file is
     *                      hidden, 422 for a size that is not offered, 503 if it cannot be made now: busy, too
     *                      slow, or the bytes unreadable
     */
    @NotNull
    public Optional<Preview> preview(@NotNull final UUID projectId,
                                     @NotNull final UUID fileId,
                                     final int number,
                                     final int size,
                                     @NotNull final UserEntity user) {
        if (!ImagePreviews.SIZES.contains(size)) {
            throw ApiException.invalid("A preview is " + ImagePreviews.SIZES + " pixels, not " + size);
        }
        final Content content = Objects.requireNonNull(this.reads.execute(status -> this.content(projectId, fileId,
                number, user)));
        final StoredRevision revision = content.revision();
        return this.previews.preview(new BlobService.Blob(revision.hash(), revision.size(), revision.media()), size)
                .map(found -> new Preview(content, found.file()));
    }

    /**
     * Collects many images for one answer.
     *
     * <p>Files that do not exist or that the person does not see are left out without a word, so the answer is the
     * same for both. Files the person sees but the batch does not carry are listed with a reason.
     *
     * @param projectId the project
     * @param items     the files, at most {@value #MAX_BATCH_FILES}
     * @param preview   the preview size to answer with, or {@code null} for the originals
     * @param user      the person
     * @return what to send
     * @throws ApiException with status 404 if the project does not exist or the person is no member, 422 for no
     *                      files, too many, an item without an id, or a preview size that is not offered
     */
    @NotNull
    public BatchAnswer batch(@NotNull final UUID projectId,
                             @NotNull final List<AssetViews.BatchItem> items,
                             @Nullable final Integer preview,
                             @NotNull final UserEntity user) {
        if (items.isEmpty() || items.size() > MAX_BATCH_FILES) {
            throw ApiException.invalid("A batch asks for 1 to " + MAX_BATCH_FILES + " files, not " + items.size());
        }
        if (preview != null && !ImagePreviews.SIZES.contains(preview)) {
            throw ApiException.invalid("A preview is " + ImagePreviews.SIZES + " pixels, not " + preview);
        }
        final Map<UUID, Integer> wanted = new LinkedHashMap<>();
        for (final AssetViews.BatchItem item : items) {
            if (item.id() == null) {
                throw ApiException.invalid("Every file of a batch needs an id");
            }
            wanted.putIfAbsent(item.id(), item.revision());
        }
        final List<AssetStore.Revision> found = Objects.requireNonNull(this.reads.execute(status -> {
            this.projects.require(projectId, user, ProjectRole.VIEWER);
            final FolderLens lens = this.folders.lens(projectId, user);
            final List<AssetStore.Revision> revisions = new ArrayList<>();
            for (final AssetStore.Asset file : lens.filter(this.store.findAll(projectId, wanted.keySet()),
                    AssetStore.Asset::folderId)) {
                final Integer number = wanted.get(file.id());
                this.store.revision(file.id(), number == null ? file.currentRevision() : number)
                        .ifPresent(revisions::add);
            }
            return revisions;
        }));
        final Map<UUID, AssetStore.Revision> byId = new LinkedHashMap<>();
        found.forEach(revision -> byId.put(revision.assetId(), revision));
        final List<BatchFile> parts = new ArrayList<>();
        final List<AssetViews.BatchSkip> skipped = new ArrayList<>();
        long total = 0;
        for (final UUID id : wanted.keySet()) {
            final AssetStore.Revision revision = byId.get(id);
            if (revision == null) {
                continue;
            }
            if (!revision.media().isImage()) {
                skipped.add(new AssetViews.BatchSkip(id, "not-image"));
                continue;
            }
            final BatchFile part = this.batchFile(revision, preview, skipped);
            if (part == null) {
                continue;
            }
            if (total + part.length() > MAX_BATCH_BYTES) {
                skipped.add(new AssetViews.BatchSkip(id, "too-large"));
                continue;
            }
            total += part.length();
            parts.add(part);
        }
        return new BatchAnswer(List.copyOf(parts), List.copyOf(skipped));
    }

    /**
     * Decides what a batch carries for one image: its preview or its original.
     *
     * @param revision the image's revision
     * @param preview  the preview size, or {@code null} for the original
     * @param skipped  receives the reason if the image is left out
     * @return the part, or {@code null} if it is left out
     */
    @Nullable
    private BatchFile batchFile(@NotNull final AssetStore.Revision revision,
                                @Nullable final Integer preview,
                                @NotNull final List<AssetViews.BatchSkip> skipped) {
        if (preview != null) {
            // A batch never decodes: it carries what is ready and names the rest, which the client then asks for one
            // by one, so one batch never holds a decoder or a request for long.
            final ImagePreviews.Peek peek = this.previews.peek(new BlobService.Blob(revision.hash(), revision.size(),
                    revision.media()), preview);
            if (peek.state() != ImagePreviews.State.READY) {
                skipped.add(new AssetViews.BatchSkip(revision.assetId(),
                        peek.state() == ImagePreviews.State.NONE ? "no-preview" : "pending"));
                return null;
            }
            final Path file = Objects.requireNonNull(peek.preview()).file();
            if (file != null) {
                try {
                    return new BatchFile(StoredRevision.of(revision), true, "image/png", Files.size(file), file);
                } catch (final IOException exception) {
                    throw new UncheckedIOException(exception);
                }
            }
        }
        if (revision.size() > MAX_BATCH_FILE_BYTES) {
            skipped.add(new AssetViews.BatchSkip(revision.assetId(), "too-large"));
            return null;
        }
        return new BatchFile(StoredRevision.of(revision), false, revision.media().mediaType(), revision.size(), null);
    }

    /**
     * Renames or moves a file, or both at once.
     *
     * @param projectId the project
     * @param fileId    the file
     * @param name      the new name, or {@code null} to keep it
     * @param move      whether to move it
     * @param folderId  the folder to move it into, or {@code null} for the top; used only if {@code move}
     * @param version   the version the change is based on
     * @param user      the person
     * @return the file after the change
     * @throws ApiException with status 404 if the project, the file or the target folder does not exist or is hidden
     *                      from the person, 403 if they may not change the file or the target, or the move would show
     *                      the file to more people, 409 for an outdated version or a name taken there, 422 for an
     *                      invalid name, a missing version or a path beyond the limits
     */
    @NotNull
    @Transactional
    public AssetViews.Asset change(@NotNull final UUID projectId,
                                   @NotNull final UUID fileId,
                                   @Nullable final String name,
                                   final boolean move,
                                   @Nullable final UUID folderId,
                                   @Nullable final Long version,
                                   @NotNull final UserEntity user) {
        final long expected = Names.requireVersion(version);
        final String checked = name == null ? null : EntryNames.require("file name", name);
        this.projects.require(projectId, user, ProjectRole.EDITOR);
        final ProjectEntity project = this.folders.lock(projectId);
        final FolderLens lens = this.folders.lens(projectId, user);
        final AssetStore.Asset file = this.require(lens, fileId);
        lens.requireChange(file.folderId());
        requireVersion(file, expected);
        final String newName = checked == null ? file.name() : checked;
        final UUID target = move ? folderId : file.folderId();
        final boolean moving = !Objects.equals(file.folderId(), target);
        final boolean renaming = !newName.equals(file.name());
        if (!moving && !renaming) {
            return this.view(file, lens, user, null);
        }
        if (moving) {
            lens.requireChange(target);
            this.folders.requireNotWidening(lens, file.folderId(), target);
        }
        if (moving || !EntryNames.key(newName).equals(file.nameKey())) {
            this.folders.requireFree(lens, target, newName, file.id());
        }
        final List<String> names = new ArrayList<>(lens.names(target));
        names.add(newName);
        this.folders.requireWithinLimits(project, names, false, "The file");
        final Instant now = this.clock.instant();
        if (!this.store.change(file.id(), newName, EntryNames.key(newName), target, now, user.id(), expected)) {
            throw outdated();
        }
        if (renaming) {
            this.activity.fileChanged(projectId, fileId, newName, target, ChangeKind.FILE_RENAMED, file.name(), null,
                    user, now);
        }
        if (moving) {
            this.activity.fileChanged(projectId, fileId, newName, target, ChangeKind.FILE_MOVED, null,
                    file.folderId(), user, now);
        }
        this.changes.publishEvent(FilesPlaced.file(projectId, target, newName));
        return this.view(this.require(lens, fileId), lens, user, null);
    }

    /**
     * Deletes a file by moving it to the trash with its revisions, from where it can be brought back for a day.
     *
     * @param projectId the project
     * @param fileId    the file
     * @param version   the version the deletion is based on
     * @param user      the person
     * @return what went, with the id that undoes it
     * @throws ApiException with status 404 if the project or the file does not exist or is hidden from the person,
     *                      403 if they may not change it, 409 for an outdated version or
     *                      {@link ProblemType#FILE_IN_USE} if documents use it, 422 for a missing version
     */
    @NotNull
    @Transactional
    public FolderViews.EntriesDeleted delete(@NotNull final UUID projectId,
                                             @NotNull final UUID fileId,
                                             @Nullable final Long version,
                                             @NotNull final UserEntity user) {
        return this.delete(projectId, fileId, version, false, user);
    }

    /**
     * Deletes a file by moving it to the trash with its revisions, even if documents use it when the person forces
     * it.
     *
     * <p>Nothing deletes a file for good at once: the deletion is based on the version the person read and answers
     * with the id that undoes it. It is the deletion of a selection of one,
     * {@link FolderService#deleteEntries(UUID, List, boolean, List, UserEntity)}. A file that documents use is refused
     * with {@link ProblemType#FILE_IN_USE} and the documents the person sees, unless {@code force} is set by an owner
     * or administrator; the references then point at nothing until the deletion is undone.
     *
     * @param projectId the project
     * @param fileId    the file
     * @param version   the version the deletion is based on
     * @param force     whether to delete it even if documents use it
     * @param user      the person
     * @return what went, with the id that undoes it
     * @throws ApiException with status 404 if the project or the file does not exist or is hidden from the person,
     *                      403 if they may not change it or force it without being an owner or administrator, 409 for
     *                      an outdated version or {@link ProblemType#FILE_IN_USE} if documents use it, 422 for a
     *                      missing version
     */
    @NotNull
    @Transactional
    public FolderViews.EntriesDeleted delete(@NotNull final UUID projectId,
                                             @NotNull final UUID fileId,
                                             @Nullable final Long version,
                                             final boolean force,
                                             @NotNull final UserEntity user) {
        return this.folders.deleteFile(projectId, fileId, Names.requireVersion(version), force, user);
    }

    /**
     * Stores a file as it is, for an import that creates the project and its folders itself.
     *
     * <p>The caller holds the project's lock, has checked the name by the rules of the tree and made it free in the
     * folder, and has checked that the folder belongs to the project; the content was stored by
     * {@link #storeKept(TemporaryFile)} before the caller's transaction began.
     *
     * @param projectId the project
     * @param folderId  the folder, or {@code null} for the top
     * @param name      the name, checked and free
     * @param content   the stored content
     * @param user      the importer
     * @return the new file's id
     */
    @NotNull
    public UUID keep(@NotNull final UUID projectId,
                     @Nullable final UUID folderId,
                     @NotNull final String name,
                     @NotNull final BlobService.Blob content,
                     @NotNull final UserEntity user) {
        return this.keep(projectId, folderId, name, List.of(content), user);
    }

    /**
     * Stores a file with several revisions, for an archive import that brings revisions documents pin.
     *
     * <p>As {@link #keep(UUID, UUID, String, BlobService.Blob, UserEntity)}; the revisions are numbered 1, 2, 3 ... in
     * the order given, and the last is the current one.
     *
     * @param projectId the project
     * @param folderId  the folder, or {@code null} for the top
     * @param name      the name, checked and free
     * @param contents  the stored content of each revision, oldest first; at least one
     * @param user      the importer
     * @return the new file's id
     * @throws IllegalArgumentException if {@code contents} is empty
     */
    @NotNull
    public UUID keep(@NotNull final UUID projectId,
                     @Nullable final UUID folderId,
                     @NotNull final String name,
                     @NotNull final List<BlobService.Blob> contents,
                     @NotNull final UserEntity user) {
        if (contents.isEmpty()) {
            throw new IllegalArgumentException("A file has at least one revision");
        }
        final Instant now = this.clock.instant();
        final UUID id = this.add(projectId, folderId, name, name, contents.getFirst(), user, now, null);
        this.changes.publishEvent(FilesPlaced.file(projectId, folderId, name));
        for (int index = 1; index < contents.size(); index++) {
            final UUID revisionId = UUID.fromString(OrderedIds.next(this.clock));
            final BlobService.Blob blob = contents.get(index);
            if (!this.store.addRevision(projectId, new AssetStore.NewRevision(revisionId, id, index + 1,
                    blob.hash(), name, now, user.id()), now, user.id(), index - 1L)) {
                throw new IllegalStateException("The new file " + id + " changed while its revisions were added");
            }
            this.blobs.use(projectId, OWNER_KIND, revisionId, blob.hash());
        }
        return id;
    }

    /**
     * Finds a revision of a file, for an export that has already checked that the person sees the file.
     *
     * @param fileId the file
     * @param number the revision's number
     * @return the revision, or empty if the file has no such revision
     */
    @NotNull
    public Optional<AssetStore.Revision> revisionOf(@NotNull final UUID fileId, final int number) {
        return this.store.revision(fileId, number);
    }

    /**
     * Opens the bytes of a revision, for an export that has already checked that the person sees its file.
     *
     * @param revision the revision
     * @return the bytes; the caller closes the stream
     * @throws IOException if the stored content cannot be opened
     */
    @NotNull
    public InputStream open(@NotNull final AssetStore.Revision revision) throws IOException {
        return this.blobs.open(revision.hash());
    }

    /**
     * Stores a file of an import as it is, before the import's transaction begins.
     *
     * <p>Content the sniffer refuses as an image is kept as a plain file, so an import never fails on one broken
     * image and the export returns its bytes unchanged.
     *
     * @param content the bytes, streamed from the temporary file they were unpacked into
     * @return the stored content, for {@link #keep}
     * @throws ApiException         with status 413 if the file is larger than any file may be
     * @throws UncheckedIOException if the temporary file cannot be read
     */
    @NotNull
    public BlobService.Blob storeKept(@NotNull final TemporaryFile content) {
        try (InputStream input = content.open()) {
            return this.blobs.keep(input, FileLimits.MAX_FILE_BYTES);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Copies the bytes of a file's current revision into a stream, for an export that has already checked that the
     * person sees it.
     *
     * @param file   the file
     * @param output receives the bytes; it is not closed
     * @throws UncheckedIOException if the bytes cannot be copied
     */
    public void copyContentOf(@NotNull final AssetStore.Asset file, @NotNull final OutputStream output) {
        try (InputStream input = this.blobs.open(file.hash())) {
            input.transferTo(output);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Returns a file name with a number added before its extension, for a name taken in a folder.
     *
     * @param name   the name, a valid one
     * @param number the number to add, at least 2
     * @return {@code "logo (2).png"} for {@code logo.png}; a name without an extension, or one too long for the number
     *         before it, gets the number at its end by {@link EntryNames#numbered(String, int)}
     * @throws IllegalArgumentException if {@code number} is below 2
     */
    @NotNull
    public static String numbered(@NotNull final String name, final int number) {
        final int dot = name.lastIndexOf('.');
        if (dot > 0) {
            final String numbered = EntryNames.numbered(name.substring(0, dot), number) + name.substring(dot);
            if (numbered.length() <= EntryNames.MAX_LENGTH && EntryNames.problem(numbered) == null) {
                return numbered;
            }
        }
        return EntryNames.numbered(name, number);
    }

    /**
     * Adds a file with its first revision and records that the revision uses its content.
     *
     * @param projectId    the project
     * @param folderId     the folder, or {@code null}
     * @param name         the name, checked and free
     * @param originalName the name the content came with
     * @param blob         the content, stored
     * @param user         who adds it
     * @param now          when
     * @param reserved     the id reserved for the file's place, or {@code null} for a new one
     * @return the new file's id
     */
    @NotNull
    private UUID add(@NotNull final UUID projectId,
                     @Nullable final UUID folderId,
                     @NotNull final String name,
                     @NotNull final String originalName,
                     @NotNull final BlobService.Blob blob,
                     @NotNull final UserEntity user,
                     @NotNull final Instant now,
                     @Nullable final UUID reserved) {
        final UUID id = reserved != null ? reserved : UUID.fromString(OrderedIds.next(this.clock));
        final UUID revisionId = UUID.fromString(OrderedIds.next(this.clock));
        this.store.insert(new AssetStore.Row(id, projectId, folderId, name, EntryNames.key(name), 1, 1, now, now,
                user.id(), 0L), new AssetStore.NewRevision(revisionId, id, 1, blob.hash(), originalName(originalName,
                name), now, user.id()));
        this.blobs.use(projectId, OWNER_KIND, revisionId, blob.hash());
        return id;
    }

    /**
     * Adds a revision with stored content to a file, in the caller's transaction.
     *
     * @param projectId    the project
     * @param fileId       the file
     * @param blob         the content
     * @param originalName the name the content came with
     * @param expected     the version the change is based on
     * @param user         the person
     * @return the file after the change
     * @throws ApiException with status 404, 403 or 409 as {@link #replace}
     */
    @NotNull
    private AssetViews.Asset addRevision(@NotNull final UUID projectId,
                                         @NotNull final UUID fileId,
                                         @NotNull final BlobService.Blob blob,
                                         @NotNull final String originalName,
                                         final long expected,
                                         @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.EDITOR);
        this.folders.lock(projectId);
        final FolderLens lens = this.folders.lens(projectId, user);
        final AssetStore.Asset file = this.require(lens, fileId);
        lens.requireChange(file.folderId());
        requireVersion(file, expected);
        final Instant now = this.clock.instant();
        final UUID revisionId = UUID.fromString(OrderedIds.next(this.clock));
        if (!this.store.addRevision(projectId, new AssetStore.NewRevision(revisionId, file.id(), file.revisions() + 1,
                blob.hash(), originalName(originalName, file.name()), now, user.id()), now, user.id(), expected)) {
            throw outdated();
        }
        this.blobs.use(projectId, OWNER_KIND, revisionId, blob.hash());
        this.activity.fileChanged(projectId, fileId, file.name(), file.folderId(), ChangeKind.FILE_REPLACED, null,
                null, user, now);
        return this.view(this.require(lens, fileId), lens, user, this.references.sizeChange(lens, user, fileId,
                file.media(), blob.media()));
    }

    /**
     * Streams a file's content into the store.
     *
     * @param file the file
     * @return the stored content
     * @throws UncheckedIOException if the file cannot be read
     */
    @NotNull
    private BlobService.Blob storeContent(@NotNull final Incoming file) {
        try (InputStream input = file.content().open()) {
            return this.blobs.store(input);
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /**
     * Finds a file the person sees.
     *
     * @param lens   the person's lens
     * @param fileId the file
     * @return the file
     * @throws ApiException with status 404 if there is no such file or the person does not see its folder
     */
    @NotNull
    private AssetStore.Asset require(@NotNull final FolderLens lens, @NotNull final UUID fileId) {
        final AssetStore.Asset file = this.store.find(lens.projectId(), fileId)
                .orElseThrow(() -> missing(lens.projectId(), fileId));
        if (!lens.sees(file.folderId())) {
            throw missing(lens.projectId(), fileId);
        }
        return file;
    }

    /**
     * Runs a check for one file of an upload and names the file in its refusal.
     *
     * @param <T>   the result
     * @param name  the file's name
     * @param check the check
     * @return the check's result
     * @throws ApiException the check's refusal, with a {@code file} member naming the file
     */
    @NotNull
    private static <T> T named(@NotNull final String name, @NotNull final Supplier<T> check) {
        try {
            return check.get();
        } catch (final ApiException refusal) {
            throw refusal.with("file", name);
        }
    }

    /**
     * Runs a check of an incoming file and names the file in its refusal.
     *
     * @param <T>   the result
     * @param file  the file
     * @param check the check
     * @return the check's result
     * @throws ApiException the check's refusal, with a {@code file} member naming the file as it was sent
     */
    @NotNull
    private static <T> T named(@NotNull final Incoming file, @NotNull final Supplier<T> check) {
        return named(file.name(), check);
    }

    /**
     * Returns the name a revision records as the one its content came with.
     *
     * @param original the name sent with the content
     * @param fallback the file's name, for a name that is no valid name of the tree, such as an empty or too long one
     * @return the name to record
     */
    @NotNull
    private static String originalName(@NotNull final String original, @NotNull final String fallback) {
        return original.length() <= EntryNames.MAX_LENGTH && EntryNames.problem(original) == null ? original : fallback;
    }

    /**
     * Turns a stored file into its view.
     *
     * @param file       the file
     * @param lens       the person's lens
     * @param usedBy     the documents the person sees that use it
     * @param sizeChange the size change a replacement or restore made, or {@code null}
     * @return the view
     */
    @NotNull
    private static AssetViews.Asset view(@NotNull final AssetStore.Asset file,
                                         @NotNull final FolderLens lens,
                                         @NotNull final List<UUID> usedBy,
                                         @Nullable final ReferenceViews.SizeChange sizeChange) {
        return new AssetViews.Asset(file.id(), file.folderId(), file.name(), file.currentRevision(), file.revisions(),
                file.size(), file.media().mediaType(), file.media().width(), file.media().height(),
                file.media().frames(), file.media().durationMs(), file.updatedAt(), file.version(),
                lens.changes(file.folderId()), usedBy, sizeChange);
    }

    /**
     * Turns a stored file into its view, with the documents the person sees that use it.
     *
     * @param file       the file
     * @param lens       the person's lens
     * @param user       the person, whose access decides which documents they see
     * @param sizeChange the size change a replacement or restore made, or {@code null}
     * @return the view
     */
    @NotNull
    private AssetViews.Asset view(@NotNull final AssetStore.Asset file,
                                  @NotNull final FolderLens lens,
                                  @NotNull final UserEntity user,
                                  @Nullable final ReferenceViews.SizeChange sizeChange) {
        return view(file, lens, this.references.usedBy(lens, user, List.of(file.id())).getOrDefault(file.id(),
                List.of()), sizeChange);
    }

    /**
     * Checks a file's version.
     *
     * @param file     the file
     * @param expected the version the client read
     * @throws ApiException with status 409 and {@link ProblemType#VERSION_CONFLICT} if they differ
     */
    private static void requireVersion(@NotNull final AssetStore.Asset file, final long expected) {
        if (file.version() != expected) {
            throw outdated();
        }
    }

    /**
     * Describes a change based on an outdated version.
     *
     * @return the typed {@code 409} to throw
     */
    @NotNull
    private static ApiException outdated() {
        return ApiException.conflict(ProblemType.VERSION_CONFLICT, "The file was changed in the meantime; reload it "
                + "and try again");
    }

    /**
     * Describes a file that does not exist or is hidden; the two read the same.
     *
     * @param projectId the project
     * @param fileId    the file
     * @return the {@code 404} to throw
     */
    @NotNull
    private static ApiException missing(@NotNull final UUID projectId, @NotNull final UUID fileId) {
        return ApiException.notFound("Project " + projectId + " has no file " + fileId);
    }

    /**
     * Opens the bytes of an incoming file, once.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Source {

        /**
         * Opens the bytes.
         *
         * @return the stream; the caller closes it
         * @throws IOException if the bytes cannot be read
         */
        @NotNull
        InputStream open() throws IOException;
    }

    /**
     * A file someone sends.
     *
     * @param name    the file's name as it was sent, with its extension
     * @param content opens its bytes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Incoming(@NotNull String name, @NotNull Source content) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if an argument is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Incoming {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(content, "content");
        }
    }

    /**
     * A revision's stored content, as the endpoints hand it out.
     *
     * @param id      the revision's id
     * @param assetId the file
     * @param number  the revision's number
     * @param hash    the content
     * @param size    its size in bytes
     * @param media   what it is
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record StoredRevision(@NotNull UUID id,
                                 @NotNull UUID assetId,
                                 int number,
                                 @NotNull BlobHash hash,
                                 long size,
                                 @NotNull MediaInfo media) {

        /**
         * Describes a stored revision.
         *
         * @param revision the revision's row
         * @return the description
         */
        @NotNull
        static StoredRevision of(@NotNull final AssetStore.Revision revision) {
            return new StoredRevision(revision.id(), revision.assetId(), revision.number(), revision.hash(),
                    revision.size(), revision.media());
        }
    }

    /**
     * A revision's content to hand out.
     *
     * @param name     the file's name
     * @param revision the revision
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Content(@NotNull String name, @NotNull StoredRevision revision) {

        /**
         * Tells whether the content may be shown inline: an image or a sound the sniffer checked.
         *
         * @return {@code true} for an image or a sound, {@code false} for anything that is only ever an attachment
         */
        public boolean inline() {
            return this.revision.media().isImage() || this.revision.media().isSound();
        }
    }

    /**
     * A revision's preview to hand out.
     *
     * @param content the revision
     * @param file    the preview's PNG, or {@code null} if the original stands in for it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Preview(@NotNull Content content, @Nullable Path file) {
    }

    /**
     * One file a batch carries.
     *
     * @param revision  the revision
     * @param preview   whether the bytes are a preview
     * @param mediaType the media type of the bytes
     * @param length    how many bytes
     * @param file      the preview's PNG, or {@code null} for the original's stored content
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BatchFile(@NotNull StoredRevision revision,
                            boolean preview,
                            @NotNull String mediaType,
                            long length,
                            @Nullable Path file) {
    }

    /**
     * What a batch answers.
     *
     * @param files   the files to send, in order
     * @param skipped the files left out although the person sees them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record BatchAnswer(@NotNull @Unmodifiable List<BatchFile> files,
                              @NotNull @Unmodifiable List<AssetViews.BatchSkip> skipped) {
    }
}
