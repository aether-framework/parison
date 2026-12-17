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

package de.splatgames.parison.server.workspace.project.permission;

import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Everything one actor may do in one project, at one moment: role, module and scope rules, folder rules and, for an
 * agent, its grant and the project's agent policy, combined as the package comment describes.
 *
 * <p>Every check of a write or a read of a module's document asks an access computed by
 * {@link Permissions#of(java.util.UUID, de.splatgames.parison.server.common.actor.Actor)} for the actor who acts. An
 * access is a snapshot: it is computed per request and never kept across requests, so a revoked connection, a lost
 * role or a narrowed rule takes effect on the next one.
 *
 * <p>Implementations are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Permissions
 */
public interface EffectiveAccess {

    /**
     * Returns the actor's project role.
     *
     * @return the highest role over the person's ways into the project, or empty if they have none
     */
    @NotNull
    Optional<ProjectRole> role();

    /**
     * Returns how far the actor may go in one module.
     *
     * @param moduleId the module's id
     * @return the access; {@link ModuleAccess#NONE} for a module the actor may not see, at most
     *         {@link ModuleAccess#READ} for a module the project turned off, whose documents stay readable
     */
    @NotNull
    ModuleAccess module(@NotNull final String moduleId);

    /**
     * Tells whether the actor may do something to a document.
     *
     * @param action the action
     * @param place  where the document sits
     * @return {@code true} if role, rules, folder rules and, for an agent, grant and policy all allow it; scope rules
     *         are asked separately with {@link #mayTouch(DocumentPlace, ScopeTouch)}
     */
    boolean may(@NotNull final Action action, @NotNull final DocumentPlace place);

    /**
     * Tells whether the actor may make a change that touches some scope values.
     *
     * @param place where the document sits
     * @param touch the scope values the change touches
     * @return {@code true} if one of the person's ways changes the module and allows every touched value and every
     *         scope touched as a whole (and, for an agent, its grant too); always {@code true} for an exempt actor; for
     *         a touch of no scope, whether a way changes the module at all
     */
    boolean mayTouch(@NotNull final DocumentPlace place, @NotNull final ScopeTouch touch);

    /**
     * Returns what the actor sees and may change of the project's folder tree.
     *
     * @return the lens, already narrowed by an agent's grant
     */
    @NotNull
    FolderLens folders();

    /**
     * Returns the agent the access was computed for.
     *
     * @return the agent, or {@code null} for a person acting themselves
     */
    @Nullable
    AgentRef agent();

    /**
     * Tells whether an agent's action must become a suggestion instead of being stored, by its connection's mode, its
     * grant and the project's agent policy.
     *
     * @param action the action
     * @param place  where the document sits
     * @return {@code true} if the agent may only suggest it; always {@code false} for a person
     */
    boolean mustSuggest(@NotNull final Action action, @NotNull final DocumentPlace place);

    /**
     * Returns how the person's own scope rules narrow what the person may change in a module, before an agent's
     * narrowing: a scope appears when every way that changes the module narrows it, with the values any of those ways
     * allows.
     *
     * <p>This says in words what {@link #mayTouch(DocumentPlace, ScopeTouch)} decides; it never decides anything
     * itself. An implementation that cannot tell answers an empty map.
     *
     * @param moduleId the module
     * @return the allowed values by narrowed scope id; empty when the person's own rules narrow no scope of the module
     * @since 0.1.0
     */
    @NotNull
    default Map<String, Set<String>> personScopes(@NotNull final String moduleId) {
        return Map.of();
    }

    /**
     * Returns how an agent's grant narrows what it may change in a module, beyond its person's own rules.
     *
     * <p>Like {@link #personScopes(String)}, this only says in words what the access decides.
     *
     * @param moduleId the module
     * @return the allowed values by narrowed scope id; empty for a person, and for an agent whose grant narrows no
     *         scope of the module
     * @since 0.1.0
     */
    @NotNull
    default Map<String, Set<String>> agentScopes(@NotNull final String moduleId) {
        return Map.of();
    }
}
