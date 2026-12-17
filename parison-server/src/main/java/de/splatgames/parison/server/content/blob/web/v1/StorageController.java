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

package de.splatgames.parison.server.content.blob.web.v1;

import de.splatgames.parison.server.content.blob.dto.StorageView;
import de.splatgames.parison.server.content.blob.service.BlobService;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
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
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells how much stored content a project uses, at {@code GET /api/v1/projects/{projectId}/storage}.
 *
 * <p>The number covers the whole project, folders the person may not see included, so only the project's owners and
 * administrators ask for it. {@link BlobService#usage} has the counting rule. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Storage", description = "How much stored content projects use.")
@RestController
public class StorageController {

    /**
     * Measures the usage.
     */
    @NotNull
    private final BlobService blobs;

    /**
     * Checks the person's role in the project.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param blobs       measures the usage
     * @param projects    checks the person's role in the project
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public StorageController(@NotNull final BlobService blobs,
                             @NotNull final ProjectService projects,
                             @NotNull final CurrentUser currentUser) {
        this.blobs = Objects.requireNonNull(blobs, "blobs");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns the stored content a project uses.
     *
     * @param projectId the project id
     * @return the bytes and the number of distinct contents
     */
    @NotNull
    @Operation(summary = "Tells how much stored content a project uses", description = "Returns the bytes and the "
            + "number of distinct contents the project's files and their revisions use, including those in folders "
            + "the person may not see. Content that several files or revisions share counts once. No limit is "
            + "enforced on it unless the administrator sets one. Only owners and administrators of the project, and "
            + "server administrators, may ask.")
    @ApiResponse(responseCode = "200", description = "The usage.")
    @ApiResponse(responseCode = "403", description = "The person is a member, but no owner or administrator.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the person is no member.")
    @GetMapping(path = "/api/v1/projects/{projectId}/storage", produces = MediaType.APPLICATION_JSON_VALUE)
    public StorageView usage(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                             final UUID projectId) {
        this.projects.require(projectId, this.currentUser.require(), ProjectRole.ADMIN);
        final BlobService.StorageUsage usage = this.blobs.usage(projectId);
        return new StorageView(usage.bytes(), usage.contents());
    }
}
