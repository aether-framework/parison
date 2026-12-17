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
package de.splatgames.parison.map.api.create;

import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The answer of {@link CreateMap#ACTION}: the new map and its named objects.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id     the new map document's id
 * @param places the stable id of each named object of the map by its name; of objects that share a name, the one with
 *               the smallest stable id; empty for a map without named objects
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CreateMap
 */
public record CreatedMap(@NotNull String id, @NotNull @Unmodifiable Map<String, String> places) {

    /**
     * Checks the components and copies the places.
     *
     * @throws NullPointerException if a component, a name or a stable id is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public CreatedMap {
        Objects.requireNonNull(id, "id");
        places = Map.copyOf(places);
    }
}
