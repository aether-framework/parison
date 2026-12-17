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

package de.splatgames.parison.server.content.live.service.access;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.asset.persistence.AssetStore;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.folder.service.FolderAccess;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.legal.agreement.service.LegalGateState;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Clock;
import java.util.Collection;
import java.util.HashSet;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.session.FindByIndexNameSessionRepository;
import org.springframework.session.Session;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Answers the live channel's questions from the accounts, the projects' roles, the folder rules and the session
 * store.
 *
 * <p>Reading a document needs the project role {@code VIEWER} and a folder the person sees; changing it needs a folder
 * open to the person's changes, which includes the role {@code EDITOR}. A missing document, a document of another
 * project, a hidden one and a project the person cannot reach all answer {@link LiveDocumentAccess#NONE}, exactly as
 * the REST endpoints answer all of them with 404. Module rules apply on top: a document of a module hidden from the
 * person is not there for them, one of a module they may only read is read only. An agent's access (its person's,
 * narrowed by its grant and the project's agent policy) is answered by {@link #document(UUID, UUID, Actor)}.
 *
 * <p>The component is stateless and thread-safe; every answer reflects the database at the moment of the call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class LiveAccessService implements LiveAccess {

    /**
     * Reads accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Reads documents.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Computes what a person sees per folder.
     */
    @NotNull
    private final FolderAccess folders;

    /**
     * Tells the role a person has in a project.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Resolves the person of the current request.
     */
    @NotNull
    private final CurrentUser current;

    /**
     * Reads sessions; present in the web server only.
     */
    @NotNull
    private final ObjectProvider<FindByIndexNameSessionRepository<?>> sessions;

    /**
     * Tells whether a module's document types are installed.
     */
    @NotNull
    private final DocumentService documentTypes;

    /**
     * Reads files, whose tabs share presence on the live channel like documents.
     */
    @NotNull
    private final AssetStore assets;

    /**
     * The clock of a kept-alive session's last access.
     */
    @NotNull
    private final Clock clock;

    /**
     * Computes effective access with module rules and, for agents, grants and policies.
     */
    @NotNull
    private final Permissions permissions;

    /**
     * Knows who still has to agree to a legal document.
     */
    @NotNull
    private final LegalGateState legal;

    /**
     * Creates the component.
     *
     * @param users     reads accounts
     * @param documents reads documents
     * @param folders   computes what a person sees per folder
     * @param projects  tells the role a person has in a project
     * @param current   resolves the person of the current request
     * @param sessions  reads sessions
     * @param documentTypes tells whether a module's document types are installed
     * @param assets    reads files
     * @param clock     the clock of a kept-alive session's last access
     * @param permissions computes effective access with module rules and, for agents, grants and policies
     * @param legal     knows who still has to agree to a legal document
     * @throws NullPointerException if an argument is {@code null}
     */
    public LiveAccessService(@NotNull final UserRepository users,
                             @NotNull final DocumentRepository documents,
                             @NotNull final FolderAccess folders,
                             @NotNull final ProjectService projects,
                             @NotNull final CurrentUser current,
                             @NotNull final ObjectProvider<FindByIndexNameSessionRepository<?>> sessions,
                             @NotNull final DocumentService documentTypes,
                             @NotNull final AssetStore assets,
                             @NotNull final Clock clock,
                             @NotNull final Permissions permissions,
                             @NotNull final LegalGateState legal) {
        this.users = Objects.requireNonNull(users, "users");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.current = Objects.requireNonNull(current, "current");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.documentTypes = Objects.requireNonNull(documentTypes, "documentTypes");
        this.assets = Objects.requireNonNull(assets, "assets");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.legal = Objects.requireNonNull(legal, "legal");
    }

    /**
     * Returns the person signed in on the current request.
     *
     * @return the person
     * @throws ApiException with status 401 if nobody is signed in or the account is not active
     */
    @NotNull
    @Transactional(readOnly = true)
    public LivePerson current() {
        return person(this.current.require());
    }

    /**
     * Tells whether the current request is authenticated with an API token rather than a browser session.
     *
     * @return {@code true} for an API token
     */
    public boolean viaApiToken() {
        return this.current.viaApiToken();
    }

    /**
     * Returns an active person.
     *
     * @param userId the account id
     * @return the person, or {@code null} if the account does not exist or is not active
     */
    @Nullable
    @Override
    @Transactional(readOnly = true)
    public LivePerson person(@NotNull final UUID userId) {
        return this.active(userId).map(LiveAccessService::person).orElse(null);
    }

    /**
     * Tells what a person may do with a document, or with a file, whose tab shares presence the same way.
     *
     * @param projectId  the project the client named
     * @param documentId the document, or a file
     * @param userId     the account id
     * @return the access; {@link LiveDocumentAccess#NONE} for every document the person may not read, and
     *         {@link LiveDocumentAccess#READ} for one whose module the project turned off or the server does not have,
     *         whose content nobody changes until the module is back, and for every file the person may read, since
     *         files take no operations
     */
    @NotNull
    @Override
    @Transactional(readOnly = true)
    public LiveDocumentAccess document(@NotNull final UUID projectId,
                                       @NotNull final UUID documentId,
                                       @NotNull final UUID userId) {
        final Optional<UserEntity> user = this.active(userId);
        if (user.isEmpty()) {
            return LiveDocumentAccess.NONE;
        }
        return this.document(projectId, documentId, Actor.of(user.get()));
    }

    /**
     * Tells what a live participant may do with a document: a person's own access, or an agent's.
     *
     * @param projectId   the project the client named
     * @param documentId  the document, or a file
     * @param participant the participant; one with an agent is answered for the agent
     * @return the access, as {@link #document(UUID, UUID, Actor)} describes
     */
    @NotNull
    @Override
    @Transactional(readOnly = true)
    public LiveDocumentAccess document(@NotNull final UUID projectId,
                                       @NotNull final UUID documentId,
                                       @NotNull final LivePerson participant) {
        final LiveAgent agent = participant.agent();
        if (agent == null) {
            return this.document(projectId, documentId, participant.id());
        }
        final Optional<UserEntity> person = this.active(participant.id());
        if (person.isEmpty()) {
            return LiveDocumentAccess.NONE;
        }
        return this.document(projectId, documentId, new Actor(person.get(), new AgentRef(agent.connectionId(),
                agent.name(), agent.ownParticipant(), "", null)));
    }

    /**
     * Tells what an actor, a person or an agent, may do with a document, or with a file.
     *
     * <p>For a person this is {@link #document(UUID, UUID, UUID)}. For an agent it is its person's access narrowed by
     * the agent's grant and the project's agent policy, and {@link LiveDocumentAccess#NONE} once the connection is
     * revoked or agents are switched off, so the live channel stops it on its next check.
     *
     * @param projectId  the project the client named
     * @param documentId the document, or a file
     * @param actor      who asks
     * @return the access, as {@link #document(UUID, UUID, UUID)} describes
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public LiveDocumentAccess document(@NotNull final UUID projectId,
                                       @NotNull final UUID documentId,
                                       @NotNull final Actor actor) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(documentId, "documentId");
        if (this.active(actor.person().id()).isEmpty()) {
            return LiveDocumentAccess.NONE;
        }
        final EffectiveAccess access = this.permissions.of(projectId, actor);
        final boolean reached = access.role().isPresent();
        final Optional<DocumentEntity> document = this.documents.findByIdAndProjectId(documentId, projectId);
        // Both lookups run every time, so a hidden document, a hidden file and an id that names nothing take the same
        // work and nobody learns from the time an answer takes which of them an id is.
        final Optional<AssetStore.Asset> file = this.assets.find(projectId, documentId);
        if (!reached) {
            return LiveDocumentAccess.NONE;
        }
        if (document.isEmpty()) {
            // A file's tab shares presence like a document's, read only: files take no operations.
            return file.isPresent() && access.folders().sees(file.get().folderId()) ? LiveDocumentAccess.READ
                    : LiveDocumentAccess.NONE;
        }
        final DocumentPlace place = place(document.get());
        if (!access.may(Action.READ, place)) {
            return LiveDocumentAccess.NONE;
        }
        return access.may(Action.CHANGE, place) && this.writable(projectId, document.get())
                ? LiveDocumentAccess.CHANGE : LiveDocumentAccess.READ;
    }

    /**
     * Tells whether a person can reach a project.
     *
     * @param projectId the project
     * @param userId    the account id
     * @return {@code true} if the person is active and has a role in the project
     */
    @Override
    @Transactional(readOnly = true)
    public boolean member(@NotNull final UUID projectId, @NotNull final UUID userId) {
        return this.lens(projectId, userId) != null;
    }

    /**
     * Returns the documents and files among the given ones that a person can read.
     *
     * @param projectId   the project
     * @param userId      the account id
     * @param documentIds the documents and files to check
     * @return the readable documents and files of the project among {@code documentIds}
     */
    @NotNull
    @Unmodifiable
    @Override
    @Transactional(readOnly = true)
    public Set<UUID> visible(@NotNull final UUID projectId,
                             @NotNull final UUID userId,
                             @NotNull final Collection<UUID> documentIds) {
        final FolderLens lens = this.lens(projectId, userId);
        if (lens == null || documentIds.isEmpty()) {
            return Set.of();
        }
        final Set<UUID> visible = new HashSet<>();
        final Set<UUID> found = new HashSet<>();
        final EffectiveAccess access = this.permissions.of(projectId, Actor.of(this.active(userId).orElseThrow()));
        for (final DocumentEntity document : this.documents.findAllById(Set.copyOf(documentIds))) {
            found.add(document.id());
            if (document.projectId().equals(projectId) && lens.seesDocument(document.folderId(), document.id())
                    && access.module(document.moduleId()) != ModuleAccess.NONE) {
                visible.add(document.id());
            }
        }
        final Set<UUID> others = new HashSet<>(documentIds);
        others.removeAll(found);
        // The ids that name no document may name files: one query for all of them.
        for (final AssetStore.Asset file : this.assets.findAll(projectId, others)) {
            if (lens.sees(file.folderId())) {
                visible.add(file.id());
            }
        }
        return Set.copyOf(visible);
    }

    /**
     * Tells whether a browser session still exists.
     *
     * @param sessionId the id of the HTTP session
     * @return {@code false} once the session was ended or expired; {@code true} where no session store exists
     */
    @Override
    public boolean sessionAlive(@NotNull final String sessionId) {
        final FindByIndexNameSessionRepository<?> repository = this.sessions.getIfAvailable();
        return repository == null || repository.findById(sessionId) != null;
    }

    /**
     * Tells whether a person has nothing left to agree to, asking the same gate as their requests.
     *
     * @param person the person
     * @return {@code false} while a legal document waits for their agreement
     */
    @Override
    public boolean admitted(@NotNull final LivePerson person) {
        return this.legal.pending(person.username()).isEmpty();
    }

    /**
     * Refreshes the last access of a browser session, so it does not expire while its person works over the live
     * channel only; a session that is gone stays gone.
     *
     * @param sessionId the id of the HTTP session
     */
    @Override
    public void keepAlive(@NotNull final String sessionId) {
        final FindByIndexNameSessionRepository<?> repository = this.sessions.getIfAvailable();
        if (repository != null) {
            this.touch(repository, sessionId);
        }
    }

    /**
     * Refreshes the last access of a session in a repository.
     *
     * @param <S>        the session type of the repository
     * @param repository the repository
     * @param sessionId  the id of the session
     */
    private <S extends Session> void touch(@NotNull final FindByIndexNameSessionRepository<S> repository,
                                           @NotNull final String sessionId) {
        final S session = repository.findById(sessionId);
        if (session != null) {
            session.setLastAccessedTime(this.clock.instant());
            repository.save(session);
        }
    }

    /**
     * Tells whether a document's content may change at all: its module is on in the project and installed.
     *
     * @param projectId the project
     * @param document  the document
     * @return {@code true} if its module would accept a change
     */
    private boolean writable(@NotNull final UUID projectId, @NotNull final DocumentEntity document) {
        if (!this.projects.uses(projectId, document.moduleId())) {
            return false;
        }
        try {
            this.documentTypes.definition(document.moduleId(), document.typeName());
            return true;
        } catch (final ApiException exception) {
            return false;
        }
    }

    /**
     * Returns an active account.
     *
     * @param userId the account id
     * @return the account, or empty if it does not exist or is not active
     */
    @NotNull
    private Optional<UserEntity> active(@NotNull final UUID userId) {
        return this.users.findById(userId).filter(UserEntity::active);
    }

    /**
     * Computes a person's lens on a project.
     *
     * <p>The role is asked first, so a person who cannot reach the project never makes the folder rules throw: an
     * exception inside the shared read-only transaction would mark it for rollback.
     *
     * @param projectId the project
     * @param userId    the account id
     * @return the lens, or {@code null} if the account is not active or cannot reach the project
     */
    @Nullable
    private FolderLens lens(@NotNull final UUID projectId, @NotNull final UUID userId) {
        final Optional<UserEntity> user = this.active(userId);
        if (user.isEmpty() || this.projects.roleOf(projectId, user.get()).isEmpty()) {
            return null;
        }
        return this.folders.lens(projectId, user.get());
    }

    /**
     * Returns where a document sits, as permissions care.
     *
     * @param document the document
     * @return its place
     */
    @NotNull
    private static DocumentPlace place(@NotNull final DocumentEntity document) {
        return new DocumentPlace(document.projectId(), document.id(), document.moduleId(), document.typeName(),
                document.folderId());
    }

    /**
     * Shows an account as the live channel does.
     *
     * @param user the account
     * @return the person
     */
    @NotNull
    private static LivePerson person(@NotNull final UserEntity user) {
        return new LivePerson(user.id(), user.username(), user.displayName());
    }
}
