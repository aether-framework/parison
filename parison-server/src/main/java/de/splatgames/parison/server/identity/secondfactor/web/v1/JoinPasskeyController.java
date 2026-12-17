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
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Accepts an invitation with a passkey, below {@code /api/v1/links/}.
 *
 * <p>The paths are public: the invitation's token in the body is the credential, as for the password. The token
 * never appears in a URL. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Links", description = "The pages invitation and reset links open.")
@RestController
@RequestMapping(path = "/api/v1/links/passkey", produces = MediaType.APPLICATION_JSON_VALUE)
public class JoinPasskeyController {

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
     * Creates the controller.
     *
     * @param steps    runs the ceremonies
     * @param passkeys reads WebAuthn JSON
     * @throws NullPointerException if an argument is {@code null}
     */
    public JoinPasskeyController(@NotNull final SignInSteps steps, @NotNull final Passkeys passkeys) {
        this.steps = Objects.requireNonNull(steps, "steps");
        this.passkeys = Objects.requireNonNull(passkeys, "passkeys");
    }

    /**
     * Starts adding a passkey to the invited account.
     *
     * @param body    {@code {"token": ...}}
     * @param request the request, whose session keeps the options
     * @return the creation options
     */
    @NotNull
    @Operation(summary = "Starts accepting an invitation with a passkey", description = "The body is "
            + "{\"token\": ...}. Returns PublicKeyCredentialCreationOptions in their JSON form for "
            + "navigator.credentials.create; the link stays unused.")
    @ApiResponse(responseCode = "200", description = "The options.",
            content = @Content(schema = @Schema(type = "object")))
    @ApiResponse(responseCode = "404", description = "The link is not known.")
    @ApiResponse(responseCode = "409", description = "The link is no invitation, or passkeys are not available.")
    @ApiResponse(responseCode = "410", description = "The link was used, canceled or expired; the answer says which.")
    @ApiResponse(responseCode = "429", description = "Too many unknown links were tried from this address.")
    @PostMapping(path = "/options", consumes = MediaType.APPLICATION_JSON_VALUE)
    public JsonNode options(@NotNull @RequestBody final String body, @NotNull final HttpServletRequest request) {
        return this.steps.joinOptions(token(this.passkeys.read(body)), request);
    }

    /**
     * Accepts the invitation with a passkey and signs the browser in.
     *
     * @param body     {@code {"token": ..., "label": ..., "credential": ...}}
     * @param request  the request
     * @param response the response
     * @param csrf     the CSRF token, loaded so a fresh cookie is sent
     * @return the signed-in user
     */
    @NotNull
    @Operation(summary = "Accepts an invitation with a passkey", description = "The body is {\"token\": ..., "
            + "\"label\": ..., \"credential\": PublicKeyCredential.toJSON()}. The link is used up, the account becomes "
            + "active, and the browser is signed in.")
    @ApiResponse(responseCode = "200", description = "The signed-in user.")
    @ApiResponse(responseCode = "404", description = "The link is not known.")
    @ApiResponse(responseCode = "409", description = "No passkey was started, or the link is no invitation.")
    @ApiResponse(responseCode = "410", description = "The link was used, canceled or expired; the answer says which.")
    @ApiResponse(responseCode = "422", description = "The answer is no passkey or could not be checked.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountViews.User join(@NotNull @RequestBody final String body,
                                  @NotNull final HttpServletRequest request,
                                  @NotNull final HttpServletResponse response,
                                  @NotNull final CsrfToken csrf) {
        final JsonNode tree = this.passkeys.read(body);
        final AccountViews.User user = this.steps.join(token(tree), tree, request, response);
        csrf.getToken();
        return user;
    }

    /**
     * Reads the token of a body.
     *
     * @param body the body
     * @return the token
     * @throws ApiException with status 422 if there is none
     */
    @NotNull
    private static String token(@NotNull final JsonNode body) {
        final JsonNode token = body.path("token");
        if (!token.isString() || token.stringValue().isBlank()) {
            throw ApiException.invalid("The link's token is missing");
        }
        return token.stringValue();
    }
}
