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

import de.splatgames.parison.server.common.files.TemporaryFile;
import de.splatgames.parison.server.common.files.TemporaryFiles;
import de.splatgames.parison.server.common.names.PathProblem;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.archive.dto.LayoutViews;
import de.splatgames.parison.server.content.archive.service.ArchiveService;
import de.splatgames.parison.server.content.archive.service.LayoutImport;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Brings a directory layout from elsewhere into a new project, at {@code /api/v1/projects/import-files}: a preview
 * first, then the import.
 *
 * <p>Both requests are {@code multipart/form-data} with the ZIP of the files as the part {@code files} and the
 * person's choices as the part {@code choices}, a JSON object from paths to choices; the import also takes the
 * project's name as the part {@code name}. The client sends the same upload and choices for the preview and the
 * import, so the server keeps nothing between them. The ZIP is moved from the servlet container's spool into a
 * temporary file and removed when the request ends, so no upload is ever held in memory. {@link LayoutImport} has the
 * rules. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Archives", description = "Exports and imports of whole projects.")
@RestController
public class LayoutImportController {

    /**
     * Reads the choices.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * The description of the parts both requests share.
     */
    private static final String PARTS = "The request is multipart/form-data: files is the ZIP of the files, at most "
            + "1 GiB; choices, optional, is a JSON object from a path of the preview to a choice: the key of one of "
            + "its claims (<module>:<type>:<format>), keep (store the file as it is, shown in the tree as a plain "
            + "file and returned unchanged by every export), skip (leave it out), or, for a directory a module claims "
            + "as a whole, folder (make it a folder and look at its files one by one). A file several modules claim "
            + "needs a choice; a recognized one takes its module unless chosen otherwise; one no module recognizes is "
            + "skipped unless kept.";

    /**
     * Previews and imports.
     */
    @NotNull
    private final LayoutImport layouts;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the temporary file each upload is moved into.
     */
    @NotNull
    private final TemporaryFiles temporary;

    /**
     * Creates the controller.
     *
     * @param layouts     previews and imports
     * @param currentUser returns the account of the current request
     * @param temporary   creates the temporary file each upload is moved into
     * @throws NullPointerException if an argument is {@code null}
     */
    public LayoutImportController(@NotNull final LayoutImport layouts,
                                  @NotNull final CurrentUser currentUser,
                                  @NotNull final TemporaryFiles temporary) {
        this.layouts = Objects.requireNonNull(layouts, "layouts");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.temporary = Objects.requireNonNull(temporary, "temporary");
    }

    /**
     * Shows what an upload of files would become.
     *
     * @param files   the ZIP
     * @param choices the choices as JSON, or {@code null}
     * @return the preview
     */
    @NotNull
    @Operation(summary = "Previews bringing files into a new project", description = "Shows what the files of a ZIP "
            + "would become, without creating anything: the folders that appear, every file and directory with the "
            + "modules that recognize it and the name it gets, conflicts where several modules claim a file, files "
            + "no module recognizes, and why the import cannot go on if it cannot. Every document is read with its "
            + "format already, so a file its module cannot read shows the module's message. A project archive "
            + "exported by Parison is answered with kind parison-archive.\n\n" + PARTS + "\n\n"
            + "Limits: 10,000 entries; per file the server's limit for one file, 64 MiB unless the administrator "
            + "changed it; 2 GiB for all files and 1 GiB for the entries left out, after decompression; entry names "
            + "that are absolute or contain .., a backslash or a colon refuse the upload; symbolic links are listed "
            + "as skipped and never read; files operating systems and version control add are left out and "
            + "counted; a sniff sees at most 64 KB of a file.")
    @ApiResponse(responseCode = "200", description = "The preview.")
    @ApiResponse(responseCode = "413", description = "The upload is larger than 1 GiB.")
    @ApiResponse(responseCode = "422", description = "The upload is not a readable ZIP, breaks a limit, has an unsafe "
            + "entry name, or the choices are not a JSON object of texts.")
    @PostMapping(path = "/api/v1/projects/import-files/preview", consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public LayoutViews.Preview preview(@Parameter(description = "The ZIP of the files.") @NotNull
                                       @RequestPart("files") final MultipartFile files,
                                       @Parameter(description = "The choices, a JSON object from paths to choices.")
                                       @Nullable @RequestPart(name = "choices", required = false)
                                       final String choices) {
        this.currentUser.require();
        final Map<String, String> chosen = choices(choices);
        try (TemporaryFile upload = this.spool(files)) {
            return this.layouts.preview(upload, chosen);
        }
    }

    /**
     * Imports an upload of files as a new project.
     *
     * @param files   the ZIP
     * @param choices the choices as JSON, or {@code null}
     * @param name    the project name, or {@code null}
     * @return the new project, with its location
     */
    @NotNull
    @Operation(summary = "Brings files into a new project", description = "Creates a project owned by the person from "
            + "the files of a ZIP, as the preview with the same choices shows them: the folders, the documents, "
            + "each read and checked by its module, and the kept files. The modules that take documents are "
            + "enabled, and the project takes on the languages its documents work in. Names that clash in a folder "
            + "get \" (2)\", \" (3)\"; the notes name them. Any problem aborts the whole import.\n\n" + PARTS
            + " name, optional, is the project's name; without it the project is named after the one directory "
            + "everything lay in, or Imported files.")
    @ApiResponse(responseCode = "201", description = "The new project; the Location header points to it.")
    @ApiResponse(responseCode = "403", description = "The person may not create projects.")
    @ApiResponse(responseCode = "413", description = "The upload is larger than 1 GiB.")
    @ApiResponse(responseCode = "422", description = "The upload is not a readable ZIP or breaks a limit; it is a "
            + "project archive exported by Parison (urn:parison:problem:parison-archive); a file several modules "
            + "claim has no choice (urn:parison:problem:choice-needed); a module cannot read a file; or the layout "
            + "breaks the path limits (urn:parison:problem:path-limit). " + PathProblem.MEMBERS)
    @PostMapping(path = "/api/v1/projects/import-files", consumes = MediaType.MULTIPART_FORM_DATA_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<LayoutViews.Imported> importFiles(@Parameter(description = "The ZIP of the files.")
                                                            @NotNull @RequestPart("files") final MultipartFile files,
                                                            @Parameter(description = "The choices, a JSON object from "
                                                                    + "paths to choices.")
                                                            @Nullable @RequestPart(name = "choices", required = false)
                                                            final String choices,
                                                            @Parameter(description = "The name of the new project.")
                                                            @Nullable @RequestPart(name = "name", required = false)
                                                            final String name) {
        final Map<String, String> chosen = choices(choices);
        final LayoutViews.Imported imported;
        try (TemporaryFile upload = this.spool(files)) {
            imported = this.layouts.importLayout(upload, name, chosen, this.currentUser.require());
        }
        return ResponseEntity.created(URI.create("/api/v1/projects/" + imported.id())).body(imported);
    }

    /**
     * Moves the uploaded ZIP from the servlet container's spool into a temporary file of the server's own.
     *
     * @param files the part
     * @return the temporary file; the caller closes it
     * @throws ApiException         with status 413 if the part is larger than the limit
     * @throws UncheckedIOException if the part cannot be moved
     */
    @NotNull
    private TemporaryFile spool(@NotNull final MultipartFile files) {
        if (files.getSize() > ArchiveService.MAX_ARCHIVE_BYTES) {
            throw ApiException.tooLarge("The upload is larger than " + ArchiveService.MAX_ARCHIVE_BYTES + " bytes");
        }
        final TemporaryFile upload = this.temporary.create();
        try {
            files.transferTo(upload.path());
            return upload;
        } catch (final IOException | RuntimeException exception) {
            upload.close();
            if (exception instanceof final IOException failure) {
                throw new UncheckedIOException(failure);
            }
            throw (RuntimeException) exception;
        }
    }

    /**
     * Reads the choices part.
     *
     * @param choices the JSON text, or {@code null}
     * @return the choices by path
     * @throws ApiException with status 422 if the text is not a JSON object whose values are texts
     */
    @NotNull
    static Map<String, String> choices(@Nullable final String choices) {
        final Map<String, String> result = new LinkedHashMap<>();
        if (choices == null || choices.isBlank()) {
            return result;
        }
        final JsonNode tree;
        try {
            tree = MAPPER.readTree(choices);
        } catch (final JacksonException exception) {
            throw ApiException.invalid("The choices are not valid JSON: " + exception.getOriginalMessage());
        }
        if (!tree.isObject()) {
            throw ApiException.invalid("The choices must be a JSON object from paths to choices");
        }
        for (final Map.Entry<String, JsonNode> choice : tree.properties()) {
            if (!choice.getValue().isString()) {
                throw ApiException.invalid("The choice for " + choice.getKey() + " must be a text");
            }
            result.put(choice.getKey(), choice.getValue().asString());
        }
        return result;
    }
}
