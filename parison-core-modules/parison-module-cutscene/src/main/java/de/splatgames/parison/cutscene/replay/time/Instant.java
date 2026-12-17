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

package de.splatgames.parison.cutscene.replay.time;

import java.util.SortedSet;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;

/**
 * A moment on the clock of a scene, which stands still whenever the player is asked.
 *
 * <p>The player goes on at a time nobody knows, so time is counted anew from there. Such a piece starts when the
 * player went on and everything the next step waits for is over.
 *
 * @param depth   how often the player went on before it
 * @param millis  the milliseconds since the player last went on, 0 where they are not known
 * @param because why the milliseconds are not known; empty when they are
 * @author Erik Pförtner
 * @since 0.1.0
 */
record Instant(int depth, long millis, @NotNull SortedSet<Unknown.Because> because) {

    /**
     * The start of the scene.
     */
    @NotNull
    static final Instant ZERO = new Instant(0, 0, new TreeSet<>());

    /**
     * Returns the later of two moments. It does not matter in which order several are compared.
     *
     * @param other the other moment
     * @return the moment both are over
     */
    @NotNull
    Instant max(@NotNull final Instant other) {
        if (this.depth != other.depth) {
            return this.depth > other.depth ? this : other;
        }
        if (isKnown() && other.isKnown()) {
            return this.millis >= other.millis ? this : other;
        }
        final SortedSet<Unknown.Because> all = new TreeSet<>(this.because);
        all.addAll(other.because);
        return new Instant(this.depth, 0, all);
    }

    /**
     * Returns a later moment.
     *
     * @param length how much later
     * @return the moment
     */
    @NotNull
    Instant plus(final long length) {
        return isKnown() ? new Instant(this.depth, this.millis + length, this.because) : this;
    }

    /**
     * Returns a later moment nobody knows.
     *
     * @param reason why it is not known
     * @return the moment
     */
    @NotNull
    Instant plus(@NotNull final Unknown.Because reason) {
        final SortedSet<Unknown.Because> all = new TreeSet<>(this.because);
        all.add(reason);
        return new Instant(this.depth, 0, all);
    }

    /**
     * Returns the moment the player goes on after this one.
     *
     * @return the start of the next piece
     */
    @NotNull
    Instant whenPlayerGoesOn() {
        return new Instant(this.depth + 1, 0, ZERO.because);
    }

    /**
     * Tells whether the milliseconds are known.
     *
     * @return whether nothing unknown comes before this moment since the player last went on
     */
    boolean isKnown() {
        return this.because.isEmpty();
    }

    /**
     * Tells whether this moment is certainly not the same as, and not before, another one.
     *
     * @param other the other moment
     * @return whether waiting for this moment changes when something at the other one starts
     */
    boolean holdsUp(@NotNull final Instant other) {
        return !other.max(this).equals(other);
    }
}
