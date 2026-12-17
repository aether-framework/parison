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

package de.splatgames.parison.server.identity.account.web.v1;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.service.AccountMapper;
import de.splatgames.parison.server.identity.account.service.AccountService;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.account.service.signin.LinkPurpose;
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets administrators list, create and change accounts at {@code /api/v1/users}.
 *
 * <p>The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Users", description = "Account administration.")
@RestController
@RequestMapping(path = "/api/v1/users", produces = MediaType.APPLICATION_JSON_VALUE)
public class UserController {

    /**
     * Applies the account rules.
     */
    @NotNull
    private final AccountService accounts;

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
     * @param accounts    applies the account rules
     * @param currentUser returns the account of the current request
     * @param factors     asks for a fresh proof before sensitive changes
     * @throws NullPointerException if an argument is {@code null}
     */
    public UserController(@NotNull final AccountService accounts, @NotNull final CurrentUser currentUser,
                          @NotNull final SecondFactors factors) {
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.factors = Objects.requireNonNull(factors, "factors");
    }

    /**
     * Lists every account.
     *
     * @return the accounts ordered by login name
     */
    @NotNull
    @Operation(summary = "Lists the accounts")
    @ApiResponse(responseCode = "200", description = "The accounts.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @GetMapping
    public List<AccountViews.User> list() {
        return this.accounts.list(this.currentUser.require()).stream().map(AccountMapper::user).toList();
    }

    /**
     * Creates an account.
     *
     * @param body the account
     * @return the new account
     */
    @NotNull
    @Operation(summary = "Creates an account", description = "There is no self-registration: administrators create "
            + "accounts. Without a password the account is INVITED; create an invitation link for it at "
            + "/api/v1/users/{username}/links and pass that on, so its person chooses how to sign in.")
    @ApiResponse(responseCode = "201", description = "The new account.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator, the request carries an API "
            + "token, or the administrator has to confirm who they are first (urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "409", description = "The username is taken.")
    @ApiResponse(responseCode = "422", description = "A value is missing or breaks a rule.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AccountViews.User create(@NotNull @RequestBody final AccountViews.CreateUser body) {
        this.factors.requireSensitiveAdministration();
        return AccountMapper.user(this.accounts.create(this.currentUser.require(), body.username(),
                body.displayName(), body.password(), body.administrator()));
    }

    /**
     * Changes an account.
     *
     * @param username the login name of the account
     * @param body     the changes and the version they are based on
     * @return the changed account
     */
    @NotNull
    @Operation(summary = "Changes an account", description = "Absent values stay as they are. Disabling an account "
            + "ends its sessions; enabling returns it to ACTIVE, or to INVITED if it never accepted its invitation. "
            + "Administrators cannot revoke their own administration or disable themselves, and nobody can take "
            + "administration from the last active administrator.")
    @ApiResponse(responseCode = "200", description = "The changed account.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator, the request carries an API "
            + "token, or the administrator has to confirm who they are first (urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "404", description = "The account does not exist.")
    @ApiResponse(responseCode = "409", description = "The account changed since, the change would lock the "
            + "administrator out, or it would leave the server without an active administrator.")
    @PatchMapping(path = "/{username}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountViews.User update(@Parameter(description = "The login name.") @NotNull @PathVariable("username")
                                    final String username,
                                    @NotNull @RequestBody final AccountViews.UpdateUser body) {
        if (body.email() != null || body.administrator() != null) {
            this.factors.requireSensitiveAdministration();
        }
        return AccountMapper.user(this.accounts.update(this.currentUser.require(), username, body.displayName(),
                body.email(), body.administrator(), body.disabled(), body.version()));
    }

    /**
     * Creates a one-time link into an account: the invitation of an invited account, or a password reset.
     *
     * @param username the login name of the account
     * @param body     what the link is for
     * @return the link, shown only this once
     */
    @NotNull
    @Operation(summary = "Creates an invitation or reset link", description = "Returns a one-time link to pass on: "
            + "INVITE for an INVITED account (valid 7 days), RESET for an ACTIVE one (valid 1 hour). The link is "
            + "shown only this once and works once; a newer link of the same purpose replaces the older one. "
            + "Administrators never choose or see a person's password. Without a public address set, the link is "
            + "only the path.")
    @ApiResponse(responseCode = "201", description = "The link.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator, the request carries an API "
            + "token, or the administrator has to confirm who they are first (urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "404", description = "The account does not exist.")
    @ApiResponse(responseCode = "409", description = "The account is disabled, its state does not fit the "
            + "purpose, or it is a reset link for the own account.")
    @ApiResponse(responseCode = "422", description = "The purpose is missing or invalid.")
    @PostMapping(path = "/{username}/links", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AccountViews.Link createLink(@Parameter(description = "The login name.") @NotNull @PathVariable("username")
                                        final String username,
                                        @NotNull @RequestBody final AccountViews.CreateLink body) {
        final LinkPurpose purpose;
        try {
            purpose = body.purpose() == null ? null : LinkPurpose.valueOf(body.purpose());
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid("The purpose " + body.purpose() + " is invalid; use INVITE or RESET");
        }
        if (purpose == null || purpose == LinkPurpose.RECOVERY) {
            throw ApiException.invalid("The purpose is missing or invalid; use INVITE or RESET");
        }
        this.factors.requireSensitiveAdministration();
        return AccountMapper.link(this.accounts.createLink(this.currentUser.require(), username, purpose));
    }
}
