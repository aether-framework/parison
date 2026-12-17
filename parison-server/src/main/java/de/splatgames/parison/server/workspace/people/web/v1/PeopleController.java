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
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import de.splatgames.parison.server.workspace.people.dto.PeopleViews;
import de.splatgames.parison.server.workspace.people.service.People;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets server administrators add people, pass on their links, and remove them from the server, at
 * {@code /api/v1/people}.
 *
 * <p>Changes to a person's name, email address and administration go through {@code PATCH /api/v1/users/{username}};
 * letting a removed person back in is the same call with {@code disabled: false}. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see People
 */
@Tag(name = "People", description = "Adding people, their invitation and reset links, and removing them from the "
        + "studio.")
@RestController
@RequestMapping(path = "/api/v1/people", produces = MediaType.APPLICATION_JSON_VALUE)
public class PeopleController {

    /**
     * Does the work.
     */
    @NotNull
    private final People people;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Asks for a fresh proof before sensitive changes.
     */
    @NotNull
    private final SecondFactors factors;

    /**
     * Creates the controller.
     *
     * @param people      does the work
     * @param currentUser returns the account of the current request
     * @param factors     asks for a fresh proof before sensitive changes
     * @throws NullPointerException if an argument is {@code null}
     */
    public PeopleController(@NotNull final People people, @NotNull final CurrentUser currentUser,
                            @NotNull final SecondFactors factors) {
        this.people = Objects.requireNonNull(people, "people");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.factors = Objects.requireNonNull(factors, "factors");
    }

    /**
     * Lists the people.
     *
     * @return everyone with an account
     */
    @NotNull
    @Operation(summary = "Lists the people", description = "Everyone with an account, by display name: their state, "
            + "last sign-in, ways to sign in, second factor, open invitation and projects with their last days.")
    @ApiResponse(responseCode = "200", description = "The people.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @GetMapping
    public List<PeopleViews.Person> list() {
        return this.people.list(this.currentUser.require());
    }

    /**
     * Returns one person.
     *
     * @param username the login name
     * @return the person
     */
    @NotNull
    @Operation(summary = "Returns a person")
    @ApiResponse(responseCode = "200", description = "The person.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @ApiResponse(responseCode = "404", description = "There is no such person.")
    @GetMapping("/{username}")
    public PeopleViews.Person get(@Parameter(description = "The login name.") @NotNull @PathVariable("username")
                                  final String username) {
        return this.people.get(this.currentUser.require(), username);
    }

    /**
     * Adds a person.
     *
     * @param body who the person is and where they start
     * @return the person and their invitation link, shown only this once
     */
    @NotNull
    @Operation(summary = "Adds a person", description = "Creates an invited account without a password, optionally "
            + "a membership in one project with a role and a last day, a membership in an organization and one of "
            + "its teams, and an invitation link (valid 7 days) that "
            + "the person opens to choose how they sign in. The link is shown only this once. With sendEmail it is "
            + "also emailed; if that is not possible (no address, no email server, no public address, or the email "
            + "server refused), emailProblem says why and the link works all the same.")
    @ApiResponse(responseCode = "201", description = "The person and the link.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator, the request carries an API "
            + "token, or the administrator has to confirm who they are first (urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "404", description = "The project, the organization or the team does not exist.")
    @ApiResponse(responseCode = "409", description = "The login name or the email address is taken.")
    @ApiResponse(responseCode = "422", description = "A value is missing or breaks a rule.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public PeopleViews.PersonLink add(@NotNull @RequestBody final PeopleViews.AddPerson body) {
        this.factors.requireSensitiveAdministration();
        return this.people.add(this.currentUser.require(), body);
    }

    /**
     * Creates a new link for a person.
     *
     * @param username the login name
     * @param body     the purpose and whether to email it
     * @return the person and the link, shown only this once
     */
    @NotNull
    @Operation(summary = "Creates a link for a person", description = "INVITE gives an invited person a new "
            + "invitation (7 days); RESET gives an active person a link to choose a new password (1 hour). A newer "
            + "link of a purpose replaces the older one. With sendEmail it is also emailed, as when adding a person.")
    @ApiResponse(responseCode = "201", description = "The person and the link.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator, the request carries an API "
            + "token, or the administrator has to confirm who they are first (urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "404", description = "There is no such person.")
    @ApiResponse(responseCode = "409", description = "The person's state does not fit the purpose, or the account "
            + "is disabled.")
    @ApiResponse(responseCode = "422", description = "The purpose is missing or invalid.")
    @PostMapping(path = "/{username}/links", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public PeopleViews.PersonLink link(@Parameter(description = "The login name.") @NotNull @PathVariable("username")
                                       final String username,
                                       @NotNull @RequestBody final PeopleViews.CreateLink body) {
        this.factors.requireSensitiveAdministration();
        return this.people.link(this.currentUser.require(), username, body);
    }

    /**
     * Takes back a person's open links of a purpose.
     *
     * @param username the login name
     * @param purpose  {@code INVITE} or {@code RESET}
     * @return no content
     */
    @NotNull
    @Operation(summary = "Takes back a person's links", description = "Every open link of the purpose stops "
            + "working at once. Doing it twice changes nothing.")
    @ApiResponse(responseCode = "204", description = "The links no longer work.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @ApiResponse(responseCode = "404", description = "There is no such person.")
    @ApiResponse(responseCode = "422", description = "The purpose is invalid.")
    @DeleteMapping("/{username}/links/{purpose}")
    public ResponseEntity<Void> cancelLinks(@Parameter(description = "The login name.") @NotNull
                                            @PathVariable("username")
                                            final String username,
                                            @Parameter(description = "INVITE or RESET.") @NotNull
                                            @PathVariable("purpose")
                                            final String purpose) {
        this.people.cancelLinks(this.currentUser.require(), username, purpose);
        return ResponseEntity.noContent().build();
    }

    /**
     * Removes a person from the server.
     *
     * @param username the login name
     * @return what the removal did
     */
    @NotNull
    @Operation(summary = "Removes a person from the server", description = "One step: the person leaves every "
            + "project (a personal project they owned alone passes to the administrator doing this; a project of an "
            + "organization stays with its owners) and every organization and team (an organization they owned "
            + "alone passes to the administrator as well), loses server administration, and their account is "
            + "disabled: sessions end, API tokens are revoked, open links stop working. What they changed keeps "
            + "their name. Letting them back in (PATCH /api/v1/users/{username} with disabled: false) gives them "
            + "their account, not their memberships.")
    @ApiResponse(responseCode = "200", description = "What the removal did.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @ApiResponse(responseCode = "404", description = "There is no such person.")
    @ApiResponse(responseCode = "409", description = "It is the administrator themselves, or the last active "
            + "administrator.")
    @PostMapping("/{username}/removal")
    public PeopleViews.Removal remove(@Parameter(description = "The login name.") @NotNull @PathVariable("username")
                                      final String username) {
        return this.people.remove(this.currentUser.require(), username);
    }

    /**
     * Deletes a person's account.
     *
     * @param username the login name
     * @return no content
     */
    @NotNull
    @Operation(summary = "Deletes a person's account", description = "For a person who never accepted their "
            + "invitation, or who was removed from the server already. The account, its memberships, tokens and "
            + "links are gone; past changes stay and read \"a former member\". The security log keeps its entries.")
    @ApiResponse(responseCode = "204", description = "The account is deleted.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @ApiResponse(responseCode = "404", description = "There is no such person.")
    @ApiResponse(responseCode = "409", description = "It is the administrator themselves, or the account is active; "
            + "remove the person from the server first.")
    @DeleteMapping("/{username}")
    public ResponseEntity<Void> delete(@Parameter(description = "The login name.") @NotNull @PathVariable("username")
                                       final String username) {
        this.people.delete(this.currentUser.require(), username);
        return ResponseEntity.noContent().build();
    }
}
