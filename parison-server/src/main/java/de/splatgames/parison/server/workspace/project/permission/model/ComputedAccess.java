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

import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.workspace.project.permission.AccessWay;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleRule;
import de.splatgames.parison.server.workspace.project.permission.ScopeRule;
import de.splatgames.parison.server.workspace.project.permission.ScopeTouch;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The effective access {@link AccessModel#compute(AccessFacts)} returns.
 *
 * <p>Every answer is computed from the facts when asked; the facts are immutable, so the access is too.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class ComputedAccess implements EffectiveAccess {

    /**
     * The facts.
     */
    @NotNull
    private final AccessFacts facts;

    /**
     * The person's role, or {@code null} if they do not reach the project.
     */
    @Nullable
    private final ProjectRole personRole;

    /**
     * Whether the person is exempt from module, scope and folder rules.
     */
    private final boolean exempt;

    /**
     * The agent's project grant, or {@code null} for a person or an agent that may not act in the project.
     */
    @Nullable
    private final ProjectGrant grant;

    /**
     * Whether the actor is an agent that may not act in the project at all.
     */
    private final boolean barred;

    /**
     * The lens, narrowed for an agent.
     */
    @NotNull
    private final FolderLens lens;

    /**
     * Computes the parts every answer needs.
     *
     * @param facts the facts
     */
    ComputedAccess(@NotNull final AccessFacts facts) {
        this.facts = facts;
        ProjectRole role = facts.administrator() ? ProjectRole.OWNER : null;
        for (final PersonWay way : facts.ways()) {
            if (role == null || way.role().compareTo(role) > 0) {
                role = way.role();
            }
        }
        this.personRole = role;
        this.exempt = role != null && role.includes(ProjectRole.ADMIN);
        final AgentFacts agent = facts.agent();
        if (agent == null) {
            this.grant = null;
            this.barred = false;
            this.lens = role == null ? FolderLens.none(facts.projectId()) : facts.lens();
        } else {
            final boolean acts = role != null && agent.usable() && agent.grant() != null
                    && agent.policy().agentsAllowed();
            this.barred = !acts;
            this.grant = acts ? agent.grant() : null;
            if (this.grant == null) {
                this.lens = FolderLens.none(facts.projectId());
            } else {
                final ProjectRole agentRole = AccessModel.lower(role, AccessModel.agentRoleCap(this.grant,
                        agent.policy()));
                final boolean folderLimited = this.grant.folderIds().isPresent();
                final boolean mayChange = agentRole.includes(ProjectRole.EDITOR)
                        && (folderLimited || this.grant.documentIds().isEmpty());
                this.lens = facts.lens().narrowed(agentRole, this.grant.folderIds().orElse(null), agent.along(),
                        this.grant.documentIds().orElse(Set.of()), mayChange);
            }
        }
    }

    /**
     * Returns the role: the person's highest, capped for an agent by what its grant and the policy allow.
     *
     * @return the role, or empty if the person does not reach the project or the agent may not act in it
     */
    @Override
    @NotNull
    public Optional<ProjectRole> role() {
        if (this.personRole == null || this.barred) {
            return Optional.empty();
        }
        final AgentFacts agent = this.facts.agent();
        if (agent == null || this.grant == null) {
            return Optional.of(this.personRole);
        }
        return Optional.of(AccessModel.lower(this.personRole, AccessModel.agentRoleCap(this.grant, agent.policy())));
    }

    /**
     * Returns how far the actor may go in a module.
     *
     * @param moduleId the module's id
     * @return the highest over the person's ways, at most {@code READ} for a module the project turned off, and for an
     *         agent at most what its grant and the policy allow
     */
    @Override
    @NotNull
    public ModuleAccess module(@NotNull final String moduleId) {
        Objects.requireNonNull(moduleId, "moduleId");
        ModuleAccess access = this.personModule(moduleId);
        if (!this.facts.enabledModules().contains(moduleId)) {
            access = AccessModel.lower(access, ModuleAccess.READ);
        }
        if (this.facts.agent() != null) {
            access = this.grant == null ? ModuleAccess.NONE
                    : AccessModel.lower(access, AccessModel.agentModuleCap(this.agentActions(moduleId)));
        }
        return access;
    }

    /**
     * Tells whether the actor may do something to a document.
     *
     * @param action the action
     * @param place  where the document sits
     * @return {@code true} if the person may, and for an agent its grant reaches the document and lists the action
     *         and reading, and the policy allows both
     */
    @Override
    public boolean may(@NotNull final Action action, @NotNull final DocumentPlace place) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(place, "place");
        if (!this.personMay(action, place)) {
            return false;
        }
        if (this.facts.agent() == null) {
            return true;
        }
        if (this.grant == null) {
            return false;
        }
        final ModuleGrant module = this.grant.modules().get(place.moduleId());
        final Set<Action> actions = this.agentActions(place.moduleId());
        return module != null && module.reaches(place.typeName()) && actions.contains(Action.READ)
                && actions.contains(action) && this.agentReaches(place);
    }

    /**
     * Tells whether the actor may make a change that touches some scope values.
     *
     * @param place where the document sits
     * @param touch the scope values the change touches
     * @return {@code true} if one of the person's ways changes the module and admits every touched value (always for
     *         the exempt), and for an agent its grant changes the module and admits them too
     */
    @Override
    public boolean mayTouch(@NotNull final DocumentPlace place, @NotNull final ScopeTouch touch) {
        Objects.requireNonNull(place, "place");
        Objects.requireNonNull(touch, "touch");
        if (!this.personMayTouch(place, touch)) {
            return false;
        }
        if (this.facts.agent() == null) {
            return true;
        }
        if (this.grant == null) {
            return false;
        }
        final ModuleGrant module = this.grant.modules().get(place.moduleId());
        if (module == null || AccessModel.agentModuleCap(this.agentActions(place.moduleId())) != ModuleAccess.CHANGE) {
            return false;
        }
        for (final Map.Entry<String, Set<String>> touched : touch.values().entrySet()) {
            final List<String> allowed = module.scopes().get(touched.getKey());
            if (allowed != null && !allowed.containsAll(touched.getValue())) {
                return false;
            }
        }
        return touch.whole().stream().noneMatch(module.scopes()::containsKey);
    }

    /**
     * Returns the folder lens.
     *
     * @return the person's lens, narrowed for an agent; a lens of nothing for an actor who does not reach the project
     */
    @Override
    @NotNull
    public FolderLens folders() {
        return this.lens;
    }

    /**
     * Returns the agent.
     *
     * @return the agent, or {@code null} for a person acting themselves
     */
    @Override
    @Nullable
    public AgentRef agent() {
        final AgentFacts agent = this.facts.agent();
        return agent == null ? null : agent.agent();
    }

    /**
     * Tells whether an agent's edit must wait for a person: if its connection's mode or the policy's loosest mode
     * says so. The two are joined, so the policy only ever adds suggestions.
     *
     * @param action the action
     * @param place  where the document sits
     * @return {@code true} if the edit becomes a suggestion; {@code false} for a person and for reading and commenting
     */
    @Override
    public boolean mustSuggest(@NotNull final Action action, @NotNull final DocumentPlace place) {
        Objects.requireNonNull(action, "action");
        Objects.requireNonNull(place, "place");
        final AgentFacts agent = this.facts.agent();
        if (agent == null || !AccessModel.WRITES.contains(action)) {
            return false;
        }
        final ModuleGrant module = this.grant == null ? null : this.grant.modules().get(place.moduleId());
        return AccessModel.suggests(agent.mode(), action, module)
                || AccessModel.suggests(agent.policy().loosestMode(), action, module);
    }

    /**
     * Returns the scopes the person's own rules narrow in a module: those every way that changes the module narrows,
     * each with the values any of those ways allows.
     *
     * @param moduleId the module
     * @return the allowed values by scope; empty for the exempt and for a person no way of whom changes the module
     */
    @NotNull
    @Override
    public Map<String, Set<String>> personScopes(@NotNull final String moduleId) {
        Objects.requireNonNull(moduleId, "moduleId");
        if (this.personRole == null || this.exempt) {
            return Map.of();
        }
        final List<AccessWay> changing = new ArrayList<>();
        for (final PersonWay way : this.facts.ways()) {
            if (this.wayModule(way, moduleId) == ModuleAccess.CHANGE) {
                if (way.way() == null) {
                    return Map.of();
                }
                changing.add(way.way());
            }
        }
        if (changing.isEmpty()) {
            return Map.of();
        }
        final Map<String, Set<String>> narrowed = new TreeMap<>();
        final Set<String> scopeIds = new TreeSet<>();
        for (final ScopeRule rule : this.facts.scopeRules()) {
            if (rule.moduleId().equals(moduleId) && changing.contains(rule.way())) {
                scopeIds.add(rule.scopeId());
            }
        }
        for (final String scopeId : scopeIds) {
            final Set<String> union = new TreeSet<>();
            boolean everyWay = true;
            for (final AccessWay way : changing) {
                final Optional<ScopeRule> rule = this.facts.scopeRules().stream().filter(candidate -> candidate.way()
                        .equals(way) && candidate.moduleId().equals(moduleId) && candidate.scopeId().equals(scopeId))
                        .findFirst();
                if (rule.isEmpty()) {
                    everyWay = false;
                    break;
                }
                union.addAll(rule.get().values());
            }
            if (everyWay) {
                narrowed.put(scopeId, Collections.unmodifiableSet(union));
            }
        }
        return Collections.unmodifiableMap(narrowed);
    }

    /**
     * Returns the scopes the agent's grant narrows in a module.
     *
     * @param moduleId the module
     * @return the allowed values by scope; empty for a person and for an agent without a grant of the module
     */
    @NotNull
    @Override
    public Map<String, Set<String>> agentScopes(@NotNull final String moduleId) {
        Objects.requireNonNull(moduleId, "moduleId");
        final ModuleGrant module = this.facts.agent() == null || this.grant == null ? null
                : this.grant.modules().get(moduleId);
        if (module == null) {
            return Map.of();
        }
        final Map<String, Set<String>> narrowed = new TreeMap<>();
        module.scopes().forEach((scope, values) -> narrowed.put(scope, Collections.unmodifiableSet(
                new TreeSet<>(values))));
        return Collections.unmodifiableMap(narrowed);
    }

    /**
     * Returns the person's own access to a module, before the module's switch and before an agent's narrowing.
     *
     * @param moduleId the module
     * @return the highest over the person's ways
     */
    @NotNull
    private ModuleAccess personModule(@NotNull final String moduleId) {
        if (this.personRole == null) {
            return ModuleAccess.NONE;
        }
        if (this.exempt) {
            return ModuleAccess.CHANGE;
        }
        ModuleAccess best = ModuleAccess.NONE;
        for (final PersonWay way : this.facts.ways()) {
            final ModuleAccess access = this.wayModule(way, moduleId);
            if (access.compareTo(best) > 0) {
                best = access;
            }
        }
        return best;
    }

    /**
     * Returns what one way allows in a module: its role read as module access, narrowed by its module rule, and
     * narrowed to reading when one of its scope rules allows no value.
     *
     * @param way      the way
     * @param moduleId the module
     * @return the access
     */
    @NotNull
    private ModuleAccess wayModule(@NotNull final PersonWay way, @NotNull final String moduleId) {
        ModuleAccess access = AccessModel.roleAccess(way.role());
        final AccessWay named = way.way();
        if (named == null) {
            return access;
        }
        for (final ModuleRule rule : this.facts.moduleRules()) {
            if (rule.way().equals(named) && rule.moduleId().equals(moduleId)) {
                access = AccessModel.lower(access, rule.access());
            }
        }
        if (access == ModuleAccess.CHANGE) {
            for (final ScopeRule rule : this.facts.scopeRules()) {
                if (rule.way().equals(named) && rule.moduleId().equals(moduleId) && rule.values().isEmpty()) {
                    return ModuleAccess.READ;
                }
            }
        }
        return access;
    }

    /**
     * Tells whether the person may do something to a document, before an agent's narrowing.
     *
     * @param action the action
     * @param place  where the document sits
     * @return {@code true} if role, module rules, the module's switch and folder rules allow it
     */
    private boolean personMay(@NotNull final Action action, @NotNull final DocumentPlace place) {
        if (this.personRole == null || !place.projectId().equals(this.facts.projectId())) {
            return false;
        }
        final FolderLens own = this.facts.lens();
        final String moduleId = place.moduleId();
        return switch (action) {
            case READ -> this.personModule(moduleId) != ModuleAccess.NONE && own.sees(place.folderId());
            case COMMENT -> this.personComments(moduleId) && own.sees(place.folderId());
            case ADD, CHANGE, DELETE -> this.personModule(moduleId) == ModuleAccess.CHANGE
                    && this.facts.enabledModules().contains(moduleId) && own.changes(place.folderId());
        };
    }

    /**
     * Tells whether the person may comment in a module: through a way whose role comments and whose module rule
     * leaves the module readable.
     *
     * @param moduleId the module
     * @return {@code true} if a way allows it, or the person is exempt
     */
    private boolean personComments(@NotNull final String moduleId) {
        if (this.exempt) {
            return true;
        }
        for (final PersonWay way : this.facts.ways()) {
            if (way.role().includes(ProjectRole.COMMENTER) && this.wayModule(way, moduleId) != ModuleAccess.NONE) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tells whether the person may make a change touching some scope values, before an agent's narrowing: through
     * one way that changes the module and whose scope rules allow every touched value.
     *
     * @param place where the document sits
     * @param touch the touched values
     * @return {@code true} if a single way allows the whole touch, or the person is exempt
     */
    private boolean personMayTouch(@NotNull final DocumentPlace place, @NotNull final ScopeTouch touch) {
        if (this.personRole == null || !place.projectId().equals(this.facts.projectId())
                || !touch.moduleId().equals(place.moduleId())) {
            return false;
        }
        if (this.exempt) {
            return true;
        }
        for (final PersonWay way : this.facts.ways()) {
            if (this.wayModule(way, place.moduleId()) == ModuleAccess.CHANGE && this.wayAdmits(way, touch)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Tells whether one way's scope rules allow every touched value and every scope touched as a whole.
     *
     * @param way   the way
     * @param touch the touched values
     * @return {@code true} if every touched scope is unruled on the way or lists the touched values, and every scope
     *         touched as a whole is unruled on the way
     */
    private boolean wayAdmits(@NotNull final PersonWay way, @NotNull final ScopeTouch touch) {
        final AccessWay named = way.way();
        if (named == null) {
            return true;
        }
        for (final ScopeRule rule : this.facts.scopeRules()) {
            if (!rule.way().equals(named) || !rule.moduleId().equals(touch.moduleId())) {
                continue;
            }
            if (touch.whole().contains(rule.scopeId())) {
                return false;
            }
            final Set<String> touched = touch.values().get(rule.scopeId());
            if (touched != null && !rule.values().containsAll(touched)) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns the actions the agent may take in a module.
     *
     * @param moduleId the module
     * @return the actions; empty without a grant
     */
    @NotNull
    private Set<Action> agentActions(@NotNull final String moduleId) {
        final AgentFacts agent = Objects.requireNonNull(this.facts.agent(), "agent");
        return AccessModel.agentActions(this.grant == null ? null : this.grant.modules().get(moduleId),
                agent.policy());
    }

    /**
     * Tells whether the agent's grant reaches a document by its folders and documents.
     *
     * @param place where the document sits
     * @return {@code true} if both lists are absent, the document is listed, or it sits in or below a listed folder
     */
    private boolean agentReaches(@NotNull final DocumentPlace place) {
        final ProjectGrant granted = Objects.requireNonNull(this.grant, "grant");
        final Optional<Set<UUID>> folders = granted.folderIds();
        final Optional<Set<UUID>> documents = granted.documentIds();
        if (folders.isEmpty() && documents.isEmpty()) {
            return true;
        }
        if (documents.isPresent() && documents.get().contains(place.documentId())) {
            return true;
        }
        if (folders.isEmpty() || place.folderId() == null) {
            return false;
        }
        for (final FolderEntity folder : this.facts.lens().path(place.folderId())) {
            if (folders.get().contains(folder.id())) {
                return true;
            }
        }
        return false;
    }
}
