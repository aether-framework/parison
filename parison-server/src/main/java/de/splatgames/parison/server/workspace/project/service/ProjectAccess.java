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

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationEntity;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamProjectEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamProjectRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamRepository;
import de.splatgames.parison.server.workspace.project.persistence.ProjectAccessEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectAccessRepository;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectRepository;
import de.splatgames.parison.server.workspace.project.permission.Permissions;
import de.splatgames.parison.server.workspace.project.permission.service.ActingAgent;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

/**
 * Answers which role a person has in a project, and where it comes from.
 *
 * <h2>The effective role</h2>
 * A person reaches a project in up to three ways: as a member of the project themselves, through each team of theirs
 * that has a role in it, and by owning the organization the project belongs to, which counts as {@code OWNER}. Their
 * role is the highest of these; a server administrator acts as {@code OWNER} of every project, whether or not they
 * reach it another way. Every check of a project role goes through {@link #roleOf(UUID, UserEntity)}, so the start
 * page, the explorer and every permission see the same role.
 *
 * <h2>Agents</h2>
 * When the current request is an agent's acting for the person asked about, {@link #roleOf(UUID, UserEntity)} answers
 * for the agent: nothing in a project its grant does not reach, or the project policy or a switch closes, and never
 * more than {@code EDITOR} (an agent never changes a project's settings or members), {@code COMMENTER} or
 * {@code VIEWER} when its grant allows no change or comment. Every service that asks for a role thereby obeys the
 * agent's cap without knowing agents exist. {@link #personRoleOf(UUID, UserEntity)} answers for the person alone.
 *
 * <p>Every method runs in a read-only transaction. The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AccessSource
 */
@Component
public class ProjectAccess {

    /**
     * Reads the ways people reach projects.
     */
    @NotNull
    private final ProjectAccessRepository access;

    /**
     * Reads projects, to find the organization one belongs to.
     */
    @NotNull
    private final ProjectRepository projects;

    /**
     * Reads the roles of teams, to name the team behind a way.
     */
    @NotNull
    private final TeamProjectRepository teamProjects;

    /**
     * Reads teams.
     */
    @NotNull
    private final TeamRepository teams;

    /**
     * Reads organizations.
     */
    @NotNull
    private final OrganizationRepository organizations;

    /**
     * Tells whether the current request is an agent's.
     */
    @NotNull
    private final ActingAgent acting;

    /**
     * Computes an agent's access; looked up when needed, since it asks this component's repositories itself.
     */
    @NotNull
    private final ObjectProvider<Permissions> permissions;

    /**
     * Creates the component.
     *
     * @param access        reads the ways people reach projects
     * @param projects      reads projects
     * @param teamProjects  reads the roles of teams
     * @param teams         reads teams
     * @param organizations reads organizations
     * @param acting        tells whether the current request is an agent's
     * @param permissions   computes an agent's access
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectAccess(@NotNull final ProjectAccessRepository access,
                         @NotNull final ProjectRepository projects,
                         @NotNull final TeamProjectRepository teamProjects,
                         @NotNull final TeamRepository teams,
                         @NotNull final OrganizationRepository organizations,
                         @NotNull final ActingAgent acting,
                         @NotNull final ObjectProvider<Permissions> permissions) {
        this.access = Objects.requireNonNull(access, "access");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.teamProjects = Objects.requireNonNull(teamProjects, "teamProjects");
        this.teams = Objects.requireNonNull(teams, "teams");
        this.organizations = Objects.requireNonNull(organizations, "organizations");
        this.acting = Objects.requireNonNull(acting, "acting");
        this.permissions = Objects.requireNonNull(permissions, "permissions");
    }

    /**
     * Returns the role a person has in a project, or, when the current request is an agent's acting for them, the
     * role the agent acts with.
     *
     * @param projectId the project
     * @param user      the person
     * @return the highest role of every way they reach it, {@link ProjectRole#OWNER} for server administrators, or
     *         empty if they cannot reach it; for an agent at most {@link ProjectRole#EDITOR}, and empty where the agent
     *         may not act
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<ProjectRole> roleOf(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        final Optional<Actor> agent = this.acting.agentFor(user);
        if (agent.isPresent()) {
            return this.permissions.getObject().of(projectId, agent.get()).role();
        }
        return this.personRoleOf(projectId, user);
    }

    /**
     * Returns the role a person has in a project themselves, whoever acts on the current request.
     *
     * @param projectId the project
     * @param user      the person
     * @return the highest role of every way they reach it, {@link ProjectRole#OWNER} for server administrators, or
     *         empty if they cannot reach it
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<ProjectRole> personRoleOf(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        if (user.administrator()) {
            return Optional.of(ProjectRole.OWNER);
        }
        return this.access.findByProjectIdAndUserId(projectId, user.id()).stream().map(ProjectAccessEntity::role)
                .max(Comparator.naturalOrder());
    }

    /**
     * Returns everybody who reaches a project, with every way they reach it.
     *
     * @param projectId the project
     * @return the ways per person, each list ordered from the highest role down and, at equal roles, direct
     *         membership first, then teams by name, then the organization; the map iterates in no particular order
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public Map<UUID, List<Way>> everyone(@NotNull final UUID projectId) {
        final List<ProjectAccessEntity> rows = this.access.findByProjectId(projectId);
        final Map<UUID, TeamEntity> teamsByGrant = new HashMap<>();
        if (rows.stream().anyMatch(row -> row.source() == AccessSource.TEAM)) {
            final List<TeamProjectEntity> grants = this.teamProjects.findByProjectId(projectId);
            final Map<UUID, TeamEntity> teamsById = new HashMap<>();
            for (final TeamEntity team : this.teams.findAllById(grants.stream().map(TeamProjectEntity::teamId)
                    .toList())) {
                teamsById.put(team.id(), team);
            }
            for (final TeamProjectEntity grant : grants) {
                final TeamEntity team = teamsById.get(grant.teamId());
                if (team != null) {
                    teamsByGrant.put(grant.id(), team);
                }
            }
        }
        final Map<UUID, OrganizationEntity> organizationsById = new HashMap<>();
        final UUID owningOrganization = this.projects.findById(projectId).map(ProjectEntity::organizationId)
                .orElse(null);
        final Map<UUID, List<Way>> ways = new LinkedHashMap<>();
        for (final ProjectAccessEntity row : rows) {
            final TeamEntity team = row.source() == AccessSource.TEAM ? teamsByGrant.get(row.sourceId()) : null;
            final UUID organizationId = switch (row.source()) {
                case DIRECT -> null;
                case TEAM -> team == null ? null : team.organizationId();
                case ORGANIZATION -> owningOrganization;
            };
            final OrganizationEntity organization = organizationId == null ? null
                    : organizationsById.computeIfAbsent(organizationId,
                            id -> this.organizations.findById(id).orElse(null));
            ways.computeIfAbsent(row.userId(), id -> new ArrayList<>())
                    .add(new Way(row.source(), row.role(), team, organization));
        }
        final Map<UUID, List<Way>> sorted = new HashMap<>();
        ways.forEach((userId, list) -> sorted.put(userId, list.stream().sorted(Way.ORDER).toList()));
        return Map.copyOf(sorted);
    }

    /**
     * Returns the ways a person reaches projects through a team or as an owner of the project's organization, not
     * through a membership of their own.
     *
     * @param userId the person
     * @return the ways, each with its project; a team that is gone is left out
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<GroupWay> throughGroupsOf(@NotNull final UUID userId) {
        final List<GroupWay> ways = new ArrayList<>();
        for (final ProjectAccessEntity row : this.access.findByUserId(Objects.requireNonNull(userId, "userId"))) {
            if (row.source() == AccessSource.TEAM) {
                this.teamProjects.findById(row.sourceId()).flatMap(grant -> this.teams.findById(grant.teamId()))
                        .ifPresent(team -> ways.add(new GroupWay(row.projectId(), new Way(row.source(), row.role(),
                                team, this.organizations.findById(team.organizationId()).orElse(null)))));
            } else if (row.source() == AccessSource.ORGANIZATION) {
                final OrganizationEntity organization = this.projects.findById(row.projectId())
                        .map(ProjectEntity::organizationId).flatMap(this.organizations::findById).orElse(null);
                ways.add(new GroupWay(row.projectId(), new Way(row.source(), row.role(), null, organization)));
            }
        }
        return List.copyOf(ways);
    }

    /**
     * A way a person reaches a project through a team or an organization, with the project.
     *
     * @param projectId the project
     * @param way       the way
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record GroupWay(@NotNull UUID projectId, @NotNull Way way) {
    }

    /**
     * One way a person reaches a project.
     *
     * @param source       the kind of way
     * @param role         the role it gives
     * @param team         the team, for {@link AccessSource#TEAM}; {@code null} otherwise
     * @param organization the organization of the team, or the one that owns the project for
     *                     {@link AccessSource#ORGANIZATION}; {@code null} for {@link AccessSource#DIRECT}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Way(@NotNull AccessSource source,
                      @NotNull ProjectRole role,
                      @Nullable TeamEntity team,
                      @Nullable OrganizationEntity organization) {

        /**
         * The order of a person's ways: highest role first, then direct membership, teams by name, the organization.
         */
        @NotNull
        static final Comparator<Way> ORDER = Comparator.comparing(Way::role, Comparator.reverseOrder())
                .thenComparing(Way::source)
                .thenComparing(way -> way.team() == null ? "" : way.team().nameKey());
    }
}
