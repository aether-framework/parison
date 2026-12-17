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

package de.splatgames.parison.server.workspace.activity.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.workspace.activity.dto.ActivityViews;
import de.splatgames.parison.server.workspace.activity.service.ProjectVisits;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The user's visits to a project and what changed since the previous one, at
 * {@code /api/v1/projects/{projectId}}.
 *
 * <p>Both endpoints need the project role {@code VIEWER}; a user who is no member gets {@code 404}. Every refusal is
 * an RFC 9457 problem document. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectVisits
 */
@Tag(name = "Visits", description = "When the user last visited a project, and what other people changed in it "
        + "since.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProjectVisitController {

    /**
     * Keeps the visits and counts the changes.
     */
    @NotNull
    private final ProjectVisits visits;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param visits      keeps the visits and counts the changes
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectVisitController(@NotNull final ProjectVisits visits, @NotNull final CurrentUser currentUser) {
        this.visits = Objects.requireNonNull(visits, "visits");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Records a visit to the project and returns the user's visit.
     *
     * @param projectId the project id
     * @return the end of the previous visit and the start of the current one
     */
    @NotNull
    @Operation(summary = "Records a visit to a project", description = "Tells the server that the user is working "
            + "in the project now. Requests no more than 30 minutes apart are one visit; the first request after a "
            + "longer pause starts a new one and makes the time of the last request before the pause the previous "
            + "visit. The answer holds the end of the previous visit, null on the very first one, and the start of "
            + "the current visit. The previous visit does not change while the visit lasts, in any tab or on any "
            + "device of the user, so every screen agrees on what happened since. Call it when the project opens "
            + "in the browser and now and then while it stays open, for example every ten minutes while the page "
            + "is visible; a client that never calls it again makes the next visit start at its next call.")
    @ApiResponse(responseCode = "200", description = "The user's visit.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member of it.")
    @PostMapping("/visit")
    public ActivityViews.Visit visit(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId) {
        return this.visits.visit(projectId, this.currentUser.require());
    }

    /**
     * Counts what other people changed in the project after a time.
     *
     * @param projectId the project id
     * @param since     the time to count from, or {@code null} for the user's previous visit
     * @return the changes per document and person, and what changed in the project's tree
     */
    @NotNull
    @Operation(summary = "Lists what other people changed since a time", description = "Counts the changes other "
            + "people made to the content of the project's documents after 'since', per document and person, the "
            + "most recently changed first. It reads the content history, so it names changed properties of the "
            + "content of any module and document type alike; a person's changes of one property count once. The "
            + "user's own changes are left out. Without 'since' it counts from the end of the user's previous visit "
            + "(see POST /visit) and answers no entries, with a null 'since', if there was none. It does not count "
            + "as a visit. The server keeps the history for 365 days by default, so a 'since' further back counts "
            + "what is still kept. Beside the counts, 'tree' lists what other people changed in the project's tree "
            + "in that time (documents renamed, moved, deleted or restored; folders created, renamed, moved, deleted "
            + "or restored), as far as the user sees it.")
    @ApiResponse(responseCode = "200", description = "The time counted from and the changes after it; no entries if "
            + "nothing changed.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member of it.")
    @ApiResponse(responseCode = "400", description = "'since' is no ISO 8601 instant.")
    @GetMapping("/changes")
    public ActivityViews.ProjectChanges changes(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @Parameter(description = "Only changes strictly after this ISO 8601 instant; the end of the user's "
                    + "previous visit if absent.", example = "2026-11-24T14:02:00Z")
            @Nullable @RequestParam(name = "since", required = false)
            @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME)
            final Instant since) {
        return this.visits.changes(projectId, since, this.currentUser.require());
    }
}
