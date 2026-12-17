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

package de.splatgames.parison.map.api;

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Who walks: what {@link Maps#walkability(String, CellRect, Walker)} and {@link Maps#route(String, CellPoint,
 * CellPoint, Walker)} ask for.
 *
 * <p>The kind lets contributed walkability sources treat walkers differently, such as a boat that crosses water a
 * person cannot; the built-in sources block every walker alike. {@code diagonals} lets a route on an orthogonal or
 * isometric map step diagonally, never cutting a blocked corner; staggered and hexagonal maps have their own
 * neighbors and ignore it.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param kind      what walks, such as {@code person}; not blank, at most 64 characters
 * @param diagonals whether a route may step diagonally on an orthogonal or isometric map
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record Walker(@NotNull String kind, boolean diagonals) {

    /**
     * A person who may step diagonally.
     */
    @NotNull
    public static final Walker PERSON = new Walker("person", true);

    /**
     * Validates the kind.
     *
     * @throws NullPointerException if {@code kind} is {@code null}
     * @throws IllegalArgumentException if the kind is blank or longer than 64 characters
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Walker {
        Objects.requireNonNull(kind, "kind");
        if (kind.isBlank() || kind.length() > 64) {
            throw new IllegalArgumentException("A walker's kind is not blank and has at most 64 characters");
        }
    }
}
