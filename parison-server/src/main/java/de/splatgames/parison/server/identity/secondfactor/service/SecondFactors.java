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
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.service.AccountService;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import de.splatgames.parison.server.identity.account.service.signin.SignInMethodSource;
import de.splatgames.parison.server.identity.account.service.signin.SignInMethods;
import de.splatgames.parison.server.identity.secondfactor.dto.SecondFactorViews;
import de.splatgames.parison.server.identity.secondfactor.persistence.SecondFactorDueEntity;
import de.splatgames.parison.server.identity.secondfactor.persistence.SecondFactorDueRepository;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.service.SecondFactorRequirement;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.security.authorization.AllRequiredFactorsAuthorizationManager;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * The second factors of an account together: what it has, what the server requires of it, and every change to them
 * with its rules and security log entries.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>A second factor is an authenticator app or a passkey. Recovery codes stand in for them and are made with the
 *       first second factor of an account that signs in with a password; without a second factor they are
 *       removed.</li>
 *   <li>The server's policy ({@link ServerSettings#secondFactor()}) requires one of administrators or of everyone. The
 *       grace period runs from the first sign-in at which it was required, and never from before the policy was last
 *       set; once it is over, the sign-in sets one up before it finishes.</li>
 *   <li>Removing the last second factor while one is required is refused, and so is removing a passkey that is the
 *       account's last way to sign in.</li>
 *   <li>Removing a factor, making new recovery codes and an administrator's removal of someone's factors need a
 *       fresh proof, a factor proven in the last {@link #FRESH} ({@link #requireFresh()}): a signed-in browser that was
 *       left open is not enough. The answer otherwise is {@code 403} with {@link ProblemType#CONFIRM_IDENTITY}. A
 *       password, a code of the app or a passkey counts for every account; a sign-in or confirmation through a
 *       provider counts only for an account that has none of them, since an account that has one confirms with it
 *       and must not be downgraded to "has a live session at the provider".</li>
 *   <li>Sensitive administration ({@link #requireSensitive()}) needs the same fresh proof and refuses API tokens.</li>
 * </ul>
 * The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class SecondFactors {

    /**
     * How long a proven factor counts as fresh.
     */
    public static final Duration FRESH = Duration.ofMinutes(10);

    /**
     * The method name of an authenticator code.
     */
    public static final String TOTP = "TOTP";

    /**
     * The method name of a passkey.
     */
    public static final String PASSKEY = "PASSKEY";

    /**
     * The method name of a recovery code.
     */
    public static final String RECOVERY_CODE = "RECOVERY_CODE";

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
     * Every way to sign in, for the last-way check.
     */
    @NotNull
    private final SignInMethods methods;

    /**
     * Gives an account its first password.
     */
    @NotNull
    private final AccountService accounts;

    /**
     * When accounts were first asked.
     */
    @NotNull
    private final SecondFactorDueRepository due;

    /**
     * Knows the policy.
     */
    @NotNull
    private final ServerSettings settings;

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
     * Grants when a password, a code of the app or a passkey was proven within {@link #FRESH}.
     */
    @NotNull
    private final AuthorizationManager<Object> fresh;

    /**
     * Grants when a sign-in or confirmation through a provider happened within {@link #FRESH}.
     */
    @NotNull
    private final AuthorizationManager<Object> freshProvider;

    /**
     * Creates the service.
     *
     * @param totp     the authenticator apps
     * @param codes    the recovery codes
     * @param passkeys the passkeys
     * @param methods  every way to sign in
     * @param accounts gives an account its first password
     * @param due      when accounts were first asked
     * @param settings knows the policy
     * @param events   writes the security log
     * @param clock    the source of time
     * @throws NullPointerException if an argument is {@code null}
     */
    @SuppressWarnings("unchecked")
    public SecondFactors(@NotNull final TotpFactor totp,
                         @NotNull final RecoveryCodes codes,
                         @NotNull final Passkeys passkeys,
                         @NotNull final SignInMethods methods,
                         @NotNull final AccountService accounts,
                         @NotNull final SecondFactorDueRepository due,
                         @NotNull final ServerSettings settings,
                         @NotNull final SecurityEvents events,
                         @NotNull final Clock clock) {
        this.totp = Objects.requireNonNull(totp, "totp");
        this.codes = Objects.requireNonNull(codes, "codes");
        this.passkeys = Objects.requireNonNull(passkeys, "passkeys");
        this.methods = Objects.requireNonNull(methods, "methods");
        this.accounts = Objects.requireNonNull(accounts, "accounts");
        this.due = Objects.requireNonNull(due, "due");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
        final List<AllRequiredFactorsAuthorizationManager<Object>> any = new ArrayList<>();
        for (final String factor : List.of(FactorGrantedAuthority.PASSWORD_AUTHORITY, BrowserSignIn.TOTP,
                FactorGrantedAuthority.WEBAUTHN_AUTHORITY)) {
            any.add(freshFactor(factor, clock));
        }
        this.fresh = AllRequiredFactorsAuthorizationManager.anyOf(
                any.toArray(AllRequiredFactorsAuthorizationManager[]::new));
        this.freshProvider = freshFactor(FactorGrantedAuthority.AUTHORIZATION_CODE_AUTHORITY, clock);
    }

    /**
     * Tells whether an account has a second factor: an authenticator app or a passkey.
     *
     * @param user the account
     * @return {@code true} if it has one
     */
    @Transactional(readOnly = true)
    public boolean has(@NotNull final UserEntity user) {
        return this.totp.enabled(user) || this.passkeys.count(user) > 0;
    }

    /**
     * Returns the factors an account can finish a password sign-in with.
     *
     * @param user the account
     * @return {@link #TOTP}, {@link #PASSKEY} and {@link #RECOVERY_CODE}, as far as it has them, in that order
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<String> methods(@NotNull final UserEntity user) {
        final List<String> found = new ArrayList<>(3);
        if (this.totp.enabled(user)) {
            found.add(TOTP);
        }
        if (this.passkeys.available() && this.passkeys.count(user) > 0) {
            found.add(PASSKEY);
        }
        if (!found.isEmpty() && this.codes.count(user).left() > 0) {
            found.add(RECOVERY_CODE);
        }
        return List.copyOf(found);
    }

    /**
     * Returns the factors an account can set up while signing in.
     *
     * @return {@link #TOTP}, and {@link #PASSKEY} when passkeys are available
     */
    @NotNull
    @Unmodifiable
    public List<String> setUpMethods() {
        return this.passkeys.available() ? List.of(TOTP, PASSKEY) : List.of(TOTP);
    }

    /**
     * Tells whether the server requires a second factor of an account.
     *
     * @param user the account
     * @return {@code true} if it does
     */
    @Transactional(readOnly = true)
    public boolean required(@NotNull final UserEntity user) {
        final SecondFactorRequirement requirement = this.settings.secondFactor().requirement();
        return requirement == SecondFactorRequirement.EVERYONE
                || (requirement == SecondFactorRequirement.ADMINISTRATORS && user.administrator());
    }

    /**
     * Decides what a correct password sign-in still needs.
     *
     * <p>When the server requires a factor the account lacks, the first such sign-in starts the grace period.
     *
     * @param user the account
     * @return the step, or empty when the sign-in is complete with the password
     */
    @NotNull
    @Transactional
    public Optional<PendingSignIn.Step> stepAfterPassword(@NotNull final UserEntity user) {
        if (!this.methods(user).isEmpty()) {
            return Optional.of(PendingSignIn.Step.SECOND_FACTOR);
        }
        if (!this.required(user)) {
            return Optional.empty();
        }
        final Instant deadline = this.deadline(user, true);
        return this.clock.instant().isBefore(deadline) ? Optional.empty()
                : Optional.of(PendingSignIn.Step.SET_UP_SECOND_FACTOR);
    }

    /**
     * Describes how an account signs in, for its owner.
     *
     * <p>The requirement concerns password sign-ins only: an account without a password signs in with a passkey
     * (itself a second factor) or through a provider (whose own second factor counts), so it is never told to set one
     * up.
     *
     * @param user the account
     * @return the description
     */
    @NotNull
    @Transactional(readOnly = true)
    public SecondFactorViews.Security security(@NotNull final UserEntity user) {
        final RecoveryCodes.Count count = this.codes.count(user);
        final boolean required = this.required(user) && user.passwordHash() != null;
        return new SecondFactorViews.Security(user.passwordHash() != null,
                new SecondFactorViews.TotpState(this.totp.enabled(user), this.totp.since(user).orElse(null)),
                new SecondFactorViews.RecoveryCodeCount(count.left(), count.total(), count.createdAt()),
                this.passkeys.list(user).stream().map(SecondFactors::view).toList(), this.passkeys.available(),
                required, required && !this.has(user) ? this.deadline(user, false) : null,
                this.methods.of(user).stream().filter(method -> "PROVIDER".equals(method.kind()))
                        .map(SignInMethodSource.Method::label).toList());
    }

    /**
     * Sets up an account's authenticator app, and makes its first recovery codes.
     *
     * @param user   the account
     * @param sealed the sealed secret of the setup
     * @param code   the code the person typed
     * @return the new recovery codes, or {@code null} when none were made
     * @throws ApiException with status 409 if the account has an app already, 422 if the code is wrong
     */
    @Nullable
    @Unmodifiable
    @Transactional
    public List<String> enableTotp(@NotNull final UserEntity user,
                                   @NotNull final String sealed,
                                   @NotNull final String code) {
        this.totp.enable(user, sealed, code);
        this.events.event(SecurityEventKind.SECOND_FACTOR_ADDED).self(user).detail("factor", "totp").record();
        return this.firstCodes(user);
    }

    /**
     * Adds a passkey to an account, and makes its first recovery codes when it signs in with a password.
     *
     * @param user    the account
     * @param options the options of the ceremony
     * @param body    the browser's answer
     * @return the passkey and the new recovery codes, or {@code null} codes when none were made
     * @throws ApiException with status 409 or 422 as {@link Passkeys#register(UserEntity,
     *                      PublicKeyCredentialCreationOptions, JsonNode)} says
     */
    @NotNull
    @Transactional
    public SecondFactorViews.AddedPasskey addPasskey(@NotNull final UserEntity user,
                                                     @NotNull final PublicKeyCredentialCreationOptions options,
                                                     @NotNull final JsonNode body) {
        final Passkeys.Passkey passkey = this.passkeys.register(user, options, body);
        this.events.event(SecurityEventKind.SECOND_FACTOR_ADDED).self(user).detail("factor", "passkey").record();
        return new SecondFactorViews.AddedPasskey(view(passkey), this.firstCodes(user));
    }

    /**
     * Renames a passkey of the signed-in person.
     *
     * @param user  the account
     * @param id    the credential id
     * @param label the new name
     * @return the passkey
     */
    @NotNull
    @Transactional
    public SecondFactorViews.Passkey renamePasskey(@NotNull final UserEntity user,
                                                   @NotNull final String id,
                                                   @Nullable final String label) {
        return view(this.passkeys.rename(user, id, label));
    }

    /**
     * Removes the signed-in person's authenticator app.
     *
     * @param user the account
     * @throws ApiException with status 403 without a fresh proof, 404 without an app, 409 if it is the last second
     *                      factor while one is required
     */
    @Transactional
    public void removeTotp(@NotNull final UserEntity user) {
        this.requireFresh();
        if (!this.totp.enabled(user)) {
            throw ApiException.notFound("Your account has no authenticator app");
        }
        if (this.passkeys.count(user) == 0) {
            this.requireOptional(user);
        }
        this.totp.remove(user);
        this.events.event(SecurityEventKind.SECOND_FACTOR_REMOVED).self(user).detail("factor", "totp").record();
        this.dropCodesWithoutFactor(user, user);
    }

    /**
     * Removes a passkey of the signed-in person.
     *
     * @param user the account
     * @param id   the credential id
     * @throws ApiException with status 403 without a fresh proof, 404 without such a passkey, 409 if it is the last
     *                      way to sign in, or the last second factor while one is required
     */
    @Transactional
    public void removePasskey(@NotNull final UserEntity user, @NotNull final String id) {
        this.requireFresh();
        this.passkeys.get(user, id);
        final boolean last = this.passkeys.count(user) == 1;
        if (last && this.methods.of(user).stream().map(SignInMethodSource.Method::kind)
                .allMatch(PASSKEY::equals)) {
            throw ApiException.conflict("This passkey is the only way you sign in. Set a password or add another "
                    + "passkey first");
        }
        if (last && !this.totp.enabled(user)) {
            this.requireOptional(user);
        }
        this.passkeys.remove(user, id);
        this.events.event(SecurityEventKind.SECOND_FACTOR_REMOVED).self(user).detail("factor", "passkey").record();
        this.dropCodesWithoutFactor(user, user);
    }

    /**
     * Makes new recovery codes for the signed-in person, replacing the old ones.
     *
     * @param user the account
     * @return the codes
     * @throws ApiException with status 403 without a fresh proof, 409 without a second factor
     */
    @NotNull
    @Unmodifiable
    @Transactional
    public List<String> regenerateCodes(@NotNull final UserEntity user) {
        this.requireFresh();
        if (!this.has(user)) {
            throw ApiException.conflict("Recovery codes come with an authenticator app or a passkey; set one up "
                    + "first");
        }
        final List<String> made = this.codes.create(user);
        this.events.event(SecurityEventKind.SECOND_FACTOR_ADDED).self(user).detail("factor", "recovery-codes")
                .record();
        return made;
    }

    /**
     * Removes every second factor of another person, for an administrator whose colleague lost theirs.
     *
     * @param administrator who removes them, a server administrator
     * @param person        whose factors go
     * @return how many factors were removed, per kind
     * @throws ApiException with status 403 if the actor is no administrator or has no fresh proof, 409 for the own
     *                      account
     */
    @NotNull
    @Transactional
    public Removed removeAllOf(@NotNull final UserEntity administrator, @NotNull final UserEntity person) {
        if (!administrator.administrator()) {
            throw ApiException.forbidden("Only server administrators remove other people's second factors");
        }
        if (administrator.id().equals(person.id())) {
            throw ApiException.conflict("Remove your own second factors on your account page");
        }
        this.requireFresh();
        final Removed removed = this.clear(person);
        if (removed.totp() > 0) {
            this.events.event(SecurityEventKind.SECOND_FACTOR_REMOVED).actor(administrator).subject(person)
                    .detail("factor", "totp").record();
        }
        if (removed.passkeys() > 0) {
            this.events.event(SecurityEventKind.SECOND_FACTOR_REMOVED).actor(administrator).subject(person)
                    .detail("factor", "passkey").detail("count", removed.passkeys()).record();
        }
        if (removed.recoveryCodes() > 0) {
            this.events.event(SecurityEventKind.SECOND_FACTOR_REMOVED).actor(administrator).subject(person)
                    .detail("factor", "recovery-codes").detail("count", removed.recoveryCodes()).record();
        }
        return removed;
    }

    /**
     * Removes every second factor of an account, without rules or security log entries.
     *
     * @param user the account
     * @return how many factors were removed, per kind
     */
    @NotNull
    @Transactional
    public Removed clear(@NotNull final UserEntity user) {
        return new Removed(this.totp.remove(user), this.passkeys.clear(user), this.codes.clear(user));
    }

    /**
     * Refuses unless the current request proved a factor within {@link #FRESH}.
     *
     * @throws ApiException with status 403 and {@link ProblemType#CONFIRM_IDENTITY} otherwise
     */
    @Transactional(readOnly = true)
    public void requireFresh() {
        this.requireFresh("this changes how your account signs in");
    }

    /**
     * Refuses a sensitive administrative change unless it comes from a browser that proved a factor within
     * {@link #FRESH}: creating API tokens, granting or taking administration, adding people, making one-time links,
     * changing an address, the server settings and the sign-in providers.
     *
     * <p>An API token never counts, however recently it was made: a leaked token must not be able to make more
     * tokens, administrators or links that outlive it.
     *
     * @throws ApiException with status 403 for a request with an API token, and with status 403 and
     *                      {@link ProblemType#CONFIRM_IDENTITY} without a fresh proof
     */
    @Transactional(readOnly = true)
    public void requireSensitive() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication != null && authentication.getDetails() instanceof CurrentUser.ApiTokenDetails) {
            throw ApiException.forbidden("This change is made in the browser, not with an API token");
        }
        this.requireFresh("this is a sensitive change");
    }

    /**
     * Calls {@link #requireSensitive()} when the current request comes from an active administrator; for anybody
     * else it does nothing, since the change itself refuses them (and nobody should confirm who they are only to
     * be told they may not).
     *
     * @throws ApiException with status 403 for an administrator's API token or without a fresh proof
     */
    @Transactional(readOnly = true)
    public void requireSensitiveAdministration() {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated()) {
            return;
        }
        final UserEntity user;
        try {
            user = this.accounts.find(authentication.getName());
        } catch (final ApiException gone) {
            return;
        }
        if (user.active() && user.administrator()) {
            this.requireSensitive();
        }
    }

    /**
     * Refuses unless the current request proved a factor within {@link #FRESH} that counts for its account.
     *
     * @param why what the change is, for the problem's detail
     * @throws ApiException with status 403 and {@link ProblemType#CONFIRM_IDENTITY} otherwise
     */
    private void requireFresh(@NotNull final String why) {
        final Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (this.fresh.authorize(() -> authentication, this).isGranted()) {
            return;
        }
        if (authentication != null && this.freshProvider.authorize(() -> authentication, this).isGranted()
                && this.providerOnly(authentication.getName())) {
            return;
        }
        throw ApiException.forbidden(ProblemType.CONFIRM_IDENTITY, "Confirm it is you first: " + why + ", and your "
                + "last sign-in or confirmation was more than " + FRESH.toMinutes() + " minutes ago");
    }

    /**
     * Tells whether an account has no password, no authenticator app and no passkey, so a provider is its only way
     * to prove who it is.
     *
     * @param username the account's login name
     * @return {@code true} if it signs in through providers only
     */
    @Transactional(readOnly = true)
    public boolean providerOnly(@NotNull final String username) {
        final UserEntity user;
        try {
            user = this.accounts.find(username);
        } catch (final ApiException gone) {
            return false;
        }
        return user.passwordHash() == null && !this.totp.enabled(user) && this.passkeys.count(user) == 0;
    }

    /**
     * Builds a check that one factor was proven within {@link #FRESH}.
     *
     * @param factor the factor's authority
     * @param clock  the source of time
     * @return the check
     */
    @NotNull
    private static AllRequiredFactorsAuthorizationManager<Object> freshFactor(@NotNull final String factor,
                                                                              @NotNull final Clock clock) {
        final AllRequiredFactorsAuthorizationManager<Object> manager = AllRequiredFactorsAuthorizationManager
                .builder().requireFactor(required -> required.authority(factor).validDuration(FRESH)).build();
        manager.setClock(clock);
        return manager;
    }

    /**
     * Returns the end of an account's grace period.
     *
     * @param user   the account
     * @param record whether to start the period now if it has not started
     * @return the deadline
     */
    @NotNull
    private Instant deadline(@NotNull final UserEntity user, final boolean record) {
        final Instant now = this.clock.instant();
        final Instant since = this.settings.secondFactorChangedAt().orElse(Instant.MIN);
        final Optional<SecondFactorDueEntity> row = this.due.findById(user.id());
        Instant asked = row.map(SecondFactorDueEntity::askedAt).filter(at -> !at.isBefore(since)).orElse(null);
        if (asked == null) {
            asked = now;
            if (record) {
                if (row.isPresent()) {
                    row.get().askAgain(now);
                } else {
                    this.due.save(new SecondFactorDueEntity(user.id(), now));
                }
            }
        }
        return asked.plus(this.settings.secondFactor().gracePeriod());
    }

    /**
     * Refuses to remove the last second factor of an account that must have one.
     *
     * @param user the account
     * @throws ApiException with status 409 if a second factor is required of it
     */
    private void requireOptional(@NotNull final UserEntity user) {
        if (this.required(user)) {
            throw ApiException.conflict("Your server requires a second factor, and this is your last one. Add "
                    + "another one first");
        }
    }

    /**
     * Gives an account without a password its first password, and makes its first recovery codes when it has a second
     * factor already, so that a password sign-in whose passkey is lost still has a way in.
     *
     * @param user        the current user
     * @param newPassword the new password
     * @return the new recovery codes, or {@code null} when none were made
     * @throws ApiException with status 403 without a fresh proof, 409 if the account has a password already, 422 if
     *                      the password breaks a rule
     */
    @Nullable
    @Unmodifiable
    @Transactional
    public List<String> setFirstPassword(@NotNull final UserEntity user, @Nullable final String newPassword) {
        this.requireFresh();
        final UserEntity stored = this.accounts.setFirstPassword(user, newPassword);
        return this.has(stored) ? this.firstCodes(stored) : null;
    }

    /**
     * Makes the first recovery codes of an account that signs in with a password and has none.
     *
     * @param user the account
     * @return the codes, or {@code null} when none were made
     */
    @Nullable
    @Unmodifiable
    private List<String> firstCodes(@NotNull final UserEntity user) {
        if (user.passwordHash() == null || this.codes.count(user).total() > 0) {
            return null;
        }
        final List<String> made = this.codes.create(user);
        this.events.event(SecurityEventKind.SECOND_FACTOR_ADDED).self(user).detail("factor", "recovery-codes")
                .record();
        return made;
    }

    /**
     * Removes the recovery codes of an account that no longer has a second factor.
     *
     * @param actor who removed the last factor
     * @param user  the account
     */
    private void dropCodesWithoutFactor(@NotNull final UserEntity actor, @NotNull final UserEntity user) {
        if (!this.has(user)) {
            final int removed = this.codes.clear(user);
            if (removed > 0) {
                this.events.event(SecurityEventKind.SECOND_FACTOR_REMOVED).actor(actor).subject(user)
                        .detail("factor", "recovery-codes").detail("count", removed).record();
            }
        }
    }

    /**
     * Turns a passkey into its response body.
     *
     * @param passkey the passkey
     * @return the body
     */
    @NotNull
    static SecondFactorViews.Passkey view(@NotNull final Passkeys.Passkey passkey) {
        return new SecondFactorViews.Passkey(passkey.id(), passkey.label(), passkey.createdAt(),
                passkey.lastUsedAt());
    }

    /**
     * How many second factors were removed from an account.
     *
     * @param totp          1 if its authenticator app was removed, else 0
     * @param passkeys      how many passkeys were removed
     * @param recoveryCodes how many recovery codes were removed
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Removed(int totp, int passkeys, int recoveryCodes) {
    }
}
