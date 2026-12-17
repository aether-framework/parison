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

package de.splatgames.parison.server.content.history.service;

import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.server.common.actor.AgentReferences;
import de.splatgames.parison.server.common.actor.Attribution;
import de.splatgames.parison.server.common.actor.dto.AgentView;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.persistence.PartStore;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.RowSight;
import de.splatgames.parison.server.content.folder.service.FolderAccess;
import de.splatgames.parison.server.content.history.dto.HistoryViews;
import de.splatgames.parison.server.content.history.persistence.AcceptedSuggestions;
import de.splatgames.parison.server.content.history.persistence.ContentChangeRow;
import de.splatgames.parison.server.content.history.persistence.ContentChangeStore;
import de.splatgames.parison.server.content.history.persistence.StrokeRow;
import de.splatgames.parison.server.content.history.persistence.StrokeStore;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.persistence.ProjectAccessEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectAccessRepository;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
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
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Answers what changed in a document's content: the changes under a path, page by page, and who changed each
 * property last.
 *
 * <h2>Access</h2>
 * The history is visible to whoever can read the document: the project role {@code VIEWER} is enough, and a user who
 * is no member gets {@code 404}, as for the document itself. The document need not be readable otherwise: the
 * history of a document whose module is not installed can still be read.
 *
 * <h2>People</h2>
 * Each change names its person with their display name and their place among the project's current members ordered
 * by login name, which clients turn into the person's color. A person who left the project keeps their name and has
 * no place; a deleted account is no person at all.
 *
 * <p>Every public method runs in its own read-only transaction. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ContentJournal
 */
@Service
public class HistoryService {

    /**
     * The page size when the request names none.
     */
    public static final int DEFAULT_LIMIT = 50;

    /**
     * The largest page.
     */
    public static final int MAX_LIMIT = 1000;

    /**
     * Reads stored values.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The side of a grid chunk in cells.
     */
    private static final int CHUNK = 32;

    /**
     * The most chunks a stroke's cells are read from.
     */
    static final int MAX_STROKE_CHUNKS = 64;

    /**
     * The most states of one chunk read for a stroke's cells: its own and those others wrote between its slices.
     */
    static final int MAX_STROKE_STEPS = 512;

    /**
     * How old a stroke may be for its cells to be read: the states are exact for a day, and the window of the nightly
     * thinning that touches the state just before a stroke may start up to one window later.
     */
    static final Duration EXACT_STROKES = HistoryPruner.EXACT_STATES.minusSeconds(PartStore.WINDOW_SECONDS);

    /**
     * The reads of strokes' cells a person may make a second, on average.
     */
    static final double CELL_READS_PER_SECOND = 1.0;

    /**
     * The reads of strokes' cells a person may make at once.
     */
    static final double CELL_READ_BURST = 20.0;

    /**
     * The people whose budgets of cell reads are kept at most; full idle ones are dropped beyond it.
     */
    private static final int MAX_READERS = 4096;

    /**
     * Reads the history.
     */
    @NotNull
    private final ContentChangeStore store;

    /**
     * Checks project access.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Finds the document.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Lists everybody who reaches the project, for their places.
     */
    @NotNull
    private final ProjectAccessRepository members;

    /**
     * Finds the people of changes.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Decides whether the user sees the document's folder.
     */
    @NotNull
    private final FolderAccess folders;

    /**
     * Keeps the stroke journal.
     */
    @NotNull
    private final StrokeStore strokes;

    /**
     * Reads the part states a stroke's cells are taken from.
     */
    @NotNull
    private final PartStore parts;

    /**
     * The source of the time, for the age of a stroke and the budget of cell reads.
     */
    @NotNull
    private final Clock clock;

    /**
     * Names the agents that made changes.
     */
    @NotNull
    private final AgentReferences agents;

    /**
     * Asks whether the actor may read a document, module rules and an agent's grant included.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Tells which places of a document hold rows the reader does not see.
     */
    @NotNull
    private final ObjectProvider<DocumentService> service;

    /**
     * Reads who suggested and who accepted the suggestions that changes were written by.
     */
    @NotNull
    private final AcceptedSuggestions accepted;

    /**
     * The budget of cell reads per person: the tokens left and the time of the last refill, in seconds.
     */
    @NotNull
    private final Map<UUID, double[]> cellReads = new HashMap<>();

    /**
     * Creates the service.
     *
     * @param store     reads the history
     * @param projects  checks project access
     * @param documents finds the document
     * @param members   lists the project's members
     * @param users     finds the people of changes
     * @param folders   decides whether the user sees the document's folder
     * @param strokes   keeps the stroke journal
     * @param parts     reads the part states of a stroke's cells
     * @param clock     the source of the time
     * @param agents    names the agents that made changes
     * @param guard     asks whether the actor may read a document
     * @param accepted  reads who suggested and who accepted the suggestions changes were written by
     * @param service   tells which places of a document hold rows the reader does not see; looked up when used,
     *                  since the document service writes the journal this service reads
     * @throws NullPointerException if an argument is {@code null}
     */
    public HistoryService(@NotNull final ContentChangeStore store,
                          @NotNull final ProjectService projects,
                          @NotNull final DocumentRepository documents,
                          @NotNull final ProjectAccessRepository members,
                          @NotNull final UserRepository users,
                          @NotNull final FolderAccess folders,
                          @NotNull final StrokeStore strokes,
                          @NotNull final PartStore parts,
                          @NotNull final Clock clock,
                          @NotNull final AgentReferences agents,
                          @NotNull final DocumentGuard guard,
                          @NotNull final AcceptedSuggestions accepted,
                          @NotNull final ObjectProvider<DocumentService> service) {
        this.service = Objects.requireNonNull(service, "service");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.accepted = Objects.requireNonNull(accepted, "accepted");
        this.agents = Objects.requireNonNull(agents, "agents");
        this.strokes = Objects.requireNonNull(strokes, "strokes");
        this.parts = Objects.requireNonNull(parts, "parts");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.store = Objects.requireNonNull(store, "store");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.members = Objects.requireNonNull(members, "members");
        this.users = Objects.requireNonNull(users, "users");
    }

    /**
     * Returns a page of the changes at or below a path, newest first.
     *
     * <p>Changes are ordered by time, then by id, both descending. To page, pass the id of the last change of a page
     * as {@code before}; the next page holds the changes strictly older than it. A change that is continued by a
     * later save moves to the time of that save, so a client that pages while someone types may see it again on a
     * later page and keeps the newest copy by id.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param path       only changes at or below this normalized path, or {@code null} or empty for the whole
     *                   content
     * @param before     the id of the last change of the previous page, or {@code null} for the first page
     * @param limit      the page size, or {@code null} for {@value #DEFAULT_LIMIT}
     * @param by         only changes of the account with this login name, or {@code null} for everyone's; a name
     *                   that names no account matches nothing
     * @param since      only changes strictly after this time, or {@code null} for no lower bound
     * @param until      only changes at or before this time, or {@code null} for no upper bound
     * @param user       the acting user, at least {@code VIEWER}
     * @return the changes, newest first; fewer than {@code limit} only on the last page
     * @throws ApiException with status 404 if the project or document does not exist or the user is no member, 422 if
     *                      the path is malformed, the limit is not between 1 and {@value #MAX_LIMIT},
     *                      {@code before} names no change of the document, or {@code since} is later than
     *                      {@code until}
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<HistoryViews.Revision> revisions(@NotNull final UUID projectId,
                                                 @NotNull final UUID documentId,
                                                 @Nullable final String path,
                                                 @Nullable final UUID before,
                                                 @Nullable final Integer limit,
                                                 @Nullable final String by,
                                                 @Nullable final Instant since,
                                                 @Nullable final Instant until,
                                                 @NotNull final UserEntity user) {
        return this.revisions(projectId, documentId, path, before, limit, by, null, since, until, user);
    }

    /**
     * Returns a page of the changes at or below a path, newest first, optionally only those one agent made.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param path       only changes at or below this normalized path, or {@code null} or empty for the whole
     *                   content
     * @param before     the id of the last change of the previous page, or {@code null} for the first page
     * @param limit      the page size, or {@code null} for {@value #DEFAULT_LIMIT}
     * @param by         only changes of the account with this login name, or {@code null} for everyone's; a name
     *                   that names no account matches nothing
     * @param agent      only changes made by the agent with this connection id, or {@code null} for changes with or
     *                   without an agent
     * @param since      only changes strictly after this time, or {@code null} for no lower bound
     * @param until      only changes at or before this time, or {@code null} for no upper bound
     * @param user       the acting user, at least {@code VIEWER}
     * @return the changes, newest first; fewer than {@code limit} only on the last page
     * @throws ApiException with status 404 if the project or document does not exist or the user is no member, 422 if
     *                      the path is malformed, the limit is not between 1 and {@value #MAX_LIMIT},
     *                      {@code before} names no change of the document, or {@code since} is later than
     *                      {@code until}
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<HistoryViews.Revision> revisions(@NotNull final UUID projectId,
                                                 @NotNull final UUID documentId,
                                                 @Nullable final String path,
                                                 @Nullable final UUID before,
                                                 @Nullable final Integer limit,
                                                 @Nullable final String by,
                                                 @Nullable final UUID agent,
                                                 @Nullable final Instant since,
                                                 @Nullable final Instant until,
                                                 @NotNull final UserEntity user) {
        final String prefix = prefix(path);
        final int size = limit(limit);
        if (since != null && until != null && since.isAfter(until)) {
            throw ApiException.invalid("'since' (" + since + ") is later than 'until' (" + until + "); no change "
                    + "can lie between them");
        }
        final DocumentEntity document = this.find(projectId, documentId, user);
        // A change of a row the reader does not see is not theirs to read, nor to page from: such a cursor is
        // answered like one that names no change, so it tells nothing of the row.
        final Predicate<DocumentPath> hidden = this.service.getObject().hiddenPlaces(projectId, documentId, user);
        final ContentChangeRow cursor = before == null ? null : this.store.find(document.id(), before)
                .filter(row -> !hidden.test(documentPath(row.path()))).orElseThrow(
                () -> ApiException.invalid("The document has no change " + before + " to continue before; it may "
                        + "have been pruned or merged away, so start again without 'before'"));
        final UUID author;
        if (by == null) {
            author = null;
        } else {
            final Optional<UserEntity> account = this.users.findByUsername(by);
            if (account.isEmpty()) {
                return List.of();
            }
            author = account.get().id();
        }
        // Hidden changes are left out before the page is cut, so a page is short only at the end of the history.
        final List<ContentChangeRow> rows = new ArrayList<>(size);
        final ContentChangeStore.Filter filter = new ContentChangeStore.Filter(author, agent, since, until);
        ContentChangeRow from = cursor;
        while (rows.size() < size) {
            final List<ContentChangeRow> page = this.store.page(document.id(), prefix.isEmpty() ? null : prefix,
                    filter, from, size);
            for (final ContentChangeRow row : page) {
                if (rows.size() < size && !hidden.test(documentPath(row.path()))) {
                    rows.add(row);
                }
            }
            if (page.size() < size) {
                break;
            }
            from = page.getLast();
        }
        final Map<UUID, AcceptedSuggestions.Origin> origins = this.accepted.of(rows.stream()
                .map(ContentChangeRow::suggestionId).toList());
        final Map<UUID, HistoryViews.Person> people = this.people(document.projectId(),
                withOrigins(rows.stream().map(ContentChangeRow::userId).toList(), origins));
        final AgentReferences.Lookup lookup = this.agents.lookup(withAgents(rows.stream()
                .map(ContentChangeRow::attribution).toList(), origins));
        final List<HistoryViews.Revision> revisions = new ArrayList<>(rows.size());
        for (final ContentChangeRow row : rows) {
            final HistoryViews.Value after = value(row.newValue(), row.newSize());
            revisions.add(new HistoryViews.Revision(row.id(), row.path(), row.kind(), row.revision(),
                    row.dataVersion(), row.changedAt(), person(people, lookup, row.userId(), row.attribution()),
                    value(row.oldValue(), row.oldSize()), after, row.dataVersion() == document.dataVersion()
                    && after.state() != HistoryViews.ValueState.TOO_LARGE, suggested(origins, row.suggestionId(),
                    people, lookup)));
        }
        return List.copyOf(revisions);
    }

    /**
     * Returns a page of the strokes of a document's live edits, newest first.
     *
     * <p>Strokes are ordered by the time they started, then by id, both descending. To page, pass the id of the last
     * stroke of a page as {@code before}. A stroke still being painted keeps its place, so paging never skips or
     * repeats one.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param before     the id of the last stroke of the previous page, or {@code null} for the first page
     * @param limit      the page size, or {@code null} for {@value #DEFAULT_LIMIT}
     * @param user       the acting user, at least {@code VIEWER}
     * @return the strokes, newest first; fewer than {@code limit} only on the last page
     * @throws ApiException with status 404 if the project or document does not exist or the user may not see it, 422 if
     *                      the limit is not between 1 and {@value #MAX_LIMIT} or {@code before} names no stroke of the
     *                      document
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<HistoryViews.Stroke> strokes(@NotNull final UUID projectId,
                                             @NotNull final UUID documentId,
                                             @Nullable final UUID before,
                                             @Nullable final Integer limit,
                                             @NotNull final UserEntity user) {
        return this.strokes(projectId, documentId, null, before, limit, user);
    }

    /**
     * Returns a page of the strokes of a document's live edits, newest first, optionally only those one agent made.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param agent      only strokes made by the agent with this connection id, or {@code null} for strokes with or
     *                   without an agent
     * @param before     the id of the last stroke of the previous page, or {@code null} for the first page
     * @param limit      the page size, or {@code null} for {@value #DEFAULT_LIMIT}
     * @param user       the acting user, at least {@code VIEWER}
     * @return the strokes, newest first; fewer than {@code limit} only on the last page
     * @throws ApiException with status 404 if the project or document does not exist or the user may not see it, 422 if
     *                      the limit is not between 1 and {@value #MAX_LIMIT} or {@code before} names no stroke of the
     *                      document
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<HistoryViews.Stroke> strokes(@NotNull final UUID projectId,
                                             @NotNull final UUID documentId,
                                             @Nullable final UUID agent,
                                             @Nullable final UUID before,
                                             @Nullable final Integer limit,
                                             @NotNull final UserEntity user) {
        final int size = limit(limit);
        final DocumentEntity document = this.find(projectId, documentId, user);
        final StrokeRow cursor = before == null ? null : this.strokes.one(document.id(), before).orElseThrow(
                () -> ApiException.invalid("The document has no stroke " + before + " to continue before; it may "
                        + "have been pruned, so start again without 'before'"));
        final List<StrokeRow> rows = this.strokes.page(document.id(), agent, cursor, size);
        final Map<UUID, AcceptedSuggestions.Origin> origins = this.accepted.of(rows.stream()
                .map(StrokeRow::suggestionId).toList());
        final Map<UUID, HistoryViews.Person> people = this.people(document.projectId(),
                withOrigins(rows.stream().map(StrokeRow::userId).toList(), origins));
        final AgentReferences.Lookup lookup = this.agents.lookup(withAgents(rows.stream().map(StrokeRow::attribution)
                .toList(), origins));
        final List<HistoryViews.Stroke> result = new ArrayList<>(rows.size());
        for (final StrokeRow row : rows) {
            result.add(new HistoryViews.Stroke(row.id(), row.stroke(), row.kind(), row.target(), row.count(),
                    new HistoryViews.Box(row.minX(), row.minY(), row.maxX() - row.minX() + 1,
                            row.maxY() - row.minY() + 1), row.revision(), row.startedAt(), row.changedAt(),
                    person(people, lookup, row.userId(), row.attribution()), suggested(origins, row.suggestionId(),
                    people, lookup)));
        }
        return List.copyOf(result);
    }

    /**
     * Returns the cells a grid stroke changed, as they were just before it wrote them and as it left them.
     *
     * <p>Each slice marks the part states it wrote with the stroke. Per chunk, the states from the newest one below
     * the stroke's first state up to its last are read in version order, and only the cells a state of the stroke
     * changed against the state before it are listed: "before" is the value just before the stroke first wrote the
     * cell, "after" the value its last write left. Cells others wrote between its slices, in its chunks or its box,
     * are not the stroke's and are not listed. A client restores the stroke by writing "before" back where a cell
     * still holds "after", so later edits by anyone stay.
     *
     * <p>States are exact for a day; after that the nightly pruning thins them, and cells read from thinned states
     * would be wrong, so an older stroke is refused as gone. Reading is bounded per person, since it reads the states
     * of up to {@value #MAX_STROKE_CHUNKS} chunks.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param strokeId   the journal entry's id
     * @param user       the acting user, at least {@code VIEWER}
     * @return the stroke's target and its cells as {@code x, y, before, after} in a row
     * @throws ApiException with status 404 if the project, the document or the stroke does not exist or the user may
     *                      not see it, 409 if the stroke changed no grid or was journaled before its states were
     *                      marked, 410 if it is older than its exact states, 422 if it wrote more than
     *                      {@value #MAX_STROKE_CHUNKS} chunks or too many states were written in them meanwhile, 429
     *                      if the person read too many strokes' cells just now
     */
    @NotNull
    @Transactional(readOnly = true)
    public HistoryViews.StrokeCells strokeCells(@NotNull final UUID projectId,
                                                @NotNull final UUID documentId,
                                                @NotNull final UUID strokeId,
                                                @NotNull final UserEntity user) {
        final DocumentEntity document = this.find(projectId, documentId, user);
        final StrokeRow row = this.strokes.one(document.id(), strokeId).orElseThrow(
                () -> ApiException.notFound("The document has no stroke " + strokeId));
        if (!Set.of("paint", "fill", "clear").contains(row.kind()) || row.firstRevision() <= 0) {
            throw ApiException.conflict("The stroke " + strokeId + " has no cells to read: it changed objects, or it "
                    + "was recorded before strokes kept their states");
        }
        if (row.startedAt().isBefore(this.clock.instant().minus(EXACT_STROKES))) {
            throw ApiException.gone("The stroke " + strokeId + " is too old to read its cells: the states it "
                    + "changed are kept exactly for " + HistoryPruner.EXACT_STATES.toHours() + " hours");
        }
        if (!this.takeCellRead(user.id())) {
            throw ApiException.tooManyRequests("Too many strokes' cells read just now", Duration.ofSeconds(1));
        }
        final Map<String, long[]> written = this.parts.strokeParts(document.id(), row.id());
        if (written.isEmpty()) {
            throw ApiException.conflict("The stroke " + strokeId + " has no marked states to read its cells from");
        }
        if (written.size() > MAX_STROKE_CHUNKS) {
            throw ApiException.invalid("The stroke " + strokeId + " wrote more than " + MAX_STROKE_CHUNKS
                    + " chunks");
        }
        final List<Long> cells = new ArrayList<>();
        for (final Map.Entry<String, long[]> part : written.entrySet()) {
            final String key = part.getKey();
            final List<PartStore.Step> steps = this.parts.steps(document.id(), key, part.getValue()[0],
                    part.getValue()[1], MAX_STROKE_STEPS + 1);
            if (steps.size() > MAX_STROKE_STEPS) {
                throw ApiException.invalid("The chunk " + key + " of the stroke " + strokeId + " changed too often "
                        + "while it was painted to read its cells");
            }
            final Map<Integer, int[]> changed = new TreeMap<>();
            int[] previous = new int[CHUNK * CHUNK];
            for (final PartStore.Step step : steps) {
                final int[] now = cellsOf(step.content());
                if (row.id().equals(step.stroke())) {
                    for (int index = 0; index < now.length; index++) {
                        if (previous[index] != now[index]) {
                            final int before = previous[index];
                            changed.computeIfAbsent(index, ignored -> new int[] {before, 0})[1] = now[index];
                        }
                    }
                }
                previous = now;
            }
            final String place = key.substring(key.lastIndexOf('/') + 1);
            final long cx = Long.parseLong(place.substring(0, place.indexOf(',')));
            final long cy = Long.parseLong(place.substring(place.indexOf(',') + 1));
            for (final Map.Entry<Integer, int[]> cell : changed.entrySet()) {
                if (cell.getValue()[0] != cell.getValue()[1]) {
                    cells.add(cx * CHUNK + cell.getKey() % CHUNK);
                    cells.add(cy * CHUNK + cell.getKey() / CHUNK);
                    cells.add(Integer.toUnsignedLong(cell.getValue()[0]));
                    cells.add(Integer.toUnsignedLong(cell.getValue()[1]));
                }
            }
        }
        return new HistoryViews.StrokeCells(row.id(), row.target(), List.copyOf(cells));
    }

    /**
     * Takes one read of strokes' cells from a person's budget.
     *
     * @param person the person's id
     * @return {@code true} if the budget allows it
     */
    private boolean takeCellRead(@NotNull final UUID person) {
        final double now = this.clock.millis() / 1000.0;
        synchronized (this.cellReads) {
            if (this.cellReads.size() >= MAX_READERS && !this.cellReads.containsKey(person)) {
                this.cellReads.values().removeIf(bucket -> bucket[0] + (now - bucket[1]) * CELL_READS_PER_SECOND
                        >= CELL_READ_BURST);
            }
            final double[] bucket = this.cellReads.computeIfAbsent(person, ignored -> new double[] {
                CELL_READ_BURST, now});
            bucket[0] = Math.min(CELL_READ_BURST, bucket[0] + Math.max(0, now - bucket[1]) * CELL_READS_PER_SECOND);
            bucket[1] = now;
            if (bucket[0] < 1) {
                return false;
            }
            bucket[0] -= 1;
            return true;
        }
    }

    /**
     * Reads the cells of a stored grid chunk.
     *
     * @param content the chunk's text, or {@code null} where it was removed
     * @return its cells, all empty for a removed chunk or one that could not be read
     */
    @NotNull
    private static int[] cellsOf(@Nullable final String content) {
        if (content == null) {
            return new int[CHUNK * CHUNK];
        }
        try {
            final JsonNode text = MAPPER.readTree(content).get("cells");
            if (text != null && text.isString()) {
                return GridChunk.valuesOf(text.stringValue());
            }
        } catch (final JacksonException | IllegalArgumentException exception) {
            // An unreadable state counts as empty; the client writes nothing where it cannot tell.
        }
        return new int[CHUNK * CHUNK];
    }

    /**
     * Leaves the changes of rows a reader does not see out of counts of changed properties.
     *
     * <p>Each entry counts the properties one person changed in one document after a time. Where the document's type
     * lets its rows follow other documents' visibility and the reader does not see every row, the entry is counted
     * again without the properties of the hidden rows, its latest change taken from those it keeps; an entry with no
     * property left is dropped. Other entries stay as they are. The result is ordered by the latest change, newest
     * first.
     *
     * @param projectId the project
     * @param changed   the counts, each of a document the reader may read
     * @param since     the time the counts start after
     * @param user      the reader
     * @return the counts as the reader may see them
     * @throws ApiException with status 403/404 per the project access rules
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<ContentChangeStore.Changed> seen(@NotNull final UUID projectId,
                                                 @NotNull final List<ContentChangeStore.Changed> changed,
                                                 @NotNull final Instant since,
                                                 @NotNull final UserEntity user) {
        final Map<UUID, RowSight> sights = new HashMap<>();
        final List<ContentChangeStore.Changed> seen = new ArrayList<>(changed.size());
        for (final ContentChangeStore.Changed row : changed) {
            final RowSight sight = sights.computeIfAbsent(row.documentId(), document -> this.sight(projectId,
                    document, user));
            if (sight.hidesNothing()) {
                seen.add(row);
                continue;
            }
            int paths = 0;
            Instant latest = null;
            for (final ContentChangeStore.ChangedPath path : this.store.pathsSince(row.documentId(), row.userId(),
                    since)) {
                if (!sight.hidden(documentPath(path.path()))) {
                    paths++;
                    latest = latest == null || path.latestAt().isAfter(latest) ? path.latestAt() : latest;
                }
            }
            if (latest != null) {
                seen.add(new ContentChangeStore.Changed(row.documentId(), row.userId(), paths, latest));
            }
        }
        seen.sort(Comparator.comparing(ContentChangeStore.Changed::latestAt).reversed());
        return List.copyOf(seen);
    }

    /**
     * Returns what a reader sees of a document's rows; a document whose module is not installed hides nothing, since
     * its rows cannot be told apart.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the reader
     * @return the reader's sight
     * @throws ApiException with status 403/404 per the project access rules
     */
    @NotNull
    private RowSight sight(@NotNull final UUID projectId,
                           @NotNull final UUID documentId,
                           @NotNull final UserEntity user) {
        try {
            return this.service.getObject().rowSight(projectId, documentId, user);
        } catch (final ApiException refused) {
            if (refused.type() != ProblemType.MODULE_MISSING) {
                throw refused;
            }
            return RowSight.NONE;
        }
    }

    /**
     * Returns who changed each property at or below a path last, and when.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param prefix     the normalized path, or {@code null} or empty for the whole content
     * @param user       the acting user, at least {@code VIEWER}
     * @return the latest change per path that has one, ordered by path; properties without a recorded change are
     *         missing
     * @throws ApiException with status 404 if the project or document does not exist or the user is no member, 422 if
     *                      the path is malformed
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public Map<String, HistoryViews.LastChange> latest(@NotNull final UUID projectId,
                                                       @NotNull final UUID documentId,
                                                       @Nullable final String prefix,
                                                       @NotNull final UserEntity user) {
        final String checked = prefix(prefix);
        final DocumentEntity document = this.find(projectId, documentId, user);
        final List<ContentChangeStore.Latest> rows = this.store.latest(document.id(), checked);
        final Map<UUID, HistoryViews.Person> people = this.people(document.projectId(),
                rows.stream().map(ContentChangeStore.Latest::userId).toList());
        final AgentReferences.Lookup lookup = this.agents.lookup(rows.stream()
                .map(ContentChangeStore.Latest::attribution).toList());
        final Map<String, HistoryViews.LastChange> sorted = new TreeMap<>();
        final Predicate<DocumentPath> hidden = this.service.getObject().hiddenPlaces(projectId, documentId, user);
        for (final ContentChangeStore.Latest row : rows) {
            if (hidden.test(documentPath(row.path()))) {
                continue;
            }
            sorted.put(row.path(), new HistoryViews.LastChange(person(people, lookup, row.userId(),
                    row.attribution()), row.changedAt()));
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(sorted));
    }

    /**
     * Returns a document of a project the user can read.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the acting user
     * @return the document
     * @throws ApiException with status 404 if the project or document does not exist, the user is no member, or the
     *                      document is in a folder hidden from the user or of a module their access does not read
     */
    @NotNull
    private DocumentEntity find(@NotNull final UUID projectId,
                                @NotNull final UUID documentId,
                                @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.VIEWER);
        return this.documents.findByIdAndProjectId(documentId, projectId)
                .filter(document -> this.folders.lens(projectId, user).sees(document.folderId()))
                .filter(document -> this.guard.allows(this.guard.access(projectId, user),
                        DocumentGuard.place(document), Action.READ))
                .orElseThrow(() -> ApiException.notFound("Project " + projectId + " has no document " + documentId));
    }

    /**
     * Turns a journal path into the document path of the same place.
     *
     * @param path the journal path
     * @return the document path
     */
    @NotNull
    private static DocumentPath documentPath(@NotNull final String path) {
        DocumentPath place = DocumentPath.ROOT;
        for (final ContentPaths.Segment segment : ContentPaths.parse(path)) {
            place = segment.element() ? place.element(segment.name()) : place.property(segment.name());
        }
        return place;
    }

    /**
     * Describes people by their display name and their place among a project's members.
     *
     * <p>The place is the person's index among the project's current members ordered by login name, which clients
     * turn into the person's color; a person who left the project has none. The caller has checked access.
     *
     * @param projectId the project, whose members have places
     * @param userIds   the people; {@code null} entries are skipped
     * @return the people by account id; accounts that no longer exist are missing
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public Map<UUID, HistoryViews.Person> people(@NotNull final UUID projectId,
                                                  @NotNull final Collection<UUID> userIds) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(userIds, "userIds");
        final Set<UUID> wanted = new HashSet<>();
        for (final UUID id : userIds) {
            if (id != null) {
                wanted.add(id);
            }
        }
        if (wanted.isEmpty()) {
            return Map.of();
        }
        final Set<UUID> memberIds = new HashSet<>();
        for (final ProjectAccessEntity member : this.members.findByProjectId(projectId)) {
            memberIds.add(member.userId());
        }
        final Set<UUID> lookup = new HashSet<>(wanted);
        lookup.addAll(memberIds);
        final Map<UUID, UserEntity> accounts = new HashMap<>();
        for (final UserEntity account : this.users.findAllById(lookup)) {
            accounts.put(account.id(), account);
        }
        final List<String> order = new ArrayList<>();
        for (final UUID id : memberIds) {
            final UserEntity member = accounts.get(id);
            if (member != null) {
                order.add(member.username());
            }
        }
        Collections.sort(order);
        final Map<UUID, HistoryViews.Person> people = new HashMap<>();
        for (final UUID id : wanted) {
            final UserEntity account = accounts.get(id);
            if (account != null) {
                people.put(id, new HistoryViews.Person(account.username(), account.displayName(),
                        memberIds.contains(id) ? order.indexOf(account.username()) : null));
            }
        }
        return people;
    }

    /**
     * Describes who made one change: the person, with the agent that acted for them if any.
     *
     * @param people      the people of the page by account id
     * @param lookup      what the agents of the page need
     * @param userId      the person the row names, or {@code null} for a deleted account
     * @param attribution the row's agent columns
     * @return the person, or {@code null} for an account that no longer exists
     */
    @Nullable
    private static HistoryViews.Person person(@NotNull final Map<UUID, HistoryViews.Person> people,
                                              @NotNull final AgentReferences.Lookup lookup,
                                              @Nullable final UUID userId,
                                              @NotNull final Attribution attribution) {
        final HistoryViews.Person person = userId == null ? null : people.get(userId);
        return person == null ? null : person.withAgent(lookup.view(attribution, userId, person.displayName()));
    }

    /**
     * Adds the people of some suggestions, who suggested and who accepted, to the people of a page.
     *
     * @param userIds the people the page's rows name; may hold {@code null}
     * @param origins the page's suggestions
     * @return all of them
     */
    @NotNull
    private static List<UUID> withOrigins(@NotNull final List<UUID> userIds,
                                          @NotNull final Map<UUID, AcceptedSuggestions.Origin> origins) {
        final List<UUID> all = new ArrayList<>(userIds);
        for (final AcceptedSuggestions.Origin origin : origins.values()) {
            all.add(origin.personId());
            all.add(origin.acceptedBy());
        }
        return all;
    }

    /**
     * Adds the agents that made some suggestions to the agents of a page's rows.
     *
     * @param attributions the rows' agent columns
     * @param origins      the page's suggestions
     * @return all of them
     */
    @NotNull
    private static List<Attribution> withAgents(@NotNull final List<Attribution> attributions,
                                                @NotNull final Map<UUID, AcceptedSuggestions.Origin> origins) {
        final List<Attribution> all = new ArrayList<>(attributions);
        for (final AcceptedSuggestions.Origin origin : origins.values()) {
            all.add(origin.agent());
        }
        return all;
    }

    /**
     * Describes the suggestion a row was written by accepting.
     *
     * @param origins      the page's suggestions
     * @param suggestionId the row's suggestion, or {@code null} for a row written directly
     * @param people       the page's people
     * @param lookup       what the page's agents need
     * @return the suggestion, or {@code null} for a row written directly
     */
    @Nullable
    private static HistoryViews.Suggested suggested(@NotNull final Map<UUID, AcceptedSuggestions.Origin> origins,
                                                    @Nullable final UUID suggestionId,
                                                    @NotNull final Map<UUID, HistoryViews.Person> people,
                                                    @NotNull final AgentReferences.Lookup lookup) {
        final AcceptedSuggestions.Origin origin = suggestionId == null ? null : origins.get(suggestionId);
        if (origin == null) {
            return null;
        }
        final UUID personId = origin.personId();
        final HistoryViews.Person suggester = personId == null ? null : people.get(personId);
        final AgentView agent = suggester == null ? null : lookup.view(origin.agent(), personId,
                suggester.displayName());
        final UUID acceptedBy = origin.acceptedBy();
        return new HistoryViews.Suggested(origin.id(), agent, acceptedBy == null ? null : people.get(acceptedBy));
    }

    /**
     * Checks and normalizes the path a request names.
     *
     * @param path the path, or {@code null}
     * @return the path; empty for the whole content
     * @throws ApiException with status 422 if the path is malformed or longer than a stored path can be
     */
    @NotNull
    static String prefix(@Nullable final String path) {
        if (path == null || path.isEmpty()) {
            return ContentPaths.ROOT;
        }
        if (path.length() > ContentJournal.MAX_PATH_LENGTH) {
            throw ApiException.invalid("A path has at most " + ContentJournal.MAX_PATH_LENGTH + " characters; this "
                    + "one has " + path.length());
        }
        try {
            ContentPaths.parse(path);
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid(Objects.requireNonNull(exception.getMessage()));
        }
        return path;
    }

    /**
     * Checks the page size a request names.
     *
     * @param limit the size, or {@code null}
     * @return the size; {@value #DEFAULT_LIMIT} if none is named
     * @throws ApiException with status 422 if the size is not between 1 and {@value #MAX_LIMIT}
     */
    private static int limit(@Nullable final Integer limit) {
        if (limit == null) {
            return DEFAULT_LIMIT;
        }
        if (limit < 1 || limit > MAX_LIMIT) {
            throw ApiException.invalid("The limit must be between 1 and " + MAX_LIMIT + "; it is " + limit);
        }
        return limit;
    }

    /**
     * Describes a stored side of a change.
     *
     * @param text the stored JSON text, or {@code null}
     * @param size the stored length of an omitted value, or {@code null}
     * @return the side
     * @throws IllegalStateException if the stored text is not JSON, which means the database was changed by hand
     */
    @NotNull
    private static HistoryViews.Value value(@Nullable final String text, @Nullable final Integer size) {
        if (text != null) {
            final JsonNode value;
            try {
                value = MAPPER.readTree(text);
            } catch (final JacksonException exception) {
                throw new IllegalStateException("A stored content change is not valid JSON", exception);
            }
            return new HistoryViews.Value(HistoryViews.ValueState.PRESENT, value, null);
        }
        if (size != null) {
            return new HistoryViews.Value(HistoryViews.ValueState.TOO_LARGE, null, size);
        }
        return new HistoryViews.Value(HistoryViews.ValueState.ABSENT, null, null);
    }
}
