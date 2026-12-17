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

package de.splatgames.parison.map.api.tilemap;

import de.splatgames.parison.map.api.layer.Layer;
import de.splatgames.parison.map.api.tileset.ImageVariant;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A dimension a map varies along, such as the seasons or day and night, with its values.
 *
 * <p>Layers can be bound to one value ({@link Layer#variant()}), so they show only under it, and images can have a file
 * per value ({@link ImageVariant}). The base value is the one the map shows when no value is chosen; a layer bound to
 * no value shows under every value.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id     the dimension's id, unique in its map, such as {@code season}
 * @param name   the name people read
 * @param values the values, in the order people choose them, such as {@code spring}, {@code summer}
 * @param base   the value shown when none is chosen; one of {@code values}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see VariantBinding
 */
public record VariantDimension(@NotNull String id,
                               @NotNull String name,
                               @NotNull @Unmodifiable List<String> values,
                               @NotNull String base) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if the id is empty, a value is empty or listed twice, or the base is not a
     *                                  value
     */
    @SuppressWarnings("RequireJavadocComplete")
    public VariantDimension {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        values = List.copyOf(values);
        Objects.requireNonNull(base, "base");
        if (id.isEmpty()) {
            throw new IllegalArgumentException("A variant dimension has an id");
        }
        if (values.stream().anyMatch(String::isEmpty) || values.stream().distinct().count() != values.size()) {
            throw new IllegalArgumentException("The values of a variant dimension are distinct and not empty");
        }
        if (!values.contains(base)) {
            throw new IllegalArgumentException("The base value \"" + base + "\" is not one of " + values);
        }
    }
}
