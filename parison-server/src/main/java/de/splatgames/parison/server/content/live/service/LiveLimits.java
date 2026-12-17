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

package de.splatgames.parison.server.content.live.service;

import java.time.Duration;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * The bounds of the live channel: sizes, counts, rates and timings.
 *
 * <p>Every bound protects the one server process from a single connection: a message, a presence state and an
 * operation have a maximal size, a connection a maximal number of subscriptions and a rate, its outbound queue a
 * maximal length, and a person a maximal number of connections. The timings say how often the server answers for
 * itself: how long a silent connection lives, how often access is checked again, and how often presence and the
 * project overview are sent at most.
 *
 * @param messageBytes         the largest text message a client may send, in UTF-8 bytes
 * @param presenceBytes        the largest presence state, as compact JSON in UTF-8 bytes
 * @param opBytes              the largest operation payload, as compact JSON in UTF-8 bytes
 * @param subscriptions        the most documents one connection may subscribe to at once
 * @param watches              the most projects one connection may watch at once
 * @param connectionsPerPerson the most connections one person may hold at once
 * @param queueMessages        the most messages waiting to be sent to one connection
 * @param queueBytes           the most bytes waiting to be sent to one connection
 * @param ratePerSecond        the messages per second a connection may send on average
 * @param burst                the messages a connection may send at once before the rate applies
 * @param heartbeat            how often a client is told to send a ping
 * @param idleTimeout          how long a connection may stay silent before it is closed
 * @param sweepInterval        how often the server looks for silent connections and due access checks
 * @param accessRecheck        how often the access of every subscription and watch is checked again
 * @param presenceInterval     the shortest time between two presence messages of one document
 * @param overviewInterval     the shortest time between two overview messages of one project
 * @param retainedOps          the most operations a document keeps in memory for catch-up
 * @param retainedBytes        the most payload bytes a document keeps in memory for catch-up
 * @param streamRetention      how long a document's stream outlives its last subscriber
 * @param totalRetainedBytes   the most payload bytes all documents together keep in memory for catch-up; over it, the
 *                             oldest operations of streams nobody has open go first, then those of the largest windows
 * @param membersPerPerson     the most connections of one person that may have the same document open
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record LiveLimits(int messageBytes,
                         int presenceBytes,
                         int opBytes,
                         int subscriptions,
                         int watches,
                         int connectionsPerPerson,
                         int queueMessages,
                         long queueBytes,
                         double ratePerSecond,
                         int burst,
                         @NotNull Duration heartbeat,
                         @NotNull Duration idleTimeout,
                         @NotNull Duration sweepInterval,
                         @NotNull Duration accessRecheck,
                         @NotNull Duration presenceInterval,
                         @NotNull Duration overviewInterval,
                         int retainedOps,
                         long retainedBytes,
                         @NotNull Duration streamRetention,
                         long totalRetainedBytes,
                         int membersPerPerson) {

    /**
     * Checks that every bound is positive.
     *
     * @throws NullPointerException     if a duration is {@code null}
     * @throws IllegalArgumentException if a count, a size, the rate or a duration is not positive
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LiveLimits {
        Objects.requireNonNull(heartbeat, "heartbeat");
        Objects.requireNonNull(idleTimeout, "idleTimeout");
        Objects.requireNonNull(sweepInterval, "sweepInterval");
        Objects.requireNonNull(accessRecheck, "accessRecheck");
        Objects.requireNonNull(presenceInterval, "presenceInterval");
        Objects.requireNonNull(overviewInterval, "overviewInterval");
        Objects.requireNonNull(streamRetention, "streamRetention");
        if (messageBytes <= 0 || presenceBytes <= 0 || opBytes <= 0 || subscriptions <= 0 || watches <= 0
                || connectionsPerPerson <= 0 || queueMessages <= 0 || queueBytes <= 0 || retainedOps <= 0
                || retainedBytes <= 0 || burst <= 0 || !(ratePerSecond > 0) || totalRetainedBytes <= 0
                || membersPerPerson <= 0) {
            throw new IllegalArgumentException("Every live channel limit must be positive");
        }
        for (final Duration duration : new Duration[] {heartbeat, idleTimeout, sweepInterval, accessRecheck,
                presenceInterval, overviewInterval, streamRetention}) {
            if (duration.isNegative() || duration.isZero()) {
                throw new IllegalArgumentException("Every live channel timing must be positive, not " + duration);
            }
        }
    }

    /**
     * Returns the limits a Parison server runs with.
     *
     * @return the limits: 64 KiB messages, 4 KiB presence, 32 KiB operations, 32 subscriptions, 4 watches, 16
     *         connections per person, 512 messages or 4 MiB queued, 60 messages per second with bursts of 240, a ping
     *         every 20 s, closing after 60 s of silence, sweeping every 5 s, access checked every 15 s, presence at
     *         most every 50 ms, the overview at most every 250 ms, 250 operations or 1 MiB kept per document, for
     *         10 minutes after the last subscriber left, 64 MiB kept for all documents together, and 4 connections of
     *         one person per document; the kept window is less than half the outbound queue, so a whole catch-up
     *         always fits into an empty queue
     */
    @NotNull
    public static LiveLimits defaults() {
        return new LiveLimits(64 * 1024, 4 * 1024, 32 * 1024, 32, 4, 16, 512, 4L * 1024 * 1024, 60.0, 240,
                Duration.ofSeconds(20), Duration.ofSeconds(60), Duration.ofSeconds(5), Duration.ofSeconds(15),
                Duration.ofMillis(50), Duration.ofMillis(250), 250, 1024L * 1024, Duration.ofMinutes(10),
                64L * 1024 * 1024, 4);
    }

    /**
     * Returns these limits with other timings of the sweep and the access checks, as a server configures them.
     *
     * @param sweep   how often the server looks for silent connections and due access checks
     * @param recheck how often the access of every subscription and watch is checked again
     * @return the limits
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if a timing is zero or negative
     */
    @NotNull
    public LiveLimits withAccessChecks(@NotNull final Duration sweep, @NotNull final Duration recheck) {
        return new LiveLimits(this.messageBytes, this.presenceBytes, this.opBytes, this.subscriptions, this.watches,
                this.connectionsPerPerson, this.queueMessages, this.queueBytes, this.ratePerSecond, this.burst,
                this.heartbeat, this.idleTimeout, sweep, recheck, this.presenceInterval, this.overviewInterval,
                this.retainedOps, this.retainedBytes, this.streamRetention, this.totalRetainedBytes,
                this.membersPerPerson);
    }
}
