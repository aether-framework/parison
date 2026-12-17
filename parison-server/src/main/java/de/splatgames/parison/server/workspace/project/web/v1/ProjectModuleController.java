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

import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.modules.dto.ModuleInfo;
import de.splatgames.parison.server.workspace.project.dto.ProjectViews;
import de.splatgames.parison.server.workspace.project.enabling.EnablePlan;
import de.splatgames.parison.server.workspace.project.enabling.ModuleEnabling;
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
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Enables and disables the modules of a project at {@code /api/v1/projects/{projectId}/modules}.
 *
 * <p>Every refusal is an RFC 9457 problem document; see {@link ProjectService} for the rules. The controller is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Project modules", description = "The modules a project uses.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/modules", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProjectModuleController {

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
     * Plans and turns on a module with what comes along.
     */
    @NotNull
    private final ModuleEnabling enabling;

    /**
     * Creates the controller.
     *
     * @param projects    applies the project rules
     * @param currentUser returns the account of the current request
     * @param enabling    plans and turns on a module with what comes along
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectModuleController(@NotNull final ProjectService projects,
                                   @NotNull final CurrentUser currentUser,
                                   @NotNull final ModuleEnabling enabling) {
        this.projects = Objects.requireNonNull(projects, "projects");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.enabling = Objects.requireNonNull(enabling, "enabling");
    }

    /**
     * Lists the modules a project uses.
     *
     * @param projectId the project id
     * @return the modules in the order they were enabled
     */
    @NotNull
    @Operation(summary = "Lists the modules of a project")
    @ApiResponse(responseCode = "200", description = "The modules, in the order they were enabled.")
    @ApiResponse(responseCode = "404", description = "The project does not exist.")
    @GetMapping
    public List<ProjectViews.ProjectModule> list(@Parameter(description = "The project id.") @NotNull
                                                 @PathVariable("projectId") final UUID projectId) {
        return this.projects.modules(projectId, this.currentUser.require()).stream()
                .map(ProjectMapper::module).toList();
    }

    /**
     * Enables a module in a project.
     *
     * @param projectId the project id
     * @param moduleId  the module id
     * @return the enabled module
     */
    @NotNull
    @Operation(summary = "Enables a module in a project", description = "Enables an installed, active module. The "
            + "modules it depends on must be enabled first. Enabling an enabled module changes nothing.")
    @ApiResponse(responseCode = "200", description = "The module is enabled.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @ApiResponse(responseCode = "409", description = "A module it depends on is not enabled.")
    @ApiResponse(responseCode = "422", description = "The module is not installed or failed to load.")
    @PutMapping("/{moduleId}")
    public ProjectViews.ProjectModule enable(@Parameter(description = "The project id.") @NotNull
                                             @PathVariable("projectId")
                                             final UUID projectId,
                                             @Parameter(description = "The module id.", example = "acme.quests")
                                             @NotNull @PathVariable("moduleId") final String moduleId) {
        return ProjectMapper.module(this.projects.enable(projectId, moduleId, this.currentUser.require()));
    }

    /**
     * Describes what turning a module on would do, without doing it.
     *
     * @param projectId the project id
     * @param moduleId  the module id
     * @param folder    the folder created documents would go into, or {@code null} for the top of the project
     * @return the plan
     */
    @NotNull
    @Operation(summary = "Describes what turning a module on would do", description = "Lists, without changing "
            + "anything, every module that goes on with the module because it needs it and the project does not use "
            + "it yet, each with the module that needs it and what for, the module itself last; and every document "
            + "that is created: the one document of each type those modules hold once that the project has neither "
            + "in its tree nor in its trash, with the name and folder it gets. Turning the module on with the same "
            + "folder, while the project does not change in between, does exactly this. A module the project uses "
            + "already gets an empty plan.")
    @ApiResponse(responseCode = "200", description = "The plan.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN, or the user may not change "
            + "the folder.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the user is no member, or the "
            + "user does not see the folder.")
    @ApiResponse(responseCode = "422", description = "The module, or one it needs, is not installed or failed to "
            + "load, or a created document would break the project's path limits.")
    @GetMapping("/{moduleId}/plan")
    public ProjectViews.ModulePlan plan(@Parameter(description = "The project id.") @NotNull
                                        @PathVariable("projectId") final UUID projectId,
                                        @Parameter(description = "The module id.", example = "core.npc")
                                        @NotNull @PathVariable("moduleId") final String moduleId,
                                        @Parameter(description = "The folder created documents would go into; left "
                                                + "out for the top of the project.")
                                        @Nullable @RequestParam(name = "folder", required = false)
                                        final UUID folder) {
        final EnablePlan plan = this.enabling.plan(projectId, moduleId, folder, this.currentUser.require());
        return new ProjectViews.ModulePlan(plan.module(),
                plan.modules().stream().map(ProjectModuleController::step).toList(),
                plan.documents().stream().map(document -> new ProjectViews.PlannedDocument(document.module(),
                        document.type(), document.name(), document.folder())).toList());
    }

    /**
     * Turns a module on with the modules it needs and creates the documents held once.
     *
     * @param projectId the project id
     * @param moduleId  the module id
     * @param body      where created documents go, or {@code null} for the top of the project
     * @return what happened
     */
    @NotNull
    @Operation(summary = "Turns a module on with everything that comes along", description = "Turns on, in one "
            + "change, every module the plan of the module lists, each after those it needs, and creates the "
            + "documents it lists in the given folder. Refused as a whole: if a step fails, nothing changes. "
            + "Turning on a module the project uses already changes nothing and answers with empty lists.")
    @ApiResponse(responseCode = "200", description = "What happened: the modules turned on and the documents "
            + "created.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN, or the user may not change "
            + "the folder.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the user is no member, or the "
            + "user does not see the folder.")
    @ApiResponse(responseCode = "422", description = "The module, or one it needs, is not installed or failed to "
            + "load, or a created document would break the project's path limits.")
    @PostMapping(path = "/{moduleId}/enable")
    public ProjectViews.ModulesEnabled enableWithPlan(@Parameter(description = "The project id.") @NotNull
                                                      @PathVariable("projectId") final UUID projectId,
                                                      @Parameter(description = "The module id.",
                                                              example = "core.npc")
                                                      @NotNull @PathVariable("moduleId") final String moduleId,
                                                      @Nullable @RequestBody(required = false)
                                                      final ProjectViews.EnableModule body) {
        final ModuleEnabling.Enabled done = this.enabling.enable(projectId, moduleId,
                body == null ? null : body.folder(), this.currentUser.require());
        return new ProjectViews.ModulesEnabled(done.module(),
                done.modules().stream().map(ProjectModuleController::step).toList(),
                done.documents().stream().map(document -> new ProjectViews.CreatedDocument(document.id(),
                        document.moduleId(), document.typeName(), document.name(), document.folderId())).toList());
    }

    /**
     * Describes a module that goes on.
     *
     * @param step the step
     * @return its description
     */
    @NotNull
    private static ProjectViews.ModuleStep step(@NotNull final EnablePlan.Step step) {
        final LocalizedText reason = step.reason();
        return new ProjectViews.ModuleStep(step.module(), step.neededBy(),
                reason == null ? null : new ModuleInfo.Localized(reason.text(), reason.translations()));
    }

    /**
     * Disables a module in a project.
     *
     * @param projectId the project id
     * @param moduleId  the module id
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Disables a module in a project", description = "Disables a module no other enabled "
            + "module depends on. The module's documents stay in the project: they can be listed, read, renamed and "
            + "deleted, and their content can be changed again once the module is enabled again. Disabling never "
            + "deletes data.")
    @ApiResponse(responseCode = "204", description = "The module is disabled.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, the user is no member, or the "
            + "project does not use the module.")
    @ApiResponse(responseCode = "409", description = "Another enabled module depends on it.")
    @DeleteMapping("/{moduleId}")
    public ResponseEntity<Void> disable(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                        final UUID projectId,
                                        @Parameter(description = "The module id.", example = "acme.quests")
                                        @NotNull @PathVariable("moduleId") final String moduleId) {
        this.projects.disable(projectId, moduleId, this.currentUser.require());
        return ResponseEntity.noContent().build();
    }
}
