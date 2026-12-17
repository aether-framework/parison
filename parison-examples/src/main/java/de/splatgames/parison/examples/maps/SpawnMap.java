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

package de.splatgames.parison.examples.maps;

import de.splatgames.parison.examples.maps.api.Spawn;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The content of an example map document: its spawn points.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param spawns the spawn points in map order
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record SpawnMap(@NotNull @Unmodifiable List<Spawn> spawns) {

    /**
     * Validates and copies the spawn points.
     *
     * @throws NullPointerException if {@code spawns} is {@code null} or contains {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SpawnMap {
        spawns = List.copyOf(Objects.requireNonNull(spawns, "spawns"));
    }

    /**
     * Returns the content of a new map.
     *
     * @return a map without spawn points
     */
    @NotNull
    @Contract(pure = true)
    public static SpawnMap empty() {
        return new SpawnMap(List.of());
    }
}
