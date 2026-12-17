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

import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.service.UserReferences;
import de.splatgames.parison.server.workspace.organization.service.OrganizationService;
import de.splatgames.parison.server.workspace.project.dto.ProjectViews;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;

/**
 * Answers the project endpoints with descriptions of projects as the acting user sees them.
 *
 * <p>A description combines the project with the user's role in it, the modules it uses and who changed it last, so
 * it takes several calls of {@link ProjectService}. They are made here, in the order the endpoints need them, so a
 * controller hands over the acting user and gets a body back without ever holding an entity.
 *
 * <p>The component opens no transaction of its own: every call of {@link ProjectService} runs in the transaction
 * that method declares, exactly as if the controller made the calls. It is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectService
 * @see ProjectMapper
 */
@Component
public class ProjectResponses {

    /**
     * Applies the project rules.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Lists the projects of organizations.
     */
    @NotNull
    private final OrganizationService organizations;

    /**
     * Resolves who changed a project last.
     */
    @NotNull
    private final UserReferences users;

    /**
     * Creates the component.
     *
     * @param projects      applies the project rules
     * @param organizations lists the projects of organizations
     * @param users         resolves who changed a project last
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectResponses(@NotNull final ProjectService projects,
                            @NotNull final OrganizationService organizations,
                            @NotNull final UserReferences users) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.organizations = Objects.requireNonNull(organizations, "organizations");
        this.users = Objects.requireNonNull(users, "users");
    }

    /**
     * Describes the projects a user sees, as {@link ProjectService#list(UserEntity)} orders them.
     *
     * @param user the acting user
     * @return the descriptions
     */
    @NotNull
    @Unmodifiable
    public List<ProjectViews.Project> list(@NotNull final UserEntity user) {
        return this.projects.list(user).stream().map(project -> this.describe(project, user)).toList();
    }

    /**
     * Creates a project for the user or in an organization and describes it.
     *
     * @param name         the name, checked by {@link ProjectService#create(String, String, String, UserEntity)}
     * @param description  the description, or {@code null} for none
     * @param organization the slug of the organization it belongs to, or {@code null} for a personal project
     * @param user         the acting user
     * @return the description of the new project
     */
    @NotNull
    public ProjectViews.Project create(@Nullable final String name,
                                       @Nullable final String description,
                                       @Nullable final String organization,
                                       @NotNull final UserEntity user) {
        return this.describe(this.projects.create(name, description, organization, user), user);
    }

    /**
     * Gives a project to an organization or back to the people who own it, and describes the result.
     *
     * @param projectId       the project id
     * @param organization    the slug of the organization, or {@code null} for the people who own it
     * @param expectedVersion the version the client read
     * @param user            the acting user
     * @return the description of the project
     */
    @NotNull
    public ProjectViews.Project moveTo(@NotNull final UUID projectId,
                                       @Nullable final String organization,
                                       @Nullable final Long expectedVersion,
                                       @NotNull final UserEntity user) {
        return this.describe(this.projects.moveTo(projectId, organization, expectedVersion, user), user);
    }

    /**
     * Describes the projects of an organization the user can reach.
     *
     * @param slug the organization's short name
     * @param user the acting user, a member of the organization
     * @return the descriptions ordered by name
     * @see OrganizationService#projects(String, UserEntity)
     */
    @NotNull
    @Unmodifiable
    public List<ProjectViews.Project> ofOrganization(@NotNull final String slug, @NotNull final UserEntity user) {
        return this.organizations.projects(slug, user).stream().map(project -> this.describe(project, user)).toList();
    }

    /**
     * Describes one project the user may read.
     *
     * @param projectId the project id
     * @param user      the acting user
     * @return the description
     */
    @NotNull
    public ProjectViews.Project get(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        return this.describe(this.projects.get(projectId, user), user);
    }

    /**
     * Changes a project's name, description or both and describes the result.
     *
     * @param projectId       the project id
     * @param name            the new name, or {@code null} to keep it
     * @param description     the new description, the empty text to remove it, or {@code null} to keep it
     * @param expectedVersion the version the client read
     * @param user            the acting user
     * @return the description of the changed project
     */
    @NotNull
    public ProjectViews.Project update(@NotNull final UUID projectId,
                                       @Nullable final String name,
                                       @Nullable final String description,
                                       @Nullable final Long expectedVersion,
                                       @NotNull final UserEntity user) {
        return this.describe(this.projects.update(projectId, name, description, expectedVersion, user), user);
    }

    /**
     * Describes a project for a user: with the user's effective role, its organization, the modules it uses and who
     * changed it last.
     *
     * @param project the project
     * @param user    the acting user, who must reach the project or be an administrator
     * @return the description
     * @throws java.util.NoSuchElementException if the user has no role in the project
     */
    @NotNull
    private ProjectViews.Project describe(@NotNull final ProjectEntity project, @NotNull final UserEntity user) {
        return ProjectMapper.project(project, this.projects.roleOf(project.id(), user).orElseThrow(),
                this.projects.organizationOf(project), this.projects.modules(project.id(), user),
                this.users.find(project.updatedBy()));
    }
}
