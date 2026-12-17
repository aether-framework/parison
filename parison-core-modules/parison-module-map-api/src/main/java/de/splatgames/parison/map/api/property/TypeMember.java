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
import de.splatgames.parison.map.api.form.JsonValue;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * One member of a custom class: its name, type and default value.
 *
 * <p>The default value is kept as the file wrote it: a number, text or boolean for a scalar type, an object of
 * members for a class type.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param name         the name
 * @param type         the type, as for a {@link Property}
 * @param propertyType the custom type a class or enum member names, if any
 * @param value        the default value
 * @param unknown      the members the reader does not know
 * @param form         how the file wrote the member's object, where that is not Tiled's way
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PropertyType#members()
 */
public record TypeMember(@NotNull String name,
                         @NotNull String type,
                         @NotNull Optional<String> propertyType,
                         @NotNull JsonValue value,
                         @NotNull @Unmodifiable List<JsonMember> unknown,
                         @NotNull Optional<JsonForm> form) {

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public TypeMember {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(propertyType, "propertyType");
        Objects.requireNonNull(value, "value");
        unknown = List.copyOf(unknown);
        Objects.requireNonNull(form, "form");
    }
}
