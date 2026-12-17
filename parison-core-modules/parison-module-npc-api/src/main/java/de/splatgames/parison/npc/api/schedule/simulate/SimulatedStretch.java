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

package de.splatgames.parison.npc.api.schedule.simulate;

import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.npc.api.schedule.day.Stretch;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The wire form of a {@link Stretch}: the part of a walk on one map.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param map   the map document's id
 * @param cells the cells in walking order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SimulatedStretch(@NotNull String map, @NotNull @Unmodifiable List<CellPoint> cells) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or a cell is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SimulatedStretch {
        Objects.requireNonNull(map, "map");
        cells = List.copyOf(cells);
    }

    /**
     * Returns the wire form of a stretch.
     *
     * @param stretch the stretch
     * @return its wire form
     * @throws NullPointerException if {@code stretch} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static SimulatedStretch of(@NotNull final Stretch stretch) {
        return new SimulatedStretch(stretch.map().id(), stretch.cells());
    }
}
