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

package de.splatgames.parison.server.content.live.parts;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

/**
 * Bounds the live operations on parts one person may have applied, over all their connections together.
 *
 * <p>Each operation writes to the database, so a person gets a budget of {@code rate} operations a second with bursts
 * of {@code burst}, by default 30 and 120: a brush stroke sends a slice every 50 ms, twenty a second, so two strokes
 * at once from two tabs still fit, while the 16 connections a person may open cannot multiply the channel's own rate
 * limit into a stream of saves. An operation over the budget is refused as {@code busy} without any database work;
 * the client may send it again.
 *
 * <p>The class is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class OpBudget {

    /**
     * The default operations a second.
     */
    static final double RATE = 30.0;

    /**
     * The default burst.
     */
    static final double BURST = 120.0;

    /**
     * The people whose buckets are kept at most; idle full buckets are dropped beyond it.
     */
    private static final int MAX_PEOPLE = 4096;

    /**
     * The tokens and the time of the last refill per person.
     */
    @NotNull
    private final Map<UUID, double[]> buckets = new HashMap<>();

    /**
     * The source of the time.
     */
    @NotNull
    private final Clock clock;

    /**
     * The operations a second.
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
    public OpBudget(@NotNull final Clock clock) {
        this(clock, RATE, BURST);
    }

    /**
     * Creates the budget.
     *
     * @param clock the source of the time
     * @param rate  the operations a second
     * @param burst the most operations at once
     * @throws NullPointerException     if {@code clock} is {@code null}
     * @throws IllegalArgumentException if the rate or the burst is not positive
     */
    OpBudget(@NotNull final Clock clock, final double rate, final double burst) {
        this.clock = Objects.requireNonNull(clock, "clock");
        if (!(rate > 0) || !(burst >= 1)) {
            throw new IllegalArgumentException("The rate and the burst of the budget are positive");
        }
        this.rate = rate;
        this.burst = burst;
    }

    /**
     * Takes one operation from a person's budget.
     *
     * @param person the person's id
     * @return {@code true} if the budget allows it
     */
    public synchronized boolean take(@NotNull final UUID person) {
        final double now = this.clock.millis() / 1000.0;
        if (this.buckets.size() >= MAX_PEOPLE && !this.buckets.containsKey(person)) {
            this.buckets.values().removeIf(bucket -> bucket[0] + (now - bucket[1]) * this.rate >= this.burst);
        }
        final double[] bucket = this.buckets.computeIfAbsent(person, ignored -> new double[] {this.burst, now});
        bucket[0] = Math.min(this.burst, bucket[0] + Math.max(0, now - bucket[1]) * this.rate);
        bucket[1] = now;
        if (bucket[0] < 1) {
            return false;
        }
        bucket[0] -= 1;
        return true;
    }
}
