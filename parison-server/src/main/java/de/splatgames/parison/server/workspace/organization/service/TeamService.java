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

package de.splatgames.parison.server.workspace.organization.service;

import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.Names;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.profile.service.ProfileRules;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamGroupEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamGroupRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamMemberEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamMemberRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamProjectEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamProjectRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamRepository;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectRepository;
import de.splatgames.parison.server.workspace.project.service.ProjectAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import java.time.Clock;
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
 * Creates, changes and deletes the teams of an organization and decides who is in them.
 *
 * <h2>Access</h2>
 * The members of an organization see its teams, who is in them and the projects of a team they can reach themselves.
 * Its owners, and server administrators, create, rename and delete teams and add and remove people. A person may
 * leave a team themselves.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>A team's name is unique in its organization regardless of case.</li>
 *   <li>Adding a person to a team makes them a member of the organization if they are not one yet.</li>
 *   <li>Adding a person by hand whom a sign-in provider added makes the membership a hand-made one, which the provider
 *       never removes; see {@link TeamGroups}.</li>
 *   <li>Deleting a team ends its roles in projects and its provider groups.</li>
 * </ul>
 *
 * <p>Every public method runs in its own transaction. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OrganizationService
 */
@Service
public class TeamService {

    /**
     * Applies the organization rules.
     */
    @NotNull
    private final OrganizationService organizations;

    /**
     * Stores teams.
     */
    @NotNull
    private final TeamRepository teams;

    /**
     * Stores who is in which team.
     */
    @NotNull
    private final TeamMemberRepository teamMembers;

    /**
     * Reads the roles teams have in projects.
     */
    @NotNull
    private final TeamProjectRepository grants;

    /**
     * Reads the provider groups that fill teams.
     */
    @NotNull
    private final TeamGroupRepository groups;

    /**
     * Reads projects, to name those of a team.
     */
    @NotNull
    private final ProjectRepository projects;

    /**
     * Answers which projects a person can reach.
     */
    @NotNull
    private final ProjectAccess access;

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
     * The source of timestamps and ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param organizations applies the organization rules
     * @param teams         stores teams
     * @param teamMembers   stores who is in which team
     * @param grants        reads the roles teams have in projects
     * @param groups        reads the provider groups that fill teams
     * @param projects      reads projects
     * @param access        answers which projects a person can reach
     * @param users         reads accounts
     * @param events        writes the security log
     * @param clock         the source of timestamps and ids
     * @throws NullPointerException if an argument is {@code null}
     */
    public TeamService(@NotNull final OrganizationService organizations,
                       @NotNull final TeamRepository teams,
                       @NotNull final TeamMemberRepository teamMembers,
                       @NotNull final TeamProjectRepository grants,
                       @NotNull final TeamGroupRepository groups,
                       @NotNull final ProjectRepository projects,
                       @NotNull final ProjectAccess access,
                       @NotNull final UserRepository users,
                       @NotNull final SecurityEvents events,
                       @NotNull final Clock clock) {
        this.organizations = Objects.requireNonNull(organizations, "organizations");
        this.teams = Objects.requireNonNull(teams, "teams");
        this.teamMembers = Objects.requireNonNull(teamMembers, "teamMembers");
        this.grants = Objects.requireNonNull(grants, "grants");
        this.groups = Objects.requireNonNull(groups, "groups");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.access = Objects.requireNonNull(access, "access");
        this.users = Objects.requireNonNull(users, "users");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the teams of an organization.
     *
     * @param slug the organization's short name
     * @param user the acting user, a member
     * @return the teams ordered by name
     * @throws ApiException with status 404 per the organization's access rules
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<Team> teams(@NotNull final String slug, @NotNull final UserEntity user) {
        final OrganizationEntity organization = this.organizations.require(slug, user, OrganizationRole.MEMBER);
        return this.teams.findByOrganizationIdOrderByNameKeyAsc(organization.id()).stream()
                .map(team -> this.describe(team, user)).toList();
    }

    /**
     * Creates a team.
     *
     * @param slug        the organization's short name
     * @param name        the name, or {@code null} if the request has none
     * @param description what the team does; {@code null} or empty for nothing
     * @param actor       the acting user, an owner
     * @return the new team
     * @throws ApiException with status 403/404 per the organization's access rules, 409 if the organization has a
     *                      team of that name, 422 if the name or the description breaks a rule of {@link Names}
     */
    @NotNull
    @Transactional
    public Team create(@NotNull final String slug,
                       @Nullable final String name,
                       @Nullable final String description,
                       @NotNull final UserEntity actor) {
        final String checked = Names.require("team name", name);
        final String checkedDescription = Names.description("team description", description);
        final OrganizationEntity organization = this.organizations.require(slug, actor, OrganizationRole.OWNER);
        this.requireFreeName(organization, checked, null);
        final TeamEntity team = this.teams.saveAndFlush(new TeamEntity(UUID.fromString(OrderedIds.next(this.clock)),
                organization.id(), checked, checkedDescription, this.clock.instant()));
        this.events.event(SecurityEventKind.ORGANIZATION_CHANGED).actor(actor).detail("organization", slug)
                .detail("team", checked).detail("change", "created").record();
        return this.describe(team, actor);
    }

    /**
     * Renames a team and changes its description.
     *
     * @param slug            the organization's short name
     * @param teamId          the team id
     * @param name            the new name, or {@code null} if the request has none
     * @param description     the new description; {@code null} or empty for nothing
     * @param expectedVersion the version the change is based on, or {@code null} if the request has none
     * @param actor           the acting user, an owner
     * @return the changed team
     * @throws ApiException with status 403/404 per the organization's access rules or if it has no such team, 409 if
     *                      another team has the name or the team changed since {@code expectedVersion}, 422 if the
     *                      name, the description or the version is invalid or missing
     */
    @NotNull
    @Transactional
    public Team update(@NotNull final String slug,
                       @NotNull final UUID teamId,
                       @Nullable final String name,
                       @Nullable final String description,
                       @Nullable final Long expectedVersion,
                       @NotNull final UserEntity actor) {
        final String checked = Names.require("team name", name);
        final String checkedDescription = Names.description("team description", description);
        final long version = Names.requireVersion(expectedVersion);
        final OrganizationEntity organization = this.organizations.require(slug, actor, OrganizationRole.OWNER);
        final TeamEntity team = this.team(organization, teamId);
        if (team.version() != version) {
            throw ApiException.conflict("The team was changed in the meantime (version " + team.version()
                    + ", expected " + version + "); reload it and try again");
        }
        this.requireFreeName(organization, checked, team.id());
        final boolean renamed = !checked.equals(team.name());
        team.change(checked, checkedDescription);
        final TeamEntity saved = this.teams.saveAndFlush(team);
        if (renamed) {
            this.events.event(SecurityEventKind.ORGANIZATION_CHANGED).actor(actor).detail("organization", slug)
                    .detail("team", checked).detail("change", "renamed").record();
        }
        return this.describe(saved, actor);
    }

    /**
     * Replaces what a team suggests everybody it gives access to will do.
     *
     * <p>The suggestion is offered in onboarding to a person who reaches a project through the team and whom nobody
     * suggested anything in person; it is never applied without them, and their own choice wins.
     *
     * @param slug       the organization's short name
     * @param teamId     the team id
     * @param activities the suggested activities, each {@code <module id>:<activity id>}; {@code null} or empty
     *                   together with no language removes the suggestion
     * @param language        the suggested language, or {@code null} for none
     * @param expectedVersion the version of the team the change is based on, or {@code null} if the request has none
     * @param actor           the acting user, an owner
     * @return the changed team
     * @throws ApiException with status 403/404 per the organization's access rules or if it has no such team, 409
     *                      (type {@code version-conflict}) if the team changed since {@code expectedVersion}, 422 if
     *                      an activity or the language is malformed, there are too many activities or the version is
     *                      missing
     */
    @NotNull
    @Transactional
    public Team suggest(@NotNull final String slug,
                        @NotNull final UUID teamId,
                        @Nullable final List<String> activities,
                        @Nullable final String language,
                        @Nullable final Long expectedVersion,
                        @NotNull final UserEntity actor) {
        final List<String> checked = ProfileRules.activities(activities);
        final String checkedLanguage = ProfileRules.language(language);
        final long version = Names.requireVersion(expectedVersion);
        final OrganizationEntity organization = this.organizations.require(slug, actor, OrganizationRole.OWNER);
        final TeamEntity team = this.team(organization, teamId);
        if (team.version() != version) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "Someone changed the team " + team.name()
                    + " in the meantime (version " + team.version() + ", expected " + version + "); reload it, "
                    + "look at its suggestion and try again");
        }
        final boolean none = (checked == null || checked.isEmpty()) && checkedLanguage == null;
        final String nextActivities = none || checked == null ? null : JsonText.writeStrings(checked);
        final String nextLanguage = none ? null : checkedLanguage;
        final boolean changed = !Objects.equals(nextActivities, team.suggestedActivities())
                || !Objects.equals(nextLanguage, team.suggestedLanguage());
        team.suggest(nextActivities, nextLanguage);
        final TeamEntity saved = this.teams.saveAndFlush(team);
        if (changed) {
            this.events.event(SecurityEventKind.ORGANIZATION_CHANGED).actor(actor).detail("organization", slug)
                    .detail("team", team.name()).detail("change", none ? "suggestionRemoved" : "suggestionChanged")
                    .record();
        }
        return this.describe(saved, actor);
    }

    /**
     * Deletes a team, its roles in projects and its provider groups.
     *
     * @param slug   the organization's short name
     * @param teamId the team id
     * @param actor  the acting user, an owner
     * @throws ApiException with status 403/404 per the organization's access rules or if it has no such team
     */
    @Transactional
    public void delete(@NotNull final String slug, @NotNull final UUID teamId, @NotNull final UserEntity actor) {
        final OrganizationEntity organization = this.organizations.require(slug, actor, OrganizationRole.OWNER);
        final TeamEntity team = this.team(organization, teamId);
        this.teams.delete(team);
        this.events.event(SecurityEventKind.ORGANIZATION_CHANGED).actor(actor).detail("organization", slug)
                .detail("team", team.name()).detail("change", "deleted").record();
    }

    /**
     * Adds a person to a team by hand.
     *
     * @param slug     the organization's short name
     * @param teamId   the team id
     * @param username the person's login name
     * @param actor    the acting user, an owner
     * @return the team
     * @throws ApiException with status 403/404 per the organization's access rules, if it has no such team or if no
     *                      account has the name, 409 if the account is disabled
     */
    @NotNull
    @Transactional
    public Team addMember(@NotNull final String slug,
                          @NotNull final UUID teamId,
                          @NotNull final String username,
                          @NotNull final UserEntity actor) {
        final OrganizationEntity organization = this.organizations.require(slug, actor, OrganizationRole.OWNER);
        final TeamEntity team = this.team(organization, teamId);
        final UserEntity person = this.account(username);
        final Optional<TeamMemberEntity> existing = this.teamMembers.findByTeamIdAndUserId(teamId, person.id());
        if (existing.isPresent()) {
            existing.get().keepByHand();
        } else {
            OrganizationService.requireEnabled(person);
            this.organizations.join(organization, person, actor);
            this.teamMembers.save(new TeamMemberEntity(UUID.fromString(OrderedIds.next(this.clock)), teamId,
                    person.id(), null, null, this.clock.instant()));
            this.events.event(SecurityEventKind.ORGANIZATION_MEMBERSHIP_CHANGED).actor(actor).subject(person)
                    .detail("organization", slug).detail("team", team.name()).detail("change", "added").record();
        }
        this.teamMembers.flush();
        return this.describe(team, actor);
    }

    /**
     * Removes a person from a team; people may also leave a team themselves.
     *
     * <p>The person stays a member of the organization.
     *
     * @param slug     the organization's short name
     * @param teamId   the team id
     * @param username the person's login name
     * @param actor    the acting user: the person themselves, or an owner
     * @throws ApiException with status 403/404 per the organization's access rules, if it has no such team or if the
     *                      person is not in it
     */
    @Transactional
    public void removeMember(@NotNull final String slug,
                             @NotNull final UUID teamId,
                             @NotNull final String username,
                             @NotNull final UserEntity actor) {
        final OrganizationEntity organization = this.organizations.require(slug, actor, OrganizationRole.MEMBER);
        final TeamEntity team = this.team(organization, teamId);
        final UserEntity person = this.account(username);
        if (!person.id().equals(actor.id())) {
            this.organizations.require(slug, actor, OrganizationRole.OWNER);
        }
        final TeamMemberEntity membership = this.teamMembers.findByTeamIdAndUserId(teamId, person.id())
                .orElseThrow(() -> ApiException.notFound(username + " is not in the team " + team.name()));
        this.teamMembers.delete(membership);
        this.events.event(SecurityEventKind.ORGANIZATION_MEMBERSHIP_CHANGED).actor(actor).subject(person)
                .detail("organization", slug).detail("team", team.name()).detail("change", "removed").record();
    }

    /**
     * Returns one team of an organization.
     *
     * @param organization the organization
     * @param teamId       the team id
     * @return the team
     * @throws ApiException with status 404 if the organization has no such team
     */
    @NotNull
    TeamEntity team(@NotNull final OrganizationEntity organization, @NotNull final UUID teamId) {
        return this.teams.findById(teamId).filter(team -> team.organizationId().equals(organization.id()))
                .orElseThrow(() -> ApiException.notFound(organization.name() + " has no team " + teamId));
    }

    /**
     * Describes a team for a user: its members, the projects the user can reach, and its provider groups.
     *
     * @param team the team
     * @param user the user asking
     * @return the description
     */
    @NotNull
    Team describe(@NotNull final TeamEntity team, @NotNull final UserEntity user) {
        final List<TeamMemberEntity> memberships = this.teamMembers.findByTeamId(team.id());
        final Map<UUID, UserEntity> accounts = new HashMap<>();
        this.users.findAllById(memberships.stream().map(TeamMemberEntity::userId).toList())
                .forEach(account -> accounts.put(account.id(), account));
        final List<Membership> members = memberships.stream()
                .filter(membership -> accounts.containsKey(membership.userId()))
                .map(membership -> new Membership(accounts.get(membership.userId()), membership.managedBy(),
                        membership.managedGroup()))
                .sorted(Comparator.comparing((Membership membership) -> membership.user().displayName())
                        .thenComparing(membership -> membership.user().username()))
                .toList();
        final List<ProjectOf> projectsOf = this.grants.findByTeamIdIn(List.of(team.id())).stream()
                .map(grant -> this.projectOf(grant, user))
                .flatMap(Optional::stream)
                .sorted(Comparator.comparing(ProjectOf::name).thenComparing(ProjectOf::id))
                .toList();
        return new Team(team, members, projectsOf, this.groups.findByTeamIdOrderByProviderAscGroupNameAsc(team.id()));
    }

    /**
     * Names a project a team works on, if the user can reach it.
     *
     * @param grant the team's role
     * @param user  the user asking
     * @return the project with the team's role, or empty if the user cannot reach the project
     */
    @NotNull
    private Optional<ProjectOf> projectOf(@NotNull final TeamProjectEntity grant, @NotNull final UserEntity user) {
        if (this.access.roleOf(grant.projectId(), user).isEmpty()) {
            return Optional.empty();
        }
        return this.projects.findById(grant.projectId()).map(ProjectEntity::name)
                .map(name -> new ProjectOf(grant.projectId(), name, grant.role()));
    }

    /**
     * Checks that no other team of an organization has a name.
     *
     * @param organization the organization
     * @param name         the checked name
     * @param self         the team being renamed, or {@code null} for a new one
     * @throws ApiException with status 409 if another team has it
     */
    private void requireFreeName(@NotNull final OrganizationEntity organization,
                                 @NotNull final String name,
                                 @Nullable final UUID self) {
        final Optional<TeamEntity> taken = this.teams.findByOrganizationIdAndNameKey(organization.id(),
                TeamEntity.keyOf(name));
        if (taken.isPresent() && !taken.get().id().equals(self)) {
            throw ApiException.conflict(organization.name() + " already has a team " + taken.get().name()
                    + "; choose another name");
        }
    }

    /**
     * Returns the account with a login name.
     *
     * @param username the login name
     * @return the account
     * @throws ApiException with status 404 if no account has the name
     */
    @NotNull
    private UserEntity account(@NotNull final String username) {
        return this.users.findByUsername(username)
                .orElseThrow(() -> ApiException.notFound("There is no user " + username));
    }

    /**
     * A team with who is in it and what it works on.
     *
     * @param team     the team
     * @param members  the people in it, ordered by display name
     * @param projects the projects it has a role in that the user asking can reach, ordered by name
     * @param groups   the provider groups that fill it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Team(@NotNull TeamEntity team,
                       @NotNull @Unmodifiable List<Membership> members,
                       @NotNull @Unmodifiable List<ProjectOf> projects,
                       @NotNull @Unmodifiable List<TeamGroupEntity> groups) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a list is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Team {
            members = List.copyOf(members);
            projects = List.copyOf(projects);
            groups = List.copyOf(groups);
        }
    }

    /**
     * A person in a team.
     *
     * @param user     the person's account
     * @param provider the provider that keeps the membership in step with a group, or {@code null} if added by hand
     * @param group    the provider group it comes from, or {@code null} if added by hand
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Membership(@NotNull UserEntity user, @Nullable String provider, @Nullable String group) {
    }

    /**
     * A project a team works on.
     *
     * @param id   the project id
     * @param name the project name
     * @param role the team's role there
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record ProjectOf(@NotNull UUID id, @NotNull String name, @NotNull ProjectRole role) {
    }
}
