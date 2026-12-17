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
package de.splatgames.parison.server.content.document.following;

import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * How a pass goes about its work: whether it writes, how long it may take and what was worked out for it before.
 *
 * <p>Inside somebody's save a pass locks and writes, and it stops when the time of the save's budget is up. In the
 * background the same pass runs twice. The first time it only looks: it reads without a lock and without a
 * transaction, gives every call of a module {@link #PATIENCE} and keeps the results. The second time it locks and
 * writes within the budget and takes those results wherever the documents are still at the version they were worked
 * out for, so nobody who saves one of them waits for a slow follower.
 *
 * <p>Instances are confined to one thread at a time.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Terms {

    /**
     * How long the background waits for one call of a module.
     */
    @NotNull
    static final Duration PATIENCE = Duration.ofSeconds(10);

    /**
     * How many changed documents are kept in memory between looking and writing; the next round takes the rest.
     */
    private static final int KEPT = 50;

    /**
     * Whether the pass locks and writes.
     */
    private final boolean writing;

    /**
     * When the time is up, as {@link System#nanoTime()} counts; only meaningful for a pass that writes.
     */
    private final long deadline;

    /**
     * What was worked out, by what it was worked out from.
     */
    @NotNull
    private final Map<Object, Object> known;

    /**
     * How many changed documents were worked out.
     */
    private int changed;

    /**
     * Creates the terms.
     *
     * @param writing  whether the pass locks and writes
     * @param deadline when the time is up
     * @param known    what was worked out before
     */
    private Terms(final boolean writing, final long deadline, @NotNull final Map<Object, Object> known) {
        this.writing = writing;
        this.deadline = deadline;
        this.known = known;
    }

    /**
     * Returns the terms of a pass that only looks.
     *
     * @return the terms, which fill with what the pass works out
     */
    @NotNull
    static Terms looking() {
        return new Terms(false, 0L, new HashMap<>());
    }

    /**
     * Returns the terms of a pass inside a save.
     *
     * @param budget how long it may take from now on
     * @return the terms
     */
    @NotNull
    static Terms within(@NotNull final Duration budget) {
        return new Terms(true, System.nanoTime() + budget.toNanos(), Map.of());
    }

    /**
     * Returns the terms of a pass that writes what this one worked out.
     *
     * @param budget how long it may take from now on
     * @return the terms
     */
    @NotNull
    Terms writing(@NotNull final Duration budget) {
        return new Terms(true, System.nanoTime() + budget.toNanos(), this.known);
    }

    /**
     * Tells whether the pass locks and writes.
     *
     * @return {@code false} if it only looks
     */
    boolean writes() {
        return this.writing;
    }

    /**
     * Returns until when a call made now may take.
     *
     * @return the point in time, as {@link System#nanoTime()} counts
     */
    long deadline() {
        return this.writing ? this.deadline : System.nanoTime() + PATIENCE.toNanos();
    }

    /**
     * Tells whether what is left has to wait for another pass.
     *
     * @return whether the time is up, or enough is worked out
     */
    boolean done() {
        return this.writing ? System.nanoTime() - this.deadline >= 0 : this.changed >= KEPT;
    }

    /**
     * Returns what was worked out from something.
     *
     * @param from what it was worked out from, with the versions of the documents
     * @return the result, or {@code null} if there is none
     */
    @Nullable
    Object known(@NotNull final Object from) {
        return this.known.get(from);
    }

    /**
     * Keeps what a pass that only looks worked out.
     *
     * @param from    what it was worked out from, with the versions of the documents
     * @param result  the result
     * @param changes whether a document is to be stored because of it
     */
    void keep(@NotNull final Object from, @NotNull final Object result, final boolean changes) {
        if (!this.writing) {
            this.known.put(from, result);
            this.changed += changes ? 1 : 0;
        }
    }
}
