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
import de.splatgames.parison.server.identity.account.persistence.AccountLinkRepository;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.account.service.AccountRules;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventVia;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.mail.service.MailMessage;
import de.splatgames.parison.server.platform.mail.service.MailTexts;
import de.splatgames.parison.server.platform.mail.service.Mailer;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Emails a reset link to a person who forgot their password, when they ask on the sign-in page.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>It works only when emails can carry links ({@link Mailer#linksPossible()}); otherwise the person asks an
 *       administrator, who creates a reset link to pass on.</li>
 *   <li>The person names their account by login name or by email address. Only an active account with an email
 *       address gets a link, at most one every {@link #COOLDOWN}, so nobody can flood a mailbox.</li>
 *   <li>The request is answered before anything is looked up: the lookup, the link and the email happen on a
 *       background thread. The answer and its timing are therefore the same whether or not the account exists.</li>
 *   <li>The link is an ordinary {@linkplain LinkPurpose#RESET reset link}: it replaces an older one, works once, for
 *       an hour, ends every session when it is used and keeps a second factor.</li>
 * </ul>
 *
 * <p>The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see OneTimeLinks
 */
@Service
public class PasswordResets {

    /**
     * How long after a reset link was created no further one is emailed for the same account.
     */
    public static final Duration COOLDOWN = Duration.ofMinutes(5);

    /**
     * Finds the account.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Creates the link.
     */
    @NotNull
    private final OneTimeLinks links;

    /**
     * Finds links created recently.
     */
    @NotNull
    private final AccountLinkRepository linkRows;

    /**
     * Sends the email.
     */
    @NotNull
    private final Mailer mailer;

    /**
     * Refuses addresses that failed too often.
     */
    @NotNull
    private final SignInThrottle throttle;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Runs the background work in a transaction.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Held while a reset email is looked up and sent.
     */
    @NotNull
    private final Object sending = new Object();

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param users        finds the account
     * @param links        creates the link
     * @param linkRows     finds links created recently
     * @param mailer       sends the email
     * @param throttle     refuses addresses that failed too often
     * @param events       writes the security log
     * @param transactions runs the background work in a transaction
     * @param clock        the source of timestamps
     * @throws NullPointerException if an argument is {@code null}
     */
    public PasswordResets(@NotNull final UserRepository users,
                          @NotNull final OneTimeLinks links,
                          @NotNull final AccountLinkRepository linkRows,
                          @NotNull final Mailer mailer,
                          @NotNull final SignInThrottle throttle,
                          @NotNull final SecurityEvents events,
                          @NotNull final PlatformTransactionManager transactions,
                          @NotNull final Clock clock) {
        this.users = Objects.requireNonNull(users, "users");
        this.links = Objects.requireNonNull(links, "links");
        this.linkRows = Objects.requireNonNull(linkRows, "linkRows");
        this.mailer = Objects.requireNonNull(mailer, "mailer");
        this.throttle = Objects.requireNonNull(throttle, "throttle");
        this.events = Objects.requireNonNull(events, "events");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Tells whether a forgotten password can be reset by email from the sign-in page.
     *
     * @return {@code true} if emails can carry links
     */
    public boolean byEmail() {
        return this.mailer.linksPossible();
    }

    /**
     * Emails a reset link to the account a person names, if there is one; returns before anything is looked up.
     *
     * @param login    the login name or the email address
     * @param language the language of the email, or {@code null} for English
     * @param address  the network address of the request, or {@code null}
     * @throws ApiException with status 409 if emails cannot carry links, 422 if {@code login} is missing, 429 if the
     *                      address failed too often recently
     */
    public void request(@Nullable final String login, @Nullable final String language, @Nullable final String address) {
        if (!this.byEmail()) {
            throw ApiException.conflict("This server sends no email; ask your server administrator for a reset link");
        }
        if (login == null || login.isBlank()) {
            throw ApiException.invalid("Give the login name or the email address of your account");
        }
        Duration wait = this.throttle.wait(null, address);
        if (wait.isZero()) {
            wait = this.throttle.request("forgot", address);
        }
        if (!wait.isZero()) {
            throw ApiException.tooManyRequests("Too many requests came from this address; try again in "
                    + PasswordSignIn.words(wait), wait);
        }
        final String name = login.strip().toLowerCase(Locale.ROOT);
        this.mailer.later(() -> {
            // One at a time, so two requests at once cannot both pass the cooldown and send two links.
            synchronized (this.sending) {
                // The link is committed before the email leaves, so a link opened at once is already known.
                final Optional<Prepared> prepared = Objects.requireNonNull(
                        this.transactions.execute(status -> this.prepare(name, language, address)));
                prepared.ifPresent(this::deliver);
            }
        });
    }

    /**
     * Looks the account up and creates its link, if it should get one; runs in a transaction of its own.
     *
     * @param name     the login name or the email address, in lower case
     * @param language the language of the email
     * @param address  the network address of the request
     * @return the email to send and the account it goes to, or empty if nobody gets one
     */
    @NotNull
    private Optional<Prepared> prepare(@NotNull final String name, @Nullable final String language,
                                       @Nullable final String address) {
        final Optional<UserEntity> found = name.contains("@")
                ? (name.length() <= AccountRules.MAX_EMAIL ? this.users.findByEmail(name) : Optional.empty())
                : this.users.findByUsername(name);
        if (found.isEmpty() || !found.get().active() || found.get().email() == null) {
            return Optional.empty();
        }
        final UserEntity user = found.get();
        final Instant now = this.clock.instant();
        if (this.linkRows.existsByUserIdAndPurposeAndCreatedAtAfter(user.id(), LinkPurpose.RESET,
                now.minus(COOLDOWN))) {
            return Optional.empty();
        }
        final OneTimeLinks.CreatedLink link = this.links.create(user, LinkPurpose.RESET, null, SecurityEventVia.BROWSER,
                null);
        this.events.event(SecurityEventKind.PASSWORD_RESET_REQUESTED).subject(user).via(SecurityEventVia.BROWSER)
                .detail("address", address).record();
        return Optional.of(new Prepared(user, MailTexts.reset(language, Objects.requireNonNull(user.email()),
                user.displayName(), null, link.url(), link.expiresAt())));
    }

    /**
     * Sends a prepared email after its link was committed, and records that it left.
     *
     * @param prepared the email and its account
     */
    private void deliver(@NotNull final Prepared prepared) {
        this.mailer.send(prepared.message());
        this.transactions.executeWithoutResult(status -> this.events.event(SecurityEventKind.LINK_EMAILED)
                .subject(prepared.user()).via(SecurityEventVia.BROWSER).detail("purpose", LinkPurpose.RESET)
                .record());
    }

    /**
     * A reset email ready to send, with the account it is for.
     *
     * @param user    the account
     * @param message the email
     */
    private record Prepared(@NotNull UserEntity user, @NotNull MailMessage message) {
    }
}
