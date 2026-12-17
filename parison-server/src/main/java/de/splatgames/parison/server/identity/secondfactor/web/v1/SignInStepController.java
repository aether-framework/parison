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
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.secondfactor.dto.SecondFactorViews;
import de.splatgames.parison.server.identity.secondfactor.service.Passkeys;
import de.splatgames.parison.server.identity.secondfactor.service.SignInSteps;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Finishes sign-ins below {@code /api/v1/session/}: the second step after a password, signing in with a passkey,
 * setting up a required second factor on the way, and confirming the signed-in person before a sensitive change.
 *
 * <p>The paths are public, because a browser in the middle of signing in is not signed in yet; each endpoint
 * checks what it needs: a waiting step in the session, or a signed-in person for the confirmations. WebAuthn
 * options and answers are the W3C JSON forms. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Sign-in steps", description = "The second step of signing in, passkeys, and confirming it is you.")
@RestController
@RequestMapping(path = "/api/v1/session", produces = MediaType.APPLICATION_JSON_VALUE)
public class SignInStepController {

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
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param steps       runs the ceremonies
     * @param passkeys    reads WebAuthn JSON
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public SignInStepController(@NotNull final SignInSteps steps,
                                @NotNull final Passkeys passkeys,
                                @NotNull final CurrentUser currentUser) {
        this.steps = Objects.requireNonNull(steps, "steps");
        this.passkeys = Objects.requireNonNull(passkeys, "passkeys");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Finishes the second step with an authenticator code.
     *
     * @param body     the code
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so a fresh cookie is sent
     * @return the signed-in user
     */
    @NotNull
    @Operation(summary = "Finishes signing in with an authenticator code", description = "A code works once and comes "
            + "from the current 30 seconds or the 30 seconds before or after. Five wrong codes end the step.")
    @ApiResponse(responseCode = "200", description = "The signed-in user.")
    @ApiResponse(responseCode = "401", description = "The code is wrong.")
    @ApiResponse(responseCode = "409", description = "No sign-in waits for a second factor.")
    @ApiResponse(responseCode = "410", description = "The step is over: it took too long, had too many wrong codes, or "
            + "the account changed. Sign in with the password again.")
    @ApiResponse(responseCode = "429", description = "Too many wrong attempts recently; Retry-After says how many "
            + "seconds to wait.")
    @PostMapping(path = "/totp", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountViews.User totp(@NotNull @RequestBody final SecondFactorViews.CodeEntry body,
                                  @NotNull final HttpServletRequest request,
                                  @NotNull final HttpServletResponse response,
                                  @NotNull final CsrfToken csrf) {
        final AccountViews.User user = this.steps.totp(body.code(), request, response);
        csrf.getToken();
        return user;
    }

    /**
     * Finishes the second step with a recovery code.
     *
     * @param body     the code
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so a fresh cookie is sent
     * @return the signed-in user
     */
    @NotNull
    @Operation(summary = "Finishes signing in with a recovery code", description = "The code is used up. It is typed "
            + "with or without its dash, in any case.")
    @ApiResponse(responseCode = "200", description = "The signed-in user.")
    @ApiResponse(responseCode = "401", description = "The code is wrong or used already.")
    @ApiResponse(responseCode = "409", description = "No sign-in waits for a second factor.")
    @ApiResponse(responseCode = "410", description = "The step is over; sign in with the password again.")
    @ApiResponse(responseCode = "429", description = "Too many wrong attempts recently; Retry-After says how many "
            + "seconds to wait.")
    @PostMapping(path = "/recovery-code", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountViews.User recoveryCode(@NotNull @RequestBody final SecondFactorViews.CodeEntry body,
                                          @NotNull final HttpServletRequest request,
                                          @NotNull final HttpServletResponse response,
                                          @NotNull final CsrfToken csrf) {
        final AccountViews.User user = this.steps.recoveryCode(body.code(), request, response);
        csrf.getToken();
        return user;
    }

    /**
     * Starts signing in with a passkey.
     *
     * @param request  the request
     * @param response the response, which may receive the cookie of a browser without a session
     * @return the request options
     */
    @NotNull
    @Operation(summary = "Starts signing in with a passkey", description = "Returns PublicKeyCredentialRequestOptions "
            + "in their JSON form for navigator.credentials.get. Without a waiting sign-in any passkey of this server "
            + "may answer (no username is needed); with one, only that account's passkeys.")
    @ApiResponse(responseCode = "200", description = "The options.",
            content = @Content(schema = @Schema(type = "object")))
    @ApiResponse(responseCode = "409", description = "Passkeys need the server's public address, which is not set.")
    @PostMapping(path = "/passkey/options")
    public JsonNode passkeyOptions(@NotNull final HttpServletRequest request,
                                   @NotNull final HttpServletResponse response) {
        return this.steps.passkeyOptions(request, response);
    }

    /**
     * Finishes signing in with a passkey.
     *
     * @param body     the browser's answer
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so a fresh cookie is sent
     * @return the signed-in user
     */
    @NotNull
    @Operation(summary = "Finishes signing in with a passkey", description = "The body is the PublicKeyCredential "
            + "from navigator.credentials.get in its JSON form (PublicKeyCredential.toJSON()).")
    @ApiResponse(responseCode = "200", description = "The signed-in user.")
    @ApiResponse(responseCode = "401", description = "The passkey is not known, could not be checked, or belongs to "
            + "another account than the waiting sign-in.")
    @ApiResponse(responseCode = "409", description = "No passkey sign-in was started.")
    @ApiResponse(responseCode = "429", description = "Too many failed sign-ins from this address recently.")
    @PostMapping(path = "/passkey", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountViews.User passkey(@NotNull @RequestBody final String body,
                                     @NotNull final HttpServletRequest request,
                                     @NotNull final HttpServletResponse response,
                                     @NotNull final CsrfToken csrf) {
        final AccountViews.User user = this.steps.passkey(this.passkeys.read(body), request, response);
        csrf.getToken();
        return user;
    }

    /**
     * Starts setting up an authenticator app while signing in.
     *
     * @param request the request
     * @return the new secret
     */
    @NotNull
    @Operation(summary = "Starts setting up an authenticator app while signing in", description = "Only while the "
            + "sign-in waits for a second factor to be set up. Each call makes a new secret.")
    @ApiResponse(responseCode = "200", description = "The secret and its otpauth address.")
    @ApiResponse(responseCode = "409", description = "No sign-in waits for a second factor to be set up.")
    @ApiResponse(responseCode = "410", description = "The step is over; sign in with the password again.")
    @PostMapping(path = "/setup/totp")
    public SecondFactorViews.TotpSetup setUpTotp(@NotNull final HttpServletRequest request) {
        return this.steps.setUpTotp(request);
    }

    /**
     * Confirms the authenticator app set up while signing in.
     *
     * @param body     a code of the new app
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so a fresh cookie is sent
     * @return the signed-in user and the new recovery codes
     */
    @NotNull
    @Operation(summary = "Confirms an authenticator app set up while signing in", description = "Signs the browser "
            + "in and returns ten recovery codes, shown only this once.")
    @ApiResponse(responseCode = "200", description = "The signed-in user and the recovery codes.")
    @ApiResponse(responseCode = "409", description = "No setup was started.")
    @ApiResponse(responseCode = "410", description = "The step is over; sign in with the password again.")
    @ApiResponse(responseCode = "422", description = "The code is wrong; the setup stays open for another try.")
    @PostMapping(path = "/setup/totp/confirm", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SecondFactorViews.Enrolled confirmTotpSetup(@NotNull @RequestBody final SecondFactorViews.CodeEntry body,
                                                       @NotNull final HttpServletRequest request,
                                                       @NotNull final HttpServletResponse response,
                                                       @NotNull final CsrfToken csrf) {
        final SecondFactorViews.Enrolled enrolled = this.steps.confirmTotpSetup(body.code(), request, response);
        csrf.getToken();
        return enrolled;
    }

    /**
     * Starts adding a passkey while signing in.
     *
     * @param request the request
     * @return the creation options
     */
    @NotNull
    @Operation(summary = "Starts adding a passkey while signing in", description = "Returns "
            + "PublicKeyCredentialCreationOptions in their JSON form for navigator.credentials.create.")
    @ApiResponse(responseCode = "200", description = "The options.",
            content = @Content(schema = @Schema(type = "object")))
    @ApiResponse(responseCode = "409", description = "No sign-in waits for a second factor to be set up, or passkeys "
            + "are not available.")
    @ApiResponse(responseCode = "410", description = "The step is over; sign in with the password again.")
    @PostMapping(path = "/setup/passkey/options")
    public JsonNode setUpPasskeyOptions(@NotNull final HttpServletRequest request) {
        return this.steps.setUpPasskeyOptions(request);
    }

    /**
     * Adds a passkey while signing in.
     *
     * @param body     the label and the browser's answer
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so a fresh cookie is sent
     * @return the signed-in user and the new recovery codes
     */
    @NotNull
    @Operation(summary = "Adds a passkey while signing in", description = "The body is {\"label\": ..., "
            + "\"credential\": PublicKeyCredential.toJSON()}. Signs the browser in and returns ten recovery codes, "
            + "shown only this once.")
    @ApiResponse(responseCode = "200", description = "The signed-in user and the recovery codes.")
    @ApiResponse(responseCode = "409", description = "No passkey was started.")
    @ApiResponse(responseCode = "410", description = "The step is over; sign in with the password again.")
    @ApiResponse(responseCode = "422", description = "The answer is no passkey or could not be checked.")
    @PostMapping(path = "/setup/passkey", consumes = MediaType.APPLICATION_JSON_VALUE)
    public SecondFactorViews.Enrolled setUpPasskey(@NotNull @RequestBody final String body,
                                                   @NotNull final HttpServletRequest request,
                                                   @NotNull final HttpServletResponse response,
                                                   @NotNull final CsrfToken csrf) {
        final SecondFactorViews.Enrolled enrolled = this.steps.setUpPasskey(this.passkeys.read(body), request,
                response);
        csrf.getToken();
        return enrolled;
    }

    /**
     * Confirms the signed-in person with the password or an authenticator code.
     *
     * @param body     the proof
     * @param request  the request
     * @param response the response
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Confirms it is you", description = "Proves again that the person at the browser owns the "
            + "account, with the password or an authenticator code, before an action that changes how it signs in. "
            + "The proof counts for 10 minutes.")
    @ApiResponse(responseCode = "204", description = "Confirmed.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in, or the proof is wrong.")
    @ApiResponse(responseCode = "403", description = "The request uses an API token; confirm in the browser.")
    @ApiResponse(responseCode = "422", description = "Neither a password nor a code was sent.")
    @ApiResponse(responseCode = "429", description = "Too many wrong attempts recently; Retry-After says how many "
            + "seconds to wait.")
    @PostMapping(path = "/confirm", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> confirm(@NotNull @RequestBody final SecondFactorViews.IdentityProof body,
                                        @NotNull final HttpServletRequest request,
                                        @NotNull final HttpServletResponse response) {
        this.requireBrowser();
        this.steps.confirm(this.currentUser.require(), body.password(), body.code(), request, response);
        return ResponseEntity.noContent().build();
    }

    /**
     * Starts confirming the signed-in person with a passkey.
     *
     * @param request the request
     * @return the request options
     */
    @NotNull
    @Operation(summary = "Starts confirming it is you with a passkey", description = "Returns "
            + "PublicKeyCredentialRequestOptions in their JSON form, allowing only the account's passkeys.")
    @ApiResponse(responseCode = "200", description = "The options.",
            content = @Content(schema = @Schema(type = "object")))
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The request uses an API token; confirm in the browser.")
    @ApiResponse(responseCode = "409", description = "Passkeys are not available.")
    @PostMapping(path = "/confirm/passkey/options")
    public JsonNode confirmOptions(@NotNull final HttpServletRequest request) {
        this.requireBrowser();
        return this.steps.confirmOptions(this.currentUser.require(), request);
    }

    /**
     * Confirms the signed-in person with a passkey.
     *
     * @param body     the browser's answer
     * @param request  the request
     * @param response the response
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Confirms it is you with a passkey", description = "The body is PublicKeyCredential.toJSON() "
            + "from navigator.credentials.get. The proof counts for 10 minutes.")
    @ApiResponse(responseCode = "204", description = "Confirmed.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in, or the passkey is not one of the account's.")
    @ApiResponse(responseCode = "403", description = "The request uses an API token; confirm in the browser.")
    @ApiResponse(responseCode = "409", description = "No confirmation was started.")
    @PostMapping(path = "/confirm/passkey", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> confirmPasskey(@NotNull @RequestBody final String body,
                                               @NotNull final HttpServletRequest request,
                                               @NotNull final HttpServletResponse response) {
        this.requireBrowser();
        this.steps.confirmPasskey(this.currentUser.require(), this.passkeys.read(body), request, response);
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
            throw ApiException.forbidden("Confirm it is you in the browser; an API token cannot");
        }
    }
}
