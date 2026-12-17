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

import de.splatgames.aether.datafixers.api.codec.Codec;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * A set of fields a person fills in, with reusable presets, and the check of a values object against it.
 *
 * <p>A module describes data whose shape its users decide, such as the custom fields of a character, with a schema:
 * {@link #of(Field...)} lists the fields in the order they are shown, {@link #withPreset(Field)} adds a preset, a
 * field whose attributes other fields of the same type take with {@link Field#withPreset(String)}. A schema is itself
 * data: it is stored in the module's documents with {@link #CODEC} and changed by people, so its values are checked
 * with {@link FieldValues#check(FieldSchema, JsonNode, FieldTypes)} and never trusted.
 *
 * <p>Since people remove presets too, a field may name a preset the schema no longer has, or one of another type. The
 * field is then used as it is, with its own attributes only, and {@link #presetProblems()} names it, so an editor can
 * show it; the schema stays usable.
 *
 * <h2>The check never coerces</h2>
 * {@link FieldValues#check(FieldSchema, JsonNode, FieldTypes)} takes the values exactly as they are: the text
 * {@code "12"} is not a whole number, the number {@code 3.0} is not one either, {@code "true"} is not a yes. Every
 * value that does not have the form of its field's type is a violation and stays as it is, so changing a schema never
 * changes a stored value, and what passed the check is what an export writes.
 *
 * <h2>JSON form</h2>
 * {@link #CODEC} writes {@code {"fields": [...], "presets": [...]}}; each field is an object with the names of the
 * {@link Field} components, its label and placeholder as {@code {"text": ..., "translations": {...}}} and its type
 * as {@code {"kind": "int"}}, {@code {"kind": "choice", "options": [...]}}, {@code {"kind": "list", "item": {...}}},
 * {@code {"kind": "group", "fields": [...]}}, {@code {"kind": "reference", "documentTypes": [...]}} or
 * {@code {"kind": "custom", "custom": "<module>/<name>"}}, the kind being the lower-case {@link FieldType.Kind} name.
 * Attributes at their default are left out (no presets, not mandatory, not read-only, included in exports); reading
 * accepts them written out, and JSON {@code null} for an absent attribute. A whole number is written without a
 * fraction. Reading refuses what the records refuse, a flag or a bound written as text, and a schema without its
 * {@code fields}.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param fields  the fields, in the order they are shown; each id once
 * @param presets the presets by id, in the order they were added
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Field
 * @see FieldType
 * @see FieldValues
 */
public record FieldSchema(@NotNull @Unmodifiable List<Field> fields,
                          @NotNull @Unmodifiable Map<String, Field> presets) {

    /**
     * Reads and writes a schema in its JSON form; see the type's description. Records that hold a schema derive
     * their codec with it.
     */
    @NotNull
    public static final Codec<FieldSchema> CODEC = new FieldSchemaJson();

    /**
     * Validates the components and copies them.
     *
     * @throws NullPointerException     if a component, an element, a key or a value is {@code null}
     * @throws IllegalArgumentException if a field id repeats within its object, a preset is stored under another id
     *                                  than its own, or a preset names a preset itself
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FieldSchema {
        fields = List.copyOf(fields);
        presets = Collections.unmodifiableMap(new LinkedHashMap<>(presets));
        for (final Map.Entry<String, Field> entry : presets.entrySet()) {
            if (!entry.getKey().equals(entry.getValue().id())) {
                throw new IllegalArgumentException("The preset " + entry.getValue().id() + " is stored under the id "
                        + entry.getKey());
            }
            if (entry.getValue().preset().isPresent()) {
                throw new IllegalArgumentException("The preset " + entry.getKey() + " names a preset itself");
            }
        }
        checkIds(fields);
    }

    /**
     * Returns a schema of the given fields, without presets.
     *
     * @param fields the fields, in the order they are shown; each id once
     * @return the schema
     * @throws NullPointerException     if {@code fields} or a field is {@code null}
     * @throws IllegalArgumentException if a field id repeats within its object
     */
    @NotNull
    @Contract("_ -> new")
    public static FieldSchema of(@NotNull final Field... fields) {
        return new FieldSchema(List.of(fields), Map.of());
    }

    /**
     * Returns this schema with one more preset, or with the preset of the same id replaced.
     *
     * @param preset the preset; its id is the preset id, its type the type of the fields that may use it
     * @return a copy
     * @throws NullPointerException     if {@code preset} is {@code null}
     * @throws IllegalArgumentException if the preset names a preset itself
     */
    @NotNull
    @Contract("_ -> new")
    public FieldSchema withPreset(@NotNull final Field preset) {
        final Map<String, Field> more = new LinkedHashMap<>(this.presets);
        more.put(Objects.requireNonNull(preset, "preset").id(), preset);
        return new FieldSchema(this.fields, more);
    }

    /**
     * Returns the fields with their presets applied, in the order they are shown; the fields of groups too, also of
     * groups inside lists.
     *
     * @return the resolved fields, none of which names a preset of this schema
     */
    @NotNull
    @Unmodifiable
    public List<Field> resolved() {
        return this.fields.stream().map(this::resolve).toList();
    }

    /**
     * Checks values against the schema without custom types, as
     * {@link FieldValues#check(FieldSchema, JsonNode)} does.
     *
     * @param values the values, a JSON object keyed by field id; never changed
     * @return the violations; empty if every value fits
     * @throws NullPointerException if {@code values} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<FieldViolation> check(@NotNull final JsonNode values) {
        return FieldValues.check(this, values);
    }

    /**
     * Names the fields whose preset is missing or of another type, with the paths of fields inside groups.
     *
     * @return one line per such field, in field order; empty if every preset fits
     */
    @NotNull
    @Unmodifiable
    public List<String> presetProblems() {
        final List<String> problems = new ArrayList<>();
        this.presetProblems("", this.fields, problems);
        return List.copyOf(problems);
    }

    /**
     * Applies a field's preset, if the schema has it with the same type, and the presets of the fields of its groups,
     * also of groups inside lists.
     *
     * @param field the field
     * @return the field with its preset applied, or the field itself
     */
    @NotNull
    Field resolve(@NotNull final Field field) {
        final Field merged = field.preset().map(this.presets::get).filter(preset -> preset.type().equals(field.type()))
                .map(field::mergedWith).orElse(field);
        final FieldType type = this.resolveType(merged.type());
        if (type.equals(merged.type())) {
            return merged;
        }
        return new Field(merged.id(), merged.label(), type, merged.mandatory(), merged.readOnly(), merged.unit(),
                merged.placeholder(), merged.defaultValue(), merged.min(), merged.max(), merged.pattern(),
                merged.maxLength(), merged.includedInExport(), merged.preset());
    }

    /**
     * Applies the presets of the fields of a group, or of the groups inside a list.
     *
     * @param type the type
     * @return the type with its fields resolved, or the type itself
     */
    @NotNull
    private FieldType resolveType(@NotNull final FieldType type) {
        return switch (type.kind()) {
            case GROUP -> new FieldType(type.kind(), type.options(), type.item(),
                    type.fields().stream().map(this::resolve).toList(), type.documentTypes(), type.custom());
            case LIST -> new FieldType(type.kind(), type.options(), type.item().map(this::resolveType), type.fields(),
                    type.documentTypes(), type.custom());
            default -> type;
        };
    }

    /**
     * Collects the preset problems of some fields.
     *
     * @param path     the path of the object holding the fields
     * @param fields   the fields
     * @param problems receives the problems
     */
    private void presetProblems(@NotNull final String path,
                                @NotNull final List<Field> fields,
                                @NotNull final List<String> problems) {
        for (final Field field : fields) {
            final String at = path.isEmpty() ? field.id() : path + "." + field.id();
            if (field.preset().isPresent()) {
                final Field preset = this.presets.get(field.preset().get());
                if (preset == null) {
                    problems.add("The field " + at + " names the preset " + field.preset().get()
                            + ", which the schema lacks");
                } else if (!preset.type().equals(field.type())) {
                    problems.add("The field " + at + " has another type than its preset " + preset.id());
                }
            }
            final FieldType type = innermost(field.type());
            if (type.kind() == FieldType.Kind.GROUP) {
                this.presetProblems(at, type.fields(), problems);
            }
        }
    }

    /**
     * Returns the item type of nested lists, or the type itself.
     *
     * @param type the type
     * @return the innermost type that is no list
     */
    @NotNull
    private static FieldType innermost(@NotNull final FieldType type) {
        FieldType current = type;
        while (current.kind() == FieldType.Kind.LIST) {
            current = current.item().orElseThrow();
        }
        return current;
    }

    /**
     * Fails if a field id repeats within its object, in groups too.
     *
     * @param fields the fields of one object
     * @throws IllegalArgumentException if an id repeats
     */
    private static void checkIds(@NotNull final List<Field> fields) {
        final Set<String> ids = new HashSet<>();
        for (final Field field : fields) {
            if (!ids.add(field.id())) {
                throw new IllegalArgumentException("The schema has two fields with the id " + field.id());
            }
            final FieldType type = innermost(field.type());
            if (type.kind() == FieldType.Kind.GROUP) {
                checkIds(type.fields());
            }
        }
    }
}
