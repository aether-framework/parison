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

import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.service.AccountMapper;
import de.splatgames.parison.server.identity.account.service.AccountService;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.account.service.signin.OwnSessions;
import de.splatgames.parison.server.identity.account.service.signin.TokenService;
import de.splatgames.parison.server.identity.secondfactor.service.SecondFactors;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Lets users change their email address and password, see and end their sessions, and manage their API tokens at
 * {@code /api/v1/me}.
 *
 * <p>The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Me", description = "The own email address, password, sessions and API tokens.")
@RestController
@RequestMapping(path = "/api/v1/me", produces = MediaType.APPLICATION_JSON_VALUE)
public class MeController {

    /**
     * Applies the account rules.
     */
    @NotNull
    private final AccountService accounts;

    /**
     * Manages tokens.
     */
    @NotNull
    private final TokenService tokens;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Lists and ends the person's sessions.
     */
    @NotNull
    private final OwnSessions sessions;

    /**
     * Asks for a fresh proof before sensitive changes.
     */
    @NotNull
    private final SecondFactors factors;

    /**
     * Creates the controller.
     *
     * @param accounts    applies the account rules
     * @param tokens      manages tokens
     * @param currentUser returns the account of the current request
     * @param sessions    lists and ends the person's sessions
     * @param factors     asks for a fresh proof before sensitive changes
     * @throws NullPointerException if an argument is {@code null}
     */
    public MeController(@NotNull final AccountService accounts,
                        @NotNull final TokenService tokens,
                        @NotNull final CurrentUser currentUser,
                        @NotNull final OwnSessions sessions,
                        @NotNull final SecondFactors factors) {
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.factors = Objects.requireNonNull(factors, "factors");
    }

    /**
     * Changes the own password.
     *
     * @param body    the current and the new password, and whether to revoke the API tokens
     * @param request the request, whose session stays signed in
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Changes the own password", description = "Needs the current password. Every other "
            + "session of the account ends; the session that asks stays signed in (a request with an API token "
            + "ends every session). With revokeTokens, every personal API token is revoked as well.")
    @ApiResponse(responseCode = "204", description = "The password is changed.")
    @ApiResponse(responseCode = "422", description = "The current password is wrong or the new one breaks a rule.")
    @ApiResponse(responseCode = "429", description = "Too many wrong current passwords recently; Retry-After says "
            + "how many seconds to wait.")
    @PutMapping(path = "/password", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Void> changePassword(@NotNull @RequestBody final AccountViews.ChangePassword body,
                                               @NotNull final HttpServletRequest request) {
        final HttpSession session = this.currentUser.viaApiToken() ? null : request.getSession(false);
        this.accounts.changePassword(this.currentUser.require(), body.currentPassword(), body.newPassword(),
                session == null ? null : session.getId(), Boolean.TRUE.equals(body.revokeTokens()),
                request.getRemoteAddr());
        return ResponseEntity.noContent().build();
    }

    /**
     * Lists the own API tokens.
     *
     * @return the tokens without their text, oldest first
     */
    @NotNull
    @Operation(summary = "Lists the own API tokens")
    @ApiResponse(responseCode = "200", description = "The tokens, without their text.")
    @GetMapping("/tokens")
    public List<AccountViews.Token> tokens() {
        return this.tokens.list(this.currentUser.require()).stream().map(AccountMapper::token).toList();
    }

    /**
     * Creates an API token.
     *
     * @param body the name of the token
     * @return the token with its text, shown only this once
     */
    @NotNull
    @Operation(summary = "Creates an API token", description = "Returns the token text once; send it as "
            + "Authorization: Bearer <text>. It acts with the rights of the user.")
    @ApiResponse(responseCode = "201", description = "The token with its text.")
    @ApiResponse(responseCode = "403", description = "The request carries an API token, or the person has to "
            + "confirm who they are first (urn:parison:problem:confirm-identity).")
    @ApiResponse(responseCode = "422", description = "The name is missing or breaks a rule.")
    @PostMapping(path = "/tokens", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.CREATED)
    public AccountViews.CreatedToken createToken(@NotNull @RequestBody final AccountViews.CreateToken body) {
        this.currentUser.require();
        this.factors.requireSensitive();
        final TokenService.CreatedToken created = this.tokens.create(this.currentUser.require(), body.name());
        return new AccountViews.CreatedToken(AccountMapper.token(created.token()), created.text());
    }

    /**
     * Revokes an API token.
     *
     * @param tokenId the token id
     * @return an empty response
     */
    @NotNull
    @Operation(summary = "Revokes an API token")
    @ApiResponse(responseCode = "204", description = "The token is revoked.")
    @ApiResponse(responseCode = "404", description = "The user has no such token.")
    @DeleteMapping("/tokens/{tokenId}")
    public ResponseEntity<Void> revokeToken(@Parameter(description = "The token id.") @NotNull @PathVariable("tokenId")
                                            final UUID tokenId) {
        this.tokens.revoke(this.currentUser.require(), tokenId);
        return ResponseEntity.noContent().build();
    }

    /**
     * Changes the own email address.
     *
     * @param body    the new address and the current password
     * @param request the request, for its network address
     * @return the account after the change
     */
    @NotNull
    @Operation(summary = "Changes the own email address", description = "Needs the current password, because reset "
            + "links go to this address. An empty or absent address removes it. One address belongs to one account.")
    @ApiResponse(responseCode = "200", description = "The account after the change.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "409", description = "Another account has the address.")
    @ApiResponse(responseCode = "422", description = "The current password is wrong or the address is invalid.")
    @ApiResponse(responseCode = "429", description = "Too many wrong current passwords recently; Retry-After says "
            + "how many seconds to wait.")
    @PutMapping(path = "/email", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AccountViews.User changeEmail(@NotNull @RequestBody final AccountViews.ChangeEmail body,
                                         @NotNull final HttpServletRequest request) {
        return AccountMapper.user(this.accounts.changeOwnEmail(this.currentUser.require(), body.email(),
                body.currentPassword(), request.getRemoteAddr()));
    }

    /**
     * Lists the own browser sessions.
     *
     * @param request the request, to recognize its own session
     * @return the sessions
     */
    @NotNull
    @Operation(summary = "Lists the own sessions", description = "Every browser signed in to the account: when it "
            + "started and was last used, and the browser and system it was started from. The asking session comes "
            + "first, then the most recently used.")
    @ApiResponse(responseCode = "200", description = "The sessions.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @GetMapping("/sessions")
    public List<AccountViews.OwnSession> sessions(@NotNull final HttpServletRequest request) {
        return this.sessions.list(this.currentUser.require(), this.sessionId(request));
    }

    /**
     * Ends one other own session.
     *
     * @param sessionId the session's handle
     * @param request   the request, to recognize its own session
     * @return no content
     */
    @NotNull
    @Operation(summary = "Ends one other own session", description = "The browser of that session is signed out at "
            + "its next request. The asking session cannot be ended here; sign out instead.")
    @ApiResponse(responseCode = "204", description = "The session is ended.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @ApiResponse(responseCode = "404", description = "The account has no session with this handle.")
    @ApiResponse(responseCode = "409", description = "It is the asking session.")
    @DeleteMapping("/sessions/{sessionId}")
    public ResponseEntity<Void> endSession(@Parameter(description = "The session's handle.") @NotNull
                                           @PathVariable("sessionId")
                                           final String sessionId,
                                           @NotNull final HttpServletRequest request) {
        this.sessions.end(this.currentUser.require(), sessionId, this.sessionId(request));
        return ResponseEntity.noContent().build();
    }

    /**
     * Ends every other own session.
     *
     * @param request the request, to keep its own session
     * @return how many sessions ended
     */
    @NotNull
    @Operation(summary = "Ends every other own session", description = "Signs every other browser out; the asking "
            + "session stays. With an API token, every session ends.")
    @ApiResponse(responseCode = "200", description = "How many sessions ended.")
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @DeleteMapping("/sessions")
    public AccountViews.EndedSessions endOtherSessions(@NotNull final HttpServletRequest request) {
        return new AccountViews.EndedSessions(this.sessions.endOthers(this.currentUser.require(),
                this.sessionId(request)));
    }

    /**
     * Returns the id of the asking session.
     *
     * @param request the request
     * @return the id, or {@code null} for a request with an API token or without a session
     */
    @Nullable
    private String sessionId(@NotNull final HttpServletRequest request) {
        final HttpSession session = this.currentUser.viaApiToken() ? null : request.getSession(false);
        return session == null ? null : session.getId();
    }
}
