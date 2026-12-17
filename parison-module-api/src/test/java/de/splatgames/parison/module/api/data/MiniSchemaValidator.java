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

package de.splatgames.parison.module.api.data;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * A reference validator for the part of JSON Schema 2020-12 that derived schemas use, written from the specification
 * and independent of the derivation.
 *
 * <p>It knows {@code type}, {@code properties}, {@code required}, {@code additionalProperties}, {@code items},
 * {@code enum}, {@code minimum}, {@code maximum}, {@code maxLength}, {@code maxItems}, {@code maxProperties} and
 * {@code $ref} to {@code #} and {@code #/$defs/...}; the annotations {@code $schema}, {@code $defs},
 * {@code description} and {@code examples} change nothing. A schema with any other keyword fails the test, so the
 * validator can never silently accept what it does not understand.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class MiniSchemaValidator {

    /**
     * The keywords the validator understands.
     */
    @NotNull
    private static final Set<String> KNOWN = Set.of("$schema", "$defs", "$ref", "description", "examples", "type",
            "properties", "required", "additionalProperties", "items", "enum", "minimum", "maximum", "maxLength",
            "maxItems", "maxProperties");

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private MiniSchemaValidator() {
    }

    /**
     * Returns whether a schema accepts a value.
     *
     * @param root  the whole schema, for references
     * @param value the value
     * @return {@code true} if the value is valid
     */
    static boolean accepts(@NotNull final JsonNode root, @NotNull final JsonNode value) {
        return valid(root, root, value);
    }

    /**
     * Validates a value against a subschema.
     *
     * @param root   the whole schema
     * @param schema the subschema
     * @param value  the value
     * @return {@code true} if the value is valid
     */
    private static boolean valid(@NotNull final JsonNode root, @NotNull final JsonNode schema,
                                 @NotNull final JsonNode value) {
        for (final String keyword : schema.propertyNames()) {
            if (!KNOWN.contains(keyword)) {
                throw new AssertionError("The reference validator does not know the keyword " + keyword);
            }
        }
        final JsonNode ref = schema.get("$ref");
        if (ref != null && !valid(root, resolve(root, ref.stringValue()), value)) {
            return false;
        }
        final JsonNode type = schema.get("type");
        if (type != null && !hasType(type.stringValue(), value)) {
            return false;
        }
        final JsonNode choices = schema.get("enum");
        if (choices != null) {
            boolean found = false;
            for (final JsonNode choice : choices) {
                found |= choice.equals(value);
            }
            if (!found) {
                return false;
            }
        }
        if (value.isNumber()) {
            final BigDecimal number = value.decimalValue();
            final JsonNode minimum = schema.get("minimum");
            final JsonNode maximum = schema.get("maximum");
            if (minimum != null && number.compareTo(minimum.decimalValue()) < 0) {
                return false;
            }
            if (maximum != null && number.compareTo(maximum.decimalValue()) > 0) {
                return false;
            }
        }
        if (value.isString()) {
            final JsonNode maxLength = schema.get("maxLength");
            final String text = value.stringValue();
            if (maxLength != null && text.codePointCount(0, text.length()) > maxLength.longValue()) {
                return false;
            }
        }
        if (value.isArray()) {
            final JsonNode maxItems = schema.get("maxItems");
            if (maxItems != null && value.size() > maxItems.longValue()) {
                return false;
            }
            final JsonNode items = schema.get("items");
            if (items != null) {
                for (final JsonNode element : value) {
                    if (!valid(root, items, element)) {
                        return false;
                    }
                }
            }
        }
        if (value.isObject()) {
            return validObject(root, schema, value);
        }
        return true;
    }

    /**
     * Applies the object keywords.
     *
     * @param root   the whole schema
     * @param schema the subschema
     * @param value  the object
     * @return {@code true} if the object is valid
     */
    private static boolean validObject(@NotNull final JsonNode root, @NotNull final JsonNode schema,
                                       @NotNull final JsonNode value) {
        final JsonNode maxProperties = schema.get("maxProperties");
        if (maxProperties != null && value.size() > maxProperties.longValue()) {
            return false;
        }
        final JsonNode required = schema.get("required");
        if (required != null) {
            for (final JsonNode name : required) {
                if (!value.has(name.stringValue())) {
                    return false;
                }
            }
        }
        final JsonNode properties = schema.get("properties");
        final JsonNode additional = schema.get("additionalProperties");
        for (final Map.Entry<String, JsonNode> property : value.properties()) {
            final JsonNode declared = properties == null ? null : properties.get(property.getKey());
            final JsonNode applies = declared != null ? declared : additional;
            if (applies != null && !valid(root, applies, property.getValue())) {
                return false;
            }
        }
        return true;
    }

    /**
     * Returns whether a value has a JSON Schema type.
     *
     * @param type  the type name
     * @param value the value
     * @return {@code true} if the value is of the type
     */
    private static boolean hasType(@NotNull final String type, @NotNull final JsonNode value) {
        return switch (type) {
            case "object" -> value.isObject();
            case "array" -> value.isArray();
            case "string" -> value.isString();
            case "boolean" -> value.isBoolean();
            case "number" -> finite(value) != null;
            case "integer" -> {
                final BigDecimal number = finite(value);
                yield number != null && (number.signum() == 0 || number.stripTrailingZeros().scale() <= 0);
            }
            default -> throw new AssertionError("Unknown type " + type);
        };
    }

    /**
     * Returns the value of a number node, if it is a finite number.
     *
     * @param value the node
     * @return the number, or {@code null} if the node is not a number or not finite
     */
    @Nullable
    private static BigDecimal finite(@NotNull final JsonNode value) {
        if (!value.isNumber()) {
            return null;
        }
        if ((value.isDouble() || value.isFloat()) && !Double.isFinite(value.doubleValue())) {
            return null;
        }
        return value.decimalValue();
    }

    /**
     * Resolves a reference.
     *
     * @param root the whole schema
     * @param ref  the reference
     * @return the subschema
     */
    @NotNull
    private static JsonNode resolve(@NotNull final JsonNode root, @NotNull final String ref) {
        if (ref.equals("#")) {
            return root;
        }
        if (ref.startsWith("#/$defs/")) {
            final JsonNode found = root.path("$defs").get(ref.substring("#/$defs/".length()));
            if (found != null) {
                return found;
            }
        }
        throw new AssertionError("Cannot resolve " + ref);
    }
}
