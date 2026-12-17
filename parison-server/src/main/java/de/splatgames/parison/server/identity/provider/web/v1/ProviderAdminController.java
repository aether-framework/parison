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

package de.splatgames.parison.server.identity.provider.web.v1;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.provider.dto.ProviderViews;
import de.splatgames.parison.server.identity.provider.service.ProviderTests;
import de.splatgames.parison.server.identity.provider.service.Providers;
import de.splatgames.parison.server.identity.provider.service.signin.ProviderSignIn;
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets server administrators set up sign-in providers at {@code /api/v1/server/sign-in}.
 *
 * <p>Every endpoint needs an active administrator. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Providers
 */
@Tag(name = "Sign-in providers")
@RestController
@RequestMapping(path = "/api/v1/server/sign-in", produces = MediaType.APPLICATION_JSON_VALUE)
public class ProviderAdminController {

    /**
     * Sets up and changes providers.
     */
    @NotNull
    private final Providers providers;

    /**
     * Runs test sign-ins.
     */
    @NotNull
    private final ProviderSignIn signIn;

    /**
     * Keeps the results of test sign-ins.
     */
    @NotNull
    private final ProviderTests tests;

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
     * @param providers   sets up and changes providers
     * @param signIn      runs test sign-ins
     * @param tests       keeps the results of test sign-ins
     * @param currentUser returns the account of the current request
     * @param factors     asks for a fresh proof before sensitive changes
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProviderAdminController(@NotNull final Providers providers,
                                   @NotNull final ProviderSignIn signIn,
                                   @NotNull final ProviderTests tests,
                                   @NotNull final CurrentUser currentUser,
                                   @NotNull final SecondFactors factors) {
        this.providers = Objects.requireNonNull(providers, "providers");
        this.signIn = Objects.requireNonNull(signIn, "signIn");
        this.tests = Objects.requireNonNull(tests, "tests");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.factors = Objects.requireNonNull(factors, "factors");
    }

    /**
     * Returns every provider.
     *
     * @return the providers
     */
    @NotNull
    @Operation(summary = "Lists the sign-in providers", description = "Ordered by button text. Client secrets are "
            + "never returned.")
    @ApiResponse(responseCode = "200", description = "The providers.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @GetMapping("/providers")
    public List<ProviderViews.Provider> list() {
        return this.providers.list(this.currentUser.require());
    }

    /**
     * Returns the addresses to paste into a provider before it is set up.
     *
     * @param key  the key it will have
     * @param type its type
     * @return the addresses
     */
    @NotNull
    @Operation(summary = "Tells the addresses to paste into a provider", description = "The redirect address, the "
            + "back-channel logout address and the sign-out return address a provider with this key will have. "
            + "Absent while the server's public address is not set.")
    @ApiResponse(responseCode = "200", description = "The addresses.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @ApiResponse(responseCode = "422", description = "The key or the type is invalid.")
    @GetMapping("/addresses")
    public ProviderViews.Addresses addresses(@Parameter(description = "The key the provider will have.")
                                             @Nullable @RequestParam(name = "key", required = false) final String key,
                                             @Parameter(description = "OIDC, ENTRA or DISCORD.")
                                             @Nullable @RequestParam(name = "type", required = false)
                                             final String type) {
        return this.providers.addresses(this.currentUser.require(), key, type);
    }

    /**
     * Returns one provider.
     *
     * @param key the provider key
     * @return the provider
     */
    @NotNull
    @Operation(summary = "Returns a sign-in provider")
    @ApiResponse(responseCode = "200", description = "The provider.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @ApiResponse(responseCode = "404", description = "There is no such provider.")
    @GetMapping("/providers/{key}")
    public ProviderViews.Provider get(@Parameter(description = "The provider key.") @NotNull @PathVariable("key")
                                      final String key) {
        return this.providers.get(this.currentUser.require(), key);
    }

    /**
     * Sets up a provider.
     *
     * @param body what to set up
     * @return the provider, turned off
     */
    @NotNull
    @Operation(summary = "Sets up a sign-in provider", description = "The provider starts turned off and admits "
            + "only people who already have an account. For OpenID Connect the discovery document is read now, so "
            + "a wrong issuer fails here. The client secret is sealed with the server's secret key.")
    @ApiResponse(responseCode = "201", description = "The provider.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator, the request carries an API "
            + "token, or the administrator has to confirm who they are first (urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "409", description = "The key is taken.")
    @ApiResponse(responseCode = "422", description = "A value breaks a rule, or the discovery document cannot be "
            + "read or names another issuer.")
    @PostMapping(path = "/providers", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public ProviderViews.Provider create(@NotNull @RequestBody final ProviderViews.CreateProvider body) {
        this.factors.requireSensitiveAdministration();
        return this.providers.create(this.currentUser.require(), body);
    }

    /**
     * Changes a provider.
     *
     * @param key  the provider key
     * @param body the change
     * @return the provider after the change
     */
    @NotNull
    @Operation(summary = "Changes a sign-in provider", description = "Absent values stay as they are. Letting "
            + "people create their own account needs a condition (an email domain, a group, a Discord server, or "
            + "Entra ID's tenants). An administrator group makes everyone the provider puts in it a server "
            + "administrator.")
    @ApiResponse(responseCode = "200", description = "The provider after the change.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator, the request carries an API "
            + "token, or the administrator has to confirm who they are first (urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "404", description = "There is no such provider.")
    @ApiResponse(responseCode = "409", description = "Someone changed the provider meanwhile.")
    @ApiResponse(responseCode = "422", description = "A value breaks a rule.")
    @PatchMapping(path = "/providers/{key}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProviderViews.Provider change(@Parameter(description = "The provider key.") @NotNull @PathVariable("key")
                                         final String key,
                                         @NotNull @RequestBody final ProviderViews.ChangeProvider body) {
        this.factors.requireSensitiveAdministration();
        return this.providers.change(this.currentUser.require(), key, body);
    }

    /**
     * Removes a provider.
     *
     * @param key the provider key
     * @return an empty answer
     */
    @NotNull
    @Operation(summary = "Removes a sign-in provider", description = "Disconnects every account connected through "
            + "it and removes its group mappings. Refused while someone signs in with it alone; turn it off "
            + "instead.")
    @ApiResponse(responseCode = "204", description = "The provider is removed.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator, the request carries an API "
            + "token, or the administrator has to confirm who they are first (urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "404", description = "There is no such provider.")
    @ApiResponse(responseCode = "409", description = "Someone signs in with it alone.")
    @DeleteMapping("/providers/{key}")
    public ResponseEntity<Void> delete(@Parameter(description = "The provider key.") @NotNull @PathVariable("key")
                                       final String key) {
        this.factors.requireSensitiveAdministration();
        this.providers.delete(this.currentUser.require(), key);
        return ResponseEntity.noContent().build();
    }

    /**
     * Starts a test sign-in.
     *
     * @param key      the provider key
     * @param request  the request, whose session keeps the sign-in
     * @param response the response
     * @return where to send the browser
     */
    @NotNull
    @Operation(summary = "Starts a test sign-in", description = "Works whether the provider is turned on or not. "
            + "The administrator signs in at the provider; nothing is signed in or connected. The browser comes "
            + "back to /server/sign-in?provider={key}&test=done, and the result is read with GET. The result "
            + "replaces the provider's earlier one.")
    @ApiResponse(responseCode = "200", description = "Where to send the browser.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator, the request carries an API "
            + "token, or the administrator has to confirm who they are first (urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "404", description = "There is no such provider.")
    @PostMapping("/providers/{key}/test")
    public ProviderViews.Started startTest(@Parameter(description = "The provider key.") @NotNull @PathVariable("key")
                                           final String key,
                                           @NotNull final HttpServletRequest request,
                                           @NotNull final HttpServletResponse response) {
        this.providers.get(this.currentUser.require(), key);
        this.factors.requireSensitiveAdministration();
        return new ProviderViews.Started(this.signIn.start(key, ProviderSignIn.Intent.TEST, this.currentUser.require(),
                null, null, request, response).toString());
    }

    /**
     * Returns the result of the provider's last test sign-in.
     *
     * @param key the provider key
     * @return the result
     * @throws ApiException with status 403 if the user is no administrator, 404 if there is no such provider or it
     *                      was never tested
     */
    @NotNull
    @Operation(summary = "Returns the result of the last test sign-in", description = "What the provider said in "
            + "the last test sign-in of any administrator, with who tested and when, the address, whether it is "
            + "verified, the groups, and what a real sign-in would do. Kept until the next test or until the "
            + "provider is removed. Never a token.")
    @ApiResponse(responseCode = "200", description = "The result.")
    @ApiResponse(responseCode = "403", description = "The user is no administrator.")
    @ApiResponse(responseCode = "404", description = "There is no such provider, or it was never tested.")
    @GetMapping("/providers/{key}/test")
    public ProviderViews.TestResult test(@Parameter(description = "The provider key.") @NotNull @PathVariable("key")
                                         final String key) {
        this.providers.get(this.currentUser.require(), key);
        return this.tests.last(key)
                .orElseThrow(() -> ApiException.notFound("Nobody has tested " + key + " yet"));
    }
}
