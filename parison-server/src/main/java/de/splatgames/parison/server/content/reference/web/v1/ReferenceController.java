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

package de.splatgames.parison.server.content.reference.web.v1;

import de.splatgames.parison.server.content.reference.dto.ReferenceViews;
import de.splatgames.parison.server.content.reference.service.ReferenceService;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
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
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Answers where files and other things are used, and which references a document holds, below
 * {@code /api/v1/projects/{projectId}}.
 *
 * <p>The index behind these answers is kept by the server on every save; modules mark which values of their records
 * are references. Every answer names only documents and files the person sees; {@link ReferenceService} has the rules.
 * The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "References", description = "Where files and other things are used. Documents refer to files, and to "
        + "things other documents define, through typed values the modules mark; the server keeps an index of them "
        + "on every save.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class ReferenceController {

    /**
     * Applies the rules.
     */
    @NotNull
    private final ReferenceService references;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param references  applies the rules
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ReferenceController(@NotNull final ReferenceService references, @NotNull final CurrentUser currentUser) {
        this.references = Objects.requireNonNull(references, "references");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns where a file is used.
     *
     * @param projectId the project id
     * @param fileId    the file id
     * @return the uses
     */
    @NotNull
    @Operation(summary = "Lists where a file is used", description = "Returns the documents that refer to the file "
            + "and that the person sees. When documents the person does not see refer to it, inUse is true and "
            + "nothing more is said about them. A deletion of a file in use is refused with the same list.")
    @ApiResponse(responseCode = "200", description = "The uses.")
    @ApiResponse(responseCode = "404", description = "The project or the file does not exist, the person is no "
            + "member, or the file sits in a folder the person does not see.")
    @GetMapping("/assets/{fileId}/uses")
    public ReferenceViews.Uses usesOfFile(@Parameter(description = "The project id.") @NotNull
                                          @PathVariable("projectId")
                                          final UUID projectId,
                                          @Parameter(description = "The file id.") @NotNull @PathVariable("fileId")
                                          final UUID fileId) {
        return this.references.usesOfFile(projectId, fileId, this.currentUser.require());
    }

    /**
     * Returns where a target of any kind is used.
     *
     * @param projectId the project id
     * @param kind      the kind's id
     * @param target    the target's id
     * @return the uses
     */
    @NotNull
    @Operation(summary = "Lists where something is used", description = "Returns the documents the person sees that "
            + "refer to a target of a kind: asset for a file (as /assets/{fileId}/uses), or a kind a module "
            + "declares, named by the module id, a slash and the kind's name, such as acme.maps/location. For a "
            + "module's kind only documents the person sees make a target used: a target only hidden documents use "
            + "answers like an unknown one. The exception is a document the person may delete and that this kind "
            + "keeps from being deleted: then inUse is true for hidden documents as well, without naming them.")
    @ApiResponse(responseCode = "200", description = "The uses.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the person is no member, no "
            + "installed module declares the kind, or the kind is asset and the file does not exist or is hidden from "
            + "the person.")
    @ApiResponse(responseCode = "422", description = "The kind or the target is missing, blank or too long.")
    @GetMapping("/references/uses")
    public ReferenceViews.Uses uses(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                    final UUID projectId,
                                    @Parameter(description = "The kind's id, such as asset or acme.maps/location.")
                                    @Nullable @RequestParam(name = "kind", required = false) final String kind,
                                    @Parameter(description = "The target's id, at most 255 characters.")
                                    @Nullable @RequestParam(name = "target", required = false) final String target) {
        return this.references.uses(projectId, kind, target, this.currentUser.require());
    }

    /**
     * Lists the references a document holds.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @return the references
     */
    @NotNull
    @Operation(summary = "Lists a document's references", description = "Returns every reference the document holds, "
            + "with whether the person can follow it. A file that does not exist and a file the person does not see "
            + "are both not-available, the same way: a reference never grants access to what it points at.")
    @ApiResponse(responseCode = "200", description = "The references, ordered by part and path.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist, the person is no "
            + "member, or the document sits in a folder the person does not see.")
    @GetMapping("/documents/{documentId}/references")
    public List<ReferenceViews.Reference> ofDocument(@Parameter(description = "The project id.") @NotNull
                                                     @PathVariable("projectId") final UUID projectId,
                                                     @Parameter(description = "The document id.") @NotNull
                                                     @PathVariable("documentId") final UUID documentId) {
        return this.references.ofDocument(projectId, documentId, this.currentUser.require());
    }

    /**
     * Lists the references to files the person cannot reach.
     *
     * @param projectId the project id
     * @return the references
     */
    @NotNull
    @Operation(summary = "Lists references to unavailable files", description = "Returns the references, in documents "
            + "the person sees, to files that do not exist or that the person does not see, listed alike. A file an "
            + "owner or administrator deleted with force leaves such references behind; this list is where they "
            + "show up. Images that comments show are not listed: a comment shows its own gone image as unavailable.")
    @ApiResponse(responseCode = "200", description = "The references, ordered by file id and document name.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the person is no member.")
    @GetMapping("/references/unavailable")
    public List<ReferenceViews.Unavailable> unavailable(@Parameter(description = "The project id.") @NotNull
                                                        @PathVariable("projectId") final UUID projectId) {
        return this.references.unavailable(projectId, this.currentUser.require());
    }
}
