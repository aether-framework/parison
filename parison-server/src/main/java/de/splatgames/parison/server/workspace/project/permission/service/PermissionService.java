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

package de.splatgames.parison.server.workspace.project.permission.service;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.AgentRef;
import de.splatgames.parison.server.content.folder.persistence.FolderEntity;
import de.splatgames.parison.server.content.folder.service.FolderAccess;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.grant.AgentMode;
import de.splatgames.parison.server.identity.agent.grant.ModuleGrant;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.policy.AgentPolicyService;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.AgentConnections;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.workspace.project.permission.AccessWay;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleRule;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import de.splatgames.parison.server.workspace.project.permission.model.AccessFacts;
import de.splatgames.parison.server.workspace.project.permission.model.AccessModel;
import de.splatgames.parison.server.workspace.project.permission.model.AgentFacts;
import de.splatgames.parison.server.workspace.project.permission.model.PersonWay;
import de.splatgames.parison.server.workspace.project.permission.persistence.RuleRows;
import de.splatgames.parison.server.workspace.project.persistence.ProjectAccessEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectAccessRepository;
import de.splatgames.parison.server.workspace.project.persistence.ProjectModuleEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectModuleRepository;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Computes effective access from what is stored now: the person's ways into the project, the rules on those ways, the
 * project's modules and folders and, for an agent, its connection, grant, the installation's agent switch and the
 * project's policy.
 *
 * <p>Nothing is cached: every call reads anew, so a revoked connection, a lost role or a changed rule bites on the next
 * call. An agent is looked up through its connection; a connection that cannot be found (or a server without the
 * connection store) reaches nothing. Every method runs in a read-only transaction. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class PermissionService implements Permissions {

    /**
     * Reads the ways people reach projects.
     */
    @NotNull
    private final ProjectAccessRepository ways;

    /**
     * Reads the rules.
     */
    @NotNull
    private final RuleRows rules;

    /**
     * Reads which modules projects turned on.
     */
    @NotNull
    private final ProjectModuleRepository modules;

    /**
     * Computes people's own folder lenses and row scopes.
     */
    @NotNull
    private final FolderAccess folders;

    /**
     * Reads accounts afresh for agents.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Finds agent connections; absent until the server has an implementation.
     */
    @NotNull
    private final ObjectProvider<AgentConnections> connections;

    /**
     * Reads project agent policies.
     */
    @NotNull
    private final AgentPolicyService policies;

    /**
     * Reads the installation's agent switch.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Lists the modules a project's documents belong to.
     */
    @NotNull
    private final NamedParameterJdbcTemplate jdbc;

    /**
     * Creates the service.
     *
     * @param ways        reads the ways people reach projects
     * @param rules       reads the rules
     * @param modules     reads which modules projects turned on
     * @param folders     computes people's own folder lenses and row scopes
     * @param users       reads accounts afresh for agents
     * @param connections finds agent connections
     * @param policies    reads project agent policies
     * @param settings    reads the installation's agent switch
     * @param jdbc        lists the modules a project's documents belong to
     * @throws NullPointerException if an argument is {@code null}
     */
    public PermissionService(@NotNull final ProjectAccessRepository ways,
                             @NotNull final RuleRows rules,
                             @NotNull final ProjectModuleRepository modules,
                             @NotNull final FolderAccess folders,
                             @NotNull final UserRepository users,
                             @NotNull final ObjectProvider<AgentConnections> connections,
                             @NotNull final AgentPolicyService policies,
                             @NotNull final ServerSettings settings,
                             @NotNull final NamedParameterJdbcTemplate jdbc) {
        this.ways = Objects.requireNonNull(ways, "ways");
        this.rules = Objects.requireNonNull(rules, "rules");
        this.modules = Objects.requireNonNull(modules, "modules");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.users = Objects.requireNonNull(users, "users");
        this.connections = Objects.requireNonNull(connections, "connections");
        this.policies = Objects.requireNonNull(policies, "policies");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.jdbc = Objects.requireNonNull(jdbc, "jdbc");
    }

    /**
     * Computes an actor's access to a project.
     *
     * @param projectId the project
     * @param actor     who acts
     * @return the access; one that allows nothing when the actor may not see the project
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    @NotNull
    @Transactional(readOnly = true)
    public EffectiveAccess of(@NotNull final UUID projectId, @NotNull final Actor actor) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(actor, "actor");
        final AgentRef agent = actor.agent();
        final UserEntity person = agent == null ? actor.person()
                : this.users.findById(actor.person().id()).orElse(null);
        if (person == null) {
            return AccessModel.compute(new AccessFacts(projectId, false, List.of(), List.of(), List.of(), Set.of(),
                    FolderLens.none(projectId), this.agentFacts(projectId, agent, null)));
        }
        final List<PersonWay> personWays = this.ways.findByProjectIdAndUserId(projectId, person.id()).stream()
                .map(row -> new PersonWay(row.source(), row.sourceId(), row.role())).toList();
        final Set<UUID> named = personWays.stream().map(PersonWay::way).filter(Objects::nonNull)
                .map(AccessWay::sourceId).collect(Collectors.toSet());
        final ProjectRole role = person.administrator() ? ProjectRole.OWNER : personWays.stream()
                .map(PersonWay::role).max(Enum::compareTo).orElse(null);
        final FolderLens lens = role == null ? FolderLens.none(projectId)
                : this.folders.personLens(projectId, person, role);
        final Set<String> enabled = this.modules.findByProjectIdOrderByEnabledAtAscModuleIdAsc(projectId).stream()
                .map(ProjectModuleEntity::moduleId).collect(Collectors.toSet());
        return AccessModel.compute(new AccessFacts(projectId, person.administrator(), personWays,
                this.rules.moduleRules(projectId, named), this.rules.scopeRules(projectId, named), enabled, lens,
                agent == null ? null : this.agentFacts(projectId, agent, person)));
    }

    /**
     * Returns the rows of a recorded table an actor sees.
     *
     * <p>For a person: the rows their folder rules let them see, without the modules a module rule hides from them;
     * asked across projects, a module hidden in one of their projects is hidden in all of them, so nothing hidden
     * shows anywhere. For an agent additionally: only the projects its grant reaches, only the folders it reaches in
     * them, no rows at the top of a project whose grant names folders or documents, and never every row, whoever its
     * person is.
     *
     * @param actor     who acts
     * @param projectId the project, or {@code null} for every project the actor sees
     * @return the scope
     * @throws NullPointerException if {@code actor} is {@code null}
     */
    @Override
    @NotNull
    @Transactional(readOnly = true)
    public FolderAccess.RowScope rows(@NotNull final Actor actor, @Nullable final UUID projectId) {
        Objects.requireNonNull(actor, "actor");
        final Set<UUID> reached = new LinkedHashSet<>();
        if (projectId != null) {
            reached.add(projectId);
        } else {
            this.ways.findByUserId(actor.person().id()).stream().map(ProjectAccessEntity::projectId)
                    .forEach(reached::add);
        }
        if (!actor.isAgent()) {
            final FolderAccess.RowScope base = this.folders.personRows(actor.person(), projectId);
            if (base.all()) {
                return base;
            }
            final Set<String> hidden = new HashSet<>();
            for (final UUID project : reached) {
                final EffectiveAccess access = this.of(project, actor);
                if (access.role().isEmpty()) {
                    continue;
                }
                for (final ModuleRule rule : this.rules.moduleRules(project)) {
                    if (access.module(rule.moduleId()) == ModuleAccess.NONE) {
                        hidden.add(rule.moduleId());
                    }
                }
            }
            return new FolderAccess.RowScope(false, base.open(), base.seen(), hidden);
        }
        final Set<UUID> projects = new HashSet<>();
        final Set<UUID> open = new HashSet<>();
        final Set<UUID> seen = new HashSet<>();
        final Set<UUID> rootless = new HashSet<>();
        final Set<String> hidden = new HashSet<>();
        final UserEntity person = this.users.findById(actor.person().id()).orElse(null);
        final Set<UUID> candidates = new LinkedHashSet<>(reached);
        if (person != null && person.administrator() && projectId == null) {
            this.connections(actor).map(AgentConnection::grant).ifPresent(grant -> grant.projects()
                    .forEach(project -> candidates.add(project.project())));
        }
        for (final UUID project : candidates) {
            final EffectiveAccess access = this.of(project, actor);
            final Optional<ProjectGrant> grant = this.connections(actor)
                    .flatMap(connection -> connection.grant().project(project));
            if (access.role().isEmpty() || grant.isEmpty()) {
                continue;
            }
            projects.add(project);
            final FolderLens lens = access.folders();
            final Optional<Set<UUID>> grantedFolders = grant.get().folderIds();
            final boolean listsDocuments = grant.get().documentIds().isPresent();
            if (grantedFolders.isEmpty() && !listsDocuments) {
                final boolean exempt = person != null && (person.administrator() || this.ways
                        .findByProjectIdAndUserId(project, person.id()).stream()
                        .anyMatch(row -> row.role().includes(ProjectRole.ADMIN)));
                if (exempt) {
                    open.add(project);
                } else {
                    seen.addAll(lens.visibleIds());
                }
            } else {
                rootless.add(project);
                grantedFolders.ifPresent(granted -> {
                    for (final UUID folder : lens.visibleIds()) {
                        if (lens.path(folder).stream().map(FolderEntity::id).anyMatch(granted::contains)) {
                            seen.add(folder);
                        }
                    }
                });
            }
            for (final String module : this.modulesOf(project)) {
                if (access.module(module) == ModuleAccess.NONE) {
                    hidden.add(module);
                }
            }
        }
        return new FolderAccess.RowScope(false, open, seen, hidden, projects, rootless);
    }

    /**
     * Collects what narrows an agent.
     *
     * @param projectId the project
     * @param agent     the agent
     * @param person    the person read afresh, or {@code null} if the account is gone
     * @return the facts
     */
    @NotNull
    private AgentFacts agentFacts(@NotNull final UUID projectId,
                                  @NotNull final AgentRef agent,
                                  @Nullable final UserEntity person) {
        final AgentConnections store = this.connections.getIfAvailable();
        final Optional<AgentConnection> connection = store == null ? Optional.empty()
                : store.find(agent.connectionId());
        final boolean usable = person != null && person.active() && connection.isPresent()
                && connection.get().revoked() == null && connection.get().personId().equals(person.id())
                && this.settings.agents().agentsEnabled();
        final ProjectGrant grant = connection.flatMap(found -> found.grant().project(projectId))
                .map(granted -> agent.readOnly() ? reading(granted) : granted).orElse(null);
        return new AgentFacts(agent, usable, connection.map(AgentConnection::mode).orElse(AgentMode.SUGGEST_FIRST),
                grant, this.along(projectId, grant), this.policies.of(projectId));
    }

    /**
     * Returns the folders holding the documents a grant lists by themselves, so the agent's lens sees them when the
     * grant also limits the folders.
     *
     * @param projectId the project
     * @param grant     the grant in the project, or {@code null} if the connection does not reach it
     * @return the folders; empty without a grant, without a list of documents, or without a list of folders, where
     *         the lens is not narrowed by folders at all
     */
    @NotNull
    private Set<UUID> along(@NotNull final UUID projectId, @Nullable final ProjectGrant grant) {
        if (grant == null || grant.folderIds().isEmpty()) {
            return Set.of();
        }
        final Set<UUID> documents = grant.documentIds().orElse(Set.of());
        if (documents.isEmpty()) {
            return Set.of();
        }
        return Set.copyOf(this.jdbc.queryForList("select distinct folder_id from document where project_id = :project"
                + " and id in (:documents) and folder_id is not null", new MapSqlParameterSource("project", projectId)
                .addValue("documents", documents), UUID.class));
    }

    /**
     * Narrows a grant to reading, for an agent whose credential was granted reading only: every module keeps its
     * types and scopes, and of its actions only {@link Action#READ}.
     *
     * @param grant the grant
     * @return the grant that reads at most
     */
    @NotNull
    private static ProjectGrant reading(@NotNull final ProjectGrant grant) {
        final Map<String, ModuleGrant> modules = new HashMap<>();
        grant.modules().forEach((module, granted) -> modules.put(module, new ModuleGrant(granted.types(),
                granted.allows(Action.READ) ? List.of(Action.READ) : List.of(), granted.scopes(),
                granted.suggest())));
        return new ProjectGrant(grant.projectId(), grant.folders(), grant.documents(), modules, false);
    }

    /**
     * Finds an agent's connection.
     *
     * @param actor the actor, an agent
     * @return the connection, or empty
     */
    @NotNull
    private Optional<AgentConnection> connections(@NotNull final Actor actor) {
        final AgentConnections store = this.connections.getIfAvailable();
        final AgentRef agent = actor.agent();
        return store == null || agent == null ? Optional.empty() : store.find(agent.connectionId());
    }

    /**
     * Lists every module a project knows: those it turned on, those its documents belong to and those its rules name.
     *
     * @param projectId the project
     * @return the module ids
     */
    @NotNull
    private Set<String> modulesOf(@NotNull final UUID projectId) {
        final Set<String> known = new HashSet<>(this.jdbc.queryForList("select distinct module_id from document "
                + "where project_id = :project", new MapSqlParameterSource("project", projectId), String.class));
        this.modules.findByProjectIdOrderByEnabledAtAscModuleIdAsc(projectId)
                .forEach(module -> known.add(module.moduleId()));
        this.rules.moduleRules(projectId).forEach(rule -> known.add(rule.moduleId()));
        return known;
    }
}
