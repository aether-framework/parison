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

import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.identity.profile.dto.ProfileViews;
import de.splatgames.parison.server.workspace.organization.dto.OrganizationViews;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationEntity;
import de.splatgames.parison.server.workspace.organization.persistence.TeamEntity;
import java.util.List;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Turns stored organizations and teams into the bodies the endpoints return.
 *
 * <p>The mapping lives beside the services so that the request and response records stay free of entities and a
 * controller never names one. The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OrganizationViews
 */
public final class OrganizationMapper {

    /**
     * Prevents instantiation; the class only offers static mappings.
     */
    private OrganizationMapper() {
    }

    /**
     * Refers to an organization.
     *
     * @param organization the organization, or {@code null}
     * @return the reference, or {@code null} if there is no organization
     */
    @Nullable
    @Contract("null -> null; !null -> !null")
    public static OrganizationViews.OrganizationReference reference(@Nullable final OrganizationEntity organization) {
        return organization == null ? null
                : new OrganizationViews.OrganizationReference(organization.slug(), organization.name());
    }

    /**
     * Refers to a team.
     *
     * @param team the team, or {@code null}
     * @return the reference, or {@code null} if there is no team
     */
    @Nullable
    @Contract("null -> null; !null -> !null")
    public static OrganizationViews.TeamReference reference(@Nullable final TeamEntity team) {
        return team == null ? null : new OrganizationViews.TeamReference(team.id(), team.name());
    }

    /**
     * Describes an organization.
     *
     * @param overview the organization with its counts and the role of the user asking
     * @return the description
     */
    @NotNull
    public static OrganizationViews.Organization organization(@NotNull final OrganizationService.Overview overview) {
        final OrganizationEntity organization = overview.organization();
        return new OrganizationViews.Organization(organization.slug(), organization.name(), overview.role(),
                overview.members(), overview.teams(), overview.projects(), organization.createdAt(),
                organization.version());
    }

    /**
     * Describes a person in an organization.
     *
     * @param member the member with their teams
     * @return the description
     */
    @NotNull
    public static OrganizationViews.OrganizationMember member(@NotNull final OrganizationService.Member member) {
        return new OrganizationViews.OrganizationMember(member.user().username(), member.user().displayName(),
                member.role(), member.teams().stream().map(team -> new OrganizationViews.TeamReference(team.id(),
                team.name())).toList(), member.addedAt());
    }

    /**
     * Describes a team.
     *
     * @param team the team with its members, projects and groups
     * @return the description
     */
    @NotNull
    public static OrganizationViews.Team team(@NotNull final TeamService.Team team) {
        return new OrganizationViews.Team(team.team().id(), team.team().name(), team.team().description(),
                team.members().stream().map(member -> new OrganizationViews.TeamMember(member.user().username(),
                        member.user().displayName(), member.provider(), member.group())).toList(),
                team.projects().stream().map(project -> new OrganizationViews.TeamProject(project.id(),
                        project.name(), project.role())).toList(),
                team.groups().stream().map(group -> new OrganizationViews.TeamGroup(group.provider(),
                        group.groupName())).toList(),
                team.team().version(), suggestion(team.team()));
    }

    /**
     * Describes what a team suggests its people do.
     *
     * @param team the team
     * @return the suggestion, or {@code null} if the team suggests nothing
     */
    @Nullable
    private static ProfileViews.Suggestion suggestion(@NotNull final TeamEntity team) {
        final List<String> activities = JsonText.readStrings(team.suggestedActivities());
        if (activities == null && team.suggestedLanguage() == null) {
            return null;
        }
        return new ProfileViews.Suggestion(activities == null ? List.of() : activities, team.suggestedLanguage());
    }
}
