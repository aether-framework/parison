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

package de.splatgames.parison.npc.api.schedule.day;

import de.splatgames.parison.map.api.LocationRef;
import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.npc.api.reference.ActivityRef;
import de.splatgames.parison.npc.api.schedule.Facing;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Where a character is at one moment: on which map and cell, at which place or on the way.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param map      the map document the character is on
 * @param cell     the cell it stands on
 * @param place    the location it stays at, or empty while it walks
 * @param stop     the stop it stays at or walks to, or empty at home
 * @param facing   the direction it faces at the place, or empty if the stop names none or it walks
 * @param activity what it does at the place, or empty for standing and while it walks
 * @param walking  whether it is on the way
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Position(@NotNull DocumentRef map,
                       @NotNull CellPoint cell,
                       @NotNull Optional<LocationRef> place,
                       @NotNull Optional<String> stop,
                       @NotNull Optional<Facing> facing,
                       @NotNull Optional<ActivityRef> activity,
                       boolean walking) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Position {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(cell, "cell");
        Objects.requireNonNull(place, "place");
        Objects.requireNonNull(stop, "stop");
        Objects.requireNonNull(facing, "facing");
        Objects.requireNonNull(activity, "activity");
    }
}
