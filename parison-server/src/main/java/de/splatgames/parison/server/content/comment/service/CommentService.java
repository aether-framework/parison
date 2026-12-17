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

package de.splatgames.parison.server.content.comment.service;

import de.splatgames.aether.datafixers.api.DataVersion;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.comment.CommentAnchor;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.server.common.actor.AgentReferences;
import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.asset.dto.AssetViews;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.asset.service.AssetService;
import de.splatgames.parison.server.content.blob.service.media.MediaInfo;
import de.splatgames.parison.server.content.comment.dto.CommentViews;
import de.splatgames.parison.server.content.comment.persistence.CommentStore;
import de.splatgames.parison.server.content.comment.web.v1.CommentController;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.PayloadMigrator;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.content.history.dto.HistoryViews;
import de.splatgames.parison.server.content.history.service.HistoryService;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.workspace.activity.service.ActivityRecorder;
import de.splatgames.parison.server.workspace.activity.service.ChangeKind;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Keeps the comments on documents: threads with replies, resolved and reopened, each pinned to the whole document or
 * to a place its module's anchor names, with images from the project's files.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>Comments follow the document: whoever sees a document (project role {@code VIEWER} and its folder) reads its
 *       comments, and a document hidden from someone is answered with 404, the same as one that does not exist.</li>
 *   <li>Writing, replying, resolving and reopening needs the project role {@code COMMENTER}, and the document's module
 *       turned on in the project; changing a document's folder is not needed, since a comment changes no
 *       content.</li>
 *   <li>Only the author changes a comment. The author, and owners and administrators of the project, delete it. A
 *       first comment deleted while replies remain is kept as deleted, so the thread keeps its place; when its last
 *       reply goes, the thread goes.</li>
 *   <li>An anchor is accepted only when the document's type declares one, as that payload type, migrated to its
 *       current data version and decoded by its codec. Images are files the person sees that are images.</li>
 *   <li>An agent writes comments for its person: the comment is the person's, and names the agent that wrote it,
 *       so people see "Aiko (via Claude)" or "Claude (for Aiko)". An agent deletes, resolves and reopens only what it
 *       wrote itself; people resolve the threads of others. Once the person rewrites the text, the comment is the
 *       person's own.</li>
 *   <li>Every change is recorded in the project's activity, indexes the images in the reference index under the part
 *       key {@value ReferenceStore#COMMENTS} so "used in" names the document, and tells the people who have the
 *       document open.</li>
 * </ul>
 *
 * <p>The service is thread-safe; the replies, deletions and changes of state of one thread run one after another.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CommentController
 */
@Service
public class CommentService {

    /**
     * The longest text of a comment, in characters.
     */
    public static final int MAX_BODY = 10_000;

    /**
     * The most images one comment shows.
     */
    public static final int MAX_IMAGES = 8;

    /**
     * The largest anchor, in UTF-8 bytes of its JSON text.
     */
    public static final int MAX_ANCHOR_BYTES = 256 * 1024;

    /**
     * The most threads one import brings in.
     */
    public static final int MAX_IMPORT = 2_000;

    /**
     * The most replies one imported thread brings.
     */
    public static final int MAX_IMPORTED_REPLIES = 200;

    /**
     * Writes and reads the stored JSON.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Stores the comments.
     */
    @NotNull
    private final CommentStore store;

    /**
     * Checks project roles.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Finds documents.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Judges folder access.
     */
    @NotNull
    private final FolderService folders;

    /**
     * The installed modules, for anchors.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Migrates anchors.
     */
    @NotNull
    private final PayloadMigrator payloads;

    /**
     * Finds the files comments show.
     */
    @NotNull
    private final AssetStore files;

    /**
     * Adds images people attach.
     */
    @NotNull
    private final AssetService assets;

    /**
     * The reference index.
     */
    @NotNull
    private final ReferenceStore references;

    /**
     * Records the project's activity.
     */
    @NotNull
    private final ActivityRecorder activity;

    /**
     * Describes people.
     */
    @NotNull
    private final HistoryService history;

    /**
     * Finds the authors of imported comments.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Publishes the changes after they committed.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * The source of ids and times.
     */
    @NotNull
    private final Clock clock;

    /**
     * Runs the read-only checks before an attachment is stored, apart from its own transaction.
     */
    @NotNull
    private final TransactionTemplate reads;

    /**
     * The bounds of one document's comments.
     */
    @NotNull
    private final CommentProperties limits;

    /**
     * Asks what the person's access allows of a document, module rules included.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Names the agents that wrote comments for their people.
     */
    @NotNull
    private final AgentReferences agents;

    /**
     * Creates the service.
     *
     * @param store      stores the comments
     * @param projects   checks project roles
     * @param documents  finds documents
     * @param folders    judges folder access
     * @param registry   the installed modules
     * @param payloads   migrates anchors
     * @param files      finds files
     * @param assets     adds attached images
     * @param references the reference index
     * @param activity   records the activity
     * @param history    describes people
     * @param users      finds accounts
     * @param events     publishes changes
     * @param clock      the source of ids and times
     * @param manager    runs transactions
     * @param limits     the bounds of one document's comments
     * @param guard      asks what the person's access allows of a document, module rules included
     * @param agents     names the agents that wrote comments for their people
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("ParameterNumber")
    public CommentService(@NotNull final CommentStore store,
                          @NotNull final ProjectService projects,
                          @NotNull final DocumentRepository documents,
                          @NotNull final FolderService folders,
                          @NotNull final ModuleRegistry registry,
                          @NotNull final PayloadMigrator payloads,
                          @NotNull final AssetStore files,
                          @NotNull final AssetService assets,
                          @NotNull final ReferenceStore references,
                          @NotNull final ActivityRecorder activity,
                          @NotNull final HistoryService history,
                          @NotNull final UserRepository users,
                          @NotNull final ApplicationEventPublisher events,
                          @NotNull final Clock clock,
                          @NotNull final PlatformTransactionManager manager,
                          @NotNull final CommentProperties limits,
                          @NotNull final DocumentGuard guard,
                          @NotNull final AgentReferences agents) {
        this.guard = Objects.requireNonNull(guard, "guard");
        this.agents = Objects.requireNonNull(agents, "agents");
        this.store = Objects.requireNonNull(store, "store");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.payloads = Objects.requireNonNull(payloads, "payloads");
        this.files = Objects.requireNonNull(files, "files");
        this.assets = Objects.requireNonNull(assets, "assets");
        this.references = Objects.requireNonNull(references, "references");
        this.activity = Objects.requireNonNull(activity, "activity");
        this.history = Objects.requireNonNull(history, "history");
        this.users = Objects.requireNonNull(users, "users");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.reads = new TransactionTemplate(Objects.requireNonNull(manager, "manager"));
        this.reads.setReadOnly(true);
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    /**
     * Lists the threads of a document.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param state      {@code open} (also for {@code null}), {@code resolved} or {@code all}
     * @param user       the person, at least {@code VIEWER}
     * @return the threads asked for, open ones first, each part oldest first, with the counts of both states
     * @throws ApiException with status 404 if the project or the document does not exist or is hidden, 422 for
     *                      another state
     */
    @NotNull
    @Transactional(readOnly = true)
    public CommentViews.Threads list(@NotNull final UUID projectId,
                                     @NotNull final UUID documentId,
                                     @Nullable final String state,
                                     @NotNull final UserEntity user) {
        final String wanted = state == null ? "open" : state.toLowerCase(Locale.ROOT);
        if (!wanted.equals("open") && !wanted.equals("resolved") && !wanted.equals("all")) {
            throw ApiException.invalid("The state is open, resolved or all, not \"" + state + "\"");
        }
        final Access access = this.read(projectId, documentId, user);
        final Map<UUID, List<CommentStore.Row>> threads = new LinkedHashMap<>();
        for (final CommentStore.Row row : this.store.ofDocument(documentId)) {
            threads.computeIfAbsent(row.threadId(), id -> new ArrayList<>()).add(row);
        }
        final List<List<CommentStore.Row>> ordered = new ArrayList<>();
        int open = 0;
        int resolved = 0;
        for (final List<CommentStore.Row> rows : threads.values()) {
            final CommentStore.Row first = rows.getFirst();
            if (!first.first()) {
                // Replies whose first comment is gone; the store deletes a thread whole, so none are left over.
                continue;
            }
            final boolean done = first.resolvedAt() != null;
            if (done) {
                resolved++;
            } else {
                open++;
            }
            if (wanted.equals("all") || wanted.equals("resolved") == done) {
                ordered.add(rows);
            }
        }
        ordered.sort(Comparator.<List<CommentStore.Row>, Boolean>comparing(rows -> rows.getFirst().resolvedAt() != null)
                .thenComparing(rows -> rows.getFirst().createdAt()).thenComparing(rows -> rows.getFirst().id()));
        return new CommentViews.Threads(documentId, open, resolved, this.views(access, ordered));
    }

    /**
     * Counts the open and resolved threads of the documents of a project that the person sees: in a folder they see
     * and that their module rules let them read, as {@link #list} lets them.
     *
     * @param projectId the project
     * @param user      the person, at least {@code VIEWER}
     * @return the counts, one per document the person sees that has threads, ordered by document id
     * @throws ApiException with status 404 if the project does not exist or the person is no member
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<CommentStore.Count> counts(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final List<CommentStore.Count> all = this.store.counts(projectId);
        if (all.isEmpty()) {
            return List.of();
        }
        final FolderLens lens = this.folders.lens(projectId, user);
        final EffectiveAccess effective = this.guard.access(projectId, user);
        final Map<UUID, DocumentEntity> found = new HashMap<>();
        this.documents.findAllById(all.stream().map(CommentStore.Count::documentId).toList())
                .forEach(document -> found.put(document.id(), document));
        return all.stream().filter(count -> {
            final DocumentEntity document = found.get(count.documentId());
            return document != null && projectId.equals(document.projectId())
                    && lens.seesDocument(document.folderId(), document.id())
                    && this.guard.allows(effective, DocumentGuard.place(document), Action.READ);
        }).toList();
    }

    /**
     * Returns one thread of a document.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param threadId   the thread
     * @param user       the person, at least {@code VIEWER}
     * @return the thread
     * @throws ApiException with status 404 if the project, the document or the thread does not exist or is hidden
     */
    @NotNull
    @Transactional(readOnly = true)
    public CommentViews.CommentThread thread(@NotNull final UUID projectId,
                                      @NotNull final UUID documentId,
                                      @NotNull final UUID threadId,
                                      @NotNull final UserEntity user) {
        final Access access = this.read(projectId, documentId, user);
        final List<CommentStore.Row> rows = this.store.thread(documentId, threadId);
        if (rows.isEmpty() || !rows.getFirst().first()) {
            throw missingThread(documentId, threadId);
        }
        return this.views(access, List.of(rows)).getFirst();
    }

    /**
     * Starts a thread.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param request    the first comment, its anchor and images
     * @param user       the person, at least {@code COMMENTER}
     * @return the new thread
     * @throws ApiException with status 404 if the project or the document does not exist or is hidden, 403 below
     *                      {@code COMMENTER}, 409 {@link ProblemType#MODULE_MISSING} if the document's module is not
     *                      installed or turned off in the project, 422 for a missing or too long text, an anchor the
     *                      type does not take, images that are no visible images, or a document whose comments
     *                      are at the bounds of {@link CommentProperties}
     */
    @NotNull
    @Transactional
    public CommentViews.CommentThread create(@NotNull final UUID projectId,
                                      @NotNull final UUID documentId,
                                      @NotNull final CommentViews.NewThread request,
                                      @NotNull final UserEntity user) {
        return this.createWritten(projectId, documentId, request, user).thread();
    }

    /**
     * Starts a thread and says which comment it wrote.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param request    the first comment, its anchor and images
     * @param user       the person, at least {@code COMMENTER}
     * @return the new thread and the id of its first comment
     * @throws ApiException as {@link #create}
     */
    @NotNull
    @Transactional
    public CommentViews.Written createWritten(@NotNull final UUID projectId,
                                              @NotNull final UUID documentId,
                                              @NotNull final CommentViews.NewThread request,
                                              @NotNull final UserEntity user) {
        final Access access = this.write(projectId, documentId, user);
        final String body = body(request.body());
        final String anchor = this.anchor(access, request.anchor());
        final String images = this.images(access, request.images(), List.of());
        this.lockDocument(documentId);
        this.room(documentId, 1, body.length() + (anchor == null ? 0L : anchor.length()));
        final Instant now = this.clock.instant();
        final UUID id = this.nextId();
        this.store.insert(new CommentStore.Row(id, projectId, documentId, id, user.id(), body, anchor, images, now,
                null, false, null, null));
        return new CommentViews.Written(this.changed(access, id, List.of(id), "created", ChangeKind.COMMENT_ADDED,
                now), id);
    }

    /**
     * Replies to a thread.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param threadId   the thread
     * @param request    the reply and its images
     * @param user       the person, at least {@code COMMENTER}
     * @return the thread with the reply
     * @throws ApiException as {@link #create}, and with status 404 if the thread does not exist
     */
    @NotNull
    @Transactional
    public CommentViews.CommentThread reply(@NotNull final UUID projectId,
                                     @NotNull final UUID documentId,
                                     @NotNull final UUID threadId,
                                     @NotNull final CommentViews.Text request,
                                     @NotNull final UserEntity user) {
        return this.replyWritten(projectId, documentId, threadId, request, user).thread();
    }

    /**
     * Replies to a thread and says which comment it wrote.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param threadId   the thread
     * @param request    the reply and its images
     * @param user       the person, at least {@code COMMENTER}
     * @return the thread with the reply and the id of the reply
     * @throws ApiException as {@link #reply}
     */
    @NotNull
    @Transactional
    public CommentViews.Written replyWritten(@NotNull final UUID projectId,
                                             @NotNull final UUID documentId,
                                             @NotNull final UUID threadId,
                                             @NotNull final CommentViews.Text request,
                                             @NotNull final UserEntity user) {
        final Access access = this.write(projectId, documentId, user);
        this.lockDocument(documentId);
        if (this.store.lockThread(documentId, threadId).isEmpty()) {
            throw missingThread(documentId, threadId);
        }
        final String body = body(request.body());
        final String images = this.images(access, request.images(), List.of());
        this.room(documentId, 1, body.length());
        final Instant now = this.clock.instant();
        final UUID id = this.nextId();
        this.store.insert(new CommentStore.Row(id, projectId, documentId, threadId, user.id(), body, null,
                images, now, null, false, null, null));
        return new CommentViews.Written(this.changed(access, threadId, List.of(id), "replied",
                ChangeKind.COMMENT_REPLIED, now), id);
    }

    /**
     * Changes what one's own comment says, and optionally its images.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param threadId   the comment's thread
     * @param commentId  the comment
     * @param request    the new text, and the new images or {@code null} to keep them
     * @param user       the comment's author, at least {@code COMMENTER}
     * @return the thread after the change
     * @throws ApiException as {@link #create}, with status 404 if the comment does not exist, 403 if the person did not
     *                      write it, 409 if it is deleted
     */
    @NotNull
    @Transactional
    public CommentViews.CommentThread edit(@NotNull final UUID projectId,
                                    @NotNull final UUID documentId,
                                    @NotNull final UUID threadId,
                                    @NotNull final UUID commentId,
                                    @NotNull final CommentViews.Text request,
                                    @NotNull final UserEntity user) {
        final Access access = this.write(projectId, documentId, user);
        final CommentStore.Row comment = this.lockComment(documentId, threadId, commentId);
        if (!user.id().equals(comment.authorId())) {
            throw ApiException.forbidden("Only the author changes a comment");
        }
        if (comment.deleted()) {
            throw ApiException.conflict("The comment is deleted");
        }
        final String body = body(request.body());
        final String images = request.images() == null ? comment.images()
                : this.images(access, request.images(), refsOf(comment.images()));
        this.room(documentId, 0, body.length() - comment.body().length());
        final Instant now = this.clock.instant();
        this.store.edit(commentId, body, images, now);
        return this.changed(access, threadId, List.of(commentId), "edited", null, now);
    }

    /**
     * Deletes a comment.
     *
     * <p>A reply goes. A first comment goes with its thread when no reply remains, and is kept as deleted otherwise;
     * a first comment kept as deleted goes with its thread once its last reply is deleted.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param threadId   the comment's thread
     * @param commentId  the comment
     * @param user       its author, or an owner or administrator of the project
     * @return the thread after the deletion, or empty if the thread is gone
     * @throws ApiException with status 404 if the project, the document or the comment does not exist or is hidden,
     *                      403 for anyone else, 409 if the document's module is turned off
     */
    @NotNull
    @Transactional
    public Optional<CommentViews.CommentThread> delete(@NotNull final UUID projectId,
                                                @NotNull final UUID documentId,
                                                @NotNull final UUID threadId,
                                                @NotNull final UUID commentId,
                                                @NotNull final UserEntity user) {
        return this.delete(projectId, documentId, threadId, commentId, user, null);
    }

    /**
     * Deletes a comment, as {@link #delete(UUID, UUID, UUID, UUID, UserEntity)} does, and, for an agent, only one
     * that agent wrote.
     *
     * <p>The agent's check runs once the comment is locked, so a comment its person rewrote in the meantime, which
     * then counts as the person's own, is not deleted.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param threadId   the comment's thread
     * @param commentId  the comment
     * @param user       its author, or an owner or administrator of the project
     * @param agentOnly  the connection of the agent that deletes, which must have written the comment as it stands;
     *                   {@code null} for a person
     * @return the thread after the deletion, or empty if the thread is gone
     * @throws ApiException as {@link #delete(UUID, UUID, UUID, UUID, UserEntity)}, and with status 403 if
     *                      {@code agentOnly} did not write the comment
     */
    @NotNull
    @Transactional
    public Optional<CommentViews.CommentThread> delete(@NotNull final UUID projectId,
                                                @NotNull final UUID documentId,
                                                @NotNull final UUID threadId,
                                                @NotNull final UUID commentId,
                                                @NotNull final UserEntity user,
                                                @Nullable final UUID agentOnly) {
        final Access access = this.write(projectId, documentId, user);
        final CommentStore.Row comment = this.lockComment(documentId, threadId, commentId);
        final CommentStore.Row first = this.store.find(documentId, threadId)
                .orElseThrow(() -> missingComment(documentId, commentId));
        if (agentOnly != null && !agentOnly.equals(comment.attribution().connectionId())) {
            throw ApiException.forbidden("An agent deletes only comments it wrote itself; this one is someone "
                    + "else's");
        }
        if (!access.deletes(comment)) {
            throw ApiException.forbidden("Only the author, an owner or an administrator deletes a comment");
        }
        if (comment.deleted()) {
            throw missingComment(documentId, commentId);
        }
        final boolean gone;
        final List<UUID> touched = new ArrayList<>(List.of(commentId));
        if (comment.first()) {
            gone = this.store.replies(documentId, threadId) == 0;
            if (gone) {
                this.store.deleteThread(threadId);
            } else {
                this.store.markDeleted(commentId);
            }
        } else {
            this.store.delete(commentId);
            gone = first.deleted() && this.store.replies(documentId, threadId) == 0;
            if (gone) {
                touched.add(threadId);
                this.store.deleteThread(threadId);
            }
        }
        this.index(access, touched);
        this.publish(access, threadId, "deleted");
        if (gone) {
            return Optional.empty();
        }
        return Optional.of(this.views(access, List.of(this.store.thread(documentId, threadId))).getFirst());
    }

    /**
     * Resolves a thread, or reopens it.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param threadId   the thread
     * @param resolved   {@code true} to resolve it, {@code false} to reopen it
     * @param user       the person, at least {@code COMMENTER}
     * @return the thread in its new state; unchanged when it was in that state already
     * @throws ApiException with status 404 if the project, the document or the thread does not exist or is hidden,
     *                      403 below {@code COMMENTER}, 409 if the document's module is turned off
     */
    @NotNull
    @Transactional
    public CommentViews.CommentThread resolve(@NotNull final UUID projectId,
                                       @NotNull final UUID documentId,
                                       @NotNull final UUID threadId,
                                       final boolean resolved,
                                       @NotNull final UserEntity user) {
        return this.resolve(projectId, documentId, threadId, resolved, user, null);
    }

    /**
     * Resolves a thread, or reopens it, as {@link #resolve(UUID, UUID, UUID, boolean, UserEntity)} does, and, for an
     * agent, only a thread that agent started and in which nobody else wrote a comment that is still there.
     *
     * <p>Threads of others stay for people to resolve, and so does a thread someone answered: a reply of a person or
     * of another agent makes the open question theirs too. An agent reopens only a thread it resolved itself, never
     * one its person or anyone else closed. The agent's checks run once the thread is locked. A thread an agent
     * resolves keeps that agent's connection beside the person, for this check.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param threadId   the thread
     * @param resolved   {@code true} to resolve it, {@code false} to reopen it
     * @param user       the person, at least {@code COMMENTER}
     * @param agentOnly  the connection of the agent that resolves, which must have written the thread's first comment
     *                   as it stands; {@code null} for a person
     * @return the thread in its new state; unchanged when it was in that state already
     * @throws ApiException as {@link #resolve(UUID, UUID, UUID, boolean, UserEntity)}, and with status 403 if
     *                      {@code agentOnly} did not start the thread, someone else wrote in it, or, to reopen it,
     *                      the agent did not resolve it
     */
    @NotNull
    @Transactional
    public CommentViews.CommentThread resolve(@NotNull final UUID projectId,
                                       @NotNull final UUID documentId,
                                       @NotNull final UUID threadId,
                                       final boolean resolved,
                                       @NotNull final UserEntity user,
                                       @Nullable final UUID agentOnly) {
        final Access access = this.write(projectId, documentId, user);
        this.lockDocument(documentId);
        final CommentStore.Row first = this.store.lockThread(documentId, threadId)
                .orElseThrow(() -> missingThread(documentId, threadId));
        if (agentOnly != null && !agentOnly.equals(first.attribution().connectionId())) {
            throw ApiException.forbidden("An agent resolves and reopens only threads it started itself; people "
                    + "resolve the threads of others");
        }
        if ((first.resolvedAt() != null) == resolved) {
            return this.views(access, List.of(this.store.thread(documentId, threadId))).getFirst();
        }
        if (agentOnly != null) {
            final boolean answered = this.store.thread(documentId, threadId).stream()
                    .anyMatch(row -> !row.deleted() && !agentOnly.equals(row.attribution().connectionId()));
            if (answered) {
                throw ApiException.forbidden("Someone else wrote in this thread, so it is theirs to resolve or "
                        + "reopen now; an agent changes the state only of a thread in which it alone wrote");
            }
            if (!resolved && this.store.resolvedBy(threadId).filter(agentOnly::equals).isEmpty()) {
                throw ApiException.forbidden("A person resolved this thread; an agent reopens only a thread it "
                        + "resolved itself, and people reopen what they resolved");
            }
        }
        final Instant now = this.clock.instant();
        this.store.resolve(threadId, resolved ? now : null, resolved ? user.id() : null,
                resolved ? agentOnly : null);
        return this.changed(access, threadId, List.of(), resolved ? "resolved" : "reopened",
                resolved ? ChangeKind.COMMENT_RESOLVED : ChangeKind.COMMENT_REOPENED, now);
    }

    /**
     * Adds an image to attach to a comment: a file beside the document, which the person may show in a comment
     * afterwards.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param name       the file's name
     * @param file       the image
     * @param user       the person, at least {@code COMMENTER}
     * @return the new file
     * @throws ApiException as {@link AssetService#attach}, with status 413 above the bound of
     *                      {@link CommentProperties#maxAttachmentSize()}, 404 if the document does not exist or is
     *                      hidden, 409 if its module is turned off
     */
    @NotNull
    public AssetViews.Asset attach(@NotNull final UUID projectId,
                                   @NotNull final UUID documentId,
                                   @NotNull final String name,
                                   @NotNull final AssetService.Incoming file,
                                   @NotNull final UserEntity user) {
        final UUID[] folder = new UUID[1];
        this.reads.executeWithoutResult(status -> folder[0] = this.write(projectId, documentId, user).document()
                .folderId());
        return this.assets.attach(projectId, folder[0], name, file, this.limits.maxAttachmentSize().toBytes(), user);
    }

    /**
     * Brings in threads from another tool, with their times, authors and states, all of them or none.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param request    the threads
     * @param user       the person, an owner or administrator of the project, who resolves the resolved ones
     * @return the ids of the new threads
     * @throws ApiException as {@link #create}, with status 403 below {@code ADMIN}, and 422 for no threads or more than
     *                      {@value #MAX_IMPORT}, an empty entry, a time in the future or out of order, an author who
     *                      is no member or whose role is above the importing person's
     */
    @NotNull
    @Transactional
    public CommentViews.Imported importThreads(@NotNull final UUID projectId,
                                               @NotNull final UUID documentId,
                                               @NotNull final CommentViews.Import request,
                                               @NotNull final UserEntity user) {
        final Access access = this.write(projectId, documentId, user);
        this.projects.require(projectId, user, ProjectRole.ADMIN);
        final List<CommentViews.ImportedThread> threads = request.threads();
        if (threads == null || threads.isEmpty() || threads.size() > MAX_IMPORT) {
            throw ApiException.invalid("An import brings 1 to " + MAX_IMPORT + " threads, not "
                    + (threads == null ? 0 : threads.size()));
        }
        int comments = 0;
        long characters = 0;
        for (final CommentViews.ImportedThread thread : threads) {
            if (thread == null) {
                throw ApiException.invalid("An imported thread is empty");
            }
            final List<CommentViews.ImportedReply> replies = thread.replies() == null ? List.of() : thread.replies();
            if (replies.size() > MAX_IMPORTED_REPLIES) {
                throw ApiException.invalid("An imported thread brings at most " + MAX_IMPORTED_REPLIES + " replies");
            }
            characters += thread.body() == null ? 0 : thread.body().length();
            for (final CommentViews.ImportedReply reply : replies) {
                if (reply == null) {
                    throw ApiException.invalid("An imported reply is empty");
                }
                characters += reply.body() == null ? 0 : reply.body().length();
            }
            comments += 1 + replies.size();
        }
        // Every anchor is read before anything is written, so the room is checked once, with all the text.
        final List<String> anchors = new ArrayList<>(threads.size());
        for (final CommentViews.ImportedThread thread : threads) {
            final String anchor = this.anchor(access, thread.anchor());
            anchors.add(anchor);
            characters += anchor == null ? 0 : anchor.length();
        }
        final ProjectRole importer = access.lens().role();
        this.lockDocument(documentId);
        this.room(documentId, comments, characters);
        final Instant now = this.clock.instant();
        final Map<String, UUID> authors = new HashMap<>();
        final List<UUID> ids = new ArrayList<>();
        final List<UUID> added = new ArrayList<>();
        for (int number = 0; number < threads.size(); number++) {
            final CommentViews.ImportedThread thread = threads.get(number);
            final Instant created = past(thread.createdAt(), now, "createdAt");
            final Instant resolvedAt = thread.resolvedAt() == null ? null : past(thread.resolvedAt(), now,
                    "resolvedAt");
            if (resolvedAt != null && resolvedAt.isBefore(created)) {
                throw ApiException.invalid("A thread is resolved after it was written");
            }
            final UUID id = this.nextId();
            final String anchor = anchors.get(number);
            this.store.insert(new CommentStore.Row(id, projectId, documentId, id,
                    this.author(projectId, thread.author(), user, importer, authors), body(thread.body()), anchor,
                    this.images(access, thread.images(), List.of()), created, null, false, resolvedAt,
                    resolvedAt == null ? null : user.id()));
            added.add(id);
            for (final CommentViews.ImportedReply reply : thread.replies() == null
                    ? List.<CommentViews.ImportedReply>of() : thread.replies()) {
                final Instant at = past(reply.createdAt(), now, "createdAt");
                if (at.isBefore(created)) {
                    throw ApiException.invalid("A reply is written after the first comment of its thread");
                }
                final UUID replyId = this.nextId();
                this.store.insert(new CommentStore.Row(replyId, projectId, documentId, id,
                        this.author(projectId, reply.author(), user, importer, authors), body(reply.body()), null,
                        this.images(access, reply.images(), List.of()), at, null, false, null, null));
                added.add(replyId);
            }
            ids.add(id);
        }
        this.index(access, added);
        this.publish(access, ids.getFirst(), "imported");
        return new CommentViews.Imported(ids);
    }

    /**
     * Records a change of a thread in the activity and the index, announces it, and returns the thread.
     *
     * @param access   the person's access to the document
     * @param threadId the thread
     * @param comments the comments whose images may have changed
     * @param change   what happened, for the live channel
     * @param kind     what happened, for the activity, or {@code null} for nothing recorded there
     * @param now      when
     * @return the thread after the change
     */
    @NotNull
    private CommentViews.CommentThread changed(@NotNull final Access access,
                                        @NotNull final UUID threadId,
                                        @NotNull final List<UUID> comments,
                                        @NotNull final String change,
                                        @Nullable final ChangeKind kind,
                                        @NotNull final Instant now) {
        this.index(access, comments);
        if (kind != null) {
            this.activity.changed(access.document(), kind, access.user(), now);
        }
        this.publish(access, threadId, change);
        return this.views(access, List.of(this.store.thread(access.document().id(), threadId))).getFirst();
    }

    /**
     * Announces a change once it committed.
     *
     * @param access   the person's access to the document
     * @param threadId the thread
     * @param change   what happened
     */
    private void publish(@NotNull final Access access, @NotNull final UUID threadId, @NotNull final String change) {
        final UserEntity user = access.user();
        this.events.publishEvent(new CommentsChanged(access.document().id(), threadId, change, user.id(),
                user.username(), user.displayName()));
    }

    /**
     * Writes the rows of the reference index for the images of some comments on the document, as they are stored
     * now; a comment that is gone loses its rows.
     *
     * @param access   the person's access to the document
     * @param comments the comments
     */
    private void index(@NotNull final Access access, @NotNull final List<UUID> comments) {
        if (comments.isEmpty()) {
            return;
        }
        final DocumentEntity document = access.document();
        final List<ReferenceStore.Row> rows = new ArrayList<>();
        for (final UUID comment : comments) {
            final Optional<CommentStore.Row> row = this.store.find(document.id(), comment);
            final List<CommentViews.ImageRef> refs = row.map(found -> refsOf(found.images())).orElse(List.of());
            for (int index = 0; index < refs.size(); index++) {
                final CommentViews.ImageRef ref = refs.get(index);
                rows.add(new ReferenceStore.Row(ReferenceStore.COMMENTS, "/" + comment + "/images/" + index,
                        ReferenceKind.ASSET.id(), String.valueOf(ref.asset()), ref.revision()));
            }
        }
        this.references.replaceComments(document.projectId(), document.id(), comments, rows);
    }

    /**
     * Locks a document's row, so the changes that add to its comments check their room one after another.
     *
     * @param documentId the document
     * @throws ApiException with status 404 if the document is gone
     */
    private void lockDocument(@NotNull final UUID documentId) {
        if (!this.store.lockDocument(documentId)) {
            throw ApiException.notFound("There is no document " + documentId);
        }
    }

    /**
     * Locks a comment's document and thread, and reads the comment as it is once both are locked.
     *
     * <p>The comment is read after the locks, so a change that waited for another one, such as an edit for the
     * deletion of the same comment, sees what that one wrote.
     *
     * @param documentId the document
     * @param threadId   the thread
     * @param commentId  the comment
     * @return the comment
     * @throws ApiException with status 404 if the thread or the comment does not exist, or the comment is in another
     *                      thread
     */
    @NotNull
    private CommentStore.Row lockComment(@NotNull final UUID documentId,
                                         @NotNull final UUID threadId,
                                         @NotNull final UUID commentId) {
        this.lockDocument(documentId);
        if (this.store.lockThread(documentId, threadId).isEmpty()) {
            throw missingComment(documentId, commentId);
        }
        return this.store.find(documentId, commentId).filter(found -> found.threadId().equals(threadId))
                .orElseThrow(() -> missingComment(documentId, commentId));
    }

    /**
     * Checks that the document has room for more comments and more text, while its row is locked.
     *
     * @param documentId the document
     * @param more       how many comments are added
     * @param characters how many characters of text and anchors are added; less than zero when some go
     * @throws ApiException with status 422 if the comments or their characters would be more than the bounds of
     *                      {@link CommentProperties}
     */
    private void room(@NotNull final UUID documentId, final int more, final long characters) {
        final CommentStore.Room room = this.store.room(documentId);
        if (more > 0 && room.comments() + more > this.limits.maxPerDocument()) {
            throw ApiException.invalid("A document keeps at most " + this.limits.maxPerDocument() + " comments; "
                    + "delete some first");
        }
        if (characters > 0 && room.characters() + characters > this.limits.maxTextPerDocument()) {
            throw ApiException.invalid("The comments of a document hold at most " + this.limits.maxTextPerDocument()
                    + " characters of text and places together; delete some first");
        }
    }

    /**
     * Turns threads into their views for the person asking.
     *
     * @param access  the person's access to the document
     * @param threads the threads, each with its first comment first
     * @return the views, in the same order
     */
    @NotNull
    private List<CommentViews.CommentThread> views(@NotNull final Access access,
                                            @NotNull final List<List<CommentStore.Row>> threads) {
        final Set<UUID> people = new HashSet<>();
        final Set<UUID> fileIds = new HashSet<>();
        for (final List<CommentStore.Row> rows : threads) {
            for (final CommentStore.Row row : rows) {
                if (row.authorId() != null) {
                    people.add(row.authorId());
                }
                if (row.resolvedBy() != null) {
                    people.add(row.resolvedBy());
                }
                refsOf(row.images()).forEach(ref -> fileIds.add(ref.asset()));
            }
        }
        final Map<UUID, HistoryViews.Person> persons = this.history.people(access.document().projectId(), people);
        final List<Attribution> attributions = new ArrayList<>();
        threads.forEach(rows -> rows.forEach(row -> attributions.add(row.attribution())));
        final AgentReferences.Lookup lookup = this.agents.lookup(attributions);
        final Map<UUID, AssetStore.Asset> found = new HashMap<>();
        if (!fileIds.isEmpty()) {
            for (final AssetStore.Asset file : this.files.findAll(access.document().projectId(), fileIds)) {
                if (access.lens().sees(file.folderId())) {
                    found.put(file.id(), file);
                }
            }
        }
        final Map<String, JsonNode> anchors = new HashMap<>();
        final boolean writes = access.lens().role().includes(ProjectRole.COMMENTER) && access.comments()
                && this.projects.uses(access.document().projectId(), access.document().moduleId());
        final List<CommentViews.CommentThread> views = new ArrayList<>(threads.size());
        for (final List<CommentStore.Row> rows : threads) {
            final CommentStore.Row first = rows.getFirst();
            final List<CommentViews.Comment> comments = new ArrayList<>(rows.size());
            for (final CommentStore.Row row : rows) {
                final List<CommentViews.Image> images = new ArrayList<>();
                for (final CommentViews.ImageRef ref : refsOf(row.images())) {
                    images.add(this.image(access, ref, found.get(ref.asset())));
                }
                comments.add(new CommentViews.Comment(row.id(), author(row, row.authorId() == null ? null
                        : persons.get(row.authorId()), lookup), row.body(), images, row.createdAt(), row.editedAt(),
                        row.deleted(), writes && row.authorId() != null && row.authorId().equals(access.user().id())
                        && !row.deleted(), writes && access.deletes(row) && !row.deleted()));
            }
            final JsonNode anchor = first.anchor() == null ? null
                    : anchors.computeIfAbsent(first.anchor(), text -> this.readAnchor(access, text));
            views.add(new CommentViews.CommentThread(first.id(), first.documentId(), anchor, first.resolvedAt() != null,
                    first.resolvedAt(), first.resolvedBy() == null ? null : persons.get(first.resolvedBy()),
                    comments));
        }
        return views;
    }

    /**
     * Describes who wrote a comment: its author, with the agent that wrote it for them, if one did.
     *
     * @param row    the comment
     * @param person its author as described, or {@code null} once the account is gone
     * @param lookup what the agent references need
     * @return the author, or {@code null}
     */
    @Nullable
    private static HistoryViews.Person author(@NotNull final CommentStore.Row row,
                                              @Nullable final HistoryViews.Person person,
                                              @NotNull final AgentReferences.Lookup lookup) {
        if (person == null || row.authorId() == null) {
            return person;
        }
        return person.withAgent(lookup.view(row.attribution(), row.authorId(), person.displayName()));
    }

    /**
     * Describes an image of a comment for the person asking.
     *
     * @param access the person's access
     * @param ref    the reference
     * @param file   the file, or {@code null} if it is gone or hidden
     * @return the view
     */
    @NotNull
    private CommentViews.Image image(@NotNull final Access access,
                                     @NotNull final CommentViews.ImageRef ref,
                                     @Nullable final AssetStore.Asset file) {
        final UUID asset = Objects.requireNonNull(ref.asset());
        if (file == null || (ref.revision() != null && ref.revision() > file.revisions())) {
            return new CommentViews.Image(asset, ref.revision(), false, null, null, null, null, null);
        }
        final int number = ref.revision() == null ? file.currentRevision() : ref.revision();
        final MediaInfo media = number == file.currentRevision() ? file.media()
                : this.files.revision(file.id(), number).map(AssetStore.Revision::media).orElse(file.media());
        return new CommentViews.Image(asset, ref.revision(), true, file.name(), media.mediaType(), media.width(),
                media.height(), "/api/v1/projects/" + access.document().projectId() + "/assets/" + file.id()
                + "/revisions/" + number + "/content");
    }

    /**
     * Reads a stored anchor, migrated to its type's current data version where its module can.
     *
     * @param access the person's access
     * @param text   the stored JSON
     * @return the anchor as JSON; the stored form when it no longer decodes
     */
    @NotNull
    private JsonNode readAnchor(@NotNull final Access access, @NotNull final String text) {
        final JsonNode stored = MAPPER.readTree(text);
        final UUID projectId = access.document().projectId();
        final DataResult<ContributedPayload> read = Objects.requireNonNull(this.payloads.during(
                module -> this.projects.uses(projectId, module.value()), "the comments of document "
                        + access.document().id(), () -> ContributedPayload.CODEC.parse(JsonNodeOps.INSTANCE,
                        stored)));
        return read.result().flatMap(payload -> ContributedPayload.CODEC.encodeStart(JsonNodeOps.INSTANCE, payload)
                .result()).orElse(stored);
    }

    /**
     * Checks an anchor and returns its stored form.
     *
     * @param access the person's access, with the document's type
     * @param anchor the anchor as sent, or {@code null}
     * @return the stored JSON text, or {@code null} for no anchor
     * @throws ApiException with status 422 if the type takes no anchor, or the anchor is of another type, newer than
     *                      the module, too large or does not decode
     */
    @Nullable
    private String anchor(@NotNull final Access access, @Nullable final JsonNode anchor) {
        if (anchor == null || anchor.isNull()) {
            return null;
        }
        final DocumentDefinition<?> definition = access.definition();
        final CommentAnchor<?> declared = definition.comments().orElseThrow(() -> ApiException.invalid("Documents of "
                + "type " + definition.type().id() + " take no anchor; a comment on them is about the whole "
                + "document"));
        if (MAPPER.writeValueAsBytes(anchor).length > MAX_ANCHOR_BYTES) {
            throw ApiException.invalid("The anchor is larger than " + MAX_ANCHOR_BYTES + " bytes");
        }
        final UUID projectId = access.document().projectId();
        final DataResult<ContributedPayload> parsed = Objects.requireNonNull(this.payloads.during(
                module -> this.projects.uses(projectId, module.value()), "a new comment on document "
                        + access.document().id(), () -> ContributedPayload.CODEC.parse(JsonNodeOps.INSTANCE,
                        anchor)));
        final ContributedPayload payload = parsed.result().orElseThrow(() -> ApiException.invalid("The anchor is no "
                + "payload: " + parsed.error().orElse("it does not decode")));
        if (!payload.type().equals(declared.type())) {
            throw ApiException.invalid("The anchor of a comment on " + definition.type().id() + " is of type "
                    + declared.type().id() + ", not " + payload.type().id());
        }
        final PayloadDefinition current = this.registry.payload(declared.type()).orElseThrow(() ->
                ApiException.conflict(ProblemType.MODULE_MISSING, "The module " + declared.type().module()
                        + " is not installed"));
        if (!payload.version().equals(current.current())) {
            throw ApiException.invalid("The anchor is in data version " + payload.version().getVersion() + ", which "
                    + "the module " + declared.type().module() + " cannot bring to its version "
                    + current.current().getVersion());
        }
        final String text = MAPPER.writeValueAsString(ContributedPayload.CODEC.encodeStart(JsonNodeOps.INSTANCE,
                reencoded(declared, payload, current.current())).result().orElseThrow());
        if (text.getBytes(StandardCharsets.UTF_8).length > MAX_ANCHOR_BYTES) {
            throw ApiException.invalid("The anchor is larger than " + MAX_ANCHOR_BYTES + " bytes");
        }
        return text;
    }

    /**
     * Reads an anchor with its module's codec and writes it again, so only what the module understands is kept.
     *
     * @param <A>      the anchor's type
     * @param declared the anchor the document's type declares
     * @param payload  the anchor as sent, in the current data version
     * @param current  the current data version
     * @return the anchor as the codec writes it
     * @throws ApiException with status 422 if the codec refuses it
     */
    @NotNull
    private static <A> ContributedPayload reencoded(@NotNull final CommentAnchor<A> declared,
                                                    @NotNull final ContributedPayload payload,
                                                    @NotNull final DataVersion current) {
        final DataResult<A> checked = declared.read(payload);
        final A value = checked.result().orElseThrow(() -> ApiException.invalid("The anchor is refused: "
                + checked.error().orElse("it does not decode")));
        try {
            return declared.payload(current, value);
        } catch (final IllegalArgumentException refused) {
            throw ApiException.invalid("The anchor is refused: " + refused.getMessage());
        }
    }

    /**
     * Checks the images of a comment and returns their stored form.
     *
     * @param access the person's access
     * @param refs   the images as sent, or {@code null} for none
     * @param kept   images the comment shows already, which stay accepted when the person no longer sees them
     * @return the JSON array
     * @throws ApiException with status 422 for more than {@value #MAX_IMAGES}, a missing id, a file the person does
     *                      not see, no image, or a revision it does not have
     */
    @NotNull
    private String images(@NotNull final Access access,
                          @Nullable final List<CommentViews.ImageRef> refs,
                          @NotNull final List<CommentViews.ImageRef> kept) {
        final ArrayNode out = MAPPER.createArrayNode();
        if (refs == null || refs.isEmpty()) {
            return out.toString();
        }
        if (refs.size() > MAX_IMAGES) {
            throw ApiException.invalid("A comment shows at most " + MAX_IMAGES + " images");
        }
        final Set<UUID> ids = new HashSet<>();
        for (final CommentViews.ImageRef ref : refs) {
            if (ref == null || ref.asset() == null) {
                throw ApiException.invalid("An image names no file");
            }
            ids.add(ref.asset());
        }
        final Map<UUID, AssetStore.Asset> found = new HashMap<>();
        for (final AssetStore.Asset file : this.files.findAll(access.document().projectId(), ids)) {
            found.put(file.id(), file);
        }
        for (final CommentViews.ImageRef ref : refs) {
            final AssetStore.Asset file = found.get(ref.asset());
            final boolean known = kept.stream().anyMatch(old -> Objects.equals(old.asset(), ref.asset())
                    && Objects.equals(old.revision(), ref.revision()));
            if (!known) {
                if (file == null || !access.lens().sees(file.folderId())) {
                    throw ApiException.invalid("The file " + ref.asset() + " does not exist");
                }
                if (!file.media().mediaType().startsWith("image/")) {
                    throw ApiException.invalid("The file " + file.name() + " is no image");
                }
                if (ref.revision() != null && (ref.revision() < 1 || ref.revision() > file.revisions())) {
                    throw ApiException.invalid("The file " + file.name() + " has no revision " + ref.revision());
                }
            }
            final ObjectNode node = out.addObject().put("asset", String.valueOf(ref.asset()));
            if (ref.revision() != null) {
                node.put("revision", ref.revision().intValue());
            }
        }
        return out.toString();
    }

    /**
     * Reads the stored images of a comment.
     *
     * @param text the JSON array
     * @return the references, in order; entries it does not understand are left out
     */
    @NotNull
    private static List<CommentViews.ImageRef> refsOf(@NotNull final String text) {
        final List<CommentViews.ImageRef> refs = new ArrayList<>();
        for (final JsonNode node : MAPPER.readTree(text)) {
            final JsonNode value = node.path("asset");
            if (!value.isString()) {
                continue;
            }
            final String asset = Objects.requireNonNull(value.stringValue());
            try {
                refs.add(new CommentViews.ImageRef(UUID.fromString(asset), node.path("revision").isInt()
                        ? node.path("revision").intValue() : null));
            } catch (final IllegalArgumentException ignored) {
                // A value that is no file id names no file.
            }
        }
        return refs;
    }

    /**
     * Checks the text of a comment.
     *
     * @param body the text as sent
     * @return the text
     * @throws ApiException with status 422 if it is missing, blank or longer than {@value #MAX_BODY} characters
     */
    @NotNull
    private static String body(@Nullable final String body) {
        if (body == null || body.isBlank()) {
            throw ApiException.invalid("A comment says something; the text is missing");
        }
        if (body.length() > MAX_BODY) {
            throw ApiException.invalid("A comment is at most " + MAX_BODY + " characters long, not "
                    + body.length());
        }
        return body;
    }

    /**
     * Checks a time of an import.
     *
     * @param at    the time, or {@code null}
     * @param now   the current time
     * @param field the field's name, for the message
     * @return the time
     * @throws ApiException with status 422 if it is missing or in the future
     */
    @NotNull
    private static Instant past(@Nullable final Instant at, @NotNull final Instant now, @NotNull final String field) {
        if (at == null || at.isAfter(now)) {
            throw ApiException.invalid("The " + field + " of an imported comment is a time not in the future");
        }
        return at;
    }

    /**
     * Finds the author of an imported comment.
     *
     * @param projectId the project
     * @param username  the login name, or {@code null} for the importing person
     * @param importer  the importing person
     * @param role      the importing person's role in the project
     * @param known     the authors found so far, by login name
     * @return the author's id
     * @throws ApiException with status 422 if no member of the project has the login name, or the member's role is
     *                      above the importing person's, who may not speak for them
     */
    @NotNull
    private UUID author(@NotNull final UUID projectId,
                        @Nullable final String username,
                        @NotNull final UserEntity importer,
                        @NotNull final ProjectRole role,
                        @NotNull final Map<String, UUID> known) {
        if (username == null) {
            return importer.id();
        }
        return known.computeIfAbsent(username, name -> {
            final UserEntity account = this.users.findByUsername(name).orElseThrow(() -> ApiException.invalid(
                    "No member of the project is called " + name));
            final ProjectRole theirs = this.projects.roleOf(projectId, account).orElseThrow(() ->
                    ApiException.invalid("No member of the project is called " + name));
            if (!role.includes(theirs)) {
                throw ApiException.invalid("An import writes in the names of members up to the importing person's "
                        + "role; " + name + " is " + theirs);
            }
            return account.id();
        });
    }

    /**
     * Returns a new id, ordered by time.
     *
     * @return the id
     */
    @NotNull
    private UUID nextId() {
        return UUID.fromString(OrderedIds.next(this.clock));
    }

    /**
     * Checks that a person may read a document's comments.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the person
     * @return the access
     * @throws ApiException with status 404 if the project or the document does not exist or is hidden
     */
    @NotNull
    private Access read(@NotNull final UUID projectId, @NotNull final UUID documentId, @NotNull final UserEntity user) {
        return this.access(projectId, documentId, user, ProjectRole.VIEWER);
    }

    /**
     * Checks that a person may write comments on a document whose module is on.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the person
     * @return the access
     * @throws ApiException with status 404 if the project or the document does not exist or is hidden, 403 below
     *                      {@code COMMENTER}, 409 if the document's module is not installed or turned off
     */
    @NotNull
    private Access write(@NotNull final UUID projectId,
                         @NotNull final UUID documentId,
                         @NotNull final UserEntity user) {
        final Access access = this.access(projectId, documentId, user, ProjectRole.COMMENTER);
        if (!this.projects.uses(projectId, access.document().moduleId())) {
            throw ApiException.conflict(ProblemType.MODULE_MISSING, "The module " + access.document().moduleId()
                    + " is turned off in this project; turn it on to comment on the document");
        }
        return access;
    }

    /**
     * Checks a person's role and sight of a document.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the person
     * @param minimum    the role the action needs
     * @return the access
     * @throws ApiException with status 404 if the project or the document does not exist or is hidden (its module
     *                      included), 403 below {@code minimum} or, from {@code COMMENTER} on, if the person's
     *                      access does not allow commenting on it
     */
    @NotNull
    private Access access(@NotNull final UUID projectId,
                          @NotNull final UUID documentId,
                          @NotNull final UserEntity user,
                          @NotNull final ProjectRole minimum) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final DocumentEntity document = this.documents.findByIdAndProjectId(documentId, projectId)
                .orElseThrow(() -> missingDocument(projectId, documentId));
        final FolderLens lens = this.folders.lens(projectId, user);
        if (!lens.seesDocument(document.folderId(), document.id())) {
            throw missingDocument(projectId, documentId);
        }
        final EffectiveAccess effective = this.guard.access(projectId, user);
        final DocumentPlace place = DocumentGuard.place(document);
        if (!this.guard.allows(effective, place, Action.READ)) {
            throw missingDocument(projectId, documentId);
        }
        this.projects.require(projectId, user, minimum);
        final boolean comments = this.guard.allows(effective, place, Action.COMMENT);
        if (minimum.includes(ProjectRole.COMMENTER) && !comments) {
            throw DocumentGuard.refusal(effective, place, Action.COMMENT);
        }
        return new Access(document, lens, user, this.definitionOf(document), comments);
    }

    /**
     * Returns the definition of a document's type, when its module is installed.
     *
     * @param document the document
     * @return the definition, or {@code null}
     */
    @Nullable
    private DocumentDefinition<?> definitionOf(@NotNull final DocumentEntity document) {
        if (!ModuleId.isValid(document.moduleId())) {
            return null;
        }
        return this.registry.find(ModuleId.of(document.moduleId())).map(InstalledModule::definition)
                .flatMap(module -> module.documents().stream().filter(type -> type.type().name()
                        .equals(document.typeName())).findFirst()).orElse(null);
    }

    /**
     * Describes a document that does not exist, or that the person may not see; both read the same.
     *
     * @param projectId  the project
     * @param documentId the document
     * @return the exception, with status 404
     */
    @NotNull
    private static ApiException missingDocument(@NotNull final UUID projectId, @NotNull final UUID documentId) {
        return ApiException.notFound("Project " + projectId + " has no document " + documentId);
    }

    /**
     * Describes a thread that does not exist.
     *
     * @param documentId the document
     * @param threadId   the thread
     * @return the exception, with status 404
     */
    @NotNull
    private static ApiException missingThread(@NotNull final UUID documentId, @NotNull final UUID threadId) {
        return ApiException.notFound("Document " + documentId + " has no thread of comments " + threadId);
    }

    /**
     * Describes a comment that does not exist.
     *
     * @param documentId the document
     * @param commentId  the comment
     * @return the exception, with status 404
     */
    @NotNull
    private static ApiException missingComment(@NotNull final UUID documentId, @NotNull final UUID commentId) {
        return ApiException.notFound("Document " + documentId + " has no comment " + commentId);
    }

    /**
     * What a person may do with a document's comments.
     *
     * @param document         the document
     * @param lens             the person's folder access
     * @param user             the person
     * @param definitionOrNull the document type's definition, or {@code null} if its module is not installed
     * @param comments         whether the person's access allows commenting on the document, module rules included
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Access(@NotNull DocumentEntity document,
                          @NotNull FolderLens lens,
                          @NotNull UserEntity user,
                          @Nullable DocumentDefinition<?> definitionOrNull,
                          boolean comments) {

        /**
         * Returns the definition of the document's type.
         *
         * @return the definition
         * @throws ApiException with status 409 {@link ProblemType#MODULE_MISSING} if the module is not installed
         */
        @NotNull
        DocumentDefinition<?> definition() {
            if (this.definitionOrNull == null) {
                throw ApiException.conflict(ProblemType.MODULE_MISSING, "The module " + this.document.moduleId()
                        + " is not installed");
            }
            return this.definitionOrNull;
        }

        /**
         * Tells whether the person may delete a comment: its author, an owner or an administrator.
         *
         * @param row the comment
         * @return {@code true} if they may
         */
        boolean deletes(@NotNull final CommentStore.Row row) {
            return this.user.id().equals(row.authorId()) || this.lens.role().includes(ProjectRole.ADMIN);
        }
    }
}
