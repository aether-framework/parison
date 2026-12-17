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

package de.splatgames.parison.server.content.history.revert;

import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.patch.ChangedBy;
import de.splatgames.parison.server.content.document.patch.ChangedByLookup;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.content.folder.persistence.FolderTrash;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;

/**
 * Plans and takes back what an agent did to documents as a whole: documents it created go to the trash, documents it
 * deleted come back from the trash, names and folders it changed go back.
 *
 * <p>The rule is the one of every undo: only the agent's untouched work is taken back.
 * <ul>
 *   <li>A document the agent created goes to the trash while nobody else wrote anything to it since: no content, no
 *       part, no rename, move or comment of anyone else, the person behind the agent included. A created document
 *       that is no longer in the project is left alone without a word: there is nothing left to take back.</li>
 *   <li>A document the agent deleted comes back while the newest deletion holding it in the trash is the agent's and
 *       the trash still keeps it ({@link FolderService#UNDO_WINDOW}); it comes back as every undone deletion does,
 *       into its folder, with a number added to its name if the name was taken meanwhile. A document someone brought
 *       back already is left alone without a word.</li>
 *   <li>A name goes back to the one before the agent's last renames while the newest rename is the agent's, the old
 *       name is free in the folder and the person may change the document there; a folder likewise, while the newest
 *       move is the agent's and the old folder is still there. A name or folder that is already back says nothing.
 *       </li>
 * </ul>
 * The person who undoes must be allowed to do each step as if they did it by hand; a step they may not do stays with
 * {@link DocumentStep.Reason#NOT_ALLOWED}. Every step taken back is written through the same services as by hand, as
 * the person, so it shows in the activity and can itself be undone.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
class DocumentSteps {

    /**
     * The mode of a deletion that an undo can bring back.
     */
    private static final String ENTRIES = "ENTRIES";

    /**
     * Reads the agent's steps, the trash and the folders.
     */
    @NotNull
    private final StepSources sources;

    /**
     * Finds the documents.
     */
    @NotNull
    private final DocumentRepository rows;

    /**
     * Renames, moves and deletes documents.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Brings deletions back and checks names and moves.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Tells what the person may do.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Tells the person's role.
     */
    @NotNull
    private final ProjectAccess access;

    /**
     * Tells how old a deletion is.
     */
    @NotNull
    private final Clock clock;

    /**
     * Reads the names in a folder that comes back from the trash.
     */
    @NotNull
    private final FolderTrash trash;

    /**
     * Creates the steps.
     *
     * @param sources   reads the agent's steps, the trash and the folders
     * @param rows      finds the documents
     * @param documents renames, moves and deletes documents
     * @param folders   brings deletions back and checks names and moves
     * @param guard     tells what the person may do
     * @param access    tells the person's role
     * @param clock     tells how old a deletion is
     * @param trash     reads the names in a folder that comes back from the trash
     * @throws NullPointerException if an argument is {@code null}
     */
    DocumentSteps(@NotNull final StepSources sources,
                  @NotNull final DocumentRepository rows,
                  @NotNull final DocumentService documents,
                  @NotNull final FolderService folders,
                  @NotNull final DocumentGuard guard,
                  @NotNull final ProjectAccess access,
                  @NotNull final Clock clock,
                  @NotNull final FolderTrash trash) {
        this.sources = Objects.requireNonNull(sources, "sources");
        this.rows = Objects.requireNonNull(rows, "rows");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.access = Objects.requireNonNull(access, "access");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.trash = Objects.requireNonNull(trash, "trash");
    }

    /**
     * Plans the steps of an undo, without changing anything.
     *
     * @param person       the person who undoes, the person behind the agent
     * @param connectionId the agent's connection
     * @param since        the start of the window
     * @param documentId   the one document to plan, or {@code null} for every document the agent acted on
     * @param names        names who changed a document since
     * @return the plan of each document with a step to take back or to leave, in the order the agent first acted
     */
    @NotNull
    @Unmodifiable
    List<Planned> plan(@NotNull final UserEntity person,
                       @NotNull final UUID connectionId,
                       @NotNull final Instant since,
                       @Nullable final UUID documentId,
                       @NotNull final ChangedByLookup.Names names) {
        final List<Planned> plans = new ArrayList<>();
        final Map<UUID, Map<UUID, StepSources.Folder>> trees = new HashMap<>();
        for (final UUID id : new LinkedHashSet<>(this.sources.documents(connectionId, person.id(), since))) {
            if (documentId != null && !documentId.equals(id)) {
                continue;
            }
            final List<StepSources.Row> rows = this.sources.rows(id);
            if (rows.isEmpty() || !this.access.roleOf(rows.getFirst().projectId(), person)
                    .map(role -> role.includes(ProjectRole.EDITOR)).orElse(false)) {
                continue;
            }
            final Planned planned = this.planOne(new Context(person, connectionId, since, id, rows, names,
                    trees.computeIfAbsent(rows.getFirst().projectId(), this.sources::folders)));
            if (planned != null) {
                plans.add(planned);
            }
        }
        return List.copyOf(plans);
    }

    /**
     * Brings a planned document back from the trash, as the person.
     *
     * @param person the person
     * @param plan   the document's plan, with a deletion to bring back
     * @throws ApiException as undoing the deletion by hand
     */
    void restore(@NotNull final UserEntity person, @NotNull final Planned plan) {
        this.folders.undoEntries(plan.projectId(), Objects.requireNonNull(plan.restore(), "restore"), person);
    }

    /**
     * Gives a planned document its name and folder back, as the person; does nothing without such a step.
     *
     * @param person the person
     * @param plan   the document's plan
     * @throws ApiException as renaming and moving by hand, such as 409 when the document changed meanwhile
     */
    void place(@NotNull final UserEntity person, @NotNull final Planned plan) {
        if (plan.name() == null && !plan.move()) {
            return;
        }
        final DocumentEntity document = this.current(plan);
        this.documents.change(plan.projectId(), plan.documentId(), plan.name(), plan.move(), plan.folderId(),
                document.version(), person);
    }

    /**
     * Moves a planned document the agent created to the trash, as the person; does nothing without such a step.
     *
     * @param person the person
     * @param plan   the document's plan
     * @throws ApiException as deleting by hand, such as 409 when the document changed meanwhile
     */
    void trash(@NotNull final UserEntity person, @NotNull final Planned plan) {
        if (plan.trash()) {
            this.documents.delete(plan.projectId(), plan.documentId(), this.current(plan).version(), person);
        }
    }

    /**
     * Tells who deleted a document that is no longer in its project, as the write that keeps others from being built
     * on it again.
     *
     * @param documentId the document
     * @return the newest deletion, or empty if its activity does not name one
     */
    @NotNull
    Optional<UnitWrite> deletion(@NotNull final UUID documentId) {
        return this.sources.rows(documentId).reversed().stream().filter(row -> row.kind().equals("DELETED"))
                .findFirst().map(row -> new UnitWrite(row.personId(), row.attribution(), row.at(), null, null, false));
    }

    /**
     * Returns the projects of documents no longer in a project, as their activity names them.
     *
     * @param documentIds the documents
     * @return the project per document
     */
    @NotNull
    @Unmodifiable
    Map<UUID, UUID> projects(@NotNull final List<UUID> documentIds) {
        return this.sources.projects(documentIds);
    }

    /**
     * Reads a document a plan acts on, as it is now.
     *
     * @param plan the plan
     * @return the document
     * @throws ApiException with status 409 if it is gone meanwhile
     */
    @NotNull
    private DocumentEntity current(@NotNull final Planned plan) {
        return this.rows.findById(plan.documentId()).orElseThrow(() -> ApiException.conflict(
                ProblemType.VERSION_CONFLICT, "The document " + plan.documentId() + " is gone meanwhile"));
    }

    /**
     * Plans the steps of one document.
     *
     * @param context what the plan reads
     * @return the plan, or {@code null} if the document has no step to show
     */
    @Nullable
    private Planned planOne(@NotNull final Context context) {
        final List<StepSources.Row> agents = context.rows().stream().filter(row -> StepSources.KINDS
                .contains(row.kind()) && row.by(context.connectionId(), context.person().id(), context.since()))
                .toList();
        if (agents.isEmpty()) {
            return null;
        }
        final UUID projectId = context.rows().getFirst().projectId();
        final Optional<DocumentEntity> live = this.rows.findById(context.documentId());
        final Optional<StepSources.Row> created = agents.stream().filter(row -> row.kind().equals("CREATED")
                || row.kind().equals("IMPORTED"))
                .findFirst();
        if (created.isPresent()) {
            if (live.isEmpty()) {
                return null;
            }
            return this.planCreated(context, live.get(), created.get());
        }
        final boolean deleted = agents.stream().anyMatch(row -> row.kind().equals("DELETED"));
        final Builder plan = new Builder(context.documentId(), projectId);
        final State state;
        if (live.isPresent()) {
            state = new State(live.get().name(), live.get().folderId(), live.get(), live.get().folderId());
        } else if (deleted) {
            final State restored = this.planRestore(context, plan);
            if (restored == null) {
                return plan.build(context.rows().getLast().name());
            }
            state = restored;
        } else {
            return null;
        }
        this.planPlace(context, plan, state);
        return plan.steps().isEmpty() ? null : plan.build(state.name());
    }

    /**
     * Plans the step of a document the agent created and that is still in the project.
     *
     * @param context  what the plan reads
     * @param document the document
     * @param created  the agent's creation
     * @return the plan
     */
    @NotNull
    private Planned planCreated(@NotNull final Context context,
                                @NotNull final DocumentEntity document,
                                @NotNull final StepSources.Row created) {
        final Builder plan = new Builder(context.documentId(), document.projectId());
        final Optional<StepSources.Written> other = this.sources.newestOther(context.documentId(),
                context.connectionId(), context.person().id(), created.at());
        if (other.isPresent()) {
            plan.step(DocumentStep.stays(DocumentStep.Kind.CREATED, DocumentStep.Reason.CHANGED_SINCE,
                    name(context.names(), other.get())));
            this.planPlace(context, plan, new State(document.name(), document.folderId(), document,
                    document.folderId()));
            return plan.build(document.name());
        }
        final EffectiveAccess access = this.guard.access(document.projectId(), context.person());
        if (!access.folders().changes(document.folderId())
                || !this.guard.allows(access, DocumentGuard.place(document), Action.DELETE)) {
            plan.step(DocumentStep.stays(DocumentStep.Kind.CREATED, DocumentStep.Reason.NOT_ALLOWED, null));
            return plan.build(document.name());
        }
        plan.step(DocumentStep.undone(DocumentStep.Kind.CREATED, null, null));
        plan.trash = true;
        return plan.build(document.name());
    }

    /**
     * Plans bringing back a document the agent deleted.
     *
     * @param context what the plan reads
     * @param plan    the plan to add to
     * @return the document as it comes back, or {@code null} if it stays in the trash or someone else's deletion
     *         holds it
     */
    @Nullable
    private State planRestore(@NotNull final Context context, @NotNull final Builder plan) {
        final List<StepSources.Trashed> trashed = this.sources.trashed(context.documentId());
        if (trashed.isEmpty()) {
            plan.step(DocumentStep.stays(DocumentStep.Kind.DELETED, DocumentStep.Reason.TRASH_EMPTIED, null));
            return null;
        }
        final StepSources.Trashed newest = trashed.getFirst();
        if (!context.connectionId().equals(newest.attribution().connectionId())
                || !context.person().id().equals(newest.personId())) {
            return null;
        }
        final Instant now = this.clock.instant();
        if (!newest.mode().equals(ENTRIES)
                || !newest.deletedAt().isAfter(now.minus(FolderService.UNDO_WINDOW))) {
            plan.step(DocumentStep.stays(DocumentStep.Kind.DELETED, DocumentStep.Reason.TRASH_EMPTIED, null));
            return null;
        }
        // A document that lay in a folder the same deletion keeps comes back into that folder, which comes back
        // below the first folder that the deletion does not keep; rights are those of that place.
        final Map<UUID, Optional<UUID>> kept = newest.folderId() == null
                || context.folders().containsKey(newest.folderId()) ? Map.of()
                : this.sources.keptFolders(newest.deletionId());
        final boolean inKept = newest.folderId() != null && kept.containsKey(newest.folderId());
        final UUID outside = FolderTrash.outside(kept, newest.folderId());
        final UUID rights = outside != null && context.folders().containsKey(outside) ? outside : null;
        final FolderLens lens = this.guard.access(newest.projectId(), context.person()).folders();
        if (!lens.changes(rights)) {
            plan.step(DocumentStep.stays(DocumentStep.Kind.DELETED, DocumentStep.Reason.NOT_ALLOWED, null));
            return null;
        }
        plan.step(DocumentStep.undone(DocumentStep.Kind.DELETED, null, null));
        plan.restore = newest.deletionId();
        return new State(newest.name(), inKept ? newest.folderId() : rights, null, rights);
    }

    /**
     * Plans giving back the name and the folder the agent changed.
     *
     * @param context what the plan reads
     * @param plan    the plan to add to
     * @param state   the document as it is, or as it comes back from the trash
     */
    private void planPlace(@NotNull final Context context, @NotNull final Builder plan, @NotNull final State state) {
        final Back name = this.back(context, "RENAMED", state.name(), StepSources.Row::previousName,
                StepSources.Row::name);
        final Back folder = this.back(context, "MOVED", state.folderId(), StepSources.Row::fromFolder,
                StepSources.Row::toFolder);
        DocumentStep renamed = name.stays(DocumentStep.Kind.RENAMED, DocumentStep.Reason.RENAMED_SINCE,
                context.names());
        DocumentStep moved = folder.stays(DocumentStep.Kind.MOVED, DocumentStep.Reason.MOVED_SINCE, context.names());
        final boolean rename = name.goes() && renamed == null;
        boolean move = folder.goes() && moved == null;
        final UUID target = move ? (UUID) folder.value() : state.folderId();
        if (move && target != null && !context.folders().containsKey(target)) {
            moved = DocumentStep.stays(DocumentStep.Kind.MOVED, DocumentStep.Reason.FOLDER_GONE, null);
            move = false;
        }
        final String targetName = rename ? (String) Objects.requireNonNull(name.value()) : state.name();
        if (rename || move) {
            final DocumentStep.Reason refused = this.refusal(context, plan.projectId(), state, move ? target
                    : state.folderId(), move, targetName, plan.restore);
            if (refused != null) {
                renamed = rename ? DocumentStep.stays(DocumentStep.Kind.RENAMED, refused, null) : renamed;
                moved = move ? DocumentStep.stays(DocumentStep.Kind.MOVED, refused, null) : moved;
            } else {
                if (rename) {
                    renamed = DocumentStep.undone(DocumentStep.Kind.RENAMED, targetName, null);
                    plan.name = targetName;
                }
                if (move) {
                    moved = DocumentStep.movedBack(path(context.folders(), target), target);
                    plan.move = true;
                    plan.folderId = target;
                }
            }
        }
        if (renamed != null) {
            plan.step(renamed);
        }
        if (moved != null) {
            plan.step(moved);
        }
    }

    /**
     * Finds what a name or a folder goes back to.
     *
     * @param context what the plan reads
     * @param kind    {@code RENAMED} or {@code MOVED}
     * @param current the document's name or folder now
     * @param before  reads the value before a row
     * @param after   reads the value after a row
     * @return what goes back
     */
    @NotNull
    private Back back(@NotNull final Context context,
                      @NotNull final String kind,
                      @Nullable final Object current,
                      @NotNull final Function<StepSources.Row, Object> before,
                      @NotNull final Function<StepSources.Row, Object> after) {
        final List<StepSources.Row> changes = context.rows().stream().filter(row -> row.kind().equals(kind)).toList();
        final UUID connectionId = context.connectionId();
        final UUID personId = context.person().id();
        if (changes.stream().noneMatch(row -> row.by(connectionId, personId, context.since()))) {
            return Back.NONE;
        }
        final StepSources.Row newest = changes.getLast();
        if (!newest.by(connectionId, personId, context.since())) {
            // Someone changed it after the agent; unless it is back already, it stays.
            final StepSources.Row agentsFirst = changes.stream().filter(row -> row.by(connectionId, personId,
                    context.since())).findFirst().orElseThrow();
            return Objects.equals(before.apply(agentsFirst), current) ? Back.NONE
                    : new Back(Boolean.FALSE, null, newest.written());
        }
        int first = changes.size() - 1;
        while (first > 0 && changes.get(first - 1).by(connectionId, personId, context.since())) {
            first--;
        }
        final Object value = before.apply(changes.get(first));
        if (Objects.equals(value, current) || !Objects.equals(after.apply(newest), current)) {
            return Back.NONE;
        }
        return new Back(Boolean.TRUE, value, null);
    }

    /**
     * Tells why a name or folder cannot go back, if it cannot.
     *
     * @param context   what the plan reads
     * @param projectId the project
     * @param state     the document as it is or comes back
     * @param target    the folder it ends up in
     * @param move      whether it moves
     * @param name      the name it ends up with
     * @param restore   the deletion it comes back from, or {@code null} if it is in the project
     * @return the reason, or {@code null} if it can
     */
    @Nullable
    private DocumentStep.Reason refusal(@NotNull final Context context,
                                        @NotNull final UUID projectId,
                                        @NotNull final State state,
                                        @Nullable final UUID target,
                                        final boolean move,
                                        @NotNull final String name,
                                        @Nullable final UUID restore) {
        final EffectiveAccess access = this.guard.access(projectId, context.person());
        final FolderLens lens = access.folders();
        // A folder that comes back from the trash with the document is not in the tree while the plan is made: its
        // rights are those of the place it comes back below, and its names are those of what comes back with it.
        final boolean comesBack = state.document() == null && !move
                && !Objects.equals(state.folderId(), state.rightsAt());
        if (!lens.changes(state.rightsAt()) || !lens.changes(comesBack ? state.rightsAt() : target)) {
            return DocumentStep.Reason.NOT_ALLOWED;
        }
        if (comesBack) {
            final UUID folder = Objects.requireNonNull(state.folderId(), "folderId");
            final UUID deletion = Objects.requireNonNull(restore, "restore");
            final String key = EntryNames.key(name);
            return this.trash.holdsName(deletion, folder, key, context.documentId())
                    || this.trash.foldersNamed(deletion, folder, key).stream()
                    .anyMatch(copy -> lens.sawTrashed(copy.viewRestricted(), copy.viewers()))
                    ? DocumentStep.Reason.NAME_TAKEN : null;
        }
        try {
            if (move) {
                this.folders.requireNotWidening(lens, state.rightsAt(), target);
            }
            if (state.document() != null) {
                final DocumentEntity document = state.document();
                if (!this.guard.allows(access, DocumentGuard.place(document), Action.CHANGE)
                        || (move && !this.guard.allows(access, DocumentGuard.place(projectId, document.id(),
                        document.moduleId(), document.typeName(), target), Action.CHANGE))) {
                    return DocumentStep.Reason.NOT_ALLOWED;
                }
            }
            this.folders.requireFree(lens, target, name, context.documentId());
        } catch (final ApiException refused) {
            return refused.type() == ProblemType.NAME_TAKEN ? DocumentStep.Reason.NAME_TAKEN
                    : DocumentStep.Reason.NOT_ALLOWED;
        }
        return null;
    }

    /**
     * Names who wrote something.
     *
     * @param names   names the writers
     * @param written the write
     * @return who
     */
    @NotNull
    private static ChangedBy name(@NotNull final ChangedByLookup.Names names,
                                  @NotNull final StepSources.Written written) {
        return names.of(written.personId(), written.attribution(), written.at());
    }

    /**
     * Writes a folder's path of names.
     *
     * @param folders  the project's folders
     * @param folderId the folder, or {@code null} for the top
     * @return the names from the top down joined by {@code /}; empty for the top
     */
    @NotNull
    static String path(@NotNull final Map<UUID, StepSources.Folder> folders, @Nullable final UUID folderId) {
        final List<String> names = new ArrayList<>();
        final Set<UUID> seen = new HashSet<>();
        UUID current = folderId;
        while (current != null && seen.add(current)) {
            final StepSources.Folder folder = folders.get(current);
            if (folder == null) {
                break;
            }
            names.addFirst(folder.name());
            current = folder.parentId();
        }
        return String.join("/", names);
    }

    /**
     * What a plan of one document reads.
     *
     * @param person       the person who undoes
     * @param connectionId the agent's connection
     * @param since        the start of the window
     * @param documentId   the document
     * @param rows         the document's activity, oldest first
     * @param names        names the writers
     * @param folders      the project's folders
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Context(@NotNull UserEntity person,
                           @NotNull UUID connectionId,
                           @NotNull Instant since,
                           @NotNull UUID documentId,
                           @NotNull List<StepSources.Row> rows,
                           @NotNull ChangedByLookup.Names names,
                           @NotNull Map<UUID, StepSources.Folder> folders) {
    }

    /**
     * A document's name and folder as they are, or as they come back from the trash.
     *
     * @param name     the name
     * @param folderId the folder, {@code null} for the top
     * @param document the document while it is in the project, {@code null} while it comes back from the trash
     * @param rightsAt the folder in the project's tree whose rights apply, {@code null} for the top: the folder
     *                 itself, or for a folder that comes back from the trash with it, the folder it comes back below
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record State(@NotNull String name,
                         @Nullable UUID folderId,
                         @Nullable DocumentEntity document,
                         @Nullable UUID rightsAt) {
    }

    /**
     * What a name or folder goes back to.
     *
     * @param undone  {@code TRUE} if it goes back, {@code FALSE} if it stays because someone changed it since,
     *                {@code null} if there is nothing to show
     * @param value   the value it goes back to
     * @param by      who changed it since, when it stays
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Back(@Nullable Boolean undone, @Nullable Object value, @Nullable StepSources.Written by) {

        /**
         * Nothing to show.
         */
        static final Back NONE = new Back(null, null, null);

        /**
         * Tells whether it goes back.
         *
         * @return {@code true} if it goes back to {@link #value()}
         */
        boolean goes() {
            return Boolean.TRUE.equals(this.undone);
        }

        /**
         * Returns the step that stays because someone changed it since.
         *
         * @param kind   the step's kind
         * @param reason the reason
         * @param names  names the writers
         * @return the step, or {@code null} unless it stays
         */
        @Nullable
        DocumentStep stays(@NotNull final DocumentStep.Kind kind,
                           @NotNull final DocumentStep.Reason reason,
                           @NotNull final ChangedByLookup.Names names) {
            return Boolean.FALSE.equals(this.undone) ? DocumentStep.stays(kind, reason,
                    name(names, Objects.requireNonNull(this.by, "by"))) : null;
        }
    }

    /**
     * Collects the plan of one document.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Builder {

        /**
         * The document.
         */
        @NotNull
        private final UUID documentId;

        /**
         * Its project.
         */
        @NotNull
        private final UUID projectId;

        /**
         * The steps.
         */
        @NotNull
        private final List<DocumentStep> steps = new ArrayList<>();

        /**
         * The deletion to bring back, or {@code null}.
         */
        @Nullable
        private UUID restore;

        /**
         * The name to give back, or {@code null}.
         */
        @Nullable
        private String name;

        /**
         * Whether to move it.
         */
        private boolean move;

        /**
         * The folder to move it to, {@code null} for the top.
         */
        @Nullable
        private UUID folderId;

        /**
         * Whether to move it to the trash.
         */
        private boolean trash;

        /**
         * Starts the plan.
         *
         * @param documentId the document
         * @param projectId  its project
         */
        Builder(@NotNull final UUID documentId, @NotNull final UUID projectId) {
            this.documentId = documentId;
            this.projectId = projectId;
        }

        /**
         * Returns the project.
         *
         * @return the project
         */
        @NotNull
        UUID projectId() {
            return this.projectId;
        }

        /**
         * Returns the steps so far.
         *
         * @return the steps
         */
        @NotNull
        List<DocumentStep> steps() {
            return this.steps;
        }

        /**
         * Adds a step.
         *
         * @param step the step
         */
        void step(@NotNull final DocumentStep step) {
            this.steps.add(step);
        }

        /**
         * Finishes the plan.
         *
         * @param shownName the document's name as the preview shows it
         * @return the plan
         */
        @NotNull
        Planned build(@NotNull final String shownName) {
            return new Planned(this.documentId, this.projectId, shownName, this.steps, this.restore, this.name,
                    this.move, this.folderId, this.trash);
        }
    }

    /**
     * The plan of one document.
     *
     * @param documentId the document
     * @param projectId  its project
     * @param shownName  its name as the preview shows it
     * @param steps      what the undo does and leaves
     * @param restore    the deletion to bring back first, or {@code null}
     * @param name       the name to give back, or {@code null}
     * @param move       whether to move it back
     * @param folderId   the folder to move it to, {@code null} for the top
     * @param trash      whether to move it to the trash
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Planned(@NotNull UUID documentId,
                   @NotNull UUID projectId,
                   @NotNull String shownName,
                   @NotNull @Unmodifiable List<DocumentStep> steps,
                   @Nullable UUID restore,
                   @Nullable String name,
                   boolean move,
                   @Nullable UUID folderId,
                   boolean trash) {

        /**
         * Copies the steps.
         */
        @SuppressWarnings("RequireJavadocComplete")
        Planned {
            steps = List.copyOf(steps);
        }

        /**
         * Adds the plan to the text a token is made of.
         *
         * @param text the text
         */
        void describe(@NotNull final StringBuilder text) {
            text.append("steps ").append(this.documentId).append(' ').append(this.restore).append(' ')
                    .append(this.name).append(' ').append(this.move).append(' ').append(this.folderId).append(' ')
                    .append(this.trash).append('\n');
            for (final DocumentStep step : this.steps) {
                text.append(step.kind()).append(' ').append(step.undone()).append(' ').append(step.reason())
                        .append(' ').append(step.by() == null ? null : step.by().personId()).append(' ')
                        .append(step.by() == null ? null : step.by().at()).append('\n');
            }
        }
    }
}
