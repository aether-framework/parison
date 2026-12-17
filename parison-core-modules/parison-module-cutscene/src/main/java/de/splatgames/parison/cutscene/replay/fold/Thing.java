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

import de.splatgames.parison.world.api.effect.Effect;
import de.splatgames.parison.world.api.effect.FactKey;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * One thing a step can read or change, such as one flag or where one person stands.
 *
 * <p>Steps that touch different things do not hold each other up.
 *
 * @param kind what it is
 * @param name which one; empty where there is only one
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Thing(@NotNull Kind kind, @NotNull String name) {

    /**
     * The time and the day of the game.
     */
    @NotNull
    public static final Thing TIME = new Thing(Kind.TIME, "");

    /**
     * What the camera looks at.
     */
    @NotNull
    public static final Thing CAMERA = new Thing(Kind.CAMERA, "");

    /**
     * The map the scene shows.
     */
    @NotNull
    public static final Thing MAP = new Thing(Kind.MAP, "");

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Thing {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(name, "name");
    }

    /**
     * Returns where a member of the cast stands and looks.
     *
     * @param who the id in the cast
     * @return the thing
     */
    @NotNull
    public static Thing person(@NotNull final String who) {
        return new Thing(Kind.PERSON, who);
    }

    /**
     * Returns what sounds on a channel.
     *
     * @param channel the name of the channel
     * @return the thing
     */
    @NotNull
    public static Thing sound(@NotNull final String channel) {
        return new Thing(Kind.SOUND, channel);
    }

    /**
     * Returns what another module knows about something.
     *
     * @param fact the fact
     * @return the thing; a counted fact and another one of the same name are two things
     */
    @NotNull
    public static Thing fact(@NotNull final FactKey fact) {
        return new Thing(Kind.FACT, fact.counted() ? fact + " #" : fact.toString());
    }

    /**
     * Returns what a change of the world changes.
     *
     * @param effect the change
     * @return the thing, or empty for a change this version does not know
     */
    @NotNull
    public static Optional<Thing> of(@NotNull final Effect effect) {
        return effect.as(Effect.FLAG).map(flag -> new Thing(Kind.FLAG, flag.flag().flag()))
                .or(() -> effect.as(Effect.VARIABLE)
                        .map(variable -> new Thing(Kind.VARIABLE, variable.variable().variable())))
                .or(() -> effect.as(Effect.INPUT).map(input -> new Thing(Kind.INPUT, input.input())))
                .or(() -> effect.as(Effect.TIME).map(time -> TIME))
                .or(() -> effect.as(Effect.FACT).map(fact -> fact(fact.fact())));
    }

    /**
     * What a thing is.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * A flag, named by its id.
         */
        FLAG,

        /**
         * A variable, named by its id.
         */
        VARIABLE,

        /**
         * A value another module puts into the situation, such as the weather.
         */
        INPUT,

        /**
         * A fact another module knows, such as how many apples the player has.
         */
        FACT,

        /**
         * The time and the day.
         */
        TIME,

        /**
         * Where a member of the cast stands and looks.
         */
        PERSON,

        /**
         * A channel of sound.
         */
        SOUND,

        /**
         * What the camera looks at.
         */
        CAMERA,

        /**
         * The map the scene shows.
         */
        MAP
    }
}
