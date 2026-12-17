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

package de.splatgames.parison.map.api.property;

import de.splatgames.parison.map.api.form.JsonForm;
import de.splatgames.parison.map.api.form.JsonMember;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One custom type of a project: a class with members, or an enum with values.
 *
 * <p>A class ({@code type} {@code class}) has {@link #members()}, a color, whether it draws filled, and where it may
 * be used ({@link #useAs()}: {@code property}, {@code map}, {@code layer}, {@code object}, {@code tile},
 * {@code tileset}, {@code wangcolor}, {@code wangset}, {@code project}). An enum ({@code type} {@code enum}) has
 * {@link #values()}, stored as their names or their indexes ({@link #storageType()} {@code string} or {@code int}),
 * and may allow several values at once ({@link #valuesAsFlags()}). The components of the other kind are empty.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id            the type's id, unique in its project
 * @param name          the name properties use
 * @param type          {@code class} or {@code enum}; another value is kept as it is
 * @param color         a class's color as Tiled writes it, if written
 * @param drawFill      whether a class's objects are drawn filled, if written
 * @param useAs         where a class may be used, in the order written
 * @param members       a class's members, in the order written
 * @param storageType   how an enum is stored, if written
 * @param values        an enum's values, in order
 * @param valuesAsFlags whether an enum allows several values, if written
 * @param unknown       the members the reader does not know
 * @param form          how the file wrote the type's object, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ProjectTypes
 */
public record PropertyType(int id,
                           @NotNull String name,
                           @NotNull String type,
                           @NotNull Optional<String> color,
                           @NotNull Optional<Boolean> drawFill,
                           @NotNull @Unmodifiable List<String> useAs,
                           @NotNull @Unmodifiable List<TypeMember> members,
                           @NotNull Optional<String> storageType,
                           @NotNull @Unmodifiable List<String> values,
                           @NotNull Optional<Boolean> valuesAsFlags,
                           @NotNull @Unmodifiable List<JsonMember> unknown,
                           @NotNull Optional<JsonForm> form) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PropertyType {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(color, "color");
        Objects.requireNonNull(drawFill, "drawFill");
        useAs = List.copyOf(useAs);
        members = List.copyOf(members);
        Objects.requireNonNull(storageType, "storageType");
        values = List.copyOf(values);
        Objects.requireNonNull(valuesAsFlags, "valuesAsFlags");
        unknown = List.copyOf(unknown);
        Objects.requireNonNull(form, "form");
    }

    /**
     * Tells whether the type is a class.
     *
     * @return {@code true} for the type {@code class}
     */
    public boolean isClass() {
        return "class".equals(this.type);
    }

    /**
     * Tells whether the type is an enum.
     *
     * @return {@code true} for the type {@code enum}
     */
    public boolean isEnum() {
        return "enum".equals(this.type);
    }
}
