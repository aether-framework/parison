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

package de.splatgames.parison.server.content.document.release;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.write.OwnerFollower;
import de.splatgames.parison.module.api.document.write.Released;
import de.splatgames.parison.module.api.document.write.RowCopy;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.server.common.change.DocumentsChanged;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.patch.JsonPaths;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.release.persistence.ReleasedDocumentStore;
import de.splatgames.parison.server.content.document.service.DocumentRewriter;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.content.reference.dto.ReferenceViews;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import de.splatgames.parison.server.content.reference.service.ReferenceIndex;
import de.splatgames.parison.server.content.reference.service.ReferenceRebuild;
import de.splatgames.parison.server.content.reference.service.ReferenceService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import tools.jackson.databind.JsonNode;

/**
 * Keeps documents whole when others they are built on are deleted.
 *
 * <h2>Deleting</h2>
 * Every path that moves documents to the trash calls {@link #require} before it changes anything. A document that a
 * document outside the deletion is built on, by a reference its type {@linkplain
 * de.splatgames.parison.module.api.document.DocumentSpec#heldBy declared}, refuses the deletion with
 * {@link ProblemType#DOCUMENT_IN_USE} and the names of the documents built on it. Only a person who confirms every
 * one of those names goes on; somebody who came to be built on it in the meantime refuses again, with the new name.
 * Documents the person does not see are never named or counted, and cannot be confirmed, so they refuse it; so does a
 * document the person may not change. {@link #release} then lets each confirmed document take over what it was given,
 * through its type's rule, in the transaction of the deletion.
 *
 * <h2>Undoing</h2>
 * {@link #undo} takes those changes back, place by place, where nobody changed them since; what somebody changed
 * stays. A document that was built on something else in the meantime keeps everything as it is.
 *
 * <h2>Coming back</h2>
 * A document in the trash holds nothing. When it comes back and what it was built on is in the trash by then,
 * {@link #returned} lets it take over from there, so it comes back whole.
 *
 * <p>The deletion locks the held documents before it reads the index, and a save locks the documents its new holding
 * references point at, so neither misses the other. The component is thread-safe; its methods run in the caller's
 * transaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class HeldDocuments {

    /**
     * The member {@code reason} of the refusal of a save that builds a document on a deleted one.
     */
    public static final String BUILT_ON_DELETED = "built-on-deleted";

    /**
     * Logs the failures of modules.
     */
    private static final Logger LOG = LoggerFactory.getLogger(HeldDocuments.class);

    /**
     * How long a client waits before it tries a deletion again while the start-up rebuild of the index runs.
     */
    private static final Duration RETRY_DURING_REBUILD = Duration.ofSeconds(5);

    /**
     * How many names a refusal's sentence lists per document; the member lists all.
     */
    private static final int NAMED = 20;

    /**
     * Stores documents.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Reads the index of references.
     */
    @NotNull
    private final ReferenceStore references;

    /**
     * Finds the definitions of types.
     */
    @NotNull
    private final ReferenceIndex index;

    /**
     * Tells which projects the start-up rebuild of the index has not finished yet.
     */
    @NotNull
    private final ReferenceRebuild rebuild;

    /**
     * Decides what a person may see and change.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Reads and stores the documents that stay.
     */
    @NotNull
    private final DocumentRewriter rewriter;

    /**
     * Keeps what deletions changed in documents that stayed.
     */
    @NotNull
    private final ReleasedDocumentStore store;

    /**
     * Tells open editors that documents changed.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * Creates the component.
     *
     * @param documents  stores documents
     * @param registry   the installed modules
     * @param references reads the index of references
     * @param index      finds the definitions of types
     * @param rebuild    tells which projects the start-up rebuild of the index has not finished yet
     * @param guard      decides what a person may see and change
     * @param rewriter   reads and stores the documents that stay
     * @param store      keeps what deletions changed in documents that stayed
     * @param events     tells open editors that documents changed
     * @throws NullPointerException if an argument is {@code null}
     */
    public HeldDocuments(@NotNull final DocumentRepository documents,
                         @NotNull final ModuleRegistry registry,
                         @NotNull final ReferenceStore references,
                         @NotNull final ReferenceIndex index,
                         @NotNull final ReferenceRebuild rebuild,
                         @NotNull final DocumentGuard guard,
                         @NotNull final DocumentRewriter rewriter,
                         @NotNull final ReleasedDocumentStore store,
                         @NotNull final ApplicationEventPublisher events) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.references = Objects.requireNonNull(references, "references");
        this.index = Objects.requireNonNull(index, "index");
        this.rebuild = Objects.requireNonNull(rebuild, "rebuild");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.rewriter = Objects.requireNonNull(rewriter, "rewriter");
        this.store = Objects.requireNonNull(store, "store");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Refuses to delete documents that others are built on, unless the person confirmed each of those.
     *
     * @param lens      the lens of the person deleting
     * @param user      the person deleting
     * @param leaving   the documents the deletion takes
     * @param confirmed the documents the person was shown and decided about, or {@code null} if they decided nothing
     * @return what to let go of the leaving documents, for {@link #release}
     * @throws ApiException with status 409 {@link ProblemType#DOCUMENT_IN_USE} and the member {@code documents} if a
     *                      document outside the deletion is built on one of them and was not confirmed, is not seen by
     *                      the person or may not be changed by them; 503 while the index is still being built
     */
    @NotNull
    public Release require(@NotNull final FolderLens lens,
                           @NotNull final UserEntity user,
                           @NotNull final Collection<DocumentEntity> leaving,
                           @Nullable final Collection<UUID> confirmed) {
        final UUID projectId = lens.projectId();
        final Map<UUID, DocumentEntity> held = new TreeMap<>();
        final Set<ReferenceKind> kinds = new HashSet<>();
        for (final DocumentEntity document : leaving) {
            final List<ReferenceKind> holding = this.index.definition(document.moduleId(), document.typeName())
                    .map(DocumentDefinition::heldBy).orElse(List.of());
            if (!holding.isEmpty()) {
                held.put(document.id(), document);
                kinds.addAll(holding);
            }
        }
        if (held.isEmpty()) {
            return new Release(projectId, List.of(), List.of());
        }
        if (this.rebuild.pending(projectId)) {
            throw ApiException.unavailable("The server is still finding which documents of this project are built on "
                    + "others; try again in a moment", RETRY_DURING_REBUILD);
        }
        this.references.lockDocuments(projectId, held.keySet());
        final Set<UUID> gone = ReferenceService.idsOf(leaving);
        final Set<UUID> together = DeletedTogether.current();
        final Set<UUID> awaited = new TreeSet<>();
        final Map<UUID, List<ReferenceStore.Use>> byHeld = new TreeMap<>();
        final Set<UUID> users = new TreeSet<>();
        for (final ReferenceKind kind : kinds) {
            for (final ReferenceStore.Use use : this.references.uses(projectId, kind.id())) {
                final UUID target = idOf(use.target());
                if (target != null && held.containsKey(target) && !gone.contains(use.documentId())
                        && this.holds(held.get(target), kind)) {
                    if (together.contains(use.documentId())) {
                        awaited.add(use.documentId());
                        continue;
                    }
                    byHeld.computeIfAbsent(target, key -> new ArrayList<>()).add(use);
                    users.add(use.documentId());
                }
            }
        }
        if (!awaited.isEmpty()) {
            this.requireDeletedByCommit(awaited);
        }
        if (users.isEmpty()) {
            return new Release(projectId, List.of(), List.of());
        }
        this.references.lockDocuments(projectId, users);
        this.requireConfirmed(lens, user, held, byHeld, confirmed);
        return new Release(projectId, users.stream().filter(id -> byHeld.values().stream().flatMap(List::stream)
                .filter(use -> use.documentId().equals(id)).findFirst()
                .filter(use -> this.lettingGo(use.moduleId(), use.typeName())).isPresent()).toList(),
                List.copyOf(leaving));
    }

    /**
     * Refuses to commit the current transaction while one of some documents is still there.
     *
     * @param awaited the documents a later step of the same action deletes
     */
    private void requireDeletedByCommit(@NotNull final Set<UUID> awaited) {
        TransactionSynchronizationManager.registerSynchronization(new Awaited(this.documents, awaited));
    }

    /**
     * Refuses a save that builds a document on one that was moved to the trash in the meantime, as by somebody who had
     * the document open when that happened; storing it would lose what the person expects it to be given.
     *
     * <p>A document that is gone for good is not refused, so an older version of a document can still be brought back.
     *
     * @param projectId the project
     * @param missing   the documents the save newly builds on that the project does not have
     * @throws ApiException with status 422 if one of them is in the trash; the client keeps the person's change
     */
    public void requireNotDeleted(@NotNull final UUID projectId, @NotNull final Collection<UUID> missing) {
        if (missing.stream().anyMatch(id -> this.store.trashed(projectId, id).isPresent())) {
            throw ApiException.invalid("This is now built on a document that was deleted in the meantime, so it was "
                    + "not saved; your change is still here. Choose another one, or undo that deletion and save again")
                    .with("reason", BUILT_ON_DELETED);
        }
    }

    /**
     * Words for a person why a document cannot be deleted without a decision, naming what they see.
     *
     * @param document the document
     * @param user     the person, who may see the document
     * @return the sentence, or empty if nothing is built on it
     */
    @NotNull
    public Optional<String> refusal(@NotNull final DocumentEntity document, @NotNull final UserEntity user) {
        try {
            this.require(this.guard.access(document.projectId(), user).folders(), user, List.of(document), null);
            return Optional.empty();
        } catch (final ApiException refused) {
            if (refused.type() != ProblemType.DOCUMENT_IN_USE) {
                throw refused;
            }
            return Optional.ofNullable(refused.getMessage());
        }
    }

    /**
     * Refuses a deletion unless everything built on it is seen, changeable and confirmed.
     *
     * @param lens      the person's lens
     * @param user      the person
     * @param held      the documents the deletion takes that can be held
     * @param byHeld    the uses that hold them, by document
     * @param confirmed the documents the person decided about, or {@code null}
     */
    private void requireConfirmed(@NotNull final FolderLens lens,
                                  @NotNull final UserEntity user,
                                  @NotNull final Map<UUID, DocumentEntity> held,
                                  @NotNull final Map<UUID, List<ReferenceStore.Use>> byHeld,
                                  @Nullable final Collection<UUID> confirmed) {
        final EffectiveAccess access = this.guard.access(lens.projectId(), user);
        final List<ReferenceViews.Held> views = new ArrayList<>();
        final List<String> sentences = new ArrayList<>();
        final Set<UUID> seen = new HashSet<>();
        final Set<String> locked = new TreeSet<>();
        boolean others = false;
        for (final Map.Entry<UUID, List<ReferenceStore.Use>> entry : byHeld.entrySet()) {
            final DocumentEntity document = held.get(entry.getKey());
            final List<ReferenceViews.Holder> holders = new ArrayList<>();
            final List<ReferenceViews.User> visible = ReferenceService.visibleUsers(lens, access, entry.getValue());
            for (final ReferenceViews.User holder : visible) {
                final ReferenceViews.Outcome outcome = this.outcome(lens, access, holder);
                if (outcome == ReferenceViews.Outcome.LOCKED) {
                    locked.add("\"" + holder.name() + "\"");
                }
                seen.add(holder.id());
                holders.add(new ReferenceViews.Holder(holder, outcome));
            }
            final boolean hidden = entry.getValue().stream().map(ReferenceStore.Use::documentId).distinct().count()
                    > visible.size();
            others |= hidden;
            views.add(new ReferenceViews.Held(document.id(), document.name(), document.moduleId(),
                    document.typeName(), holders, hidden));
            sentences.add("\"" + document.name() + "\" (" + spoken(visible, hidden) + ")");
        }
        if (!others && locked.isEmpty() && confirmed != null && confirmed.containsAll(seen)) {
            return;
        }
        final String reason = others ? "some of them you cannot see, so ask an administrator of the project to delete "
                + "it" : !locked.isEmpty() ? "you may not change " + String.join(", ", locked) + ", so ask someone who "
                + "may" : "give them what they need first, or let a person delete it in the explorer, who is asked "
                + "what becomes of each of them";
        throw ApiException.conflict(ProblemType.DOCUMENT_IN_USE, "Other documents are built on "
                + String.join(", ", sentences) + " and would lose what they get from it; " + reason)
                .with("documents", List.copyOf(views));
    }

    /**
     * Names the documents built on one, for a sentence.
     *
     * @param visible the documents the person sees
     * @param hidden  whether there are others
     * @return the names
     */
    @NotNull
    private static String spoken(@NotNull final List<ReferenceViews.User> visible, final boolean hidden) {
        final List<String> names = new ArrayList<>(visible.stream().limit(NAMED).map(ReferenceViews.User::name)
                .toList());
        if (visible.size() > NAMED) {
            names.add((visible.size() - NAMED) + " more");
        }
        if (hidden) {
            names.add(names.isEmpty() ? "documents you cannot see" : "other documents");
        }
        return String.join(", ", names);
    }

    /**
     * Tells what a deletion would do to a document built on what it takes.
     *
     * @param lens   the person's lens
     * @param access the person's access
     * @param holder the document
     * @return what becomes of it
     */
    @NotNull
    private ReferenceViews.Outcome outcome(@NotNull final FolderLens lens,
                                           @NotNull final EffectiveAccess access,
                                           @NotNull final ReferenceViews.User holder) {
        if (!this.lettingGo(holder.module(), holder.type())) {
            return ReferenceViews.Outcome.LOSES;
        }
        return lens.changes(holder.folder()) && this.guard.allows(access, DocumentGuard.place(lens.projectId(),
                holder.id(), holder.module(), holder.type(), holder.folder()), Action.CHANGE)
                ? ReferenceViews.Outcome.KEEPS : ReferenceViews.Outcome.LOCKED;
    }

    /**
     * Lets the documents that stay take over what the leaving ones gave them, before those go to the trash.
     *
     * @param release  what {@link #require} returned
     * @param deletion the deletion, already recorded
     * @param user     the person deleting
     * @throws ApiException with status 409 if a document cannot take over what it was given; nothing may be deleted
     *                      then
     */
    public void release(@NotNull final Release release, @NotNull final UUID deletion, @NotNull final UserEntity user) {
        if (release.staying().isEmpty()) {
            return;
        }
        final Map<UUID, DocumentEntity> leaving = release.leaving().stream().collect(Collectors.toMap(
                DocumentEntity::id, document -> document));
        final LeavingView view = this.view(id -> Optional.ofNullable(leaving.get(id)).map(document ->
                new ReleasedDocumentStore.Trashed(deletion, document.moduleId(), document.typeName(),
                        document.dataVersion(), document.content())));
        final List<Rewrite> rewrites;
        try {
            rewrites = this.takeOver(release.projectId(), this.documents.findAllById(release.staying()), view);
        } catch (final TextsDeleted exception) {
            throw ApiException.conflict(ProblemType.DOCUMENT_IN_USE, "What others get from this includes texts whose "
                    + "document was deleted, so they cannot be kept and nothing was deleted now; undo the deletion of "
                    + "that document first, or give the others texts of their own").with("documents", List.of())
                    .with("reason", "texts-in-trash");
        } catch (final ConcurrencyFailureException busy) {
            throw busy;
        } catch (final RuntimeException exception) {
            LOG.warn("The documents {} cannot go on without {}; nothing is deleted", release.staying(),
                    leaving.keySet(), exception);
            throw ApiException.conflict(ProblemType.DOCUMENT_IN_USE, "The documents built on this could not take over "
                    + "what they get from it, so nothing was deleted; the log of the server says why")
                    .with("documents", List.of()).with("reason", "cannot-take-over");
        }
        this.store(rewrites, deletion, user);
    }

    /**
     * Lets documents that came back from the trash take over what they were given by documents that are in the trash
     * themselves by now.
     *
     * <p>A document whose rule fails comes back as it was, with a reference to something missing.
     *
     * @param projectId the project
     * @param restored  the documents that came back
     * @param user      the person who undid the deletion
     * @return how many of them keep what they were given without what gave it
     */
    public int returned(@NotNull final UUID projectId,
                        @NotNull final Collection<UUID> restored,
                        @NotNull final UserEntity user) {
        final Set<String> holding = this.index.holdingKinds();
        if (holding.isEmpty()) {
            return 0;
        }
        final LeavingView view = this.view(id -> this.documents.existsById(id) ? Optional.empty()
                : this.store.trashed(projectId, id));
        int changed = 0;
        for (final UUID id : new TreeSet<>(restored)) {
            final Set<UUID> deletions = new HashSet<>();
            for (final ReferenceStore.Row row : this.references.ofContent(id)) {
                if (holding.contains(row.kind())) {
                    view.find(ReferenceKind.documentOf(row.target())).ifPresent(gone -> deletions.add(
                            gone.deletion()));
                }
            }
            final DocumentEntity document = deletions.isEmpty() ? null : this.documents.findById(id).orElse(null);
            if (document == null || !this.lettingGo(document.moduleId(), document.typeName())) {
                continue;
            }
            final List<Rewrite> rewrites;
            try {
                rewrites = this.takeOver(projectId, List.of(document), view);
            } catch (final RuntimeException exception) {
                LOG.warn("Document {} came back without what it is built on and cannot go on without it", id,
                        exception);
                continue;
            }
            // Only one deletion can take the change back; with several, the document keeps what it took over.
            this.store(rewrites, deletions.size() == 1 ? deletions.iterator().next() : null, user);
            changed += rewrites.isEmpty() ? 0 : 1;
        }
        return changed;
    }

    /**
     * Takes back what a deletion changed in documents that stayed, after its documents came back.
     *
     * @param projectId the project
     * @param deletion  the deletion being undone, still recorded
     * @param restored  the documents that came back
     * @param user      the person undoing it
     */
    public void undo(@NotNull final UUID projectId,
                     @NotNull final UUID deletion,
                     @NotNull final Collection<UUID> restored,
                     @NotNull final UserEntity user) {
        final List<ReleasedDocumentStore.Released> released = this.store.of(deletion);
        if (released.isEmpty()) {
            return;
        }
        this.references.lockDocuments(projectId, released.stream().map(ReleasedDocumentStore.Released::documentId)
                .toList());
        final Set<String> back = restored.stream().map(UUID::toString).collect(Collectors.toSet());
        final Set<String> edited = new HashSet<>();
        for (final ReleasedDocumentStore.Released rows : released) {
            final Opened opened = rows.keepsRows() ? this.open(rows) : null;
            if (opened != null) {
                rows.changes().stream().filter(change -> change.before() == null).filter(change -> {
                    final JsonNode current = JsonPaths.valueAt(opened.content(), change.path());
                    return current != null && !JsonPaths.same(current, change.after());
                }).forEach(change -> edited.add(change.path().segments().getLast().name()));
            }
        }
        final List<UUID> changed = new ArrayList<>();
        for (final boolean rows : new boolean[] {false, true}) {
            for (final ReleasedDocumentStore.Released document : released) {
                if (document.keepsRows() == rows && this.revert(document, back, edited, user)) {
                    changed.add(document.documentId());
                }
            }
        }
        if (!changed.isEmpty()) {
            this.events.publishEvent(new DocumentsChanged(List.copyOf(changed), null));
        }
    }

    /**
     * Takes back what a deletion changed in one document, where nobody changed it since.
     *
     * @param released the document and its changes
     * @param back     the ids of the documents that came back
     * @param edited   the ids of copied rows somebody edited, which stay together with the references to them
     * @param user     the person undoing the deletion
     * @return whether the document changed
     */
    private boolean revert(@NotNull final ReleasedDocumentStore.Released released,
                           @NotNull final Set<String> back,
                           @NotNull final Set<String> edited,
                           @NotNull final UserEntity user) {
        final Opened opened = this.open(released);
        if (opened == null) {
            return false;
        }
        final Predicate<ContentDelta.Change> untouched = change -> JsonPaths.same(JsonPaths.valueAt(opened.content(),
                change.path()), change.after());
        if (!released.keepsRows() && released.changes().stream().anyMatch(change -> names(change.before(), back)
                && !untouched.test(change))) {
            return false;
        }
        final JsonNode next = opened.content().deepCopy();
        for (final ContentDelta.Change change : released.changes()) {
            if (untouched.test(change) && !change.path().isRoot() && !(released.keepsRows()
                    ? change.before() == null && this.references.refersToElement(opened.document().projectId(),
                            opened.document().id(), change.path().segments().getLast().name())
                    : names(change.after(), edited))) {
                JsonPaths.write(next, change.path(), change.before());
            }
        }
        if (JsonPaths.same(next, opened.content())) {
            return false;
        }
        try {
            final JsonNode after = this.canonical(opened.definition(), next);
            this.rewriter.store(opened.document(), opened.definition(), opened.content(), after, user);
            return true;
        } catch (final IllegalStateException exception) {
            LOG.warn("Document {} keeps what it took over, since it was changed in between and would not be valid "
                    + "without it", released.documentId(), exception);
            return false;
        }
    }

    /**
     * Decodes content and encodes it again, so only valid content is stored, in the codec's form.
     *
     * @param <T>        the content type
     * @param definition the type's definition
     * @param content    the content
     * @return the content as the codec writes it
     * @throws IllegalStateException if the content is not valid
     */
    @NotNull
    private <T> JsonNode canonical(@NotNull final DocumentDefinition<T> definition, @NotNull final JsonNode content) {
        return this.rewriter.encode(definition, this.rewriter.decode(definition, content));
    }

    /**
     * Opens a document a deletion changed.
     *
     * @param released the document and its changes
     * @return the document, or {@code null} if it is gone, or its module changed its data version since
     */
    @Nullable
    private Opened open(@NotNull final ReleasedDocumentStore.Released released) {
        final DocumentEntity document = this.documents.findById(released.documentId()).orElse(null);
        final DocumentDefinition<?> definition = document == null ? null
                : this.index.definition(document.moduleId(), document.typeName()).orElse(null);
        if (document == null || definition == null
                || definition.currentVersion().getVersion() != released.dataVersion()
                || document.dataVersion() > released.dataVersion()) {
            return null;
        }
        return new Opened(document, definition, this.rewriter.current(definition, document.content(),
                document.dataVersion()));
    }

    /**
     * Tells whether a value holds one of some ids, alone or as the document of a target.
     *
     * @param value the value, or {@code null} for none
     * @param ids   the ids
     * @return {@code true} if a text in it is or names one of them
     */
    private static boolean names(@Nullable final JsonNode value, @NotNull final Set<String> ids) {
        if (value == null || ids.isEmpty()) {
            return false;
        }
        if (value.isString()) {
            return ids.contains(value.stringValue()) || ids.contains(ReferenceKind.documentOf(value.stringValue()));
        }
        for (final JsonNode child : value) {
            if (names(child, ids)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Computes the contents of documents without the leaving ones, and of the documents that copy rows for them.
     * Nothing is stored.
     *
     * @param projectId the project
     * @param staying   the documents that stay
     * @param view      the leaving documents
     * @return the new contents, those of the staying documents first; empty if nothing changes
     * @throws TextsDeleted          if the document that holds the texts to copy is in the trash
     * @throws IllegalStateException if a rule or a codec fails, or a row cannot be copied
     */
    @NotNull
    private List<Rewrite> takeOver(@NotNull final UUID projectId,
                                   @NotNull final Collection<DocumentEntity> staying,
                                   @NotNull final LeavingView view) {
        final List<Rewrite> rewrites = new ArrayList<>();
        final Map<String, List<RowCopy>> copies = new TreeMap<>();
        for (final DocumentEntity document : staying) {
            final DocumentDefinition<?> definition = this.index.definition(document.moduleId(), document.typeName())
                    .orElseThrow();
            this.letGo(document, definition, view, copies).ifPresent(rewrites::add);
        }
        for (final Map.Entry<String, List<RowCopy>> entry : copies.entrySet()) {
            final UUID holderId = idOf(entry.getKey());
            final DocumentEntity holder = holderId == null ? null
                    : this.documents.findByIdAndProjectId(holderId, projectId).orElse(null);
            if (holder == null) {
                if (holderId != null && this.store.trashed(projectId, holderId).isPresent()) {
                    throw new TextsDeleted();
                }
                // The texts are gone for good, so there is nothing left to copy.
                continue;
            }
            final DocumentDefinition<?> definition = this.index.definition(holder.moduleId(), holder.typeName())
                    .orElseThrow(() -> new IllegalStateException("the module of \"" + holder.name()
                            + "\", which holds their texts, is not installed"));
            this.copyRows(holder, definition, entry.getValue()).ifPresent(rewrites::add);
        }
        return List.copyOf(rewrites);
    }

    /**
     * Asks a document's rule for its content without the leaving documents.
     *
     * @param <T>        the content type
     * @param document   the document
     * @param definition its type's definition, with a rule
     * @param view       the leaving documents
     * @param copies     receives the rows to copy, by the document that holds them
     * @return the new content, or empty if nothing changes
     */
    @NotNull
    private <T> Optional<Rewrite> letGo(@NotNull final DocumentEntity document,
                                        @NotNull final DocumentDefinition<T> definition,
                                        @NotNull final LeavingView view,
                                        @NotNull final Map<String, List<RowCopy>> copies) {
        final JsonNode before = this.rewriter.current(definition, document.content(), document.dataVersion());
        final T content = this.rewriter.decode(definition, before);
        final Released<T> released = Objects.requireNonNull(definition.lettingGo().orElseThrow().letGo(content,
                view.as(DocumentRef.of(document.id().toString()))), "released");
        if (released.content().equals(content)) {
            return Optional.empty();
        }
        final JsonNode after = this.rewriter.encode(definition, released.content());
        released.copies().forEach(copy -> copies.computeIfAbsent(copy.holder().id(), key -> new ArrayList<>())
                .add(copy));
        return Optional.of(new Rewrite(document, definition, before, after, false));
    }

    /**
     * Lets a document copy rows it holds.
     *
     * @param <T>        the content type
     * @param holder     the document
     * @param definition its type's definition
     * @param copies     the rows to copy
     * @return its new content, or empty if it holds none of the rows
     * @throws IllegalStateException if it holds a row and does not copy it
     */
    @NotNull
    private <T> Optional<Rewrite> copyRows(@NotNull final DocumentEntity holder,
                                           @NotNull final DocumentDefinition<T> definition,
                                           @NotNull final List<RowCopy> copies) {
        final JsonNode before = this.rewriter.current(definition, holder.content(), holder.dataVersion());
        final List<RowCopy> present = copies.stream().filter(copy -> names(before, Set.of(copy.row()))).toList();
        if (present.isEmpty()) {
            return Optional.empty();
        }
        final OwnerFollower<T> follower = definition.ownerFollower().orElseThrow(() -> new IllegalStateException(
                "\"" + holder.name() + "\" holds their texts and cannot copy them"));
        final JsonNode after = this.rewriter.encode(definition, Objects.requireNonNull(follower.copy(
                this.rewriter.decode(definition, before), present), "copied"));
        if (present.stream().anyMatch(copy -> !names(after, Set.of(copy.copy())))) {
            throw new IllegalStateException("\"" + holder.name() + "\" holds their texts and did not copy them all");
        }
        return Optional.of(new Rewrite(holder, definition, before, after, true));
    }

    /**
     * Stores computed contents and records how to take them back.
     *
     * @param rewrites the contents
     * @param deletion the deletion whose undo takes them back, or {@code null} for none
     * @param user     the person whose action caused them
     */
    private void store(@NotNull final List<Rewrite> rewrites,
                       @Nullable final UUID deletion,
                       @NotNull final UserEntity user) {
        for (final Rewrite rewrite : rewrites) {
            this.rewriter.store(rewrite.document(), rewrite.definition(), rewrite.before(), rewrite.after(), user);
            if (deletion != null) {
                this.store.record(deletion, new ReleasedDocumentStore.Released(rewrite.document().id(),
                        rewrite.definition().currentVersion().getVersion(), rewrite.keepsRows(),
                        ContentDelta.between(rewrite.before(), rewrite.after())));
            }
        }
        if (!rewrites.isEmpty()) {
            this.events.publishEvent(new DocumentsChanged(rewrites.stream().map(rewrite -> rewrite.document().id())
                    .toList(), null));
        }
    }

    /**
     * Creates a view of leaving documents.
     *
     * @param source finds a leaving document by its id
     * @return the view
     */
    @NotNull
    private LeavingView view(@NotNull final Function<UUID, Optional<ReleasedDocumentStore.Trashed>> source) {
        return new LeavingView(source, this.index, this.rewriter, this.registry.extensions(this.registry.active()
                .stream().map(InstalledModule::definition).filter(Objects::nonNull).map(ModuleDefinition::id).toList(),
                failure -> LOG.warn("A contribution failed while documents let go of others: {}", failure)));
    }

    /**
     * Tells whether a kind of reference holds a document.
     *
     * @param document the document
     * @param kind     the kind
     * @return {@code true} if its type declares the kind
     */
    private boolean holds(@NotNull final DocumentEntity document, @NotNull final ReferenceKind kind) {
        return this.index.definition(document.moduleId(), document.typeName())
                .filter(definition -> definition.heldBy().contains(kind)).isPresent();
    }

    /**
     * Tells whether documents of a type can go on without what they are built on.
     *
     * @param moduleId the module
     * @param typeName the type
     * @return {@code true} if the type declares a rule
     */
    private boolean lettingGo(@NotNull final String moduleId, @NotNull final String typeName) {
        return this.index.definition(moduleId, typeName).filter(definition -> definition.lettingGo().isPresent())
                .isPresent();
    }

    /**
     * Returns the document a target names.
     *
     * @param target the target
     * @return the document's id, or {@code null} if the target names none
     */
    @Nullable
    private static UUID idOf(@NotNull final String target) {
        try {
            return UUID.fromString(ReferenceKind.documentOf(target));
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * What a checked deletion lets go.
     *
     * @param projectId the project
     * @param staying   the documents that take over what they were given
     * @param leaving   the documents that leave; empty if nothing stays behind
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Release(@NotNull UUID projectId,
                          @NotNull @Unmodifiable List<UUID> staying,
                          @NotNull @Unmodifiable List<DocumentEntity> leaving) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Release {
            Objects.requireNonNull(projectId, "projectId");
            staying = List.copyOf(staying);
            leaving = List.copyOf(leaving);
        }
    }

    /**
     * New content of a document, not stored yet.
     *
     * @param document   the document
     * @param definition its type's definition
     * @param before     its content until now
     * @param after      its new content
     * @param keepsRows  whether the document copied rows for others
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Rewrite(@NotNull DocumentEntity document,
                           @NotNull DocumentDefinition<?> definition,
                           @NotNull JsonNode before,
                           @NotNull JsonNode after,
                           boolean keepsRows) {
    }

    /**
     * A document a deletion changed, as it is now.
     *
     * @param document   the document
     * @param definition its type's definition
     * @param content    its content in the current data version
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Opened(@NotNull DocumentEntity document,
                          @NotNull DocumentDefinition<?> definition,
                          @NotNull JsonNode content) {
    }

    /**
     * Says that texts cannot be copied, because the document that holds them is in the trash.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class TextsDeleted extends RuntimeException {

        /**
         * The serialized form's version.
         */
        private static final long serialVersionUID = 1L;

        /**
         * Creates the exception.
         */
        TextsDeleted() {
            super("The document that holds the texts to copy is in the trash");
        }
    }

    /**
     * Checks at the end of a transaction that the documents a deletion relied on to go as well are gone.
     *
     * @param documents finds documents
     * @param awaited   the documents that must be gone
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Awaited(@NotNull DocumentRepository documents, @NotNull Set<UUID> awaited)
            implements TransactionSynchronization {

        /**
         * Refuses the commit while one of the awaited documents is still there.
         *
         * @param readOnly whether the transaction only reads
         * @throws ApiException with status 409 {@link ProblemType#DOCUMENT_IN_USE} if one of them is still there
         */
        @Override
        public void beforeCommit(final boolean readOnly) {
            if (this.awaited.stream().anyMatch(this.documents::existsById)) {
                throw ApiException.conflict(ProblemType.DOCUMENT_IN_USE, "A document built on one that was to be "
                        + "deleted would have stayed, so nothing was deleted").with("documents", List.of());
            }
        }
    }
}
