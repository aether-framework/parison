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

package de.splatgames.parison.server.content.problem.web.v1;

import de.splatgames.parison.server.content.problem.dto.ProblemViews;
import de.splatgames.parison.server.content.problem.service.ProblemService;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lists the problems of a project and of one document, below {@code /api/v1/projects/{projectId}}.
 *
 * <p>Problems come from two places: the checks modules declare, which run shortly after a document is stored, and the
 * broken references the server finds in its reference index when asked. Every answer covers only documents the person
 * sees; {@link ProblemService} has the rules. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Problems", description = "What is wrong in the documents of a project: problems the checks of modules "
        + "found after a document was stored, and references whose target is missing.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProblemController {

    /**
     * Applies the rules.
     */
    @NotNull
    private final ProblemService problems;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param problems    applies the rules
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProblemController(@NotNull final ProblemService problems, @NotNull final CurrentUser currentUser) {
        this.problems = Objects.requireNonNull(problems, "problems");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists the problems of a project.
     *
     * @param projectId the project id
     * @return the problems
     */
    @NotNull
    @Operation(summary = "Lists the problems of a project", description = "Returns the problems of every document the "
            + "person sees. A reference to a document that is missing, in the trash or hidden from the person is "
            + "listed as missing-target, the same in each case; a reference to an element its document no longer "
            + "holds is listed as missing-element. checking is true while a module's check has not yet looked at the "
            + "latest stored documents; ask again shortly for the settled list.")
    @ApiResponse(responseCode = "200", description = "The problems.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the person is no member.")
    @GetMapping("/problems")
    public ProblemViews.Listing project(@Parameter(description = "The project id.") @NotNull
                                       @PathVariable("projectId") final UUID projectId) {
        return this.problems.list(projectId, null, this.currentUser.require());
    }

    /**
     * Lists the problems of one document.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @return the problems
     */
    @NotNull
    @Operation(summary = "Lists the problems of a document", description = "Returns the problems that lie in one "
            + "document, by the same rules as the problems of the project.")
    @ApiResponse(responseCode = "200", description = "The problems.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist, the person is no "
            + "member, or the document is hidden from the person.")
    @GetMapping("/documents/{documentId}/problems")
    public ProblemViews.Listing document(@Parameter(description = "The project id.") @NotNull
                                         @PathVariable("projectId") final UUID projectId,
                                         @Parameter(description = "The document id.") @NotNull
                                         @PathVariable("documentId") final UUID documentId) {
        return this.problems.list(projectId, documentId, this.currentUser.require());
    }
}
