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

import java.util.ArrayList;
import java.util.List;
import java.util.SortedSet;
import java.util.TreeMap;
import java.util.TreeSet;
import org.jetbrains.annotations.NotNull;

/**
 * The pieces of time along one way. A way that is not taken shares them with the taken one until the player goes on
 * inside it, and has its own from there.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class Branch {

    /**
     * The pieces, by how often the player went on before.
     */
    @NotNull
    private final TreeMap<Integer, Piece> pieces = new TreeMap<>();

    /**
     * Whether the run goes this way.
     */
    private final boolean taken;

    /**
     * Creates a way.
     *
     * @param taken whether the run goes it
     */
    Branch(final boolean taken) {
        this.taken = taken;
    }

    /**
     * Tells whether the pieces lie on the way that is played.
     *
     * @return whether they do
     */
    boolean isTaken() {
        return this.taken;
    }

    /**
     * Returns a way beside the taken one.
     *
     * @param depth how often the player went on before the two part
     * @return the way, which shares the pieces so far
     */
    @NotNull
    Branch aside(final int depth) {
        final Branch aside = new Branch(false);
        aside.pieces.putAll(this.pieces.headMap(depth, true));
        return aside;
    }

    /**
     * Returns a piece.
     *
     * @param depth how often the player went on before it
     * @return the piece
     */
    @NotNull
    Piece piece(final int depth) {
        return this.pieces.computeIfAbsent(depth, missing -> new Piece(this));
    }

    /**
     * Returns the pieces so far.
     *
     * @return the pieces in their order
     */
    @NotNull
    List<Piece> pieces() {
        return new ArrayList<>(this.pieces.values());
    }

    /**
     * A piece of time, from one time the player goes on to the next.
     *
     * <p>Only what happens on the way it was made for counts for it. A way that shares it goes on beside it, and
     * must not make it longer.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Piece {

        /**
         * The way it was made for.
         */
        @NotNull
        private final Branch owner;

        /**
         * The steps at whose end the player goes on into this piece.
         */
        @NotNull
        private final TreeSet<String> openers = new TreeSet<>();

        /**
         * The steps in it that wait for the player.
         */
        @NotNull
        private final TreeSet<String> waiting = new TreeSet<>();

        /**
         * The latest moment in it.
         */
        @NotNull
        private Instant end = Instant.ZERO;

        /**
         * Creates a piece.
         *
         * @param owner the way it is made for
         */
        private Piece(@NotNull final Branch owner) {
            this.owner = owner;
        }

        /**
         * Tells whether the run comes to this piece.
         *
         * @return whether it lies on the taken way
         */
        boolean isTaken() {
            return this.owner.taken;
        }

        /**
         * Notes a step the player goes on after, into this piece.
         *
         * @param on   the way the step lies on
         * @param step its id
         */
        void opens(@NotNull final Branch on, @NotNull final String step) {
            if (isOwner(on)) {
                this.openers.add(step);
            }
        }

        /**
         * Notes a step in this piece that waits for the player.
         *
         * @param on   the way the step lies on
         * @param step its id
         */
        void waits(@NotNull final Branch on, @NotNull final String step) {
            if (isOwner(on)) {
                this.waiting.add(step);
            }
        }

        /**
         * Notes a moment in this piece.
         *
         * @param on     the way something happens on at that moment
         * @param moment the moment
         */
        void lasts(@NotNull final Branch on, @NotNull final Instant moment) {
            if (isOwner(on)) {
                this.end = new Instant(0, this.end.millis(), this.end.because())
                        .max(new Instant(0, moment.millis(), moment.because()));
            }
        }

        /**
         * Tells whether the piece was made for a way.
         *
         * @param on the way
         * @return whether what happens on it counts here
         */
        @SuppressWarnings("ReferenceEquality")
        private boolean isOwner(@NotNull final Branch on) {
            return this.owner == on;
        }

        /**
         * Returns the steps at whose end the player goes on into this piece.
         *
         * @return their ids, none for the first piece
         */
        @NotNull
        SortedSet<String> openers() {
            return this.openers;
        }

        /**
         * Returns the steps in this piece that wait for the player.
         *
         * @return their ids
         */
        @NotNull
        SortedSet<String> waiting() {
            return this.waiting;
        }

        /**
         * Returns the latest moment in this piece.
         *
         * @return the moment, counted from the start of the piece
         */
        @NotNull
        Instant end() {
            return this.end;
        }
    }
}
