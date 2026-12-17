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
import de.splatgames.parison.server.content.archive.service.export.ExportLog;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The export log at {@code GET /api/v1/exports}: who exported which project when, how and in which formats.
 *
 * <p>See {@link ExportLog} for the rules. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Archives", description = "Exporting projects as ZIP archives and importing them.")
@RestController
public class ExportLogController {

    /**
     * Records and lists exports.
     */
    @NotNull
    private final ExportLog exports;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param exports     records and lists exports
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ExportLogController(@NotNull final ExportLog exports, @NotNull final CurrentUser currentUser) {
        this.exports = Objects.requireNonNull(exports, "exports");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists the newest exports of the user's projects.
     *
     * @param projectId only exports of this project, or {@code null} for every project
     * @param limit     the number of exports, or {@code null} for 50
     * @return the exports, newest first
     */
    @NotNull
    @Operation(summary = "Lists recent project exports", description = "Returns the exports of the projects the user "
            + "is a member of (every project for server administrators), newest first, ties broken by id: when a "
            + "project was exported as an archive, by whom, and the format used per document type. Exports made "
            + "with an API token, as CI pipelines pull their data, have viaToken true and the name the user gave the "
            + "token at that time; they count as the token's user. Deleting a project deletes its exports; removing "
            + "a user keeps the exports without user.")
    @ApiResponse(responseCode = "200", description = "The exports, newest first; empty if there are none.")
    @ApiResponse(responseCode = "404", description = "projectId names a project that does not exist or the user is "
            + "no member of.")
    @ApiResponse(responseCode = "422", description = "The limit is not between 1 and 200.")
    @GetMapping(path = "/api/v1/exports", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<ArchiveViews.ExportEntry> exports(
            @Parameter(description = "Only exports of this project.") @Nullable
            @RequestParam(name = "projectId", required = false)
            final UUID projectId,
            @Parameter(description = "The number of exports: 1 to 200, 50 if absent.") @Nullable
            @RequestParam(name = "limit", required = false) final Integer limit) {
        return this.exports.list(this.currentUser.require(), projectId, limit);
    }
}
