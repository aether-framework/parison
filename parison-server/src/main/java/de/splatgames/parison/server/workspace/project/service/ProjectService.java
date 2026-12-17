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

package de.splatgames.parison.server.workspace.project.service;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.manifest.ModuleManifest;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.Names;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.AccountState;
import de.splatgames.parison.server.identity.profile.service.ProfileRules;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationEntity;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationMemberEntity;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationMemberRepository;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamProjectEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamProjectRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamRepository;
import de.splatgames.parison.server.workspace.organization.service.OrganizationRole;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectMemberEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectMemberRepository;
import de.splatgames.parison.server.workspace.project.persistence.ProjectModuleEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectModuleRepository;
import de.splatgames.parison.server.workspace.project.persistence.ProjectRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates, changes and deletes projects, decides which modules a project uses, and who may do what in it.
 *
 * <h2>Access</h2>
 * Every method takes the acting user and checks their {@link ProjectRole}: reading needs {@code VIEWER}, renaming,
 * modules and members need {@code ADMIN}, managing owners, moving and deleting the project need {@code OWNER}. The
 * role is the effective one of {@link ProjectAccess}: the highest of a direct membership, the roles of the person's
 * teams and, for a project of an organization, {@code OWNER} for the organization's owners. Server administrators act
 * as owners of every project. A user who cannot reach a project gets {@code 404}, as if the project did not exist; a
 * user whose role is too low gets {@code 403}.
 *
 * <h2>Who a project belongs to</h2>
 * A project belongs to an organization or, without one, to the people who are its owners. The creator of a personal
 * project becomes its owner; a project created in an organization belongs to it, and its owners own the project.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>Names and descriptions follow {@link Names}; two projects may have the same name. The creator becomes the
 *       owner.</li>
 *   <li>A change names the version it was based on and fails with {@code 409} if the project changed since.</li>
 *   <li>A module can be enabled only if it is installed and active, and only after the modules it depends on. Enabling
 *       an enabled module changes nothing.</li>
 *   <li>A module can be disabled only while no other enabled module requires it. Disabling keeps the module's
 *       documents: they stay in the project, can be read but not changed while the module is off, and can be changed
 *       again once it is enabled again; see {@link DocumentService}.
 *       Disabling never deletes data.</li>
 *   <li>A project always keeps an owner: the last direct owner of a personal project cannot be removed or demoted. A
 *       project of an organization is owned by the organization's owners, who always exist, so its direct owners may
 *       all go.</li>
 *   <li>Moving a project to another owner ends the roles of teams of any other organization.</li>
 *   <li>Deleting a project deletes its documents, modules and memberships with it.</li>
 * </ul>
 *
 * <p>Every public method runs in its own transaction. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ProjectService {

    /**
     * Stores projects.
     */
    @NotNull
    private final ProjectRepository projects;

    /**
     * Stores which modules projects use.
     */
    @NotNull
    private final ProjectModuleRepository projectModules;

    /**
     * Stores memberships.
     */
    @NotNull
    private final ProjectMemberRepository members;

    /**
     * Stores accounts, to find members by name.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Answers which role a person has in a project.
     */
    @NotNull
    private final ProjectAccess access;

    /**
     * Reads organizations, to create and move projects into them.
     */
    @NotNull
    private final OrganizationRepository organizations;

    /**
     * Reads who belongs to which organization.
     */
    @NotNull
    private final OrganizationMemberRepository organizationMembers;

    /**
     * Reads teams, to keep only the roles of the owning organization's teams.
     */
    @NotNull
    private final TeamRepository teams;

    /**
     * Stores the roles teams have in projects, to end those a move leaves behind.
     */
    @NotNull
    private final TeamProjectRepository teamProjects;

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Writes the security log when somebody's role changes.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param projects       stores projects
     * @param projectModules stores which modules projects use
     * @param members        stores memberships
     * @param users          stores accounts
     * @param access         answers which role a person has in a project
     * @param organizations  reads organizations
     * @param organizationMembers reads who belongs to which organization
     * @param teams          reads teams
     * @param teamProjects   stores the roles teams have in projects
     * @param registry       the installed modules
     * @param events         writes the security log when somebody's role changes
     * @param clock          the source of timestamps
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectService(@NotNull final ProjectRepository projects,
                          @NotNull final ProjectModuleRepository projectModules,
                          @NotNull final ProjectMemberRepository members,
                          @NotNull final UserRepository users,
                          @NotNull final ProjectAccess access,
                          @NotNull final OrganizationRepository organizations,
                          @NotNull final OrganizationMemberRepository organizationMembers,
                          @NotNull final TeamRepository teams,
                          @NotNull final TeamProjectRepository teamProjects,
                          @NotNull final ModuleRegistry registry,
                          @NotNull final SecurityEvents events,
                          @NotNull final Clock clock) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.projectModules = Objects.requireNonNull(projectModules, "projectModules");
        this.members = Objects.requireNonNull(members, "members");
        this.users = Objects.requireNonNull(users, "users");
        this.access = Objects.requireNonNull(access, "access");
        this.organizations = Objects.requireNonNull(organizations, "organizations");
        this.organizationMembers = Objects.requireNonNull(organizationMembers, "organizationMembers");
        this.teams = Objects.requireNonNull(teams, "teams");
        this.teamProjects = Objects.requireNonNull(teamProjects, "teamProjects");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the projects a user may see.
     *
     * @param user the acting user
     * @return every project for administrators, otherwise those the user can reach in any way; newest first
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<ProjectEntity> list(@NotNull final UserEntity user) {
        return user.administrator()
                ? this.projects.findAllByOrderByCreatedAtDescIdDesc()
                : this.projects.findByMember(user.id());
    }

    /**
     * Returns a project the user may see.
     *
     * @param id   the project id
     * @param user the acting user
     * @return the project
     * @throws ApiException with status 404 if the project does not exist or the user is no member
     */
    @NotNull
    @Transactional(readOnly = true)
    public ProjectEntity get(@NotNull final UUID id, @NotNull final UserEntity user) {
        return this.require(id, user, ProjectRole.VIEWER);
    }

    /**
     * Returns a project after checking the user's role in it.
     *
     * @param id      the project id
     * @param user    the acting user
     * @param minimum the role the action needs
     * @return the project
     * @throws ApiException with status 404 if the project does not exist or the user cannot reach it, 403 if the
     *                      user's role is below {@code minimum}
     */
    @NotNull
    @Transactional(readOnly = true)
    public ProjectEntity require(@NotNull final UUID id,
                                 @NotNull final UserEntity user,
                                 @NotNull final ProjectRole minimum) {
        final ProjectEntity project = this.projects.findById(Objects.requireNonNull(id, "id"))
                .orElseThrow(() -> notFound(id));
        final ProjectRole role = this.roleOf(project.id(), user).orElseThrow(() -> notFound(id));
        if (!role.includes(minimum)) {
            throw ApiException.forbidden("This needs the role " + minimum + " in the project; you are " + role);
        }
        return project;
    }

    /**
     * Returns the effective role a user has in a project.
     *
     * @param projectId the project
     * @param user      the user
     * @return the highest role of every way the user reaches the project, {@link ProjectRole#OWNER} for server
     *         administrators, or empty if the user cannot reach it
     * @see ProjectAccess#roleOf(UUID, UserEntity)
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<ProjectRole> roleOf(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        return this.access.roleOf(projectId, user);
    }

    /**
     * Returns the organization a project belongs to; no access check, for callers that checked access already.
     *
     * @param project the project
     * @return the organization, or {@code null} if the project belongs to the people who own it
     */
    @Nullable
    @Transactional(readOnly = true)
    public OrganizationEntity organizationOf(@NotNull final ProjectEntity project) {
        final UUID organizationId = project.organizationId();
        return organizationId == null ? null : this.organizations.findById(organizationId).orElse(null);
    }

    /**
     * Creates a project without modules, with the creator as owner.
     *
     * @param name        the project name, or {@code null} if the request has none
     * @param description the project description; {@code null} or empty for none
     * @param user        the acting user, who becomes the owner
     * @return the new project
     * @throws ApiException with status 422 if the name or the description breaks a rule of {@link Names}
     */
    @NotNull
    @Transactional
    public ProjectEntity create(@Nullable final String name,
                                @Nullable final String description,
                                @NotNull final UserEntity user) {
        return this.create(name, description, null, user);
    }

    /**
     * Creates a project without modules, for the creator or in an organization.
     *
     * <p>A personal project gets its creator as owner. A project in an organization belongs to it: its owners own
     * the project, and the creator, who must be one of them, gets no direct membership.
     *
     * @param name         the project name, or {@code null} if the request has none
     * @param description  the project description; {@code null} or empty for none
     * @param organization the slug of the organization it belongs to, or {@code null} for a personal project
     * @param user         the acting user
     * @return the new project
     * @throws ApiException with status 403 if the user belongs to the organization without owning it, 404 if the
     *                      organization does not exist or the user does not belong to it, 422 if the name or the
     *                      description breaks a rule of {@link Names}
     */
    @NotNull
    @Transactional
    public ProjectEntity create(@Nullable final String name,
                                @Nullable final String description,
                                @Nullable final String organization,
                                @NotNull final UserEntity user) {
        final String checked = Names.require("project name", name);
        final String checkedDescription = Names.description("project description", description);
        final OrganizationEntity owner = organization == null ? null : this.ownedOrganization(organization, user);
        final ProjectEntity project = new ProjectEntity(UUID.fromString(OrderedIds.next(this.clock)),
                checked, checkedDescription, this.clock.instant(), user.id());
        if (owner != null) {
            project.moveTo(owner.id(), project.createdAt(), user.id());
        }
        final ProjectEntity saved = this.projects.save(project);
        if (owner == null) {
            this.members.save(new ProjectMemberEntity(UUID.fromString(OrderedIds.next(this.clock)), saved.id(),
                    user.id(), ProjectRole.OWNER));
        }
        return saved;
    }

    /**
     * Gives a project to an organization or back to the people who own it.
     *
     * <p>The acting user must own the project and, for an organization, own the organization; a project of an
     * organization moves out of it only by an owner of that organization (or a server administrator), so a direct
     * owner of one project cannot take it from the organization's owners. Roles of teams of any
     * other organization end. Giving a project back to people makes the acting user one of its direct owners, so it
     * keeps one. Moving a project to where it is changes nothing.
     *
     * @param id              the project id
     * @param organization    the slug of the organization, or {@code null} for the people who own it
     * @param expectedVersion the version the change is based on, or {@code null} if the request has none
     * @param user            the acting user
     * @return the project
     * @throws ApiException with status 403/404 per the access rules, if the user belongs to the organization without
     *                      owning it, or if the user does not own the organization the project belongs to, 404 if
     *                      the organization does not exist or the user does not belong to it, 409 if the project
     *                      changed since {@code expectedVersion}, 422 if the version is missing
     */
    @NotNull
    @Transactional
    public ProjectEntity moveTo(@NotNull final UUID id,
                                @Nullable final String organization,
                                @Nullable final Long expectedVersion,
                                @NotNull final UserEntity user) {
        final long version = Names.requireVersion(expectedVersion);
        final ProjectEntity project = this.require(id, user, ProjectRole.OWNER);
        if (project.version() != version) {
            throw ApiException.conflict("The project was changed in the meantime (version " + project.version()
                    + ", expected " + version + "); reload it and try again");
        }
        final OrganizationEntity target = organization == null ? null : this.ownedOrganization(organization, user);
        final UUID previous = project.organizationId();
        final UUID next = target == null ? null : target.id();
        if (Objects.equals(previous, next)) {
            return project;
        }
        if (previous != null && !user.administrator()) {
            final OrganizationRole role = this.organizationMembers.findByOrganizationIdAndUserId(previous, user.id())
                    .map(OrganizationMemberEntity::role).orElse(null);
            if (role != OrganizationRole.OWNER) {
                throw ApiException.forbidden("Only owners of the organization move its projects out of it");
            }
        }
        for (final TeamProjectEntity grant : this.teamProjects.findByProjectId(id)) {
            final boolean stays = next != null && this.teams.findById(grant.teamId())
                    .map(team -> team.organizationId().equals(next)).orElse(false);
            if (!stays) {
                this.teamProjects.delete(grant);
            }
        }
        if (next == null) {
            final Optional<ProjectMemberEntity> own = this.members.findByProjectIdAndUserId(id, user.id());
            if (own.isPresent()) {
                own.get().changeRole(ProjectRole.OWNER);
            } else {
                this.members.save(new ProjectMemberEntity(UUID.fromString(OrderedIds.next(this.clock)), id, user.id(),
                        ProjectRole.OWNER));
            }
        }
        project.moveTo(next, this.clock.instant(), user.id());
        final OrganizationEntity before = previous == null ? null : this.organizations.findById(previous).orElse(null);
        this.events.event(SecurityEventKind.PROJECT_MOVED).actor(user).detail("project", id)
                .detail("organization", target == null ? null : target.slug())
                .detail("previousOrganization", before == null ? null : before.slug()).record();
        return this.projects.saveAndFlush(project);
    }

    /**
     * Returns an organization the user owns.
     *
     * @param slug the organization's slug
     * @param user the user
     * @return the organization
     * @throws ApiException with status 404 if it does not exist or the user does not belong to it, 403 if the user
     *                      belongs to it without owning it
     */
    @NotNull
    private OrganizationEntity ownedOrganization(@NotNull final String slug, @NotNull final UserEntity user) {
        final OrganizationEntity organization = this.organizations.findBySlug(slug)
                .orElseThrow(() -> ApiException.notFound("There is no organization " + slug));
        if (user.administrator()) {
            return organization;
        }
        final OrganizationRole role = this.organizationMembers.findByOrganizationIdAndUserId(organization.id(),
                user.id()).map(OrganizationMemberEntity::role)
                .orElseThrow(() -> ApiException.notFound("There is no organization " + slug));
        if (role != OrganizationRole.OWNER) {
            throw ApiException.forbidden("Only owners of " + organization.name() + " add or move projects into it");
        }
        return organization;
    }

    /**
     * Renames a project, changes its description, or both.
     *
     * @param id              the project id
     * @param name            the new name, or {@code null} to keep the name
     * @param description     the new description, the empty text to remove it, or {@code null} to keep it
     * @param expectedVersion the version the change is based on, or {@code null} if the request has none
     * @param user            the acting user, at least {@code ADMIN}
     * @return the changed project
     * @throws ApiException with status 403/404 per the access rules, 409 if the project changed since
     *                      {@code expectedVersion}, 422 if neither a name nor a description is given, or the name,
     *                      the description or the version is invalid or missing
     */
    @NotNull
    @Transactional
    public ProjectEntity update(@NotNull final UUID id,
                                @Nullable final String name,
                                @Nullable final String description,
                                @Nullable final Long expectedVersion,
                                @NotNull final UserEntity user) {
        if (name == null && description == null) {
            throw ApiException.invalid("There is nothing to change; send a name, a description or both");
        }
        final String checked = name == null ? null : Names.require("project name", name);
        final String checkedDescription = Names.description("project description", description);
        final long version = Names.requireVersion(expectedVersion);
        final ProjectEntity project = this.require(id, user, ProjectRole.ADMIN);
        if (project.version() != version) {
            throw ApiException.conflict("The project was changed in the meantime (version " + project.version()
                    + ", expected " + version + "); reload it and try again");
        }
        project.change(checked == null ? project.name() : checked,
                description == null ? project.description() : checkedDescription, this.clock.instant(), user.id());
        return this.projects.saveAndFlush(project);
    }

    /**
     * Deletes a project with its documents.
     *
     * @param id   the project id
     * @param user the acting user, an owner
     * @throws ApiException with status 403/404 per the access rules
     */
    @Transactional
    public void delete(@NotNull final UUID id, @NotNull final UserEntity user) {
        this.projects.delete(this.require(id, user, ProjectRole.OWNER));
    }

    /**
     * Returns the modules a project uses.
     *
     * @param id   the project id
     * @param user the acting user
     * @return the module records, in the order they were enabled
     * @throws ApiException with status 404 per the access rules
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<ProjectModuleEntity> modules(@NotNull final UUID id, @NotNull final UserEntity user) {
        this.require(id, user, ProjectRole.VIEWER);
        return this.projectModules.findByProjectIdOrderByEnabledAtAscModuleIdAsc(id);
    }

    /**
     * Tells whether a project uses a module; no access check, for callers that checked access already.
     *
     * @param id       the project id
     * @param moduleId the module id
     * @return {@code true} if the module is enabled in the project
     */
    @Transactional(readOnly = true)
    public boolean uses(@NotNull final UUID id, @NotNull final String moduleId) {
        return this.projectModules.findByProjectIdAndModuleId(id, moduleId).isPresent();
    }

    /**
     * Enables a module in a project.
     *
     * @param id       the project id
     * @param moduleId the module id text
     * @param user     the acting user, at least {@code ADMIN}
     * @return the record of the enabled module, the existing one if it was enabled already
     * @throws ApiException with status 403/404 per the access rules, 409 if a required dependency is not enabled,
     *                      422 if the module id is malformed or the module is not installed and active
     */
    @NotNull
    @Transactional
    public ProjectModuleEntity enable(@NotNull final UUID id,
                                      @NotNull final String moduleId,
                                      @NotNull final UserEntity user) {
        final ProjectEntity project = this.require(id, user, ProjectRole.ADMIN);
        final InstalledModule module = this.activeModule(moduleId);
        final Optional<ProjectModuleEntity> existing = this.projectModules.findByProjectIdAndModuleId(id, moduleId);
        if (existing.isPresent()) {
            return existing.get();
        }
        for (final ModuleManifest.Dependency dependency : Objects.requireNonNull(module.manifest()).dependencies()) {
            if (!dependency.optional() && !this.uses(id, dependency.module().value())) {
                throw ApiException.conflict("The module " + moduleId + " needs " + dependency.module()
                        + "; enable " + dependency.module() + " first");
            }
        }
        project.touch(this.clock.instant(), user.id());
        return this.projectModules.save(new ProjectModuleEntity(UUID.fromString(OrderedIds.next(this.clock)), id,
                moduleId, this.clock.instant()));
    }

    /**
     * Disables a module in a project.
     *
     * <p>The project's documents of the module stay where they are; see the rules above.
     *
     * @param id       the project id
     * @param moduleId the module id text
     * @param user     the acting user, at least {@code ADMIN}
     * @throws ApiException with status 403/404 per the access rules or if the project does not use the module, 409
     *                      if another enabled module requires it
     */
    @Transactional
    public void disable(@NotNull final UUID id, @NotNull final String moduleId, @NotNull final UserEntity user) {
        final ProjectEntity project = this.require(id, user, ProjectRole.ADMIN);
        final ProjectModuleEntity record = this.projectModules.findByProjectIdAndModuleId(id, moduleId)
                .orElseThrow(() -> ApiException.notFound("Project " + id + " does not use the module " + moduleId));
        for (final ProjectModuleEntity other : this.projectModules.findByProjectIdOrderByEnabledAtAscModuleIdAsc(id)) {
            final boolean dependsOn = this.registry.find(ModuleId.of(other.moduleId()))
                    .map(installed -> Objects.requireNonNull(installed.manifest()).dependencies().stream()
                            .anyMatch(dependency -> !dependency.optional()
                                    && dependency.module().value().equals(moduleId)))
                    .orElse(false);
            if (dependsOn) {
                throw ApiException.conflict("The module " + other.moduleId() + " depends on " + moduleId
                        + "; disable " + other.moduleId() + " first");
            }
        }
        project.touch(this.clock.instant(), user.id());
        this.projectModules.delete(record);
    }

    /**
     * Returns everybody who reaches a project, with their effective role and where it comes from.
     *
     * <p>The list holds the direct members, the members of every team with a role in the project and, for a project
     * of an organization, the organization's owners. A server administrator who reaches the project in none of these
     * ways is not listed.
     *
     * @param id   the project id
     * @param user the acting user
     * @return the people ordered by username
     * @throws ApiException with status 404 per the access rules
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<Member> members(@NotNull final UUID id, @NotNull final UserEntity user) {
        this.require(id, user, ProjectRole.VIEWER);
        final Map<UUID, ProjectMemberEntity> direct = new HashMap<>();
        for (final ProjectMemberEntity member : this.members.findByProjectId(id)) {
            direct.put(member.userId(), member);
        }
        final Map<UUID, List<ProjectAccess.Way>> everyone = this.access.everyone(id);
        final List<Member> people = new ArrayList<>();
        for (final UserEntity person : this.users.findAllById(everyone.keySet())) {
            final List<ProjectAccess.Way> ways = everyone.get(person.id());
            final ProjectMemberEntity membership = direct.get(person.id());
            people.add(new Member(person, ways.getFirst().role(), membership == null ? null : membership.role(),
                    membership == null ? null : suggestionOf(membership), ways,
                    membership == null ? null : membership.accessUntil()));
        }
        people.sort(Comparator.comparing(member -> member.user().username()));
        return people;
    }

    /**
     * Returns what was suggested the acting user would do in a project; no access check, for callers that checked
     * access already.
     *
     * <p>A suggestion made in person, when the user was added as a member, wins. Without one, the suggestion of the
     * first team through which the user reaches the project and that suggests anything counts, in the order of the
     * ways ({@link ProjectAccess#everyone(UUID)}), and names the team.
     *
     * @param id   the project id
     * @param user the person
     * @return the suggestion, or {@code null} if nothing was suggested
     */
    @Nullable
    @Transactional(readOnly = true)
    public Suggestion suggestionFor(@NotNull final UUID id, @NotNull final UserEntity user) {
        final Suggestion direct = this.members.findByProjectIdAndUserId(id, user.id())
                .map(ProjectService::suggestionOf).orElse(null);
        if (direct != null) {
            return direct;
        }
        for (final ProjectAccess.Way way : this.access.everyone(id).getOrDefault(user.id(), List.of())) {
            final TeamEntity team = way.team();
            if (way.source() != AccessSource.TEAM || team == null) {
                continue;
            }
            final List<String> activities = JsonText.readStrings(team.suggestedActivities());
            if (activities != null || team.suggestedLanguage() != null) {
                return new Suggestion(activities == null ? List.of() : activities, team.suggestedLanguage(),
                        team.name());
            }
        }
        return null;
    }

    /**
     * Adds a member or changes a member's role, keeping what was suggested to them.
     *
     * @param id       the project id
     * @param username the member's login name
     * @param role     the role, or {@code null} if the request has none
     * @param user     the acting user: {@code ADMIN} for roles below owner, {@code OWNER} to grant or revoke owner
     * @return the membership
     * @throws ApiException as {@link #setMember(UUID, String, ProjectRole, Suggestion, UserEntity)} does
     */
    @NotNull
    @Transactional
    public Member setMember(@NotNull final UUID id,
                            @NotNull final String username,
                            @Nullable final ProjectRole role,
                            @NotNull final UserEntity user) {
        return this.setMember(id, username, role, null, user);
    }

    /**
     * Adds a member or changes a member's role, and optionally what they are suggested to do.
     *
     * <p>A suggestion is what the inviter thinks the member will do, such as translating into Japanese. It is shown to
     * the member as a suggestion only; their own choice lives in their profile and is never changed by it.
     *
     * @param id         the project id
     * @param username   the member's login name
     * @param role       the role, or {@code null} if the request has none
     * @param suggestion the new suggestion, one with no activities and no language to remove it, or {@code null} to
     *                   keep the current one
     * @param user       the acting user: {@code ADMIN} for roles below owner, {@code OWNER} to grant or revoke owner
     * @return the membership
     * @throws ApiException with status 403/404 per the access rules or if no account has the name, 409 if the change
     *                      would leave the project without owner, 422 if the role is missing or the suggestion names a
     *                      malformed activity or language
     */
    @NotNull
    @Transactional
    public Member setMember(@NotNull final UUID id,
                            @NotNull final String username,
                            @Nullable final ProjectRole role,
                            @Nullable final Suggestion suggestion,
                            @NotNull final UserEntity user) {
        if (role == null) {
            throw ApiException.invalid("The role is missing; use VIEWER, COMMENTER, EDITOR, ADMIN or OWNER");
        }
        final List<String> activities = suggestion == null ? null
                : ProfileRules.activities(suggestion.activities());
        final String language = suggestion == null ? null : ProfileRules.language(suggestion.language());
        this.require(id, user, ProjectRole.ADMIN);
        final UserEntity member = this.users.findByUsername(username)
                .orElseThrow(() -> ApiException.notFound("There is no user " + username));
        final Optional<ProjectMemberEntity> existing = this.members.findByProjectIdAndUserId(id, member.id());
        if (existing.isEmpty() && member.state() == AccountState.DISABLED) {
            throw ApiException.conflict(member.displayName() + "'s account is disabled; an administrator has to "
                    + "enable it before " + member.displayName() + " can join a project");
        }
        final boolean touchesOwner = role == ProjectRole.OWNER
                || existing.map(entity -> entity.role() == ProjectRole.OWNER).orElse(false);
        if (touchesOwner) {
            this.require(id, user, ProjectRole.OWNER);
        }
        if (existing.isPresent()) {
            final ProjectMemberEntity entity = existing.get();
            if (entity.role() == ProjectRole.OWNER && role != ProjectRole.OWNER) {
                this.requireAnotherOwner(id);
            }
            final ProjectRole previous = entity.role();
            entity.changeRole(role);
            if (previous != role) {
                this.events.event(SecurityEventKind.PROJECT_ROLE_CHANGED).actor(user).subject(member)
                        .detail("project", id).detail("role", role).detail("previousRole", previous).record();
            }
            suggest(entity, suggestion, activities, language);
            final ProjectMemberEntity saved = this.members.saveAndFlush(entity);
            return this.memberOf(id, member, saved);
        }
        final ProjectMemberEntity created = new ProjectMemberEntity(UUID.fromString(OrderedIds.next(this.clock)), id,
                member.id(), role);
        suggest(created, suggestion, activities, language);
        this.members.save(created);
        this.events.event(SecurityEventKind.PROJECT_ROLE_CHANGED).actor(user).subject(member).detail("project", id)
                .detail("role", role).record();
        this.members.flush();
        return this.memberOf(id, member, created);
    }

    /**
     * Describes a direct member with every way they reach the project.
     *
     * @param id         the project id
     * @param member     the member's account
     * @param membership the stored direct membership, flushed so the access view sees it
     * @return the member
     */
    @NotNull
    private Member memberOf(@NotNull final UUID id,
                            @NotNull final UserEntity member,
                            @NotNull final ProjectMemberEntity membership) {
        final List<ProjectAccess.Way> ways = this.access.everyone(id).getOrDefault(member.id(),
                List.of(new ProjectAccess.Way(AccessSource.DIRECT, membership.role(), null, null)));
        return new Member(member, ways.getFirst().role(), membership.role(), suggestionOf(membership), ways,
                membership.accessUntil());
    }

    /**
     * Stores a checked suggestion on a membership.
     *
     * @param entity     the membership
     * @param suggestion the suggestion as sent, or {@code null} to keep the current one
     * @param activities its checked activities
     * @param language   its checked language
     */
    private static void suggest(@NotNull final ProjectMemberEntity entity,
                                @Nullable final Suggestion suggestion,
                                @Nullable final List<String> activities,
                                @Nullable final String language) {
        if (suggestion == null) {
            return;
        }
        final boolean none = (activities == null || activities.isEmpty()) && language == null;
        entity.suggest(none || activities == null ? null : JsonText.writeStrings(activities),
                none ? null : language);
    }

    /**
     * Reads the suggestion of a membership.
     *
     * @param entity the membership
     * @return the suggestion, or {@code null} if nothing was suggested
     */
    @Nullable
    private static Suggestion suggestionOf(@NotNull final ProjectMemberEntity entity) {
        final List<String> activities = JsonText.readStrings(entity.suggestedActivities());
        if (activities == null && entity.suggestedLanguage() == null) {
            return null;
        }
        return new Suggestion(activities == null ? List.of() : activities, entity.suggestedLanguage());
    }

    /**
     * Removes a member from a project; members may also remove themselves.
     *
     * @param id       the project id
     * @param username the member's login name
     * @param user     the acting user: the member themselves, {@code ADMIN} for others, {@code OWNER} for owners
     * @throws ApiException with status 403/404 per the access rules or if the user is no member, 409 if the member is
     *                      the last owner
     */
    @Transactional
    public void removeMember(@NotNull final UUID id, @NotNull final String username, @NotNull final UserEntity user) {
        this.require(id, user, ProjectRole.VIEWER);
        final UserEntity member = this.users.findByUsername(username)
                .orElseThrow(() -> ApiException.notFound("There is no user " + username));
        final Optional<ProjectMemberEntity> found = this.members.findByProjectIdAndUserId(id, member.id());
        if (found.isEmpty()) {
            final List<ProjectAccess.Way> ways = this.access.everyone(id).getOrDefault(member.id(), List.of());
            if (!ways.isEmpty()) {
                throw ApiException.conflict(cameThrough(member, ways.getFirst()));
            }
            throw ApiException.notFound(username + " is no member of project " + id);
        }
        final ProjectMemberEntity entity = found.get();
        if (!member.id().equals(user.id())) {
            this.require(id, user, entity.role() == ProjectRole.OWNER ? ProjectRole.OWNER : ProjectRole.ADMIN);
        }
        if (entity.role() == ProjectRole.OWNER) {
            this.requireAnotherOwner(id);
        }
        this.members.delete(entity);
        this.events.event(SecurityEventKind.PROJECT_MEMBER_REMOVED).actor(user).subject(member).detail("project", id)
                .detail("role", entity.role()).record();
    }

    /**
     * Explains that a person reaches a project without being a direct member, and where that changes.
     *
     * @param member the person
     * @param way    the way that gives them their role
     * @return the sentence
     */
    @NotNull
    private static String cameThrough(@NotNull final UserEntity member, @NotNull final ProjectAccess.Way way) {
        final TeamEntity team = way.team();
        final OrganizationEntity organization = way.organization();
        if (team != null) {
            return member.displayName() + " works on the project through the team " + team.name()
                    + "; remove them from the team, or the team from the project";
        }
        return member.displayName() + " owns the project as an owner of "
                + (organization == null ? "its organization" : organization.name())
                + "; only a change in the organization ends that";
    }

    /**
     * Checks that a project keeps an owner when one of its direct owners goes.
     *
     * <p>A project of an organization always keeps the organization's owners, so only a personal project is checked.
     *
     * @param id the project id
     * @throws ApiException with status 409 if it is a personal project with only one direct owner
     */
    private void requireAnotherOwner(@NotNull final UUID id) {
        final boolean organizationOwned = this.projects.findById(id).map(ProjectEntity::organizationId)
                .isPresent();
        if (!organizationOwned && this.members.countByProjectIdAndRole(id, ProjectRole.OWNER) <= 1) {
            throw ApiException.conflict("The project needs an owner; make someone else owner first");
        }
    }

    /**
     * Returns an installed, active module.
     *
     * @param moduleId the module id text
     * @return the module
     * @throws ApiException with status 422 if the id is malformed or no active module has it
     */
    @NotNull
    private InstalledModule activeModule(@NotNull final String moduleId) {
        if (!ModuleId.isValid(moduleId)) {
            throw ApiException.invalid("\"" + moduleId + "\" is not a valid module id");
        }
        return this.registry.find(ModuleId.of(moduleId)).orElseThrow(() -> ApiException.invalid("The module "
                + moduleId + " is not installed on this server or failed to load"));
    }

    /**
     * Returns the answer for a project that does not exist or must not be seen.
     *
     * @param id the project id
     * @return the {@code 404} exception
     */
    @NotNull
    private static ApiException notFound(@NotNull final UUID id) {
        return ApiException.notFound("Project " + id + " does not exist");
    }

    /**
     * A person who reaches a project.
     *
     * @param user       the person's account
     * @param role       the person's effective role, the highest of {@code ways}
     * @param directRole the role of the person's direct membership, or {@code null} if they reach the project only
     *                   through teams or an organization
     * @param suggestion what the person who added them suggested they would do, or {@code null} if nothing
     * @param ways       every way the person reaches the project, highest role first; never empty
     * @param endsAt     the last day of the person's direct membership, inclusive, or {@code null} without an end
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Member(@NotNull UserEntity user,
                         @NotNull ProjectRole role,
                         @Nullable ProjectRole directRole,
                         @Nullable Suggestion suggestion,
                         @NotNull @Unmodifiable List<ProjectAccess.Way> ways,
                         @Nullable LocalDate endsAt) {

        /**
         * Copies the ways.
         *
         * @throws NullPointerException if {@code ways} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Member {
            ways = List.copyOf(ways);
        }
    }

    /**
     * What the person who added a member, or a team, suggested they would do.
     *
     * @param activities the suggested activities, each {@code <module id>:<activity id>}; {@code null} in a request
     *                   means none
     * @param language   the suggested language focus, or {@code null} for none
     * @param team       the name of the team the suggestion comes from, or {@code null} for one made in person
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Suggestion(@Nullable List<String> activities, @Nullable String language, @Nullable String team) {

        /**
         * Creates a suggestion made in person.
         *
         * @param activities the suggested activities, or {@code null} for none
         * @param language   the suggested language focus, or {@code null} for none
         */
        public Suggestion(@Nullable final List<String> activities, @Nullable final String language) {
            this(activities, language, null);
        }
    }
}
