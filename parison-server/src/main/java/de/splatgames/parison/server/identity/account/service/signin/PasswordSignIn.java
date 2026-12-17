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

package de.splatgames.parison.server.identity.account.service.signin;

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserIdentityRepository;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.service.LocalLoginPolicy;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Checks a username and password, with throttling and a security log entry for every outcome.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>An attempt while {@link SignInThrottle} asks to wait is refused with {@code 429} and a
 *       {@code Retry-After}, without checking the password.</li>
 *   <li>A wrong password, an unknown username, and an account that is not active or has no password all get the
 *       same {@code 401} answer, and take about the same time: Spring Security checks a stand-in hash when the
 *       account is unknown.</li>
 *   <li>A stored hash in an older format (bcrypt) is replaced by a PBKDF2 hash while the password is at hand.</li>
 *   <li>When the server's local-login policy is {@link LocalLoginPolicy#NOT_FOR_PROVIDER_ACCOUNTS}, a correct
 *       password of an account that connected a turned-on sign-in provider is refused with {@code 403}: that person
 *       signs in through the provider. Administrators keep their password, so a broken provider never locks the
 *       server's administration out. {@link #requireLocal(UserEntity, String)} applies the same rule to a passkey
 *       sign-in.</li>
 *   <li>A correct password clears the account's throttle count. The sign-in may still need a second step, so
 *       recording it as a success is left to {@link #signedIn(UserEntity, String)}, which the caller calls once
 *       the sign-in is complete.</li>
 * </ul>
 *
 * <p>The caller signs the browser in and changes the session id. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class PasswordSignIn {

    /**
     * Checks the password.
     */
    @NotNull
    private final AuthenticationManager authentication;

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Slows down guessing.
     */
    @NotNull
    private final SignInThrottle throttle;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Knows the local-login policy.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Stores the connected provider accounts.
     */
    @NotNull
    private final UserIdentityRepository identities;

    /**
     * Creates the service.
     *
     * @param authentication checks the password
     * @param users          stores accounts
     * @param throttle       slows down guessing
     * @param events         writes the security log
     * @param clock          the source of timestamps
     * @param settings       knows the local-login policy
     * @param identities     stores the connected provider accounts
     * @throws NullPointerException if an argument is {@code null}
     */
    public PasswordSignIn(@NotNull final AuthenticationManager authentication,
                          @NotNull final UserRepository users,
                          @NotNull final SignInThrottle throttle,
                          @NotNull final SecurityEvents events,
                          @NotNull final Clock clock,
                          @NotNull final ServerSettings settings,
                          @NotNull final UserIdentityRepository identities) {
        this.authentication = Objects.requireNonNull(authentication, "authentication");
        this.users = Objects.requireNonNull(users, "users");
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.identities = Objects.requireNonNull(identities, "identities");
    }

    /**
     * Refuses a sign-in with this server's own password or passkey when the account must use its provider.
     *
     * @param user   the account whose password or passkey checked out
     * @param method {@code password} or {@code passkey}, for the security log
     * @throws ApiException with status 403 if the local-login policy sends the account to its provider
     */
    @Transactional(readOnly = true)
    public void requireLocal(@NotNull final UserEntity user, @NotNull final String method) {
        if (this.settings.localLogin() != LocalLoginPolicy.NOT_FOR_PROVIDER_ACCOUNTS || user.administrator()
                || !this.identities.existsEnabledByUserId(user.id())) {
            return;
        }
        this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(user).detail("method", method)
                .detail("reason", "provider-only").recordAlone();
        throw ApiException.forbidden("This account signs in through its sign-in provider; use the provider's button "
                + "instead of the password");
    }

    /**
     * Checks a username and password.
     *
     * @param username the username, or {@code null} if the request has none
     * @param password the password, or {@code null} if the request has none
     * @param address  the network address of the attempt, or {@code null}
     * @return the account whose password it was
     * @throws ApiException with status 401 if the attempt fails, 403 if the account must sign in through its provider,
     *                      429 if it has to wait
     */
    @NotNull
    @Transactional
    public UserEntity signIn(@Nullable final String username,
                                 @Nullable final String password,
                                 @Nullable final String address) {
        final String name = Objects.requireNonNullElse(username, "");
        final UserEntity known = this.users.findByUsername(name).orElse(null);
        final Duration wait = this.throttle.wait(name, address);
        if (!wait.isZero()) {
            if (this.throttle.firstRefusal("password", name, address)) {
                this.events.event(SecurityEventKind.SIGN_IN_THROTTLED).subject(known).detail("method", "password")
                        .detail("retryAfterSeconds", Math.max(1, wait.plusMillis(999).toSeconds())).recordAlone();
            }
            throw ApiException.tooManyRequests("Too many failed sign-ins; try again in " + words(wait), wait);
        }
        try {
            this.authentication.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(name,
                    Objects.requireNonNullElse(password, "")));
        } catch (final AuthenticationException exception) {
            this.throttle.failed(name, address);
            this.events.event(SecurityEventKind.SIGN_IN_FAILED).subject(known).detail("method", "password")
                    .recordAlone();
            throw ApiException.unauthorized("The username or the password is wrong, or the account is disabled");
        }
        // A right password clears no count: only the finished sign-in does, after its second step.
        final UserEntity user = this.users.findByUsername(name)
                .orElseThrow(() -> ApiException.unauthorized("The account no longer exists"));
        this.requireLocal(user, "password");
        return user;
    }

    /**
     * Records a complete sign-in: when the person signed in, and a security log entry.
     *
     * @param user   the account
     * @param method how the sign-in was proven, such as {@code password}, {@code password+totp} or {@code passkey}
     */
    @Transactional
    public void signedIn(@NotNull final UserEntity user, @NotNull final String method) {
        this.signedIn(user, method, null);
    }

    /**
     * Records a complete sign-in that may have begun at a provider.
     *
     * @param user     the account
     * @param method   how the sign-in was proven, such as {@code provider} or {@code provider+totp}
     * @param provider the key of the provider it began at, or {@code null}
     */
    @Transactional
    public void signedIn(@NotNull final UserEntity user,
                         @NotNull final String method,
                         @Nullable final String provider) {
        this.users.recordSignIn(user.id(), this.clock.instant());
        this.events.event(SecurityEventKind.SIGN_IN_SUCCEEDED).self(user).detail("method", method)
                .detail("provider", provider).record();
    }

    /**
     * Says how long a wait is, for a refusal: whole seconds below two minutes, else whole minutes, rounded up.
     *
     * @param wait the wait
     * @return the words, such as {@code 42 seconds} or {@code 15 minutes}
     */
    @NotNull
    public static String words(@NotNull final Duration wait) {
        final long seconds = Math.max(1, wait.plusMillis(999).toSeconds());
        if (seconds < 120) {
            return seconds == 1 ? "1 second" : seconds + " seconds";
        }
        return (seconds + 59) / 60 + " minutes";
    }
}
