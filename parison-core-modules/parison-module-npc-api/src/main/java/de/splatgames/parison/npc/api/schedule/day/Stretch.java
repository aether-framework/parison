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

import de.splatgames.parison.map.api.geometry.CellPoint;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The part of a walk on one map: the cells a character steps on, from where it enters the map or sets out to where it
 * arrives or takes a passage to another map.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param map   the map document
 * @param cells the cells in walking order, at least one
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Stretch(@NotNull DocumentRef map, @NotNull @Unmodifiable List<CellPoint> cells) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or a cell is {@code null}
     * @throws IllegalArgumentException if there is no cell
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Stretch {
        Objects.requireNonNull(map, "map");
        cells = List.copyOf(cells);
        if (cells.isEmpty()) {
            throw new IllegalArgumentException("A stretch has at least one cell");
        }
    }
}
