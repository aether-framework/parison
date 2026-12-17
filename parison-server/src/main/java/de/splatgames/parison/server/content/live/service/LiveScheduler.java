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
import java.time.Instant;
import org.jetbrains.annotations.NotNull;

/**
 * The clock and the timer of the live channel.
 *
 * <p>The hub takes both from here so tests can drive time by hand. Tasks may run one at a time or concurrently,
 * depending on the implementation; the hub makes no assumption either way.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SystemLiveScheduler
 */
public interface LiveScheduler {

    /**
     * Returns the current instant.
     *
     * @return the instant
     */
    @NotNull
    Instant now();

    /**
     * Runs a task once after a delay.
     *
     * @param task  the task
     * @param delay the delay; zero or negative runs it as soon as possible
     * @return a function that cancels the task if it has not started yet
     */
    @NotNull
    Runnable schedule(@NotNull final Runnable task, @NotNull final Duration delay);

    /**
     * Runs a task that may wait for the database, such as an access check or an overview, apart from the timing tasks
     * of {@link #schedule(Runnable, Duration)}, so presence and backpressure never wait behind it.
     *
     * <p>The default runs it through {@link #schedule(Runnable, Duration)} without delay, which suits a scheduler
     * driven by hand.
     *
     * @param task the task
     */
    default void work(@NotNull final Runnable task) {
        this.schedule(task, Duration.ZERO);
    }
}
