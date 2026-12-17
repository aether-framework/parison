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

package de.splatgames.parison.server.workspace.people.service;

import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.persistence.AccountLinkEntity;
import de.splatgames.parison.server.identity.account.persistence.AccountLinkRepository;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.AccountMapper;
import de.splatgames.parison.server.identity.account.service.AccountRules;
import de.splatgames.parison.server.identity.account.service.AccountService;
import de.splatgames.parison.server.identity.account.service.AccountState;
import de.splatgames.parison.server.identity.account.service.AdministratorGuard;
import de.splatgames.parison.server.identity.account.service.signin.LinkPurpose;
import de.splatgames.parison.server.identity.account.service.signin.OneTimeLinks;
import de.splatgames.parison.server.identity.account.service.signin.Sessions;
import de.splatgames.parison.server.identity.account.service.signin.SignInMethods;
import de.splatgames.parison.server.identity.account.service.signin.TokenService;
import de.splatgames.parison.server.identity.profile.service.ProfileRules;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.mail.service.MailMessage;
import de.splatgames.parison.server.platform.mail.service.MailTexts;
import de.splatgames.parison.server.platform.mail.service.Mailer;
import de.splatgames.parison.server.workspace.organization.service.OrganizationRole;
import de.splatgames.parison.server.workspace.organization.service.OrganizationService;
import de.splatgames.parison.server.workspace.organization.service.TeamService;
import de.splatgames.parison.server.workspace.people.dto.PeopleViews;
import de.splatgames.parison.server.workspace.project.persistence.MemberAccessRepository;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectMemberEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectRepository;
import de.splatgames.parison.server.workspace.project.service.ProjectAccess;
import de.splatgames.parison.server.workspace.project.service.ProjectMapper;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.text.Normalizer;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The people of the server, as its administrators see and change them: who is in, who is invited, who should not be
 * in any more.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>Only active server administrators use the service.</li>
 *   <li><b>Adding a person</b> creates an {@linkplain AccountState#INVITED invited} account without a password,
 *       optionally a membership in one project (with a role and a last day), and an invitation link. Nobody but the
 *       person chooses their password. The link is shown once; it is also emailed when asked and possible.</li>
 *   <li><b>A link that cannot be emailed</b> is created all the same; the answer says why it was not emailed, so the
 *       administrator passes it on by hand.</li>
 *   <li><b>Removing a person from the server</b> is one step: their project memberships go (a project they owned
 *       alone passes to the administrator who removes them), every {@link PersonDeparture} takes away what its
 *       feature gave, their administration is revoked, the account is disabled, its sessions end, its API tokens are
 *       revoked and its open links are canceled. What they changed keeps their name. An administrator cannot remove
 *       themselves, and nobody removes the last active administrator ({@link AdministratorGuard}).</li>
 *   <li><b>Deleting an account</b> is for a person who never joined (an invitation taken back) or who was removed
 *       already; an active account is removed first. Their past changes then read "a former member".</li>
 *   <li>Every change writes the security log.</li>
 * </ul>
 *
 * <p>Every public method runs in its own transaction. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AccountService
 * @see AccessEnds
 */
@Service
public class People {

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Creates accounts.
     */
    @NotNull
    private final AccountService accounts;

    /**
     * Creates and cancels links.
     */
    @NotNull
    private final OneTimeLinks links;

    /**
     * Reads the newest invitation of a person.
     */
    @NotNull
    private final AccountLinkRepository linkRows;

    /**
     * Adds the first project membership.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Names projects.
     */
    @NotNull
    private final ProjectRepository projectRows;

    /**
     * Reads and removes a person's memberships.
     */
    @NotNull
    private final MemberAccessRepository members;

    /**
     * Adds a new person to an organization and hands over organizations a departing person owns alone.
     */
    @NotNull
    private final OrganizationService organizations;

    /**
     * Adds a new person to a team.
     */
    @NotNull
    private final TeamService teams;

    /**
     * Sets the last day of the first membership.
     */
    @NotNull
    private final AccessEnds access;

    /**
     * Revokes tokens.
     */
    @NotNull
    private final TokenService tokens;

    /**
     * Ends sessions.
     */
    @NotNull
    private final Sessions sessions;

    /**
     * Keeps the last active administrator.
     */
    @NotNull
    private final AdministratorGuard guard;

    /**
     * Names the ways a person signs in.
     */
    @NotNull
    private final SignInMethods methods;

    /**
     * Emails links.
     */
    @NotNull
    private final Mailer mailer;

    /**
     * Takes away what other features gave a departing person.
     */
    @NotNull
    @Unmodifiable
    private final List<PersonDeparture> departures;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Names the projects a person reaches through a team or an organization.
     */
    @NotNull
    private final ProjectAccess ways;

    /**
     * Creates the service.
     *
     * @param users       stores accounts
     * @param accounts    creates accounts
     * @param links       creates and cancels links
     * @param linkRows    reads the newest invitation of a person
     * @param projects    adds the first project membership
     * @param projectRows names projects
     * @param members       reads and removes a person's memberships
     * @param organizations adds a new person to an organization and hands over organizations owned alone
     * @param teams         adds a new person to a team
     * @param access      sets the last day of the first membership
     * @param tokens      revokes tokens
     * @param sessions    ends sessions
     * @param guard       keeps the last active administrator
     * @param methods     names the ways a person signs in
     * @param mailer      emails links
     * @param departures  take away what other features gave a departing person
     * @param events      writes the security log
     * @param clock       the source of timestamps
     * @param ways        names the projects a person reaches through a team or an organization
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public People(@NotNull final UserRepository users,
                  @NotNull final AccountService accounts,
                  @NotNull final OneTimeLinks links,
                  @NotNull final AccountLinkRepository linkRows,
                  @NotNull final ProjectService projects,
                  @NotNull final ProjectRepository projectRows,
                  @NotNull final MemberAccessRepository members,
                  @NotNull final OrganizationService organizations,
                  @NotNull final TeamService teams,
                  @NotNull final AccessEnds access,
                  @NotNull final TokenService tokens,
                  @NotNull final Sessions sessions,
                  @NotNull final AdministratorGuard guard,
                  @NotNull final SignInMethods methods,
                  @NotNull final Mailer mailer,
                  @NotNull final List<PersonDeparture> departures,
                  @NotNull final SecurityEvents events,
                  @NotNull final Clock clock,
                  @NotNull final ProjectAccess ways) {
        this.users = Objects.requireNonNull(users, "users");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.links = Objects.requireNonNull(links, "links");
        this.linkRows = Objects.requireNonNull(linkRows, "linkRows");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.projectRows = Objects.requireNonNull(projectRows, "projectRows");
        this.members = Objects.requireNonNull(members, "members");
        this.organizations = Objects.requireNonNull(organizations, "organizations");
        this.teams = Objects.requireNonNull(teams, "teams");
        this.access = Objects.requireNonNull(access, "access");
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.methods = Objects.requireNonNull(methods, "methods");
        this.mailer = Objects.requireNonNull(mailer, "mailer");
        this.ways = Objects.requireNonNull(ways, "ways");
        this.departures = List.copyOf(Objects.requireNonNull(departures, "departures"));
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns every person.
     *
     * @param actor the administrator asking
     * @return the people, by display name
     * @throws ApiException with status 403 if {@code actor} is no active administrator
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<PeopleViews.Person> list(@NotNull final UserEntity actor) {
        requireAdministrator(actor);
        return this.users.findAllByOrderByUsernameAsc().stream()
                .sorted(Comparator.comparing((UserEntity user) -> user.displayName().toLowerCase(Locale.ROOT))
                        .thenComparing(UserEntity::username))
                .map(this::person).toList();
    }

    /**
     * Returns one person.
     *
     * @param actor    the administrator asking
     * @param username the person's login name
     * @return the person
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if there is no such
     *                      person
     */
    @NotNull
    @Transactional(readOnly = true)
    public PeopleViews.Person get(@NotNull final UserEntity actor, @NotNull final String username) {
        requireAdministrator(actor);
        return this.person(this.accounts.find(username));
    }

    /**
     * Adds a person: an invited account, optionally a project membership and an organization or team membership, and
     * an invitation link.
     *
     * @param actor   the administrator
     * @param request who the person is and where they start
     * @return the person and their invitation link
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if the project, the
     *                      organization or the team does not exist, 409 if the login name or the email address is
     *                      taken, 422 if a value breaks a rule
     */
    @NotNull
    @Transactional
    public PeopleViews.PersonLink add(@NotNull final UserEntity actor, @NotNull final PeopleViews.AddPerson request) {
        requireAdministrator(actor);
        final PeopleViews.Destination destination = request.project();
        final ProjectRole role = destination == null ? null : role(destination.role());
        if (destination != null) {
            if (destination.projectId() == null) {
                throw ApiException.invalid("The project is missing");
            }
            this.projects.require(destination.projectId(), actor, ProjectRole.ADMIN);
            AccessEnds.requireAllowed(Objects.requireNonNull(role), destination.accessUntil(), this.today());
            if (destination.suggestion() != null) {
                ProfileRules.activities(destination.suggestion().activities());
                ProfileRules.language(destination.suggestion().language());
            }
        }
        final PeopleViews.OrganizationDestination organization = request.organization();
        final OrganizationRole organizationRole = organization == null ? null : organizationRole(organization.role());
        if (organization != null) {
            if (organization.slug() == null || organization.slug().isBlank()) {
                throw ApiException.invalid("The organization is missing");
            }
            this.organizations.require(organization.slug(), actor, OrganizationRole.OWNER);
        }
        final String username = request.username() == null || request.username().isBlank()
                ? this.freeUsername(request.displayName()) : request.username().strip();
        final UserEntity created = this.accounts.create(actor, username, request.displayName(), request.email(), null,
                request.administrator());
        if (destination != null) {
            this.projects.setMember(Objects.requireNonNull(destination.projectId()), created.username(),
                    Objects.requireNonNull(role), ProjectMapper.suggestion(destination.suggestion()), actor);
            if (destination.accessUntil() != null) {
                this.access.change(actor, destination.projectId(), created.username(), destination.accessUntil());
            }
        }
        if (organization != null) {
            final String slug = Objects.requireNonNull(organization.slug());
            if (organization.teamId() == null || organizationRole == OrganizationRole.OWNER) {
                this.organizations.setMember(slug, created.username(), organizationRole, actor);
            }
            if (organization.teamId() != null) {
                this.teams.addMember(slug, organization.teamId(), created.username(), actor);
            }
        }
        final OneTimeLinks.CreatedLink link = this.links.create(created, LinkPurpose.INVITE, actor,
                this.events.currentVia(), null);
        return this.sent(actor, created, link, Boolean.TRUE.equals(request.sendEmail()), request.language());
    }

    /**
     * Creates a new invitation or reset link for a person, and emails it if asked.
     *
     * @param actor    the administrator
     * @param username the person's login name
     * @param request  the purpose and whether to email it
     * @return the person and the link
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if there is no such
     *                      person, 409 if the account's state does not fit the purpose, 422 if the purpose is invalid
     */
    @NotNull
    @Transactional
    public PeopleViews.PersonLink link(@NotNull final UserEntity actor,
                                       @NotNull final String username,
                                       @NotNull final PeopleViews.CreateLink request) {
        final LinkPurpose purpose;
        try {
            purpose = request.purpose() == null ? null : LinkPurpose.valueOf(request.purpose());
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid("The purpose " + request.purpose() + " is invalid; use INVITE or RESET");
        }
        final OneTimeLinks.CreatedLink link = this.accounts.createLink(actor, username, purpose);
        return this.sent(actor, this.accounts.find(username), link, Boolean.TRUE.equals(request.sendEmail()),
                request.language());
    }

    /**
     * Takes back a person's open links of a purpose.
     *
     * @param actor    the administrator
     * @param username the person's login name
     * @param purpose  the purpose
     * @return how many links were taken back
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if there is no such
     *                      person, 422 if the purpose is invalid
     */
    @Transactional
    public int cancelLinks(@NotNull final UserEntity actor,
                           @NotNull final String username,
                           @NotNull final String purpose) {
        requireAdministrator(actor);
        final LinkPurpose parsed;
        try {
            parsed = LinkPurpose.valueOf(purpose);
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid("The purpose " + purpose + " is invalid; use INVITE or RESET");
        }
        return this.links.cancel(this.accounts.find(username), parsed, actor);
    }

    /**
     * Removes a person from the server in one step.
     *
     * @param actor    the administrator
     * @param username the person's login name
     * @return what the removal did
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if there is no such
     *                      person, 409 if it is the actor or the last active administrator
     */
    @NotNull
    @Transactional
    public PeopleViews.Removal remove(@NotNull final UserEntity actor, @NotNull final String username) {
        requireAdministrator(actor);
        final UserEntity user = this.accounts.find(username);
        if (user.id().equals(actor.id())) {
            throw ApiException.conflict("You cannot remove yourself from the server; ask another administrator");
        }
        this.guard.requireAnother(actor, user, AdministratorGuard.Change.REMOVE);
        final List<String> handedOver = this.handOver(actor, user);
        final List<String> left = new ArrayList<>();
        for (final ProjectMemberEntity membership : this.members.findByUserId(user.id())) {
            left.add(this.projectName(membership.projectId()));
            this.members.delete(membership);
            this.events.event(SecurityEventKind.PROJECT_MEMBER_REMOVED).actor(actor).subject(user)
                    .detail("project", membership.projectId()).detail("role", membership.role())
                    .detail("reason", "removedFromStudio").record();
        }
        this.members.flush();
        for (final PersonDeparture departure : this.departures) {
            departure.depart(actor, user);
        }
        if (user.administrator()) {
            user.changeAdministrator(false);
            this.events.event(SecurityEventKind.ADMINISTRATOR_REVOKED).actor(actor).subject(user).record();
        }
        user.changeState(AccountState.DISABLED);
        this.users.saveAndFlush(user);
        final int ended = this.sessions.endAll(user.username());
        final int revoked = this.tokens.revokeAll(user, actor);
        this.links.cancel(user, LinkPurpose.INVITE, actor);
        this.links.cancel(user, LinkPurpose.RESET, actor);
        left.sort(Comparator.naturalOrder());
        this.events.event(SecurityEventKind.ACCOUNT_REMOVED).actor(actor).subject(user).detail("projects", left.size())
                .detail("handedOver", handedOver.size()).detail("endedSessions", ended)
                .detail("revokedTokens", revoked).record();
        return new PeopleViews.Removal(this.person(user), List.copyOf(left), handedOver, ended, revoked);
    }

    /**
     * Deletes the account of a person who never joined or was removed from the server.
     *
     * @param actor    the administrator
     * @param username the person's login name
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if there is no such
     *                      person, 409 if it is the actor or the account is active
     */
    @Transactional
    public void delete(@NotNull final UserEntity actor, @NotNull final String username) {
        requireAdministrator(actor);
        final UserEntity user = this.accounts.find(username);
        if (user.id().equals(actor.id())) {
            throw ApiException.conflict("You cannot delete your own account; ask another administrator");
        }
        if (user.state() == AccountState.ACTIVE) {
            throw ApiException.conflict(user.displayName() + " still has access; remove them from the server first, "
                    + "then delete the account");
        }
        this.guard.requireAnother(actor, user, AdministratorGuard.Change.DELETE);
        final List<String> handedOver = this.handOver(actor, user);
        for (final PersonDeparture departure : this.departures) {
            departure.depart(actor, user);
        }
        this.sessions.endAll(user.username());
        this.events.event(SecurityEventKind.ACCOUNT_DELETED).actor(actor).subject(user).detail("state", user.state())
                .detail("handedOver", handedOver.size()).record();
        this.users.delete(user);
        this.users.flush();
    }

    /**
     * Derives a free login name from a display name: letters and digits in lower case, other runs become a dot, and
     * a number is added while the name is taken.
     *
     * @param displayName the display name
     * @return a login name no account has
     * @throws ApiException with status 422 if the display name is missing
     */
    @NotNull
    public String freeUsername(@Nullable final String displayName) {
        if (displayName == null || displayName.isBlank()) {
            throw ApiException.invalid("The display name is missing");
        }
        final String base = baseUsername(displayName);
        for (int number = 1; number < 1_000; number++) {
            final String suffix = number == 1 ? "" : "-" + number;
            final String candidate = base.substring(0, Math.min(base.length(), AccountRules.MAX_USERNAME
                    - suffix.length())) + suffix;
            if (this.users.findByUsername(candidate).isEmpty()) {
                return candidate;
            }
        }
        throw ApiException.conflict("No free login name was found for " + displayName + "; give one");
    }

    /**
     * Turns a display name into the stem of a login name.
     *
     * @param displayName the display name
     * @return the stem, valid as a login name; {@code person} when the name has no Latin letters or digits
     */
    @NotNull
    static String baseUsername(@NotNull final String displayName) {
        final String folded = Normalizer.normalize(displayName, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "")
                .toLowerCase(Locale.ROOT).replace("ß", "ss");
        final String dotted = folded.replaceAll("[^a-z0-9]+", ".").replaceAll("^\\.+|\\.+$", "");
        final String cut = dotted.length() > AccountRules.MAX_USERNAME
                ? dotted.substring(0, AccountRules.MAX_USERNAME).replaceAll("\\.+$", "") : dotted;
        return AccountRules.isValidUsername(cut) ? cut : "person";
    }

    /**
     * Describes a person.
     *
     * @param user the account
     * @return the description
     */
    @NotNull
    private PeopleViews.Person person(@NotNull final UserEntity user) {
        final List<PeopleViews.Membership> memberships = this.members.findByUserId(user.id()).stream()
                .map(membership -> new PeopleViews.Membership(membership.projectId(),
                        this.projectName(membership.projectId()), membership.role().name(), membership.accessUntil(),
                        this.ownsAlone(membership)))
                .sorted(Comparator.comparing((PeopleViews.Membership membership) -> membership.projectName()
                        .toLowerCase(Locale.ROOT)).thenComparing(PeopleViews.Membership::projectId))
                .toList();
        final List<PeopleViews.GroupAccess> throughGroups = this.ways.throughGroupsOf(user.id()).stream()
                .map(this::groupAccess).flatMap(Optional::stream)
                .sorted(Comparator.comparing((PeopleViews.GroupAccess way) -> way.projectName()
                        .toLowerCase(Locale.ROOT))
                        .thenComparing(PeopleViews.GroupAccess::name))
                .toList();
        return new PeopleViews.Person(user.username(), user.displayName(), user.email(), user.administrator(),
                user.state().name(), user.createdAt(), user.lastSignInAt(), user.version(),
                AccountMapper.methods(this.methods.of(user)), this.methods.secondFactor(user), this.invitation(user),
                memberships, throughGroups, this.resetLink(user));
    }

    /**
     * Describes the newest reset link of an active person that still works, whether an administrator created it, the
     * host did, or the person asked for it on the sign-in page.
     *
     * @param user the account
     * @return the link, or {@code null} if the person is not active or no reset link works
     */
    @Nullable
    private PeopleViews.ResetLink resetLink(@NotNull final UserEntity user) {
        if (user.state() != AccountState.ACTIVE) {
            return null;
        }
        final Instant now = this.clock.instant();
        final Optional<AccountLinkEntity> newest = Stream.of(LinkPurpose.RESET, LinkPurpose.RECOVERY)
                .flatMap(purpose -> this.linkRows
                        .findByUserIdAndPurposeAndUsedAtIsNullAndCanceledAtIsNullOrderByCreatedAtAsc(user.id(), purpose)
                        .stream())
                .filter(link -> now.isBefore(link.expiresAt()))
                .max(Comparator.comparing(AccountLinkEntity::createdAt));
        if (newest.isEmpty()) {
            return null;
        }
        final AccountLinkEntity link = newest.get();
        final AccountViews.UserReference creator = link.createdBy() == null ? null
                : this.users.findById(link.createdBy()).map(AccountMapper::userReference).orElse(null);
        return new PeopleViews.ResetLink(creator, link.createdAt(), link.expiresAt());
    }

    /**
     * Describes a way a person reaches a project through a team or an organization.
     *
     * @param way the way
     * @return the description, or empty when its team or organization cannot be named
     */
    @NotNull
    private Optional<PeopleViews.GroupAccess> groupAccess(@NotNull final ProjectAccess.GroupWay way) {
        final String name = way.way().team() != null ? way.way().team().name()
                : way.way().organization() == null ? null : way.way().organization().name();
        return name == null ? Optional.empty() : Optional.of(new PeopleViews.GroupAccess(way.projectId(),
                this.projectName(way.projectId()), way.way().role().name(), way.way().source().name(), name));
    }

    /**
     * Describes the newest open invitation of an invited person.
     *
     * @param user the account
     * @return the invitation, or {@code null} if the person is not invited or has no open link
     */
    @Nullable
    private PeopleViews.Invitation invitation(@NotNull final UserEntity user) {
        if (user.state() != AccountState.INVITED) {
            return null;
        }
        final List<AccountLinkEntity> open = this.linkRows
                .findByUserIdAndPurposeAndUsedAtIsNullAndCanceledAtIsNullOrderByCreatedAtAsc(user.id(),
                        LinkPurpose.INVITE);
        if (open.isEmpty()) {
            return null;
        }
        final AccountLinkEntity newest = open.getLast();
        final AccountViews.UserReference creator = newest.createdBy() == null ? null
                : this.users.findById(newest.createdBy()).map(AccountMapper::userReference).orElse(null);
        final Instant now = this.clock.instant();
        return new PeopleViews.Invitation(creator, newest.createdAt(), newest.expiresAt(),
                !now.isBefore(newest.expiresAt()));
    }

    /**
     * Emails a new link if asked and possible, and describes the outcome.
     *
     * @param actor     the administrator
     * @param user      the account the link leads into
     * @param link      the link
     * @param sendEmail whether to email it
     * @param language  the language of the email
     * @return the person, the link and the outcome of the email
     */
    @NotNull
    private PeopleViews.PersonLink sent(@NotNull final UserEntity actor,
                                        @NotNull final UserEntity user,
                                        @NotNull final OneTimeLinks.CreatedLink link,
                                        final boolean sendEmail,
                                        @Nullable final String language) {
        String emailedTo = null;
        String problem = null;
        if (sendEmail) {
            problem = this.emailProblem(user, link);
            if (problem == null) {
                final String to = Objects.requireNonNull(user.email());
                final MailMessage message = link.purpose() == LinkPurpose.INVITE
                        ? MailTexts.invitation(language, to, actor.displayName(), user.displayName(), link.url(),
                        link.expiresAt())
                        : MailTexts.reset(language, to, user.displayName(), actor.displayName(), link.url(),
                        link.expiresAt());
                try {
                    this.mailer.send(message);
                    emailedTo = to;
                    this.events.event(SecurityEventKind.LINK_EMAILED).actor(actor).subject(user)
                            .detail("purpose", link.purpose()).record();
                } catch (final ApiException exception) {
                    problem = exception.getMessage();
                }
            }
        }
        return new PeopleViews.PersonLink(this.person(user), AccountMapper.link(link), emailedTo, problem);
    }

    /**
     * Tells why a link cannot be emailed.
     *
     * @param user the account the link leads into
     * @param link the link
     * @return the reason, or {@code null} if it can be emailed
     */
    @Nullable
    private String emailProblem(@NotNull final UserEntity user, @NotNull final OneTimeLinks.CreatedLink link) {
        if (user.email() == null) {
            return user.displayName() + " has no email address; pass the link on yourself";
        }
        if (!this.mailer.available()) {
            return "No email server is set up; pass the link on yourself, or set one up in the server settings";
        }
        if (!link.absolute()) {
            return "The server does not know its public address, so the link in an email would be incomplete; set "
                    + "the address in the server settings";
        }
        return null;
    }

    /**
     * Makes the actor owner of every personal project and every organization a departing person owns alone, so none
     * is left without an owner. Projects of organizations are skipped: the organization's owners keep them.
     *
     * @param actor the administrator
     * @param user  the departing person
     * @return the names of the organizations handed over, then of the projects, each group sorted
     */
    @NotNull
    @Unmodifiable
    private List<String> handOver(@NotNull final UserEntity actor, @NotNull final UserEntity user) {
        final List<String> names = new ArrayList<>();
        for (final ProjectMemberEntity membership : this.members.findByUserId(user.id())) {
            if (!this.ownsAlone(membership)) {
                continue;
            }
            final ProjectMemberEntity own = this.members.findByProjectIdAndUserId(membership.projectId(), actor.id())
                    .orElse(null);
            final ProjectRole previous = own == null ? null : own.role();
            if (own == null) {
                this.members.save(new ProjectMemberEntity(UUID.fromString(OrderedIds.next(this.clock)),
                        membership.projectId(), actor.id(), ProjectRole.OWNER));
            } else {
                own.changeRole(ProjectRole.OWNER);
                own.changeAccessUntil(null);
            }
            this.events.event(SecurityEventKind.PROJECT_ROLE_CHANGED).actor(actor).subject(actor)
                    .detail("project", membership.projectId()).detail("role", ProjectRole.OWNER)
                    .detail("previousRole", previous).detail("reason", "handedOver").record();
            names.add(this.projectName(membership.projectId()));
        }
        this.members.flush();
        names.sort(Comparator.naturalOrder());
        names.addAll(0, this.organizations.handOver(user, actor));
        return List.copyOf(names);
    }

    /**
     * Tells whether a membership is the only owner of a personal project, which would be left without owner when the
     * person goes. A project of an organization is always kept by the organization's owners.
     *
     * @param membership the membership
     * @return whether the membership owns a personal project alone
     */
    private boolean ownsAlone(@NotNull final ProjectMemberEntity membership) {
        if (membership.role() != ProjectRole.OWNER
                || this.members.countByProjectIdAndRole(membership.projectId(), ProjectRole.OWNER) > 1) {
            return false;
        }
        return this.projectRows.findById(membership.projectId()).map(project -> project.organizationId() == null)
                .orElse(false);
    }

    /**
     * Returns a project's name.
     *
     * @param projectId the project
     * @return its name, or the id if the project is gone
     */
    @NotNull
    private String projectName(@NotNull final UUID projectId) {
        return this.projectRows.findById(projectId).map(ProjectEntity::name).orElse(projectId.toString());
    }

    /**
     * Returns today in UTC.
     *
     * @return the day
     */
    @NotNull
    private LocalDate today() {
        return LocalDate.ofInstant(this.clock.instant(), ZoneOffset.UTC);
    }

    /**
     * Parses a project role.
     *
     * @param text the role's name
     * @return the role
     * @throws ApiException with status 422 if the role is missing or unknown
     */
    @NotNull
    private static ProjectRole role(@Nullable final String text) {
        if (text == null) {
            throw ApiException.invalid("The role is missing; use VIEWER, COMMENTER, EDITOR, ADMIN or OWNER");
        }
        try {
            return ProjectRole.valueOf(text);
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid("There is no role " + text + "; use VIEWER, COMMENTER, EDITOR, ADMIN or OWNER");
        }
    }

    /**
     * Reads the organization role of a new person.
     *
     * @param text the role's name, or {@code null} for {@code MEMBER}
     * @return the role
     * @throws ApiException with status 422 if there is no such role
     */
    @NotNull
    private static OrganizationRole organizationRole(@Nullable final String text) {
        if (text == null) {
            return OrganizationRole.MEMBER;
        }
        try {
            return OrganizationRole.valueOf(text);
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid("There is no organization role " + text + "; use MEMBER or OWNER");
        }
    }

    /**
     * Checks that a user administers the server.
     *
     * @param actor the user
     * @throws ApiException with status 403 if the user is no active administrator
     */
    private static void requireAdministrator(@NotNull final UserEntity actor) {
        if (!actor.active() || !actor.administrator()) {
            throw ApiException.forbidden("Only administrators manage the people of the server");
        }
    }
}
