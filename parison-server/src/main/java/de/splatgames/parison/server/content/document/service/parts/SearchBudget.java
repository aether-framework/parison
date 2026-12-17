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

package de.splatgames.parison.server.content.document.service.parts;

import de.splatgames.parison.server.common.web.ApiException;
import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Bounds the object searches one person may run, over all their requests together.
 *
 * <p>A person gets a budget of {@code rate} searches a second with bursts of {@code burst}, by default 5 and 10: a
 * view searches at most once per pause in typing, so a person typing in two tabs stays well inside it, while a script
 * cannot turn the search into a stream of database work. A search over the budget is refused with {@code 429} and a
 * {@code Retry-After} of the time until the next search fits, before any database work.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SearchBudget {

    /**
     * The default searches a second.
     */
    static final double RATE = 5.0;

    /**
     * The default burst.
     */
    static final double BURST = 10.0;

    /**
     * The people whose buckets are kept at most; idle full buckets are dropped beyond it.
     */
    private static final int MAX_PEOPLE = 4096;

    /**
     * The tokens and the time of the last refill, in seconds, per person.
     */
    @NotNull
    private final Map<UUID, double[]> buckets = new HashMap<>();

    /**
     * The source of the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * The searches a second.
     */
    private final double rate;

    /**
     * The burst.
     */
    private final double burst;

    /**
     * Creates the budget with the default rate and burst.
     *
     * @param clock the source of the time
     * @throws NullPointerException if {@code clock} is {@code null}
     */
    @Autowired
    public SearchBudget(@NotNull final Clock clock) {
        this(clock, RATE, BURST);
    }

    /**
     * Creates the budget.
     *
     * @param clock the source of the time
     * @param rate  the searches a second
     * @param burst the most searches at once
     * @throws NullPointerException     if {@code clock} is {@code null}
     * @throws IllegalArgumentException if the rate or the burst is not positive
     */
    SearchBudget(@NotNull final Clock clock, final double rate, final double burst) {
        this.clock = Objects.requireNonNull(clock, "clock");
        if (!(rate > 0) || !(burst >= 1)) {
            throw new IllegalArgumentException("The rate and the burst of the budget are positive");
        }
        this.rate = rate;
        this.burst = burst;
    }

    /**
     * Takes one search from a person's budget, or refuses it.
     *
     * @param person the person's id
     * @throws ApiException with status 429 and a {@code Retry-After} if the budget is used up
     * @throws NullPointerException if {@code person} is {@code null}
     */
    public void take(@NotNull final UUID person) {
        Objects.requireNonNull(person, "person");
        final double wait;
        synchronized (this.buckets) {
            final double now = this.clock.millis() / 1000.0;
            if (this.buckets.size() >= MAX_PEOPLE && !this.buckets.containsKey(person)) {
                this.buckets.values().removeIf(bucket -> bucket[0] + (now - bucket[1]) * this.rate >= this.burst);
            }
            final double[] bucket = this.buckets.computeIfAbsent(person, ignored -> new double[] {this.burst, now});
            bucket[0] = Math.min(this.burst, bucket[0] + Math.max(0, now - bucket[1]) * this.rate);
            bucket[1] = now;
            if (bucket[0] >= 1) {
                bucket[0] -= 1;
                return;
            }
            wait = (1 - bucket[0]) / this.rate;
        }
        throw ApiException.tooManyRequests("You searched very often in a short time; try again in a moment",
                Duration.ofMillis((long) Math.ceil(wait * 1000)));
    }
}
