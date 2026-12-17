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
package de.splatgames.parison.dialog.play;

import de.splatgames.parison.world.api.World;
import de.splatgames.parison.world.api.effect.WorldMoment;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Everything a play depends on.
 *
 * @param outline the conversation
 * @param world   the world its conditions are asked of
 * @param start   what is true when it starts
 * @param from    the id of the node it starts at, or empty for the first one
 * @param picks   what the person picked, in order
 * @param watch   runs at every node; throws to end the work
 * @param hidden  the worlds the person may not read
 * @author Erik Pförtner
 * @since 0.1.0
 */
record Play(@NotNull Outline outline,
            @NotNull World world,
            @NotNull WorldMoment start,
            @NotNull Optional<String> from,
            @NotNull @Unmodifiable List<PlayRequest.Pick> picks,
            @NotNull Runnable watch,
            @NotNull HiddenWorld hidden) {

    /**
     * Copies the picks.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    Play {
        Objects.requireNonNull(outline, "outline");
        Objects.requireNonNull(world, "world");
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(from, "from");
        picks = List.copyOf(picks);
        Objects.requireNonNull(watch, "watch");
        Objects.requireNonNull(hidden, "hidden");
    }

    /**
     * Creates a play for a person who may read every world.
     *
     * @param outline the conversation
     * @param world   the world its conditions are asked of
     * @param start   what is true when it starts
     * @param from    the id of the node it starts at, or empty for the first one
     * @param picks   what the person picked, in order
     * @param watch   runs at every node; throws to end the work
     * @throws NullPointerException if an argument is {@code null}
     */
    Play(@NotNull final Outline outline, @NotNull final World world, @NotNull final WorldMoment start,
         @NotNull final Optional<String> from, @NotNull final List<PlayRequest.Pick> picks,
         @NotNull final Runnable watch) {
        this(outline, world, start, from, picks, watch, HiddenWorld.none());
    }
}
