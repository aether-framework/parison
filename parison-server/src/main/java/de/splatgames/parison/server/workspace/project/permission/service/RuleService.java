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
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.platform.modules.agent.scope.ModuleScopes;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.workspace.organization.persistence.TeamProjectRepository;
import de.splatgames.parison.server.workspace.project.permission.AccessChanged;
import de.splatgames.parison.server.workspace.project.permission.AccessWay;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleRule;
import de.splatgames.parison.server.workspace.project.permission.PermissionRules;
import de.splatgames.parison.server.workspace.project.permission.ScopeRule;
import de.splatgames.parison.server.workspace.project.permission.persistence.RuleRows;
import de.splatgames.parison.server.workspace.project.persistence.ProjectAccessEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectAccessRepository;
import de.splatgames.parison.server.workspace.project.service.AccessSource;
import de.splatgames.parison.server.workspace.project.service.ProjectAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Reads and changes the module and scope rules of projects.
 *
 * <h2>Who changes rules</h2>
 * A project's administrators and owners, acting themselves, never through an agent. Only an owner narrows a way that
 * gives {@code OWNER}. Every change goes to the security log as
 * {@link SecurityEventKind#PROJECT_PERMISSIONS_CHANGED}.
 *
 * <h2>Rules whose way is gone</h2>
 * A rule is stored against its way, a membership or a team's assignment, without a foreign key. When the way goes the
 * rule narrows nobody any more, and the next read or change of the project's rules removes it, so a way created again
 * later starts without the old rules.
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class RuleService implements PermissionRules {

    /**
     * What a module or scope id looks like: what modules declare, at most as long as the column.
     */
    @NotNull
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9._-]{0,63}");

    /**
     * The most values one scope rule lists.
     */
    private static final int MOST_VALUES = 500;

    /**
     * The longest scope value.
     */
    private static final int LONGEST_VALUE = 200;

    /**
     * Stores the rules.
     */
    @NotNull
    private final RuleRows rows;

    /**
     * Tells the role of who changes a rule.
     */
    @NotNull
    private final ProjectAccess access;

    /**
     * Reads the ways people reach projects.
     */
    @NotNull
    private final ProjectAccessRepository ways;

    /**
     * Reads teams' assignments.
     */
    @NotNull
    private final TeamProjectRepository teamProjects;

    /**
     * Finds members by username.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Computes effective access for the summaries.
     */
    @NotNull
    private final PermissionService permissions;

    /**
     * Records the changes.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The clock of the changes and of new rule ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * Tells listeners that access in a project changed.
     */
    @NotNull
    private final ApplicationEventPublisher publisher;

    /**
     * Tells which scopes the active modules declare.
     */
    @NotNull
    private final ObjectProvider<ModuleScopes> scopes;

    /**
     * Creates the service.
     *
     * @param rows         stores the rules
     * @param access       tells the role of who changes a rule
     * @param ways         reads the ways people reach projects
     * @param teamProjects reads teams' assignments
     * @param users        finds members by username
     * @param permissions  computes effective access for the summaries
     * @param events       records the changes
     * @param clock        the clock of the changes and of new rule ids
     * @param publisher    tells listeners that access in a project changed
     * @param scopes       tells which scopes the active modules declare
     * @throws NullPointerException if an argument is {@code null}
     */
    public RuleService(@NotNull final RuleRows rows,
                       @NotNull final ProjectAccess access,
                       @NotNull final ProjectAccessRepository ways,
                       @NotNull final TeamProjectRepository teamProjects,
                       @NotNull final UserRepository users,
                       @NotNull final PermissionService permissions,
                       @NotNull final SecurityEvents events,
                       @NotNull final Clock clock,
                       @NotNull final ApplicationEventPublisher publisher,
                       @NotNull final ObjectProvider<ModuleScopes> scopes) {
        this.rows = Objects.requireNonNull(rows, "rows");
        this.access = Objects.requireNonNull(access, "access");
        this.ways = Objects.requireNonNull(ways, "ways");
        this.teamProjects = Objects.requireNonNull(teamProjects, "teamProjects");
        this.users = Objects.requireNonNull(users, "users");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.publisher = Objects.requireNonNull(publisher, "publisher");
        this.scopes = Objects.requireNonNull(scopes, "scopes");
    }

    /**
     * Returns a project's module rules, after removing those whose way is gone.
     *
     * @param projectId the project
     * @return the rules, by way and module
     */
    @Override
    @NotNull
    @Unmodifiable
    @Transactional
    public List<ModuleRule> moduleRules(@NotNull final UUID projectId) {
        this.rows.deleteOrphans(Objects.requireNonNull(projectId, "projectId"));
        return this.rows.moduleRules(projectId);
    }

    /**
     * Returns a project's scope rules, after removing those whose way is gone.
     *
     * @param projectId the project
     * @return the rules, by way, module and scope
     */
    @Override
    @NotNull
    @Unmodifiable
    @Transactional
    public List<ScopeRule> scopeRules(@NotNull final UUID projectId) {
        this.rows.deleteOrphans(Objects.requireNonNull(projectId, "projectId"));
        return this.rows.scopeRules(projectId);
    }

    /**
     * Sets how far a way may go in a module; {@link ModuleAccess#CHANGE} removes the way's rule.
     *
     * @param by       who changes the rule: a project administrator or owner acting themselves
     * @param way      the way
     * @param moduleId the module
     * @param access   the most the way allows in the module
     * @throws ApiException         with status 404 if the way is gone or the person does not reach its project, 403
     *                              if they may not change its rules, 422 if the module id is malformed
     * @throws NullPointerException if an argument is {@code null}
     */
    @Override
    @Transactional
    public void setModuleAccess(@NotNull final Actor by,
                                @NotNull final AccessWay way,
                                @NotNull final String moduleId,
                                @NotNull final ModuleAccess access) {
        Objects.requireNonNull(access, "access");
        final RuleRows.WayRow row = this.manageable(by, way);
        requireId(moduleId, "module");
        this.rows.deleteOrphans(row.projectId());
        if (access == ModuleAccess.CHANGE) {
            this.rows.deleteModuleRule(row.projectId(), way, moduleId);
        } else {
            this.rows.putModuleRule(UUID.fromString(OrderedIds.next(this.clock)), row.projectId(), way, moduleId,
                    access, by.person().id(), this.clock.instant());
        }
        this.log(by, row, moduleId).detail("access", access.name()).record();
        this.publisher.publishEvent(new AccessChanged(row.projectId()));
    }

    /**
     * Sets or removes the values of a module scope a way may change.
     *
     * @param by       who changes the rule: a project administrator or owner acting themselves
     * @param way      the way
     * @param moduleId the module
     * @param scopeId  the scope, declared by the module
     * @param values   the values the way may change, or {@code null} to remove the rule; an empty set allows no change
     *                 in the module at all
     * @throws ApiException         with status 404 if the way is gone or the person does not reach its project, 403
     *                              if they may not change its rules, 422 if an id or a value is malformed or the
     *                              module declares scopes but not this one (a module that declares none yet is not
     *                              checked, so rules can be set before its scopes ship)
     * @throws NullPointerException if an argument other than {@code values} is {@code null}
     */
    @Override
    @Transactional
    public void setScope(@NotNull final Actor by,
                         @NotNull final AccessWay way,
                         @NotNull final String moduleId,
                         @NotNull final String scopeId,
                         @Nullable final Set<String> values) {
        final RuleRows.WayRow row = this.manageable(by, way);
        requireId(moduleId, "module");
        requireId(scopeId, "scope");
        this.rows.deleteOrphans(row.projectId());
        if (values == null) {
            this.rows.deleteScopeRule(row.projectId(), way, moduleId, scopeId);
            this.log(by, row, moduleId).detail("scope", scopeId).record();
            this.publisher.publishEvent(new AccessChanged(row.projectId()));
            return;
        }
        final ModuleScopes declared = this.scopes.getIfAvailable();
        if (declared != null && !declared.declared(moduleId).isEmpty() && declared.find(moduleId, scopeId).isEmpty()) {
            throw ApiException.invalid("The module " + moduleId + " declares no scope " + scopeId);
        }
        if (values.size() > MOST_VALUES) {
            throw ApiException.invalid("A scope rule lists at most " + MOST_VALUES + " values");
        }
        final TreeSet<String> sorted = new TreeSet<>();
        for (final String value : values) {
            if (value == null || value.isBlank() || value.length() > LONGEST_VALUE) {
                throw ApiException.invalid("A scope value is a text of 1 to " + LONGEST_VALUE + " characters");
            }
            sorted.add(value);
        }
        this.rows.putScopeRule(UUID.fromString(OrderedIds.next(this.clock)), row.projectId(), way, moduleId, scopeId,
                sorted, by.person().id(), this.clock.instant());
        this.log(by, row, moduleId).detail("scope", scopeId).detail("values", String.join(",", sorted)).record();
        this.publisher.publishEvent(new AccessChanged(row.projectId()));
    }

    /**
     * Returns a member's direct way into a project.
     *
     * @param projectId the project
     * @param username  the member's username
     * @return the way
     * @throws ApiException with status 404 if the person is no direct member of the project
     */
    @NotNull
    @Transactional(readOnly = true)
    public AccessWay memberWay(@NotNull final UUID projectId, @NotNull final String username) {
        final UserEntity user = this.users.findByUsername(username).orElseThrow(() -> ApiException.notFound(
                "Project " + projectId + " has no member " + username));
        return this.ways.findByProjectIdAndUserId(projectId, user.id()).stream()
                .filter(row -> row.source() == AccessSource.DIRECT).findFirst()
                .map(row -> new AccessWay(AccessSource.DIRECT, row.sourceId()))
                .orElseThrow(() -> ApiException.notFound("Project " + projectId + " has no member " + username));
    }

    /**
     * Returns a team's way into a project.
     *
     * @param projectId the project
     * @param teamId    the team
     * @return the way
     * @throws ApiException with status 404 if the team has no role in the project
     */
    @NotNull
    @Transactional(readOnly = true)
    public AccessWay teamWay(@NotNull final UUID projectId, @NotNull final UUID teamId) {
        return this.teamProjects.findByTeamIdAndProjectId(teamId, projectId)
                .map(row -> new AccessWay(AccessSource.TEAM, row.id()))
                .orElseThrow(() -> ApiException.notFound("Team " + teamId + " has no role in project " + projectId));
    }

    /**
     * Returns what a way is: its project, role and name.
     *
     * @param way the way
     * @return the way's row, or empty if it is gone
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<RuleRows.WayRow> describe(@NotNull final AccessWay way) {
        return this.rows.way(way);
    }

    /**
     * Sums up what a person may do in a project, per module: the module access, and the values they may change per
     * narrowed scope.
     *
     * <p>A module appears when a rule on one of the person's ways names it; any other module is reached with the role
     * alone. A scope appears when every way that changes the module narrows it; its values are those any of those
     * ways allows, each value being changeable on its own.
     *
     * @param projectId the project
     * @param person    the person
     * @return the summary
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public Summary summary(@NotNull final UUID projectId, @NotNull final UserEntity person) {
        final EffectiveAccess effective = this.permissions.of(projectId, Actor.of(person));
        final Optional<ProjectRole> role = effective.role();
        final Map<String, ModuleSummary> modules = new TreeMap<>();
        if (role.isEmpty() || role.get().includes(ProjectRole.ADMIN)) {
            return new Summary(role.orElse(null), modules);
        }
        final List<ProjectAccessEntity> personWays = this.ways.findByProjectIdAndUserId(projectId, person.id());
        final Set<UUID> named = new HashSet<>();
        personWays.forEach(row -> named.add(row.sourceId()));
        final List<ModuleRule> moduleRules = this.rows.moduleRules(projectId, named);
        final List<ScopeRule> scopeRules = this.rows.scopeRules(projectId, named);
        final Set<String> moduleIds = new TreeSet<>();
        moduleRules.forEach(rule -> moduleIds.add(rule.moduleId()));
        scopeRules.forEach(rule -> moduleIds.add(rule.moduleId()));
        for (final String moduleId : moduleIds) {
            final Map<String, List<String>> scopes = new TreeMap<>();
            final Set<String> scopeIds = new TreeSet<>();
            scopeRules.stream().filter(rule -> rule.moduleId().equals(moduleId))
                    .forEach(rule -> scopeIds.add(rule.scopeId()));
            for (final String scopeId : scopeIds) {
                boolean narrowedEverywhere = true;
                final TreeSet<String> union = new TreeSet<>();
                boolean anyChanging = false;
                for (final ProjectAccessEntity row : personWays) {
                    if (!changes(row, moduleId, moduleRules, scopeRules)) {
                        continue;
                    }
                    anyChanging = true;
                    final Optional<ScopeRule> rule = scopeRules.stream().filter(candidate -> candidate.way()
                            .sourceId().equals(row.sourceId()) && candidate.moduleId().equals(moduleId)
                            && candidate.scopeId().equals(scopeId)).findFirst();
                    if (rule.isEmpty()) {
                        narrowedEverywhere = false;
                    } else {
                        union.addAll(rule.get().values());
                    }
                }
                if (anyChanging && narrowedEverywhere) {
                    scopes.put(scopeId, List.copyOf(union));
                }
            }
            modules.put(moduleId, new ModuleSummary(effective.module(moduleId), scopes));
        }
        return new Summary(role.get(), modules);
    }

    /**
     * Sums up what a person may do in a project, for someone who asks.
     *
     * @param projectId the project
     * @param asker     who asks
     * @param username  the person asked about, or {@code null} for the asker
     * @return the summary
     * @throws ApiException with status 404 if the asker or the person does not reach the project, 403 if the asker
     *                      asks about someone else below {@code ADMIN}
     */
    @NotNull
    @Transactional(readOnly = true)
    public Summary summaryFor(@NotNull final UUID projectId,
                              @NotNull final UserEntity asker,
                              @Nullable final String username) {
        if (username == null || username.equals(asker.username())) {
            return this.reached(projectId, this.summary(projectId, asker));
        }
        this.requireRole(projectId, asker, ProjectRole.ADMIN);
        final UserEntity person = this.users.findByUsername(username).orElseThrow(() -> ApiException.notFound(
                "Project " + projectId + " has no member " + username));
        return this.reached(projectId, this.summary(projectId, person));
    }

    /**
     * Lists a project's rules with the names of their ways, for an administrator.
     *
     * @param projectId the project
     * @param asker     who asks
     * @return the module rules and scope rules, each with its way; rules whose way is gone are removed first
     * @throws ApiException with status 404 if the asker does not reach the project, 403 below {@code ADMIN}
     */
    @NotNull
    @Transactional
    public Listing listing(@NotNull final UUID projectId, @NotNull final UserEntity asker) {
        this.requireRole(projectId, asker, ProjectRole.ADMIN);
        final List<Named<ModuleRule>> modules = new ArrayList<>();
        this.moduleRules(projectId).forEach(rule -> this.named(rule.way())
                .ifPresent(way -> modules.add(new Named<>(way, rule))));
        final List<Named<ScopeRule>> scopes = new ArrayList<>();
        this.rows.scopeRules(projectId).forEach(rule -> this.named(rule.way())
                .ifPresent(way -> scopes.add(new Named<>(way, rule))));
        return new Listing(List.copyOf(modules), List.copyOf(scopes));
    }

    /**
     * Sets a member's or a team's module rule for an administrator.
     *
     * @param asker     who changes it
     * @param projectId the project
     * @param username  the member, or {@code null} for a team
     * @param teamId    the team, or {@code null} for a member
     * @param moduleId  the module
     * @param access    the access
     * @throws ApiException as {@link #setModuleAccess(Actor, AccessWay, String, ModuleAccess)} describes
     */
    @Transactional
    public void setModule(@NotNull final UserEntity asker,
                          @NotNull final UUID projectId,
                          @Nullable final String username,
                          @Nullable final UUID teamId,
                          @NotNull final String moduleId,
                          @NotNull final ModuleAccess access) {
        this.requireRole(projectId, asker, ProjectRole.ADMIN);
        this.setModuleAccess(Actor.of(asker), this.wayOf(projectId, username, teamId), moduleId, access);
    }

    /**
     * Sets or removes a member's or a team's scope rule for an administrator.
     *
     * @param asker     who changes it
     * @param projectId the project
     * @param username  the member, or {@code null} for a team
     * @param teamId    the team, or {@code null} for a member
     * @param moduleId  the module
     * @param scopeId   the scope
     * @param values    the values, or {@code null} to remove the rule
     * @throws ApiException as {@link #setScope(Actor, AccessWay, String, String, Set)} describes
     */
    @Transactional
    public void setScopeValues(@NotNull final UserEntity asker,
                               @NotNull final UUID projectId,
                               @Nullable final String username,
                               @Nullable final UUID teamId,
                               @NotNull final String moduleId,
                               @NotNull final String scopeId,
                               @Nullable final Set<String> values) {
        this.requireRole(projectId, asker, ProjectRole.ADMIN);
        this.setScope(Actor.of(asker), this.wayOf(projectId, username, teamId), moduleId, scopeId, values);
    }

    /**
     * Checks the role of someone who asks.
     *
     * @param projectId the project
     * @param asker     who asks
     * @param needed    the role needed
     * @throws ApiException with status 404 if the asker cannot reach the project, 403 if the role is too low
     */
    @Transactional(readOnly = true)
    public void requireRole(@NotNull final UUID projectId,
                            @NotNull final UserEntity asker,
                            @NotNull final ProjectRole needed) {
        final ProjectRole role = this.access.roleOf(projectId, asker).orElseThrow(() -> ApiException.notFound(
                "There is no project " + projectId));
        if (!role.includes(needed)) {
            throw ApiException.forbidden("This needs the role " + needed + " in the project; you are " + role);
        }
    }

    /**
     * Finds the way of a member or a team.
     *
     * @param projectId the project
     * @param username  the member, or {@code null}
     * @param teamId    the team, or {@code null}
     * @return the way
     */
    @NotNull
    private AccessWay wayOf(@NotNull final UUID projectId,
                            @Nullable final String username,
                            @Nullable final UUID teamId) {
        if (username != null) {
            return this.memberWay(projectId, username);
        }
        return this.teamWay(projectId, Objects.requireNonNull(teamId, "teamId"));
    }

    /**
     * Names a way for people.
     *
     * @param way the way
     * @return the named way, or empty if it is gone
     */
    @NotNull
    private Optional<NamedWay> named(@NotNull final AccessWay way) {
        return this.rows.way(way).map(row -> row.way().source() == AccessSource.DIRECT
                ? new NamedWay(AccessSource.DIRECT, row.name(), null, null)
                : new NamedWay(AccessSource.TEAM, null, row.teamId(), row.name()));
    }

    /**
     * Checks that a summary is of someone who reaches the project.
     *
     * @param projectId the project, for the message
     * @param summary   the summary
     * @return the summary
     * @throws ApiException with status 404 if the role is absent
     */
    @NotNull
    private Summary reached(@NotNull final UUID projectId, @NotNull final Summary summary) {
        if (summary.role() == null) {
            throw ApiException.notFound("There is no project " + projectId);
        }
        return summary;
    }

    /**
     * Tells whether one way changes a module, by its role and rules.
     *
     * @param row         the way
     * @param moduleId    the module
     * @param moduleRules the module rules of the person's ways
     * @param scopeRules  the scope rules of the person's ways
     * @return {@code true} if the way's role changes, no module rule narrows it below {@code CHANGE} and no scope rule
     *         of the module allows no value
     */
    private static boolean changes(@NotNull final ProjectAccessEntity row,
                                   @NotNull final String moduleId,
                                   @NotNull final List<ModuleRule> moduleRules,
                                   @NotNull final List<ScopeRule> scopeRules) {
        if (!row.role().includes(ProjectRole.EDITOR)) {
            return false;
        }
        if (row.source() == AccessSource.ORGANIZATION) {
            return true;
        }
        final boolean ruled = moduleRules.stream().anyMatch(rule -> rule.way().sourceId().equals(row.sourceId())
                && rule.moduleId().equals(moduleId) && rule.access() != ModuleAccess.CHANGE);
        final boolean closed = scopeRules.stream().anyMatch(rule -> rule.way().sourceId().equals(row.sourceId())
                && rule.moduleId().equals(moduleId) && rule.values().isEmpty());
        return !ruled && !closed;
    }

    /**
     * Checks that an actor may change a way's rules and returns the way.
     *
     * @param by  who changes
     * @param way the way
     * @return the way's row
     * @throws ApiException with status 404, 403 as {@link #setModuleAccess(Actor, AccessWay, String, ModuleAccess)}
     *                      describes
     */
    @NotNull
    private RuleRows.WayRow manageable(@NotNull final Actor by, @NotNull final AccessWay way) {
        Objects.requireNonNull(by, "by");
        Objects.requireNonNull(way, "way");
        if (by.isAgent()) {
            throw ApiException.forbidden("Agents do not change who may do what in a project");
        }
        final RuleRows.WayRow row = this.rows.way(way).orElseThrow(() -> ApiException.notFound(
                "There is no such member or team in the project"));
        final ProjectRole role = this.access.roleOf(row.projectId(), by.person()).orElseThrow(() ->
                ApiException.notFound("There is no project " + row.projectId()));
        if (!role.includes(ProjectRole.ADMIN)) {
            throw ApiException.forbidden("This needs the role ADMIN in the project; you are " + role);
        }
        if (row.role() == ProjectRole.OWNER && role != ProjectRole.OWNER) {
            throw ApiException.forbidden("Only an owner narrows what another owner may do");
        }
        return row;
    }

    /**
     * Starts the security event of a rule change.
     *
     * @param by       who changed it
     * @param row      the way
     * @param moduleId the module
     * @return the event, to be completed and recorded
     */
    @NotNull
    private SecurityEvents.Entry log(@NotNull final Actor by,
                                     @NotNull final RuleRows.WayRow row,
                                     @NotNull final String moduleId) {
        final SecurityEvents.Entry entry = this.events.event(SecurityEventKind.PROJECT_PERMISSIONS_CHANGED)
                .actor(by.person()).detail("project", row.projectId()).detail("way", row.way().source().name())
                .detail("module", moduleId);
        return row.way().source() == AccessSource.DIRECT ? entry.detail("member", row.name())
                : entry.detail("team", row.name());
    }

    /**
     * Checks an id of a module or scope.
     *
     * @param id   the id
     * @param what what it is, for the message
     * @throws ApiException with status 422 if it is malformed
     */
    private static void requireId(@NotNull final String id, @NotNull final String what) {
        if (!ID.matcher(Objects.requireNonNull(id, what)).matches()) {
            throw ApiException.invalid("\"" + id + "\" is not a " + what + " id");
        }
    }

    /**
     * What a person may do in a project.
     *
     * @param role    the person's role, or {@code null} if they do not reach the project
     * @param modules the narrowed modules, by id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Summary(@Nullable ProjectRole role, @NotNull @Unmodifiable Map<String, ModuleSummary> modules) {

        /**
         * Copies the modules.
         *
         * @throws NullPointerException if {@code modules} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Summary {
            modules = Collections.unmodifiableMap(new TreeMap<>(modules));
        }
    }

    /**
     * What a person may do in one module.
     *
     * @param access the module access
     * @param scopes the values they may change, by narrowed scope id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ModuleSummary(@NotNull ModuleAccess access, @NotNull @Unmodifiable Map<String, List<String>> scopes) {

        /**
         * Copies the scopes.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ModuleSummary {
            Objects.requireNonNull(access, "access");
            final Map<String, List<String>> copy = new TreeMap<>();
            scopes.forEach((scope, values) -> copy.put(scope, List.copyOf(new ArrayList<>(values))));
            scopes = Collections.unmodifiableMap(copy);
        }
    }

    /**
     * A way named for people.
     *
     * @param source   DIRECT or TEAM
     * @param member   the member's username, for a membership
     * @param team     the team's id, for a team
     * @param teamName the team's name, for a team
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record NamedWay(@NotNull AccessSource source,
                           @Nullable String member,
                           @Nullable UUID team,
                           @Nullable String teamName) {
    }

    /**
     * A rule with its named way.
     *
     * @param <R>  the rule type
     * @param way  the way
     * @param rule the rule
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Named<R>(@NotNull NamedWay way, @NotNull R rule) {
    }

    /**
     * A project's rules with their named ways.
     *
     * @param modules the module rules
     * @param scopes  the scope rules
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Listing(@NotNull @Unmodifiable List<Named<ModuleRule>> modules,
                          @NotNull @Unmodifiable List<Named<ScopeRule>> scopes) {
    }
}
