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

package de.splatgames.parison.server.workspace.organization.web.v1;

import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.account.service.NameSearch;
import de.splatgames.parison.server.workspace.organization.dto.OrganizationViews;
import de.splatgames.parison.server.workspace.organization.service.OrganizationMapper;
import de.splatgames.parison.server.workspace.organization.service.OrganizationPeopleSearch;
import de.splatgames.parison.server.workspace.organization.service.OrganizationService;
import de.splatgames.parison.server.workspace.project.dto.ProjectViews;
import de.splatgames.parison.server.workspace.project.service.ProjectResponses;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lists, creates, renames and deletes organizations, and manages who belongs to them, at
 * {@code /api/v1/organizations}.
 *
 * <p>See {@link OrganizationService} for the rules. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Organizations", description = "Organizations such as studios: who belongs to them and what belongs "
        + "to them.")
@RestController
@RequestMapping(path = "/api/v1/organizations", produces = MediaType.APPLICATION_JSON_VALUE)
public class OrganizationController {

    /**
     * Applies the organization rules.
     */
    @NotNull
    private final OrganizationService organizations;

    /**
     * Describes projects.
     */
    @NotNull
    private final ProjectResponses projects;

    /**
     * Finds the people an owner can add.
     */
    @NotNull
    private final OrganizationPeopleSearch search;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param organizations applies the organization rules
     * @param projects      describes projects
     * @param search        finds the people an owner can add
     * @param currentUser   returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public OrganizationController(@NotNull final OrganizationService organizations,
                                  @NotNull final ProjectResponses projects,
                                  @NotNull final OrganizationPeopleSearch search,
                                  @NotNull final CurrentUser currentUser) {
        this.organizations = Objects.requireNonNull(organizations, "organizations");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.search = Objects.requireNonNull(search, "search");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists the organizations the user sees.
     *
     * @return the organizations ordered by name
     */
    @NotNull
    @Operation(summary = "Lists organizations", description = "Returns the organizations the user belongs to; "
            + "server administrators get every organization.")
    @ApiResponse(responseCode = "200", description = "The organizations, ordered by name.")
    @GetMapping
    public List<OrganizationViews.Organization> list() {
        return this.organizations.list(this.currentUser.require()).stream().map(OrganizationMapper::organization)
                .toList();
    }

    /**
     * Creates an organization.
     *
     * @param body the name, the short name and the first owner
     * @return the new organization, with its location
     */
    @NotNull
    @Operation(summary = "Creates an organization", description = "Only server administrators create "
            + "organizations. The first owner is the administrator or the person the body names.")
    @ApiResponse(responseCode = "201", description = "The new organization; the Location header points to it.")
    @ApiResponse(responseCode = "403", description = "The user is no server administrator.")
    @ApiResponse(responseCode = "404", description = "No account has the owner's login name.")
    @ApiResponse(responseCode = "409", description = "The short name is taken, or the owner's account is disabled.")
    @ApiResponse(responseCode = "422", description = "The name or the short name breaks a rule, or no short name "
            + "can be derived from the name.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<OrganizationViews.Organization> create(
            @NotNull @RequestBody final OrganizationViews.CreateOrganization body) {
        final OrganizationViews.Organization created = OrganizationMapper.organization(this.organizations.create(
                this.currentUser.require(), body.name(), body.slug(), body.owner()));
        return ResponseEntity.created(URI.create("/api/v1/organizations/" + created.slug())).body(created);
    }

    /**
     * Returns an organization.
     *
     * @param slug the short name
     * @return the organization
     */
    @NotNull
    @Operation(summary = "Returns an organization")
    @ApiResponse(responseCode = "200", description = "The organization with the user's role in it.")
    @ApiResponse(responseCode = "404", description = "The organization does not exist or the user does not belong "
            + "to it.")
    @GetMapping("/{slug}")
    public OrganizationViews.Organization get(@Parameter(description = "The short name.") @NotNull @PathVariable("slug")
                                              final String slug) {
        return OrganizationMapper.organization(this.organizations.get(slug, this.currentUser.require()));
    }

    /**
     * Renames an organization.
     *
     * @param slug the short name
     * @param body the new name and the version the change is based on
     * @return the renamed organization
     */
    @NotNull
    @Operation(summary = "Renames an organization", description = "Needs OWNER. The short name never changes.")
    @ApiResponse(responseCode = "200", description = "The renamed organization.")
    @ApiResponse(responseCode = "403", description = "The user is no owner.")
    @ApiResponse(responseCode = "404", description = "The organization does not exist or the user does not belong "
            + "to it.")
    @ApiResponse(responseCode = "409", description = "The organization changed since the client read it.")
    @ApiResponse(responseCode = "422", description = "The name breaks a rule or the version is missing.")
    @PatchMapping(path = "/{slug}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public OrganizationViews.Organization rename(
            @Parameter(description = "The short name.") @NotNull @PathVariable("slug") final String slug,
            @NotNull @RequestBody final OrganizationViews.UpdateOrganization body) {
        return OrganizationMapper.organization(this.organizations.rename(slug, body.name(), body.version(),
                this.currentUser.require()));
    }

    /**
     * Deletes an organization.
     *
     * @param slug the short name
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Deletes an organization", description = "Needs OWNER. Deletes its teams and memberships; "
            + "refused while projects belong to it.")
    @ApiResponse(responseCode = "204", description = "The organization is deleted.")
    @ApiResponse(responseCode = "403", description = "The user is no owner.")
    @ApiResponse(responseCode = "404", description = "The organization does not exist or the user does not belong "
            + "to it.")
    @ApiResponse(responseCode = "409", description = "Projects still belong to the organization.")
    @DeleteMapping("/{slug}")
    public ResponseEntity<Void> delete(@Parameter(description = "The short name.") @NotNull @PathVariable("slug")
                                       final String slug) {
        this.organizations.delete(slug, this.currentUser.require());
        return ResponseEntity.noContent().build();
    }

    /**
     * Lists the people in an organization.
     *
     * @param slug the short name
     * @return the members ordered by display name
     */
    @NotNull
    @Operation(summary = "Lists the people in an organization", description = "Each with their role and the "
            + "organization's teams they are in.")
    @ApiResponse(responseCode = "200", description = "The members, ordered by display name.")
    @ApiResponse(responseCode = "404", description = "The organization does not exist or the user does not belong "
            + "to it.")
    @GetMapping("/{slug}/members")
    public List<OrganizationViews.OrganizationMember> members(@Parameter(description = "The short name.") @NotNull
                                                              @PathVariable("slug") final String slug) {
        return this.organizations.members(slug, this.currentUser.require()).stream().map(OrganizationMapper::member)
                .toList();
    }

    /**
     * Finds people an owner can add to an organization.
     *
     * @param slug  the short name
     * @param query a part of the login name or the display name
     * @return the people who match
     */
    @NotNull
    @Operation(summary = "Finds people to add to an organization", description = "Needs OWNER in the organization, or "
            + "a server administrator. Returns the login name and display name of at most " + NameSearch.LIMIT
            + " active accounts whose login name or display name contains the query, ignoring case, by display name; "
            + "people who belong to the organization already are part of the answer, marked `member`. Email "
            + "addresses, invited and disabled accounts are never part of the answer. Each account may search "
            + NameSearch.SEARCHES_PER_MINUTE + " times a minute, counted together with the search of projects.")
    @ApiResponse(responseCode = "200", description = "The people who match; empty when nobody does.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user is no owner of the organization.")
    @ApiResponse(responseCode = "404", description = "The organization does not exist or the user does not belong "
            + "to it.")
    @ApiResponse(responseCode = "422", description = "The query is shorter than " + NameSearch.MIN_QUERY
            + " or longer than " + NameSearch.MAX_QUERY + " characters.")
    @ApiResponse(responseCode = "429", description = "The user searched too often; the Retry-After header says how "
            + "many seconds to wait.")
    @GetMapping("/{slug}/people")
    public List<AccountViews.PersonToAdd> people(@Parameter(description = "The short name.") @NotNull
                                                 @PathVariable("slug")
                                                 final String slug,
                                                 @Parameter(description = "A part of the login name or the display "
                                                         + "name, at least " + NameSearch.MIN_QUERY
                                                         + " characters.", example = "ai")
                                                 @Nullable @RequestParam(name = "query", required = false)
                                                 final String query) {
        return this.search.search(slug, query, this.currentUser.require()).stream()
                .map(found -> new AccountViews.PersonToAdd(found.account().username(), found.account().displayName(),
                        found.member(), false)).toList();
    }

    /**
     * Adds a person to an organization or changes their role.
     *
     * @param slug     the short name
     * @param username the person's login name
     * @param body     the role
     * @return the membership
     */
    @NotNull
    @Operation(summary = "Adds a person to an organization or changes their role", description = "Needs OWNER. The "
            + "last owner cannot become a member.")
    @ApiResponse(responseCode = "200", description = "The membership.")
    @ApiResponse(responseCode = "403", description = "The user is no owner.")
    @ApiResponse(responseCode = "404", description = "The organization or the account does not exist, or the user "
            + "does not belong to the organization.")
    @ApiResponse(responseCode = "409", description = "The account is disabled, or the change would leave the "
            + "organization without owner.")
    @ApiResponse(responseCode = "422", description = "The role is missing.")
    @PutMapping(path = "/{slug}/members/{username}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public OrganizationViews.OrganizationMember setMember(
            @Parameter(description = "The short name.") @NotNull @PathVariable("slug") final String slug,
            @Parameter(description = "The person's login name.") @NotNull @PathVariable("username")
            final String username,
            @NotNull @RequestBody final OrganizationViews.SetOrganizationMember body) {
        return OrganizationMapper.member(this.organizations.setMember(slug, username, body.role(),
                this.currentUser.require()));
    }

    /**
     * Removes a person from an organization.
     *
     * @param slug     the short name
     * @param username the person's login name
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Removes a person from an organization", description = "People may leave; removing others "
            + "needs OWNER. The person also leaves every team of the organization. The last owner cannot leave.")
    @ApiResponse(responseCode = "204", description = "The person no longer belongs to the organization.")
    @ApiResponse(responseCode = "403", description = "The user is no owner.")
    @ApiResponse(responseCode = "404", description = "The organization does not exist, the user does not belong to "
            + "it, or the person does not.")
    @ApiResponse(responseCode = "409", description = "The person is the last owner.")
    @DeleteMapping("/{slug}/members/{username}")
    public ResponseEntity<Void> removeMember(@Parameter(description = "The short name.") @NotNull @PathVariable("slug")
                                             final String slug,
                                             @Parameter(description = "The person's login name.") @NotNull
                                             @PathVariable("username") final String username) {
        this.organizations.removeMember(slug, username, this.currentUser.require());
        return ResponseEntity.noContent().build();
    }

    /**
     * Lists the projects of an organization the user can reach.
     *
     * @param slug the short name
     * @return the projects ordered by name
     */
    @NotNull
    @Operation(summary = "Lists the projects of an organization", description = "Owners see every project of the "
            + "organization; members see those they reach through a team or a membership of their own.")
    @ApiResponse(responseCode = "200", description = "The projects, ordered by name, each with the user's role.")
    @ApiResponse(responseCode = "404", description = "The organization does not exist or the user does not belong "
            + "to it.")
    @GetMapping("/{slug}/projects")
    public List<ProjectViews.Project> projects(@Parameter(description = "The short name.") @NotNull
                                               @PathVariable("slug")
                                               final String slug) {
        return this.projects.ofOrganization(slug, this.currentUser.require());
    }
}
