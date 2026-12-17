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
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.account.service.signin.PasswordSignIn;
import de.splatgames.parison.server.identity.provider.dto.ProviderViews;
import de.splatgames.parison.server.identity.provider.service.signin.ProviderLogout;
import de.splatgames.parison.server.identity.secondfactor.dto.SecondFactorViews;
import de.splatgames.parison.server.identity.secondfactor.service.SignInSteps;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Logs browsers in and out at {@code /api/v1/session}.
 *
 * <p>A login checks username and password through
 * {@link PasswordSignIn}. When the account has a second factor, or
 * the server requires one whose grace period is over, the answer is {@code 202} with the step that is still needed,
 * which the endpoints below {@code /api/v1/session/} finish; otherwise the browser is signed in at once. Either way
 * the browser gets a new session id, so an id known before the login is worthless after it. Every answer about the
 * session also sets a fresh CSRF cookie. A failed login answers {@code 401} with the same detail whether the user
 * exists or not; too many failures answer {@code 429} with {@code Retry-After}. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Session", description = "Logging a browser in and out.")
@RestController
@RequestMapping(path = "/api/v1/session", produces = MediaType.APPLICATION_JSON_VALUE)
public class SessionController {

    /**
     * Decides and keeps the second step, and signs the browser in.
     */
    @NotNull
    private final SignInSteps steps;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Tells where a browser signed in through a provider also signs out.
     */
    @NotNull
    private final ProviderLogout providerLogout;

    /**
     * Creates the controller.
     *
     * @param steps          decides and keeps the second step, and signs the browser in
     * @param currentUser    returns the account of the current request
     * @param events         writes the security log
     * @param providerLogout tells where a browser signed in through a provider also signs out
     * @throws NullPointerException if an argument is {@code null}
     */
    public SessionController(@NotNull final SignInSteps steps,
                             @NotNull final CurrentUser currentUser,
                             @NotNull final SecurityEvents events,
                             @NotNull final ProviderLogout providerLogout) {
        this.steps = Objects.requireNonNull(steps, "steps");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.events = Objects.requireNonNull(events, "events");
        this.providerLogout = Objects.requireNonNull(providerLogout, "providerLogout");
    }

    /**
     * Returns the logged-in user, or the step a sign-in waits for.
     *
     * @param request the request
     * @param csrf    the CSRF token of the request, loaded so its cookie is sent
     * @return {@code 200} with the user, or {@code 202} with the waiting step
     * @throws ApiException with status 401 if nobody is logged in and no sign-in waits
     */
    @NotNull
    @Operation(summary = "Returns the logged-in user", description = "While a sign-in waits for its second step, "
            + "answers 202 with that step instead. Also sets the XSRF-TOKEN cookie.")
    @ApiResponse(responseCode = "200", description = "The logged-in user.",
            content = @Content(schema = @Schema(implementation = AccountViews.User.class)))
    @ApiResponse(responseCode = "202", description = "Nobody is logged in yet: a sign-in waits for its second step.",
            content = @Content(schema = @Schema(implementation = SecondFactorViews.SignInStep.class)))
    @ApiResponse(responseCode = "401", description = "Nobody is logged in.")
    @GetMapping
    public ResponseEntity<Object> current(@NotNull final HttpServletRequest request, @NotNull final CsrfToken csrf) {
        csrf.getToken();
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()
                || authentication instanceof AnonymousAuthenticationToken) {
            final Optional<SecondFactorViews.SignInStep> step = this.steps.pending(request);
            if (step.isPresent()) {
                return ResponseEntity.accepted().body(step.get());
            }
        }
        return ResponseEntity.ok(AccountMapper.user(this.currentUser.require()));
    }

    /**
     * Logs a browser in, or starts the second step of its sign-in.
     *
     * @param body     the username and password
     * @param request  the request, whose session receives the login
     * @param response the response, which receives the session cookie
     * @param csrf     the CSRF token, loaded so a fresh cookie is sent after the login
     * @return {@code 200} with the logged-in user, or {@code 202} with the step still needed
     * @throws ApiException with status 401 if the login fails, 429 if it has to wait
     */
    @NotNull
    @Operation(summary = "Logs a browser in", description = "Starts a session with a new id; the browser keeps its "
            + "cookie. When the account has a second factor, or the server requires one and its grace period is "
            + "over, the answer is 202 with the step that is still needed; the browser is signed in once that step is "
            + "done below /api/v1/session/. After a few failed attempts for one account or from one address, further "
            + "attempts have to wait, longer with each failure (up to a minute per account, 15 minutes per address); "
            + "the answer is then 429 with Retry-After.")
    @ApiResponse(responseCode = "200", description = "The logged-in user.",
            content = @Content(schema = @Schema(implementation = AccountViews.User.class)))
    @ApiResponse(responseCode = "202", description = "The password is right; the sign-in waits for its second step.",
            content = @Content(schema = @Schema(implementation = SecondFactorViews.SignInStep.class)))
    @ApiResponse(responseCode = "401", description = "The username or the password is wrong, or the account is "
            + "disabled.")
    @ApiResponse(responseCode = "429", description = "Too many failed attempts recently; Retry-After says how many "
            + "seconds to wait.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Object> login(@NotNull @RequestBody final AccountViews.Login body,
                                        @NotNull final HttpServletRequest request,
                                        @NotNull final HttpServletResponse response,
                                        @NotNull final CsrfToken csrf) {
        final SignInSteps.Outcome outcome = this.steps.password(body.username(), body.password(), request, response);
        csrf.getToken();
        if (outcome.step() != null) {
            return ResponseEntity.accepted().body(outcome.step());
        }
        return ResponseEntity.ok(outcome.user());
    }

    /**
     * Logs a browser out by ending its session.
     *
     * @param request the request
     * @return an empty response, or where the browser goes to sign out of its provider too
     */
    @NotNull
    @Operation(summary = "Logs a browser out", description = "Ends the session; doing it twice changes nothing. "
            + "When the browser signed in through a provider that is set to sign out too, the answer is 200 with "
            + "the provider's sign-out address, which the browser goes to next.")
    @ApiResponse(responseCode = "200", description = "The session is ended; the browser also signs out of its "
            + "provider.", content = @Content(schema = @Schema(implementation = ProviderViews.SignedOut.class)))
    @ApiResponse(responseCode = "204", description = "The session is ended.")
    @DeleteMapping
    public ResponseEntity<Object> logout(@NotNull final HttpServletRequest request) {
        final HttpSession session = request.getSession(false);
        Optional<String> provider = Optional.empty();
        if (session != null) {
            provider = this.providerLogout.signOutAddress(request);
            try {
                this.events.event(SecurityEventKind.SIGNED_OUT).self(this.currentUser.require()).record();
            } catch (final ApiException notSignedIn) {
                // A session without a login, or of an account that is gone: nobody signs out.
            }
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        if (provider.isPresent()) {
            return ResponseEntity.ok(new ProviderViews.SignedOut(provider.get()));
        }
        return ResponseEntity.noContent().build();
    }
}
