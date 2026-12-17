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

import de.splatgames.parison.map.api.property.Property;
import java.util.Locale;
import java.util.Objects;
import java.util.Optional;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;

/**
 * The type of a {@link SchemaField}'s value: what people may enter, how it is checked, and how it is written to Tiled.
 *
 * <p>Every value is kept as the text Tiled writes, in a {@link Property}; the type says how to read that text. The
 * table names the Tiled property type each value type is written as; a field with a {@link ValueCodec} is written as a
 * {@code string} whatever its type, since its text follows the codec's grammar.
 *
 * <table>
 *   <caption>Value types</caption>
 *   <tr><th>Type</th><th>Text</th><th>Written to Tiled as</th></tr>
 *   <tr><td>{@link #TEXT}, {@link #MULTILINE}</td><td>any text</td><td>{@code string}</td></tr>
 *   <tr><td>{@link #INT}</td><td>a whole number such as {@code -12}</td><td>{@code int}</td></tr>
 *   <tr><td>{@link #FLOAT}</td><td>a number such as {@code 0.5}</td><td>{@code float}</td></tr>
 *   <tr><td>{@link #BOOL}</td><td>{@code true} or {@code false}</td><td>{@code bool}</td></tr>
 *   <tr><td>{@link #COLOR}</td><td>{@code #rrggbb}, {@code #aarrggbb} or empty</td><td>{@code color}</td></tr>
 *   <tr><td>{@link #ENUM}</td><td>a value name, names joined by commas for flags, or the index or bit mask when
 *       stored as numbers</td><td>{@code string} or {@code int}, with the enum's {@code propertytype}</td></tr>
 *   <tr><td>{@link #VECTOR}</td><td>numbers joined by commas, such as {@code 0.3,0.36,0.6}</td>
 *       <td>{@code string}</td></tr>
 *   <tr><td>{@link #LIST}</td><td>items, each of the field's item type</td><td>{@code list}</td></tr>
 *   <tr><td>{@link #CLASS}</td><td>members, checked by the field's member schema</td><td>{@code class}, with its
 *       {@code propertytype}</td></tr>
 *   <tr><td>{@link #FILE}</td><td>a path, resolved to a file or a document</td><td>{@code file}</td></tr>
 *   <tr><td>{@link #OBJECT}</td><td>an object of the same map by its Tiled id, {@code 0} for none</td>
 *       <td>{@code object}</td></tr>
 *   <tr><td>{@link #LOCATION}</td><td>{@code <map document id>#<object id>}</td><td>{@code string}</td></tr>
 *   <tr><td>{@link #MAP}</td><td>a map document's id</td><td>{@code string}</td></tr>
 *   <tr><td>{@link #REFERENCE}</td><td>the target id of another module's reference kind</td>
 *       <td>{@code string}</td></tr>
 * </table>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see SchemaField
 */
public enum ValueType {

    /**
     * A line of text.
     */
    TEXT("string"),

    /**
     * Text of several lines; checked as {@link #TEXT}, shown in a larger field.
     */
    MULTILINE("string"),

    /**
     * A whole number of 64 bits.
     */
    INT("int"),

    /**
     * A finite floating-point number.
     */
    FLOAT("float"),

    /**
     * A truth value.
     */
    BOOL("bool"),

    /**
     * A color as Tiled writes it.
     */
    COLOR("color"),

    /**
     * One of the field's named values, or a set of them when the field has flags.
     */
    ENUM("string"),

    /**
     * Two to four numbers, such as a position or a color's channels.
     */
    VECTOR("string"),

    /**
     * A list of values of one item type.
     */
    LIST("list"),

    /**
     * A structure of members, a Tiled custom class.
     */
    CLASS("class"),

    /**
     * A file or a document of the project, by its path.
     */
    FILE("file"),

    /**
     * Another object of the same map.
     */
    OBJECT("object"),

    /**
     * A location: an object of any map, by the map's id and the object's stable id.
     */
    LOCATION("string"),

    /**
     * A map document.
     */
    MAP("string"),

    /**
     * Something another module defines, by the target id of its reference kind.
     */
    REFERENCE("string");

    /**
     * The Tiled property type the value type is written as by default.
     */
    @NotNull
    private final String tiledType;

    /**
     * Creates a constant.
     *
     * @param tiledType the Tiled property type the value type is written as by default
     */
    ValueType(@NotNull final String tiledType) {
        this.tiledType = tiledType;
    }

    /**
     * Returns the name the JSON form of a schema uses for the type.
     *
     * @return the lower-case name, such as {@code multiline}
     */
    @NotNull
    @Contract(pure = true)
    public String jsonName() {
        return this.name().toLowerCase(Locale.ROOT);
    }

    /**
     * Returns the Tiled property type a field of this type is written as, when it has no codec and, for
     * {@link #ENUM}, stores names.
     *
     * @return the Tiled type, such as {@code int} or {@code string}
     * @see SchemaField#tiledType()
     */
    @NotNull
    @Contract(pure = true)
    public String tiledType() {
        return this.tiledType;
    }

    /**
     * Returns the type of a JSON name.
     *
     * @param name the name, as {@link #jsonName()} returns it
     * @return the type, or empty if no type has this name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public static Optional<ValueType> ofJsonName(@NotNull final String name) {
        Objects.requireNonNull(name, "name");
        for (final ValueType type : values()) {
            if (type.jsonName().equals(name)) {
                return Optional.of(type);
            }
        }
        return Optional.empty();
    }
}
