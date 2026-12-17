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

package de.splatgames.parison.server.content.document.service;

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.write.OwnerChange;
import de.splatgames.parison.module.api.document.write.OwnerFollower;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.server.common.change.DocumentWritten;
import de.splatgames.parison.server.common.change.DocumentsChanged;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.folder.persistence.FolderTrash;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Tells the documents that hold rows for other documents when those go to the trash, come back from it or are gone
 * for good, through each type's {@link OwnerFollower}, and stores what the followers return.
 *
 * <p>Every path that trashes, restores or removes documents calls {@link #follow} inside its own transaction, after
 * the documents changed, so the followers' changes are stored together with the owners' change or not at all. A
 * follower's change is the platform's bookkeeping, not a person's edit: the type's guard is not asked, and the change
 * is stored like any content change (progress and work computed again, history and activity under the person whose
 * action caused it, the reference index in step), so an open editor sees it as a new version. A document whose module
 * the project has turned off is followed all the same, since what it says about other documents would otherwise go
 * stale while it is off.
 *
 * <p>A following document that comes back from the trash missed what happened to its owners while it was there. It is
 * therefore told what is true now of every document it names as an owner, that is under
 * {@link ReferenceKind#OWNER}: restored for those in the project, trashed for those in the trash, removed for those
 * that are in neither.
 *
 * <p>A follower that throws, or returns content its codec cannot encode, leaves its document as it was; the failure
 * is logged and the owners' change goes on. A document stored by a newer version of its module is left as it is.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class OwnerFollowing {

    /**
     * Logs the failures of modules.
     */
    private static final Logger LOG = LoggerFactory.getLogger(OwnerFollowing.class);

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
     * Reads and stores the following documents.
     */
    @NotNull
    private final DocumentRewriter rewriter;

    /**
     * Knows which documents are in the trash.
     */
    @NotNull
    private final FolderTrash trash;

    /**
     * Tells open editors that documents changed.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * Creates the component.
     *
     * @param documents stores documents
     * @param registry  the installed modules
     * @param rewriter  reads and stores the following documents
     * @param trash     knows which documents are in the trash
     * @param events    tells open editors that documents changed
     * @throws NullPointerException if an argument is {@code null}
     */
    public OwnerFollowing(@NotNull final DocumentRepository documents,
                          @NotNull final ModuleRegistry registry,
                          @NotNull final DocumentRewriter rewriter,
                          @NotNull final FolderTrash trash,
                          @NotNull final ApplicationEventPublisher events) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.rewriter = Objects.requireNonNull(rewriter, "rewriter");
        this.trash = Objects.requireNonNull(trash, "trash");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Tells every following document of a project that documents changed their lives, and stores the documents that
     * changed with it. Runs in the caller's transaction.
     *
     * @param projectId the project
     * @param changed   the documents that were trashed, restored or removed; nothing happens if there are none
     * @param fate      what happened to them
     * @param user      the person whose action caused it
     * @return the ids of the following documents that changed
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public List<UUID> follow(@NotNull final UUID projectId,
                             @NotNull final Collection<UUID> changed,
                             @NotNull final OwnerChange.Fate fate,
                             @NotNull final UserEntity user) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(fate, "fate");
        Objects.requireNonNull(user, "user");
        if (changed.isEmpty()) {
            return List.of();
        }
        final Set<UUID> owners = Set.copyOf(changed);
        if (fate == OwnerChange.Fate.RESTORED) {
            // Their content is back as if it were written anew.
            this.documents.findAllById(owners).forEach(document -> this.events.publishEvent(new DocumentWritten(
                    projectId, document.id(), document.moduleId(), document.typeName(), null, user.id())));
        }
        final List<OwnerChange> change = List.of(change(owners, fate));
        final List<UUID> stored = new ArrayList<>();
        for (final InstalledModule module : this.registry.active()) {
            if (module.definition() == null) {
                continue;
            }
            for (final DocumentDefinition<?> definition : Objects.requireNonNull(module.definition()).documents()) {
                if (definition.ownerFollower().isEmpty() || definition.storedInParts()) {
                    continue;
                }
                for (final DocumentEntity document : this.documents.findByProjectIdAndModuleIdAndTypeNameOrderByIdAsc(
                        projectId, definition.type().module().value(), definition.type().name())) {
                    final boolean returned = owners.contains(document.id());
                    if (returned && fate != OwnerChange.Fate.RESTORED) {
                        continue;
                    }
                    if (this.follow(document, definition, content -> returned
                            ? this.missed(document, definition, content) : change, user)) {
                        stored.add(document.id());
                    }
                }
            }
        }
        if (!stored.isEmpty()) {
            this.events.publishEvent(new DocumentsChanged(List.copyOf(stored), null));
        }
        return List.copyOf(stored);
    }

    /**
     * Names a change of some documents.
     *
     * @param documents the documents
     * @param fate      what happened to them
     * @return the change
     */
    @NotNull
    private static OwnerChange change(@NotNull final Set<UUID> documents, @NotNull final OwnerChange.Fate fate) {
        return new OwnerChange(documents.stream().map(id -> DocumentRef.of(id.toString()))
                .collect(Collectors.toSet()), fate);
    }

    /**
     * Returns what is true now of the owners a document names, for a document that was in the trash.
     *
     * @param document   the document
     * @param definition its type's definition
     * @param content    its content in the current data version
     * @return one change for the owners in the project, one for those in the trash and one for those that are gone,
     *         each only if there are any
     * @throws IllegalStateException if the references in the content cannot be read
     */
    @NotNull
    private List<OwnerChange> missed(@NotNull final DocumentEntity document,
                                     @NotNull final DocumentDefinition<?> definition,
                                     @NotNull final JsonNode content) {
        final Set<UUID> gone = new HashSet<>();
        for (final FoundReference reference : References.find(definition.codec(), content)
                .getOrThrow(IllegalStateException::new)) {
            final UUID owner = reference.kind().equals(ReferenceKind.OWNER.id()) ? ReferenceStore.uuidOrNull(
                    ReferenceKind.documentOf(reference.target())) : null;
            if (owner != null) {
                gone.add(owner);
            }
        }
        final Set<UUID> living = gone.isEmpty() ? Set.of()
                : new HashSet<>(this.documents.idsInProject(document.projectId(), gone));
        gone.removeAll(living);
        final Set<UUID> trashed = this.trash.keeps(document.projectId(), gone);
        gone.removeAll(trashed);
        final List<OwnerChange> missed = new ArrayList<>();
        if (!living.isEmpty()) {
            missed.add(change(living, OwnerChange.Fate.RESTORED));
        }
        if (!trashed.isEmpty()) {
            missed.add(change(trashed, OwnerChange.Fate.TRASHED));
        }
        if (!gone.isEmpty()) {
            missed.add(change(gone, OwnerChange.Fate.REMOVED));
        }
        return missed;
    }

    /**
     * Lets one document follow and stores it if it changed.
     *
     * @param <T>        the content type
     * @param document   the document
     * @param definition its type's definition, with a follower
     * @param changes    returns what happened, in order, for the content in the current data version
     * @param user       the person whose action caused it
     * @return whether the document changed and was stored
     */
    private <T> boolean follow(@NotNull final DocumentEntity document,
                               @NotNull final DocumentDefinition<T> definition,
                               @NotNull final Function<JsonNode, List<OwnerChange>> changes,
                               @NotNull final UserEntity user) {
        final int current = definition.currentVersion().getVersion();
        if (document.dataVersion() > current) {
            LOG.warn("Document {} of {} is stored by a newer version of its module and does not follow its owners",
                    document.id(), definition.type().id());
            return false;
        }
        final JsonNode before;
        final JsonNode after;
        try {
            before = this.rewriter.current(definition, document.content(), document.dataVersion());
            final T content = this.rewriter.decode(definition, before);
            T followed = content;
            for (final OwnerChange change : changes.apply(before)) {
                followed = Objects.requireNonNull(definition.ownerFollower().orElseThrow().follow(followed, change),
                        "follower result");
            }
            if (followed.equals(content)) {
                return false;
            }
            after = this.rewriter.encode(definition, followed);
        } catch (final RuntimeException exception) {
            LOG.warn("Document {} of {} failed to follow its owners; it stays as it was", document.id(),
                    definition.type().id(), exception);
            return false;
        }
        if (after.equals(before) && document.dataVersion() == current) {
            return false;
        }
        this.rewriter.store(document, definition, before, after, user);
        return true;
    }
}
