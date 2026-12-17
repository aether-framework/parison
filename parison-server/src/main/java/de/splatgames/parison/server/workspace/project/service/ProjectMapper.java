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

import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.profile.dto.ProfileViews;
import de.splatgames.parison.server.workspace.organization.dto.OrganizationViews;
import de.splatgames.parison.server.workspace.organization.persistence.OrganizationEntity;
import de.splatgames.parison.server.workspace.organization.service.OrganizationMapper;
import de.splatgames.parison.server.workspace.project.dto.ProjectViews;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.persistence.ProjectModuleEntity;
import java.util.List;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Turns stored projects, members and module records into the bodies the project endpoints return.
 *
 * <p>The mapping lives beside the services so that the request and response records stay free of entities and a
 * controller never names one: it passes what {@link ProjectService} returns straight to a method here.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectViews
 */
public final class ProjectMapper {

    /**
     * Prevents instantiation; the class only offers static mappings.
     */
    private ProjectMapper() {
    }

    /**
     * Describes a project.
     *
     * @param project   the project
     * @param role         the effective role of the user asking
     * @param organization the organization it belongs to, or {@code null} if it belongs to its owners
     * @param modules   the modules it uses, in the order they were enabled
     * @param updatedBy who last changed the project, or {@code null} if nobody is recorded
     * @return the description
     */
    @NotNull
    public static ProjectViews.Project project(@NotNull final ProjectEntity project,
                                               @NotNull final ProjectRole role,
                                               @Nullable final OrganizationEntity organization,
                                               @NotNull final List<ProjectModuleEntity> modules,
                                               @Nullable final AccountViews.UserReference updatedBy) {
        return new ProjectViews.Project(project.id(), project.name(), project.description(), role,
                OrganizationMapper.reference(organization), project.createdAt(), project.updatedAt(), updatedBy,
                project.version(), modules.stream().map(ProjectModuleEntity::moduleId).toList());
    }

    /**
     * Describes a member.
     *
     * @param member the member
     * @return the description
     */
    @NotNull
    public static ProjectViews.Member member(@NotNull final ProjectService.Member member) {
        return new ProjectViews.Member(member.user().username(), member.user().displayName(), member.role(),
                member.directRole(), member.ways().stream().map(ProjectMapper::access).toList(),
                suggestion(member.suggestion()), member.endsAt());
    }

    /**
     * Describes one way a person reaches a project.
     *
     * @param way the way
     * @return the description
     */
    @NotNull
    public static ProjectViews.Access access(@NotNull final ProjectAccess.Way way) {
        return new ProjectViews.Access(way.source(), way.role(), OrganizationMapper.reference(way.team()),
                OrganizationMapper.reference(way.organization()));
    }

    /**
     * Describes the teams of a project.
     *
     * @param overview the teams with a role and the organization's other teams
     * @return the description
     */
    @NotNull
    public static ProjectViews.ProjectTeams teams(@NotNull final ProjectTeams.Overview overview) {
        return new ProjectViews.ProjectTeams(OrganizationMapper.reference(overview.organization()),
                overview.teams().stream().map(ProjectMapper::team).toList(),
                overview.available().stream().map(team -> new OrganizationViews.TeamReference(team.id(),
                        team.name())).toList());
    }

    /**
     * Describes a team with a role in a project.
     *
     * @param grant the team, its role and its members
     * @return the description
     */
    @NotNull
    public static ProjectViews.ProjectTeam team(@NotNull final ProjectTeams.Grant grant) {
        return new ProjectViews.ProjectTeam(new OrganizationViews.TeamReference(grant.team().id(),
                grant.team().name()), grant.role(), grant.members().stream()
                .map(user -> new AccountViews.UserReference(user.username(), user.displayName())).toList());
    }

    /**
     * Describes what a member was suggested to do.
     *
     * @param suggestion the suggestion, or {@code null}
     * @return the body, or {@code null} if nothing was suggested
     */
    @Nullable
    public static ProfileViews.Suggestion suggestion(@Nullable final ProjectService.Suggestion suggestion) {
        return suggestion == null ? null : new ProfileViews.Suggestion(suggestion.activities(),
                suggestion.language(), suggestion.team());
    }

    /**
     * Reads what a request suggests a member would do.
     *
     * @param suggestion the body, or {@code null}
     * @return the suggestion, or {@code null} if the request has none
     */
    @Nullable
    public static ProjectService.Suggestion suggestion(@Nullable final ProfileViews.Suggestion suggestion) {
        return suggestion == null ? null : new ProjectService.Suggestion(suggestion.activities(),
                suggestion.language());
    }

    /**
     * Describes a module record.
     *
     * @param record the record
     * @return the description
     */
    @NotNull
    public static ProjectViews.ProjectModule module(@NotNull final ProjectModuleEntity record) {
        return new ProjectViews.ProjectModule(record.moduleId(), record.enabledAt());
    }
}
