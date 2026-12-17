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

package de.splatgames.parison.server.identity.secondfactor.service;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.AccountMapper;
import de.splatgames.parison.server.identity.account.service.signin.LinkPurpose;
import de.splatgames.parison.server.identity.account.service.signin.OneTimeLinks;
import de.splatgames.parison.server.identity.account.service.signin.PasswordSignIn;
import de.splatgames.parison.server.identity.account.service.signin.SignInThrottle;
import de.splatgames.parison.server.identity.secondfactor.dto.SecondFactorViews;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRequestOptions;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * The ways a browser finishes signing in: the second step after a password, a passkey on its own, setting up a
 * required second factor on the way, a passkey chosen on the invitation page, and confirming the person before a
 * sensitive change.
 *
 * <h2>The second step</h2>
 * After a correct password, {@link #afterPassword(UserEntity, HttpServletRequest, HttpServletResponse)} either signs
 * the browser in or keeps a {@link PendingSignIn} in its session and answers with the step. The step lasts
 * {@link #STEP_LIFETIME} and allows {@link #MAX_FAILURES} wrong codes; after either, it is dropped and the sign-in
 * starts again with the password, which goes through the throttle again. Every wrong code also counts against the
 * account and the address in {@link SignInThrottle}, so guessing codes is as slow as guessing passwords. The step
 * also ends when the account was disabled or its password changed in the meantime.
 *
 * <h2>Factors and methods</h2>
 * A finished sign-in holds the factors it was proven with ({@link BrowserSignIn}). The security log names the method:
 * {@code password}, {@code password+totp}, {@code password+recovery-code}, {@code password+passkey} or
 * {@code passkey}.
 *
 * <p>The service is thread-safe; the state of a ceremony lives in the browser's session.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class SignInSteps {

    /**
     * How long a second step can be finished.
     */
    public static final Duration STEP_LIFETIME = Duration.ofMinutes(5);

    /**
     * How many wrong codes a second step allows.
     */
    public static final int MAX_FAILURES = 5;

    /**
     * The session attribute of the options of a passkey sign-in.
     */
    static final String SIGN_IN_OPTIONS = "parison.passkey.signIn";

    /**
     * The session attribute of the options of a passkey confirmation.
     */
    static final String CONFIRM_OPTIONS = "parison.passkey.confirm";

    /**
     * The session attribute of the options of a passkey registration on the account page.
     */
    static final String ACCOUNT_OPTIONS = "parison.passkey.account";

    /**
     * The session attribute of the options of a passkey registration while signing in.
     */
    static final String SETUP_OPTIONS = "parison.passkey.setup";

    /**
     * The session attribute of the options of a passkey registration on the invitation page.
     */
    static final String JOIN_OPTIONS = "parison.passkey.join";

    /**
     * The session attribute of an authenticator app being set up on the account page.
     */
    static final String ACCOUNT_TOTP = "parison.totp.account";

    /**
     * The session attribute of an authenticator app being set up while signing in.
     */
    static final String SETUP_TOTP = "parison.totp.setup";

    /**
     * The second factors.
     */
    @NotNull
    private final SecondFactors factors;

    /**
     * The authenticator apps.
     */
    @NotNull
    private final TotpFactor totp;

    /**
     * The recovery codes.
     */
    @NotNull
    private final RecoveryCodes codes;

    /**
     * The passkeys.
     */
    @NotNull
    private final Passkeys passkeys;

    /**
     * Records complete sign-ins.
     */
    @NotNull
    private final PasswordSignIn passwords;

    /**
     * Redeems invitation links.
     */
    @NotNull
    private final OneTimeLinks links;

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Checks passwords for a confirmation.
     */
    @NotNull
    private final PasswordEncoder encoder;

    /**
     * Slows down guessing.
     */
    @NotNull
    private final SignInThrottle throttle;

    /**
     * Signs browsers in and keeps ceremony state.
     */
    @NotNull
    private final BrowserSignIn browser;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The source of time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Keeps the passkey options of browsers without a session.
     */
    @NotNull
    private final SessionlessStore sessionless;

    /**
     * Creates the service.
     *
     * @param factors   the second factors
     * @param totp      the authenticator apps
     * @param codes     the recovery codes
     * @param passkeys  the passkeys
     * @param passwords records complete sign-ins
     * @param links     redeems invitation links
     * @param users     stores accounts
     * @param encoder   checks passwords
     * @param throttle  slows down guessing
     * @param browser   signs browsers in
     * @param events    writes the security log
     * @param clock     the source of time
     * @param sessionless keeps the passkey options of browsers without a session
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("checkstyle:ParameterNumber")
    public SignInSteps(@NotNull final SecondFactors factors,
                       @NotNull final TotpFactor totp,
                       @NotNull final RecoveryCodes codes,
                       @NotNull final Passkeys passkeys,
                       @NotNull final PasswordSignIn passwords,
                       @NotNull final OneTimeLinks links,
                       @NotNull final UserRepository users,
                       @NotNull final PasswordEncoder encoder,
                       @NotNull final SignInThrottle throttle,
                       @NotNull final BrowserSignIn browser,
                       @NotNull final SecurityEvents events,
                       @NotNull final Clock clock,
                       @NotNull final SessionlessStore sessionless) {
        this.factors = Objects.requireNonNull(factors, "factors");
        this.totp = Objects.requireNonNull(totp, "totp");
        this.codes = Objects.requireNonNull(codes, "codes");
        this.passkeys = Objects.requireNonNull(passkeys, "passkeys");
        this.passwords = Objects.requireNonNull(passwords, "passwords");
        this.links = Objects.requireNonNull(links, "links");
        this.users = Objects.requireNonNull(users, "users");
        this.encoder = Objects.requireNonNull(encoder, "encoder");
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        this.browser = Objects.requireNonNull(browser, "browser");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.sessionless = Objects.requireNonNull(sessionless, "sessionless");
    }

    /**
     * Continues a sign-in whose password was right.
     *
     * @param user     the account
     * @param request  the request
     * @param response the response
     * @return the step that is still needed, or empty when the browser is signed in
     */
    @NotNull
    @Transactional
    public Optional<SecondFactorViews.SignInStep> afterPassword(@NotNull final UserEntity user,
                                                                @NotNull final HttpServletRequest request,
                                                                @NotNull final HttpServletResponse response) {
        return this.afterFirstStep(user, PendingSignIn.PASSWORD, null, Map.of(), request, response);
    }

    /**
     * Continues a sign-in through a provider that does not check a second factor itself: like after a password,
     * the browser is signed in at once, or the sign-in waits for the person's second factor, or for setting one up
     * when the server requires one and the grace period is over.
     *
     * <p>The provider's sign-in counts as the first step ({@link FactorGrantedAuthority#AUTHORIZATION_CODE_AUTHORITY}).
     * The session attributes in {@code keep}, the provider's sign-in marker above all, are set once the sign-in
     * finishes, after the session lost what it held before.
     *
     * @param user     the account the provider signed in
     * @param provider the provider key
     * @param keep     the session attributes to set once signed in
     * @param request  the request
     * @param response the response
     * @return the step that is still needed, or empty when the browser is signed in
     */
    @NotNull
    @Transactional
    public Optional<SecondFactorViews.SignInStep> afterProvider(@NotNull final UserEntity user,
                                                                @NotNull final String provider,
                                                                @NotNull final Map<String, Serializable> keep,
                                                                @NotNull final HttpServletRequest request,
                                                                @NotNull final HttpServletResponse response) {
        return this.afterFirstStep(user, PendingSignIn.PROVIDER, provider, keep, request, response);
    }

    /**
     * Signs the browser in after a provider that checked a second factor itself: no local step follows.
     *
     * @param user     the account the provider signed in
     * @param provider the provider key
     * @param keep     the session attributes to set once signed in
     * @param request  the request
     * @param response the response
     */
    @Transactional
    public void signInChecked(@NotNull final UserEntity user,
                              @NotNull final String provider,
                              @NotNull final Map<String, Serializable> keep,
                              @NotNull final HttpServletRequest request,
                              @NotNull final HttpServletResponse response) {
        final Instant now = this.clock.instant();
        this.finish(user, List.of(BrowserSignIn.factor(FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY, now)),
                new PendingSignIn(user.id(), user.username(), fingerprint(user), PendingSignIn.Step.SECOND_FACTOR,
                        PendingSignIn.PROVIDER, provider, now, now, 0, keep), "provider", request, response);
    }

    /**
     * Signs the browser in after its first step, or starts the second step.
     *
     * @param user     the account
     * @param first    how the first step was proven
     * @param provider the provider key of a provider's first step, or {@code null}
     * @param keep     the session attributes to set once signed in
     * @param request  the request
     * @param response the response
     * @return the step that is still needed, or empty when the browser is signed in
     */
    @NotNull
    private Optional<SecondFactorViews.SignInStep> afterFirstStep(@NotNull final UserEntity user,
                                                                  @NotNull final String first,
                                                                  @Nullable final String provider,
                                                                  @NotNull final Map<String, Serializable> keep,
                                                                  @NotNull final HttpServletRequest request,
                                                                  @NotNull final HttpServletResponse response) {
        final Instant now = this.clock.instant();
        final Optional<PendingSignIn.Step> step = this.factors.stepAfterPassword(user);
        final PendingSignIn pending = new PendingSignIn(user.id(), user.username(), fingerprint(user),
                step.orElse(PendingSignIn.Step.SECOND_FACTOR), first, provider, now, now.plus(STEP_LIFETIME), 0,
                keep);
        if (step.isEmpty()) {
            this.finish(user, List.of(pending.firstFactor()), pending, first, request, response);
            return Optional.empty();
        }
        this.browser.startPending(pending, request);
        this.events.event(SecurityEventKind.SIGN_IN_SECOND_STEP).self(user).detail("step", step.get())
                .detail("method", first).detail("provider", provider).record();
        return Optional.of(this.view(pending, user));
    }

    /**
     * Checks a username and password and continues the sign-in.
     *
     * @param username the username, or {@code null}
     * @param password the password, or {@code null}
     * @param request  the request
     * @param response the response
     * @return the signed-in user, or the step that is still needed
     * @throws ApiException with status 401 if the password is wrong, 429 if attempts have to wait
     */
    @NotNull
    @Transactional
    public Outcome password(@Nullable final String username,
                            @Nullable final String password,
                            @NotNull final HttpServletRequest request,
                            @NotNull final HttpServletResponse response) {
        final UserEntity user = this.passwords.signIn(username, password, request.getRemoteAddr());
        final Optional<SecondFactorViews.SignInStep> step = this.afterPassword(user, request, response);
        return new Outcome(step.isPresent() ? null : AccountMapper.user(user), step.orElse(null));
    }

    /**
     * Returns the step a browser's sign-in waits for.
     *
     * @param request the request
     * @return the step, or empty if none waits or it is over
     */
    @NotNull
    @Transactional(readOnly = true)
    public Optional<SecondFactorViews.SignInStep> pending(@NotNull final HttpServletRequest request) {
        return this.browser.pending(request).filter(pending -> this.clock.instant().isBefore(pending.expiresAt()))
                .flatMap(pending -> this.users.findById(pending.userId()).map(user -> this.view(pending, user)));
    }

    /**
     * Finishes a second step with an authenticator code.
     *
     * @param code     the code
     * @param request  the request
     * @param response the response
     * @return the signed-in account
     * @throws ApiException with status 401 if the code is wrong, 409 if no step waits, 410 if the step is over,
     *                      429 if attempts have to wait
     */
    @NotNull
    @Transactional(noRollbackFor = ApiException.class)
    public AccountViews.User totp(@Nullable final String code,
                           @NotNull final HttpServletRequest request,
                           @NotNull final HttpServletResponse response) {
        final PendingSignIn pending = this.requirePending(request, PendingSignIn.Step.SECOND_FACTOR);
        final UserEntity user = this.account(pending, request);
        this.requireNoWait(pending, request, "totp", user);
        if (code == null || !this.totp.verify(user, code)) {
            throw this.failed(pending, user, "totp", request, "That code is not right. Use the code your app shows "
                    + "now for Parison");
        }
        this.finish(user, List.of(pending.firstFactor(), BrowserSignIn.factor(BrowserSignIn.TOTP,
                this.clock.instant())), pending, pending.first() + "+totp", request, response);
        return AccountMapper.user(user);
    }

    /**
     * Finishes a second step with a recovery code, which is used up.
     *
     * @param code     the code
     * @param request  the request
     * @param response the response
     * @return the signed-in account
     * @throws ApiException with status 401 if the code is wrong, 409 if no step waits, 410 if the step is over,
     *                      429 if attempts have to wait
     */
    @NotNull
    @Transactional(noRollbackFor = ApiException.class)
    public AccountViews.User recoveryCode(@Nullable final String code,
                                   @NotNull final HttpServletRequest request,
                                   @NotNull final HttpServletResponse response) {
        final PendingSignIn pending = this.requirePending(request, PendingSignIn.Step.SECOND_FACTOR);
        final UserEntity user = this.account(pending, request);
        this.requireNoWait(pending, request, "recovery-code", user);
        if (code == null || !this.codes.use(user, code)) {
            throw this.failed(pending, user, "recovery-code", request, "That recovery code is not right, or it was "
                    + "used already");
        }
        this.finish(user, List.of(pending.firstFactor(), BrowserSignIn.factor(BrowserSignIn.RECOVERY_CODE,
                this.clock.instant())), pending, pending.first() + "+recovery-code", request, response);
        this.events.event(SecurityEventKind.SECOND_FACTOR_REMOVED).self(user).detail("factor", "recovery-code")
                .detail("left", this.codes.count(user).left()).record();
        return AccountMapper.user(user);
    }

    /**
     * Starts signing in with a passkey: usernameless, or as the second step of a waiting sign-in, where only that
     * account's passkeys may answer.
     *
     * <p>A browser without a session gets none for this: the options are kept by {@link SessionlessStore}.
     *
     * @param request  the request, whose session keeps the options
     * @param response the response, which may receive the cookie of a browser without a session
     * @return the options in their JSON form
     * @throws ApiException with status 409 if passkeys are not available, 410 if the waiting step is over
     */
    @NotNull
    @Transactional(readOnly = true)
    public JsonNode passkeyOptions(@NotNull final HttpServletRequest request,
                                   @NotNull final HttpServletResponse response) {
        final Optional<PendingSignIn> pending = this.livePending(request);
        final UserEntity user = pending.isEmpty() ? null : this.account(pending.get(), request);
        final PublicKeyCredentialRequestOptions options = this.passkeys.requestOptions(user);
        this.sessionless.keep(request, response, SIGN_IN_OPTIONS, options);
        return this.passkeys.toJson(options);
    }

    /**
     * Finishes signing in with a passkey.
     *
     * @param body     the browser's answer
     * @param request  the request
     * @param response the response
     * @return the signed-in account
     * @throws ApiException with status 401 if the passkey does not check out or belongs to another account than the
     *                      waiting sign-in, 409 without started options, 429 if attempts have to wait
     */
    @NotNull
    @Transactional(noRollbackFor = ApiException.class)
    public AccountViews.User passkey(@NotNull final JsonNode body,
                              @NotNull final HttpServletRequest request,
                              @NotNull final HttpServletResponse response) {
        final String address = request.getRemoteAddr();
        final Duration wait = this.throttle.wait(null, address);
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many failed sign-ins from here; try again in "
                    + PasswordSignIn.words(wait), wait);
        }
        final PublicKeyCredentialRequestOptions options = this.sessionless.take(request, SIGN_IN_OPTIONS,
                PublicKeyCredentialRequestOptions.class).orElseThrow(() -> ApiException.conflict("Start the passkey "
                        + "sign-in again"));
        final Optional<PendingSignIn> pending = this.livePending(request);
        final UserEntity user;
        try {
            user = this.passkeys.authenticate(options, body);
        } catch (final ApiException refused) {
            this.throttle.failed(null, address);
            this.events.event(SecurityEventKind.SIGN_IN_FAILED).detail("method", "passkey").recordAlone();
            throw refused;
        }
        if (pending.isPresent() && !pending.get().userId().equals(user.id())) {
            this.throttle.failed(null, address);
            throw ApiException.unauthorized("This passkey belongs to another account; use one of yours");
        }
        if (!user.active()) {
            this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(user).detail("method", "passkey")
                    .recordAlone();
            throw ApiException.unauthorized("The account of this passkey is disabled");
        }
        if (pending.isEmpty()) {
            this.passwords.requireLocal(user, "passkey");
        }
        final List<FactorGrantedAuthority> proven = new ArrayList<>(2);
        if (pending.isPresent()) {
            this.account(pending.get(), request);
            proven.add(pending.get().firstFactor());
        }
        proven.add(BrowserSignIn.factor(FactorGrantedAuthority.WEBAUTHN_AUTHORITY, this.clock.instant()));
        this.finish(user, proven, pending.orElse(null), pending.map(waiting -> waiting.first() + "+passkey")
                .orElse("passkey"), request, response);
        return AccountMapper.user(user);
    }

    /**
     * Starts setting up an authenticator app while signing in.
     *
     * @param request the request, whose session keeps the sealed secret
     * @return the setup
     * @throws ApiException with status 409 if no setup step waits, 410 if it is over
     */
    @NotNull
    @Transactional(readOnly = true)
    public SecondFactorViews.TotpSetup setUpTotp(@NotNull final HttpServletRequest request) {
        final UserEntity user = this.account(this.requirePending(request, PendingSignIn.Step.SET_UP_SECOND_FACTOR),
                request);
        return this.newTotp(user, SETUP_TOTP, request);
    }

    /**
     * Confirms an authenticator app set up while signing in, and signs the browser in.
     *
     * @param code     the code of the new app
     * @param request  the request
     * @param response the response
     * @return the account and its new recovery codes
     * @throws ApiException with status 409 without a started setup, 410 if the step is over, 422 if the code is
     *                      wrong
     */
    @NotNull
    @Transactional(noRollbackFor = ApiException.class)
    public SecondFactorViews.Enrolled confirmTotpSetup(@Nullable final String code,
                                     @NotNull final HttpServletRequest request,
                                     @NotNull final HttpServletResponse response) {
        final PendingSignIn pending = this.requirePending(request, PendingSignIn.Step.SET_UP_SECOND_FACTOR);
        final UserEntity user = this.account(pending, request);
        final List<String> made = this.enableTotp(user, code, SETUP_TOTP, request);
        this.finish(user, List.of(pending.firstFactor(), BrowserSignIn.factor(BrowserSignIn.TOTP,
                this.clock.instant())), pending, pending.first() + "+totp", request, response);
        return new SecondFactorViews.Enrolled(AccountMapper.user(user), made);
    }

    /**
     * Starts adding a passkey while signing in.
     *
     * @param request the request, whose session keeps the options
     * @return the options in their JSON form
     * @throws ApiException with status 409 if no setup step waits or passkeys are not available, 410 if it is over
     */
    @NotNull
    @Transactional
    public JsonNode setUpPasskeyOptions(@NotNull final HttpServletRequest request) {
        final UserEntity user = this.account(this.requirePending(request, PendingSignIn.Step.SET_UP_SECOND_FACTOR),
                request);
        return this.creationOptions(user, SETUP_OPTIONS, request);
    }

    /**
     * Adds a passkey while signing in, and signs the browser in.
     *
     * @param body     the label and the browser's answer
     * @param request  the request
     * @param response the response
     * @return the account and its new recovery codes
     * @throws ApiException with status 409 without started options, 410 if the step is over, 422 if the answer does
     *                      not check out
     */
    @NotNull
    @Transactional
    public SecondFactorViews.Enrolled setUpPasskey(@NotNull final JsonNode body,
                                 @NotNull final HttpServletRequest request,
                                 @NotNull final HttpServletResponse response) {
        final PendingSignIn pending = this.requirePending(request, PendingSignIn.Step.SET_UP_SECOND_FACTOR);
        final UserEntity user = this.account(pending, request);
        final SecondFactorViews.AddedPasskey added = this.factors.addPasskey(user, this.creation(request,
                SETUP_OPTIONS), body);
        this.finish(user, List.of(pending.firstFactor(), BrowserSignIn.factor(
                FactorGrantedAuthority.WEBAUTHN_AUTHORITY, this.clock.instant())), pending,
                pending.first() + "+passkey", request, response);
        return new SecondFactorViews.Enrolled(AccountMapper.user(user), added.recoveryCodes());
    }

    /**
     * Starts setting up an authenticator app on the account page.
     *
     * @param user    the signed-in account
     * @param request the request, whose session keeps the sealed secret
     * @return the setup
     */
    @NotNull
    public SecondFactorViews.TotpSetup accountTotp(@NotNull final UserEntity user,
                                                   @NotNull final HttpServletRequest request) {
        return this.newTotp(user, ACCOUNT_TOTP, request);
    }

    /**
     * Confirms an authenticator app set up on the account page.
     *
     * @param user    the signed-in account
     * @param code    the code of the new app
     * @param request the request
     * @return the new recovery codes, or {@code null} when none were made
     * @throws ApiException with status 409 without a started setup or with an app already, 422 if the code is wrong
     */
    @Nullable
    @Transactional
    public List<String> confirmAccountTotp(@NotNull final UserEntity user,
                                           @Nullable final String code,
                                           @NotNull final HttpServletRequest request) {
        return this.enableTotp(user, code, ACCOUNT_TOTP, request);
    }

    /**
     * Starts adding a passkey on the account page.
     *
     * @param user    the signed-in account
     * @param request the request, whose session keeps the options
     * @return the options in their JSON form
     * @throws ApiException with status 409 if passkeys are not available
     */
    @NotNull
    @Transactional
    public JsonNode accountPasskeyOptions(@NotNull final UserEntity user, @NotNull final HttpServletRequest request) {
        return this.creationOptions(user, ACCOUNT_OPTIONS, request);
    }

    /**
     * Adds a passkey on the account page.
     *
     * @param user    the signed-in account
     * @param body    the label and the browser's answer
     * @param request the request
     * @return the passkey and new recovery codes
     * @throws ApiException with status 409 without started options, 422 if the answer does not check out
     */
    @NotNull
    @Transactional
    public SecondFactorViews.AddedPasskey addAccountPasskey(@NotNull final UserEntity user,
                                                            @NotNull final JsonNode body,
                                                            @NotNull final HttpServletRequest request) {
        return this.factors.addPasskey(user, this.creation(request, ACCOUNT_OPTIONS), body);
    }

    /**
     * Starts adding a passkey through an invitation link.
     *
     * @param token   the link's token
     * @param request the request, whose session keeps the options
     * @return the options in their JSON form
     * @throws ApiException with status 404 or 410 for a link that does not work, 409 if passkeys are not available
     *                      or the link is no invitation
     */
    @NotNull
    @Transactional
    public JsonNode joinOptions(@NotNull final String token, @NotNull final HttpServletRequest request) {
        final OneTimeLinks.Pending link = this.links.inspect(token, request.getRemoteAddr());
        if (link.purpose() != LinkPurpose.INVITE) {
            throw ApiException.conflict("A passkey is chosen on an invitation; this link is for a new password");
        }
        return this.creationOptions(link.user(), JOIN_OPTIONS, request);
    }

    /**
     * Accepts an invitation with a passkey and signs the browser in.
     *
     * @param token    the link's token
     * @param body     the label and the browser's answer
     * @param request  the request
     * @param response the response
     * @return the signed-in account
     * @throws ApiException with status 404 or 410 for a link that does not work, 409 without started options,
     *                      422 if the answer does not check out
     */
    @NotNull
    @Transactional
    public AccountViews.User join(@NotNull final String token,
                           @NotNull final JsonNode body,
                           @NotNull final HttpServletRequest request,
                           @NotNull final HttpServletResponse response) {
        final PublicKeyCredentialCreationOptions options = this.creation(request, JOIN_OPTIONS);
        final UserEntity user = this.links.redeem(token, request.getRemoteAddr(), (account, purpose) -> {
            if (purpose != LinkPurpose.INVITE) {
                throw ApiException.conflict("A passkey is chosen on an invitation; this link is for a new password");
            }
            this.factors.addPasskey(account, options, body);
            return "passkey";
        });
        this.finish(user, List.of(BrowserSignIn.factor(FactorGrantedAuthority.WEBAUTHN_AUTHORITY,
                this.clock.instant())), "passkey", request, response);
        return AccountMapper.user(user);
    }

    /**
     * Confirms the signed-in person with their password or an authenticator code.
     *
     * @param user     the signed-in account
     * @param password the password, or {@code null}
     * @param code     an authenticator code, or {@code null}
     * @param request  the request
     * @param response the response
     * @throws ApiException with status 401 if the proof is wrong, 422 without one, 429 if attempts have to wait
     */
    @Transactional(noRollbackFor = ApiException.class)
    public void confirm(@NotNull final UserEntity user,
                        @Nullable final String password,
                        @Nullable final String code,
                        @NotNull final HttpServletRequest request,
                        @NotNull final HttpServletResponse response) {
        final String address = request.getRemoteAddr();
        final Duration wait = this.throttle.wait(user.username(), address);
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many wrong attempts; try again in " + PasswordSignIn.words(wait),
                    wait);
        }
        final FactorGrantedAuthority proven;
        if (password != null && !password.isEmpty()) {
            if (user.passwordHash() == null || !this.encoder.matches(password, user.passwordHash())) {
                throw this.confirmFailed(user, address, "password", "That password is not right");
            }
            proven = password(this.clock.instant());
        } else if (code != null && !code.isBlank()) {
            final Duration codeWait = this.throttle.secondFactorAttempt(user.username());
            if (!codeWait.isZero()) {
                throw ApiException.tooManyRequests("Too many wrong codes; try again in "
                        + PasswordSignIn.words(codeWait), codeWait);
            }
            if (!this.totp.verify(user, code)) {
                throw this.confirmFailed(user, address, "totp", "That code is not right");
            }
            proven = BrowserSignIn.factor(BrowserSignIn.TOTP, this.clock.instant());
        } else {
            throw ApiException.invalid("Send the password or a code of your authenticator app");
        }
        this.throttle.succeeded(user.username(), address);
        this.browser.confirm(proven, request, response);
    }

    /**
     * Starts confirming the signed-in person with a passkey.
     *
     * @param user    the signed-in account
     * @param request the request, whose session keeps the options
     * @return the options in their JSON form
     * @throws ApiException with status 409 if passkeys are not available
     */
    @NotNull
    @Transactional(readOnly = true)
    public JsonNode confirmOptions(@NotNull final UserEntity user, @NotNull final HttpServletRequest request) {
        final PublicKeyCredentialRequestOptions options = this.passkeys.requestOptions(user);
        this.browser.keep(request, CONFIRM_OPTIONS, options);
        return this.passkeys.toJson(options);
    }

    /**
     * Confirms the signed-in person with a passkey.
     *
     * @param user     the signed-in account
     * @param body     the browser's answer
     * @param request  the request
     * @param response the response
     * @throws ApiException with status 401 if the passkey does not check out or is someone else's, 409 without
     *                      started options
     */
    @Transactional
    public void confirmPasskey(@NotNull final UserEntity user,
                               @NotNull final JsonNode body,
                               @NotNull final HttpServletRequest request,
                               @NotNull final HttpServletResponse response) {
        final PublicKeyCredentialRequestOptions options = this.browser.take(request, CONFIRM_OPTIONS,
                PublicKeyCredentialRequestOptions.class).orElseThrow(() -> ApiException.conflict("Start the "
                        + "confirmation again"));
        final UserEntity owner = this.passkeys.authenticate(options, body);
        if (!owner.id().equals(user.id())) {
            throw ApiException.unauthorized("This passkey belongs to another account; use one of yours");
        }
        this.browser.confirm(BrowserSignIn.factor(FactorGrantedAuthority.WEBAUTHN_AUTHORITY, this.clock.instant()),
                request, response);
    }

    /**
     * Signs the browser in and records the sign-in.
     *
     * @param user     the account
     * @param proven   the factors
     * @param method   the method for the security log
     * @param request  the request
     * @param response the response
     */
    private void finish(@NotNull final UserEntity user,
                        @NotNull final List<FactorGrantedAuthority> proven,
                        @NotNull final String method,
                        @NotNull final HttpServletRequest request,
                        @NotNull final HttpServletResponse response) {
        this.finish(user, proven, null, method, request, response);
    }

    /**
     * Signs the browser in after a first step, sets what the step kept for the session, and records the sign-in.
     *
     * @param user     the account
     * @param proven   the factors
     * @param pending  the first step, or {@code null} for a sign-in in one step
     * @param method   the method for the security log
     * @param request  the request
     * @param response the response
     */
    private void finish(@NotNull final UserEntity user,
                        @NotNull final List<FactorGrantedAuthority> proven,
                        @Nullable final PendingSignIn pending,
                        @NotNull final String method,
                        @NotNull final HttpServletRequest request,
                        @NotNull final HttpServletResponse response) {
        this.browser.signIn(user, proven, request, response);
        if (pending != null && !pending.keep().isEmpty()) {
            final HttpSession session = request.getSession(true);
            pending.keep().forEach(session::setAttribute);
        }
        this.throttle.succeeded(user.username(), request.getRemoteAddr());
        this.passwords.signedIn(user, method, pending == null ? null : pending.provider());
    }

    /**
     * Makes a new authenticator secret and keeps it sealed in the session.
     *
     * @param user    the account
     * @param name    the session attribute
     * @param request the request
     * @return the setup
     */
    @NotNull
    private SecondFactorViews.TotpSetup newTotp(@NotNull final UserEntity user,
                                                @NotNull final String name,
                                                @NotNull final HttpServletRequest request) {
        final TotpFactor.Setup setup = this.totp.newSetup(user);
        this.browser.keep(request, name, setup.sealed());
        return new SecondFactorViews.TotpSetup(setup.secret(), setup.uri());
    }

    /**
     * Enables the authenticator secret kept in the session; a wrong code keeps it for another try.
     *
     * @param user    the account
     * @param code    the typed code
     * @param name    the session attribute
     * @param request the request
     * @return the new recovery codes, or {@code null}
     */
    @Nullable
    private List<String> enableTotp(@NotNull final UserEntity user,
                                    @Nullable final String code,
                                    @NotNull final String name,
                                    @NotNull final HttpServletRequest request) {
        final String sealed = this.browser.take(request, name, String.class)
                .orElseThrow(() -> ApiException.conflict("Start setting up the authenticator app again"));
        try {
            return this.factors.enableTotp(user, sealed, code == null ? "" : code);
        } catch (final ApiException refused) {
            this.browser.keep(request, name, sealed);
            throw refused;
        }
    }

    /**
     * Makes the options of a passkey registration and keeps them in the session.
     *
     * @param user    the account
     * @param name    the session attribute
     * @param request the request
     * @return the options in their JSON form
     */
    @NotNull
    private JsonNode creationOptions(@NotNull final UserEntity user,
                                     @NotNull final String name,
                                     @NotNull final HttpServletRequest request) {
        final PublicKeyCredentialCreationOptions options = this.passkeys.creationOptions(user);
        this.browser.keep(request, name, options);
        return this.passkeys.toJson(options);
    }

    /**
     * Takes the kept options of a passkey registration.
     *
     * @param request the request
     * @param name    the session attribute
     * @return the options
     * @throws ApiException with status 409 if none are kept
     */
    @NotNull
    private PublicKeyCredentialCreationOptions creation(@NotNull final HttpServletRequest request,
                                                        @NotNull final String name) {
        return this.browser.take(request, name, PublicKeyCredentialCreationOptions.class)
                .orElseThrow(() -> ApiException.conflict("Start adding the passkey again"));
    }

    /**
     * Returns the waiting step of a browser, dropping one that is over, so a passkey sign-in after an abandoned step
     * starts afresh.
     *
     * @param request the request
     * @return the step, or empty if none waits
     */
    @NotNull
    private Optional<PendingSignIn> livePending(@NotNull final HttpServletRequest request) {
        final Optional<PendingSignIn> pending = this.browser.pending(request);
        if (pending.isPresent() && !this.clock.instant().isBefore(pending.get().expiresAt())) {
            this.browser.updatePending(null, request);
            return Optional.empty();
        }
        return pending;
    }

    /**
     * Returns the waiting step of a kind.
     *
     * @param request the request
     * @param step    the kind it must be
     * @return the step
     * @throws ApiException with status 409 if none or another kind waits, 410 if it is over
     */
    @NotNull
    private PendingSignIn requirePending(@NotNull final HttpServletRequest request,
                                         @NotNull final PendingSignIn.Step step) {
        final PendingSignIn pending = this.browser.pending(request).orElseThrow(() -> ApiException.conflict(
                "No sign-in waits for this step; sign in with your password first"));
        if (!this.clock.instant().isBefore(pending.expiresAt())) {
            this.browser.updatePending(null, request);
            throw ApiException.gone("The sign-in took too long; sign in with your password again");
        }
        if (pending.step() != step) {
            throw ApiException.conflict(step == PendingSignIn.Step.SECOND_FACTOR
                    ? "This sign-in sets up a second factor first" : "This sign-in waits for your second factor");
        }
        return pending;
    }

    /**
     * Returns the account of a waiting step, ending the step if the account changed.
     *
     * @param pending the step
     * @param request the request
     * @return the account
     * @throws ApiException with status 410 if the step is over, or the account is gone, disabled or has a new password
     */
    @NotNull
    private UserEntity account(@NotNull final PendingSignIn pending, @NotNull final HttpServletRequest request) {
        if (!this.clock.instant().isBefore(pending.expiresAt())) {
            this.browser.updatePending(null, request);
            throw ApiException.gone("The sign-in took too long; sign in with your password again");
        }
        final Optional<UserEntity> user = this.users.findById(pending.userId())
                .filter(UserEntity::active).filter(found -> fingerprint(found).equals(pending.credential()));
        if (user.isEmpty()) {
            this.browser.updatePending(null, request);
            throw ApiException.gone("The account changed while signing in; sign in with your password again");
        }
        return user.get();
    }

    /**
     * Refuses an attempt while the throttle asks to wait, and otherwise counts it as a second-factor attempt of the
     * account before its code is checked.
     *
     * @param pending the step
     * @param request the request
     * @param method  the method, for the security log
     * @param user    the account
     * @throws ApiException with status 429 while attempts have to wait
     */
    private void requireNoWait(@NotNull final PendingSignIn pending,
                               @NotNull final HttpServletRequest request,
                               @NotNull final String method,
                               @NotNull final UserEntity user) {
        Duration wait = this.throttle.wait(pending.username(), request.getRemoteAddr());
        if (wait.isZero()) {
            wait = this.throttle.secondFactorAttempt(pending.username());
        }
        if (!wait.isZero()) {
            if (this.throttle.firstRefusal(method, pending.username(), request.getRemoteAddr())) {
                this.events.event(SecurityEventKind.SIGN_IN_THROTTLED).subject(user).detail("method", method)
                        .detail("retryAfterSeconds", Math.max(1, wait.plusMillis(999).toSeconds())).record();
            }
            throw ApiException.tooManyRequests("Too many wrong codes; try again in " + PasswordSignIn.words(wait),
                    wait);
        }
    }

    /**
     * Counts a wrong code and returns the refusal.
     *
     * @param pending the step
     * @param user    the account
     * @param method  the method, for the security log
     * @param request the request
     * @param detail  the refusal's sentence while tries are left
     * @return the refusal: 401, or 410 when the step is used up
     */
    @NotNull
    private ApiException failed(@NotNull final PendingSignIn pending,
                                @NotNull final UserEntity user,
                                @NotNull final String method,
                                @NotNull final HttpServletRequest request,
                                @NotNull final String detail) {
        this.throttle.failed(pending.username(), request.getRemoteAddr());
        // In the caller's transaction, which commits on the refusal: a transaction of its own would take a second
        // connection while this one may hold the lock on the account's codes, and parallel attempts that wait for
        // that lock would then hold every connection of the pool.
        this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(user).detail("method", method).record();
        final PendingSignIn next = pending.failed();
        if (next.failures() >= MAX_FAILURES) {
            this.browser.updatePending(null, request);
            return ApiException.gone("Too many wrong codes; sign in with your password again");
        }
        this.browser.updatePending(next, request);
        return ApiException.unauthorized(detail);
    }

    /**
     * Counts a wrong confirmation and returns the refusal.
     *
     * @param user    the account
     * @param address the network address
     * @param method  the method, for the security log
     * @param detail  the refusal's sentence
     * @return the refusal, 401
     */
    @NotNull
    private ApiException confirmFailed(@NotNull final UserEntity user,
                                       @NotNull final String address,
                                       @NotNull final String method,
                                       @NotNull final String detail) {
        this.throttle.failed(user.username(), address);
        this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(user).detail("method", method)
                .detail("purpose", "confirm").record();
        return ApiException.unauthorized(detail);
    }

    /**
     * Describes a waiting step.
     *
     * @param pending the step
     * @param user    the account
     * @return the response body
     */
    @NotNull
    private SecondFactorViews.SignInStep view(@NotNull final PendingSignIn pending, @NotNull final UserEntity user) {
        return new SecondFactorViews.SignInStep(pending.step().name(), pending.step()
                == PendingSignIn.Step.SECOND_FACTOR ? this.factors.methods(user) : this.factors.setUpMethods(),
                user.username(), user.displayName(), pending.expiresAt());
    }

    /**
     * Returns the password factor proven at a time.
     *
     * @param at when the password was checked
     * @return the factor
     */
    @NotNull
    private static FactorGrantedAuthority password(@NotNull final Instant at) {
        return BrowserSignIn.factor(FactorGrantedAuthority.PASSWORD_AUTHORITY, at);
    }

    /**
     * Returns a fingerprint of an account's password hash, so a waiting step notices a new password.
     *
     * @param user the account
     * @return the SHA-256 of the hash in hex, or {@code -} without a password
     */
    @NotNull
    static String fingerprint(@NotNull final UserEntity user) {
        final String hash = user.passwordHash();
        if (hash == null) {
            return "-";
        }
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(hash.getBytes(StandardCharsets.UTF_8)));
        } catch (final NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is part of every Java runtime", exception);
        }
    }

    /**
     * What a password sign-in led to: a signed-in user, or a step that is still needed.
     *
     * @param user the signed-in user, or {@code null} while a step is needed
     * @param step the step, or {@code null} when the user is signed in
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Outcome(@Nullable AccountViews.User user, @Nullable SecondFactorViews.SignInStep step) {
    }
}
