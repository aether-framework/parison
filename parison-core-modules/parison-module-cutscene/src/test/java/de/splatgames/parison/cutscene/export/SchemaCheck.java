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

package de.splatgames.parison.cutscene.export;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * A small reader of JSON Schema for the tests: it knows the keywords the open format's schemas use and nothing more,
 * so that the schemas are checked without a validating library.
 *
 * <p>Known: {@code $ref} to {@code #/$defs/…}, {@code type}, {@code enum}, {@code const}, {@code properties},
 * {@code required}, {@code additionalProperties}, {@code propertyNames}, {@code items}, {@code prefixItems},
 * {@code minItems}, {@code maxItems}, {@code minimum}, {@code minLength}, {@code pattern}, {@code oneOf} and
 * {@code anyOf}. Any other keyword fails the check, so that a schema never says more than is checked.</p>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaCheck {

    /**
     * The keywords that only describe.
     */
    private static final List<String> NOTES = List.of("$schema", "$id", "$defs", "title", "description", "examples",
            "default", "$comment");

    /**
     * The keywords that check.
     */
    private static final List<String> CHECKS = List.of("$ref", "type", "enum", "const", "properties", "required",
            "additionalProperties", "propertyNames", "items", "prefixItems", "minItems", "maxItems", "minimum",
            "minLength", "pattern", "oneOf", "anyOf");

    /**
     * The whole schema, where references are looked up.
     */
    @NotNull
    private final JsonNode root;

    /**
     * Creates a check.
     *
     * @param root the schema
     */
    SchemaCheck(@NotNull final JsonNode root) {
        this.root = Objects.requireNonNull(root, "root");
    }

    /**
     * Checks a value.
     *
     * @param value the value
     * @return what does not fit, each with its path; empty if everything does
     */
    @NotNull
    List<String> errors(@NotNull final JsonNode value) {
        final List<String> errors = new ArrayList<>();
        this.check(this.root, value, "$", errors);
        return errors;
    }

    /**
     * Checks a value against a part of the schema.
     *
     * @param schema the part
     * @param value  the value
     * @param path   where the value is
     * @param errors what does not fit
     */
    private void check(@NotNull final JsonNode schema, @NotNull final JsonNode value, @NotNull final String path,
                       @NotNull final List<String> errors) {
        if (schema.isBoolean()) {
            if (!schema.booleanValue()) {
                errors.add(path + ": nothing is allowed here");
            }
            return;
        }
        for (final Map.Entry<String, JsonNode> keyword : schema.properties()) {
            if (!NOTES.contains(keyword.getKey()) && !CHECKS.contains(keyword.getKey())) {
                throw new IllegalArgumentException("unknown keyword " + keyword.getKey() + " at " + path);
            }
        }
        if (schema.has("$ref")) {
            final String ref = schema.path("$ref").asString();
            final JsonNode target = this.root.at(ref.substring(1));
            if (!ref.startsWith("#/$defs/") || target.isMissingNode()) {
                throw new IllegalArgumentException("unknown reference " + ref);
            }
            this.check(target, value, path, errors);
        }
        if (schema.has("type") && !this.typed(schema.path("type"), value)) {
            errors.add(path + ": not " + schema.path("type"));
            return;
        }
        if (schema.has("const") && !schema.path("const").equals(value)) {
            errors.add(path + ": not " + schema.path("const"));
        }
        if (schema.has("enum") && !schema.path("enum").valueStream().toList().contains(value)) {
            errors.add(path + ": not one of " + schema.path("enum"));
        }
        if (value.isString()) {
            if (value.stringValue().length() < schema.path("minLength").asInt(0)) {
                errors.add(path + ": too short");
            }
            if (schema.has("pattern") && !Pattern.compile(schema.path("pattern").asString()).matcher(
                    value.stringValue()).find()) {
                errors.add(path + ": does not match " + schema.path("pattern").asString());
            }
        }
        if (value.isNumber() && schema.has("minimum") && value.doubleValue() < schema.path("minimum").doubleValue()) {
            errors.add(path + ": below " + schema.path("minimum"));
        }
        if (value.isObject()) {
            this.object(schema, value, path, errors);
        }
        if (value.isArray()) {
            this.array(schema, value, path, errors);
        }
        this.choice(schema, value, path, errors);
    }

    /**
     * Checks the fields of an object.
     *
     * @param schema the part of the schema
     * @param value  the object
     * @param path   where it is
     * @param errors what does not fit
     */
    private void object(@NotNull final JsonNode schema, @NotNull final JsonNode value, @NotNull final String path,
                        @NotNull final List<String> errors) {
        for (final JsonNode required : schema.path("required")) {
            if (!value.has(required.asString())) {
                errors.add(path + ": " + required.asString() + " is missing");
            }
        }
        for (final Map.Entry<String, JsonNode> field : value.properties()) {
            final String at = path + "." + field.getKey();
            if (schema.has("propertyNames")) {
                this.check(schema.path("propertyNames"), Exports.JSON.getNodeFactory().stringNode(field.getKey()), at,
                        errors);
            }
            final JsonNode known = schema.path("properties").path(field.getKey());
            if (!known.isMissingNode()) {
                this.check(known, field.getValue(), at, errors);
            } else if (schema.has("additionalProperties")) {
                this.check(schema.path("additionalProperties"), field.getValue(), at, errors);
            }
        }
    }

    /**
     * Checks the elements of an array.
     *
     * @param schema the part of the schema
     * @param value  the array
     * @param path   where it is
     * @param errors what does not fit
     */
    private void array(@NotNull final JsonNode schema, @NotNull final JsonNode value, @NotNull final String path,
                       @NotNull final List<String> errors) {
        if (value.size() < schema.path("minItems").asInt(0)
                || value.size() > schema.path("maxItems").asInt(Integer.MAX_VALUE)) {
            errors.add(path + ": " + value.size() + " elements");
        }
        final JsonNode prefix = schema.path("prefixItems");
        for (int index = 0; index < value.size(); index++) {
            final JsonNode each = index < prefix.size() ? prefix.get(index) : schema.get("items");
            if (each != null) {
                this.check(each, value.get(index), path + "[" + index + "]", errors);
            }
        }
    }

    /**
     * Checks {@code oneOf} and {@code anyOf}.
     *
     * @param schema the part of the schema
     * @param value  the value
     * @param path   where it is
     * @param errors what does not fit
     */
    private void choice(@NotNull final JsonNode schema, @NotNull final JsonNode value, @NotNull final String path,
                        @NotNull final List<String> errors) {
        for (final String keyword : List.of("oneOf", "anyOf")) {
            if (!schema.has(keyword)) {
                continue;
            }
            int fitting = 0;
            for (final JsonNode option : schema.path(keyword)) {
                fitting += this.errorsOf(option, value, path).isEmpty() ? 1 : 0;
            }
            if (fitting == 0 || (keyword.equals("oneOf") && fitting > 1)) {
                errors.add(path + ": " + fitting + " options of " + keyword + " fit " + value);
            }
        }
    }

    /**
     * Checks a value against a part of the schema on its own.
     *
     * @param schema the part
     * @param value  the value
     * @param path   where it is
     * @return what does not fit
     */
    @NotNull
    private List<String> errorsOf(@NotNull final JsonNode schema, @NotNull final JsonNode value,
                                  @NotNull final String path) {
        final List<String> errors = new ArrayList<>();
        this.check(schema, value, path, errors);
        return errors;
    }

    /**
     * Tells whether a value has one of the types.
     *
     * @param type  a type or a list of types
     * @param value the value
     * @return whether it has
     */
    private boolean typed(@NotNull final JsonNode type, @NotNull final JsonNode value) {
        if (type.isArray()) {
            return type.valueStream().anyMatch(each -> this.typed(each, value));
        }
        return switch (type.asString()) {
            case "object" -> value.isObject();
            case "array" -> value.isArray();
            case "string" -> value.isString();
            case "integer" -> value.isIntegralNumber() || (value.isNumber() && value.doubleValue() % 1 == 0);
            case "number" -> value.isNumber();
            case "boolean" -> value.isBoolean();
            case "null" -> value.isNull();
            default -> throw new IllegalArgumentException("unknown type " + type);
        };
    }
}
