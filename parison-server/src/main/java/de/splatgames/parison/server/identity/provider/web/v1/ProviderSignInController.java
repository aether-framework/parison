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
import de.splatgames.parison.server.identity.account.service.signin.LinkPurpose;
import de.splatgames.parison.server.identity.account.service.signin.OneTimeLinks;
import de.splatgames.parison.server.identity.provider.dto.ProviderViews;
import de.splatgames.parison.server.identity.provider.service.signin.ProviderLogout;
import de.splatgames.parison.server.identity.provider.service.signin.ProviderSignIn;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Signs browsers in through providers, accepts invitations with a provider, and takes providers' back-channel
 * logouts.
 *
 * <p>The sign-in endpoints are browser navigations, not API calls: they answer with redirects, to the provider and
 * back to a page of the shell, never with an error page. Nobody is signed in when they are used, so they are open to
 * everyone; the kept state of the sign-in in the browser's session is what makes an answer acceptable. The
 * back-channel logout is called by the provider itself, without a browser, a session or a CSRF token; the signed
 * logout token is its credential. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProviderSignIn
 */
@Tag(name = "Sign-in providers", description = "Signing in through Keycloak, Authentik, Entra ID, Discord and other "
        + "providers.")
@RestController
public class ProviderSignInController {

    /**
     * Runs the sign-ins.
     */
    @NotNull
    private final ProviderSignIn signIn;

    /**
     * Ends sign-ins on a provider's request.
     */
    @NotNull
    private final ProviderLogout logout;

    /**
     * Checks invitations.
     */
    @NotNull
    private final OneTimeLinks links;

    /**
     * Creates the controller.
     *
     * @param signIn runs the sign-ins
     * @param logout ends sign-ins on a provider's request
     * @param links  checks invitations
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProviderSignInController(@NotNull final ProviderSignIn signIn,
                                    @NotNull final ProviderLogout logout,
                                    @NotNull final OneTimeLinks links) {
        this.signIn = Objects.requireNonNull(signIn, "signIn");
        this.logout = Objects.requireNonNull(logout, "logout");
        this.links = Objects.requireNonNull(links, "links");
    }

    /**
     * Starts signing in with a provider.
     *
     * @param key      the provider key
     * @param next     an agent's sign-in to continue after signing in, or {@code null}; anything else is ignored
     * @param request  the request, whose session keeps the sign-in
     * @param response the response
     * @return a redirect to the provider, or to the sign-in page with the reason it cannot start
     */
    @NotNull
    @Operation(summary = "Starts signing in with a provider", description = "A browser navigation from the sign-in "
            + "page's button. Answers 302 to the provider's sign-in, with state, PKCE and (for OpenID Connect) a "
            + "nonce kept for the browser (in its session, or without one under a short-lived cookie, so the "
            + "button stores nothing for anonymous browsers). When the provider is unknown or turned off, answers "
            + "302 to /login?provider={key}&problem=provider-off instead, and to ...&problem=no-address while the "
            + "server's public address is not set.")
    @ApiResponse(responseCode = "302", description = "To the provider, or back to the sign-in page.")
    @GetMapping(ProviderSignIn.BASE + "/{key}")
    public ResponseEntity<Void> start(@Parameter(description = "The provider key.") @NotNull @PathVariable("key")
                                      final String key,
                                      @Parameter(description = "An agent's sign-in (/oauth2/authorize?...) to "
                                              + "continue after signing in; anything else is ignored.")
                                      @Nullable @RequestParam(name = "next", required = false) final String next,
                                      @NotNull final HttpServletRequest request,
                                      @NotNull final HttpServletResponse response) {
        if (!this.signIn.addressSet()) {
            return redirect(URI.create("/login?provider=" + URLEncoder.encode(key, StandardCharsets.UTF_8)
                    + "&problem=no-address"));
        }
        try {
            return redirect(this.signIn.start(key, ProviderSignIn.Intent.SIGN_IN, null, null, next, request,
                    response));
        } catch (final ApiException refused) {
            return redirect(URI.create("/login?provider=" + URLEncoder.encode(key, StandardCharsets.UTF_8)
                    + "&problem=provider-off"));
        }
    }

    /**
     * Takes a provider's answer.
     *
     * @param key      the provider key
     * @param request  the request with the answer
     * @param response the response, which receives the session cookie of a sign-in
     * @return a redirect to the page of the shell the sign-in leads to
     */
    @NotNull
    @Operation(summary = "Takes a provider's answer", description = "The redirect address to paste into the "
            + "provider. Checks the answer against the sign-in kept in the browser's session (state, provider, "
            + "issuer), exchanges the code with the PKCE verifier and checks the ID token (signature, issuer, "
            + "audience, expiry, nonce). Answers 302 to the page the sign-in leads to: / after signing in or "
            + "accepting an invitation (where the second step waits when the provider checks no second factor "
            + "itself and the person has one or the server requires one), the return path (or /account) after "
            + "connecting or confirming, /server/sign-in after a test. A refused sign-in adds "
            + "provider={key}&problem={reason}; the reasons are unknown, link-existing, not-allowed, disabled, "
            + "removed, taken, already, mismatch, failed, canceled, expired, provider-off, link, second-factor "
            + "(the provider is set to check a second factor and its ID token shows none) and not-fresh (a "
            + "confirmation the provider did not make the person sign in again for).")
    @ApiResponse(responseCode = "302", description = "To a page of the shell.")
    @GetMapping(ProviderSignIn.BASE + "/{key}/callback")
    public ResponseEntity<Void> callback(@Parameter(description = "The provider key.") @NotNull @PathVariable("key")
                                         final String key,
                                         @NotNull final HttpServletRequest request,
                                         @NotNull final HttpServletResponse response) {
        return redirect(URI.create(this.signIn.finish(key, request, response)));
    }

    /**
     * Ends the sign-ins a provider's logout token names.
     *
     * @param key         the provider key
     * @param logoutToken the signed logout token
     * @param request     the request, for its network address
     * @return an empty answer
     */
    @NotNull
    @Operation(summary = "Takes a provider's back-channel logout", description = "OpenID Connect Back-Channel "
            + "Logout: the provider posts a signed logout token (form field logout_token) when a person's session "
            + "there ends. Every Parison session that signed in through that provider session (sid), or of that "
            + "person (sub) when the token names no session, ends. Needs no session and no CSRF token. A token is "
            + "accepted once. Turned-off providers and Discord take none.")
    @ApiResponse(responseCode = "200", description = "The named sessions are ended; also when there were none.")
    @ApiResponse(responseCode = "400", description = "No such provider that takes logouts, no token, or the token "
            + "does not check out or was used already.")
    @ApiResponse(responseCode = "429", description = "Too many tokens from this address did not check out.")
    @PostMapping(path = ProviderSignIn.BASE + "/{key}/back-channel-logout",
            consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE)
    public ResponseEntity<Void> backChannelLogout(@Parameter(description = "The provider key.") @NotNull
                                                  @PathVariable("key") final String key,
                                                  @Parameter(description = "The signed logout token.") @Nullable
                                                  @RequestParam(name = "logout_token", required = false)
                                                  final String logoutToken,
                                                  @NotNull final HttpServletRequest request) {
        this.logout.backChannel(key, logoutToken, request.getRemoteAddr());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).build();
    }

    /**
     * Returns, once, the verified address of this browser's sign-in that was refused because an account here has it.
     *
     * @param key     the provider key
     * @param request the request, whose session holds the address
     * @return the address
     * @throws ApiException with status 404 if this browser has none for the provider
     */
    @NotNull
    @Operation(summary = "Names the address of a refused sign-in", description = "After a sign-in came back with "
            + "problem=link-existing: the verified address the provider sent for the person in this browser, which "
            + "an account here already has, so the person knows which account to sign in to. Only the browser that "
            + "signed in at the provider can read it, and only once.")
    @ApiResponse(responseCode = "200", description = "The address.")
    @ApiResponse(responseCode = "404", description = "This browser has no such address for the provider.")
    @GetMapping(path = ProviderSignIn.BASE + "/{key}/matched", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<ProviderViews.MatchedAddress> matched(@Parameter(description = "The provider key.")
                                                                @NotNull @PathVariable("key") final String key,
                                                                @NotNull final HttpServletRequest request) {
        final String email = this.signIn.matched(key, request)
                .orElseThrow(() -> ApiException.notFound("This browser has no refused sign-in with " + key));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new ProviderViews.MatchedAddress(email));
    }

    /**
     * Starts accepting an invitation by signing in with a provider.
     *
     * @param body     the invitation's token and the provider
     * @param request  the request, whose session keeps the sign-in
     * @param response the response
     * @param csrf     the CSRF token, loaded so its cookie stays fresh
     * @return where to send the browser
     */
    @NotNull
    @Operation(summary = "Accepts an invitation with a provider", description = "Checks the invitation and returns "
            + "the provider's sign-in address; the page navigates there. When the person comes back, their "
            + "provider account is connected to the invited account, the invitation is used, and the browser is "
            + "signed in. The token travels in the body, never in an address.")
    @ApiResponse(responseCode = "200", description = "Where to send the browser.")
    @ApiResponse(responseCode = "404", description = "No link has the token, or there is no such provider.")
    @ApiResponse(responseCode = "409", description = "The link is no invitation, the provider is turned off, or "
            + "the server's public address is not set.")
    @ApiResponse(responseCode = "410", description = "The invitation was used, canceled or has expired.")
    @PostMapping(path = "/api/v1/links/provider", consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ProviderViews.Started join(@NotNull @RequestBody final ProviderViews.Join body,
                                      @NotNull final HttpServletRequest request,
                                      @NotNull final HttpServletResponse response,
                                      @NotNull final CsrfToken csrf) {
        csrf.getToken();
        if (body.token() == null || body.token().isBlank() || body.provider() == null) {
            throw ApiException.invalid("Send the invitation's token and the provider");
        }
        if (this.links.inspect(body.token(), request.getRemoteAddr()).purpose() != LinkPurpose.INVITE) {
            throw ApiException.conflict("A provider is chosen on an invitation; this link is for a new password");
        }
        return new ProviderViews.Started(this.signIn.start(body.provider(), ProviderSignIn.Intent.JOIN, null,
                body.token(), null, request, response).toString());
    }

    /**
     * Builds a redirect.
     *
     * @param location where to
     * @return the answer
     */
    @NotNull
    private static ResponseEntity<Void> redirect(@NotNull final URI location) {
        return ResponseEntity.status(HttpStatus.FOUND).location(location).cacheControl(CacheControl.noStore())
                .build();
    }
}
