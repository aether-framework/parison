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

package de.splatgames.parison.server.platform.mcp.tool.budget;

import de.splatgames.parison.server.platform.settings.service.AgentSettings;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;
import org.jetbrains.annotations.NotNull;

/**
 * Keeps every agent connection within its limits: calls per minute, stored or suggested changes per hour, and the
 * size of one answer.
 *
 * <p>The limits protect the server from a runaway loop, not from normal use: an agent that writes 50 translations a
 * call and calls twice a minute stays far below the defaults (120 calls a minute, 2,000 changes an hour). They are
 * read from the server settings at every check, so an administrator's change takes effect at the next call.
 *
 * <h2>Contract</h2>
 * <ul>
 *   <li>Both windows slide: a call counts against the minute that ends now, a change against the hour that ends
 *       now, so a burst at the end of one minute and the start of the next is still one burst.</li>
 *   <li>A refused call or change is not counted, so an agent that waits gets its full budget back.</li>
 *   <li>{@link #takeWrites} takes all of a call's changes or none: a call whose changes do not fit is refused as a
 *       whole before anything is written, never cut off halfway.</li>
 *   <li>{@link #oversized} checks one answer, a tool result or a resource read, against the most characters an
 *       answer may have (100,000 by default, about 25,000 tokens), so one call cannot flood the agent's context.
 *       It counts nothing.</li>
 *   <li>Counts live in memory per server process. A restart forgets them, which costs at most one window of
 *       protection.</li>
 * </ul>
 *
 * <p>Thread-safe: each connection's windows are guarded by their own lock.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CallBudgets {

    /**
     * The window of the call limit.
     */
    @NotNull
    private static final Duration MINUTE = Duration.ofMinutes(1);

    /**
     * The window of the change limit.
     */
    @NotNull
    private static final Duration HOUR = Duration.ofHours(1);

    /**
     * Tells the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * Reads the current limits.
     */
    @NotNull
    private final Supplier<AgentSettings> settings;

    /**
     * The windows of each connection that called since the server started.
     */
    @NotNull
    private final Map<UUID, Windows> windows = new ConcurrentHashMap<>();

    /**
     * Creates the budgets.
     *
     * @param clock    tells the time
     * @param settings reads the current limits, at every check
     * @throws NullPointerException if an argument is {@code null}
     */
    public CallBudgets(@NotNull final Clock clock, @NotNull final Supplier<AgentSettings> settings) {
        this.clock = Objects.requireNonNull(clock, "clock");
        this.settings = Objects.requireNonNull(settings, "settings");
    }

    /**
     * Checks the size of one answer against the most characters an answer may have.
     *
     * @param characters the characters the answer would send: its text, or its JSON for a structured result, or the
     *                   Base64 form of binary content
     * @return empty if the answer fits, else the sentence that tells the agent to narrow its request
     */
    @NotNull
    public Optional<String> oversized(final long characters) {
        final int limit = this.settings.get().resultCharacters();
        if (characters <= limit) {
            return Optional.empty();
        }
        return Optional.of(String.format(Locale.ROOT, "This answer would have %,d characters, more than the %,d one "
                + "answer may have on this server. Ask for less at once: narrow the request, for example to a smaller "
                + "region, fewer items, a filter or the next page, and call again.", characters, limit));
    }

    /**
     * Takes one call from a connection's budget.
     *
     * @param connectionId the connection
     * @return empty if the call fits and was counted, else the sentence that tells the agent why it was refused
     * @throws NullPointerException if {@code connectionId} is {@code null}
     */
    @NotNull
    public Optional<String> takeCall(@NotNull final UUID connectionId) {
        final int limit = this.settings.get().callsPerMinute();
        final Windows of = this.windows.computeIfAbsent(Objects.requireNonNull(connectionId, "connectionId"),
                id -> new Windows());
        final Instant now = this.clock.instant();
        synchronized (of) {
            final long used = of.used(of.calls, now.minus(MINUTE));
            if (used + 1 > limit) {
                return Optional.of("This agent made " + used + " calls in the last minute, and its limit is "
                        + limit + ". Nothing was done; wait a minute before the next call.");
            }
            of.calls.addLast(new Use(now, 1));
            return Optional.empty();
        }
    }

    /**
     * Takes a call's changes from a connection's budget, all or none.
     *
     * @param connectionId the connection
     * @param changes      how many changes the call stores or suggests, at least 0
     * @return empty if the changes fit and were counted, else the sentence that tells the agent why the call was
     *         refused
     * @throws IllegalArgumentException if {@code changes} is negative
     * @throws NullPointerException     if {@code connectionId} is {@code null}
     */
    @NotNull
    public Optional<String> takeWrites(@NotNull final UUID connectionId, final int changes) {
        if (changes < 0) {
            throw new IllegalArgumentException("A call makes no negative number of changes: " + changes);
        }
        Objects.requireNonNull(connectionId, "connectionId");
        if (changes == 0) {
            return Optional.empty();
        }
        final int limit = this.settings.get().writesPerHour();
        final Windows of = this.windows.computeIfAbsent(connectionId, id -> new Windows());
        final Instant now = this.clock.instant();
        synchronized (of) {
            final long used = of.used(of.writes, now.minus(HOUR));
            if (used + changes > limit) {
                return Optional.of("This call would make " + changes + " changes, and this agent made " + used
                        + " in the last hour of the " + limit + " it may make an hour. Nothing was changed; make "
                        + "fewer changes per call or wait.");
            }
            of.writes.addLast(new Use(now, changes));
            return Optional.empty();
        }
    }

    /**
     * Forgets the windows of a connection, as when it is revoked.
     *
     * @param connectionId the connection
     * @throws NullPointerException if {@code connectionId} is {@code null}
     */
    public void forget(@NotNull final UUID connectionId) {
        this.windows.remove(Objects.requireNonNull(connectionId, "connectionId"));
    }

    /**
     * One counted use: when, and how many units.
     *
     * @param at    when
     * @param count how many calls or changes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Use(@NotNull Instant at, int count) {
    }

    /**
     * The two windows of one connection; guarded by the instance's own lock.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Windows {

        /**
         * The calls of the last minute, oldest first.
         */
        @NotNull
        private final Deque<Use> calls = new ArrayDeque<>();

        /**
         * The changes of the last hour, oldest first.
         */
        @NotNull
        private final Deque<Use> writes = new ArrayDeque<>();

        /**
         * Creates empty windows.
         */
        Windows() {
        }

        /**
         * Drops the uses that left a window and counts the rest.
         *
         * @param window the window
         * @param since  the start of the window; uses at or before it have left
         * @return the units used inside the window
         */
        long used(@NotNull final Deque<Use> window, @NotNull final Instant since) {
            while (!window.isEmpty() && !window.peekFirst().at().isAfter(since)) {
                window.removeFirst();
            }
            long used = 0;
            for (final Use use : window) {
                used += use.count();
            }
            return used;
        }
    }
}
