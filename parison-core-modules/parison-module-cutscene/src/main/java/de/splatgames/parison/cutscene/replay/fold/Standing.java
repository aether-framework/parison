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

package de.splatgames.parison.cutscene.replay.fold;

import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.npc.api.schedule.Facing;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Where a member of the cast is and looks.
 *
 * @param state  whether the place is known
 * @param spot   the place, never one near somebody; present exactly when {@code state} is {@link State#HERE}
 * @param facing the direction, or empty when nothing said it since the person last moved
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Standing(@NotNull State state, @NotNull Optional<Spot> spot, @NotNull Optional<Facing> facing) {

    /**
     * Somebody who is not to be seen.
     */
    @NotNull
    public static final Standing AWAY = new Standing(State.AWAY, Optional.empty(), Optional.empty());

    /**
     * Somebody who is wherever the game has them when the scene starts.
     */
    @NotNull
    public static final Standing ANYWHERE = new Standing(State.ANYWHERE, Optional.empty(), Optional.empty());

    /**
     * Somebody whose place cannot be told.
     */
    @NotNull
    public static final Standing UNKNOWN = new Standing(State.UNKNOWN, Optional.empty(), Optional.empty());

    /**
     * Checks the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the place is missing, or given although the person is not there
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Standing {
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(spot, "spot");
        Objects.requireNonNull(facing, "facing");
        if (spot.isPresent() != (state == State.HERE)) {
            throw new IllegalArgumentException("Somebody has a place exactly when they are there, not " + state
                    + " with " + spot);
        }
    }

    /**
     * Returns somebody at a place.
     *
     * @param spot   the place
     * @param facing the direction, or empty
     * @return the person there
     */
    @NotNull
    public static Standing at(@NotNull final Spot spot, @NotNull final Optional<Facing> facing) {
        return new Standing(State.HERE, Optional.of(spot), facing);
    }

    /**
     * Returns the person looking another way.
     *
     * @param direction the direction, or empty for one that cannot be told
     * @return the same place with the direction
     */
    @NotNull
    Standing turned(@NotNull final Optional<Facing> direction) {
        return this.state == State.AWAY ? this : new Standing(this.state, this.spot, direction);
    }

    /**
     * What is known about somebody's place.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum State {

        /**
         * The person stands at a known place.
         */
        HERE,

        /**
         * The person is not to be seen.
         */
        AWAY,

        /**
         * The person is where the game has them, such as the player who starts the scene.
         */
        ANYWHERE,

        /**
         * The place cannot be told.
         */
        UNKNOWN
    }
}
