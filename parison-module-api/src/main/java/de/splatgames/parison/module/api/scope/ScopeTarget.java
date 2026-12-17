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
package de.splatgames.parison.module.api.scope;

import de.splatgames.parison.module.api.document.DocumentPath;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The place one change touches, as a {@link ScopeResolver} is asked about it: a value at a path, fields of an object,
 * or a rectangle of grid cells.
 *
 * <p>The cases are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ScopeResolver
 */
public sealed interface ScopeTarget {

    /**
     * A value at a path of a document stored as one whole.
     *
     * @param path the place of the value
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Leaf(@NotNull DocumentPath path) implements ScopeTarget {

        /**
         * Validates the component.
         *
         * @throws NullPointerException if {@code path} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Leaf {
            Objects.requireNonNull(path, "path");
        }
    }

    /**
     * Fields of one object of an object set; all of them for a creation or a deletion.
     *
     * @param part   the name of the object kind
     * @param layer  the layer
     * @param id     the object's id
     * @param fields the properties the change sets or removes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record ObjectFields(@NotNull String part,
                        @NotNull String layer,
                        @NotNull String id,
                        @NotNull @Unmodifiable Set<String> fields) implements ScopeTarget {

        /**
         * Validates the components and copies the fields.
         *
         * @throws NullPointerException if a component or a field is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public ObjectFields {
            Objects.requireNonNull(part, "part");
            Objects.requireNonNull(layer, "layer");
            Objects.requireNonNull(id, "id");
            fields = Set.copyOf(fields);
        }
    }

    /**
     * A rectangle of cells of a grid layer.
     *
     * @param part   the name of the grid kind
     * @param layer  the layer
     * @param x      the first column
     * @param y      the first row
     * @param width  the columns, at least 1
     * @param height the rows, at least 1
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Cells(@NotNull String part, @NotNull String layer, int x, int y, int width, int height)
            implements ScopeTarget {

        /**
         * Validates the components.
         *
         * @throws NullPointerException     if {@code part} or {@code layer} is {@code null}
         * @throws IllegalArgumentException if {@code width} or {@code height} is less than 1
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Cells {
            Objects.requireNonNull(part, "part");
            Objects.requireNonNull(layer, "layer");
            if (width < 1 || height < 1) {
                throw new IllegalArgumentException("A rectangle of cells is at least one cell wide and high");
            }
        }
    }
}
