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

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.identity.account.persistence.UserRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;

/**
 * Finds accounts by a part of their login name or display name, for the places where a person adds someone to a
 * project or an organization.
 *
 * <p>The callers check who may search; this search bounds what a search can reveal. A query needs at least
 * {@value #MIN_QUERY} and at most {@value #MAX_QUERY} characters, the answer holds at most {@value #LIMIT}
 * accounts, and each account may search {@value #SEARCHES_PER_MINUTE} times a minute across every place that uses
 * it, so the search cannot be used to list every account. It matches the login name and the display name only, never
 * an email address.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class NameSearch {

    /**
     * The fewest characters a query needs.
     */
    public static final int MIN_QUERY = 2;

    /**
     * The longest query; a longer text cannot be part of a name.
     */
    public static final int MAX_QUERY = 100;

    /**
     * The most accounts an answer holds.
     */
    public static final int LIMIT = 8;

    /**
     * How often one account may search in {@link #WINDOW}: enough for typing, too few for walking the alphabet.
     */
    public static final int SEARCHES_PER_MINUTE = 60;

    /**
     * The window the searches of an account are counted in.
     */
    private static final Duration WINDOW = Duration.ofMinutes(1);

    /**
     * The accounts tracked before old windows are dropped, so the counts stay small.
     */
    private static final int TRACKED = 1_000;

    /**
     * Reads the accounts.
     */
    @NotNull
    private final UserRepository users;

    /**
     * Tells the time for the windows.
     */
    @NotNull
    private final Clock clock;

    /**
     * The current window of each account that searched, guarded by itself.
     */
    @NotNull
    private final Map<UUID, Window> windows = new HashMap<>();

    /**
     * Creates the search.
     *
     * @param users reads the accounts
     * @param clock tells the time for the windows
     * @throws NullPointerException if an argument is {@code null}
     */
    public NameSearch(@NotNull final UserRepository users, @NotNull final Clock clock) {
        this.users = Objects.requireNonNull(users, "users");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Finds the accounts in some states whose login name or display name contains a text, ignoring case.
     *
     * @param query    what the searcher typed
     * @param searcher the account searching, whose searches are counted
     * @param states   the states the accounts may be in
     * @return at most {@link #LIMIT} accounts, by display name and then login name
     * @throws ApiException with status 422 if the query is shorter than {@link #MIN_QUERY} or longer than
     *                      {@link #MAX_QUERY} characters, 429 if the searcher searched too often
     * @throws NullPointerException if {@code searcher} or {@code states} is {@code null}
     */
    @NotNull
    public List<UserEntity> find(@Nullable final String query, @NotNull final UserEntity searcher,
                                 @NotNull final Set<AccountState> states) {
        Objects.requireNonNull(searcher, "searcher");
        Objects.requireNonNull(states, "states");
        final String text = query == null ? "" : query.strip();
        if (text.codePointCount(0, text.length()) < MIN_QUERY || text.length() > MAX_QUERY) {
            throw ApiException.invalid("Type at least " + MIN_QUERY + " and at most " + MAX_QUERY
                    + " characters of a name");
        }
        this.count(searcher.id());
        final String pattern = "%" + escape(text.toLowerCase(Locale.ROOT)) + "%";
        return this.users.findMatching(states, pattern, PageRequest.of(0, LIMIT));
    }

    /**
     * Counts a search of an account, or refuses it when the account searched too often in the current window.
     *
     * @param account the searching account
     * @throws ApiException with status 429 when the account used up its searches of the window
     */
    private void count(@NotNull final UUID account) {
        final Instant now = this.clock.instant();
        synchronized (this.windows) {
            if (this.windows.size() >= TRACKED) {
                this.windows.values().removeIf(window -> !window.covers(now));
            }
            final Window current = this.windows.get(account);
            if (current == null || !current.covers(now)) {
                this.windows.put(account, new Window(now, 1));
                return;
            }
            if (current.count() >= SEARCHES_PER_MINUTE) {
                throw ApiException.tooManyRequests("You searched for people very often; try again in a minute",
                        Duration.between(now, current.start().plus(WINDOW)));
            }
            this.windows.put(account, new Window(current.start(), current.count() + 1));
        }
    }

    /**
     * Escapes the characters a {@code like} pattern gives a meaning, with {@code !} as the escape character.
     *
     * @param text the text as typed
     * @return the text that matches itself
     */
    @NotNull
    static String escape(@NotNull final String text) {
        return text.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    /**
     * The searches of one account in one window.
     *
     * @param start when the window began
     * @param count the searches in it so far
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Window(@NotNull Instant start, int count) {

        /**
         * Tells whether a moment falls in the window.
         *
         * @param now the moment
         * @return whether it is less than {@link #WINDOW} after the start
         */
        boolean covers(@NotNull final Instant now) {
            return now.isBefore(this.start.plus(WINDOW));
        }
    }
}
