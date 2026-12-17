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

package de.splatgames.parison.server.identity.agent.service.expiry;

import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import de.splatgames.parison.server.identity.agent.persistence.ConnectionRows;
import de.splatgames.parison.server.identity.agent.grant.ProjectGrant;
import de.splatgames.parison.server.identity.agent.persistence.KeyRows;
import de.splatgames.parison.server.identity.agent.service.AgentConnection;
import de.splatgames.parison.server.identity.agent.service.signal.LiveSignals;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventKind;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEventVia;
import de.splatgames.parison.server.identity.securitylog.service.SecurityEvents;
import de.splatgames.parison.server.platform.mail.service.MailMessage;
import de.splatgames.parison.server.platform.mail.service.Mailer;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Ends connections nobody uses: "which agents have I forgotten?".
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>A connection is unused since its last call, or since it was made if it never called. After the server's
 *       unused time ({@code agents.unused-expiry}, 90 days unless an administrator changed it) it expires.</li>
 *   <li>Its person is told first: once it has been unused for that time less the notice time (the shorter of
 *       {@link #NOTICE} and the unused time), the notice is recorded, the person sees it on their agents page, and
 *       an email in the connection's notice language ({@link ExpiryNotice}) goes out if an email server is set up
 *       and the person has an address.</li>
 *   <li>A connection expires only once its notice is at least the notice time old, so the person always has that
 *       long to use it again, also when the server was off for a while. A use withdraws the notice.</li>
 *   <li>An expired connection is revoked: its keys stop, it leaves every document's presence, its projects check
 *       access again, and the security log records it with the reason {@code expired}.</li>
 *   <li>{@link #run()} runs every hour (property {@value #CRON_PROPERTY}, {@code -} turns it off).</li>
 * </ul>
 *
 * <p>The service is thread-safe; each notice and each expiry commits on its own, so a failure ends only that one.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class ConnectionExpiry {

    /**
     * The property with the cron expression of {@link #run()}.
     */
    @NotNull
    public static final String CRON_PROPERTY = "parison.agents.expiry-cron";

    /**
     * When {@link #run()} runs without the property: every hour, at nineteen past.
     */
    @NotNull
    public static final String DEFAULT_CRON = "0 19 * * * *";

    /**
     * How long before the end a person is told, at most.
     */
    @NotNull
    public static final Duration NOTICE = Duration.ofDays(14);

    /**
     * Logs what a run ended.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(ConnectionExpiry.class);

    /**
     * Stores the connections.
     */
    @NotNull
    private final ConnectionRows connections;

    /**
     * Revokes the keys of an expired connection.
     */
    @NotNull
    private final KeyRows keys;

    /**
     * Finds the persons.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Reads the unused time and the server's address.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Emails notices.
     */
    @NotNull
    private final Mailer mailer;

    /**
     * Writes the security log.
     */
    @NotNull
    private final SecurityEvents events;

    /**
     * Tells the live channel.
     */
    @NotNull
    private final LiveSignals signals;

    /**
     * Commits each notice and expiry on its own.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Creates the service.
     *
     * @param connections  stores the connections
     * @param keys         revokes the keys of an expired connection
     * @param users        finds the persons
     * @param settings     reads the unused time and the server's address
     * @param mailer       emails notices
     * @param events       writes the security log
     * @param signals      tells the live channel
     * @param transactions commits each notice and expiry on its own
     * @param clock        tells the time
     */
    public ConnectionExpiry(@NotNull final ConnectionRows connections,
                            @NotNull final KeyRows keys,
                            @NotNull final UserRepository users,
                            @NotNull final ServerSettings settings,
                            @NotNull final Mailer mailer,
                            @NotNull final SecurityEvents events,
                            @NotNull final LiveSignals signals,
                            @NotNull final PlatformTransactionManager transactions,
                            @NotNull final Clock clock) {
        this.connections = Objects.requireNonNull(connections, "connections");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.users = Objects.requireNonNull(users, "users");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.mailer = Objects.requireNonNull(mailer, "mailer");
        this.events = Objects.requireNonNull(events, "events");
        this.signals = Objects.requireNonNull(signals, "signals");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Tells the persons whose connections are due and expires the connections whose notice ran out, now.
     *
     * @return how many connections expired
     */
    @Scheduled(cron = "${" + CRON_PROPERTY + ":" + DEFAULT_CRON + "}")
    public int run() {
        final Instant now = this.clock.instant();
        this.notice(now);
        return this.expire(now);
    }

    /**
     * Records the notices that are due and emails them where an email server is set up.
     *
     * @param now the current time
     * @return how many notices were recorded
     */
    public int notice(@NotNull final Instant now) {
        final Duration unused = this.unused();
        final Instant dueSince = now.minus(unused).plus(window(unused));
        int noticed = 0;
        for (final ConnectionRows.Stored due : this.connections.dueForNotice(dueSince)) {
            final AgentConnection connection = due.connection();
            final Boolean recorded = this.transactions.execute(status ->
                    this.connections.noticed(connection.id(), now, dueSince));
            if (Boolean.TRUE.equals(recorded)) {
                noticed++;
                this.email(due, now.plus(window(unused)));
            }
        }
        return noticed;
    }

    /**
     * Expires the connections that are due.
     *
     * @param now the current time
     * @return how many connections expired
     */
    public int expire(@NotNull final Instant now) {
        final Duration unused = this.unused();
        final Instant unusedSince = now.minus(unused);
        final Instant noticedSince = now.minus(window(unused));
        int expired = 0;
        for (final ConnectionRows.Stored due : this.connections.dueForExpiry(unusedSince, noticedSince)) {
            final AgentConnection connection = due.connection();
            final Boolean ended = this.transactions.execute(status -> {
                if (!this.connections.expire(connection.id(), now, unusedSince, noticedSince)) {
                    return false;
                }
                this.keys.revokeAll(connection.id(), now);
                this.events.event(SecurityEventKind.AGENT_REVOKED)
                        .subject(this.users.findById(connection.personId()).orElse(null)).via(SecurityEventVia.SERVER)
                        .detail("connection", connection.id()).detail("name", connection.name())
                        .detail("reason", "expired").record();
                this.signals.gone(List.of(connection.id()));
                this.signals.accessChanged(connection.grant().projects().stream()
                        .map(ProjectGrant::project).toList());
                return true;
            });
            if (Boolean.TRUE.equals(ended)) {
                expired++;
            }
        }
        if (expired > 0) {
            LOG.info("Expired {} agent connections nobody used", expired);
        }
        return expired;
    }

    /**
     * Tells when a connection expires if nobody uses it.
     *
     * @param stored the connection with its notice
     * @param now    the current time
     * @return the time, or empty for a revoked connection
     */
    @NotNull
    public Optional<Instant> expiresAt(@NotNull final ConnectionRows.Stored stored, @NotNull final Instant now) {
        final AgentConnection connection = stored.connection();
        if (connection.isRevoked()) {
            return Optional.empty();
        }
        final Duration unused = this.unused();
        final Duration window = window(unused);
        final Instant unusedSince = connection.lastUsed() == null ? connection.created() : connection.lastUsed();
        final Instant planned = unusedSince.plus(unused);
        final Instant noticed = stored.expiryNoticed();
        final Instant earliest;
        if (noticed != null) {
            earliest = noticed.plus(window);
        } else if (!unusedSince.plus(unused).minus(window).isAfter(now)) {
            earliest = now.plus(window);
        } else {
            earliest = planned;
        }
        return Optional.of(planned.isAfter(earliest) ? planned : earliest);
    }

    /**
     * Returns the time after which an unused connection expires.
     *
     * @return the time from the server settings
     */
    @NotNull
    private Duration unused() {
        return this.settings.agents().unusedExpiry();
    }

    /**
     * Returns how long before the end a person is told.
     *
     * @param unused the time after which an unused connection expires
     * @return the shorter of {@link #NOTICE} and {@code unused}
     */
    @NotNull
    private static Duration window(@NotNull final Duration unused) {
        return unused.compareTo(NOTICE) < 0 ? unused : NOTICE;
    }

    /**
     * Emails a person that their connection expires, if an email server is set up and they have an address; a
     * failure is logged.
     *
     * @param stored the connection with its notice language
     * @param ends   when it expires at the earliest
     */
    private void email(@NotNull final ConnectionRows.Stored stored, @NotNull final Instant ends) {
        final AgentConnection connection = stored.connection();
        if (!this.mailer.available()) {
            return;
        }
        final Optional<UserEntity> person = this.users.findById(connection.personId()).filter(UserEntity::active)
                .filter(user -> user.email() != null);
        if (person.isEmpty()) {
            return;
        }
        final String link = this.settings.publicUrl().map(base -> base + "/account/agents").orElse(null);
        final MailMessage message = ExpiryNotice.message(stored.noticeLanguage(),
                Objects.requireNonNull(person.get().email()), person.get().displayName(), connection.name(), ends,
                link);
        this.mailer.later(() -> this.mailer.send(message));
    }
}
