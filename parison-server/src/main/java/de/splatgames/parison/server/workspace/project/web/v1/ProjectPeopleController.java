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

import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.service.AccountState;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.account.service.NameSearch;
import de.splatgames.parison.server.workspace.project.service.PeopleSearch;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Finds the people a project's administrator can add as members.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PeopleSearch
 */
@Tag(name = "Project members", description = "Who works in a project, with which role.")
@RestController
public class ProjectPeopleController {

    /**
     * Does the search.
     */
    @NotNull
    private final PeopleSearch search;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param search      does the search
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectPeopleController(@NotNull final PeopleSearch search, @NotNull final CurrentUser currentUser) {
        this.search = Objects.requireNonNull(search, "search");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Finds people to add to a project.
     *
     * @param projectId the project id
     * @param query     a part of the login name or the display name
     * @return the people who match
     */
    @NotNull
    @Operation(summary = "Finds people to add to a project", description = "Needs ADMIN in the project. Returns the "
            + "login name and display name of at most " + NameSearch.LIMIT + " active accounts whose login name or "
            + "display name contains the query, ignoring case, by display name; members of the project are part of "
            + "the answer, marked `member`. For the project's owner (and server administrators) invited accounts "
            + "that have not joined yet are found too, marked `invited`. Email addresses and disabled accounts are "
            + "never part of the answer. Each account may search " + NameSearch.SEARCHES_PER_MINUTE + " times a "
            + "minute, counted together with the search of organizations.")
    @ApiResponse(responseCode = "200", description = "The people who match; empty when nobody does.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user's role in the project is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the user is no member.")
    @ApiResponse(responseCode = "422", description = "The query is shorter than " + NameSearch.MIN_QUERY
            + " or longer than " + NameSearch.MAX_QUERY + " characters.")
    @ApiResponse(responseCode = "429", description = "The user searched too often; the Retry-After header says how "
            + "many seconds to wait.")
    @GetMapping(path = "/api/v1/projects/{projectId}/people", produces = MediaType.APPLICATION_JSON_VALUE)
    public List<AccountViews.PersonToAdd> find(@Parameter(description = "The project id.") @NotNull
                                               @PathVariable("projectId")
                                                 final UUID projectId,
                                                 @Parameter(description = "A part of the login name or the display "
                                                         + "name, at least " + NameSearch.MIN_QUERY
                                                         + " characters.", example = "ai")
                                                 @Nullable @RequestParam(name = "query", required = false)
                                                 final String query) {
        return this.search.search(projectId, query, this.currentUser.require()).stream()
                .map(found -> new AccountViews.PersonToAdd(found.account().username(), found.account().displayName(),
                        found.member(), found.account().state() == AccountState.INVITED)).toList();
    }
}
