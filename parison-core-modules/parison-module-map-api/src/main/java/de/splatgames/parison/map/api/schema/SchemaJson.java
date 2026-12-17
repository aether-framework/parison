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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.dynamic.DynamicOps;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.aether.datafixers.api.util.Pair;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The JSON form of a {@link PropertySchema}, which the browser reads: {@link PropertySchema#CODEC}.
 *
 * <p>A schema is {@code {"closed": false, "fields": [...]}}. A field has its {@code name} and {@code type} and only the
 * keys it needs: {@code label} and {@code description} (localized texts, {@code {"en": ..., "de": ..., "ja": ...}}),
 * {@code required} when true, {@code default}, {@code unit}, {@code min}, {@code max}, {@code step}, {@code pattern},
 * {@code maxLength}, for enums {@code values}, {@code flags} when true and {@code storage}, {@code members} for
 * classes, {@code item} for lists, {@code arity} for vectors, {@code reference} for references, {@code kinds} for
 * objects and locations when not empty, {@code propertyType}, and {@code codec}, the id of the field's codec. Whole
 * numbers are written without a fraction. Reading ignores keys it does not know, so a newer browser form stays
 * readable, and ignores {@code codec}, since a codec is code: a decoded field has none.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaJson implements Codec<PropertySchema> {

    /**
     * The nodes of the encoding.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Creates the codec.
     */
    SchemaJson() {
        // Stateless.
    }

    /**
     * Encodes a schema.
     *
     * @param <T>    the format
     * @param input  the schema
     * @param ops    the format's operations
     * @param prefix the value to encode into, unused
     * @return the encoding
     */
    @NotNull
    @Override
    public <T> DataResult<T> encode(@NotNull final PropertySchema input,
                                    @NotNull final DynamicOps<T> ops,
                                    @NotNull final T prefix) {
        return DataResult.success(ops.convertTo(JsonNodeOps.INSTANCE, toJson(input)));
    }

    /**
     * Decodes a schema.
     *
     * @param <T>   the format
     * @param ops   the format's operations
     * @param input the encoding
     * @return the schema, or an error naming the first problem
     */
    @NotNull
    @Override
    public <T> DataResult<Pair<PropertySchema, T>> decode(@NotNull final DynamicOps<T> ops, @NotNull final T input) {
        try {
            return DataResult.success(Pair.of(fromJson(JsonNodeOps.INSTANCE.convertTo(ops, input), "schema"),
                    ops.empty()));
        } catch (final IllegalArgumentException | IllegalStateException failure) {
            return DataResult.error(failure.getMessage());
        }
    }

    /**
     * Names the codec.
     *
     * @return {@code PropertySchema.CODEC}
     */
    @NotNull
    @Override
    public String toString() {
        return "PropertySchema.CODEC";
    }

    /**
     * Writes a schema.
     *
     * @param schema the schema
     * @return the JSON form
     */
    @NotNull
    static ObjectNode toJson(@NotNull final PropertySchema schema) {
        final ObjectNode node = NODES.objectNode();
        node.put("closed", schema.closed());
        final ArrayNode fields = node.putArray("fields");
        for (final SchemaField field : schema.fields()) {
            fields.add(toJson(field));
        }
        return node;
    }

    /**
     * Writes a field.
     *
     * @param field the field
     * @return the JSON form
     */
    @NotNull
    static ObjectNode toJson(@NotNull final SchemaField field) {
        final ObjectNode node = NODES.objectNode();
        node.put("name", field.name());
        node.put("type", field.type().jsonName());
        field.label().ifPresent(label -> node.set("label", text(label)));
        field.description().ifPresent(description -> node.set("description", text(description)));
        if (field.required()) {
            node.put("required", true);
        }
        field.defaultValue().ifPresent(value -> node.put("default", value));
        field.unit().ifPresent(unit -> node.put("unit", unit.jsonName()));
        field.min().ifPresent(value -> number(node, "min", value));
        field.max().ifPresent(value -> number(node, "max", value));
        field.step().ifPresent(value -> number(node, "step", value));
        field.pattern().ifPresent(value -> node.put("pattern", value));
        field.maxLength().ifPresent(value -> node.put("maxLength", value));
        if (field.type() == ValueType.ENUM) {
            final ArrayNode values = node.putArray("values");
            field.values().forEach(values::add);
            if (field.flags()) {
                node.put("flags", true);
            }
            node.put("storage", field.storage().jsonName());
        }
        if (field.type() == ValueType.VECTOR) {
            node.put("arity", field.arity());
        }
        field.members().ifPresent(members -> node.set("members", toJson(members)));
        field.item().ifPresent(item -> node.set("item", toJson(item)));
        field.reference().ifPresent(kind -> node.put("reference", kind));
        if (!field.kinds().isEmpty()) {
            final ArrayNode kinds = node.putArray("kinds");
            field.kinds().forEach(kinds::add);
        }
        field.propertyType().ifPresent(type -> node.put("propertyType", type));
        field.codec().ifPresent(codec -> node.put("codec", codec.id()));
        return node;
    }

    /**
     * Writes a localized text: the text under {@code en}, then its translations by tag.
     *
     * @param text the text
     * @return the JSON form
     */
    @NotNull
    static ObjectNode text(@NotNull final LocalizedText text) {
        final ObjectNode node = NODES.objectNode();
        node.put("en", text.text());
        for (final Map.Entry<String, String> translation : text.translations().entrySet()) {
            if (!translation.getKey().equals("en")) {
                node.put(translation.getKey(), translation.getValue());
            }
        }
        return node;
    }

    /**
     * Reads a schema.
     *
     * @param node the JSON form
     * @param path where the node is, for messages
     * @return the schema
     * @throws IllegalArgumentException if the node is not a schema
     */
    @NotNull
    static PropertySchema fromJson(@NotNull final JsonNode node, @NotNull final String path) {
        if (!node.isObject()) {
            throw new IllegalArgumentException(path + ": a schema is an object with closed and fields");
        }
        final PropertySchema.Builder builder = PropertySchema.builder();
        if (node.path("closed").asBoolean(false)) {
            builder.closed();
        }
        final JsonNode fields = node.path("fields");
        if (!fields.isMissingNode() && !fields.isArray()) {
            throw new IllegalArgumentException(path + ".fields: a list of fields");
        }
        int index = 0;
        for (final JsonNode field : fields) {
            builder.field(fieldFromJson(field, path + ".fields[" + index + "]"));
            index++;
        }
        return builder.build();
    }

    /**
     * Reads a field.
     *
     * @param node the JSON form
     * @param path where the node is, for messages
     * @return the field
     * @throws IllegalArgumentException if the node is not a field
     */
    @NotNull
    static SchemaField fieldFromJson(@NotNull final JsonNode node, @NotNull final String path) {
        if (!node.isObject() || !node.path("name").isString() || !node.path("type").isString()) {
            throw new IllegalArgumentException(path + ": a field is an object with a name and a type");
        }
        final String typeName = node.path("type").asString();
        final ValueType type = ValueType.ofJsonName(typeName).orElseThrow(() -> new IllegalArgumentException(path
                + ".type: \"" + typeName + "\" is no value type"));
        final SchemaField.Builder field = SchemaField.builder(node.path("name").asString(), type);
        final LocalizedText label = textFromJson(node.get("label"), path + ".label");
        if (label != null) {
            field.label(label);
        }
        final LocalizedText description = textFromJson(node.get("description"), path + ".description");
        if (description != null) {
            field.description(description);
        }
        if (node.path("required").asBoolean(false)) {
            field.required();
        }
        if (node.has("default")) {
            field.defaultValue(node.path("default").asString());
        }
        if (node.has("unit")) {
            final String unit = node.path("unit").asString();
            field.unit(Unit.ofJsonName(unit).orElseThrow(() -> new IllegalArgumentException(path + ".unit: \""
                    + unit + "\" is no unit")));
        }
        if (node.has("min")) {
            field.min(node.path("min").asDouble());
        }
        if (node.has("max")) {
            field.max(node.path("max").asDouble());
        }
        if (node.has("step")) {
            field.step(node.path("step").asDouble());
        }
        if (node.has("pattern")) {
            field.pattern(node.path("pattern").asString());
        }
        if (node.has("maxLength")) {
            field.maxLength(node.path("maxLength").asInt());
        }
        for (final JsonNode value : node.path("values")) {
            field.values(value.asString());
        }
        if (node.path("flags").asBoolean(false)) {
            field.flags();
        }
        if (node.has("storage")) {
            final String storage = node.path("storage").asString();
            field.storage(EnumStorage.ofJsonName(storage).orElseThrow(() -> new IllegalArgumentException(path
                    + ".storage: \"" + storage + "\" is neither string nor int")));
        }
        if (node.has("members")) {
            field.members(fromJson(node.path("members"), path + ".members"));
        }
        if (node.has("item")) {
            field.item(fieldFromJson(node.path("item"), path + ".item"));
        }
        if (node.has("arity")) {
            field.arity(node.path("arity").asInt());
        }
        if (node.has("reference")) {
            field.reference(node.path("reference").asString());
        }
        for (final JsonNode kind : node.path("kinds")) {
            field.kinds(kind.asString());
        }
        if (node.has("propertyType")) {
            field.propertyType(node.path("propertyType").asString());
        }
        try {
            return field.build();
        } catch (final IllegalArgumentException invalid) {
            throw new IllegalArgumentException(path + ": " + invalid.getMessage(), invalid);
        }
    }

    /**
     * Reads a localized text.
     *
     * @param node the JSON form, or {@code null}
     * @param path where the node is, for messages
     * @return the text, or {@code null} if the node is missing
     * @throws IllegalArgumentException if the node is no localized text
     */
    @Nullable
    static LocalizedText textFromJson(@Nullable final JsonNode node, @NotNull final String path) {
        if (node == null || node.isNull()) {
            return null;
        }
        if (!node.isObject() || !node.path("en").isString()) {
            throw new IllegalArgumentException(path + ": a localized text is an object with at least en");
        }
        final Map<String, String> translations = new LinkedHashMap<>();
        for (final Map.Entry<String, JsonNode> entry : node.properties()) {
            if (!entry.getKey().equals("en")) {
                translations.put(entry.getKey(), Objects.requireNonNull(entry.getValue()).asString());
            }
        }
        return LocalizedText.of(node.path("en").asString(), translations);
    }

    /**
     * Writes a number, whole numbers without a fraction.
     *
     * @param node  the object to write into
     * @param name  the key
     * @param value the number
     */
    private static void number(@NotNull final ObjectNode node, @NotNull final String name, final double value) {
        if (value == Math.rint(value) && Math.abs(value) < 1e15) {
            node.put(name, (long) value);
        } else {
            node.put(name, value);
        }
    }
}
