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

package de.splatgames.parison.server.content.template.web.v1;

import de.splatgames.parison.server.content.template.dto.FolderTemplateViews;
import de.splatgames.parison.server.content.template.service.FolderTemplates;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets server administrators manage the server's folder templates: upload, correct and delete their own, and turn
 * any template, uploaded or shipped by a module, off and on.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderTemplates
 */
@Tag(name = "Server folder templates", description = "The folder templates a server offers, managed by its "
        + "administrators.")
@RestController
@RequestMapping(path = "/api/v1/server/folder-templates", produces = MediaType.APPLICATION_JSON_VALUE)
public class ServerFolderTemplateController {

    /**
     * Manages the templates.
     */
    @NotNull
    private final FolderTemplates templates;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param templates   manages the templates
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ServerFolderTemplateController(@NotNull final FolderTemplates templates,
                                          @NotNull final CurrentUser currentUser) {
        this.templates = Objects.requireNonNull(templates, "templates");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists every template.
     *
     * @return the templates
     */
    @NotNull
    @Operation(summary = "Lists the server's folder templates", description = "Every template: those administrators "
            + "uploaded, by name, then those modules ship, in the modules' load order, each with whether it is "
            + "offered and, if it cannot be used, its problems with lines and columns.")
    @ApiResponse(responseCode = "200", description = "The templates.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @GetMapping
    public List<FolderTemplateViews.Managed> list() {
        return this.templates.managed(this.currentUser.require());
    }

    /**
     * Uploads a template.
     *
     * @param body the YAML
     * @return the stored template, or the problems that refused it
     */
    @NotNull
    @Operation(summary = "Uploads a folder template", description = "Checks the YAML and stores it, offered from the "
            + "start. A file with problems is refused with every problem and stores nothing; fix the file and send "
            + "it again.")
    @ApiResponse(responseCode = "201", description = "The template was stored; problems is empty.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @ApiResponse(responseCode = "422", description = "The file has problems, which the body lists with lines and "
            + "columns.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<FolderTemplateViews.Upload> upload(@NotNull @RequestBody
                                                             final FolderTemplateViews.Source body) {
        return answer(this.templates.upload(this.currentUser.require(), body.source()), HttpStatus.CREATED);
    }

    /**
     * Replaces an uploaded template with a corrected file.
     *
     * @param id   the template's id
     * @param body the YAML and the version it is based on
     * @return the stored template, or the problems that refused the correction
     */
    @NotNull
    @Operation(summary = "Corrects an uploaded folder template", description = "Checks the YAML and replaces the "
            + "template's file with it; whether it is offered stays as it was. Projects that started from the "
            + "template keep their folders. A file with problems is refused and changes nothing.")
    @ApiResponse(responseCode = "200", description = "The template was replaced; problems is empty.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @ApiResponse(responseCode = "404", description = "There is no uploaded template of that id.")
    @ApiResponse(responseCode = "409", description = "Someone else changed the template "
            + "(urn:parison:problem:version-conflict).")
    @ApiResponse(responseCode = "422", description = "The file has problems, which the body lists; or the version is "
            + "missing, as a problem response.")
    @PutMapping(path = "/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<FolderTemplateViews.Upload> replace(@Parameter(description = "The template's id.")
                                                              @NotNull @PathVariable("id") final String id,
                                                              @NotNull @RequestBody
                                                              final FolderTemplateViews.Replacement body) {
        return answer(this.templates.replace(this.currentUser.require(), id, body.source(), body.version()),
                HttpStatus.OK);
    }

    /**
     * Turns a template's offer on or off.
     *
     * @param id   the template's id
     * @param body whether it is offered, and for an uploaded template its version
     * @return the template after the change
     */
    @NotNull
    @Operation(summary = "Turns a folder template on or off", description = "Whether people creating a project are "
            + "offered the template. Works for uploaded templates and for those modules ship; a shipped template "
            + "keeps its switch when its module is installed again. Projects that started from it keep their "
            + "folders.")
    @ApiResponse(responseCode = "200", description = "The template after the change.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @ApiResponse(responseCode = "404", description = "There is no template of that id.")
    @ApiResponse(responseCode = "409", description = "Someone else changed the uploaded template "
            + "(urn:parison:problem:version-conflict).")
    @ApiResponse(responseCode = "422", description = "The version of an uploaded template is missing.")
    @PutMapping(path = "/{id}/enabled", consumes = MediaType.APPLICATION_JSON_VALUE)
    public FolderTemplateViews.Managed setEnabled(@Parameter(description = "The template's id.") @NotNull
                                                  @PathVariable("id") final String id,
                                                  @NotNull @RequestBody final FolderTemplateViews.Switch body) {
        return this.templates.setEnabled(this.currentUser.require(), id, body.enabled(), body.version());
    }

    /**
     * Deletes an uploaded template.
     *
     * @param id the template's id
     * @return no content
     */
    @NotNull
    @Operation(summary = "Deletes an uploaded folder template", description = "Projects that started from it keep "
            + "their folders. A template a module ships cannot be deleted, only turned off.")
    @ApiResponse(responseCode = "204", description = "The template was deleted.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @ApiResponse(responseCode = "404", description = "There is no uploaded template of that id.")
    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(@Parameter(description = "The template's id.") @NotNull @PathVariable("id")
                                       final String id) {
        this.templates.delete(this.currentUser.require(), id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Answers an upload or a correction.
     *
     * @param upload  the outcome
     * @param success the status of a stored template
     * @return the answer, 422 if the file was refused
     */
    @NotNull
    private static ResponseEntity<FolderTemplateViews.Upload> answer(@NotNull final FolderTemplateViews.Upload upload,
                                                                     @NotNull final HttpStatus success) {
        return ResponseEntity.status(upload.problems().isEmpty() ? success : HttpStatus.UNPROCESSABLE_CONTENT)
                .body(upload);
    }
}
