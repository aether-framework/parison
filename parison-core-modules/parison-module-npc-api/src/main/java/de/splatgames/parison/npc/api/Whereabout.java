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

package de.splatgames.parison.npc.api;

import de.splatgames.parison.npc.api.schedule.day.Miss;
import de.splatgames.parison.npc.api.schedule.day.Position;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The answer to where a character is at a moment: its position, or why there is none.
 *
 * <p>There are only the two cases, so a {@code switch} over them needs no default:
 * <pre>{@code
 * switch (whereabouts.at(character, time, Assumptions.NONE)) {
 *     case Whereabout.Here here -> show(here.position());
 *     case Whereabout.Nowhere nowhere -> explain(nowhere.reason());
 * }
 * }</pre>
 *
 * <p>Instances are immutable, thread-safe and equal by content.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Whereabouts
 */
// A class, not an interface: the guard around a service answers interfaces with proxies, which no sealed one allows.
public abstract sealed class Whereabout permits Whereabout.Here, Whereabout.Nowhere {

    /**
     * Creates an answer; only the two cases do.
     */
    private Whereabout() {
    }

    /**
     * The character is in the world.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Here extends Whereabout {

        /**
         * Where the character is.
         */
        @NotNull
        private final Position position;

        /**
         * Creates the answer.
         *
         * @param position where it stands, or the cell of its way it has reached
         * @throws NullPointerException if {@code position} is {@code null}
         */
        public Here(@NotNull final Position position) {
            this.position = Objects.requireNonNull(position, "position");
        }

        /**
         * Returns where the character is.
         *
         * @return where it stands, or the cell of its way it has reached
         */
        @NotNull
        public Position position() {
            return this.position;
        }

        /**
         * Compares the positions.
         *
         * @param other the other object
         * @return {@code true} if the other is the same position
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final Here that && this.position.equals(that.position);
        }

        /**
         * Returns a hash code of the position.
         *
         * @return the hash code
         */
        @Override
        public int hashCode() {
            return this.position.hashCode();
        }

        /**
         * Describes the answer.
         *
         * @return the position, for logs
         */
        @NotNull
        @Override
        public String toString() {
            return "Here[position=" + this.position + "]";
        }
    }

    /**
     * The character has no position at the moment.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public static final class Nowhere extends Whereabout {

        /**
         * Why there is no position.
         */
        @NotNull
        private final Reason reason;

        /**
         * The places the character did not get to.
         */
        @NotNull
        @Unmodifiable
        private final List<Miss> misses;

        /**
         * Creates the answer.
         *
         * @param reason why
         * @param misses the places it did not get to on that day, in the order it tried; copied
         * @throws NullPointerException if an argument or a miss is {@code null}
         */
        public Nowhere(@NotNull final Reason reason, @NotNull final List<Miss> misses) {
            this.reason = Objects.requireNonNull(reason, "reason");
            this.misses = List.copyOf(misses);
        }

        /**
         * Returns why there is no position.
         *
         * @return the reason
         */
        @NotNull
        public Reason reason() {
            return this.reason;
        }

        /**
         * Returns the places the character did not get to on that day.
         *
         * @return the misses in the order it tried; empty if no day could be simulated
         */
        @NotNull
        @Unmodifiable
        public List<Miss> misses() {
            return this.misses;
        }

        /**
         * Compares the reasons and the misses.
         *
         * @param other the other object
         * @return {@code true} if the other has the same reason and misses
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final Nowhere that && this.reason == that.reason
                    && this.misses.equals(that.misses);
        }

        /**
         * Returns a hash code of the reason and the misses.
         *
         * @return the hash code
         */
        @Override
        public int hashCode() {
            return Objects.hash(this.reason, this.misses);
        }

        /**
         * Describes the answer.
         *
         * @return the reason and the misses, for logs
         */
        @NotNull
        @Override
        public String toString() {
            return "Nowhere[reason=" + this.reason + ", misses=" + this.misses + "]";
        }
    }

    /**
     * Why a character has no position. When several reasons hold, the first in the order of the constants is given.
     *
     * <p>More reasons may come in a later version: a {@code switch} over them needs a {@code default}.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Reason {

        /**
         * The project lists no such character: it does not exist, lies in the trash or is hidden from the person.
         * A character whose own document is damaged is not listed either and answers the same.
         */
        CHARACTER_MISSING,

        /**
         * An archetype the character inherits from is missing or cannot be read, and the character's homes, schedule
         * or walk speed would have come from it. Any position would be a guess.
         */
        NOT_READABLE,

        /**
         * A plan set applies, but the character follows none of its plans, and the set keeps it out of the world
         * then.
         */
        NO_PLAN,

        /**
         * The home that applies, or every place the plan names, is gone or no place any more, so the character has
         * nowhere to start.
         */
        PLACE_MISSING,

        /**
         * No plan set applies, and the character has no home that applies to stay at.
         */
        NO_PLAN_SET,

        /**
         * A plan set applies and the character should be at home or start there, but no home applies, and the plan
         * names no stop it could start at instead.
         */
        NO_HOME
    }
}
