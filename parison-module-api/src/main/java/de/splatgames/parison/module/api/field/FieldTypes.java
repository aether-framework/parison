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


package de.splatgames.parison.module.api.field;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.extension.ExtensionPoint;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The custom field types a check knows, by id, and the extension point modules contribute them at.
 *
 * <p>A module contributes a {@link CustomFieldType} at {@link #POINT}; its id is the contributor's module id, a slash
 * and the type's {@linkplain CustomFieldType#name() name}, for example {@code core.world/condition}. The platform
 * gathers the contributions of the active modules into one instance and hands it to
 * {@link FieldValues#check(FieldSchema, tools.jackson.databind.JsonNode, FieldTypes)}. A custom type the instance
 * does not know accepts every value but {@code null}, so a schema stays usable while its contributor is absent.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see CustomFieldType
 */
public final class FieldTypes {

    /**
     * Where modules contribute custom field types: {@code core.fields/field-types@1}. The platform owns the point,
     * so a contributor needs no dependency on another module.
     */
    @NotNull
    public static final ExtensionPoint<CustomFieldType> POINT = ExtensionPoint.of(ModuleId.of("core.fields"),
            "field-types", 1, CustomFieldType.class);

    /**
     * No custom types: every custom value but {@code null} is accepted.
     */
    @NotNull
    public static final FieldTypes NONE = new FieldTypes(Map.of());

    /**
     * The form of a type's name.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("[a-z](?:-?[a-z0-9])*");

    /**
     * The types by id, in the order they were given.
     */
    @NotNull
    @Unmodifiable
    private final Map<String, CustomFieldType> types;

    /**
     * Creates the instance.
     *
     * @param types the types by id, already copied
     */
    private FieldTypes(@NotNull final Map<String, CustomFieldType> types) {
        this.types = types;
    }

    /**
     * Returns the types of a map from id to type.
     *
     * @param types the types, keyed by {@code <module id>/<name>}; each key ends with its type's name
     * @return the instance
     * @throws NullPointerException     if {@code types}, a key or a type is {@code null}
     * @throws IllegalArgumentException if a key is not a module id, a slash and the type's name
     */
    @NotNull
    @Contract("_ -> new")
    public static FieldTypes of(@NotNull final Map<String, ? extends CustomFieldType> types) {
        Objects.requireNonNull(types, "types");
        final Map<String, CustomFieldType> copy = new LinkedHashMap<>();
        for (final Map.Entry<String, ? extends CustomFieldType> entry : types.entrySet()) {
            final String id = Objects.requireNonNull(entry.getKey(), "id");
            final CustomFieldType type = Objects.requireNonNull(entry.getValue(), "type");
            copy.put(id(ModuleId.of(module(id)), type).equals(id) ? id : mismatch(id, type), type);
        }
        return new FieldTypes(Collections.unmodifiableMap(copy));
    }

    /**
     * Returns the id of a contributed type: the contributor's module id, a slash and the type's name.
     *
     * @param contributor the module that contributed the type
     * @param type        the type
     * @return the id, for example {@code core.world/condition}
     * @throws NullPointerException     if an argument or the type's name is {@code null}
     * @throws IllegalArgumentException if the type's name breaks its form
     */
    @NotNull
    public static String id(@NotNull final ModuleId contributor, @NotNull final CustomFieldType type) {
        Objects.requireNonNull(contributor, "contributor");
        final String name = Objects.requireNonNull(Objects.requireNonNull(type, "type").name(), "name");
        if (name.length() > FieldType.MAX_NAME_LENGTH || !NAME.matcher(name).matches()) {
            throw new IllegalArgumentException("Invalid custom field type name \"" + name + "\": use a lower-case "
                    + "letter, then lower-case letters, digits and single inner hyphens, for example condition");
        }
        return contributor.value() + "/" + name;
    }

    /**
     * Returns the type of an id.
     *
     * @param id the id, as {@link FieldType#custom()} holds it
     * @return the type, or empty if no active module contributes it
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<CustomFieldType> find(@NotNull final String id) {
        return Optional.ofNullable(this.types.get(Objects.requireNonNull(id, "id")));
    }

    /**
     * Returns every type by id.
     *
     * @return the types, in the order they were given
     */
    @NotNull
    @Unmodifiable
    public Map<String, CustomFieldType> all() {
        return this.types;
    }

    /**
     * Returns the module part of an id.
     *
     * @param id the id
     * @return the text before the slash
     * @throws IllegalArgumentException if the id has no slash
     */
    @NotNull
    private static String module(@NotNull final String id) {
        final int slash = id.indexOf('/');
        if (slash < 0) {
            throw new IllegalArgumentException("Invalid custom field type id \"" + id + "\": use the module id, a "
                    + "slash and the name, for example core.world/condition");
        }
        return id.substring(0, slash);
    }

    /**
     * Fails for an id that does not end with its type's name.
     *
     * @param id   the id
     * @param type the type
     * @return never
     * @throws IllegalArgumentException always
     */
    @NotNull
    private static String mismatch(@NotNull final String id, @NotNull final CustomFieldType type) {
        throw new IllegalArgumentException("The custom field type " + type.name() + " is listed under the id " + id
                + "; list it under its module id, a slash and its name");
    }
}
