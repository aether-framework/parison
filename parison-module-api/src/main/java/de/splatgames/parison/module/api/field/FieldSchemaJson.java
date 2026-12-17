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
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The codec of {@link FieldSchema#CODEC}: a field schema in its JSON form, written by hand because a field's bounds,
 * default value and recursive type are beyond what a derived codec reads.
 *
 * <p>Reading goes through the records' constructors, so it refuses exactly what they refuse, and adds the form rules:
 * a flag must be a JSON boolean, a bound a number, a length a whole number, a text a string. JSON {@code null} for an
 * attribute counts as absent. Types nest at most {@value #MAX_DEPTH} deep, so a hostile schema cannot exhaust the
 * stack.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FieldSchemaJson implements Codec<FieldSchema> {

    /**
     * How deep types may nest when read: lists in lists, groups in groups.
     */
    static final int MAX_DEPTH = 32;

    /**
     * Builds the written nodes.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Creates the codec; it holds no state.
     */
    FieldSchemaJson() {
        // Stateless.
    }

    /**
     * Encodes a schema.
     *
     * @param input  the schema
     * @param ops    the target format
     * @param prefix ignored; a schema is a whole value
     * @param <T>    the target's value type
     * @return the encoded schema
     */
    @NotNull
    @Override
    public <T> DataResult<T> encode(@NotNull final FieldSchema input,
                                    @NotNull final DynamicOps<T> ops,
                                    @NotNull final T prefix) {
        return DataResult.success(ops.convertTo(JsonNodeOps.INSTANCE, write(input)));
    }

    /**
     * Decodes a schema.
     *
     * @param ops   the source format
     * @param input the encoded schema
     * @param <T>   the source's value type
     * @return the schema and nothing left over, or an error naming what is wrong
     */
    @NotNull
    @Override
    public <T> DataResult<Pair<FieldSchema, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
        try {
            return DataResult.success(Pair.of(read(JsonNodeOps.INSTANCE.convertTo(ops, input)), ops.empty()));
        } catch (final IllegalArgumentException failure) {
            return DataResult.error("Invalid field schema: " + failure.getMessage());
        }
    }

    /**
     * Names the codec in messages.
     *
     * @return {@code FieldSchema.CODEC}
     */
    @NotNull
    @Override
    public String toString() {
        return "FieldSchema.CODEC";
    }

    /**
     * Writes a schema.
     *
     * @param schema the schema
     * @return its JSON form
     */
    @NotNull
    static ObjectNode write(@NotNull final FieldSchema schema) {
        final ObjectNode node = NODES.objectNode();
        node.set("fields", writeFields(schema.fields()));
        if (!schema.presets().isEmpty()) {
            node.set("presets", writeFields(List.copyOf(schema.presets().values())));
        }
        return node;
    }

    /**
     * Writes fields.
     *
     * @param fields the fields
     * @return an array of their JSON forms
     */
    @NotNull
    private static ArrayNode writeFields(@NotNull final List<Field> fields) {
        final ArrayNode array = NODES.arrayNode();
        for (final Field field : fields) {
            array.add(write(field));
        }
        return array;
    }

    /**
     * Writes a field, leaving out attributes at their default.
     *
     * @param field the field
     * @return its JSON form
     */
    @NotNull
    private static ObjectNode write(@NotNull final Field field) {
        final ObjectNode node = NODES.objectNode();
        node.put("id", field.id());
        node.set("label", write(field.label()));
        node.set("type", write(field.type()));
        if (field.mandatory()) {
            node.put("mandatory", true);
        }
        if (field.readOnly()) {
            node.put("readOnly", true);
        }
        field.unit().ifPresent(unit -> node.put("unit", unit));
        field.placeholder().ifPresent(placeholder -> node.set("placeholder", write(placeholder)));
        field.defaultValue().ifPresent(value -> node.set("defaultValue", value.deepCopy()));
        field.min().ifPresent(min -> node.set("min", number(min)));
        field.max().ifPresent(max -> node.set("max", number(max)));
        field.pattern().ifPresent(pattern -> node.put("pattern", pattern));
        field.maxLength().ifPresent(maxLength -> node.put("maxLength", maxLength));
        if (!field.includedInExport()) {
            node.put("includedInExport", false);
        }
        field.preset().ifPresent(preset -> node.put("preset", preset));
        return node;
    }

    /**
     * Writes a type, with only the components its kind uses.
     *
     * @param type the type
     * @return its JSON form
     */
    @NotNull
    private static ObjectNode write(@NotNull final FieldType type) {
        final ObjectNode node = NODES.objectNode();
        node.put("kind", type.kind().name().toLowerCase(Locale.ROOT));
        if (!type.options().isEmpty()) {
            final ArrayNode options = node.putArray("options");
            type.options().forEach(options::add);
        }
        type.item().ifPresent(item -> node.set("item", write(item)));
        if (!type.fields().isEmpty()) {
            node.set("fields", writeFields(type.fields()));
        }
        if (!type.documentTypes().isEmpty()) {
            final ArrayNode documentTypes = node.putArray("documentTypes");
            type.documentTypes().forEach(documentTypes::add);
        }
        type.custom().ifPresent(custom -> node.put("custom", custom));
        return node;
    }

    /**
     * Writes a localized text, leaving out empty translations.
     *
     * @param text the text
     * @return its JSON form
     */
    @NotNull
    private static ObjectNode write(@NotNull final LocalizedText text) {
        final ObjectNode node = NODES.objectNode();
        node.put("text", text.text());
        if (!text.translations().isEmpty()) {
            final ObjectNode translations = node.putObject("translations");
            text.translations().forEach(translations::put);
        }
        return node;
    }

    /**
     * Writes a number, a whole one without a fraction.
     *
     * @param number the number, finite
     * @return its JSON form
     */
    @NotNull
    private static JsonNode number(final double number) {
        return number == Math.rint(number) && Math.abs(number) < 1e15 ? NODES.numberNode((long) number)
                : NODES.numberNode(number);
    }

    /**
     * Reads a schema.
     *
     * @param node the JSON form
     * @return the schema
     * @throws IllegalArgumentException if the form or a record refuses it
     */
    @NotNull
    static FieldSchema read(@NotNull final JsonNode node) {
        object(node, "the schema");
        final List<Field> fields = readFields(required(node, "fields", "the schema"), "fields", 0);
        final Map<String, Field> presets = new LinkedHashMap<>();
        final JsonNode presetsNode = optional(node, "presets");
        if (presetsNode != null) {
            for (final Field preset : readFields(presetsNode, "presets", 0)) {
                if (presets.put(preset.id(), preset) != null) {
                    throw new IllegalArgumentException("The schema has two presets with the id " + preset.id());
                }
            }
        }
        return new FieldSchema(fields, presets);
    }

    /**
     * Reads an array of fields.
     *
     * @param node  the array
     * @param where names the array in a message
     * @param depth how deep the array's type nests
     * @return the fields
     * @throws IllegalArgumentException if the form or a record refuses it
     */
    @NotNull
    private static List<Field> readFields(@NotNull final JsonNode node, @NotNull final String where, final int depth) {
        if (!node.isArray()) {
            throw new IllegalArgumentException(where + " is not a list");
        }
        final List<Field> fields = new ArrayList<>();
        for (int index = 0; index < node.size(); index++) {
            fields.add(readField(node.get(index), where + "[" + index + "]", depth));
        }
        return fields;
    }

    /**
     * Reads a field.
     *
     * @param node  its JSON form
     * @param where names the field in a message
     * @param depth how deep the field's type nests
     * @return the field
     * @throws IllegalArgumentException if the form or a record refuses it
     */
    @NotNull
    private static Field readField(@NotNull final JsonNode node, @NotNull final String where, final int depth) {
        object(node, where);
        final String id = text(required(node, "id", where), where + ".id");
        final String at = where + " (" + id + ")";
        final LocalizedText label = readText(required(node, "label", at), at + ".label");
        final FieldType type = readType(required(node, "type", at), at + ".type", depth + 1);
        final Optional<String> unit = optionalText(node, "unit", at);
        final Optional<LocalizedText> placeholder = Optional.ofNullable(optional(node, "placeholder"))
                .map(value -> readText(value, at + ".placeholder"));
        final Optional<JsonNode> defaultValue = Optional.ofNullable(optional(node, "defaultValue"))
                .map(JsonNode::deepCopy);
        final OptionalDouble min = optionalNumber(node, "min", at);
        final OptionalDouble max = optionalNumber(node, "max", at);
        final Optional<String> pattern = optionalText(node, "pattern", at);
        final JsonNode maxLengthNode = optional(node, "maxLength");
        final OptionalInt maxLength;
        if (maxLengthNode == null) {
            maxLength = OptionalInt.empty();
        } else if (maxLengthNode.isInt()) {
            maxLength = OptionalInt.of(maxLengthNode.intValue());
        } else {
            throw new IllegalArgumentException(at + ".maxLength is not a whole number");
        }
        return new Field(id, label, type, flag(node, "mandatory", false, at), flag(node, "readOnly", false, at), unit,
                placeholder, defaultValue, min, max, pattern, maxLength, flag(node, "includedInExport", true, at),
                optionalText(node, "preset", at));
    }

    /**
     * Reads a type.
     *
     * @param node  its JSON form
     * @param where names the type in a message
     * @param depth how deep the type nests
     * @return the type
     * @throws IllegalArgumentException if the form or the record refuses it, or the type nests too deep
     */
    @NotNull
    private static FieldType readType(@NotNull final JsonNode node, @NotNull final String where, final int depth) {
        if (depth > MAX_DEPTH) {
            throw new IllegalArgumentException(where + " nests more than " + MAX_DEPTH + " types deep");
        }
        object(node, where);
        final String kindName = text(required(node, "kind", where), where + ".kind");
        FieldType.Kind kind = null;
        for (final FieldType.Kind candidate : FieldType.Kind.values()) {
            if (candidate.name().toLowerCase(Locale.ROOT).equals(kindName)) {
                kind = candidate;
            }
        }
        if (kind == null) {
            throw new IllegalArgumentException(where + ".kind \"" + kindName + "\" is not a kind of field");
        }
        final JsonNode itemNode = optional(node, "item");
        final JsonNode fieldsNode = optional(node, "fields");
        return new FieldType(kind, texts(node, "options", where),
                Optional.ofNullable(itemNode).map(item -> readType(item, where + ".item", depth + 1)),
                fieldsNode == null ? List.of() : readFields(fieldsNode, where + ".fields", depth),
                texts(node, "documentTypes", where), optionalText(node, "custom", where));
    }

    /**
     * Reads a localized text.
     *
     * @param node  its JSON form
     * @param where names the text in a message
     * @return the text
     * @throws IllegalArgumentException if the form or the record refuses it
     */
    @NotNull
    private static LocalizedText readText(@NotNull final JsonNode node, @NotNull final String where) {
        object(node, where);
        final String text = text(required(node, "text", where), where + ".text");
        final Map<String, String> translations = new LinkedHashMap<>();
        final JsonNode translationsNode = optional(node, "translations");
        if (translationsNode != null) {
            object(translationsNode, where + ".translations");
            for (final Map.Entry<String, JsonNode> entry : translationsNode.properties()) {
                translations.put(entry.getKey(), text(entry.getValue(), where + ".translations." + entry.getKey()));
            }
        }
        return LocalizedText.of(text, translations);
    }

    /**
     * Fails unless a node is an object.
     *
     * @param node  the node
     * @param where names it in a message
     * @throws IllegalArgumentException if it is no object
     */
    private static void object(@NotNull final JsonNode node, @NotNull final String where) {
        if (!node.isObject()) {
            throw new IllegalArgumentException(where + " is not an object");
        }
    }

    /**
     * Returns a property that must be there.
     *
     * @param node  the object
     * @param name  the property
     * @param where names the object in a message
     * @return the property's value, not {@code null}
     * @throws IllegalArgumentException if it is missing or {@code null}
     */
    @NotNull
    private static JsonNode required(@NotNull final JsonNode node,
                                     @NotNull final String name,
                                     @NotNull final String where) {
        final JsonNode value = optional(node, name);
        if (value == null) {
            throw new IllegalArgumentException(where + " has no " + name);
        }
        return value;
    }

    /**
     * Returns a property that may be absent.
     *
     * @param node the object
     * @param name the property
     * @return the property's value, or {@code null} if it is missing or JSON {@code null}
     */
    @Nullable
    private static JsonNode optional(@NotNull final JsonNode node, @NotNull final String name) {
        final JsonNode value = node.get(name);
        return value == null || value.isNull() || value.isMissingNode() ? null : value;
    }

    /**
     * Returns a string.
     *
     * @param node  the node
     * @param where names it in a message
     * @return its text
     * @throws IllegalArgumentException if it is no string
     */
    @NotNull
    private static String text(@NotNull final JsonNode node, @NotNull final String where) {
        if (!node.isString()) {
            throw new IllegalArgumentException(where + " is not text");
        }
        return node.stringValue();
    }

    /**
     * Returns an optional string property.
     *
     * @param node  the object
     * @param name  the property
     * @param where names the object in a message
     * @return its text, or empty if absent
     * @throws IllegalArgumentException if it is there but no string
     */
    @NotNull
    private static Optional<String> optionalText(@NotNull final JsonNode node,
                                                 @NotNull final String name,
                                                 @NotNull final String where) {
        final JsonNode value = optional(node, name);
        return value == null ? Optional.empty() : Optional.of(text(value, where + "." + name));
    }

    /**
     * Returns an optional array of strings.
     *
     * @param node  the object
     * @param name  the property
     * @param where names the object in a message
     * @return the strings, empty if absent
     * @throws IllegalArgumentException if it is there but no array of strings
     */
    @NotNull
    private static List<String> texts(@NotNull final JsonNode node,
                                      @NotNull final String name,
                                      @NotNull final String where) {
        final JsonNode value = optional(node, name);
        if (value == null) {
            return List.of();
        }
        if (!value.isArray()) {
            throw new IllegalArgumentException(where + "." + name + " is not a list");
        }
        final List<String> texts = new ArrayList<>();
        for (int index = 0; index < value.size(); index++) {
            texts.add(text(value.get(index), where + "." + name + "[" + index + "]"));
        }
        return texts;
    }

    /**
     * Returns an optional number property.
     *
     * @param node  the object
     * @param name  the property
     * @param where names the object in a message
     * @return the number, or empty if absent
     * @throws IllegalArgumentException if it is there but no number
     */
    @NotNull
    private static OptionalDouble optionalNumber(@NotNull final JsonNode node,
                                                 @NotNull final String name,
                                                 @NotNull final String where) {
        final JsonNode value = optional(node, name);
        if (value == null) {
            return OptionalDouble.empty();
        }
        if (!value.isNumber()) {
            throw new IllegalArgumentException(where + "." + name + " is not a number");
        }
        return OptionalDouble.of(value.doubleValue());
    }

    /**
     * Returns a boolean property.
     *
     * @param node     the object
     * @param name     the property
     * @param fallback the value if absent
     * @param where    names the object in a message
     * @return the flag
     * @throws IllegalArgumentException if it is there but no boolean
     */
    private static boolean flag(@NotNull final JsonNode node,
                                @NotNull final String name,
                                final boolean fallback,
                                @NotNull final String where) {
        final JsonNode value = optional(node, name);
        if (value == null) {
            return fallback;
        }
        if (!value.isBoolean()) {
            throw new IllegalArgumentException(where + "." + name + " is not true or false");
        }
        return value.booleanValue();
    }
}
