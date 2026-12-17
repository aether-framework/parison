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


package de.splatgames.parison.server.testing;

import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.ScopeTouch;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * An agent's access to one project for tests of the agents' endpoint, set up action by action.
 *
 * <p>The access allows exactly what the test says: a role, an access per module, the actions it may take on any
 * document of a module it may at least read, and the actions that must wait as suggestions. Everything else is
 * refused, so a test that forgets a permission sees a refusal, never an accidental pass.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AgentAccess implements EffectiveAccess {

    /**
     * The role, or {@code null} for none.
     */
    @Nullable
    private ProjectRole role = ProjectRole.EDITOR;

    /**
     * The access per module.
     */
    @NotNull
    private final Map<String, ModuleAccess> modules = new LinkedHashMap<>();

    /**
     * The actions allowed on documents of a reachable module.
     */
    @NotNull
    private final Set<Action> actions = EnumSet.of(Action.READ);

    /**
     * The actions that must wait as suggestions.
     */
    @NotNull
    private final Set<Action> suggested = EnumSet.noneOf(Action.class);

    /**
     * The scopes the person's own rules narrow, by module and scope.
     */
    private final Map<String, Map<String, Set<String>>> personScopes = new LinkedHashMap<>();

    /**
     * The scopes the agent's grant narrows, by module and scope.
     */
    private final Map<String, Map<String, Set<String>>> agentScopes = new LinkedHashMap<>();

    /**
     * Creates an access with the role {@code EDITOR}, no module and reading only.
     */
    public AgentAccess() {
    }

    /**
     * Sets the role.
     *
     * @param role the role, or {@code null} for none
     * @return this access
     */
    @NotNull
    public AgentAccess role(@Nullable final ProjectRole role) {
        this.role = role;
        return this;
    }

    /**
     * Sets a module's access.
     *
     * @param moduleId the module
     * @param access   the access
     * @return this access
     */
    @NotNull
    public AgentAccess module(@NotNull final String moduleId, @NotNull final ModuleAccess access) {
        this.modules.put(moduleId, access);
        return this;
    }

    /**
     * Allows actions.
     *
     * @param allowed the actions
     * @return this access
     */
    @NotNull
    public AgentAccess allow(@NotNull final Action... allowed) {
        this.actions.addAll(Set.of(allowed));
        return this;
    }

    /**
     * Makes actions wait as suggestions.
     *
     * @param waiting the actions
     * @return this access
     */
    @NotNull
    public AgentAccess suggest(@NotNull final Action... waiting) {
        this.suggested.addAll(Set.of(waiting));
        return this;
    }

    /**
     * Narrows a scope by the person's own rules.
     *
     * @param moduleId the module
     * @param scopeId  the scope
     * @param values   the allowed values
     * @return this access
     */
    @NotNull
    public AgentAccess personScope(@NotNull final String moduleId,
                                   @NotNull final String scopeId,
                                   @NotNull final String... values) {
        this.personScopes.computeIfAbsent(moduleId, key -> new LinkedHashMap<>()).put(scopeId, Set.of(values));
        return this;
    }

    /**
     * Narrows a scope by the agent's grant.
     *
     * @param moduleId the module
     * @param scopeId  the scope
     * @param values   the allowed values
     * @return this access
     */
    @NotNull
    public AgentAccess agentScope(@NotNull final String moduleId,
                                  @NotNull final String scopeId,
                                  @NotNull final String... values) {
        this.agentScopes.computeIfAbsent(moduleId, key -> new LinkedHashMap<>()).put(scopeId, Set.of(values));
        return this;
    }

    /**
     * Returns the scopes the test narrowed by the person's rules.
     *
     * @param moduleId the module
     * @return the allowed values by scope
     */
    @NotNull
    @Override
    public Map<String, Set<String>> personScopes(@NotNull final String moduleId) {
        return Map.copyOf(this.personScopes.getOrDefault(moduleId, Map.of()));
    }

    /**
     * Returns the scopes the test narrowed by the grant.
     *
     * @param moduleId the module
     * @return the allowed values by scope
     */
    @NotNull
    @Override
    public Map<String, Set<String>> agentScopes(@NotNull final String moduleId) {
        return Map.copyOf(this.agentScopes.getOrDefault(moduleId, Map.of()));
    }

    /**
     * Returns the role the test set.
     *
     * @return the role, or empty
     */
    @NotNull
    @Override
    public Optional<ProjectRole> role() {
        return Optional.ofNullable(this.role);
    }

    /**
     * Returns a module's access.
     *
     * @param moduleId the module
     * @return the access, {@code NONE} for a module the test did not name
     */
    @NotNull
    @Override
    public ModuleAccess module(@NotNull final String moduleId) {
        return this.modules.getOrDefault(moduleId, ModuleAccess.NONE);
    }

    /**
     * Allows an action allowed by the test, on a module the agent may reach; a change needs {@code CHANGE}.
     *
     * @param action the action
     * @param place  the document
     * @return whether the action is allowed
     */
    @Override
    public boolean may(@NotNull final Action action, @NotNull final DocumentPlace place) {
        final ModuleAccess module = this.module(place.moduleId());
        if (this.role == null || module == ModuleAccess.NONE || !this.actions.contains(action)) {
            return false;
        }
        return action == Action.READ || action == Action.COMMENT || module == ModuleAccess.CHANGE;
    }

    /**
     * Allows every scope value.
     *
     * @param place the document
     * @param touch the values
     * @return {@code true}
     */
    @Override
    public boolean mayTouch(@NotNull final DocumentPlace place, @NotNull final ScopeTouch touch) {
        return true;
    }

    /**
     * Has no folder lens.
     *
     * @return never
     * @throws UnsupportedOperationException always
     */
    @NotNull
    @Override
    public FolderLens folders() {
        throw new UnsupportedOperationException("The test access has no folder lens");
    }

    /**
     * Names no agent.
     *
     * @return {@code null}
     */
    @Nullable
    @Override
    public AgentRef agent() {
        return null;
    }

    /**
     * Tells whether the test made an action wait.
     *
     * @param action the action
     * @param place  the document
     * @return whether it waits
     */
    @Override
    public boolean mustSuggest(@NotNull final Action action, @NotNull final DocumentPlace place) {
        return this.suggested.contains(action);
    }
}
