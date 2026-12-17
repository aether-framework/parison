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

import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.identity.account.persistence.AccountLinkEntity;
import de.splatgames.parison.server.identity.account.persistence.AccountLinkRepository;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.AccountRules;
import de.splatgames.parison.server.identity.account.service.AccountState;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventVia;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Creates and redeems one-time links: invitations, password resets and recoveries.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>A link carries a token of {@value #TOKEN_BYTES} random bytes from {@link SecureRandom}, written in Base64url.
 *       Only its SHA-256 hash is stored; the token itself exists only in the {@link CreatedLink} returned once.</li>
 *   <li>A link works once: {@link #redeem} locks it, checks it and marks it used in one transaction, so two
 *       redemptions of the same link at the same time let exactly one through.</li>
 *   <li>A link expires after its {@linkplain LinkPurpose#lifetime() purpose's lifetime} unless the creator names
 *       another one. A new link cancels the account's earlier open links of the same purpose, so only the newest
 *       works.</li>
 *   <li>{@link LinkPurpose#INVITE} leads only into an {@linkplain AccountState#INVITED invited} account,
 *       {@link LinkPurpose#RESET} and {@link LinkPurpose#RECOVERY} only into an {@linkplain AccountState#ACTIVE
 *       active} one. A disabled account's links stop working.</li>
 *   <li>Redeeming makes an invited account active and ends every session of the account. It never removes a second
 *       factor.</li>
 *   <li>Every creation, cancellation, redemption and refusal of an existing link writes a security log entry. An
 *       unknown token writes none, but counts as a failure of the address in {@link SignInThrottle}, so tokens
 *       cannot be guessed at speed.</li>
 * </ul>
 *
 * <p>The service does not check who may create a link; its callers do (an administrator in the interface, the
 * operator on the host). The service is thread-safe.
 *
 * <h2>Completing an account</h2>
 * <p>{@link #redeemWithPassword} completes the account with a password. Other ways (a passkey, a sign-in provider)
 * call {@link #redeem} with their own {@link Completion}, which runs inside the redemption's transaction:
 *
 * <pre>{@code
 * links.redeem(token, address, (user, purpose) -> {
 *     identities.bind(user, identity);
 *     return "provider";
 * });
 * }</pre>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see LinkPurpose
 */
@Service
public class OneTimeLinks {

    /**
     * The number of random bytes of a token: 256 bits.
     */
    public static final int TOKEN_BYTES = 32;

    /**
     * The longest lifetime a creator may choose.
     */
    public static final Duration MAX_LIFETIME = Duration.ofDays(30);

    /**
     * The random source of tokens.
     */
    private static final SecureRandom RANDOM = new SecureRandom();

    /**
     * Stores the links.
     */
    @NotNull
    private final AccountLinkRepository links;

    /**
     * Stores accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Ends the sessions of a redeemed account.
     */
    @NotNull
    private final Sessions sessions;

    /**
     * Revokes the tokens of a redeemed account on request.
     */
    @NotNull
    private final TokenService tokens;

    /**
     * Slows down guessing of tokens.
     */
    @NotNull
    private final SignInThrottle throttle;

    /**
     * Knows the public address the links start with.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Hashes new passwords.
     */
    @NotNull
    private final PasswordEncoder passwords;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param links     stores the links
     * @param users     stores accounts
     * @param sessions  ends the sessions of a redeemed account
     * @param tokens    revokes the tokens of a redeemed account on request
     * @param throttle  slows down guessing of tokens
     * @param settings  knows the public address
     * @param events    writes the security log
     * @param passwords hashes new passwords
     * @param clock     the source of timestamps
     * @throws NullPointerException if an argument is {@code null}
     */
    public OneTimeLinks(@NotNull final AccountLinkRepository links,
                        @NotNull final UserRepository users,
                        @NotNull final Sessions sessions,
                        @NotNull final TokenService tokens,
                        @NotNull final SignInThrottle throttle,
                        @NotNull final ServerSettings settings,
                        @NotNull final SecurityEvents events,
                        @NotNull final PasswordEncoder passwords,
                        @NotNull final Clock clock) {
        this.links = Objects.requireNonNull(links, "links");
        this.users = Objects.requireNonNull(users, "users");
        this.sessions = Objects.requireNonNull(sessions, "sessions");
        this.tokens = Objects.requireNonNull(tokens, "tokens");
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.events = Objects.requireNonNull(events, "events");
        this.passwords = Objects.requireNonNull(passwords, "passwords");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Creates a link into an account, cancelling the account's earlier open links of the same purpose.
     *
     * @param user     the account the link leads into
     * @param purpose  what the link is for
     * @param creator  who creates it, or {@code null} on the host
     * @param via      through what it is created; {@link SecurityEventVia#HOST} on the host
     * @param lifetime how long it works, or {@code null} for the purpose's {@linkplain LinkPurpose#lifetime()
     *                 default}; at most {@link #MAX_LIFETIME}
     * @return the link with its token, which is never available again
     * @throws ApiException with status 409 if the account's state does not fit the purpose, 422 if the lifetime is
     *                      not positive or longer than {@link #MAX_LIFETIME}
     * @throws NullPointerException if {@code user}, {@code purpose} or {@code via} is {@code null}
     */
    @NotNull
    @Transactional
    public CreatedLink create(@NotNull final UserEntity user,
                              @NotNull final LinkPurpose purpose,
                              @Nullable final UserEntity creator,
                              @NotNull final SecurityEventVia via,
                              @Nullable final Duration lifetime) {
        Objects.requireNonNull(user, "user");
        Objects.requireNonNull(purpose, "purpose");
        Objects.requireNonNull(via, "via");
        final Duration life = lifetime == null ? purpose.lifetime() : lifetime;
        if (life.isNegative() || life.isZero() || life.compareTo(MAX_LIFETIME) > 0) {
            throw ApiException.invalid("A link lasts more than nothing and at most " + MAX_LIFETIME.toDays()
                    + " days");
        }
        requireFitting(user, purpose);
        final Instant now = this.clock.instant();
        for (final AccountLinkEntity earlier : this.links
                .findByUserIdAndPurposeAndUsedAtIsNullAndCanceledAtIsNullOrderByCreatedAtAsc(user.id(), purpose)) {
            earlier.cancel(now);
            this.events.event(SecurityEventKind.LINK_CANCELED).actor(creator).subject(user).via(via)
                    .detail("purpose", purpose).detail("reason", "replaced").record();
        }
        final byte[] secret = new byte[TOKEN_BYTES];
        RANDOM.nextBytes(secret);
        final String token = Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        final Instant expires = now.plus(life);
        final AccountLinkEntity link = this.links.save(new AccountLinkEntity(UUID.fromString(OrderedIds.next(
                this.clock)), user.id(), purpose, TokenService.hash(token), creator == null ? null : creator.id(),
                via.name(), now, expires));
        this.events.event(SecurityEventKind.LINK_CREATED).actor(creator).subject(user).via(via)
                .detail("purpose", purpose).detail("expiresAt", expires).record();
        final Optional<String> base = this.settings.publicUrl().map(Object::toString);
        return new CreatedLink(link.id(), purpose, base.orElse("") + purpose.path() + token, base.isPresent(),
                expires);
    }

    /**
     * Returns the open links of an account, expired ones excluded.
     *
     * @param user the account
     * @return the links, oldest first
     * @throws NullPointerException if {@code user} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<OpenLink> open(@NotNull final UserEntity user) {
        final Instant now = this.clock.instant();
        return this.links.findByUserIdAndUsedAtIsNullAndCanceledAtIsNullOrderByCreatedAtAsc(
                        Objects.requireNonNull(user, "user").id()).stream().filter(link -> link.open(now))
                .map(link -> new OpenLink(link.id(), link.purpose(), link.createdBy() == null ? null
                        : this.users.findById(link.createdBy()).orElse(null), link.createdAt(), link.expiresAt()))
                .toList();
    }

    /**
     * Cancels the open links of an account with a purpose, for example an invitation that is taken back.
     *
     * @param user    the account
     * @param purpose the purpose
     * @param actor   who cancels them, or {@code null} on the host
     * @return the number of canceled links
     * @throws NullPointerException if {@code user} or {@code purpose} is {@code null}
     */
    @Transactional
    public int cancel(@NotNull final UserEntity user,
                      @NotNull final LinkPurpose purpose,
                      @Nullable final UserEntity actor) {
        final Instant now = this.clock.instant();
        final List<AccountLinkEntity> open = this.links
                .findByUserIdAndPurposeAndUsedAtIsNullAndCanceledAtIsNullOrderByCreatedAtAsc(
                        Objects.requireNonNull(user, "user").id(), Objects.requireNonNull(purpose, "purpose"));
        for (final AccountLinkEntity link : open) {
            link.cancel(now);
            this.events.event(SecurityEventKind.LINK_CANCELED).actor(actor).subject(user).detail("purpose", purpose)
                    .detail("reason", "canceled").record();
        }
        return open.size();
    }

    /**
     * Describes the link a token belongs to, for the page the link opens, without using it.
     *
     * @param token   the token from the link
     * @param address the network address asking, or {@code null}
     * @return what the link is for and whom it leads to
     * @throws ApiException with status 404 if no link has the token, 410 if the link no longer works, 429 if the
     *                      address guessed too many tokens recently
     * @throws NullPointerException if {@code token} is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public Pending inspect(@NotNull final String token, @Nullable final String address) {
        final AccountLinkEntity link = this.find(token, address, false);
        final UserEntity user = this.users.findById(link.userId())
                .orElseThrow(() -> ApiException.notFound(ProblemType.LINK_UNKNOWN, "This link leads nowhere"));
        this.requireWorking(link, user, false);
        final UserEntity creator = link.createdBy() == null ? null
                : this.users.findById(link.createdBy()).orElse(null);
        return new Pending(link.purpose(), user, creator, link.expiresAt());
    }

    /**
     * Redeems a link: checks it, lets the completion finish the account, marks the link used, makes an invited
     * account active and ends every session of the account, all in one transaction.
     *
     * @param token      the token from the link
     * @param address    the network address redeeming it, or {@code null}
     * @param completion finishes the account, for example by setting its password
     * @return the account, active
     * @throws ApiException with status 404 if no link has the token, 410 if it no longer works, 429 if the address
     *                      guessed too many tokens recently, or whatever the completion throws
     * @throws NullPointerException if {@code token} or {@code completion} is {@code null}
     */
    @NotNull
    @Transactional
    public UserEntity redeem(@NotNull final String token,
                             @Nullable final String address,
                             @NotNull final Completion completion) {
        Objects.requireNonNull(completion, "completion");
        final AccountLinkEntity link = this.find(token, address, true);
        final UserEntity user = this.users.findById(link.userId())
                .orElseThrow(() -> ApiException.notFound(ProblemType.LINK_UNKNOWN, "This link leads nowhere"));
        this.requireWorking(link, user, true);
        final String method = completion.complete(user, link.purpose());
        link.use(this.clock.instant());
        if (user.state() == AccountState.INVITED) {
            user.changeState(AccountState.ACTIVE);
        }
        this.users.saveAndFlush(user);
        final int ended = this.sessions.endAll(user.username());
        this.events.event(SecurityEventKind.LINK_REDEEMED).self(user).detail("purpose", link.purpose())
                .detail("method", method).detail("endedSessions", ended).record();
        return user;
    }

    /**
     * Redeems a link by choosing a password.
     *
     * @param token        the token from the link
     * @param address      the network address redeeming it, or {@code null}
     * @param password     the new password
     * @param revokeTokens whether to revoke every personal API token of the account as well; a reset always revokes
     *                     them, since a reset is how a person takes a compromised account back
     * @return the account, active, with its new password
     * @throws ApiException with status 404 if no link has the token, 410 if it no longer works, 422 if the password
     *                      breaks a rule of {@link AccountRules}, 429 if the address guessed too many tokens recently
     * @throws NullPointerException if {@code token} is {@code null}
     */
    @NotNull
    @Transactional
    public UserEntity redeemWithPassword(@NotNull final String token,
                                         @Nullable final String address,
                                         @Nullable final String password,
                                         final boolean revokeTokens) {
        return this.redeem(token, address, (user, purpose) -> {
            user.changePassword(this.passwords.encode(AccountRules.requirePassword(password, user.username())));
            final int revoked = revokeTokens || purpose == LinkPurpose.RESET ? this.tokens.revokeAll(user, user) : 0;
            this.events.event(SecurityEventKind.PASSWORD_SET_BY_LINK).self(user).detail("purpose", purpose)
                    .detail("revokedTokens", revoked).record();
            return "password";
        });
    }

    /**
     * Finds the link of a token, checking the throttle first.
     *
     * @param token   the token
     * @param address the network address, or {@code null}
     * @param lock    whether to lock the link until the transaction ends
     * @return the link
     * @throws ApiException with status 404 if no link has the token, 429 if the address has to wait
     */
    @NotNull
    private AccountLinkEntity find(@NotNull final String token, @Nullable final String address, final boolean lock) {
        Objects.requireNonNull(token, "token");
        final Duration wait = this.throttle.wait(null, address);
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many unknown links were tried from this address; try again in "
                    + PasswordSignIn.words(wait), wait);
        }
        final String hash = TokenService.hash(token);
        final Optional<AccountLinkEntity> link = lock ? this.links.lockByTokenHash(hash)
                : this.links.findByTokenHash(hash);
        if (link.isEmpty()) {
            this.throttle.failed(null, address);
            throw ApiException.notFound(ProblemType.LINK_UNKNOWN,
                    "This link is not known; check that it was copied completely");
        }
        return link.get();
    }

    /**
     * Checks that a link still works and fits its account.
     *
     * @param link   the link
     * @param user   its account
     * @param record whether to write a refusal to the security log
     * @throws ApiException with status 410 if it was used, canceled or expired, or its account is disabled or does
     *                      not fit the purpose any more
     */
    private void requireWorking(@NotNull final AccountLinkEntity link,
                                @NotNull final UserEntity user,
                                final boolean record) {
        final Instant now = this.clock.instant();
        final String reason;
        final String detail;
        final ProblemType type;
        if (link.usedAt() != null) {
            type = ProblemType.LINK_USED;
            reason = "used";
            detail = "This link was used already; a link works once. Ask for a new one.";
        } else if (link.canceledAt() != null) {
            type = ProblemType.LINK_CANCELED;
            reason = "canceled";
            detail = "This link was replaced by a newer one or taken back. Use the newest link, or ask for a new one.";
        } else if (!now.isBefore(link.expiresAt())) {
            type = ProblemType.LINK_EXPIRED;
            reason = "expired";
            detail = "This link has expired. Ask for a new one.";
        } else if (user.state() == AccountState.DISABLED) {
            type = ProblemType.LINK_DISABLED;
            reason = "disabled";
            detail = "The account this link leads into is disabled. Ask an administrator.";
        } else if (!fits(user, link.purpose())) {
            type = ProblemType.LINK_MISMATCH;
            reason = "state";
            detail = link.purpose() == LinkPurpose.INVITE ? "This invitation was accepted already; sign in instead."
                    : "This account has not accepted its invitation yet; use the invitation link.";
        } else {
            return;
        }
        if (record) {
            this.events.event(SecurityEventKind.LINK_REFUSED).subject(user).detail("purpose", link.purpose())
                    .detail("reason", reason).recordAlone();
        }
        throw ApiException.gone(type, detail);
    }

    /**
     * Checks that an account's state fits a purpose.
     *
     * @param user    the account
     * @param purpose the purpose
     * @throws ApiException with status 409 if it does not
     */
    private static void requireFitting(@NotNull final UserEntity user, @NotNull final LinkPurpose purpose) {
        if (user.state() == AccountState.DISABLED) {
            throw ApiException.conflict("The account " + user.username() + " is disabled; enable it first");
        }
        if (!fits(user, purpose)) {
            throw ApiException.conflict(purpose == LinkPurpose.INVITE
                    ? "The account " + user.username() + " accepted its invitation already; create a reset link instead"
                    : "The account " + user.username() + " has not accepted its invitation yet; create a new "
                    + "invitation instead");
        }
    }

    /**
     * Tells whether an account's state fits a purpose.
     *
     * @param user    the account
     * @param purpose the purpose
     * @return {@code true} for an invited account and an invitation, or an active account and a reset or recovery
     */
    private static boolean fits(@NotNull final UserEntity user, @NotNull final LinkPurpose purpose) {
        return purpose == LinkPurpose.INVITE ? user.state() == AccountState.INVITED
                : user.state() == AccountState.ACTIVE;
    }

    /**
     * Finishes an account while its link is redeemed, inside the redemption's transaction.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @FunctionalInterface
    public interface Completion {

        /**
         * Finishes the account, for example by setting its password or binding a provider identity.
         *
         * @param user    the account, still in its state before the redemption
         * @param purpose what the link is for
         * @return how the account was finished, for the security log, such as {@code password}
         * @throws ApiException to refuse the redemption; the link then stays open
         */
        @NotNull
        String complete(@NotNull final UserEntity user, @NotNull final LinkPurpose purpose);
    }

    /**
     * A link that was just created, with its token. It is never available again.
     *
     * @param id        the link id
     * @param purpose   what it is for
     * @param url       the link to pass on: the public address followed by the page and the token, or only the page
     *                  and the token if the public address is not set
     * @param absolute  whether {@code url} starts with the public address
     * @param expiresAt when it stops working
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record CreatedLink(@NotNull UUID id,
                              @NotNull LinkPurpose purpose,
                              @NotNull String url,
                              boolean absolute,
                              @NotNull Instant expiresAt) {

        /**
         * Returns a bounded description without the link, so the token never reaches a log.
         *
         * @return the description
         */
        @NotNull
        @Override
        public String toString() {
            return "CreatedLink[" + this.id + ", " + this.purpose + ", expires " + this.expiresAt + "]";
        }
    }

    /**
     * An open link of an account, without its token.
     *
     * @param id        the link id
     * @param purpose   what it is for
     * @param creator   who created it, or {@code null} for the host or a deleted account
     * @param createdAt when it was created
     * @param expiresAt when it stops working
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record OpenLink(@NotNull UUID id,
                           @NotNull LinkPurpose purpose,
                           @Nullable UserEntity creator,
                           @NotNull Instant createdAt,
                           @NotNull Instant expiresAt) {
    }

    /**
     * What a working link is for and whom it leads to.
     *
     * @param purpose   what it is for
     * @param user      the account it leads into
     * @param creator   who created it, or {@code null} for the host or a deleted account
     * @param expiresAt when it stops working
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Pending(@NotNull LinkPurpose purpose,
                          @NotNull UserEntity user,
                          @Nullable UserEntity creator,
                          @NotNull Instant expiresAt) {
    }
}
