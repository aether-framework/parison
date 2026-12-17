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
import de.splatgames.parison.server.workspace.project.service.ProjectLanguageService;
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
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The languages a project's game ships in, at {@code /api/v1/projects/{projectId}/languages}.
 *
 * <p>Every refusal is an RFC 9457 problem document; see {@link ProjectLanguageService} for the rules. The controller
 * is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Project languages", description = "The languages a project's game ships in, and which documents "
        + "differ from them.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/languages", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProjectLanguageController {

    /**
     * Keeps the languages and carries changes into documents.
     */
    @NotNull
    private final ProjectLanguageService languages;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param languages   keeps the languages and carries changes into documents
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectLanguageController(@NotNull final ProjectLanguageService languages,
                                     @NotNull final CurrentUser currentUser) {
        this.languages = Objects.requireNonNull(languages, "languages");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns the project's languages and how its documents differ from them.
     *
     * @param projectId the project id
     * @return the overview
     */
    @NotNull
    @Operation(summary = "Returns the project's languages", description = "Returns the languages the project's game "
            + "ships in with its source language, and every document whose type works in languages, with the "
            + "project languages it lacks and the languages it has beyond them. Which document types work in "
            + "languages, and what a language means for them, is up to their modules.")
    @ApiResponse(responseCode = "200", description = "The languages and the documents that work in languages.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @GetMapping
    public ProjectViews.LanguageOverview get(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId) {
        return this.languages.get(projectId, this.currentUser.require());
    }

    /**
     * Replaces the project's languages and adds them to every document that works in languages.
     *
     * @param projectId the project id
     * @param body      the new languages
     * @return the overview after the change
     */
    @NotNull
    @Operation(summary = "Changes the project's languages", description = "Replaces the list of languages and the "
            + "source language if they still have the version the client sends. Then every document whose type "
            + "works in languages takes the project's languages on, as its module defines: a language added to the "
            + "project is added to each of them. Removing a language from the project leaves the documents as they "
            + "are. A document whose module fails, or that is being changed at the same moment, keeps its "
            + "languages; the answer names it with the reason, and the change of the project and of the other "
            + "documents stands. Each changed document is recorded as changed by the user.")
    @ApiResponse(responseCode = "200", description = "The languages after the change, the documents with their "
            + "languages, and how many documents changed.")
    @ApiResponse(responseCode = "403", description = "The user's role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @ApiResponse(responseCode = "409", description = "The languages changed since the client read them.")
    @ApiResponse(responseCode = "422", description = "The list or the version is missing, a tag is malformed or "
            + "appears twice, the source language is missing or not in the list, or there are more than 100.")
    @PutMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProjectViews.LanguageOverview set(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @NotNull @RequestBody final ProjectViews.SetLanguages body) {
        return this.languages.set(projectId, body.source(), body.languages(), body.version(),
                this.currentUser.require());
    }
}
