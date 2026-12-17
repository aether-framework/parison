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
import de.splatgames.parison.server.workspace.project.service.ProjectResponses;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lists, creates, changes and deletes projects at {@code /api/v1/projects}.
 *
 * <p>Every refusal is an RFC 9457 problem document; see {@link ProjectService} for the rules. The controller is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Projects", description = "Projects, their names and descriptions.")
@RestController
@RequestMapping(path = "/api/v1/projects", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProjectController {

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
     * Describes projects as the current user sees them.
     */
    @NotNull
    private final ProjectResponses responses;

    /**
     * Creates the controller.
     *
     * @param projects    applies the project rules
     * @param currentUser returns the account of the current request
     * @param responses   describes projects as the current user sees them
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectController(@NotNull final ProjectService projects,
                             @NotNull final CurrentUser currentUser,
                             @NotNull final ProjectResponses responses) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.responses = Objects.requireNonNull(responses, "responses");
    }

    /**
     * Lists every project.
     *
     * @return the projects, newest first
     */
    @NotNull
    @Operation(summary = "Lists the projects", description = "Returns the projects the user is a member of, every "
            + "project for administrators; newest first.")
    @ApiResponse(responseCode = "200", description = "The projects.")
    @GetMapping
    public List<ProjectViews.Project> list() {
        return this.responses.list(this.currentUser.require());
    }

    /**
     * Creates a project.
     *
     * @param body the project name and description
     * @return the new project, with its location
     */
    @NotNull
    @Operation(summary = "Creates a project", description = "Creates a project without modules, with a name and an "
            + "optional one-line description. A personal project gets the user as its owner; a project created in "
            + "an organization, which only its owners may do, belongs to the organization and its owners own it.")
    @ApiResponse(responseCode = "201", description = "The new project; the Location header points to it.")
    @ApiResponse(responseCode = "403", description = "The user belongs to the organization without owning it.")
    @ApiResponse(responseCode = "404", description = "The organization does not exist or the user does not belong "
            + "to it.")
    @ApiResponse(responseCode = "422", description = "The name is missing or breaks a naming rule, or the "
            + "description is longer than 200 characters, blank, padded with white space or has a control "
            + "character.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ProjectViews.Project> create(@NotNull @RequestBody final ProjectViews.CreateProject body) {
        final ProjectViews.Project project = this.responses.create(body.name(), body.description(),
                body.organization(), this.currentUser.require());
        return ResponseEntity.created(URI.create("/api/v1/projects/" + project.id())).body(project);
    }

    /**
     * Returns a project.
     *
     * @param projectId the project id
     * @return the project
     */
    @NotNull
    @Operation(summary = "Returns a project")
    @ApiResponse(responseCode = "200", description = "The project.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @GetMapping("/{projectId}")
    public ProjectViews.Project get(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                    final UUID projectId) {
        return this.responses.get(projectId, this.currentUser.require());
    }

    /**
     * Renames a project, changes its description, or both.
     *
     * @param projectId the project id
     * @param body      the new name or description and the version the change is based on
     * @return the changed project
     */
    @NotNull
    @Operation(summary = "Changes the name or description of a project", description = "Changes the name, the "
            + "description or both if the project still has the version the client sends. A field that is absent or "
            + "null stays as it is; an empty description removes it. The change raises the version and records the "
            + "user as the one who last changed the project.")
    @ApiResponse(responseCode = "200", description = "The changed project.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @ApiResponse(responseCode = "409", description = "The project changed since the client read it.")
    @ApiResponse(responseCode = "422", description = "Neither name nor description is sent, the version is "
            + "missing, or the name or description breaks a rule.")
    @PatchMapping(path = "/{projectId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProjectViews.Project update(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                       final UUID projectId,
                                       @NotNull @RequestBody final ProjectViews.UpdateProject body) {
        return this.responses.update(projectId, body.name(), body.description(), body.version(),
                this.currentUser.require());
    }

    /**
     * Gives a project to an organization or back to the people who own it.
     *
     * @param projectId the project id
     * @param body      the organization and the version the change is based on
     * @return the project
     */
    @NotNull
    @Operation(summary = "Moves a project to an organization or back to people", description = "Gives the project "
            + "to an organization, whose owners then own it, or back to the people who own it, which makes the user "
            + "one of its owners. Needs OWNER in the project and, for an organization, owning it. Roles of teams of "
            + "any other organization end. Moving a project to where it is changes nothing.")
    @ApiResponse(responseCode = "200", description = "The project where it now belongs.")
    @ApiResponse(responseCode = "403", description = "The user is no owner of the project, or belongs to the "
            + "organization without owning it.")
    @ApiResponse(responseCode = "404", description = "The project or the organization does not exist, or the user "
            + "cannot reach it.")
    @ApiResponse(responseCode = "409", description = "The project changed since the client read it.")
    @ApiResponse(responseCode = "422", description = "The version is missing.")
    @PutMapping(path = "/{projectId}/organization", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProjectViews.Project move(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                     final UUID projectId,
                                     @NotNull @RequestBody final ProjectViews.MoveProject body) {
        return this.responses.moveTo(projectId, body.organization(), body.version(), this.currentUser.require());
    }

    /**
     * Deletes a project with all its documents.
     *
     * @param projectId the project id
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Deletes a project", description = "Deletes the project together with all its documents.")
    @ApiResponse(responseCode = "204", description = "The project is deleted.")
    @ApiResponse(responseCode = "403", description = "The user is no owner.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @DeleteMapping("/{projectId}")
    public ResponseEntity<Void> delete(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                       final UUID projectId) {
        this.projects.delete(projectId, this.currentUser.require());
        return ResponseEntity.noContent().build();
    }
}
