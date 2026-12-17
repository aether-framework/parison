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

package de.splatgames.parison.map.tiled.json;

import de.splatgames.parison.map.api.form.JsonForm;
import de.splatgames.parison.map.api.form.JsonValue;
import de.splatgames.parison.map.api.property.ProjectTypes;
import de.splatgames.parison.map.api.property.PropertyType;
import de.splatgames.parison.map.api.property.TypeMember;
import de.splatgames.parison.map.tiled.TiledException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * Reads and writes the custom types of Tiled's {@code .tiled-project} file, and keeps everything else it says.
 *
 * <p>Tiled writes {@code propertyTypes} as a list of classes ({@code color}, {@code drawFill}, {@code id},
 * {@code members}, {@code name}, {@code type}, {@code useAs}) and enums ({@code id}, {@code name},
 * {@code storageType}, {@code type}, {@code values}, {@code valuesAsFlags}), each class member with {@code name},
 * {@code propertyType} for a class or enum, {@code type} and {@code value}. The project's folders, commands and
 * settings pass through as written.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class ProjectJson {

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private ProjectJson() {
    }

    /**
     * Reads a project file.
     *
     * @param text the file as text
     * @return the project's types
     * @throws TiledException if the file is not a project
     */
    @NotNull
    public static ProjectTypes read(@NotNull final String text) {
        final QtJson.Parsed parsed = QtJson.parse(text);
        final JsonFields.Reader root = new JsonFields.Reader(parsed.value(), "The project");
        final List<PropertyType> types = new ArrayList<>();
        for (final JsonValue item : root.array("propertyTypes")) {
            types.add(readType(item));
        }
        final ProjectTypes plain = new ProjectTypes(types, root.unknown(), Optional.empty(), parsed.file());
        final Optional<JsonForm> form = root.form(fields(plain));
        try {
            return form.isEmpty() ? plain : new ProjectTypes(types, plain.unknown(), form, parsed.file());
        } catch (final IllegalArgumentException exception) {
            throw new TiledException(exception.getMessage());
        }
    }

    /**
     * Writes a project file.
     *
     * @param types the project's types
     * @return the file's bytes
     */
    @NotNull
    public static byte[] write(@NotNull final ProjectTypes types) {
        return QtJson.write(JsonFields.write(fields(types), types.unknown(), types.form()), types.file());
    }

    /**
     * Lists the members Tiled writes for a project's types.
     *
     * @param types the types
     * @return the members
     */
    @NotNull
    private static List<JsonFields.Field> fields(@NotNull final ProjectTypes types) {
        final List<JsonValue> items = new ArrayList<>();
        for (final PropertyType type : types.types()) {
            items.add(JsonFields.write(typeFields(type), type.unknown(), type.form()));
        }
        return List.of(new JsonFields.Field("propertyTypes", JsonValue.array(items), false));
    }

    /**
     * Reads one custom type.
     *
     * @param value the type's object
     * @return the type
     */
    @NotNull
    private static PropertyType readType(@NotNull final JsonValue value) {
        final JsonFields.Reader reader = new JsonFields.Reader(value, "A custom type");
        final double id = reader.number("id").orElse(0.0);
        if (id != Math.rint(id) || Math.abs(id) > Integer.MAX_VALUE) {
            throw new TiledException("A custom type's id is not a whole number");
        }
        final String name = reader.string("name").orElse("");
        final String type = reader.string("type").orElse("class");
        final Optional<String> color = reader.string("color");
        final Optional<Boolean> drawFill = reader.bool("drawFill");
        final List<String> useAs = strings(reader.array("useAs"), "useAs");
        final List<TypeMember> members = new ArrayList<>();
        for (final JsonValue item : reader.array("members")) {
            members.add(readMember(item));
        }
        final Optional<String> storageType = reader.string("storageType");
        final List<String> values = strings(reader.array("values"), "values");
        final Optional<Boolean> flags = reader.bool("valuesAsFlags");
        final PropertyType plain = new PropertyType((int) id, name, type, color, drawFill, useAs, members,
                storageType, values, flags, reader.unknown(), Optional.empty());
        final Optional<JsonForm> form = reader.form(typeFields(plain));
        return form.isEmpty() ? plain : new PropertyType((int) id, name, type, color, drawFill, useAs, members,
                storageType, values, flags, plain.unknown(), form);
    }

    /**
     * Lists the members Tiled writes for a custom type.
     *
     * @param type the type
     * @return the members
     */
    @NotNull
    private static List<JsonFields.Field> typeFields(@NotNull final PropertyType type) {
        final List<JsonValue> members = new ArrayList<>();
        for (final TypeMember member : type.members()) {
            members.add(JsonFields.write(memberFields(member), member.unknown(), member.form()));
        }
        final List<JsonValue> useAs = new ArrayList<>();
        type.useAs().forEach(use -> useAs.add(JsonValue.string(use)));
        final List<JsonValue> values = new ArrayList<>();
        type.values().forEach(each -> values.add(JsonValue.string(each)));
        return List.of(
                new JsonFields.Field("color", JsonValue.string(type.color().orElse("")), type.color().isEmpty()),
                new JsonFields.Field("drawFill", JsonValue.bool(type.drawFill().orElse(Boolean.FALSE)),
                        type.drawFill().isEmpty()),
                new JsonFields.Field("id", JsonValue.number(Integer.toString(type.id())), false),
                new JsonFields.Field("members", JsonValue.array(members), !type.isClass() && members.isEmpty()),
                new JsonFields.Field("name", JsonValue.string(type.name()), false),
                new JsonFields.Field("storageType", JsonValue.string(type.storageType().orElse("")),
                        type.storageType().isEmpty()),
                new JsonFields.Field("type", JsonValue.string(type.type()), false),
                new JsonFields.Field("useAs", JsonValue.array(useAs), !type.isClass() && useAs.isEmpty()),
                new JsonFields.Field("values", JsonValue.array(values), !type.isEnum() && values.isEmpty()),
                new JsonFields.Field("valuesAsFlags", JsonValue.bool(type.valuesAsFlags().orElse(Boolean.FALSE)),
                        type.valuesAsFlags().isEmpty()));
    }

    /**
     * Reads one member of a custom class.
     *
     * @param value the member's object
     * @return the member
     */
    @NotNull
    private static TypeMember readMember(@NotNull final JsonValue value) {
        final JsonFields.Reader reader = new JsonFields.Reader(value, "A member of a custom class");
        final String name = reader.string("name").orElse("");
        final String type = reader.string("type").orElse("string");
        final Optional<String> propertyType = reader.string("propertyType");
        final JsonValue taken = reader.take("value");
        final JsonValue defaultValue = taken == null ? JsonValue.string("") : taken;
        final TypeMember plain = new TypeMember(name, type, propertyType, defaultValue, reader.unknown(),
                Optional.empty());
        final Optional<JsonForm> form = reader.form(memberFields(plain));
        return form.isEmpty() ? plain : new TypeMember(name, type, propertyType, defaultValue, plain.unknown(), form);
    }

    /**
     * Lists the members Tiled writes for a member of a custom class.
     *
     * @param member the member
     * @return the members
     */
    @NotNull
    private static List<JsonFields.Field> memberFields(@NotNull final TypeMember member) {
        return List.of(new JsonFields.Field("name", JsonValue.string(member.name()), false),
                new JsonFields.Field("propertyType", JsonValue.string(member.propertyType().orElse("")),
                        member.propertyType().isEmpty()),
                new JsonFields.Field("type", JsonValue.string(member.type()), false),
                new JsonFields.Field("value", member.value(), false));
    }

    /**
     * Reads a list of strings.
     *
     * @param items the items
     * @param name  the member's name, for messages
     * @return the strings
     * @throws TiledException if an item is not a string
     */
    @NotNull
    private static List<String> strings(@NotNull final List<JsonValue> items, @NotNull final String name) {
        final List<String> strings = new ArrayList<>();
        for (final JsonValue item : items) {
            if (!"string".equals(item.kind())) {
                throw new TiledException("A custom type's " + name + " holds something other than a string");
            }
            strings.add(item.text());
        }
        return strings;
    }
}
