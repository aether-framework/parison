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

import de.splatgames.parison.cutscene.api.scene.Scene;
import de.splatgames.parison.cutscene.api.scene.Spot;
import de.splatgames.parison.cutscene.step.KnownSteps;
import de.splatgames.parison.module.api.service.Services;
import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.effect.WorldOverride;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A scene together with everything it is played on.
 *
 * @param scene    the scene, stored or not
 * @param kinds    the kinds of steps the project knows
 * @param world    the calendar, the flags and the variables of the project
 * @param ground   the maps
 * @param services what other modules answer, such as where characters are by day
 * @param asIf     what the world is to be like when the scene starts, where that differs from a new game
 * @param places   where members of the cast are to be when the scene starts, by their id, whatever the scene says
 * @param watch    called again and again while something is worked out on it; it throws when nobody waits for the
 *                 answer any more, and what it throws ends the work
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SceneSetting(@NotNull Scene scene, @NotNull KnownSteps kinds, @NotNull World world,
                           @NotNull Ground ground, @NotNull Services services, @NotNull WorldOverride asIf,
                           @NotNull Map<String, Spot> places, @NotNull Runnable watch) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SceneSetting {
        Objects.requireNonNull(scene, "scene");
        Objects.requireNonNull(kinds, "kinds");
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(ground, "ground");
        Objects.requireNonNull(services, "services");
        Objects.requireNonNull(asIf, "asIf");
        places = Collections.unmodifiableMap(new LinkedHashMap<>(places));
        Objects.requireNonNull(watch, "watch");
    }

    /**
     * Returns a scene at the start of a new game.
     *
     * @param scene  the scene
     * @param kinds  the kinds of steps the project knows
     * @param world  the calendar, the flags and the variables
     * @param ground the maps
     * @return the scene with nothing assumed and no other module to ask
     */
    @NotNull
    public static SceneSetting of(@NotNull final Scene scene, @NotNull final KnownSteps kinds,
                                  @NotNull final World world, @NotNull final Ground ground) {
        return new SceneSetting(scene, kinds, world, ground, Services.none(), WorldOverride.EMPTY, Map.of(),
                () -> { });
    }
}
