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

package de.splatgames.parison.server.content.document.guard;

import de.splatgames.parison.module.api.scope.ScopeTarget;
import de.splatgames.parison.module.api.tool.internal.GuardTargets;
import de.splatgames.parison.server.common.actor.ActingAs;
import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.agent.scope.ModuleScope;
import de.splatgames.parison.server.platform.modules.agent.scope.ModuleScopes;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import de.splatgames.parison.server.workspace.project.permission.ScopeTouch;
import de.splatgames.parison.server.workspace.project.permission.service.ActingAgent;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;

/**
 * The one question every read and write of a module's document asks: may this actor do this here, down to the
 * module's scopes.
 *
 * <p>The guard computes the actor's {@link EffectiveAccess} afresh for each request: the person on the request, or the
 * agent acting for that person, as {@link ActingAgent} tells. It then answers in the terms the document services
 * already use, so a project without module or scope rules answers exactly as before:
 * <ul>
 *   <li>A document the actor may not {@linkplain Action#READ read} reads as absent ({@code 404}), as a document in a
 *       hidden folder always did.</li>
 *   <li>A change the actor may not make is refused with {@code 403}.</li>
 *   <li>A document of a module the project turned off is not refused here for that reason alone: the document
 *       services answer it as they always did (a save meets {@code 409 module-missing}, a rename or a move is
 *       allowed). Module rules, folder rules and an agent's grant still apply to it.</li>
 *   <li>The changes of a write are checked against the module's scopes ({@link #check}); a refusal names every
 *       change that is not allowed and stores nothing.</li>
 * </ul>
 *
 * <p>The guard keeps no state of its own and is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class DocumentGuard implements WriteGuard {

    /**
     * Computes effective access.
     */
    @NotNull
    private final Permissions permissions;

    /**
     * Tells whether an agent acts for the person on the current request.
     */
    @NotNull
    private final ActingAgent acting;

    /**
     * Tells which modules a project turned on.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Asks modules which scope values a change touches.
     */
    @NotNull
    private final ModuleScopes scopes;

    /**
     * Creates the guard.
     *
     * @param permissions computes effective access
     * @param acting      tells whether an agent acts for the person on the current request
     * @param projects    tells which modules a project turned on
     * @param scopes      asks modules which scope values a change touches
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentGuard(@NotNull final Permissions permissions,
                         @NotNull final ActingAgent acting,
                         @NotNull final ProjectService projects,
                         @NotNull final ModuleScopes scopes) {
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.acting = Objects.requireNonNull(acting, "acting");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
    }

    /**
     * Returns who acts for a person on the current request: the agent acting for them, or the person.
     *
     * @param user the person on the request
     * @return the actor
     * @throws NullPointerException if {@code user} is {@code null}
     */
    @NotNull
    public Actor actor(@NotNull final UserEntity user) {
        return this.acting.agentFor(Objects.requireNonNull(user, "user")).orElseGet(() -> Actor.of(user));
    }

    /**
     * Computes the access of whoever acts for a person on the current request.
     *
     * @param projectId the project
     * @param user      the person on the request
     * @return the access; one that reaches nothing when the actor cannot reach the project
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public EffectiveAccess access(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        return this.permissions.of(Objects.requireNonNull(projectId, "projectId"), this.actor(user));
    }

    /**
     * Computes a person's own access, as when the person acts without an agent, whoever acts on the current request.
     *
     * @param projectId the project
     * @param user      the person
     * @return the person's access; one that reaches nothing when the person cannot reach the project
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public EffectiveAccess personAccess(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        return this.permissions.of(Objects.requireNonNull(projectId, "projectId"),
                Actor.of(Objects.requireNonNull(user, "user")));
    }

    /**
     * Returns where a stored document sits.
     *
     * @param document the document
     * @return the place
     * @throws NullPointerException if {@code document} is {@code null}
     */
    @NotNull
    public static DocumentPlace place(@NotNull final DocumentEntity document) {
        return new DocumentPlace(document.projectId(), document.id(), document.moduleId(), document.typeName(),
                document.folderId());
    }

    /**
     * Tells whether an access allows an action on a document.
     *
     * <p>Reading and commenting are what the access says. A change of a document whose module the project turned off
     * is judged as if the module were on, so the turned-off module itself refuses nothing here: the document services
     * answer that case as they always did.
     *
     * @param access the actor's access
     * @param place  the document
     * @param action the action
     * @return {@code true} if the action is allowed
     * @throws NullPointerException if an argument is {@code null}
     */
    public boolean allows(@NotNull final EffectiveAccess access,
                          @NotNull final DocumentPlace place,
                          @NotNull final Action action) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(place, "place");
        Objects.requireNonNull(action, "action");
        if (access.may(action, place)) {
            return true;
        }
        if (action == Action.READ || action == Action.COMMENT
                || this.projects.uses(place.projectId(), place.moduleId())) {
            return false;
        }
        // The module is off. Without it, a change needs what it needs with the module on: sight of the document,
        // a way that changes the module, and the folder; an agent's grant is part of each of these answers.
        return access.may(Action.READ, place) && access.mayTouch(place, ScopeTouch.none(place.moduleId()))
                && access.folders().changes(place.folderId());
    }

    /**
     * Checks that an actor may read a document.
     *
     * @param access the actor's access
     * @param place  the document
     * @throws ApiException with status 404 if the actor may not read it; a hidden document reads as absent
     * @throws NullPointerException if an argument is {@code null}
     */
    public void requireRead(@NotNull final EffectiveAccess access, @NotNull final DocumentPlace place) {
        if (!this.allows(access, place, Action.READ)) {
            throw missing(place);
        }
    }

    /**
     * Checks that an actor may read a document and take an action on it.
     *
     * @param access the actor's access
     * @param place  the document
     * @param action the action
     * @throws ApiException with status 404 if the actor may not read the document, 403 if it may read it but not take
     *                      the action
     * @throws NullPointerException if an argument is {@code null}
     */
    public void require(@NotNull final EffectiveAccess access,
                        @NotNull final DocumentPlace place,
                        @NotNull final Action action) {
        this.requireRead(access, place);
        if (action != Action.READ && !this.allows(access, place, action)) {
            throw refused(access, place, action);
        }
    }

    /**
     * Keeps the documents an actor may read.
     *
     * @param <T>     the type of the entries
     * @param access  the actor's access
     * @param entries the entries, each standing for a document
     * @param placeOf the document of an entry
     * @return the entries whose document the actor may read, in their order
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public <T> List<T> readable(@NotNull final EffectiveAccess access,
                                @NotNull final Collection<T> entries,
                                @NotNull final Function<? super T, DocumentPlace> placeOf) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(placeOf, "placeOf");
        final List<T> kept = new ArrayList<>(entries.size());
        for (final T entry : entries) {
            if (access.may(Action.READ, placeOf.apply(entry))) {
                kept.add(entry);
            }
        }
        return List.copyOf(kept);
    }

    /**
     * Checks the changes of one write against the module's scopes.
     *
     * <p>Nothing is asked of the module when the access admits every scope the module declares as a whole: then
     * every change passes, whatever it touches, and a project without scope rules never runs module code here.
     * Otherwise each change is resolved on its own, so the refusal can name exactly the changes that are not
     * allowed.
     *
     * @param access  the writer's access to the project
     * @param place   the document written
     * @param changes the changes the write is about to store
     * @throws WriteRefused if the writer may not make one of the changes; it lists every such change in their order
     * @throws NullPointerException if an argument or a change is {@code null}
     */
    @Override
    public void check(@NotNull final EffectiveAccess access,
                      @NotNull final DocumentPlace place,
                      @NotNull final List<DocumentChange> changes) {
        Objects.requireNonNull(access, "access");
        Objects.requireNonNull(place, "place");
        Objects.requireNonNull(changes, "changes");
        if (changes.isEmpty()) {
            return;
        }
        final Set<String> declared = this.scopes.declared(place.moduleId()).stream().map(ModuleScope::scopeId)
                .collect(Collectors.toUnmodifiableSet());
        if (access.mayTouch(place, new ScopeTouch(place.moduleId(), Map.of(), declared))) {
            return;
        }
        final List<DocumentChange> refused = new ArrayList<>();
        de.splatgames.parison.module.api.scope.ScopeTouch refusedTouch =
                de.splatgames.parison.module.api.scope.ScopeTouch.none();
        for (final DocumentChange change : changes) {
            final de.splatgames.parison.module.api.scope.ScopeTouch touched = this.scopes.touched(place,
                    target(Objects.requireNonNull(change, "change")));
            if (!access.mayTouch(place, new ScopeTouch(place.moduleId(), touched.values(), touched.whole()))) {
                refused.add(change);
                refusedTouch = refusedTouch.plus(touched);
            }
        }
        if (!refused.isEmpty()) {
            throw new WriteRefused(refused.size() == 1 ? "You may not change this value here; it is kept for you to "
                    + "copy or discard" : "You may not change " + refused.size() + " of these values here; they are "
                    + "kept for you to copy or discard", refused, access.agent() == null ? null
                    : AgentRefusals.sentence(access, place.moduleId(), refusedTouch, personName(),
                    scope -> this.scopes.find(place.moduleId(), scope)));
        }
    }

    /**
     * Returns the name of the person whose agent writes now, for the sentences the agent reads.
     *
     * @return the person's display name, or words for them when no actor is bound to the work
     */
    @NotNull
    private static String personName() {
        return ActingAs.bound().map(actor -> actor.person().displayName()).filter(name -> !name.isBlank())
                .orElse("Its person");
    }

    /**
     * Returns the place of a change, as a module's scope resolver reads it.
     *
     * <p>A part of a document stored in parts is named by its kind, its layer (the key's second segment, or nothing)
     * and the object changed in it; a change of the whole part names the rest of the key as the object, so a
     * resolver that decides by kind and layer decides it as well.
     *
     * @param change the change
     * @return the target
     */
    @NotNull
    static ScopeTarget target(@NotNull final DocumentChange change) {
        return switch (change) {
            case DocumentChange.Leaf leaf -> new ScopeTarget.Leaf(leaf.path());
            case DocumentChange.Part part -> GuardTargets.part(part.key().value(), part.objectId());
        };
    }

    /**
     * Describes a document that is absent or hidden; both read the same.
     *
     * @param place the document
     * @return the exception, with status 404
     */
    @NotNull
    private static ApiException missing(@NotNull final DocumentPlace place) {
        return ApiException.notFound("Project " + place.projectId() + " has no document " + place.documentId());
    }

    /**
     * Describes an action the actor may not take on a document it reads.
     *
     * @param access the actor's access
     * @param place  the document
     * @param action the action
     * @return the exception, with status 403
     */
    @NotNull
    private static ApiException refused(@NotNull final EffectiveAccess access,
                                        @NotNull final DocumentPlace place,
                                        @NotNull final Action action) {
        final String what = switch (action) {
            case ADD -> "add documents of the module " + place.moduleId();
            case DELETE -> "delete this document";
            case COMMENT -> "comment on this document";
            default -> "change this document";
        };
        final String who = access.agent() == null ? "Your access" : "The agent's access";
        return ApiException.forbidden(who + " does not allow to " + what + "; ask a project administrator");
    }

    /**
     * Returns the refusal of an action for callers that judged it themselves.
     *
     * @param access the actor's access
     * @param place  the document
     * @param action the refused action
     * @return the exception, with status 403
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ApiException refusal(@NotNull final EffectiveAccess access,
                                       @NotNull final DocumentPlace place,
                                       @NotNull final Action action) {
        return refused(Objects.requireNonNull(access, "access"), Objects.requireNonNull(place, "place"),
                Objects.requireNonNull(action, "action"));
    }

    /**
     * Returns the place of a document about to be created.
     *
     * @param projectId  the project
     * @param documentId the id the document will have
     * @param moduleId   its module
     * @param typeName   its type
     * @param folderId   its folder, or {@code null} for the top of the project
     * @return the place
     * @throws NullPointerException if an argument other than {@code folderId} is {@code null}
     */
    @NotNull
    public static DocumentPlace place(@NotNull final UUID projectId,
                                      @NotNull final UUID documentId,
                                      @NotNull final String moduleId,
                                      @NotNull final String typeName,
                                      @Nullable final UUID folderId) {
        return new DocumentPlace(projectId, documentId, moduleId, typeName, folderId);
    }
}
