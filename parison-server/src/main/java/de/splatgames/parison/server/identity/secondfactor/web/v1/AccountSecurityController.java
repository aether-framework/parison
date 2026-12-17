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

package de.splatgames.parison.server.identity.secondfactor.web.v1;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.service.AccountService;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.secondfactor.dto.SecondFactorViews;
import de.splatgames.parison.server.identity.secondfactor.service.Passkeys;
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import de.splatgames.parison.server.identity.secondfactor.service.SignInSteps;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * The signed-in person's second factors and passkeys, below {@code /api/v1/me/}, and an administrator's removal of
 * someone else's.
 *
 * <p>Every change needs the browser: a request with an API token is refused with {@code 403}, so a leaked token
 * cannot lock its owner out. Adding or removing a factor and making new recovery codes also need a factor proven in
 * the last 10 minutes; otherwise the answer is {@code 403} with the problem type
 * {@code urn:parison:problem:confirm-identity}, and the client confirms at {@code /api/v1/session/confirm} and sends
 * the request again. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Sign-in and security", description = "Authenticator app, recovery codes and passkeys of the own "
        + "account.")
@RestController
@RequestMapping(path = "/api/v1", produces = MediaType.APPLICATION_JSON_VALUE)
public class AccountSecurityController {

    /**
     * Applies the rules of second factors.
     */
    @NotNull
    private final SecondFactors factors;

    /**
     * Runs the ceremonies.
     */
    @NotNull
    private final SignInSteps steps;

    /**
     * Reads WebAuthn JSON.
     */
    @NotNull
    private final Passkeys passkeys;

    /**
     * Finds accounts by name.
     */
    @NotNull
    private final AccountService accounts;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param factors     applies the rules of second factors
     * @param steps       runs the ceremonies
     * @param passkeys    reads WebAuthn JSON
     * @param accounts    finds accounts by name
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public AccountSecurityController(@NotNull final SecondFactors factors,
                                     @NotNull final SignInSteps steps,
                                     @NotNull final Passkeys passkeys,
                                     @NotNull final AccountService accounts,
                                     @NotNull final CurrentUser currentUser) {
        this.factors = Objects.requireNonNull(factors, "factors");
        this.steps = Objects.requireNonNull(steps, "steps");
        this.passkeys = Objects.requireNonNull(passkeys, "passkeys");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns how the signed-in person signs in.
     *
     * @return the description
     */
    @NotNull
    @Operation(summary = "Tells how the own account signs in", description = "Password, authenticator app, recovery "
            + "codes left, passkeys, and whether the server requires a second factor and by when.")
    @ApiResponse(responseCode = "200", description = "The description.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @GetMapping("/me/security")
    public SecondFactorViews.Security security() {
        return this.factors.security(this.currentUser.require());
    }

    /**
     * Gives the signed-in account its first password.
     *
     * @param body the password
     * @return the new recovery codes, when these are the first
     */
    @NotNull
    @Operation(summary = "Sets a first password", description = "For an account that signs in without a password, "
            + "with a passkey or a provider. Needs a factor proven in the last minutes, because a password is a new "
            + "way into the account; no session ends. When the account has a second factor already and no recovery "
            + "codes, ten are made and returned this once, so a password sign-in without the passkey still has a "
            + "way in. A password that exists is changed with PUT /api/v1/me/password instead.")
    @ApiResponse(responseCode = "200", description = "The password is set; the recovery codes, if any were made.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "An API token was used, or the last sign-in is not recent "
            + "(problem type urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "409", description = "The account has a password already.")
    @ApiResponse(responseCode = "422", description = "The password breaks a rule.")
    @PostMapping(path = "/me/password", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SecondFactorViews.RecoveryCodes setFirstPassword(
            @NotNull @RequestBody final SecondFactorViews.FirstPassword body) {
        this.requireBrowser();
        return new SecondFactorViews.RecoveryCodes(this.factors.setFirstPassword(this.currentUser.require(),
                body.newPassword()));
    }

    /**
     * Starts setting up an authenticator app.
     *
     * @param request the request, whose session keeps the secret until it is confirmed
     * @return the new secret
     */
    @NotNull
    @Operation(summary = "Starts setting up an authenticator app", description = "Makes a new secret each time; "
            + "nothing changes until a code of it is confirmed with POST /api/v1/me/totp.")
    @ApiResponse(responseCode = "200", description = "The secret and its otpauth address.")
    @ApiResponse(responseCode = "403", description = "An API token was used, or the last sign-in is not recent "
            + "(problem type urn:parison:problem:confirm-identity).")
    @PostMapping("/me/totp/setup")
    public SecondFactorViews.TotpSetup startTotp(@NotNull final HttpServletRequest request) {
        this.requireBrowser();
        this.factors.requireFresh();
        return this.steps.accountTotp(this.currentUser.require(), request);
    }

    /**
     * Confirms the authenticator app being set up.
     *
     * @param body    a code of the new app
     * @param request the request
     * @return the new recovery codes, when these are the first
     */
    @NotNull
    @Operation(summary = "Confirms an authenticator app", description = "Turns the app on once a code of it is right. "
            + "With the first second factor of an account with a password, ten recovery codes are made and returned "
            + "this once.")
    @ApiResponse(responseCode = "200", description = "The app is on; the recovery codes, if any were made.")
    @ApiResponse(responseCode = "403", description = "An API token was used.")
    @ApiResponse(responseCode = "409", description = "No setup was started, or the account has an app already.")
    @ApiResponse(responseCode = "422", description = "The code is wrong; the setup stays open for another try.")
    @PostMapping(path = "/me/totp", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SecondFactorViews.RecoveryCodes confirmTotp(@NotNull @RequestBody final SecondFactorViews.CodeEntry body,
                                                       @NotNull final HttpServletRequest request) {
        this.requireBrowser();
        return new SecondFactorViews.RecoveryCodes(this.steps.confirmAccountTotp(this.currentUser.require(),
                body.code(), request));
    }

    /**
     * Removes the authenticator app.
     *
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Removes the authenticator app", description = "Without another second factor the recovery "
            + "codes go too.")
    @ApiResponse(responseCode = "204", description = "The app is removed.")
    @ApiResponse(responseCode = "403", description = "An API token was used, or the last sign-in is not recent "
            + "(problem type urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "404", description = "The account has no app.")
    @ApiResponse(responseCode = "409", description = "The server requires a second factor and this is the last one.")
    @DeleteMapping("/me/totp")
    public ResponseEntity<Void> removeTotp() {
        this.requireBrowser();
        this.factors.removeTotp(this.currentUser.require());
        return ResponseEntity.noContent().build();
    }

    /**
     * Makes new recovery codes.
     *
     * @return the codes, shown only this once
     */
    @NotNull
    @Operation(summary = "Makes new recovery codes", description = "Replaces all earlier codes with ten new ones.")
    @ApiResponse(responseCode = "200", description = "The codes, shown only this once.")
    @ApiResponse(responseCode = "403", description = "An API token was used, or the last sign-in is not recent "
            + "(problem type urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "409", description = "The account has no second factor.")
    @PostMapping("/me/recovery-codes")
    public SecondFactorViews.RecoveryCodes regenerateCodes() {
        this.requireBrowser();
        return new SecondFactorViews.RecoveryCodes(this.factors.regenerateCodes(this.currentUser.require()));
    }

    /**
     * Starts adding a passkey.
     *
     * @param request the request, whose session keeps the options
     * @return the creation options
     */
    @NotNull
    @Operation(summary = "Starts adding a passkey", description = "Returns PublicKeyCredentialCreationOptions in "
            + "their JSON form for navigator.credentials.create.")
    @ApiResponse(responseCode = "200", description = "The options.",
            content = @Content(schema = @Schema(type = "object")))
    @ApiResponse(responseCode = "403", description = "An API token was used, or the last sign-in is not recent "
            + "(problem type urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "409", description = "Passkeys need the server's public address, which is not set.")
    @PostMapping("/me/passkeys/options")
    public JsonNode passkeyOptions(@NotNull final HttpServletRequest request) {
        this.requireBrowser();
        this.factors.requireFresh();
        return this.steps.accountPasskeyOptions(this.currentUser.require(), request);
    }

    /**
     * Adds a passkey.
     *
     * @param body    the label and the browser's answer
     * @param request the request
     * @return the passkey and new recovery codes
     */
    @NotNull
    @Operation(summary = "Adds a passkey", description = "The body is {\"label\": ..., \"credential\": "
            + "PublicKeyCredential.toJSON()}. With the first second factor of an account with a password, ten "
            + "recovery codes are made and returned this once.")
    @ApiResponse(responseCode = "201", description = "The passkey, and the recovery codes if any were made.")
    @ApiResponse(responseCode = "403", description = "An API token was used.")
    @ApiResponse(responseCode = "409", description = "No passkey was started.")
    @ApiResponse(responseCode = "422", description = "The answer is no passkey or could not be checked, or the label "
            + "is too long.")
    @PostMapping(path = "/me/passkeys", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<SecondFactorViews.AddedPasskey> addPasskey(@NotNull @RequestBody final String body,
                                                                     @NotNull final HttpServletRequest request) {
        this.requireBrowser();
        return ResponseEntity.status(HttpStatus.CREATED).body(this.steps.addAccountPasskey(this.currentUser.require(),
                this.passkeys.read(body), request));
    }

    /**
     * Renames a passkey.
     *
     * @param id   the credential id
     * @param body the new name
     * @return the passkey
     */
    @NotNull
    @Operation(summary = "Renames a passkey")
    @ApiResponse(responseCode = "200", description = "The renamed passkey.")
    @ApiResponse(responseCode = "403", description = "An API token was used.")
    @ApiResponse(responseCode = "404", description = "The account has no such passkey.")
    @ApiResponse(responseCode = "422", description = "The name is longer than 64 characters.")
    @PatchMapping(path = "/me/passkeys/{id}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SecondFactorViews.Passkey renamePasskey(@NotNull @PathVariable("id") final String id,
                                                   @NotNull @RequestBody final SecondFactorViews.PasskeyRename body) {
        this.requireBrowser();
        return this.factors.renamePasskey(this.currentUser.require(), id, body.label());
    }

    /**
     * Removes a passkey.
     *
     * @param id the credential id
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Removes a passkey", description = "Without another second factor the recovery codes go "
            + "too.")
    @ApiResponse(responseCode = "204", description = "The passkey is removed.")
    @ApiResponse(responseCode = "403", description = "An API token was used, or the last sign-in is not recent "
            + "(problem type urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "404", description = "The account has no such passkey.")
    @ApiResponse(responseCode = "409", description = "It is the account's only way to sign in, or its last second "
            + "factor while the server requires one.")
    @DeleteMapping("/me/passkeys/{id}")
    public ResponseEntity<Void> removePasskey(@NotNull @PathVariable("id") final String id) {
        this.requireBrowser();
        this.factors.removePasskey(this.currentUser.require(), id);
        return ResponseEntity.noContent().build();
    }

    /**
     * Removes every second factor of another person.
     *
     * @param username the person
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Removes a person's second factors", description = "For someone who lost their phone or "
            + "passkey: their authenticator app, recovery codes and passkeys go. They sign in with their password "
            + "next time and can set up new ones; without a password they need a reset link. Needs a server "
            + "administrator who confirmed it is them in the last 10 minutes. Written to the security log.")
    @ApiResponse(responseCode = "204", description = "The factors are removed.")
    @ApiResponse(responseCode = "403", description = "Not a server administrator, an API token was used, or the last "
            + "sign-in is not recent (problem type urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "404", description = "There is no such person.")
    @ApiResponse(responseCode = "409", description = "It is the own account; use the account page.")
    @DeleteMapping("/users/{username}/second-factor")
    public ResponseEntity<Void> removeAllOf(@NotNull @PathVariable("username") final String username) {
        this.requireBrowser();
        this.factors.removeAllOf(this.currentUser.require(), this.accounts.find(username));
        return ResponseEntity.noContent().build();
    }

    /**
     * Refuses a request that is not a signed-in browser.
     *
     * @throws ApiException with status 401 if nobody is logged in, 403 for a request with an API token
     */
    private void requireBrowser() {
        this.currentUser.require();
        if (this.currentUser.viaApiToken()) {
            throw ApiException.forbidden("Second factors and passkeys are changed in the browser, not with an API "
                    + "token");
        }
    }
}
