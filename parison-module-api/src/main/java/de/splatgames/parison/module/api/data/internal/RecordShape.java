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

package de.splatgames.parison.module.api.data.internal;

import java.lang.invoke.MethodHandle;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A record, written as a JSON object with one field per component.
 *
 * <p>The shape is identified by its record class, and compared by identity: a record that contains itself refers to
 * its own shape. The walk creates the shape first and sets its components once it has walked them, so a component
 * can reach the shape of the record being walked.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class RecordShape implements Shape {

    /**
     * The record class.
     */
    @NotNull
    private final Class<?> type;

    /**
     * The components in declaration order, set once by {@link #complete(List, MethodHandle)}.
     */
    @Nullable
    private volatile List<Component> components;

    /**
     * The canonical constructor, set once by {@link #complete(List, MethodHandle)}.
     */
    @Nullable
    private volatile MethodHandle constructor;

    /**
     * Creates the shape of a record whose components are not walked yet.
     *
     * @param type the record class
     */
    RecordShape(@NotNull final Class<?> type) {
        this.type = type;
    }

    /**
     * Sets the components and the constructor.
     *
     * @param components  the components in declaration order
     * @param constructor the canonical constructor
     */
    void complete(@NotNull final List<Component> components, @NotNull final MethodHandle constructor) {
        this.components = List.copyOf(components);
        this.constructor = constructor;
    }

    /**
     * Returns the record class.
     *
     * @return the record class
     */
    @NotNull
    @Contract(pure = true)
    public Class<?> type() {
        return this.type;
    }

    /**
     * Returns the simple name of the record, for messages.
     *
     * @return the simple name
     */
    @NotNull
    @Contract(pure = true)
    public String name() {
        return this.type.getSimpleName();
    }

    /**
     * Returns the components.
     *
     * @return the components in declaration order
     * @throws IllegalStateException if the walk has not finished the record yet
     */
    @NotNull
    @Unmodifiable
    public List<Component> components() {
        final List<Component> known = this.components;
        if (known == null) {
            throw new IllegalStateException("The components of " + this.type.getName() + " are read before the walk "
                    + "has finished");
        }
        return known;
    }

    /**
     * Returns the canonical constructor.
     *
     * @return the constructor, taking the components in declaration order
     * @throws IllegalStateException if the walk has not finished the record yet
     */
    @NotNull
    public MethodHandle constructor() {
        final MethodHandle known = this.constructor;
        if (known == null) {
            throw new IllegalStateException("The constructor of " + this.type.getName() + " is read before the walk "
                    + "has finished");
        }
        return known;
    }

    /**
     * Returns the record class name.
     *
     * @return a text for debugging
     */
    @NotNull
    @Override
    public String toString() {
        return "RecordShape[" + this.type.getName() + "]";
    }

    /**
     * One component of a record.
     *
     * @param name        the component name, which is also the field name
     * @param accessor    the accessor
     * @param kind        how a missing field is treated
     * @param shape       the shape of the value; for an {@code Optional} component the shape of its content
     * @param bounds      the bounds the value is checked against
     * @param description the description of the field, or {@code null} if it has none
     * @param example     the example value as written in the declaration, or {@code null} if it has none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Component(@NotNull String name,
                            @NotNull MethodHandle accessor,
                            @NotNull FieldKind kind,
                            @NotNull Shape shape,
                            @NotNull Bounds bounds,
                            @Nullable String description,
                            @Nullable String example) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code description} and {@code example} is
         *                              {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Component {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(accessor, "accessor");
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(shape, "shape");
            Objects.requireNonNull(bounds, "bounds");
        }
    }

    /**
     * How a missing field is treated when decoding.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum FieldKind {

        /**
         * A missing field is an error.
         */
        REQUIRED,

        /**
         * An {@code Optional} component: a missing field is empty, an empty value is left out.
         */
        OPTIONAL,

        /**
         * A {@code List} component: a missing field is an empty list.
         */
        LIST,

        /**
         * A {@code Map} component: a missing field is an empty map.
         */
        MAP
    }
}
