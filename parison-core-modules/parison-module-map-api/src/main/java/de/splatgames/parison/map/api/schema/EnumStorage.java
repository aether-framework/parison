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

package de.splatgames.parison.map.api.schema;

import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * How an {@link ValueType#ENUM} field's value is written, as Tiled's enums choose it.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SchemaField#storage()
 */
public enum EnumStorage {

    /**
     * The value's name, or the names joined by commas for flags; written as a Tiled {@code string}.
     */
    STRING,

    /**
     * The value's index from 0, or a bit mask with bit {@code i} for value {@code i} for flags; written as a Tiled
     * {@code int}.
     */
    INT;

    /**
     * Returns the name the JSON form of a schema and Tiled's project file use.
     *
     * @return {@code string} or {@code int}
     */
    @NotNull
    @Contract(pure = true)
    public String jsonName() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the storage of a JSON name.
     *
     * @param name the name, as {@link #jsonName()} returns it
     * @return the storage, or empty if none has this name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public static Optional<EnumStorage> ofJsonName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        for (final EnumStorage storage : values()) {
            if (storage.jsonName().equals(name)) {
                return Optional.of(storage);
            }
        }
        return Optional.empty();
    }
}
