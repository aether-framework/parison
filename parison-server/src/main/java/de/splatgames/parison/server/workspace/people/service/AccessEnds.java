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

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.AccountMapper;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventVia;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.mail.service.MailTexts;
import de.splatgames.parison.server.platform.mail.service.Mailer;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.workspace.people.dto.PeopleViews;
import de.splatgames.parison.server.workspace.project.persistence.MemberAccessRepository;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectMemberEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectRepository;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Project memberships with an end: "who works on this project until when?".
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>A membership may carry a last day, inclusive; it ends once that day is over in UTC. The last day is today or
 *       later when it is set. An owner's membership has no end: a project must keep its owners.</li>
 *   <li>Setting it needs the role {@code ADMIN} in the project, as changing a membership does.</li>
 *   <li>{@link #run()} runs every hour (property {@value #CRON_PROPERTY}, {@code -} turns it off). It ends the
 *       memberships whose last day is over and, {@value #NOTICE_DAYS} days before the end, emails the project's owners
 *       once if an email server is set up.</li>
 *   <li>{@link #notices} tells the people who should know, in the interface, about ends within the next
 *       {@value #NOTICE_DAYS} days: the project's owners and admins, and the member themselves.</li>
 *   <li>Every change and every ended membership writes the security log.</li>
 * </ul>
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see People
 */
@Service
public class AccessEnds {

    /**
     * The property with the cron expression of {@link #run()}.
     */
    public static final String CRON_PROPERTY = "parison.people.access-cron";

    /**
     * When {@link #run()} runs without the property: every hour, at seven past.
     */
    public static final String DEFAULT_CRON = "0 7 * * * *";

    /**
     * How many days before the end the people who should know are told.
     */
    public static final int NOTICE_DAYS = 7;

    /**
     * Logs what a run ended and emails that failed.
     */
    private static final Logger LOG = LoggerFactory.getLogger(AccessEnds.class);

    /**
     * Reads memberships by person and by last day.
     */
    @NotNull
    private final MemberAccessRepository members;

    /**
     * Names projects.
     */
    @NotNull
    private final ProjectRepository projectRows;

    /**
     * Checks the role of who changes a membership.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Finds accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Emails the owners.
     */
    @NotNull
    private final Mailer mailer;

    /**
     * Gives the address of the members page in an email.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The source of today.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param members     reads memberships by person and by last day
     * @param projectRows names projects
     * @param projects    checks the role of who changes a membership
     * @param users       finds accounts
     * @param mailer      emails the owners
     * @param settings    gives the address of the members page in an email
     * @param events      writes the security log
     * @param clock       the source of today
     * @throws NullPointerException if an argument is {@code null}
     */
    public AccessEnds(@NotNull final MemberAccessRepository members,
                      @NotNull final ProjectRepository projectRows,
                      @NotNull final ProjectService projects,
                      @NotNull final UserRepository users,
                      @NotNull final Mailer mailer,
                      @NotNull final ServerSettings settings,
                      @NotNull final SecurityEvents events,
                      @NotNull final Clock clock) {
        this.members = Objects.requireNonNull(members, "members");
        this.projectRows = Objects.requireNonNull(projectRows, "projectRows");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.users = Objects.requireNonNull(users, "users");
        this.mailer = Objects.requireNonNull(mailer, "mailer");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Checks that a membership with a role may have a last day.
     *
     * @param role  the role
     * @param until the last day, or {@code null} for none
     * @param today today in UTC
     * @throws ApiException with status 422 if an owner would get an end, or the day is before today
     */
    static void requireAllowed(@NotNull final ProjectRole role,
                               @Nullable final LocalDate until,
                               @NotNull final LocalDate today) {
        if (until == null) {
            return;
        }
        if (role == ProjectRole.OWNER) {
            throw ApiException.invalid("An owner's access has no end; give them another role first");
        }
        if (until.isBefore(today)) {
            throw ApiException.invalid("The last day " + until + " is in the past; choose today or a later day");
        }
    }

    /**
     * Sets, changes or removes the last day of a membership.
     *
     * @param actor     who changes it
     * @param projectId the project
     * @param username  the member's login name
     * @param until     the last day, inclusive, or {@code null} for no end
     * @return the membership's last day after the change
     * @throws ApiException with status 403 if {@code actor} is no admin of the project, 404 if the project, the
     *                      account or the membership does not exist or the project is not visible to the actor, 422 if
     *                      the member is an owner or the day is in the past
     */
    @NotNull
    @Transactional
    public PeopleViews.MemberAccess change(@NotNull final UserEntity actor,
                                           @NotNull final UUID projectId,
                                           @NotNull final String username,
                                           @Nullable final LocalDate until) {
        this.projects.require(projectId, actor, ProjectRole.ADMIN);
        final UserEntity member = this.users.findByUsername(username)
                .orElseThrow(() -> ApiException.notFound("There is no user " + username));
        final ProjectMemberEntity membership = this.members.findByProjectIdAndUserId(projectId, member.id())
                .orElseThrow(() -> ApiException.notFound(username + " is no member of project " + projectId));
        requireAllowed(membership.role(), until, this.today());
        if (!Objects.equals(membership.accessUntil(), until)) {
            membership.changeAccessUntil(until);
            this.members.saveAndFlush(membership);
            this.events.event(SecurityEventKind.PROJECT_ACCESS_END_CHANGED).actor(actor).subject(member)
                    .detail("project", projectId).detail("accessUntil", until == null ? "none" : until).record();
        }
        return new PeopleViews.MemberAccess(projectId, member.username(), membership.accessUntil());
    }

    /**
     * Returns the memberships ending within the next days that a person should know about: in projects where they
     * are owner or admin, and their own.
     *
     * @param viewer the person
     * @return the ends, earliest first
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<PeopleViews.AccessEnding> notices(@NotNull final UserEntity viewer) {
        final LocalDate today = this.today();
        final List<PeopleViews.AccessEnding> notices = new ArrayList<>();
        for (final ProjectMemberEntity membership : this.members
                .findByAccessUntilLessThanEqualOrderByAccessUntilAsc(today.plusDays(NOTICE_DAYS))) {
            final LocalDate until = Objects.requireNonNull(membership.accessUntil());
            if (until.isBefore(today)) {
                continue;
            }
            final boolean self = membership.userId().equals(viewer.id());
            final boolean manages = this.members.findByProjectIdAndUserId(membership.projectId(), viewer.id())
                    .map(own -> own.role().includes(ProjectRole.ADMIN)).orElse(false);
            if (!self && !manages) {
                continue;
            }
            final Optional<UserEntity> member = this.users.findById(membership.userId());
            final Optional<ProjectEntity> project = this.projectRows.findById(membership.projectId());
            if (member.isPresent() && project.isPresent()) {
                notices.add(new PeopleViews.AccessEnding(project.get().id(), project.get().name(),
                        AccountMapper.userReference(member.get()), until, self));
            }
        }
        return List.copyOf(notices);
    }

    /**
     * Ends the memberships whose last day is over, and tells the owners of the ones that end soon.
     *
     * @return how many memberships ended
     */
    @Scheduled(cron = "${" + CRON_PROPERTY + ":" + DEFAULT_CRON + "}")
    @Transactional
    public int run() {
        final LocalDate today = this.today();
        int ended = 0;
        for (final ProjectMemberEntity membership : this.members.findByAccessUntilBefore(today)) {
            if (membership.role() == ProjectRole.OWNER) {
                continue;
            }
            final UserEntity member = this.users.findById(membership.userId()).orElse(null);
            this.members.delete(membership);
            this.events.event(SecurityEventKind.PROJECT_ACCESS_ENDED).subject(member).via(SecurityEventVia.SERVER)
                    .detail("project", membership.projectId()).detail("role", membership.role())
                    .detail("accessUntil", membership.accessUntil()).record();
            ended++;
        }
        this.members.flush();
        if (ended > 0) {
            LOG.info("Ended {} project memberships whose last day was over", ended);
        }
        if (this.mailer.available()) {
            this.tellOwners(today);
        }
        return ended;
    }

    /**
     * Emails the owners of each project about memberships that end within the next days, once per membership.
     *
     * @param today today in UTC
     */
    private void tellOwners(@NotNull final LocalDate today) {
        for (final ProjectMemberEntity membership : this.members
                .findByAccessUntilLessThanEqualOrderByAccessUntilAsc(today.plusDays(NOTICE_DAYS))) {
            if (membership.accessNoticeSentAt() != null
                    || Objects.requireNonNull(membership.accessUntil()).isBefore(today)) {
                continue;
            }
            final UserEntity member = this.users.findById(membership.userId()).orElse(null);
            final ProjectEntity project = this.projectRows.findById(membership.projectId()).orElse(null);
            if (member == null || project == null) {
                continue;
            }
            final String url = this.settings.publicUrl().map(base -> base + "/projects/" + project.id() + "/members")
                    .orElse(null);
            for (final ProjectMemberEntity owner : this.members.findByProjectIdAndRole(project.id(),
                    ProjectRole.OWNER)) {
                this.users.findById(owner.userId()).filter(UserEntity::active).filter(user -> user.email() != null)
                        .ifPresent(user -> {
                            try {
                                this.mailer.send(MailTexts.accessEnding(Objects.requireNonNull(user.email()),
                                        user.displayName(), member.displayName(), project.name(),
                                        Objects.requireNonNull(membership.accessUntil()), url));
                            } catch (final ApiException exception) {
                                LOG.warn("The notice of an ending membership could not be emailed: {}",
                                        exception.getMessage());
                            }
                        });
            }
            membership.accessNoticeSent(this.clock.instant());
        }
        this.members.flush();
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
}
