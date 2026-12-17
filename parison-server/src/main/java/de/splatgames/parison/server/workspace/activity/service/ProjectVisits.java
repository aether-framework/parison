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

import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.folder.service.FolderAccess;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.content.history.dto.HistoryViews;
import de.splatgames.parison.server.content.history.persistence.ContentChangeStore;
import de.splatgames.parison.server.content.history.service.HistoryService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.activity.dto.ActivityViews;
import de.splatgames.parison.server.workspace.activity.persistence.ProjectVisitEntity;
import de.splatgames.parison.server.workspace.activity.persistence.ProjectVisitRepository;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Keeps when a user visits a project, and answers what other people changed in it since the visit before.
 *
 * <h2>Visits</h2>
 * Every call of {@link #visit(UUID, UserEntity)} is a sign that the user is working in the project. As long as two
 * calls are no more than {@link #SESSION_GAP} apart they belong to one visit; the first call after a longer pause
 * starts a new one and makes the time of the last call before it the <em>previous visit</em>. The previous visit
 * does not move while the visit lasts, so every tab, every reload and the empty editor and the tree agree on what
 * is new. Because the state is stored per user and project on the server, it is the same on every device.
 *
 * <h2>Changes since</h2>
 * {@link #changes(UUID, Instant, UserEntity)} counts the changed properties of the project's content after a time,
 * per document and person, from the content history, whatever the module and whatever the document type: the server
 * does not know what a property means, only that content changed. The user's own changes are left out, because they
 * are no news to them. Reading is allowed to every member who can read the project, and a user who is no member gets
 * {@code 404}, as for every project resource.
 *
 * <p>The service is thread-safe. Two requests that create the first row of a user and project at once are
 * reconciled: the one that loses the race reads the row of the winner.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectVisitEntity
 */
@Service
public class ProjectVisits {

    /**
     * The longest pause inside one visit; a longer one ends it.
     */
    public static final Duration SESSION_GAP = Duration.ofMinutes(30);

    /**
     * How often a visit retries after losing the race to create the row.
     */
    private static final int ATTEMPTS = 3;

    /**
     * Stores the visits.
     */
    @NotNull
    private final ProjectVisitRepository visits;

    /**
     * Reads the content history.
     */
    @NotNull
    private final ContentChangeStore changes;

    /**
     * Describes people.
     */
    @NotNull
    private final HistoryService history;

    /**
     * Checks project access.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Finds the folders of changed documents.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Decides which documents the user sees.
     */
    @NotNull
    private final FolderAccess folders;

    /**
     * Lists what changed in the project's tree.
     */
    @NotNull
    private final ActivityService activity;

    /**
     * Decides which documents the user may read, module rules included.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Runs the write of a visit in its own transaction, so a lost race can be retried.
     */
    @NotNull
    private final TransactionTemplate transaction;

    /**
     * The source of the time and of row ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param visits       stores the visits
     * @param changes      reads the content history
     * @param history      describes people
     * @param projects     checks project access
     * @param transactions begins the transactions of visits
     * @param clock        the source of the time and of row ids
     * @param documents    finds the folders of changed documents
     * @param folders      decides which documents the user sees
     * @param activity     lists what changed in the project's tree
     * @param guard        decides which documents the user may read, module rules included
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectVisits(@NotNull final ProjectVisitRepository visits,
                         @NotNull final ContentChangeStore changes,
                         @NotNull final HistoryService history,
                         @NotNull final ProjectService projects,
                         @NotNull final PlatformTransactionManager transactions,
                         @NotNull final Clock clock,
                         @NotNull final DocumentRepository documents,
                         @NotNull final FolderAccess folders,
                         @NotNull final ActivityService activity,
                         @NotNull final DocumentGuard guard) {
        this.activity = Objects.requireNonNull(activity, "activity");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.visits = Objects.requireNonNull(visits, "visits");
        this.changes = Objects.requireNonNull(changes, "changes");
        this.history = Objects.requireNonNull(history, "history");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.transaction = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Records that the user is working in the project now and returns their visit.
     *
     * @param projectId the project
     * @param user      the acting user, at least {@code VIEWER}
     * @return when the previous visit ended, which is {@code null} on the first visit, and when this one began
     * @throws ApiException with status 404 if the project does not exist
     *                                                              or the user is no member
     * @throws NullPointerException                                 if an argument is {@code null}
     */
    @NotNull
    public ActivityViews.Visit visit(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(user, "user");
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        DataIntegrityViolationException lost = null;
        for (int attempt = 0; attempt < ATTEMPTS; attempt++) {
            try {
                return Objects.requireNonNull(this.transaction.execute(status -> this.record(projectId, user.id())));
            } catch (final DataIntegrityViolationException exception) {
                lost = exception;
            }
        }
        throw Objects.requireNonNull(lost, "lost");
    }

    /**
     * Counts what other people changed in the project after a time.
     *
     * @param projectId the project
     * @param since     the time to count from, or {@code null} for the user's previous visit
     * @param user      the acting user, at least {@code VIEWER}
     * @return the changes per document and person, the most recent first, of the documents the user may read (their
     *         folder seen, their module not hidden by a rule), and what
     *         changed in the tree as far as the user sees it; none if there is no time to count from
     * @throws ApiException with status 404 if the project does not exist
     *                                                              or the user is no member
     * @throws NullPointerException                                 if {@code projectId} or {@code user} is
     *                                                              {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public ActivityViews.ProjectChanges changes(@NotNull final UUID projectId,
                                                @Nullable final Instant since,
                                                @NotNull final UserEntity user) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(user, "user");
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        final Instant from = since != null ? since : this.visits.findByProjectIdAndUserId(projectId, user.id())
                .map(ProjectVisitEntity::previousVisitAt).orElse(null);
        if (from == null) {
            return new ActivityViews.ProjectChanges(null, List.of(), List.of());
        }
        final FolderLens lens = this.folders.lens(projectId, user);
        final EffectiveAccess access = this.guard.access(projectId, user);
        final Map<UUID, UUID> places = new HashMap<>();
        final List<ContentChangeStore.Changed> all = this.changes.changedSince(projectId, from, user.id());
        for (final DocumentEntity document : this.documents.findAllById(all.stream()
                .map(ContentChangeStore.Changed::documentId).distinct().toList())) {
            if (lens.seesDocument(document.folderId(), document.id())
                    && access.may(Action.READ, DocumentGuard.place(document))) {
                places.put(document.id(), document.folderId());
            }
        }
        // A change of a row the user does not see is not counted for them.
        final List<ContentChangeStore.Changed> rows = this.history.seen(projectId, all.stream()
                .filter(row -> places.containsKey(row.documentId())).toList(), from, user);
        final Map<UUID, HistoryViews.Person> people = this.history.people(projectId,
                rows.stream().map(ContentChangeStore.Changed::userId).toList());
        final List<ActivityViews.DocumentChanges> entries = new ArrayList<>(rows.size());
        for (final ContentChangeStore.Changed row : rows) {
            entries.add(new ActivityViews.DocumentChanges(row.documentId(),
                    row.userId() == null ? null : people.get(row.userId()), row.paths(), row.latestAt()));
        }
        return new ActivityViews.ProjectChanges(from, entries, this.activity.treeChangesSince(projectId, from, user));
    }

    /**
     * Moves the user's visit forward, or starts the first one.
     *
     * @param projectId the project
     * @param userId    the user
     * @return the visit after the move
     */
    @NotNull
    private ActivityViews.Visit record(@NotNull final UUID projectId, @NotNull final UUID userId) {
        final Instant now = this.clock.instant();
        final Optional<ProjectVisitEntity> existing = this.visits.findByProjectIdAndUserId(projectId, userId);
        final ProjectVisitEntity visit;
        if (existing.isPresent()) {
            visit = existing.get();
            visit.seen(now, SESSION_GAP);
        } else {
            visit = this.visits.saveAndFlush(new ProjectVisitEntity(UUID.fromString(OrderedIds.next(this.clock)),
                    projectId, userId, now));
        }
        return new ActivityViews.Visit(visit.previousVisitAt(), visit.startedAt());
    }
}
