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

package de.splatgames.parison.map.api.world;

import de.splatgames.parison.map.api.form.JsonForm;
import de.splatgames.parison.map.api.form.JsonMember;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One map of a world, at its position.
 *
 * <p>{@link #map()} names the map document the file name resolved to; {@link #fileName()} keeps the path as written,
 * so a map whose file was not brought in still writes its path back.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param fileName the path of the map's file as written, relative to the world's
 * @param map      the map document the path names, if it names one
 * @param x        the horizontal position in pixels
 * @param y        the vertical position in pixels
 * @param width    the width in pixels, if written
 * @param height   the height in pixels, if written
 * @param unknown  the members the reader does not know
 * @param form     how the file wrote the map's object, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see World#maps()
 */
public record WorldMap(@NotNull String fileName,
                       @NotNull Optional<DocumentRef> map,
                       double x,
                       double y,
                       @NotNull Optional<Double> width,
                       @NotNull Optional<Double> height,
                       @NotNull @Unmodifiable List<JsonMember> unknown,
                       @NotNull Optional<JsonForm> form) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if a number is not finite
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WorldMap {
        Objects.requireNonNull(fileName, "fileName");
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(width, "width");
        Objects.requireNonNull(height, "height");
        unknown = List.copyOf(unknown);
        Objects.requireNonNull(form, "form");
        if (!Double.isFinite(x) || !Double.isFinite(y) || !width.map(Double::isFinite).orElse(true)
                || !height.map(Double::isFinite).orElse(true)) {
            throw new IllegalArgumentException("A world map's position and size are finite");
        }
    }
}
