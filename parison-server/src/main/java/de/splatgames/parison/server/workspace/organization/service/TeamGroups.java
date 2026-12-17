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
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationEntity;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamGroupEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamGroupRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamMemberEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamMemberRepository;
import de.splatgames.parison.server.workspace.organization.persistence.TeamRepository;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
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
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Fills teams from the groups of sign-in providers.
 *
 * <h2>Mappings</h2>
 * An owner of an organization maps a provider group to a team: "members of the Keycloak group {@code artists} are in
 * the team Artists". A provider is named by its key, the group by the name the provider sends at sign-in, compared
 * exactly. Mappings point at teams only, so a provider never makes anyone a server administrator or a project owner
 * through them.
 *
 * <h2>Keeping teams in step</h2>
 * The sign-in code calls {@link #sync(UserEntity, String, Collection, boolean)} each time a person signs in through a
 * provider, with the groups the provider sent. The person joins every mapped team of those groups they are not in
 * yet; such a membership is <em>managed</em>, naming the provider and the group, and makes them a member of the
 * team's organization. With {@code removeOnLoss}, the person also leaves every team the same provider added them to
 * whose groups they no longer have. Memberships added by hand are never removed, and adding by hand a person the
 * provider added makes the membership a hand-made one.
 *
 * <p>Every public method runs in its own transaction; {@link #sync} joins the caller's. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see TeamService
 */
@Service
public class TeamGroups {

    /**
     * Applies the organization rules.
     */
    @NotNull
    private final OrganizationService organizations;

    /**
     * Applies the team rules.
     */
    @NotNull
    private final TeamService teamService;

    /**
     * Reads organizations.
     */
    @NotNull
    private final OrganizationRepository organizationRepository;

    /**
     * Reads teams.
     */
    @NotNull
    private final TeamRepository teams;

    /**
     * Stores the mappings.
     */
    @NotNull
    private final TeamGroupRepository groups;

    /**
     * Stores who is in which team.
     */
    @NotNull
    private final TeamMemberRepository teamMembers;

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
     * @param organizations          applies the organization rules
     * @param teamService            applies the team rules
     * @param organizationRepository reads organizations
     * @param teams                  reads teams
     * @param groups                 stores the mappings
     * @param teamMembers            stores who is in which team
     * @param events                 writes the security log
     * @param clock                  the source of timestamps and ids
     * @throws NullPointerException if an argument is {@code null}
     */
    public TeamGroups(@NotNull final OrganizationService organizations,
                      @NotNull final TeamService teamService,
                      @NotNull final OrganizationRepository organizationRepository,
                      @NotNull final TeamRepository teams,
                      @NotNull final TeamGroupRepository groups,
                      @NotNull final TeamMemberRepository teamMembers,
                      @NotNull final SecurityEvents events,
                      @NotNull final Clock clock) {
        this.organizations = Objects.requireNonNull(organizations, "organizations");
        this.teamService = Objects.requireNonNull(teamService, "teamService");
        this.organizationRepository = Objects.requireNonNull(organizationRepository, "organizationRepository");
        this.teams = Objects.requireNonNull(teams, "teams");
        this.groups = Objects.requireNonNull(groups, "groups");
        this.teamMembers = Objects.requireNonNull(teamMembers, "teamMembers");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Maps a provider group to a team; mapping a group that is mapped already changes nothing.
     *
     * @param slug     the organization's short name
     * @param teamId   the team id
     * @param provider the provider key, or {@code null} if the request has none
     * @param group    the group, or {@code null} if the request has none
     * @param actor    the acting user, an owner of the organization
     * @return the team
     * @throws ApiException with status 403/404 per the organization's access rules or if it has no such team, 422 if
     *                      the provider key or the group breaks a rule of {@link OrganizationRules}
     */
    @NotNull
    @Transactional
    public TeamService.Team map(@NotNull final String slug,
                                @NotNull final UUID teamId,
                                @Nullable final String provider,
                                @Nullable final String group,
                                @NotNull final UserEntity actor) {
        final String checkedProvider = OrganizationRules.provider(provider);
        final String checkedGroup = OrganizationRules.group(group);
        final OrganizationEntity organization = this.organizations.require(slug, actor, OrganizationRole.OWNER);
        final TeamEntity team = this.teamService.team(organization, teamId);
        if (this.groups.findByProviderAndGroupNameAndTeamId(checkedProvider, checkedGroup, teamId).isEmpty()) {
            this.groups.saveAndFlush(new TeamGroupEntity(UUID.fromString(OrderedIds.next(this.clock)), teamId,
                    checkedProvider, checkedGroup));
            this.events.event(SecurityEventKind.ORGANIZATION_CHANGED).actor(actor).detail("organization", slug)
                    .detail("team", team.name()).detail("change", "groupMapped").detail("provider", checkedProvider)
                    .detail("group", checkedGroup).record();
        }
        return this.teamService.describe(team, actor);
    }

    /**
     * Ends the mapping of a provider group to a team. The memberships it brought stay until the person next signs in
     * through the provider, which removes them when the provider removes on loss.
     *
     * @param slug     the organization's short name
     * @param teamId   the team id
     * @param provider the provider key
     * @param group    the group
     * @param actor    the acting user, an owner of the organization
     * @throws ApiException with status 403/404 per the organization's access rules, if it has no such team or if the
     *                      group is not mapped to it
     */
    @Transactional
    public void unmap(@NotNull final String slug,
                      @NotNull final UUID teamId,
                      @NotNull final String provider,
                      @NotNull final String group,
                      @NotNull final UserEntity actor) {
        final OrganizationEntity organization = this.organizations.require(slug, actor, OrganizationRole.OWNER);
        final TeamEntity team = this.teamService.team(organization, teamId);
        final TeamGroupEntity mapping = this.groups.findByProviderAndGroupNameAndTeamId(provider, group, teamId)
                .orElseThrow(() -> ApiException.notFound("The group " + group + " of " + provider
                        + " does not fill the team " + team.name()));
        this.groups.delete(mapping);
        this.events.event(SecurityEventKind.ORGANIZATION_CHANGED).actor(actor).detail("organization", slug)
                .detail("team", team.name()).detail("change", "groupUnmapped").detail("provider", provider)
                .detail("group", group).record();
    }

    /**
     * Brings a person's team memberships in step with the groups a provider sent at sign-in.
     *
     * <p>No access check: the sign-in code calls this for the person who just signed in. Each change writes an
     * {@link SecurityEventKind#ORGANIZATION_MEMBERSHIP_CHANGED} event without an actor.
     *
     * @param person       the person who signed in, an active account
     * @param provider     the provider key
     * @param sentGroups   the groups the provider sent; empty when it sent none
     * @param removeOnLoss whether the person leaves the teams this provider added them to whose groups they lost
     * @return the teams the person joined and left, each ordered by name
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Transactional
    public Sync sync(@NotNull final UserEntity person,
                     @NotNull final String provider,
                     @NotNull final Collection<String> sentGroups,
                     final boolean removeOnLoss) {
        Objects.requireNonNull(person, "person");
        Objects.requireNonNull(provider, "provider");
        final Set<String> held = new TreeSet<>(Objects.requireNonNull(sentGroups, "sentGroups"));
        final Map<UUID, String> wanted = new TreeMap<>();
        for (final TeamGroupEntity mapping : this.groups.findByProvider(provider)) {
            if (held.contains(mapping.groupName())) {
                wanted.merge(mapping.teamId(), mapping.groupName(), (first, second) ->
                        first.compareTo(second) <= 0 ? first : second);
            }
        }
        final List<TeamEntity> joined = new ArrayList<>();
        for (final Map.Entry<UUID, String> entry : wanted.entrySet()) {
            final Optional<TeamEntity> team = this.teams.findById(entry.getKey());
            if (team.isEmpty() || this.teamMembers.findByTeamIdAndUserId(entry.getKey(), person.id()).isPresent()) {
                continue;
            }
            final OrganizationEntity organization = this.organizationRepository.findById(team.get().organizationId())
                    .orElseThrow();
            this.organizations.join(organization, person, null);
            this.teamMembers.save(new TeamMemberEntity(UUID.fromString(OrderedIds.next(this.clock)), entry.getKey(),
                    person.id(), provider, entry.getValue(), this.clock.instant()));
            this.events.event(SecurityEventKind.ORGANIZATION_MEMBERSHIP_CHANGED).subject(person)
                    .detail("organization", organization.slug()).detail("team", team.get().name())
                    .detail("change", "added").detail("provider", provider).record();
            joined.add(team.get());
        }
        final List<TeamEntity> left = new ArrayList<>();
        if (removeOnLoss) {
            for (final TeamMemberEntity membership : this.teamMembers.findByUserId(person.id())) {
                if (provider.equals(membership.managedBy()) && !wanted.containsKey(membership.teamId())) {
                    this.teamMembers.delete(membership);
                    final Optional<TeamEntity> team = this.teams.findById(membership.teamId());
                    final String slug = team.flatMap(found -> this.organizationRepository
                            .findById(found.organizationId())).map(OrganizationEntity::slug).orElse(null);
                    this.events.event(SecurityEventKind.ORGANIZATION_MEMBERSHIP_CHANGED).subject(person)
                            .detail("organization", slug).detail("team", team.map(TeamEntity::name).orElse(null))
                            .detail("change", "removed").detail("provider", provider).record();
                    team.ifPresent(left::add);
                }
            }
        }
        joined.sort(Comparator.comparing(TeamEntity::nameKey));
        left.sort(Comparator.comparing(TeamEntity::nameKey));
        return new Sync(joined, left);
    }

    /**
     * What a sync changed.
     *
     * @param joined the teams the person joined
     * @param left   the teams the person left
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Sync(@NotNull @Unmodifiable List<TeamEntity> joined, @NotNull @Unmodifiable List<TeamEntity> left) {

        /**
         * Copies the lists.
         *
         * @throws NullPointerException if a list is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Sync {
            joined = List.copyOf(joined);
            left = List.copyOf(left);
        }
    }
}
