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
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.Names;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.AccountState;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationEntity;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationMemberEntity;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationMemberRepository;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamMemberEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamMemberRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamRepository;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectRepository;
import de.splatgames.parison.server.workspace.project.service.ProjectAccess;
import java.time.Clock;
import java.time.Instant;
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
 * Creates, renames and deletes organizations, and decides who belongs to them.
 *
 * <h2>Access</h2>
 * An organization is visible to the people who belong to it and to server administrators; anybody else gets
 * {@code 404}, as if it did not exist. Members see its members, teams and the projects they can reach. Owners also
 * rename it, add and remove people, change roles, manage its teams and own every project that belongs to it. Server
 * administrators create organizations and act as owners of every one.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>The short name ({@linkplain OrganizationRules#slug(String) slug}) is unique and never changes; the name
 *       follows {@link Names}.</li>
 *   <li>An organization always keeps an owner: the last owner cannot leave, be removed or become a member.</li>
 *   <li>Leaving an organization, or being removed from it, also ends every membership in its teams.</li>
 *   <li>A disabled account cannot be added.</li>
 *   <li>An organization that still has projects cannot be deleted; they are moved or deleted first.</li>
 * </ul>
 *
 * <p>Every public method runs in its own transaction. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TeamService
 */
@Service
public class OrganizationService {

    /**
     * Stores organizations.
     */
    @NotNull
    private final OrganizationRepository organizations;

    /**
     * Stores who belongs to which organization.
     */
    @NotNull
    private final OrganizationMemberRepository members;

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
     * Reads projects, to count and list those of an organization.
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
     * @param organizations stores organizations
     * @param members       stores who belongs to which organization
     * @param teams         stores teams
     * @param teamMembers   stores who is in which team
     * @param projects      reads projects
     * @param access        answers which projects a person can reach
     * @param users         reads accounts
     * @param events        writes the security log
     * @param clock         the source of timestamps and ids
     * @throws NullPointerException if an argument is {@code null}
     */
    public OrganizationService(@NotNull final OrganizationRepository organizations,
                               @NotNull final OrganizationMemberRepository members,
                               @NotNull final TeamRepository teams,
                               @NotNull final TeamMemberRepository teamMembers,
                               @NotNull final ProjectRepository projects,
                               @NotNull final ProjectAccess access,
                               @NotNull final UserRepository users,
                               @NotNull final SecurityEvents events,
                               @NotNull final Clock clock) {
        this.organizations = Objects.requireNonNull(organizations, "organizations");
        this.members = Objects.requireNonNull(members, "members");
        this.teams = Objects.requireNonNull(teams, "teams");
        this.teamMembers = Objects.requireNonNull(teamMembers, "teamMembers");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.access = Objects.requireNonNull(access, "access");
        this.users = Objects.requireNonNull(users, "users");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the organizations a user sees.
     *
     * @param user the acting user
     * @return every organization for server administrators, those the user belongs to otherwise; by name
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<Overview> list(@NotNull final UserEntity user) {
        final List<OrganizationEntity> found = user.administrator()
                ? this.organizations.findAllByOrderByNameAscSlugAsc()
                : this.organizations.findByMember(user.id());
        return found.stream().map(organization -> this.overviewOf(organization, user)).toList();
    }

    /**
     * Creates an organization with its first owner.
     *
     * @param actor the acting user, a server administrator
     * @param name  the name, or {@code null} if the request has none
     * @param slug  the short name, or {@code null} to derive it from the name
     * @param owner the login name of the first owner, or {@code null} for {@code actor}
     * @return the new organization
     * @throws ApiException with status 403 if {@code actor} is no server administrator, 404 if no account has the
     *                      owner's name, 409 if the short name is taken or the owner's account is disabled, 422 if
     *                      the name or the short name breaks a rule or no short name can be derived
     */
    @NotNull
    @Transactional
    public Overview create(@NotNull final UserEntity actor,
                           @Nullable final String name,
                           @Nullable final String slug,
                           @Nullable final String owner) {
        if (!actor.administrator()) {
            throw ApiException.forbidden("Only server administrators create organizations");
        }
        final String checkedName = Names.require("organization name", name);
        final String proposed = slug == null ? OrganizationRules.proposeSlug(checkedName) : slug;
        if (proposed == null) {
            throw ApiException.invalid("\"" + checkedName + "\" gives no short name for addresses; choose one with "
                    + OrganizationRules.MIN_SLUG + " to " + OrganizationRules.MAX_SLUG + " characters a-z, 0-9 and -");
        }
        final String checkedSlug = OrganizationRules.slug(proposed);
        if (this.organizations.findBySlug(checkedSlug).isPresent()) {
            throw ApiException.conflict("The short name " + checkedSlug + " is taken; choose another one");
        }
        final UserEntity first = owner == null ? actor : this.account(owner);
        requireEnabled(first);
        final OrganizationEntity organization = this.organizations.save(new OrganizationEntity(
                UUID.fromString(OrderedIds.next(this.clock)), checkedSlug, checkedName, this.clock.instant()));
        this.members.save(new OrganizationMemberEntity(UUID.fromString(OrderedIds.next(this.clock)),
                organization.id(), first.id(), OrganizationRole.OWNER, this.clock.instant()));
        this.events.event(SecurityEventKind.ORGANIZATION_CHANGED).actor(actor)
                .detail("organization", checkedSlug).detail("change", "created").record();
        this.events.event(SecurityEventKind.ORGANIZATION_MEMBERSHIP_CHANGED).actor(actor).subject(first)
                .detail("organization", checkedSlug).detail("role", OrganizationRole.OWNER)
                .detail("change", "added").record();
        this.members.flush();
        return this.overviewOf(organization, actor);
    }

    /**
     * Returns an organization the user sees.
     *
     * @param slug the short name
     * @param user the acting user
     * @return the organization with its counts and the user's role
     * @throws ApiException with status 404 if it does not exist or the user does not belong to it
     */
    @NotNull
    @Transactional(readOnly = true)
    public Overview get(@NotNull final String slug, @NotNull final UserEntity user) {
        return this.overviewOf(this.require(slug, user, OrganizationRole.MEMBER), user);
    }

    /**
     * Returns an organization after checking the user's role in it.
     *
     * @param slug    the short name
     * @param user    the acting user
     * @param minimum the role the action needs
     * @return the organization
     * @throws ApiException with status 404 if it does not exist or the user does not belong to it, 403 if the user's
     *                      role is below {@code minimum}
     */
    @NotNull
    @Transactional(readOnly = true)
    public OrganizationEntity require(@NotNull final String slug,
                                      @NotNull final UserEntity user,
                                      @NotNull final OrganizationRole minimum) {
        final OrganizationEntity organization = this.organizations.findBySlug(Objects.requireNonNull(slug, "slug"))
                .orElseThrow(() -> notFound(slug));
        if (user.administrator()) {
            return organization;
        }
        final OrganizationRole role = this.roleOf(organization, user).orElseThrow(() -> notFound(slug));
        if (!role.includes(minimum)) {
            throw ApiException.forbidden("Only owners of " + organization.name() + " can do that");
        }
        return organization;
    }

    /**
     * Returns the role a person has in an organization.
     *
     * @param organization the organization
     * @param user         the person
     * @return the role, or empty if the person does not belong to it; server administrators get their own role too
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<OrganizationRole> roleOf(@NotNull final OrganizationEntity organization,
                                             @NotNull final UserEntity user) {
        return this.members.findByOrganizationIdAndUserId(organization.id(), user.id())
                .map(OrganizationMemberEntity::role);
    }

    /**
     * Renames an organization.
     *
     * @param slug            the short name
     * @param name            the new name, or {@code null} if the request has none
     * @param expectedVersion the version the change is based on, or {@code null} if the request has none
     * @param actor           the acting user, an owner
     * @return the renamed organization
     * @throws ApiException with status 403/404 per the access rules, 409 if it changed since {@code expectedVersion},
     *                      422 if the name breaks a rule or the version is missing
     */
    @NotNull
    @Transactional
    public Overview rename(@NotNull final String slug,
                           @Nullable final String name,
                           @Nullable final Long expectedVersion,
                           @NotNull final UserEntity actor) {
        final String checked = Names.require("organization name", name);
        final long version = Names.requireVersion(expectedVersion);
        final OrganizationEntity organization = this.require(slug, actor, OrganizationRole.OWNER);
        if (organization.version() != version) {
            throw ApiException.conflict("The organization was changed in the meantime (version "
                    + organization.version() + ", expected " + version + "); reload it and try again");
        }
        if (!checked.equals(organization.name())) {
            organization.rename(checked);
            this.events.event(SecurityEventKind.ORGANIZATION_CHANGED).actor(actor).detail("organization", slug)
                    .detail("change", "renamed").record();
        }
        return this.overviewOf(this.organizations.saveAndFlush(organization), actor);
    }

    /**
     * Deletes an organization with its teams.
     *
     * @param slug  the short name
     * @param actor the acting user, an owner
     * @throws ApiException with status 403/404 per the access rules, 409 if projects still belong to it
     */
    @Transactional
    public void delete(@NotNull final String slug, @NotNull final UserEntity actor) {
        final OrganizationEntity organization = this.require(slug, actor, OrganizationRole.OWNER);
        final long count = this.projects.countByOrganizationId(organization.id());
        if (count > 0) {
            throw ApiException.conflict(organization.name() + " still has " + count + (count == 1 ? " project"
                    : " projects") + "; move them to another owner or delete them first");
        }
        this.organizations.delete(organization);
        this.events.event(SecurityEventKind.ORGANIZATION_CHANGED).actor(actor).detail("organization", slug)
                .detail("change", "deleted").record();
    }

    /**
     * Returns the people in an organization.
     *
     * @param slug the short name
     * @param user the acting user, a member
     * @return the members with their teams, ordered by display name, then username
     * @throws ApiException with status 404 per the access rules
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<Member> members(@NotNull final String slug, @NotNull final UserEntity user) {
        final OrganizationEntity organization = this.require(slug, user, OrganizationRole.MEMBER);
        final List<TeamEntity> teamsOf = this.teams.findByOrganizationIdOrderByNameKeyAsc(organization.id());
        final Map<UUID, List<TeamEntity>> teamsByPerson = new HashMap<>();
        final Map<UUID, TeamEntity> teamsById = new HashMap<>();
        teamsOf.forEach(team -> teamsById.put(team.id(), team));
        for (final TeamMemberEntity membership : this.teamMembers.findByTeamIdIn(teamsById.keySet())) {
            teamsByPerson.computeIfAbsent(membership.userId(), id -> new ArrayList<>())
                    .add(teamsById.get(membership.teamId()));
        }
        final List<OrganizationMemberEntity> memberships = this.members.findByOrganizationId(organization.id());
        final Map<UUID, UserEntity> accounts = new HashMap<>();
        this.users.findAllById(memberships.stream().map(OrganizationMemberEntity::userId).toList())
                .forEach(account -> accounts.put(account.id(), account));
        return memberships.stream()
                .filter(membership -> accounts.containsKey(membership.userId()))
                .map(membership -> new Member(accounts.get(membership.userId()), membership.role(),
                        teamsByPerson.getOrDefault(membership.userId(), List.of()).stream()
                                .sorted(Comparator.comparing(TeamEntity::nameKey)).toList(),
                        membership.addedAt()))
                .sorted(Comparator.comparing((Member member) -> member.user().displayName())
                        .thenComparing(member -> member.user().username()))
                .toList();
    }

    /**
     * Adds a person to an organization or changes their role.
     *
     * @param slug     the short name
     * @param username the person's login name
     * @param role     the role, or {@code null} if the request has none
     * @param actor    the acting user, an owner
     * @return the membership
     * @throws ApiException with status 403/404 per the access rules or if no account has the name, 409 if the
     *                      account is disabled or the change would leave the organization without owner, 422 if the
     *                      role is missing
     */
    @NotNull
    @Transactional
    public Member setMember(@NotNull final String slug,
                            @NotNull final String username,
                            @Nullable final OrganizationRole role,
                            @NotNull final UserEntity actor) {
        if (role == null) {
            throw ApiException.invalid("The role is missing; use MEMBER or OWNER");
        }
        final OrganizationEntity organization = this.require(slug, actor, OrganizationRole.OWNER);
        final UserEntity person = this.account(username);
        final Optional<OrganizationMemberEntity> existing = this.members.findByOrganizationIdAndUserId(
                organization.id(), person.id());
        if (existing.isPresent()) {
            final OrganizationMemberEntity membership = existing.get();
            final OrganizationRole previous = membership.role();
            if (previous == OrganizationRole.OWNER && role != OrganizationRole.OWNER) {
                this.requireAnotherOwner(organization);
            }
            membership.changeRole(role);
            if (previous != role) {
                this.events.event(SecurityEventKind.ORGANIZATION_MEMBERSHIP_CHANGED).actor(actor).subject(person)
                        .detail("organization", slug).detail("role", role).detail("change", "roleChanged").record();
            }
            this.members.saveAndFlush(membership);
        } else {
            requireEnabled(person);
            this.members.saveAndFlush(new OrganizationMemberEntity(UUID.fromString(OrderedIds.next(this.clock)),
                    organization.id(), person.id(), role, this.clock.instant()));
            this.events.event(SecurityEventKind.ORGANIZATION_MEMBERSHIP_CHANGED).actor(actor).subject(person)
                    .detail("organization", slug).detail("role", role).detail("change", "added").record();
        }
        return this.memberOf(organization, person);
    }

    /**
     * Removes a person from an organization and from all its teams; people may also leave themselves.
     *
     * @param slug     the short name
     * @param username the person's login name
     * @param actor    the acting user: the person themselves, or an owner
     * @throws ApiException with status 403/404 per the access rules or if the person does not belong to it, 409 if
     *                      the person is the last owner
     */
    @Transactional
    public void removeMember(@NotNull final String slug,
                             @NotNull final String username,
                             @NotNull final UserEntity actor) {
        final OrganizationEntity organization = this.require(slug, actor, OrganizationRole.MEMBER);
        final UserEntity person = this.account(username);
        if (!person.id().equals(actor.id())) {
            this.require(slug, actor, OrganizationRole.OWNER);
        }
        final OrganizationMemberEntity membership = this.members.findByOrganizationIdAndUserId(organization.id(),
                person.id()).orElseThrow(() -> ApiException.notFound(username + " does not belong to " + slug));
        this.leave(organization, membership, person, actor);
    }

    /**
     * Removes a person from every organization and team, as when they leave the server.
     *
     * @param person the person
     * @param actor  who removes them, or {@code null} on the host
     * @return how many organizations the person left
     * @throws ApiException with status 409 if the person is the last owner of an organization, naming it; nothing is
     *                      removed then
     */
    @Transactional
    public int removeEverywhere(@NotNull final UserEntity person, @Nullable final UserEntity actor) {
        final List<OrganizationMemberEntity> memberships = this.members.findByUserId(person.id());
        for (final OrganizationMemberEntity membership : memberships) {
            if (membership.role() == OrganizationRole.OWNER) {
                this.requireAnotherOwner(this.organizations.findById(membership.organizationId()).orElseThrow());
            }
        }
        for (final OrganizationMemberEntity membership : memberships) {
            this.leave(this.organizations.findById(membership.organizationId()).orElseThrow(), membership, person,
                    actor);
        }
        return memberships.size();
    }

    /**
     * Makes an administrator the owner of every organization a person owns alone, before the person leaves the server,
     * so that {@link #removeEverywhere} finds another owner and no organization is left without one.
     *
     * @param person the person who leaves
     * @param actor  the administrator who removes them and becomes owner
     * @return the names of the organizations the actor owns now because of this, sorted
     */
    @NotNull
    @Unmodifiable
    @Transactional
    public List<String> handOver(@NotNull final UserEntity person, @NotNull final UserEntity actor) {
        final List<String> names = new ArrayList<>();
        for (final OrganizationMemberEntity membership : this.members.findByUserId(person.id())) {
            if (membership.role() != OrganizationRole.OWNER) {
                continue;
            }
            final OrganizationEntity organization = this.organizations.findById(membership.organizationId())
                    .orElseThrow();
            this.organizations.lockById(organization.id());
            if (this.members.countByOrganizationIdAndRole(organization.id(), OrganizationRole.OWNER) > 1) {
                continue;
            }
            final Optional<OrganizationMemberEntity> own = this.members.findByOrganizationIdAndUserId(
                    organization.id(), actor.id());
            if (own.isPresent()) {
                own.get().changeRole(OrganizationRole.OWNER);
                this.members.save(own.get());
            } else {
                this.members.save(new OrganizationMemberEntity(UUID.fromString(OrderedIds.next(this.clock)),
                        organization.id(), actor.id(), OrganizationRole.OWNER, this.clock.instant()));
            }
            this.events.event(SecurityEventKind.ORGANIZATION_MEMBERSHIP_CHANGED).actor(actor).subject(actor)
                    .detail("organization", organization.slug()).detail("role", OrganizationRole.OWNER)
                    .detail("change", own.isPresent() ? "roleChanged" : "added").detail("reason", "handedOver")
                    .record();
            names.add(organization.name());
        }
        this.members.flush();
        names.sort(Comparator.naturalOrder());
        return List.copyOf(names);
    }

    /**
     * Returns the projects of an organization the user can reach.
     *
     * @param slug the short name
     * @param user the acting user, a member
     * @return every project of the organization for its owners and server administrators, those the user reaches
     *         otherwise; ordered by name
     * @throws ApiException with status 404 per the access rules
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<ProjectEntity> projects(@NotNull final String slug, @NotNull final UserEntity user) {
        final OrganizationEntity organization = this.require(slug, user, OrganizationRole.MEMBER);
        return this.projects.findByOrganizationIdOrderByNameAscIdAsc(organization.id()).stream()
                .filter(project -> this.access.roleOf(project.id(), user).isPresent())
                .toList();
    }

    /**
     * Makes a person a member of an organization if they do not belong to it yet; no access check, for team changes
     * that checked access already.
     *
     * @param organization the organization
     * @param person       the person
     * @param actor        who caused it, or {@code null} for a sign-in provider
     * @return {@code true} if the person was added
     */
    @Transactional
    public boolean join(@NotNull final OrganizationEntity organization,
                        @NotNull final UserEntity person,
                        @Nullable final UserEntity actor) {
        if (this.members.findByOrganizationIdAndUserId(organization.id(), person.id()).isPresent()) {
            return false;
        }
        this.members.save(new OrganizationMemberEntity(UUID.fromString(OrderedIds.next(this.clock)),
                organization.id(), person.id(), OrganizationRole.MEMBER, this.clock.instant()));
        this.events.event(SecurityEventKind.ORGANIZATION_MEMBERSHIP_CHANGED).actor(actor).subject(person)
                .detail("organization", organization.slug()).detail("role", OrganizationRole.MEMBER)
                .detail("change", "added").record();
        return true;
    }

    /**
     * Ends a person's membership in an organization and its teams.
     *
     * @param organization the organization
     * @param membership   the membership
     * @param person       the person
     * @param actor        who removes them, or {@code null} on the host
     * @throws ApiException with status 409 if the person is the last owner
     */
    private void leave(@NotNull final OrganizationEntity organization,
                       @NotNull final OrganizationMemberEntity membership,
                       @NotNull final UserEntity person,
                       @Nullable final UserEntity actor) {
        if (membership.role() == OrganizationRole.OWNER) {
            this.requireAnotherOwner(organization);
        }
        for (final TeamEntity team : this.teams.findByOrganizationIdOrderByNameKeyAsc(organization.id())) {
            this.teamMembers.findByTeamIdAndUserId(team.id(), person.id()).ifPresent(this.teamMembers::delete);
        }
        this.members.delete(membership);
        this.events.event(SecurityEventKind.ORGANIZATION_MEMBERSHIP_CHANGED).actor(actor).subject(person)
                .detail("organization", organization.slug()).detail("role", membership.role())
                .detail("change", "removed").record();
    }

    /**
     * Checks that an organization has more than one owner, holding a lock on it so that a concurrent change cannot
     * pass the same check.
     *
     * @param organization the organization
     * @throws ApiException with status 409 if it has only one
     */
    private void requireAnotherOwner(@NotNull final OrganizationEntity organization) {
        this.organizations.lockById(organization.id());
        if (this.members.countByOrganizationIdAndRole(organization.id(), OrganizationRole.OWNER) <= 1) {
            throw ApiException.conflict(organization.name() + " needs an owner; make someone else owner first");
        }
    }

    /**
     * Describes one membership.
     *
     * @param organization the organization
     * @param person       the member
     * @return the member with their teams
     */
    @NotNull
    private Member memberOf(@NotNull final OrganizationEntity organization, @NotNull final UserEntity person) {
        final OrganizationMemberEntity membership = this.members.findByOrganizationIdAndUserId(organization.id(),
                person.id()).orElseThrow();
        final List<TeamEntity> teamsOf = this.teams.findByOrganizationIdOrderByNameKeyAsc(organization.id()).stream()
                .filter(team -> this.teamMembers.findByTeamIdAndUserId(team.id(), person.id()).isPresent())
                .toList();
        return new Member(person, membership.role(), teamsOf, membership.addedAt());
    }

    /**
     * Describes an organization for a user.
     *
     * @param organization the organization
     * @param user         the user asking
     * @return the overview
     */
    @NotNull
    private Overview overviewOf(@NotNull final OrganizationEntity organization, @NotNull final UserEntity user) {
        return new Overview(organization, this.roleOf(organization, user).orElse(null),
                this.members.countByOrganizationId(organization.id()),
                this.teams.findByOrganizationIdOrderByNameKeyAsc(organization.id()).size(),
                this.projects.countByOrganizationId(organization.id()));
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
     * Checks that an account may join an organization.
     *
     * @param person the account
     * @throws ApiException with status 409 if it is disabled
     */
    static void requireEnabled(@NotNull final UserEntity person) {
        if (person.state() == AccountState.DISABLED) {
            throw ApiException.conflict(person.displayName() + "'s account is disabled; an administrator has to "
                    + "enable it first");
        }
    }

    /**
     * Returns the answer for an organization that does not exist or must not be seen.
     *
     * @param slug the short name
     * @return the {@code 404} exception
     */
    @NotNull
    private static ApiException notFound(@NotNull final String slug) {
        return ApiException.notFound("There is no organization " + slug);
    }

    /**
     * An organization as one user sees it.
     *
     * @param organization the organization
     * @param role         the user's role, or {@code null} for a server administrator who does not belong to it
     * @param members      how many people belong to it
     * @param teams        how many teams it has
     * @param projects     how many projects belong to it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Overview(@NotNull OrganizationEntity organization,
                           @Nullable OrganizationRole role,
                           long members,
                           long teams,
                           long projects) {
    }

    /**
     * A person in an organization.
     *
     * @param user    the person's account
     * @param role    the person's role
     * @param teams   the organization's teams the person is in, ordered by name
     * @param addedAt when the person joined
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Member(@NotNull UserEntity user,
                         @NotNull OrganizationRole role,
                         @NotNull @Unmodifiable List<TeamEntity> teams,
                         @NotNull Instant addedAt) {

        /**
         * Copies the teams.
         *
         * @throws NullPointerException if {@code teams} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Member {
            teams = List.copyOf(teams);
        }
    }
}
