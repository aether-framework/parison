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

package de.splatgames.parison.server.workspace.people.web.v1;

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.workspace.people.dto.PeopleViews;
import de.splatgames.parison.server.workspace.people.service.AccessEnds;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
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
 * Sets the last day of a project membership, and tells who should know about memberships that end soon.
 *
 * <p>The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AccessEnds
 */
@Tag(name = "Access ends", description = "Project memberships with a last day.")
@RestController
public class AccessController {

    /**
     * Does the work.
     */
    @NotNull
    private final AccessEnds access;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param access      does the work
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public AccessController(@NotNull final AccessEnds access, @NotNull final CurrentUser currentUser) {
        this.access = Objects.requireNonNull(access, "access");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Sets, changes or removes the last day of a membership.
     *
     * @param projectId the project
     * @param username  the member's login name
     * @param body      the last day
     * @return the membership's last day after the change
     */
    @NotNull
    @Operation(summary = "Sets the last day of a membership", description = "The member keeps access until the end "
            + "of that day (UTC); then the membership ends by itself, and what they changed keeps their name. Seven "
            + "days before, the project's owners and admins and the member see a notice, and the owners get an email "
            + "if an email server is set up. Needs the role ADMIN in the project. An owner's membership has no end.")
    @ApiResponse(responseCode = "200", description = "The membership's last day after the change.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user's role in the project is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project, the account or the membership does not exist, or "
            + "the project is not visible to the user.")
    @ApiResponse(responseCode = "422", description = "The member is an owner, or the day is in the past.")
    @PutMapping(path = "/api/v1/projects/{projectId}/members/{username}/access",
            consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.APPLICATION_JSON_VALUE)
    public PeopleViews.MemberAccess change(@Parameter(description = "The project id.") @NotNull
                                           @PathVariable("projectId")
                                           final UUID projectId,
                                           @Parameter(description = "The member's login name.") @NotNull
                                           @PathVariable("username") final String username,
                                           @NotNull @RequestBody final PeopleViews.AccessChange body) {
        return this.access.change(this.currentUser.require(), projectId, username, body.until());
    }

    /**
     * Lists the memberships ending soon that the signed-in person should know about.
     *
     * @return the ends, earliest first
     */
    @NotNull
    @Operation(summary = "Lists memberships that end soon", description = "Memberships whose last day is within "
            + "the next seven days: in projects where the signed-in person is owner or admin, and their own.")
    @ApiResponse(responseCode = "200", description = "The ends, earliest first.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @GetMapping(path = "/api/v1/me/access-ending", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<PeopleViews.AccessEnding> ending() {
        return this.access.notices(this.currentUser.require());
    }
}
