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

package de.splatgames.parison.server.workspace.project.permission.model;

import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicy;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Computes effective access from facts; the one place the permission rules are written down as code.
 *
 * <p>The rules are those of the {@linkplain de.splatgames.parison.server.workspace.project.permission permission
 * package}. The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AccessModel {

    /**
     * The actions that change a document.
     */
    @NotNull
    static final Set<Action> WRITES = EnumSet.of(Action.ADD, Action.CHANGE, Action.DELETE);

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private AccessModel() {
    }

    /**
     * Computes an actor's effective access.
     *
     * @param facts the facts about the actor and the project
     * @return the access, immutable
     * @throws NullPointerException if {@code facts} is {@code null}
     */
    @NotNull
    public static EffectiveAccess compute(@NotNull final AccessFacts facts) {
        return new ComputedAccess(Objects.requireNonNull(facts, "facts"));
    }

    /**
     * Reads a project role as module access: viewers and commenters read, editors and above change.
     *
     * @param role the role
     * @return the access the role gives in every module
     */
    @NotNull
    public static ModuleAccess roleAccess(@NotNull final ProjectRole role) {
        return role.includes(ProjectRole.EDITOR) ? ModuleAccess.CHANGE : ModuleAccess.READ;
    }

    /**
     * Returns the lower of two module accesses.
     *
     * @param left  one access
     * @param right the other
     * @return the narrower
     */
    @NotNull
    static ModuleAccess lower(@NotNull final ModuleAccess left, @NotNull final ModuleAccess right) {
        return left.compareTo(right) <= 0 ? left : right;
    }

    /**
     * Returns the lower of two roles.
     *
     * @param left  one role
     * @param right the other
     * @return the lower
     */
    @NotNull
    static ProjectRole lower(@NotNull final ProjectRole left, @NotNull final ProjectRole right) {
        return left.compareTo(right) <= 0 ? left : right;
    }

    /**
     * Returns the actions an agent may take in one module: those its module grant lists and the project's policy
     * allows.
     *
     * @param grant  the module grant, or {@code null} if the module is not granted
     * @param policy the project's agent policy
     * @return the actions; empty for a module not granted
     */
    @NotNull
    static Set<Action> agentActions(@Nullable final ModuleGrant grant, @NotNull final AgentPolicy policy) {
        final EnumSet<Action> actions = EnumSet.noneOf(Action.class);
        if (grant != null) {
            actions.addAll(grant.actions());
            actions.retainAll(policy.actions());
        }
        return actions;
    }

    /**
     * Returns the most an agent may reach in one module by its grant and the policy alone.
     *
     * @param actions the agent's actions in the module
     * @return {@code NONE} without reading, {@code CHANGE} with reading and a change, else {@code READ}
     */
    @NotNull
    static ModuleAccess agentModuleCap(@NotNull final Set<Action> actions) {
        if (!actions.contains(Action.READ)) {
            return ModuleAccess.NONE;
        }
        return actions.stream().anyMatch(WRITES::contains) ? ModuleAccess.CHANGE : ModuleAccess.READ;
    }

    /**
     * Returns the highest role an agent acts with in a project by its grant and the policy alone: {@code EDITOR} if
     * it may change a module, {@code COMMENTER} if it may comment in one, else {@code VIEWER}. An agent is never an
     * administrator or owner of a project, so it never changes its settings or members.
     *
     * @param grant  the project grant
     * @param policy the project's agent policy
     * @return the role cap
     */
    @NotNull
    static ProjectRole agentRoleCap(@NotNull final ProjectGrant grant, @NotNull final AgentPolicy policy) {
        ProjectRole cap = ProjectRole.VIEWER;
        for (final ModuleGrant module : grant.modules().values()) {
            final Set<Action> actions = agentActions(module, policy);
            if (agentModuleCap(actions) == ModuleAccess.CHANGE) {
                return ProjectRole.EDITOR;
            }
            if (actions.contains(Action.READ) && actions.contains(Action.COMMENT)) {
                cap = ProjectRole.COMMENTER;
            }
        }
        return cap;
    }

    /**
     * Tells whether a mode makes an edit a suggestion.
     *
     * @param mode   the mode
     * @param action the edit's action, one of {@link #WRITES}
     * @param module the module grant, or {@code null}
     * @return {@code true} if the edit must wait for a person in that mode
     */
    static boolean suggests(@NotNull final AgentMode mode,
                            @NotNull final Action action,
                            @Nullable final ModuleGrant module) {
        return switch (mode) {
            case ACCEPT_ALL -> false;
            case SUGGEST_PER_AREA -> action == Action.DELETE || module == null || module.suggest();
            case SUGGEST_DELICATE -> action != Action.ADD;
            case SUGGEST_FIRST -> true;
        };
    }
}
