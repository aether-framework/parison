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
import de.splatgames.parison.server.identity.provider.service.signin.OwnIdentities;
import de.splatgames.parison.server.identity.provider.service.signin.ProviderSignIn;
import de.splatgames.parison.server.identity.provider.service.signin.ReturnPath;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The signed-in person's connected provider accounts, at {@code /api/v1/me/identities}.
 *
 * <p>Connecting and confirming are browser navigations started here: the answer names the provider's address, the
 * page goes there, and the provider sends the browser back to {@code /account}. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OwnIdentities
 */
@Tag(name = "Sign-in providers")
@RestController
@RequestMapping(path = "/api/v1/me/identities", produces = MediaType.APPLICATION_JSON_VALUE)
public class OwnIdentityController {

    /**
     * Lists and disconnects the accounts.
     */
    @NotNull
    private final OwnIdentities identities;

    /**
     * Starts the sign-ins at providers.
     */
    @NotNull
    private final ProviderSignIn signIn;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param identities  lists and disconnects the accounts
     * @param signIn      starts the sign-ins at providers
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public OwnIdentityController(@NotNull final OwnIdentities identities,
                                 @NotNull final ProviderSignIn signIn,
                                 @NotNull final CurrentUser currentUser) {
        this.identities = Objects.requireNonNull(identities, "identities");
        this.signIn = Objects.requireNonNull(signIn, "signIn");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Returns the connected accounts and the providers that may still be connected.
     *
     * @return the accounts and providers
     */
    @NotNull
    @Operation(summary = "Lists the connected provider accounts", description = "With the turned-on providers not "
            + "connected yet. A connected account that is the only way to sign in says so (onlyWay).")
    @ApiResponse(responseCode = "200", description = "The accounts and providers.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @GetMapping
    public ProviderViews.Identities list() {
        return this.identities.list(this.currentUser.require());
    }

    /**
     * Starts connecting a provider account.
     *
     * @param body     the provider and the page to come back to
     * @param request  the request, whose session keeps the sign-in
     * @param response the response
     * @return where to send the browser
     */
    @NotNull
    @Operation(summary = "Starts connecting a provider account", description = "Needs a factor proven in the last "
            + "10 minutes. The browser signs in at the provider and comes back to the return path (/account when "
            + "absent) with connected={key} added, or with provider={key}&problem={reason} if the account cannot be "
            + "connected (taken, already, not-allowed).")
    @ApiResponse(responseCode = "200", description = "Where to send the browser.")
    @ApiResponse(responseCode = "403", description = "Confirm it is you first (urn:parison:problem:confirm-identity), "
            + "or the request uses an API token.")
    @ApiResponse(responseCode = "404", description = "There is no such provider.")
    @ApiResponse(responseCode = "409", description = "The provider is turned off, or an account of it is connected "
            + "already.")
    @ApiResponse(responseCode = "422", description = "No provider is named, or the return path is not a page of this "
            + "server.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ProviderViews.Started connect(@NotNull @RequestBody final ProviderViews.Choice body,
                                         @NotNull final HttpServletRequest request,
                                         @NotNull final HttpServletResponse response) {
        this.requireBrowser();
        if (body.provider() == null) {
            throw ApiException.invalid("Name the provider to connect");
        }
        final String returnTo = ReturnPath.checked(body.returnTo());
        this.identities.requireConnectable(this.currentUser.require(), body.provider());
        return new ProviderViews.Started(this.signIn.start(body.provider(), ProviderSignIn.Intent.CONNECT,
                this.currentUser.require(), null, returnTo, request, response).toString());
    }

    /**
     * Starts confirming it is the person by signing in at a provider again.
     *
     * @param key      the provider key
     * @param body     the page to come back to, or {@code null}
     * @param request  the request, whose session keeps the sign-in
     * @param response the response
     * @return where to send the browser
     */
    @NotNull
    @Operation(summary = "Confirms it is you through a provider", description = "For people who sign in through a "
            + "provider: the provider is asked to ask for the credentials again. The browser comes back to the "
            + "return path (/account when absent) with confirmed={key} added, so the page can retry what asked for "
            + "the confirmation; for the next 10 minutes it may change how the account signs in. The body is "
            + "optional.")
    @ApiResponse(responseCode = "200", description = "Where to send the browser.")
    @ApiResponse(responseCode = "403", description = "The request uses an API token.")
    @ApiResponse(responseCode = "404", description = "No account of the provider is connected.")
    @ApiResponse(responseCode = "409", description = "The provider is turned off.")
    @ApiResponse(responseCode = "422", description = "The return path is not a page of this server.")
    @PostMapping("/{key}/confirm")
    public ProviderViews.Started confirm(@Parameter(description = "The provider key.") @NotNull @PathVariable("key")
                                         final String key,
                                         @Nullable @RequestBody(required = false) final ProviderViews.Return body,
                                         @NotNull final HttpServletRequest request,
                                         @NotNull final HttpServletResponse response) {
        this.requireBrowser();
        final String returnTo = ReturnPath.checked(body == null ? null : body.returnTo());
        this.identities.requireConfirmable(this.currentUser.require(), key);
        return new ProviderViews.Started(this.signIn.start(key, ProviderSignIn.Intent.CONFIRM,
                this.currentUser.require(), null, returnTo, request, response).toString());
    }

    /**
     * Disconnects a provider account.
     *
     * @param key the provider key
     * @return an empty answer
     */
    @NotNull
    @Operation(summary = "Disconnects a provider account", description = "Needs a factor proven in the last 10 "
            + "minutes. Refused while it is the only way to sign in.")
    @ApiResponse(responseCode = "204", description = "The account is disconnected.")
    @ApiResponse(responseCode = "403", description = "Confirm it is you first (urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "404", description = "No account of the provider is connected.")
    @ApiResponse(responseCode = "409", description = "It is the only way to sign in.")
    @DeleteMapping("/{key}")
    public ResponseEntity<Void> disconnect(@Parameter(description = "The provider key.") @NotNull @PathVariable("key")
                                           final String key) {
        this.identities.disconnect(this.currentUser.require(), key);
        return ResponseEntity.noContent().build();
    }

    /**
     * Refuses requests with an API token: a provider sign-in is for a browser.
     *
     * @throws ApiException with status 403 for a request with an API token
     */
    private void requireBrowser() {
        if (this.currentUser.viaApiToken()) {
            throw ApiException.forbidden("Connecting a provider happens in the browser, not with an API token");
        }
    }
}
