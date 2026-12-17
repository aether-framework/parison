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

import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamMemberEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamMemberRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamProjectEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamProjectRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamRepository;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import java.time.Clock;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Gives the teams of a project's organization a role in the project.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>Only a project of an organization gives teams a role, and only teams of that organization.</li>
 *   <li>A team's role is {@code VIEWER}, {@code COMMENTER}, {@code EDITOR} or {@code ADMIN}; teams are never
 *       owners, since the owners of the organization own its projects. A sign-in provider that fills a team can
 *       so never make anyone an owner.</li>
 *   <li>Reading needs {@code VIEWER} in the project; giving, changing and ending a team's role needs
 *       {@code ADMIN}, as members do.</li>
 * </ul>
 *
 * <p>Every public method runs in its own transaction. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectAccess
 */
@Service
public class ProjectTeams {

    /**
     * Applies the project rules.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Reads teams.
     */
    @NotNull
    private final TeamRepository teams;

    /**
     * Stores the roles teams have in projects.
     */
    @NotNull
    private final TeamProjectRepository grants;

    /**
     * Reads who is in which team.
     */
    @NotNull
    private final TeamMemberRepository teamMembers;

    /**
     * Reads accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The source of ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param projects    applies the project rules
     * @param teams       reads teams
     * @param grants      stores the roles teams have in projects
     * @param teamMembers reads who is in which team
     * @param users       reads accounts
     * @param events      writes the security log
     * @param clock       the source of ids
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectTeams(@NotNull final ProjectService projects,
                        @NotNull final TeamRepository teams,
                        @NotNull final TeamProjectRepository grants,
                        @NotNull final TeamMemberRepository teamMembers,
                        @NotNull final UserRepository users,
                        @NotNull final SecurityEvents events,
                        @NotNull final Clock clock) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.teams = Objects.requireNonNull(teams, "teams");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.teamMembers = Objects.requireNonNull(teamMembers, "teamMembers");
        this.users = Objects.requireNonNull(users, "users");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the teams with a role in a project and, for a user who manages it, the organization's other teams.
     *
     * @param projectId the project id
     * @param user      the acting user
     * @return the overview
     * @throws ApiException with status 404 per the project's access rules
     */
    @NotNull
    @Transactional(readOnly = true)
    public Overview overview(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        final ProjectEntity project = this.projects.require(projectId, user, ProjectRole.VIEWER);
        final OrganizationEntity organization = this.projects.organizationOf(project);
        final List<Grant> granted = this.grants.findByProjectId(projectId).stream()
                .map(grant -> this.teams.findById(grant.teamId()).map(team -> this.grantOf(team, grant.role())))
                .flatMap(Optional::stream)
                .sorted(Comparator.comparing(grant -> grant.team().nameKey()))
                .toList();
        final boolean manages = this.projects.roleOf(projectId, user).map(role -> role.includes(ProjectRole.ADMIN))
                .orElse(false);
        final Set<UUID> taken = granted.stream().map(grant -> grant.team().id()).collect(Collectors.toSet());
        final List<TeamEntity> available = organization == null || !manages ? List.of()
                : this.teams.findByOrganizationIdOrderByNameKeyAsc(organization.id()).stream()
                .filter(team -> !taken.contains(team.id())).toList();
        return new Overview(organization, granted, available);
    }

    /**
     * Gives a team a role in a project, or changes it.
     *
     * @param projectId the project id
     * @param teamId    the team id
     * @param role      the role, or {@code null} if the request has none
     * @param user      the acting user, at least {@code ADMIN}
     * @return the team with its role
     * @throws ApiException with status 403/404 per the project's access rules, 404 if the project's organization has
     *                      no such team, 409 if the project belongs to no organization, 422 if the role is missing or
     *                      {@code OWNER}
     */
    @NotNull
    @Transactional
    public Grant set(@NotNull final UUID projectId,
                     @NotNull final UUID teamId,
                     @Nullable final ProjectRole role,
                     @NotNull final UserEntity user) {
        if (role == null || role == ProjectRole.OWNER) {
            throw ApiException.invalid("A team's role is VIEWER, COMMENTER, EDITOR or ADMIN; the owners of the "
                    + "organization own its projects");
        }
        final ProjectEntity project = this.projects.require(projectId, user, ProjectRole.ADMIN);
        final OrganizationEntity organization = this.projects.organizationOf(project);
        if (organization == null) {
            throw ApiException.conflict("Only a project of an organization gives teams a role; move the project to "
                    + "an organization first");
        }
        final TeamEntity team = this.teams.findById(teamId)
                .filter(found -> found.organizationId().equals(organization.id()))
                .orElseThrow(() -> ApiException.notFound(organization.name() + " has no team " + teamId));
        final Optional<TeamProjectEntity> existing = this.grants.findByTeamIdAndProjectId(teamId, projectId);
        final ProjectRole previous = existing.map(TeamProjectEntity::role).orElse(null);
        if (existing.isPresent()) {
            existing.get().changeRole(role);
        } else {
            this.grants.save(new TeamProjectEntity(UUID.fromString(OrderedIds.next(this.clock)), teamId, projectId,
                    role));
        }
        if (previous != role) {
            this.events.event(SecurityEventKind.TEAM_PROJECT_ROLE_CHANGED).actor(user).detail("project", projectId)
                    .detail("team", team.name()).detail("role", role).detail("previousRole", previous).record();
        }
        return this.grantOf(team, role);
    }

    /**
     * Ends a team's role in a project.
     *
     * @param projectId the project id
     * @param teamId    the team id
     * @param user      the acting user, at least {@code ADMIN}
     * @throws ApiException with status 403/404 per the project's access rules, 404 if the team has no role in the
     *                      project
     */
    @Transactional
    public void remove(@NotNull final UUID projectId, @NotNull final UUID teamId, @NotNull final UserEntity user) {
        this.projects.require(projectId, user, ProjectRole.ADMIN);
        final TeamProjectEntity grant = this.grants.findByTeamIdAndProjectId(teamId, projectId)
                .orElseThrow(() -> ApiException.notFound("The team " + teamId + " has no role in project "
                        + projectId));
        this.grants.delete(grant);
        this.events.event(SecurityEventKind.TEAM_PROJECT_ROLE_CHANGED).actor(user).detail("project", projectId)
                .detail("team", this.teams.findById(teamId).map(TeamEntity::name).orElse(null))
                .detail("previousRole", grant.role()).record();
    }

    /**
     * Describes a team with its role and its members.
     *
     * @param team the team
     * @param role its role in the project
     * @return the grant
     */
    @NotNull
    private Grant grantOf(@NotNull final TeamEntity team, @NotNull final ProjectRole role) {
        final List<UserEntity> members = this.users.findAllById(this.teamMembers.findByTeamId(team.id()).stream()
                        .map(TeamMemberEntity::userId).toList()).stream()
                .sorted(Comparator.comparing(UserEntity::displayName).thenComparing(UserEntity::username))
                .toList();
        return new Grant(team, role, members);
    }

    /**
     * A team with a role in a project.
     *
     * @param team    the team
     * @param role    the role its members have at least
     * @param members the people in the team, ordered by display name
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Grant(@NotNull TeamEntity team,
                        @NotNull ProjectRole role,
                        @NotNull @Unmodifiable List<UserEntity> members) {

        /**
         * Copies the members.
         *
         * @throws NullPointerException if {@code members} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Grant {
            members = List.copyOf(members);
        }
    }

    /**
     * The teams of a project.
     *
     * @param organization the organization the project belongs to, or {@code null} for a personal project
     * @param teams        the teams with a role, ordered by name
     * @param available    the organization's other teams, ordered by name; empty unless the user manages the project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Overview(@Nullable OrganizationEntity organization,
                           @NotNull @Unmodifiable List<Grant> teams,
                           @NotNull @Unmodifiable List<TeamEntity> available) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a list is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Overview {
            teams = List.copyOf(teams);
            available = List.copyOf(available);
        }
    }
}
