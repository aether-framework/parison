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
import de.splatgames.parison.server.workspace.project.service.ProjectTeams;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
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
 * Lists the teams with a role in a project and gives, changes and ends those roles at
 * {@code /api/v1/projects/{projectId}/teams}.
 *
 * <p>See {@link ProjectTeams} for the rules. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Project members", description = "Who works in a project, with which role.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/teams", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProjectTeamController {

    /**
     * Applies the rules of team roles.
     */
    @NotNull
    private final ProjectTeams teams;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param teams       applies the rules of team roles
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectTeamController(@NotNull final ProjectTeams teams, @NotNull final CurrentUser currentUser) {
        this.teams = Objects.requireNonNull(teams, "teams");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists the teams of a project.
     *
     * @param projectId the project id
     * @return the teams with a role, and the organization's other teams for a user who manages the project
     */
    @NotNull
    @Operation(summary = "Lists the teams with a role in a project", description = "Every member of such a team has "
            + "at least the team's role in the project. A user with ADMIN also gets the organization's other teams, "
            + "which can be given a role. A personal project has no teams.")
    @ApiResponse(responseCode = "200", description = "The teams.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user cannot reach it.")
    @GetMapping
    public ProjectViews.ProjectTeams list(@Parameter(description = "The project id.") @NotNull
                                          @PathVariable("projectId")
                                          final UUID projectId) {
        return ProjectMapper.teams(this.teams.overview(projectId, this.currentUser.require()));
    }

    /**
     * Gives a team a role in a project, or changes it.
     *
     * @param projectId the project id
     * @param teamId    the team id
     * @param body      the role
     * @return the team with its role
     */
    @NotNull
    @Operation(summary = "Gives a team a role in a project", description = "Needs ADMIN. Only teams of the "
            + "project's organization can have a role, and only VIEWER, COMMENTER, EDITOR or ADMIN.")
    @ApiResponse(responseCode = "200", description = "The team with its role and members.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the user cannot reach it, or its "
            + "organization has no such team.")
    @ApiResponse(responseCode = "409", description = "The project belongs to no organization.")
    @ApiResponse(responseCode = "422", description = "The role is missing or OWNER.")
    @PutMapping(path = "/{teamId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProjectViews.ProjectTeam set(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                        final UUID projectId,
                                        @Parameter(description = "The team id.") @NotNull @PathVariable("teamId")
                                        final UUID teamId,
                                        @NotNull @RequestBody final ProjectViews.SetTeam body) {
        return ProjectMapper.team(this.teams.set(projectId, teamId, body.role(), this.currentUser.require()));
    }

    /**
     * Ends a team's role in a project.
     *
     * @param projectId the project id
     * @param teamId    the team id
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Ends a team's role in a project", description = "Needs ADMIN. The team's members keep "
            + "what their own memberships give them.")
    @ApiResponse(responseCode = "204", description = "The team has no role in the project any more.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the user cannot reach it, or the "
            + "team has no role in it.")
    @DeleteMapping("/{teamId}")
    public ResponseEntity<Void> remove(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                       final UUID projectId,
                                       @Parameter(description = "The team id.") @NotNull @PathVariable("teamId")
                                       final UUID teamId) {
        this.teams.remove(projectId, teamId, this.currentUser.require());
        return ResponseEntity.noContent().build();
    }
}
