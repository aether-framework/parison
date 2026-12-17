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

import org.jetbrains.annotations.NotNull;

/**
 * Why a time or a length is not known.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum Unknown {

    /**
     * It is up to the player, who reads a line or thinks about an answer.
     */
    PLAYER("player"),

    /**
     * The step belongs to an add-on that is switched off.
     */
    MODULE_OFF("module-off"),

    /**
     * The step does not say yet who, where or how long.
     */
    NOT_SET("not-set"),

    /**
     * No way leads there.
     */
    NO_WAY("no-way"),

    /**
     * The map is not there, or the person who asks may not see it.
     */
    NO_MAP("no-map"),

    /**
     * The map is there, but nobody can walk its grid yet, such as a hexagonal one.
     */
    MAP_SHAPE("map-shape"),

    /**
     * The map is too large to look for yet another way on it.
     */
    MAP_SIZE("map-size"),

    /**
     * It would take more than a day, such as a walk at next to no pace.
     */
    TOO_LONG("too-long"),

    /**
     * Nobody can tell before the game runs.
     */
    CANNOT_TELL("cannot-tell");

    /**
     * The name the browser knows it by.
     */
    @NotNull
    private final String code;

    /**
     * Creates a reason.
     *
     * @param code the name the browser knows it by
     */
    Unknown(@NotNull final String code) {
        this.code = code;
    }

    /**
     * Returns the name the browser knows the reason by.
     *
     * @return the name
     */
    @NotNull
    public String code() {
        return this.code;
    }

    /**
     * A reason with the step it comes from.
     *
     * @param why  the reason
     * @param step the id of the step
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Because(@NotNull Unknown why, @NotNull String step) implements Comparable<Because> {

        /**
         * Compares two reasons, so that of several the same one is named whatever order they were found in.
         *
         * @param other the other reason
         * @return which comes first: by the step, then by the reason
         */
        @Override
        public int compareTo(@NotNull final Because other) {
            final int step = this.step.compareTo(other.step);
            return step == 0 ? this.why.compareTo(other.why) : step;
        }
    }
}
