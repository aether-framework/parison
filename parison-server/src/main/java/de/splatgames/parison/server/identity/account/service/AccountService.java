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

package de.splatgames.parison.server.identity.account.service;

import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.Names;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserIdentityRepository;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.signin.LinkPurpose;
import de.splatgames.parison.server.identity.account.service.signin.OneTimeLinks;
import de.splatgames.parison.server.identity.account.service.signin.PasswordSignIn;
import de.splatgames.parison.server.identity.account.service.signin.Sessions;
import de.splatgames.parison.server.identity.account.service.signin.SignInThrottle;
import de.splatgames.parison.server.identity.account.service.signin.TokenService;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.service.ServerLocks;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates and changes user accounts.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>While no account exists, {@link #setup} creates the first administrator; afterwards it is refused. Two setups
 *       at the same time cannot both succeed: the setup runs under {@link ServerLocks.Lock#SETUP}.</li>
 *   <li>Only active administrators list, create and change accounts. There is no self-registration. An account
 *       created without a password is {@linkplain AccountState#INVITED invited}: its person completes it through an
 *       invitation link from {@link #createLink}.</li>
 *   <li>An administrator cannot revoke their own administration or disable themselves, and nobody can take
 *       administration from the last active administrator ({@link AdministratorGuard}).</li>
 *   <li>Disabling an account ends its sessions at once; enabling returns it to {@linkplain AccountState#ACTIVE
 *       active} if it can sign in, otherwise to {@linkplain AccountState#INVITED invited}.</li>
 *   <li>Changing the own password needs the current one, ends every other session of the account, and revokes its
 *       API tokens when asked to. Wrong current passwords count in {@link SignInThrottle}.</li>
 *   <li>Usernames and passwords follow {@link AccountRules}, display names follow {@link Names}.</li>
 *   <li>Every change writes a security log entry ({@link SecurityEvents}).</li>
 * </ul>
 *
 * <p>Every public method runs in its own transaction. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class AccountService {

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Hashes passwords.
     */
    @NotNull
    private final PasswordEncoder passwords;

    /**
     * Ends the sessions of an account.
     */
    @NotNull
    private final Sessions sessions;

    /**
     * Revokes tokens after a password change on request.
     */
    @NotNull
    private final TokenService tokens;

    /**
     * Creates invitation and reset links.
     */
    @NotNull
    private final OneTimeLinks links;

    /**
     * Keeps the last active administrator.
     */
    @NotNull
    private final AdministratorGuard guard;

    /**
     * Runs the setup alone.
     */
    @NotNull
    private final ServerLocks locks;

    /**
     * Stores the public address given at setup.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Counts wrong current passwords.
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
     * Stores the connected provider accounts.
     */
    @NotNull
    private final UserIdentityRepository identities;

    /**
     * Creates the service.
     *
     * @param users     stores accounts
     * @param passwords hashes passwords
     * @param sessions  ends the sessions of an account
     * @param tokens    revokes tokens after a password change on request
     * @param links     creates invitation and reset links
     * @param guard     keeps the last active administrator
     * @param locks     runs the setup alone
     * @param settings  stores the public address given at setup
     * @param throttle  counts wrong current passwords
     * @param events    writes the security log
     * @param clock     the source of timestamps
     * @param identities stores the connected provider accounts
     * @throws NullPointerException if an argument is {@code null}
     */
    public AccountService(@NotNull final UserRepository users,
                          @NotNull final PasswordEncoder passwords,
                          @NotNull final Sessions sessions,
                          @NotNull final TokenService tokens,
                          @NotNull final OneTimeLinks links,
                          @NotNull final AdministratorGuard guard,
                          @NotNull final ServerLocks locks,
                          @NotNull final ServerSettings settings,
                          @NotNull final SignInThrottle throttle,
                          @NotNull final SecurityEvents events,
                          @NotNull final Clock clock,
                          @NotNull final UserIdentityRepository identities) {
        this.users = Objects.requireNonNull(users, "users");
        this.passwords = Objects.requireNonNull(passwords, "passwords");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.links = Objects.requireNonNull(links, "links");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.locks = Objects.requireNonNull(locks, "locks");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        this.events = Objects.requireNonNull(events, "events");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.identities = Objects.requireNonNull(identities, "identities");
    }

    /**
     * Tells whether the server still needs its first administrator.
     *
     * @return {@code true} while no account exists
     */
    @Transactional(readOnly = true)
    public boolean setupRequired() {
        return this.users.count() == 0;
    }

    /**
     * Creates the first administrator, and stores the public address if one is given.
     *
     * @param username    the login name
     * @param displayName the name other users see
     * @param password    the password
     * @param publicUrl   the address people open the server at, or {@code null} or blank to set it later
     * @return the administrator
     * @throws ApiException with status 409 if an account exists already, 422 if a value breaks a rule
     */
    @NotNull
    @Transactional
    public UserEntity setup(@Nullable final String username,
                            @Nullable final String displayName,
                            @Nullable final String password,
                            @Nullable final String publicUrl) {
        if (publicUrl != null && !publicUrl.isBlank()) {
            ServerSettings.normalizePublicUrl(publicUrl);
        }
        this.locks.lock(ServerLocks.Lock.SETUP);
        if (!this.setupRequired()) {
            throw ApiException.conflict("Parison is already set up; ask an administrator for an account");
        }
        final UserEntity administrator = this.save(username, displayName, password, true);
        this.events.event(SecurityEventKind.SETUP_COMPLETED).self(administrator).record();
        this.settings.setUpPublicUrl(administrator, publicUrl);
        return administrator;
    }

    /**
     * Returns every account.
     *
     * @param actor the user asking
     * @return the accounts ordered by login name
     * @throws ApiException with status 403 if {@code actor} is no active administrator
     */
    @NotNull
    @Transactional(readOnly = true)
    public List<UserEntity> list(@NotNull final UserEntity actor) {
        requireAdministrator(actor);
        return this.users.findAllByOrderByUsernameAsc();
    }

    /**
     * Creates an account: active with a password, invited without one.
     *
     * @param actor         the administrator creating it
     * @param username      the login name
     * @param displayName   the name other users see
     * @param password      the initial password, or {@code null} for an invited account that its person completes
     *                      through an invitation link
     * @param administrator whether the new user administers the server; {@code null} means no
     * @return the new account
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 409 if the username is taken,
     *                      422 if a value breaks a rule
     */
    @NotNull
    @Transactional
    public UserEntity create(@NotNull final UserEntity actor,
                             @Nullable final String username,
                             @Nullable final String displayName,
                             @Nullable final String password,
                             @Nullable final Boolean administrator) {
        return this.create(actor, username, displayName, null, password, administrator);
    }

    /**
     * Creates an account with an email address: active with a password, invited without one.
     *
     * @param actor         the administrator creating it
     * @param username      the login name
     * @param displayName   the name other users see
     * @param email         the email address, or {@code null} or blank for none
     * @param password      the initial password, or {@code null} for an invited account
     * @param administrator whether the new user administers the server; {@code null} means no
     * @return the new account
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 409 if the username or the
     *                      email address is taken, 422 if a value breaks a rule
     */
    @NotNull
    @Transactional
    public UserEntity create(@NotNull final UserEntity actor,
                             @Nullable final String username,
                             @Nullable final String displayName,
                             @Nullable final String email,
                             @Nullable final String password,
                             @Nullable final Boolean administrator) {
        requireAdministrator(actor);
        final String checkedEmail = AccountRules.email(email);
        if (checkedEmail != null && this.users.findByEmail(checkedEmail).isPresent()) {
            throw ApiException.conflict("Another account has the address " + checkedEmail + "; one address belongs "
                    + "to one person");
        }
        final UserEntity created = this.save(username, displayName, password, Boolean.TRUE.equals(administrator));
        if (checkedEmail != null) {
            created.changeEmail(checkedEmail);
            this.users.saveAndFlush(created);
        }
        this.events.event(SecurityEventKind.ACCOUNT_CREATED).actor(actor).subject(created)
                .detail("state", created.state()).detail("administrator", created.administrator()).record();
        return created;
    }

    /**
     * Changes an account; every {@code null} value stays as it is.
     *
     * @param actor           the administrator changing it
     * @param username        the login name of the account
     * @param displayName     the new display name, or {@code null}
     * @param email           the new email address, an empty text to remove it, or {@code null} to keep it
     * @param administrator   whether the user administers the server, or {@code null}
     * @param disabled        whether the account is disabled, or {@code null}
     * @param expectedVersion the version the change is based on, or {@code null} if the request has none
     * @return the changed account
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if the account does not
     *                      exist, 409 if it changed since, if the change would lock the actor out, or if it would
     *                      leave the server without an active administrator or if another account has the email
     *                      address, 422 if a value is invalid
     */
    @NotNull
    @Transactional
    public UserEntity update(@NotNull final UserEntity actor,
                             @NotNull final String username,
                             @Nullable final String displayName,
                             @Nullable final String email,
                             @Nullable final Boolean administrator,
                             @Nullable final Boolean disabled,
                             @Nullable final Long expectedVersion) {
        requireAdministrator(actor);
        final long version = Names.requireVersion(expectedVersion);
        final UserEntity user = this.find(username);
        if (user.version() != version) {
            throw ApiException.conflict("The account was changed in the meantime (version " + user.version()
                    + ", expected " + version + "); reload it and try again");
        }
        final boolean self = user.id().equals(actor.id());
        if (self && (Boolean.FALSE.equals(administrator) || Boolean.TRUE.equals(disabled))) {
            throw ApiException.conflict("You cannot revoke your own administration or disable yourself; ask another "
                    + "administrator");
        }
        if (Boolean.FALSE.equals(administrator) && user.administrator()) {
            this.guard.requireAnother(actor, user, AdministratorGuard.Change.REVOKE);
        } else if (Boolean.TRUE.equals(disabled) && user.state() != AccountState.DISABLED) {
            this.guard.requireAnother(actor, user, AdministratorGuard.Change.DISABLE);
        }
        final String checkedName = displayName == null ? null : Names.require("display name", displayName);
        if (checkedName != null && !checkedName.equals(user.displayName())) {
            user.changeDisplayName(checkedName);
            this.events.event(SecurityEventKind.ACCOUNT_RENAMED).actor(actor).subject(user).record();
        }
        if (email != null) {
            this.changeEmail(actor, user, AccountRules.email(email));
        }
        if (administrator != null && administrator != user.administrator()) {
            user.changeAdministrator(administrator);
            this.events.event(administrator ? SecurityEventKind.ADMINISTRATOR_GRANTED
                    : SecurityEventKind.ADMINISTRATOR_REVOKED).actor(actor).subject(user).record();
        }
        if (Boolean.TRUE.equals(disabled) && user.state() != AccountState.DISABLED) {
            user.changeState(AccountState.DISABLED);
            final int ended = this.sessions.endAll(user.username());
            this.events.event(SecurityEventKind.ACCOUNT_DISABLED).actor(actor).subject(user)
                    .detail("endedSessions", ended).record();
        } else if (Boolean.FALSE.equals(disabled) && user.state() == AccountState.DISABLED) {
            user.changeState(enabledState(user, this.identities.existsByUserId(user.id())));
            this.events.event(SecurityEventKind.ACCOUNT_ENABLED).actor(actor).subject(user)
                    .detail("state", user.state()).record();
        }
        return this.users.saveAndFlush(user);
    }

    /**
     * Changes the password of the current user, ending every other session of the account.
     *
     * @param user            the current user
     * @param currentPassword the current password, to prove it is really them
     * @param newPassword     the new password
     * @param keepSessionId   the id of the session that asks, which stays signed in, or {@code null} to end every
     *                        session (a request with an API token)
     * @param revokeTokens    whether to revoke every personal API token of the account as well
     * @param address         the network address of the request, for the throttle, or {@code null}
     * @throws ApiException with status 422 if the current password is wrong or the new one breaks a rule, 429 if too
     *                      many wrong current passwords were sent recently
     */
    @Transactional
    public void changePassword(@NotNull final UserEntity user,
                               @Nullable final String currentPassword,
                               @Nullable final String newPassword,
                               @Nullable final String keepSessionId,
                               final boolean revokeTokens,
                               @Nullable final String address) {
        final UserEntity stored = this.find(user.username());
        this.requireCurrentPassword(stored, currentPassword, address);
        stored.changePassword(this.passwords.encode(AccountRules.requirePassword(newPassword, stored.username())));
        this.users.saveAndFlush(stored);
        final int ended = keepSessionId == null ? this.sessions.endAll(stored.username())
                : this.sessions.endOthers(stored.username(), keepSessionId);
        final int revoked = revokeTokens ? this.tokens.revokeAll(stored, stored) : 0;
        this.events.event(SecurityEventKind.PASSWORD_CHANGED).self(stored).detail("endedSessions", ended)
                .detail("revokedTokens", revoked).record();
    }

    /**
     * Gives an account that signs in without a password, with a passkey or a provider, its first password.
     *
     * <p>No credential is replaced, so no session ends and no token is revoked. The caller has checked that the
     * person proved a factor recently, because a password is a new way into the account.
     *
     * @param user        the current user
     * @param newPassword the new password
     * @return the changed account
     * @throws ApiException with status 409 if the account has a password already, 422 if the password breaks a rule
     */
    @NotNull
    @Transactional
    public UserEntity setFirstPassword(@NotNull final UserEntity user, @Nullable final String newPassword) {
        final UserEntity stored = this.find(user.username());
        if (stored.passwordHash() != null) {
            throw ApiException.conflict("Your account has a password already; change it with your current password");
        }
        stored.changePassword(this.passwords.encode(AccountRules.requirePassword(newPassword, stored.username())));
        this.users.saveAndFlush(stored);
        this.events.event(SecurityEventKind.PASSWORD_CHANGED).self(stored).detail("first", true)
                .detail("endedSessions", 0).detail("revokedTokens", 0).record();
        return stored;
    }

    /**
     * Changes the email address of the current user.
     *
     * <p>The address decides where reset links go, so the current password is needed, as for a new password.
     *
     * @param user            the current user
     * @param email           the new address, or {@code null} or blank to remove it
     * @param currentPassword the current password, to prove it is really them
     * @param address         the network address of the request, for the throttle, or {@code null}
     * @return the changed account
     * @throws ApiException with status 409 if another account has the address, 422 if the current password is wrong
     *                      or the address is invalid, 429 if too many wrong current passwords were sent recently
     */
    @NotNull
    @Transactional
    public UserEntity changeOwnEmail(@NotNull final UserEntity user,
                                     @Nullable final String email,
                                     @Nullable final String currentPassword,
                                     @Nullable final String address) {
        final UserEntity stored = this.find(user.username());
        final String checked = AccountRules.email(email);
        this.requireCurrentPassword(stored, currentPassword, address);
        this.changeEmail(stored, stored, checked);
        return this.users.saveAndFlush(stored);
    }

    /**
     * Creates an invitation or reset link into an account.
     *
     * @param actor    the administrator
     * @param username the login name of the account
     * @param purpose  {@link LinkPurpose#INVITE} for an invited account, {@link LinkPurpose#RESET} for an active one
     * @return the link with its token, shown only this once
     * @throws ApiException with status 403 if {@code actor} is no active administrator, 404 if the account does not
     *                      exist, 409 if its state does not fit the purpose or it is a reset link for the actor's
     *                      own account, 422 if the purpose is missing or is {@link LinkPurpose#RECOVERY}, which only
     *                      the host creates
     */
    @NotNull
    @Transactional
    public OneTimeLinks.CreatedLink createLink(@NotNull final UserEntity actor,
                                               @NotNull final String username,
                                               @Nullable final LinkPurpose purpose) {
        requireAdministrator(actor);
        if (purpose == null || purpose == LinkPurpose.RECOVERY) {
            throw ApiException.invalid("The purpose is missing or invalid; use INVITE or RESET");
        }
        final UserEntity user = this.find(username);
        if (purpose == LinkPurpose.RESET && user.id().equals(actor.id())) {
            throw ApiException.conflict("A reset link is not for your own account; change your password on your "
                    + "account page, which asks for the current one");
        }
        return this.links.create(user, purpose, actor, this.events.currentVia(), null);
    }

    /**
     * Returns an account by login name.
     *
     * @param username the login name
     * @return the account
     * @throws ApiException with status 404 if no account has that name
     */
    @NotNull
    @Transactional(readOnly = true)
    public UserEntity find(@NotNull final String username) {
        return this.users.findByUsername(username)
                .orElseThrow(() -> ApiException.notFound("There is no user " + username));
    }

    /**
     * Returns the state a disabled account returns to when it is enabled: active if it can sign in, invited if its
     * person never completed it.
     *
     * @param user      the account
     * @param connected whether the account connected a sign-in provider, which counts like a password
     * @return {@link AccountState#ACTIVE} if the account has a password, a connected provider, or was signed in with
     *         before (such as with a passkey alone), otherwise {@link AccountState#INVITED}
     */
    @NotNull
    public static AccountState enabledState(@NotNull final UserEntity user, final boolean connected) {
        return user.passwordHash() != null || connected || user.lastSignInAt() != null ? AccountState.ACTIVE
                : AccountState.INVITED;
    }

    /**
     * Sets the email address of an account, refusing an address another account has.
     *
     * @param actor who changes it
     * @param user  the account
     * @param email the checked address in lower case, or {@code null} to remove it
     * @throws ApiException with status 409 if another account has the address
     */
    private void changeEmail(@NotNull final UserEntity actor,
                             @NotNull final UserEntity user,
                             @Nullable final String email) {
        if (Objects.equals(email, user.email())) {
            return;
        }
        if (email != null && this.users.findByEmail(email).filter(other -> !other.id().equals(user.id()))
                .isPresent()) {
            throw ApiException.conflict("Another account has the address " + email + "; one address belongs to one "
                    + "person");
        }
        user.changeEmail(email);
        this.events.event(SecurityEventKind.EMAIL_CHANGED).actor(actor).subject(user)
                .detail("change", email == null ? "removed" : "set").record();
    }

    /**
     * Checks the current password of an account, counting a wrong one in the throttle.
     *
     * @param user            the account
     * @param currentPassword the password sent
     * @param address         the network address of the request, or {@code null}
     * @throws ApiException with status 422 if the password is wrong or the account has none, 429 if too many wrong
     *                      passwords were sent recently
     */
    private void requireCurrentPassword(@NotNull final UserEntity user,
                                        @Nullable final String currentPassword,
                                        @Nullable final String address) {
        final Duration wait = this.throttle.wait(user.username(), address);
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many wrong passwords; try again in " + PasswordSignIn.words(wait),
                    wait);
        }
        final String hash = user.passwordHash();
        if (currentPassword == null || hash == null || !this.passwords.matches(currentPassword, hash)) {
            this.throttle.failed(user.username(), address);
            throw ApiException.invalid("The current password is wrong");
        }
    }

    /**
     * Checks and stores a new account.
     *
     * @param username      the login name
     * @param displayName   the display name
     * @param password      the password, or {@code null} for an invited account
     * @param administrator whether the user administers the server
     * @return the account
     * @throws ApiException with status 409 if the username is taken, 422 if a value breaks a rule
     */
    @NotNull
    private UserEntity save(@Nullable final String username,
                            @Nullable final String displayName,
                            @Nullable final String password,
                            final boolean administrator) {
        final String checkedName = AccountRules.requireUsername(username);
        final String checkedDisplayName = Names.require("display name", displayName);
        final String hash = password == null ? null
                : this.passwords.encode(AccountRules.requirePassword(password, checkedName));
        if (this.users.findByUsername(checkedName).isPresent()) {
            throw ApiException.conflict("The username " + checkedName + " is taken");
        }
        return this.users.saveAndFlush(new UserEntity(UUID.fromString(OrderedIds.next(this.clock)), checkedName,
                checkedDisplayName, hash, administrator, this.clock.instant()));
    }

    /**
     * Checks that a user administers the server.
     *
     * @param actor the user
     * @throws ApiException with status 403 if the user is no active administrator
     */
    private static void requireAdministrator(@NotNull final UserEntity actor) {
        if (!actor.active() || !actor.administrator()) {
            throw ApiException.forbidden("Only administrators manage accounts");
        }
    }
}
