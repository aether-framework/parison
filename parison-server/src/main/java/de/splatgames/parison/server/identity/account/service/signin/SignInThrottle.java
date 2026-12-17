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

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * Slows down guessing: after a few failed attempts, the next attempt has to wait, and each further failure doubles
 * the wait.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li><strong>Per account and address</strong>: the first {@value #FREE_PAIR_FAILURES} failures are free; then the
 *       wait starts at one second and doubles up to {@link #MAX_PAIR_WAIT}. This is the hard limit for one machine
 *       guessing one account, and it never holds back the same account from elsewhere.</li>
 *   <li><strong>Per account</strong> (any address): the first {@value #FREE_ACCOUNT_FAILURES} failures are free; then
 *       the wait doubles up to {@link #MAX_ACCOUNT_WAIT}. The cap is short on purpose: anybody can fail on purpose
 *       for somebody else's account, and must never be able to lock its person out for long. Guessing from many
 *       addresses is still held to one attempt per minute.</li>
 *   <li><strong>Per address</strong> (any account): the first {@value #FREE_ADDRESS_FAILURES} failures are free; then
 *       the wait doubles up to {@link #MAX_ADDRESS_WAIT}. It holds back an attempt that names no account (a passkey,
 *       a link) and an attempt for an account that already failed from this address, never the first attempt for an
 *       account from it. Behind a proxy all people may share one address; a flood from it must not keep out the
 *       people who type their password right, while one machine trying many accounts gets one attempt per account
 *       and day.</li>
 *   <li><strong>Second factors</strong> (per account, across addresses and pending sign-ins): the first
 *       {@value #FREE_SECOND_FACTOR_FAILURES} codes are free; then the wait doubles up to
 *       {@link #MAX_SECOND_FACTOR_WAIT}. Each attempt is counted before its code is checked
 *       ({@link #secondFactorAttempt(String)}), so parallel guesses cannot slip past the count, and only a finished
 *       sign-in clears it.</li>
 *   <li>A count is forgotten {@link #FORGET_AFTER} after its last failure, far longer than the longest wait, so
 *       sitting out a wait never brings the free attempts back. Only a finished sign-in
 *       ({@link #succeeded(String, String)}) clears counts: the account's, its second factor's and its count from
 *       that address, never the address's own, so somebody with an account of their own cannot reset the count of
 *       the address they guess others' passwords from. A right password alone clears nothing.</li>
 *   <li>An attempt during a wait is refused without checking the password and does not count, so the person who
 *       waits gets in once the wait is over.</li>
 * </ul>
 *
 * <p>Counts live in memory: a restart forgets them, and each server process counts its own. At most
 * {@value #MAX_ENTRIES} entries of each kind are tracked; beyond that the counts least recently failed are dropped
 * first, so the throttle itself cannot exhaust memory. The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SignInThrottle {

    /**
     * The failures per account before the first wait.
     */
    public static final int FREE_ACCOUNT_FAILURES = 5;

    /**
     * The failures per account and address before the first wait.
     */
    public static final int FREE_PAIR_FAILURES = 5;

    /**
     * The failures per address before the first wait.
     */
    public static final int FREE_ADDRESS_FAILURES = 20;

    /**
     * The second-factor attempts per account before the first wait.
     */
    public static final int FREE_SECOND_FACTOR_FAILURES = 10;

    /**
     * The longest wait for an account.
     */
    public static final Duration MAX_ACCOUNT_WAIT = Duration.ofMinutes(1);

    /**
     * The longest wait for an account from one address.
     */
    public static final Duration MAX_PAIR_WAIT = Duration.ofMinutes(15);

    /**
     * The longest wait for an address.
     */
    public static final Duration MAX_ADDRESS_WAIT = Duration.ofMinutes(15);

    /**
     * The longest wait for the second factor of an account.
     */
    public static final Duration MAX_SECOND_FACTOR_WAIT = Duration.ofHours(1);

    /**
     * How long after its last failure a count is forgotten; longer than every wait.
     */
    public static final Duration FORGET_AFTER = Duration.ofHours(24);

    /**
     * The largest number of tracked entries of each kind.
     */
    public static final int MAX_ENTRIES = 10_000;

    /**
     * How often a refused attempt of the same kind, account and address is reported to the security log.
     */
    public static final Duration REPORT_EVERY = Duration.ofMinutes(1);

    /**
     * The requests of one kind per address before the first wait, for {@link #request(String, String)}.
     */
    public static final int FREE_REQUESTS = 10;

    /**
     * The source of the current time.
     */
    @NotNull
    private final Clock clock;

    /**
     * The failures per account, least recently failed first.
     */
    @NotNull
    private final Map<String, Failures> accounts = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * The failures per account and address, least recently failed first.
     */
    @NotNull
    private final Map<String, Failures> pairs = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * The failures per address, least recently failed first.
     */
    @NotNull
    private final Map<String, Failures> addresses = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * The second-factor attempts per account, least recently counted first.
     */
    @NotNull
    private final Map<String, Failures> secondFactors = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * When a refused attempt was last reported to the security log, per kind, account and address.
     */
    @NotNull
    private final Map<String, Failures> reported = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * The failed requests per kind and address, such as logout tokens that did not check out.
     */
    @NotNull
    private final Map<String, Failures> failures = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * The requests per kind and address that need no failure to be counted, such as asking for a reset email.
     */
    @NotNull
    private final Map<String, Failures> requests = new LinkedHashMap<>(16, 0.75f, true);

    /**
     * Counts a request that costs the server work whether or not it succeeds, unless its address has to wait.
     *
     * <p>The first {@value #FREE_REQUESTS} requests of a kind from an address are free; then the wait doubles up to
     * {@link #MAX_ADDRESS_WAIT}. The count is kept apart from the sign-in counts, so asking for reset emails never
     * holds back a sign-in.
     *
     * @param kind    what is asked for, such as {@code forgot}
     * @param address the network address, or {@code null}
     * @return the remaining wait; {@link Duration#ZERO} if the request was counted and may go ahead
     */
    @NotNull
    public synchronized Duration request(@NotNull final String kind, @Nullable final String address) {
        final Instant now = this.clock.instant();
        final String name = kind + "\u0000" + Objects.requireNonNullElse(address, "");
        final Duration wait = remaining(this.requests, name, FREE_REQUESTS, MAX_ADDRESS_WAIT, now);
        if (wait.isZero()) {
            count(this.requests, name, now);
        }
        return wait;
    }

    /**
     * Returns how long a request of a kind from an address waits after the failures {@link #requestFailed} counted.
     *
     * <p>The first {@value #FREE_REQUESTS} failures are free; then the wait doubles up to {@link #MAX_ADDRESS_WAIT}.
     * The count is kept apart from the sign-in counts.
     *
     * @param kind    what is asked for, such as {@code back-channel-logout}
     * @param address the network address, or {@code null}
     * @return the remaining wait, {@link Duration#ZERO} if the request may go ahead
     */
    @NotNull
    public synchronized Duration failureWait(@NotNull final String kind, @Nullable final String address) {
        return remaining(this.failures, kind + "\u0000" + Objects.requireNonNullElse(address, ""), FREE_REQUESTS,
                MAX_ADDRESS_WAIT, this.clock.instant());
    }

    /**
     * Counts a failed request of a kind from an address, for {@link #failureWait}.
     *
     * @param kind    what was asked for
     * @param address the network address, or {@code null}
     */
    public synchronized void requestFailed(@NotNull final String kind, @Nullable final String address) {
        count(this.failures, kind + "\u0000" + Objects.requireNonNullElse(address, ""), this.clock.instant());
    }

    /**
     * Tells whether a refused attempt is the first of its kind from this account and address within
     * {@link #REPORT_EVERY}, so the security log records one entry per window rather than one per request.
     *
     * @param kind    what was refused, such as {@code password}
     * @param account the username tried, or {@code null}
     * @param address the network address, or {@code null}
     * @return {@code true} if it should be recorded
     */
    public synchronized boolean firstRefusal(@NotNull final String kind,
                                             @Nullable final String account,
                                             @Nullable final String address) {
        final Instant now = this.clock.instant();
        final String name = kind + "\u0000" + Objects.requireNonNullElse(key(account), "") + "\u0000"
                + Objects.requireNonNullElse(address, "");
        final Failures last = this.reported.get(name);
        if (last != null && last.last.plus(REPORT_EVERY).isAfter(now)) {
            return false;
        }
        this.reported.remove(name);
        count(this.reported, name, now);
        return true;
    }

    /**
     * Creates the throttle.
     *
     * @param clock the source of the current time
     * @throws NullPointerException if {@code clock} is {@code null}
     */
    public SignInThrottle(@NotNull final Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns how long an attempt has to wait.
     *
     * @param account the username tried, or {@code null} if the attempt names none
     * @param address the network address of the attempt, or {@code null} if unknown
     * @return the remaining wait, {@link Duration#ZERO} if the attempt may go ahead
     */
    @NotNull
    public synchronized Duration wait(@Nullable final String account, @Nullable final String address) {
        final Instant now = this.clock.instant();
        final String name = key(account);
        final String pair = pair(name, address);
        Duration longest = remaining(this.accounts, name, FREE_ACCOUNT_FAILURES, MAX_ACCOUNT_WAIT, now);
        longest = longer(longest, remaining(this.pairs, pair, FREE_PAIR_FAILURES, MAX_PAIR_WAIT, now));
        if (name == null || known(this.pairs, pair, now)) {
            longest = longer(longest, remaining(this.addresses, address, FREE_ADDRESS_FAILURES, MAX_ADDRESS_WAIT,
                    now));
        }
        return longest;
    }

    /**
     * Counts a failed attempt.
     *
     * @param account the username tried, or {@code null}
     * @param address the network address, or {@code null}
     */
    public synchronized void failed(@Nullable final String account, @Nullable final String address) {
        final Instant now = this.clock.instant();
        final String name = key(account);
        count(this.accounts, name, now);
        count(this.pairs, pair(name, address), now);
        count(this.addresses, address, now);
    }

    /**
     * Counts a second-factor attempt of an account before its code is checked, unless the account has to wait.
     *
     * <p>The attempt counts as a failure until the sign-in finishes and {@link #succeeded(String, String)} clears
     * it, so parallel attempts are held to the free ones however they interleave.
     *
     * @param account the account's username
     * @return the remaining wait; {@link Duration#ZERO} if the attempt was counted and may go ahead
     */
    @NotNull
    public synchronized Duration secondFactorAttempt(@NotNull final String account) {
        final Instant now = this.clock.instant();
        final String name = key(account);
        final Duration wait = remaining(this.secondFactors, name, FREE_SECOND_FACTOR_FAILURES,
                MAX_SECOND_FACTOR_WAIT, now);
        if (wait.isZero()) {
            count(this.secondFactors, name, now);
        }
        return wait;
    }

    /**
     * Clears the counts of an account once its whole sign-in finished: the account's, its second factor's and its
     * count from this address. The address's own count stays.
     *
     * @param account the username that signed in
     * @param address the network address it signed in from, or {@code null}
     */
    public synchronized void succeeded(@NotNull final String account, @Nullable final String address) {
        final String name = key(account);
        this.accounts.remove(name);
        this.secondFactors.remove(name);
        final String pair = pair(name, address);
        if (pair != null) {
            this.pairs.remove(pair);
        }
    }

    /**
     * Normalizes a username for counting, so two spellings share one count.
     *
     * @param account the username, or {@code null}
     * @return the key, or {@code null}
     */
    @Nullable
    private static String key(@Nullable final String account) {
        return account == null ? null : account.strip().toLowerCase(Locale.ROOT);
    }

    /**
     * Builds the key of an account at an address.
     *
     * @param account the normalized username, or {@code null}
     * @param address the address, or {@code null}
     * @return the key, or {@code null} if either part is missing
     */
    @Nullable
    private static String pair(@Nullable final String account, @Nullable final String address) {
        return account == null || address == null ? null : address + "\u0000" + account;
    }

    /**
     * Returns the longer of two waits.
     *
     * @param one   a wait
     * @param other another wait
     * @return the longer one
     */
    @NotNull
    private static Duration longer(@NotNull final Duration one, @NotNull final Duration other) {
        return one.compareTo(other) >= 0 ? one : other;
    }

    /**
     * Tells whether a key has failures that are not forgotten.
     *
     * @param counts the counts
     * @param key    the key, or {@code null}
     * @param now    the current time
     * @return {@code true} if it has
     */
    private static boolean known(@NotNull final Map<String, Failures> counts,
                                 @Nullable final String key,
                                 @NotNull final Instant now) {
        if (key == null) {
            return false;
        }
        final Failures failures = counts.get(key);
        return failures != null && !failures.forgotten(now);
    }

    /**
     * Returns the remaining wait of one count.
     *
     * @param counts  the counts
     * @param key     the key, or {@code null}
     * @param free    the failures before the first wait
     * @param longest the longest wait
     * @param now     the current time
     * @return the remaining wait
     */
    @NotNull
    private static Duration remaining(@NotNull final Map<String, Failures> counts,
                                      @Nullable final String key,
                                      final int free,
                                      @NotNull final Duration longest,
                                      @NotNull final Instant now) {
        if (key == null) {
            return Duration.ZERO;
        }
        final Failures failures = counts.get(key);
        if (failures == null || failures.forgotten(now)) {
            return Duration.ZERO;
        }
        if (failures.count < free) {
            return Duration.ZERO;
        }
        final int doublings = Math.min(failures.count - free, 30);
        final Duration wait = Duration.ofSeconds(1L << doublings);
        final Duration capped = wait.compareTo(longest) > 0 ? longest : wait;
        final Duration left = Duration.between(now, failures.last.plus(capped));
        return left.isNegative() ? Duration.ZERO : left;
    }

    /**
     * Counts a failure, dropping forgotten and, beyond the limit, least recently failed counts.
     *
     * @param counts the counts
     * @param key    the key, or {@code null} to count nothing
     * @param now    the current time
     */
    private static void count(@NotNull final Map<String, Failures> counts,
                              @Nullable final String key,
                              @NotNull final Instant now) {
        if (key == null) {
            return;
        }
        final Failures known = counts.get(key);
        final Failures failures = known == null || known.forgotten(now) ? new Failures() : known;
        failures.count++;
        failures.last = now;
        counts.put(key, failures);
        if (counts.size() > MAX_ENTRIES) {
            final Iterator<Failures> oldest = counts.values().iterator();
            while (counts.size() > MAX_ENTRIES && oldest.hasNext()) {
                oldest.next();
                oldest.remove();
            }
        }
    }

    /**
     * The failures of one account, address or account at an address.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Failures {

        /**
         * The number of failures since the count was last forgotten.
         */
        private int count;

        /**
         * When the last failure happened.
         */
        @NotNull
        private Instant last = Instant.EPOCH;

        /**
         * Creates an empty count.
         */
        private Failures() {
            // Counted by the throttle.
        }

        /**
         * Tells whether the count is forgotten.
         *
         * @param now the current time
         * @return {@code true} if the last failure is longer than {@link #FORGET_AFTER} ago
         */
        private boolean forgotten(@NotNull final Instant now) {
            return this.last.plus(FORGET_AFTER).isBefore(now);
        }
    }
}
