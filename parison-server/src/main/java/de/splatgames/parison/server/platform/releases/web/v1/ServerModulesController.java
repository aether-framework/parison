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

package de.splatgames.parison.server.platform.releases.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.platform.releases.dto.ReleaseViews;
import de.splatgames.parison.server.platform.releases.service.ModuleChanges;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Tells the server's administrators what is installed and what changed at {@code GET /api/v1/server/modules}, and
 * marks an entry needing action done at {@code PUT /api/v1/server/modules/actions/{owner}/{version}/{entry}}.
 *
 * <p>Only active server administrators may call it. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleChanges
 */
@Tag(name = "Server modules", description = "What is installed on the server and what changed, for administrators.")
@RestController
@RequestMapping(path = "/api/v1/server/modules", produces = MediaType.APPLICATION_JSON_VALUE)
public class ServerModulesController {

    /**
     * Builds the view and marks entries done.
     */
    @NotNull
    private final ModuleChanges changes;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param changes     builds the view and marks entries done
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ServerModulesController(@NotNull final ModuleChanges changes, @NotNull final CurrentUser currentUser) {
        this.changes = Objects.requireNonNull(changes, "changes");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns what is installed on the server and what changed.
     *
     * @return the administrators' view
     */
    @NotNull
    @Operation(summary = "Returns what is installed on the server and what changed",
            description = "Returns the changes of the last restart (modules installed, updated, downgraded or "
                    + "removed, and Parison's own version), every module with its state, the version the server runs "
                    + "since when by its own clock and the version before, the releases and screenshots left out and "
                    + "the texts without translation, every entry that needs action until an administrator marks it "
                    + "done, and the document types whose stored documents are in an older data version: they are "
                    + "upgraded when opened and saved, after which an older version of the module cannot read them "
                    + "back.")
    @ApiResponse(responseCode = "200", description = "The view.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The person is no administrator.")
    @GetMapping
    public ReleaseViews.ServerModules view() {
        return this.changes.view(this.currentUser.require());
    }

    /**
     * Marks an entry needing action done.
     *
     * @param owner   {@code shell} or a module id
     * @param version the release version
     * @param entry   the entry id
     * @return no content
     */
    @NotNull
    @Operation(summary = "Marks an entry that needs action done",
            description = "Marks an ACTION_NEEDED entry of a release done for the whole server, with who did it and "
                    + "when. Marking it again changes nothing.")
    @ApiResponse(responseCode = "204", description = "Marked done.")
    @ApiResponse(responseCode = "401", description = "Nobody is signed in.")
    @ApiResponse(responseCode = "403", description = "The person is no administrator.")
    @ApiResponse(responseCode = "404", description = "The server runs no such release, or it has no entry of that id "
            + "that needs action.")
    @PutMapping("/actions/{owner}/{version}/{entry}")
    public ResponseEntity<Void> markDone(
            @Parameter(description = "'shell' or a module id.", example = "acme.screenplay")
            @NotNull @PathVariable("owner") final String owner,
            @Parameter(description = "The release version.", example = "1.0.0")
            @NotNull @PathVariable("version") final String version,
            @Parameter(description = "The entry id.", example = "yaml-choices")
            @NotNull @PathVariable("entry") final String entry) {
        this.changes.markDone(owner, version, entry, this.currentUser.require());
        return ResponseEntity.noContent().build();
    }
}
