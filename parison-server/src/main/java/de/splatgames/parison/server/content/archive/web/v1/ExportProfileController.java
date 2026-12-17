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

package de.splatgames.parison.server.content.archive.web.v1;

import de.splatgames.parison.server.content.archive.dto.ArchiveViews;
import de.splatgames.parison.server.content.archive.service.export.ExportProfiles;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * The export settings of a project: which formats an export writes per document type.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ExportProfiles
 */
@Tag(name = "Archives", description = "Exporting projects as ZIP archives and importing them.")
@RestController
public class ExportProfileController {

    /**
     * The path of a project's export settings.
     */
    static final String PATH = "/api/v1/projects/{projectId}/export-profile";

    /**
     * Reads and saves the settings.
     */
    @NotNull
    private final ExportProfiles profiles;

    /**
     * The signed-in user.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param profiles    reads and saves the settings
     * @param currentUser the signed-in user
     */
    public ExportProfileController(@NotNull final ExportProfiles profiles, @NotNull final CurrentUser currentUser) {
        this.profiles = Objects.requireNonNull(profiles, "profiles");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns a project's export settings.
     *
     * @param projectId the project id
     * @return the saved formats and those an export writes now
     */
    @NotNull
    @Operation(summary = "Reads the export settings of a project", description = "Every member may read them. "
            + "formats holds what was saved, keyed <module>:<type>; effective holds what an export without a body "
            + "writes now for every document type of the modules the project uses. A type may go out in several "
            + "formats, its own module's and those other modules contribute to it (GET /api/v1/modules lists them "
            + "per type with their contributor). A saved format whose contributing module the project does not use, "
            + "or that is no longer installed, stays in formats and is left out of effective; if that leaves a type "
            + "with nothing of what was saved, the type goes out in its first format.")
    @ApiResponse(responseCode = "200", description = "The settings.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @GetMapping(path = PATH, produces = MediaType.APPLICATION_JSON_VALUE)
    public ArchiveViews.ExportProfile read(@Parameter(description = "The project id.") @NotNull
                                           @PathVariable("projectId")
                                           final UUID projectId) {
        return this.profiles.read(projectId, this.currentUser.require());
    }

    /**
     * Replaces a project's export settings.
     *
     * @param projectId the project id
     * @param body      the formats per document type
     * @return the settings as saved
     */
    @NotNull
    @Operation(summary = "Saves the export settings of a project", description = "Replaces the saved formats of the "
            + "document types of the modules the project uses; saved types of modules it does not use now are kept "
            + "for when they are turned on again. Each "
            + "document type names a list of formats in the order an export writes them; an empty list exports only "
            + "Parison's own data, and a type left out goes out in its first format. Each format writes its files "
            + "at its own path beside the others, so two formats of one type that would write the same path are "
            + "refused: two one-file formats with the same extension, or two that write a directory or a file "
            + "without extension.")
    @ApiResponse(responseCode = "200", description = "The settings as saved.")
    @ApiResponse(responseCode = "403", description = "The role is below EDITOR.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @ApiResponse(responseCode = "422", description = "formats is missing, names a type the project's modules do not "
            + "have, a format the type does not offer on this server or a format twice; or (type format-collision) "
            + "two formats of one type would write the same path.")
    @PutMapping(path = PATH, consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public ArchiveViews.ExportProfile write(@Parameter(description = "The project id.") @NotNull
                                            @PathVariable("projectId")
                                            final UUID projectId,
                                            @NotNull @RequestBody final ArchiveViews.SaveExportProfile body) {
        return this.profiles.write(projectId, body.formats(), this.currentUser.require());
    }

    /**
     * Saves the formats of one document type in a project's export settings.
     *
     * @param projectId the project id
     * @param type      the document type
     * @param body      its formats
     * @return the settings as saved
     */
    @NotNull
    @Operation(summary = "Saves the export formats of one document type", description = "Replaces the saved formats "
            + "of one document type, keyed <module>:<type>, and keeps every other type's. Saves of one project are "
            + "applied one after another, so two people who change two types at the same time keep both changes. "
            + "The rules of PUT /api/v1/projects/{projectId}/export-profile apply to the list.")
    @ApiResponse(responseCode = "200", description = "The settings as saved.")
    @ApiResponse(responseCode = "403", description = "The role is below EDITOR.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @ApiResponse(responseCode = "422", description = "formats is missing, the type is not one of the project's "
            + "modules, a format is unknown or named twice; or (type format-collision) two formats would write the "
            + "same path.")
    @PutMapping(path = PATH + "/{type}", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ArchiveViews.ExportProfile writeType(@Parameter(description = "The project id.") @NotNull
                                                @PathVariable("projectId")
                                                final UUID projectId,
                                                @Parameter(description = "The document type, <module>:<type>.",
                                                        example = "core.translation:table")
                                                @NotNull @PathVariable("type") final String type,
                                                @NotNull @RequestBody final ArchiveViews.SaveExportFormats body) {
        return this.profiles.writeType(projectId, type, body.formats(), this.currentUser.require());
    }
}
