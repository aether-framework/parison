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

package de.splatgames.parison.server.workspace.project.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.workspace.project.dto.ProjectViews;
import de.splatgames.parison.server.workspace.project.service.ProjectMapper;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lists, adds, changes and removes the members of a project at {@code /api/v1/projects/{projectId}/members}.
 *
 * <p>See {@link ProjectService} for who may change what. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Project members", description = "Who works in a project, with which role.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/members", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProjectMemberController {

    /**
     * Applies the project rules.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param projects    applies the project rules
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectMemberController(@NotNull final ProjectService projects, @NotNull final CurrentUser currentUser) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists the members of a project.
     *
     * @param projectId the project id
     * @return the members ordered by username
     */
    @NotNull
    @Operation(summary = "Lists the members of a project")
    @ApiResponse(responseCode = "200", description = "The members, ordered by username.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @GetMapping
    public List<ProjectViews.Member> list(@Parameter(description = "The project id.") @NotNull
                                          @PathVariable("projectId")
                                          final UUID projectId) {
        return this.projects.members(projectId, this.currentUser.require()).stream().map(ProjectMapper::member)
                .toList();
    }

    /**
     * Adds a member or changes a member's role.
     *
     * @param projectId the project id
     * @param username  the member's login name
     * @param body      the role
     * @return the membership
     */
    @NotNull
    @Operation(summary = "Adds a member or changes a role", description = "Needs ADMIN; granting or revoking OWNER "
            + "needs OWNER. The last owner cannot be demoted. The body may also suggest what the member will do, "
            + "which onboarding offers them; their own choice stays theirs.")
    @ApiResponse(responseCode = "200", description = "The membership.")
    @ApiResponse(responseCode = "403", description = "The user's role is too low.")
    @ApiResponse(responseCode = "404", description = "The project or the account does not exist, or the user is no "
            + "member.")
    @ApiResponse(responseCode = "409", description = "The change would leave the project without owner.")
    @ApiResponse(responseCode = "422", description = "The role is missing, or the suggestion names a malformed "
            + "activity or language.")
    @PutMapping(path = "/{username}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProjectViews.Member set(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                   final UUID projectId,
                                   @Parameter(description = "The member's login name.") @NotNull
                                   @PathVariable("username")
                                   final String username,
                                   @NotNull @RequestBody final ProjectViews.SetMember body) {
        return ProjectMapper.member(this.projects.setMember(projectId, username, body.role(),
                ProjectMapper.suggestion(body.suggestion()),
                this.currentUser.require()));
    }

    /**
     * Removes a member.
     *
     * @param projectId the project id
     * @param username  the member's login name
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Removes a member", description = "Members may leave; removing others needs ADMIN, "
            + "removing an owner needs OWNER. The last owner cannot leave.")
    @ApiResponse(responseCode = "204", description = "The member is removed.")
    @ApiResponse(responseCode = "403", description = "The user's role is too low.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, or the account is no member.")
    @ApiResponse(responseCode = "409", description = "The member is the last owner.")
    @DeleteMapping("/{username}")
    public ResponseEntity<Void> remove(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                       final UUID projectId,
                                       @Parameter(description = "The member's login name.") @NotNull
                                       @PathVariable("username")
                                       final String username) {
        this.projects.removeMember(projectId, username, this.currentUser.require());
        return ResponseEntity.noContent().build();
    }
}
