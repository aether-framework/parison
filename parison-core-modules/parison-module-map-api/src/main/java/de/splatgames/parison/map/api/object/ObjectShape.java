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

package de.splatgames.parison.map.api.object;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The shape of a {@link MapObject}, as Tiled draws it.
 *
 * <p>A tile object is a {@link #RECTANGLE} with a {@link MapObject#gid()}; its size is the size the tile is drawn at.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public enum ObjectShape {

    /**
     * A rectangle from the position, of the object's width and height; the shape of an object without a shape element.
     */
    RECTANGLE,

    /**
     * An ellipse inside the object's rectangle.
     */
    ELLIPSE,

    /**
     * A single point at the object's position.
     */
    POINT,

    /**
     * A closed polygon of {@link MapObject#points()}, relative to the position.
     */
    POLYGON,

    /**
     * An open line of {@link MapObject#points()}, relative to the position.
     */
    POLYLINE,

    /**
     * Text in the object's rectangle, see {@link MapObject#text()}.
     */
    TEXT,

    /**
     * A capsule inside the object's rectangle, as Tiled draws it from version 1.12 on.
     */
    CAPSULE;

    /**
     * Returns the name a file uses for the shape: the name of its element, or {@code rectangle}.
     *
     * @return the lower-case name, such as {@code polygon}
     */
    @NotNull
    @Contract(pure = true)
    public String fileName() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the shape of a file name.
     *
     * @param name the name {@link #fileName()} returns
     * @return the shape, or empty for an unknown name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public static Optional<ObjectShape> ofFileName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        for (final ObjectShape shape : values()) {
            if (shape.fileName().equals(name)) {
                return Optional.of(shape);
            }
        }
        return Optional.empty();
    }
}
