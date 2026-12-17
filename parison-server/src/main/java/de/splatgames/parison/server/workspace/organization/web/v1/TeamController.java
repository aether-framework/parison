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

import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.workspace.organization.dto.OrganizationViews;
import de.splatgames.parison.server.workspace.organization.service.OrganizationMapper;
import de.splatgames.parison.server.workspace.organization.service.TeamGroups;
import de.splatgames.parison.server.workspace.organization.service.TeamService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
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
 * Lists, creates, changes and deletes the teams of an organization, who is in them and which provider groups fill
 * them, at {@code /api/v1/organizations/{slug}/teams}.
 *
 * <p>See {@link TeamService} and {@link TeamGroups} for the rules. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Organizations", description = "Organizations such as studios: who belongs to them and what belongs "
        + "to them.")
@RestController
@RequestMapping(path = "/api/v1/organizations/{slug}/teams", produces = MediaType.APPLICATION_JSON_VALUE)
public class TeamController {

    /**
     * Applies the team rules.
     */
    @NotNull
    private final TeamService teams;

    /**
     * Applies the rules of provider groups.
     */
    @NotNull
    private final TeamGroups groups;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param teams       applies the team rules
     * @param groups      applies the rules of provider groups
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public TeamController(@NotNull final TeamService teams,
                          @NotNull final TeamGroups groups,
                          @NotNull final CurrentUser currentUser) {
        this.teams = Objects.requireNonNull(teams, "teams");
        this.groups = Objects.requireNonNull(groups, "groups");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists the teams of an organization.
     *
     * @param slug the organization's short name
     * @return the teams ordered by name
     */
    @NotNull
    @Operation(summary = "Lists the teams of an organization", description = "Each with its members, the projects "
            + "it works on that the user can reach, and the provider groups that fill it.")
    @ApiResponse(responseCode = "200", description = "The teams, ordered by name.")
    @ApiResponse(responseCode = "404", description = "The organization does not exist or the user does not belong "
            + "to it.")
    @GetMapping
    public List<OrganizationViews.Team> list(@Parameter(description = "The organization's short name.") @NotNull
                                             @PathVariable("slug") final String slug) {
        return this.teams.teams(slug, this.currentUser.require()).stream().map(OrganizationMapper::team).toList();
    }

    /**
     * Creates a team.
     *
     * @param slug the organization's short name
     * @param body the name and description
     * @return the new team
     */
    @NotNull
    @Operation(summary = "Creates a team", description = "Needs OWNER of the organization.")
    @ApiResponse(responseCode = "201", description = "The new team.")
    @ApiResponse(responseCode = "403", description = "The user is no owner.")
    @ApiResponse(responseCode = "404", description = "The organization does not exist or the user does not belong "
            + "to it.")
    @ApiResponse(responseCode = "409", description = "The organization has a team of that name.")
    @ApiResponse(responseCode = "422", description = "The name or the description breaks a rule.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<OrganizationViews.Team> create(@Parameter(description = "The organization's short name.")
                                                         @NotNull @PathVariable("slug") final String slug,
                                                         @NotNull @RequestBody final OrganizationViews.SetTeam body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(OrganizationMapper.team(this.teams.create(slug,
                body.name(), body.description(), this.currentUser.require())));
    }

    /**
     * Renames a team and changes its description.
     *
     * @param slug   the organization's short name
     * @param teamId the team id
     * @param body   the name, the description and the version the change is based on
     * @return the changed team
     */
    @NotNull
    @Operation(summary = "Changes a team", description = "Needs OWNER of the organization. Sets the name and the "
            + "description; an absent description removes it.")
    @ApiResponse(responseCode = "200", description = "The changed team.")
    @ApiResponse(responseCode = "403", description = "The user is no owner.")
    @ApiResponse(responseCode = "404", description = "The organization or the team does not exist, or the user does "
            + "not belong to the organization.")
    @ApiResponse(responseCode = "409", description = "Another team has the name, or the team changed since the "
            + "client read it.")
    @ApiResponse(responseCode = "422", description = "The name, the description or the version is invalid or "
            + "missing.")
    @PatchMapping(path = "/{teamId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public OrganizationViews.Team update(@Parameter(description = "The organization's short name.") @NotNull
                                         @PathVariable("slug") final String slug,
                                         @Parameter(description = "The team id.") @NotNull @PathVariable("teamId")
                                         final UUID teamId,
                                         @NotNull @RequestBody final OrganizationViews.SetTeam body) {
        return OrganizationMapper.team(this.teams.update(slug, teamId, body.name(), body.description(),
                body.version(), this.currentUser.require()));
    }

    /**
     * Deletes a team.
     *
     * @param slug   the organization's short name
     * @param teamId the team id
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Deletes a team", description = "Needs OWNER of the organization. Ends the team's roles in "
            + "projects and its provider groups; its members stay in the organization.")
    @ApiResponse(responseCode = "204", description = "The team is deleted.")
    @ApiResponse(responseCode = "403", description = "The user is no owner.")
    @ApiResponse(responseCode = "404", description = "The organization or the team does not exist, or the user does "
            + "not belong to the organization.")
    @DeleteMapping("/{teamId}")
    public ResponseEntity<Void> delete(@Parameter(description = "The organization's short name.") @NotNull
                                       @PathVariable("slug") final String slug,
                                       @Parameter(description = "The team id.") @NotNull @PathVariable("teamId")
                                       final UUID teamId) {
        this.teams.delete(slug, teamId, this.currentUser.require());
        return ResponseEntity.noContent().build();
    }

    /**
     * Adds a person to a team.
     *
     * @param slug     the organization's short name
     * @param teamId   the team id
     * @param username the person's login name
     * @return the team
     */
    @NotNull
    @Operation(summary = "Adds a person to a team", description = "Needs OWNER of the organization. Makes the "
            + "person a member of the organization if they are not one. A membership a provider added becomes one "
            + "added by hand, which the provider never removes.")
    @ApiResponse(responseCode = "200", description = "The team with its members.")
    @ApiResponse(responseCode = "403", description = "The user is no owner.")
    @ApiResponse(responseCode = "404", description = "The organization, the team or the account does not exist, or "
            + "the user does not belong to the organization.")
    @ApiResponse(responseCode = "409", description = "The account is disabled.")
    @PutMapping("/{teamId}/members/{username}")
    public OrganizationViews.Team addMember(@Parameter(description = "The organization's short name.") @NotNull
                                            @PathVariable("slug") final String slug,
                                            @Parameter(description = "The team id.") @NotNull @PathVariable("teamId")
                                            final UUID teamId,
                                            @Parameter(description = "The person's login name.") @NotNull
                                            @PathVariable("username") final String username) {
        return OrganizationMapper.team(this.teams.addMember(slug, teamId, username, this.currentUser.require()));
    }

    /**
     * Replaces what a team suggests its people do.
     *
     * @param slug       the organization's short name
     * @param teamId     the team id
     * @param suggestion the suggestion; no activities and no language remove it
     * @return the team
     */
    @NotNull
    @Operation(summary = "Sets what a team suggests its people do", description = "Needs OWNER of the "
            + "organization. A team can suggest activities and a language, such as translating into German, for "
            + "everybody it gives access to a project. Onboarding offers the suggestion to a person who reaches a "
            + "project through the team and whom nobody suggested anything in person; it is never applied without "
            + "them and never a permission. Send no activities and no language to remove it, and the version of the "
            + "team that was read, so two owners do not overwrite each other. A change is written to the security "
            + "log.")
    @ApiResponse(responseCode = "200", description = "The team with its suggestion.")
    @ApiResponse(responseCode = "403", description = "The user is no owner.")
    @ApiResponse(responseCode = "404", description = "The organization or the team does not exist, or the user does "
            + "not belong to the organization.")
    @ApiResponse(responseCode = "409", description = "Someone changed the team since the version sent "
            + "(urn:parison:problem:version-conflict); reload it and try again.")
    @ApiResponse(responseCode = "422", description = "An activity is not '<module id>:<activity id>', there are more "
            + "than 64, the language is no BCP 47 tag, or the version is missing.")
    @PutMapping(path = "/{teamId}/suggestion", consumes = MediaType.APPLICATION_JSON_VALUE)
    public OrganizationViews.Team suggest(@Parameter(description = "The organization's short name.") @NotNull
                                          @PathVariable("slug") final String slug,
                                          @Parameter(description = "The team id.") @NotNull @PathVariable("teamId")
                                          final UUID teamId,
                                          @NotNull @RequestBody final OrganizationViews.SetTeamSuggestion suggestion) {
        return OrganizationMapper.team(this.teams.suggest(slug, teamId, suggestion.activities(),
                suggestion.language(), suggestion.version(), this.currentUser.require()));
    }

    /**
     * Removes a person from a team.
     *
     * @param slug     the organization's short name
     * @param teamId   the team id
     * @param username the person's login name
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Removes a person from a team", description = "People may leave a team; removing others "
            + "needs OWNER of the organization. The person stays in the organization.")
    @ApiResponse(responseCode = "204", description = "The person is no longer in the team.")
    @ApiResponse(responseCode = "403", description = "The user is no owner.")
    @ApiResponse(responseCode = "404", description = "The organization or the team does not exist, the user does not "
            + "belong to the organization, or the person is not in the team.")
    @DeleteMapping("/{teamId}/members/{username}")
    public ResponseEntity<Void> removeMember(@Parameter(description = "The organization's short name.") @NotNull
                                             @PathVariable("slug") final String slug,
                                             @Parameter(description = "The team id.") @NotNull @PathVariable("teamId")
                                             final UUID teamId,
                                             @Parameter(description = "The person's login name.") @NotNull
                                             @PathVariable("username") final String username) {
        this.teams.removeMember(slug, teamId, username, this.currentUser.require());
        return ResponseEntity.noContent().build();
    }

    /**
     * Maps a provider group to a team.
     *
     * @param slug   the organization's short name
     * @param teamId the team id
     * @param body   the provider and the group
     * @return the team
     */
    @NotNull
    @Operation(summary = "Fills a team from a provider group", description = "Needs OWNER of the organization. "
            + "People the provider sends in the group at sign-in join the team; their membership names the provider "
            + "and the group. Mapping a group that is mapped already changes nothing.")
    @ApiResponse(responseCode = "200", description = "The team with its groups.")
    @ApiResponse(responseCode = "403", description = "The user is no owner.")
    @ApiResponse(responseCode = "404", description = "The organization or the team does not exist, or the user does "
            + "not belong to the organization.")
    @ApiResponse(responseCode = "422", description = "The provider key or the group breaks a rule.")
    @PostMapping(path = "/{teamId}/groups", consumes = MediaType.APPLICATION_JSON_VALUE)
    public OrganizationViews.Team mapGroup(@Parameter(description = "The organization's short name.") @NotNull
                                           @PathVariable("slug") final String slug,
                                           @Parameter(description = "The team id.") @NotNull @PathVariable("teamId")
                                           final UUID teamId,
                                           @NotNull @RequestBody final OrganizationViews.TeamGroup body) {
        return OrganizationMapper.team(this.groups.map(slug, teamId, body.provider(), body.group(),
                this.currentUser.require()));
    }

    /**
     * Ends the mapping of a provider group to a team.
     *
     * @param slug     the organization's short name
     * @param teamId   the team id
     * @param provider the provider key
     * @param group    the group
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Stops filling a team from a provider group", description = "Needs OWNER of the "
            + "organization. Memberships the group brought stay until the person next signs in through the provider.")
    @ApiResponse(responseCode = "204", description = "The group no longer fills the team.")
    @ApiResponse(responseCode = "403", description = "The user is no owner.")
    @ApiResponse(responseCode = "404", description = "The organization or the team does not exist, the user does not "
            + "belong to the organization, or the group does not fill the team.")
    @DeleteMapping("/{teamId}/groups")
    public ResponseEntity<Void> unmapGroup(@Parameter(description = "The organization's short name.") @NotNull
                                           @PathVariable("slug") final String slug,
                                           @Parameter(description = "The team id.") @NotNull @PathVariable("teamId")
                                           final UUID teamId,
                                           @Parameter(description = "The provider key.") @NotNull
                                           @RequestParam("provider")
                                           final String provider,
                                           @Parameter(description = "The group.") @NotNull @RequestParam("group")
                                           final String group) {
        this.groups.unmap(slug, teamId, provider, group, this.currentUser.require());
        return ResponseEntity.noContent().build();
    }
}
