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

package de.splatgames.parison.server.workspace.activity.service;

import de.splatgames.parison.server.common.actor.AgentReferences;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.dto.DocumentViews;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.DocumentSummaries;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.content.folder.service.FolderAccess;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.service.UserReferences;
import de.splatgames.parison.server.workspace.activity.dto.ActivityViews;
import de.splatgames.parison.server.workspace.activity.persistence.DocumentChangeEntity;
import de.splatgames.parison.server.workspace.activity.persistence.DocumentChangeRepository;
import de.splatgames.parison.server.workspace.activity.persistence.RecentDocumentEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectRepository;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import jakarta.persistence.TypedQuery;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Answers what happened in the projects a user can see, and what the user last worked on.
 *
 * <h2>Access</h2>
 * Both lists only contain projects the user is a member of, every project for server administrators, as
 * {@link ProjectService#list(UserEntity)} does. Losing access to a project hides its entries at once. Within a
 * project, a change is judged by where its document or folder is now: one in a folder hidden from the user is left
 * out, and where a move started or ended is named only when the user sees it.
 *
 * <h2>Paging</h2>
 * Changes are ordered newest first, ties broken by id. A page ends with the change whose id the next request passes
 * as {@code before}; the next page starts strictly after it in that order, so no change is returned twice or skipped
 * while new ones arrive.
 *
 * <p>Every public method runs in its own transaction. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActivityRecorder
 */
@Service
public class ActivityService {

    /**
     * The number of changes a page has when the request names none.
     */
    public static final int DEFAULT_CHANGES = 50;

    /**
     * The largest page of changes.
     */
    public static final int MAX_CHANGES = 200;

    /**
     * The number of recent documents returned when the request names none.
     */
    public static final int DEFAULT_RECENT = 10;

    /**
     * The largest number of recent documents.
     */
    public static final int MAX_RECENT = 50;

    /**
     * The kinds of change listed apart from changes of a document's content: those that alter the project's tree, and
     * the comments people write, reply to, resolve and reopen.
     */
    private static final List<ChangeKind> TREE_KINDS = List.of(ChangeKind.RENAMED, ChangeKind.MOVED,
            ChangeKind.DELETED, ChangeKind.RESTORED, ChangeKind.FOLDER_CREATED, ChangeKind.FOLDER_RENAMED,
            ChangeKind.FOLDER_MOVED, ChangeKind.FOLDER_DELETED, ChangeKind.FOLDER_RESTORED, ChangeKind.FILE_ADDED,
            ChangeKind.FILE_REPLACED, ChangeKind.FILE_RENAMED, ChangeKind.FILE_MOVED, ChangeKind.FILE_DELETED,
            ChangeKind.COMMENT_ADDED, ChangeKind.COMMENT_REPLIED, ChangeKind.COMMENT_RESOLVED,
            ChangeKind.COMMENT_REOPENED);

    /**
     * The condition that limits a query to the projects the user {@code :userId} can reach in any way: as a member,
     * through a team, or as an owner of the project's organization.
     */
    private static final String MEMBER = " in (select a.projectId from ProjectAccessEntity a "
            + "where a.userId = :userId)";

    /**
     * Runs the queries whose filters are optional.
     */
    @NotNull
    private final EntityManager entityManager;

    /**
     * Stores the change history, to resolve cursors.
     */
    @NotNull
    private final DocumentChangeRepository changes;

    /**
     * Checks access to a single project.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Stores projects, for their names.
     */
    @NotNull
    private final ProjectRepository projectRepository;

    /**
     * Stores documents, for their current names.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Describes documents with their users and progress.
     */
    @NotNull
    private final DocumentSummaries summaries;

    /**
     * Resolves who made changes.
     */
    @NotNull
    private final UserReferences users;

    /**
     * Decides which documents and folders the user sees.
     */
    @NotNull
    private final FolderAccess folders;

    /**
     * Names the agents that made changes.
     */
    @NotNull
    private final AgentReferences agents;

    /**
     * Measures documents for the rows a reader sees.
     */
    @NotNull
    private final ObjectProvider<DocumentService> readers;

    /**
     * Creates the service.
     *
     * @param entityManager     runs the queries
     * @param changes           stores the change history
     * @param projects          checks access to a single project
     * @param projectRepository stores projects
     * @param documents         stores documents
     * @param summaries         describes documents
     * @param users             resolves who made changes
     * @param folders           decides which documents and folders the user sees
     * @param agents            names the agents that made changes
     * @param readers           measures documents for the rows a reader sees, looked up when first used
     * @throws NullPointerException if an argument is {@code null}
     */
    public ActivityService(@NotNull final EntityManager entityManager,
                           @NotNull final DocumentChangeRepository changes,
                           @NotNull final ProjectService projects,
                           @NotNull final ProjectRepository projectRepository,
                           @NotNull final DocumentRepository documents,
                           @NotNull final DocumentSummaries summaries,
                           @NotNull final UserReferences users,
                           @NotNull final FolderAccess folders,
                           @NotNull final AgentReferences agents,
                           @NotNull final ObjectProvider<DocumentService> readers) {
        this.readers = Objects.requireNonNull(readers, "readers");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.agents = Objects.requireNonNull(agents, "agents");
        this.entityManager = Objects.requireNonNull(entityManager, "entityManager");
        this.changes = Objects.requireNonNull(changes, "changes");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.projectRepository = Objects.requireNonNull(projectRepository, "projectRepository");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.summaries = Objects.requireNonNull(summaries, "summaries");
        this.users = Objects.requireNonNull(users, "users");
    }

    /**
     * Returns the newest document changes in the projects a user can see.
     *
     * @param user      the acting user
     * @param projectId only changes of this project, or {@code null} for every project the user can see
     * @param before    the id of the last change of the previous page, or {@code null} for the first page
     * @param limit     the page size, or {@code null} for {@value #DEFAULT_CHANGES}
     * @return the changes, newest first
     * @throws ApiException with status 404 if {@code projectId} names a project that does not exist or the user is no
     *                      member of, 422 if {@code limit} is not between 1 and {@value #MAX_CHANGES} or
     *                      {@code before} names no change
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<ActivityViews.Change> changes(@NotNull final UserEntity user,
                                              @Nullable final UUID projectId,
                                              @Nullable final UUID before,
                                              @Nullable final Integer limit) {
        return this.changes(user, projectId, null, before, limit);
    }

    /**
     * Returns the newest document changes in the projects a user can see, optionally only those one agent made.
     *
     * @param user      the acting user
     * @param projectId only changes of this project, or {@code null} for every project the user can see
     * @param agent     only changes made by the agent with this connection id, or {@code null} for changes with or
     *                  without an agent
     * @param before    the id of the last change of the previous page, or {@code null} for the first page
     * @param limit     the page size, or {@code null} for {@value #DEFAULT_CHANGES}
     * @return the changes, newest first
     * @throws ApiException with status 404 if {@code projectId} names a project that does not exist or the user is no
     *                      member of, 422 if {@code limit} is not between 1 and {@value #MAX_CHANGES} or
     *                      {@code before} names no change
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<ActivityViews.Change> changes(@NotNull final UserEntity user,
                                              @Nullable final UUID projectId,
                                              @Nullable final UUID agent,
                                              @Nullable final UUID before,
                                              @Nullable final Integer limit) {
        final int size = limit(limit, DEFAULT_CHANGES, MAX_CHANGES);
        if (projectId != null) {
            this.projects.require(projectId, user, ProjectRole.VIEWER);
        }
        final FolderAccess.RowScope scope = this.folders.rows(user, projectId);
        final DocumentChangeEntity cursor = before == null ? null : this.changes.findById(before)
                .filter(change -> scope.admits(change.projectId(), change.folderId()))
                .orElseThrow(() -> ApiException.invalid("There is no change " + before + " to continue before; "
                        + "start again without 'before'"));
        final StringBuilder jpql = new StringBuilder("select c from DocumentChangeEntity c where 1 = 1");
        if (projectId != null) {
            jpql.append(" and c.projectId = :projectId");
        } else if (!user.administrator()) {
            jpql.append(" and c.projectId").append(MEMBER);
        }
        if (!scope.all()) {
            jpql.append(" and ").append(scope.condition("c.projectId", "c.folderId", "coalesce(c.moduleId, '')"));
        }
        if (agent != null) {
            jpql.append(" and c.agentConnectionId = :agent");
        }
        if (cursor != null) {
            jpql.append(" and (c.changedAt < :beforeAt or (c.changedAt = :beforeAt and c.id < :beforeId))");
        }
        jpql.append(" order by c.changedAt desc, c.id desc");
        final TypedQuery<DocumentChangeEntity> query = this.entityManager.createQuery(jpql.toString(),
                DocumentChangeEntity.class).setMaxResults(size);
        if (projectId != null) {
            query.setParameter("projectId", projectId);
        } else if (!user.administrator()) {
            query.setParameter("userId", user.id());
        }
        if (!scope.all()) {
            bind(query, scope);
        }
        if (agent != null) {
            query.setParameter("agent", agent);
        }
        if (cursor != null) {
            query.setParameter("beforeAt", cursor.changedAt()).setParameter("beforeId", cursor.id());
        }
        return this.views(user, query.getResultList());
    }

    /**
     * Binds the parameters of a row scope's condition with its hidden modules.
     *
     * @param query the query whose condition holds the scope's condition
     * @param scope the scope, not {@link FolderAccess.RowScope#all()}
     */
    private static void bind(@NotNull final Query query, @NotNull final FolderAccess.RowScope scope) {
        query.setParameter("scopeOpen", scope.openParameter()).setParameter("scopeSeen", scope.seenParameter());
        if (!scope.hiddenModules().isEmpty()) {
            query.setParameter("scopeHiddenModules", scope.hiddenModulesParameter());
        }
        if (!scope.rootless().isEmpty()) {
            query.setParameter("scopeRootless", scope.rootlessParameter());
        }
        if (scope.limitsProjects()) {
            query.setParameter("scopeProjects", scope.projectsParameter());
        }
    }

    /**
     * Returns what other people changed in a project's tree after a time: documents renamed, moved, deleted or
     * restored, folders created, renamed, moved, deleted or restored, files changed, and comments written, replied to,
     * resolved or reopened.
     *
     * <p>Changes of content are left out; they are counted per document by {@link ProjectVisits}. Access is judged as
     * for {@link #changes}: what lies in a folder hidden from the user is left out, and a place of a move is named
     * only when the user sees it.
     *
     * @param projectId the project; the caller has checked that the user reaches it
     * @param from      the moment after which changes count
     * @param user      the acting user, whose own changes are left out
     * @return the changes, newest first, at most {@value #MAX_CHANGES}
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<ActivityViews.Change> treeChangesSince(@NotNull final UUID projectId,
                                                       @NotNull final Instant from,
                                                       @NotNull final UserEntity user) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(from, "from");
        final FolderAccess.RowScope scope = this.folders.rows(user, projectId);
        final StringBuilder jpql = new StringBuilder("select c from DocumentChangeEntity c where c.projectId = "
                + ":projectId and c.changedAt > :from and (c.userId is null or c.userId <> :me) and c.kind in :kinds");
        if (!scope.all()) {
            jpql.append(" and ").append(scope.condition("c.projectId", "c.folderId", "coalesce(c.moduleId, '')"));
        }
        jpql.append(" order by c.changedAt desc, c.id desc");
        final TypedQuery<DocumentChangeEntity> query = this.entityManager.createQuery(jpql.toString(),
                DocumentChangeEntity.class).setMaxResults(MAX_CHANGES).setParameter("projectId", projectId)
                .setParameter("from", from).setParameter("me", user.id()).setParameter("kinds", TREE_KINDS);
        if (!scope.all()) {
            bind(query, scope);
        }
        return this.views(user, query.getResultList());
    }

    /**
     * Describes changes for the API, as far as the user sees them.
     *
     * @param user the acting user
     * @param page the changes the user's scope admits
     * @return the descriptions, in the same order
     */
    @NotNull
    @Unmodifiable
    private List<ActivityViews.Change> views(@NotNull final UserEntity user,
                                             @NotNull final List<DocumentChangeEntity> page) {
        final Map<UUID, ProjectEntity> projectsById = byId(this.projectRepository.findAllById(page.stream()
                .map(DocumentChangeEntity::projectId).collect(Collectors.toSet())), ProjectEntity::id);
        final Map<UUID, DocumentEntity> documentsById = byId(this.documents.findAllById(page.stream()
                .filter(change -> change.subject() == ChangeSubject.DOCUMENT)
                .map(DocumentChangeEntity::documentId).collect(Collectors.toSet())), DocumentEntity::id);
        final Map<UUID, FolderLens> lenses = this.folders.lenses(user, projectsById.keySet());
        final Map<UUID, AccountViews.UserReference> references = this.users.of(page.stream()
                .map(DocumentChangeEntity::userId).filter(Objects::nonNull).toList());
        final AgentReferences.Lookup agentLookup = this.agents.lookup(page.stream()
                .map(DocumentChangeEntity::attribution).toList());
        final List<ActivityViews.Change> result = new ArrayList<>(page.size());
        for (final DocumentChangeEntity change : page) {
            final AccountViews.UserReference person = change.userId() == null ? null
                    : references.get(change.userId());
            final ProjectEntity project = Objects.requireNonNull(projectsById.get(change.projectId()), "project");
            final FolderLens lens = lenses.get(change.projectId());
            final boolean folder = change.subject() == ChangeSubject.FOLDER;
            final boolean file = change.subject() == ChangeSubject.FILE;
            final DocumentEntity document = folder || file ? null : documentsById.get(change.documentId());
            final FolderEntity current = folder && lens != null ? lens.folder(change.documentId()) : null;
            final boolean moved = change.kind() == ChangeKind.MOVED || change.kind() == ChangeKind.FOLDER_MOVED
                    || change.kind() == ChangeKind.FILE_MOVED;
            result.add(new ActivityViews.Change(change.id(), change.kind(), change.changedAt(), person,
                    new ActivityViews.ProjectReference(project.id(), project.name()),
                    folder || file ? null : new ActivityViews.DocumentReference(change.documentId(),
                            document == null ? change.documentName() : document.name(), document == null),
                    change.moduleId(), change.typeName(),
                    folder ? new ActivityViews.FolderReference(change.documentId(),
                            current == null ? change.documentName() : current.name(), current == null) : null,
                    file ? new ActivityViews.FileReference(change.documentId(), change.documentName()) : null,
                    change.previousName(),
                    moved ? place(lens, change.fromFolderId()) : null,
                    moved ? place(lens, change.toFolderId()) : null, person == null ? null
                    : agentLookup.view(change.attribution(), Objects.requireNonNull(change.userId()),
                    person.displayName())));
        }
        return List.copyOf(result);
    }

    /**
     * Describes where a move started or ended, without naming a folder the reader may not see.
     *
     * @param lens     the reader's lens on the project, or {@code null} if the reader has none
     * @param folderId the folder, or {@code null} for the top of the project
     * @return the place
     */
    @NotNull
    private static ActivityViews.Place place(@Nullable final FolderLens lens, @Nullable final UUID folderId) {
        if (folderId == null) {
            return new ActivityViews.Place(null, "", false);
        }
        if (lens == null || lens.folder(folderId) == null || !lens.sees(folderId)) {
            return new ActivityViews.Place(null, "", true);
        }
        return new ActivityViews.Place(folderId, lens.location(folderId), false);
    }

    /**
     * Returns the documents a user last opened or changed, in projects the user can still see.
     *
     * @param user  the acting user
     * @param limit the number of documents, or {@code null} for {@value #DEFAULT_RECENT}
     * @return the documents, most recently touched first
     * @throws ApiException with status 422 if {@code limit} is not between 1 and {@value #MAX_RECENT}
     */
    @NotNull
    @Unmodifiable
    @Transactional
    public List<ActivityViews.RecentDocument> recentDocuments(@NotNull final UserEntity user,
                                                              @Nullable final Integer limit) {
        final int size = limit(limit, DEFAULT_RECENT, MAX_RECENT);
        final FolderAccess.RowScope scope = this.folders.rows(user, null);
        final String jpql = "select r, d from RecentDocumentEntity r join DocumentEntity d on d.id = r.documentId "
                + "where r.userId = :userId" + (user.administrator() ? "" : " and d.projectId" + MEMBER)
                + (scope.all() ? "" : " and " + scope.condition("d.projectId", "d.folderId", "d.moduleId"))
                + " order by r.touchedAt desc, r.id desc";
        final TypedQuery<Object[]> query = this.entityManager.createQuery(jpql, Object[].class)
                .setParameter("userId", user.id()).setMaxResults(size);
        if (!scope.all()) {
            bind(query, scope);
        }
        final List<Object[]> rows = query.getResultList();
        final List<DocumentEntity> touched = rows.stream().map(row -> (DocumentEntity) row[1]).toList();
        final List<DocumentViews.Summary> described = this.summaries.of(this.readers.getObject()
                .measuredFor(touched, user));
        final Map<UUID, ProjectEntity> projectsById = byId(this.projectRepository.findAllById(touched.stream()
                .map(DocumentEntity::projectId).collect(Collectors.toSet())), ProjectEntity::id);
        final List<ActivityViews.RecentDocument> result = new ArrayList<>(rows.size());
        for (int index = 0; index < rows.size(); index++) {
            final RecentDocumentEntity recent = (RecentDocumentEntity) rows.get(index)[0];
            final ProjectEntity project = Objects.requireNonNull(projectsById.get(touched.get(index).projectId()),
                    "project");
            result.add(new ActivityViews.RecentDocument(described.get(index),
                    new ActivityViews.ProjectReference(project.id(), project.name()), recent.touchedAt()));
        }
        return List.copyOf(result);
    }

    /**
     * Checks a requested page size.
     *
     * @param limit    the requested size, or {@code null} for the default
     * @param fallback the default
     * @param maximum  the largest allowed size
     * @return the size to use
     * @throws ApiException with status 422 if {@code limit} is below 1 or above {@code maximum}
     */
    private static int limit(@Nullable final Integer limit, final int fallback, final int maximum) {
        if (limit == null) {
            return fallback;
        }
        if (limit < 1 || limit > maximum) {
            throw ApiException.invalid("The limit must be between 1 and " + maximum + "; it is " + limit);
        }
        return limit;
    }

    /**
     * Indexes entities by their id.
     *
     * @param <T>      the entity type
     * @param entities the entities
     * @param id       returns the id of an entity
     * @return the entities by id
     */
    @NotNull
    private static <T> Map<UUID, T> byId(@NotNull final Iterable<T> entities, @NotNull final Function<T, UUID> id) {
        final Map<UUID, T> map = new HashMap<>();
        for (final T entity : entities) {
            map.put(id.apply(entity), entity);
        }
        return map;
    }
}
