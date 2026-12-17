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

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.form.FileForm;
import de.splatgames.parison.map.api.form.JsonForm;
import de.splatgames.parison.map.api.form.JsonMember;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A project's custom types, the content of a document of the type {@link MapApi#TYPES}: the classes and enums of a
 * {@code .tiled-project} file.
 *
 * <p>Properties of maps, layers, objects and tiles name these types: a class property its class, an enum property its
 * enum. Everything else a project file says, its folders, compatibility version, commands and the rest, is kept as
 * written in {@link #unknown()}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param types   the classes and enums, in the order written
 * @param unknown the members of the file's object other than its types
 * @param form    how the file wrote its object, where that is not Tiled's way
 * @param file    how the file was laid out as a whole
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PropertyType
 */
public record ProjectTypes(@NotNull @Unmodifiable List<PropertyType> types,
                           @NotNull @Unmodifiable List<JsonMember> unknown,
                           @NotNull Optional<JsonForm> form,
                           @NotNull FileForm file) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if two types share an id
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ProjectTypes {
        types = List.copyOf(types);
        unknown = List.copyOf(unknown);
        Objects.requireNonNull(form, "form");
        Objects.requireNonNull(file, "file");
        if (types.stream().map(PropertyType::id).distinct().count() != types.size()) {
            throw new IllegalArgumentException("Two custom types share an id");
        }
    }

    /**
     * Returns the content of a new types document: no types.
     *
     * @return the types
     */
    @NotNull
    @Contract(pure = true)
    public static ProjectTypes empty() {
        return new ProjectTypes(List.of(), List.of(), Optional.empty(), FileForm.JSON);
    }

    /**
     * Returns the type with a name.
     *
     * @param name the type's name
     * @return the first type with the name, or empty if there is none
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    @Contract(pure = true)
    public Optional<PropertyType> type(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        return this.types.stream().filter(type -> type.name().equals(name)).findFirst();
    }
}
