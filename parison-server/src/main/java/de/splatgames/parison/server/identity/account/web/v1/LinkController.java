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
import de.splatgames.parison.server.identity.account.service.signin.OneTimeLinks;
import de.splatgames.parison.server.identity.account.service.signin.PasswordResets;
import de.splatgames.parison.server.identity.account.service.signin.SignInMethods;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Opens one-time links at {@code /api/v1/links}: the page an invitation or reset link opens asks here what the link
 * is for, and redeems it.
 *
 * <p>Nobody is signed in when these are called, so they are open to everyone; the link's token is the credential.
 * The token travels in the request body, never in a URL the server sees, so it does not reach an access log. Unknown
 * tokens count against the address in the sign-in throttle. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OneTimeLinks
 */
@Tag(name = "Links", description = "Invitation and password reset links.")
@RestController
@RequestMapping(path = "/api/v1/links", produces = MediaType.APPLICATION_JSON_VALUE)
public class LinkController {

    /**
     * Inspects and redeems the links.
     */
    @NotNull
    private final OneTimeLinks links;

    /**
     * Names the ways to sign in an invitation offers.
     */
    @NotNull
    private final SignInMethods methods;

    /**
     * Emails reset links asked for on the sign-in page.
     */
    @NotNull
    private final PasswordResets resets;

    /**
     * Creates the controller.
     *
     * @param links   inspects and redeems the links
     * @param methods names the ways to sign in an invitation offers
     * @param resets  emails reset links asked for on the sign-in page
     * @throws NullPointerException if an argument is {@code null}
     */
    public LinkController(@NotNull final OneTimeLinks links,
                          @NotNull final SignInMethods methods,
                          @NotNull final PasswordResets resets) {
        this.links = Objects.requireNonNull(links, "links");
        this.methods = Objects.requireNonNull(methods, "methods");
        this.resets = Objects.requireNonNull(resets, "resets");
    }

    /**
     * Tells what a link is for and whom it leads to, without using it.
     *
     * @param body    the token
     * @param request the request, for its address
     * @return what the link is for
     */
    @NotNull
    @Operation(summary = "Tells what a link is for", description = "For the page an invitation or reset link opens: "
            + "the purpose, the account it leads into, who created it and until when it works. The link stays "
            + "unused.")
    @ApiResponse(responseCode = "200", description = "The link works.")
    @ApiResponse(responseCode = "404", description = "No link has this token.")
    @ApiResponse(responseCode = "410", description = "The link was used, replaced, taken back or has expired, or its "
            + "account is disabled; the detail says which and what to do.")
    @ApiResponse(responseCode = "429", description = "Too many unknown links were tried from this address.")
    @PostMapping(path = "/lookup", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountViews.PendingLink lookup(@NotNull @RequestBody final AccountViews.LinkToken body,
                                           @NotNull final HttpServletRequest request) {
        return AccountMapper.pending(this.links.inspect(requireToken(body.token()), request.getRemoteAddr()),
                this.methods.offered());
    }

    /**
     * Redeems a link by choosing a password.
     *
     * @param body    the token, the password and whether to revoke the API tokens
     * @param request the request, for its address
     * @return the account, active; sign in with the new password next
     */
    @NotNull
    @Operation(summary = "Chooses a password with a link", description = "Accepts an invitation or completes a "
            + "reset: sets the password, makes an invited account active, ends every session of the account and "
            + "uses the link up. A second factor stays as it is. Sign in at /api/v1/session afterwards.")
    @ApiResponse(responseCode = "200", description = "The account, active.")
    @ApiResponse(responseCode = "404", description = "No link has this token.")
    @ApiResponse(responseCode = "410", description = "The link no longer works; the detail says why.")
    @ApiResponse(responseCode = "422", description = "The password breaks a rule; the link stays unused.")
    @ApiResponse(responseCode = "429", description = "Too many unknown links were tried from this address.")
    @PostMapping(path = "/password", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountViews.User redeemWithPassword(@NotNull @RequestBody final AccountViews.RedeemWithPassword body,
                                                @NotNull final HttpServletRequest request) {
        return AccountMapper.user(this.links.redeemWithPassword(requireToken(body.token()), request.getRemoteAddr(),
                body.password(), Boolean.TRUE.equals(body.revokeTokens())));
    }

    /**
     * Emails a reset link to the account with a login name or address, if there is one.
     *
     * @param body    the login name or address and the email's language
     * @param request the request, for its network address
     * @return 202 always, whether or not the account exists
     */
    @NotNull
    @Operation(summary = "Asks for a reset link by email", description = "For the sign-in page's \"Forgot your "
            + "password?\". If an active account has this login name or email address, and an email address, a "
            + "reset link (valid 1 hour) is emailed to it, at most once every 5 minutes. The answer is the same "
            + "whether or not such an account exists, and comes before the email is sent, so it tells nothing about "
            + "the account. Without an email server, people ask an administrator for a reset link instead.")
    @ApiResponse(responseCode = "202", description = "Accepted; if the account exists and has an address, the email "
            + "is on its way.")
    @ApiResponse(responseCode = "409", description = "The server sends no email, or does not know its public "
            + "address; ask an administrator for a reset link.")
    @ApiResponse(responseCode = "422", description = "The login name or address is missing.")
    @ApiResponse(responseCode = "429", description = "Too many failed attempts came from this address recently.")
    @PostMapping(path = "/forgot", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> forgot(@NotNull @RequestBody final AccountViews.ForgotPassword body,
                                       @NotNull final HttpServletRequest request) {
        this.resets.request(body.login(), body.language(), request.getRemoteAddr());
        return ResponseEntity.accepted().build();
    }

    /**
     * Checks that a request names a token.
     *
     * @param token the token, or {@code null}
     * @return the token
     * @throws ApiException with status 422 if it is missing or empty
     */
    @NotNull
    private static String requireToken(@Nullable final String token) {
        if (token == null || token.isBlank()) {
            throw ApiException.invalid("The link's token is missing");
        }
        return token.strip();
    }
}
