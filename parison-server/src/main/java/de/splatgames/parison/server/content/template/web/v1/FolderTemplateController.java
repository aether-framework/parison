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

import de.splatgames.parison.module.api.template.FolderTemplate;
import de.splatgames.parison.server.content.template.dto.FolderTemplateViews;
import de.splatgames.parison.server.content.template.service.FolderTemplates;
import de.splatgames.parison.server.content.template.service.TemplateApplier;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Folder templates for everyone who creates a project: the published schema, the templates offered, checking a file
 * of one's own, and starting a new project's folders from a template.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderTemplates
 * @see TemplateApplier
 */
@Tag(name = "Folder templates", description = "Trees of folders a new project can start with, written in YAML "
        + "against a published JSON Schema.")
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class FolderTemplateController {

    /**
     * The media type of a JSON Schema.
     */
    static final String SCHEMA_JSON = "application/schema+json";

    /**
     * The templates the server offers.
     */
    @NotNull
    private final FolderTemplates templates;

    /**
     * Starts a project's folders from a template.
     */
    @NotNull
    private final TemplateApplier applier;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param templates   the templates the server offers
     * @param applier     starts a project's folders from a template
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public FolderTemplateController(@NotNull final FolderTemplates templates,
                                    @NotNull final TemplateApplier applier,
                                    @NotNull final CurrentUser currentUser) {
        this.templates = Objects.requireNonNull(templates, "templates");
        this.applier = Objects.requireNonNull(applier, "applier");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns the JSON Schema of the folder template format.
     *
     * @return the schema
     */
    @NotNull
    @Operation(summary = "Returns the JSON Schema of folder templates", description = "The schema (draft 2020-12, "
            + "$id " + FolderTemplate.SCHEMA_ID + ") editors use to check a folder template while it is written. "
            + "Put '# yaml-language-server: $schema=<this address>' at the top of a template, and VS Code or "
            + "IntelliJ IDEA with the YAML language server check it. Readable without signing in, since editors "
            + "fetch it on their own. The server checks a few rules no schema can express: names in one place "
            + "differ in more than case in every language, language tags are well-formed BCP 47, and every folder's "
            + "exported path keeps the project limit of 200 characters.")
    @ApiResponse(responseCode = "200", description = "The schema.",
            content = @Content(mediaType = SCHEMA_JSON, schema = @Schema(type = "object")))
    @GetMapping(path = "/schemas/folder-template.schema.json", produces = {SCHEMA_JSON,
            MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<String> schema() {
        return ResponseEntity.ok().cacheControl(CacheControl.noCache()).contentType(MediaType.parseMediaType(
                SCHEMA_JSON)).body(FolderTemplate.schema());
    }

    /**
     * Lists the templates people creating a project are offered.
     *
     * @return the templates
     */
    @NotNull
    @Operation(summary = "Lists the folder templates offered", description = "The templates a person creating a "
            + "project can start from: those server administrators uploaded, by name, then those modules ship, in "
            + "the modules' load order. Templates turned off or with problems are left out.")
    @ApiResponse(responseCode = "200", description = "The templates.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @GetMapping("/folder-templates")
    public List<FolderTemplateViews.Template> offered() {
        this.currentUser.require();
        return this.templates.offered();
    }

    /**
     * Checks a template's text.
     *
     * @param body the YAML
     * @return the template, or its problems
     */
    @NotNull
    @Operation(summary = "Checks a folder template", description = "Reads the YAML by the format's rules and the "
            + "project limit on exported paths, and returns the template or every problem with its line and column. "
            + "Stores nothing; a person checks their own file before creating a project from it.")
    @ApiResponse(responseCode = "200", description = "The outcome, with or without problems.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @PostMapping(path = "/folder-templates/check", consumes = MediaType.APPLICATION_JSON_VALUE)
    public FolderTemplateViews.Check check(@NotNull @RequestBody final FolderTemplateViews.Source body) {
        this.currentUser.require();
        return this.templates.checkView(body.source());
    }

    /**
     * Starts a new project's folders from a template.
     *
     * @param projectId the project id
     * @param body      the template or the person's own YAML, and the language
     * @return how many folders were created, or the problems of the person's own file
     */
    @NotNull
    @Operation(summary = "Starts a new project's folders from a template", description = "Creates the template's "
            + "folders from the top down, named in the given language, through the same rules as folders made by "
            + "hand; the project's activity records each. All or nothing: a template that fails part way creates "
            + "nothing. Only for a project that holds no folder and no document yet, by one of its administrators "
            + "or owners. A person's own YAML is checked first; its problems answer 422 and create nothing. The "
            + "modules the folders name are not turned on here; the client offers them.")
    @ApiResponse(responseCode = "201", description = "The folders were created; problems is empty.")
    @ApiResponse(responseCode = "403", description = "The person is no administrator or owner of the project.")
    @ApiResponse(responseCode = "404", description = "The project does not exist, or the template is not offered.")
    @ApiResponse(responseCode = "409", description = "The project already holds a folder or a document.")
    @ApiResponse(responseCode = "422", description = "The person's own YAML has problems, which the body lists with "
            + "lines and columns; or neither or both of template and source are given, or the language is no "
            + "language tag, as a problem response.")
    @PostMapping(path = "/projects/{projectId}/folders/template", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<FolderTemplateViews.Applied> apply(@Parameter(description = "The project id.") @NotNull
                                                             @PathVariable("projectId") final UUID projectId,
                                                             @NotNull @RequestBody
                                                             final FolderTemplateViews.Application body) {
        final FolderTemplateViews.Applied applied = this.applier.apply(projectId, this.currentUser.require(), body);
        return ResponseEntity.status(applied.problems().isEmpty() ? HttpStatus.CREATED
                : HttpStatus.UNPROCESSABLE_CONTENT).body(applied);
    }
}
