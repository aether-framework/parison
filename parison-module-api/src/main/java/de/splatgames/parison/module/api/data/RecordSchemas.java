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

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.data.internal.Bounds;
import de.splatgames.parison.module.api.data.internal.RecordShape;
import de.splatgames.parison.module.api.data.internal.Shape;
import de.splatgames.parison.module.api.data.internal.TypeWalk;
import java.lang.invoke.MethodHandles;
import java.math.BigDecimal;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.node.StringNode;

/**
 * Derives the JSON Schema (draft 2020-12) of a Java record: the description of a tool's input and output that an agent
 * reads before it calls the tool.
 *
 * <p>The schema is derived from the same inspection of the record as its exact codec,
 * {@link RecordCodecs#exact(MethodHandles.Lookup, Class)}, which Parison decodes tool input with, so the two agree:
 * a JSON value the schema accepts is one the codec decodes, and a JSON value the codec decodes is one the schema
 * accepts. Fields the record does not know are the one difference by design: the codec ignores them, and the schema
 * allows them, since it says nothing about them.
 *
 * <h2>What the schema says</h2>
 * <ul>
 *   <li>A record is an {@code object} with one property per component, in declaration order. Every component is
 *       {@code required} except {@code Optional}, {@code List} and {@code Map} components, which may be left
 *       out.</li>
 *   <li>A component's {@link de.splatgames.parison.module.api.tool.ToolField} becomes its {@code description} and its
 *       {@code examples}, and its bounds become {@code minimum}, {@code maximum}, {@code maxLength},
 *       {@code maxItems} and {@code maxProperties}.</li>
 *   <li>{@code boolean} is a {@code boolean}, {@link String} a {@code string}; a {@code byte}, {@code short},
 *       {@code int} or {@code long} is an {@code integer} with the range of its type, a {@code float} or
 *       {@code double} a {@code number} with the range of its type; an enum is a {@code string} with the constant
 *       names as its {@code enum}.</li>
 *   <li>A {@code List<T>} is an {@code array} of {@code T}, a {@code Map<String, T>} an {@code object} whose
 *       {@code additionalProperties} are {@code T}.</li>
 *   <li>A record that contains itself is described once, under {@code $defs}, and referred to with {@code $ref}; the
 *       record itself is referred to as {@code #}. Every other record is written in place, so a schema reads from top
 *       to bottom.</li>
 *   <li>A JSON {@code null} is never accepted. An optional value is left out, not set to {@code null}.</li>
 *   <li>A type with its own {@code public static final Codec CODEC} declares what that codec reads in a
 *       {@code public static final JsonNode SCHEMA}; a type without one cannot be described and is refused.</li>
 * </ul>
 *
 * <h2>Usage</h2>
 * {@snippet lang=java id=deriveRecordSchema :
 * final ObjectNode schema = RecordSchemas.derive(GlossaryApi.FindTerms.class);
 * // {"$schema": "https://json-schema.org/draft/2020-12/schema", "type": "object",
 * //  "properties": {"text": {"type": "string", "description": "Text the term ...", "examples": ["sword"]},
 * //                 "limit": {"type": "integer", "minimum": 1, "maximum": 200, ...}},
 * //  "required": ["text", "limit"]}
 * }
 * Modules rarely call this class themselves: Parison derives the schema of every tool's input and output when it
 * loads the module, and {@link de.splatgames.parison.module.api.testing.ModuleTester} does the same in tests.
 *
 * <h2>Checks</h2>
 * Deriving refuses, with an {@link IllegalArgumentException} that names the component, everything
 * {@link RecordCodecs} refuses, a bound that cannot apply to its value, and an example that the field's codec does not
 * decode.
 *
 * <p>The class is stateless and thread-safe. Every call returns a new tree that the caller may change.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RecordCodecs
 */
public final class RecordSchemas {

    /**
     * The JSON Schema dialect every derived schema declares in {@code $schema}.
     */
    @NotNull
    public static final String DIALECT = "https://json-schema.org/draft/2020-12/schema";

    /**
     * Reads the examples of fields that are not text.
     */
    @NotNull
    private static final JsonMapper EXAMPLES = JsonMapper.builder().build();

    /**
     * Prevents instantiation; the class only offers static methods.
     */
    private RecordSchemas() {
    }

    /**
     * Derives the schema of a public record.
     *
     * @param type the record class
     * @return a new schema tree
     * @throws NullPointerException     if {@code type} is {@code null}
     * @throws IllegalArgumentException if the record cannot be derived, a bound cannot apply, an example does not fit
     *                                  its field, or a type with its own codec declares no schema; the message names
     *                                  the record and the component
     */
    @NotNull
    @Contract("_ -> new")
    public static ObjectNode derive(@NotNull final Class<? extends Record> type) {
        return derive(MethodHandles.publicLookup(), type);
    }

    /**
     * Derives the schema of a record with the given lookup, for records that are not public.
     *
     * @param lookup the lookup used to reach the components of {@code type} and of every record it contains
     * @param type   the record class
     * @return a new schema tree
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the record cannot be derived, a bound cannot apply, an example does not fit
     *                                  its field, or a type with its own codec declares no schema; the message names
     *                                  the record and the component
     */
    @NotNull
    @Contract("_, _ -> new")
    public static ObjectNode derive(@NotNull final MethodHandles.Lookup lookup,
                                    @NotNull final Class<? extends Record> type) {
        Objects.requireNonNull(lookup, "lookup");
        Objects.requireNonNull(type, "type");
        final RecordShape root = TypeWalk.walk(lookup, type);
        return new Writer(root).write();
    }

    /**
     * Writes the schema of one walked record.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Writer {

        /**
         * The record the schema describes.
         */
        @NotNull
        private final RecordShape root;

        /**
         * The name under {@code $defs} of every record that contains itself, other than the root.
         */
        @NotNull
        private final Map<RecordShape, String> definitions = new LinkedHashMap<>();

        /**
         * Whether the root contains itself.
         */
        private boolean rootRecursive;

        /**
         * Creates a writer.
         *
         * @param root the record the schema describes
         */
        Writer(@NotNull final RecordShape root) {
            this.root = root;
        }

        /**
         * Writes the schema.
         *
         * @return the schema tree
         */
        @NotNull
        ObjectNode write() {
            final Set<RecordShape> recursive = new HashSet<>();
            findRecursive(this.root, new HashSet<RecordShape>(),
                    new HashSet<RecordShape>(), recursive);
            this.rootRecursive = recursive.contains(this.root);
            final Set<String> taken = new HashSet<>();
            for (final RecordShape record : recursive) {
                if (record != this.root) {
                    String name = record.name();
                    if (!taken.add(name)) {
                        name = record.type().getName().replace('$', '.');
                        taken.add(name);
                    }
                    this.definitions.put(record, name);
                }
            }
            final ObjectNode schema = JsonNodeFactory.instance.objectNode();
            schema.put("$schema", DIALECT);
            schema.setAll(this.record(this.root));
            if (!this.definitions.isEmpty()) {
                final ObjectNode defs = schema.putObject("$defs");
                for (final Map.Entry<RecordShape, String> definition : this.definitions.entrySet()) {
                    defs.set(definition.getValue(), this.record(definition.getKey()));
                }
            }
            return schema;
        }

        /**
         * Finds the records reached again while they are being walked.
         *
         * @param shape     the shape to walk
         * @param walking   the records on the current path
         * @param done      the records already walked completely
         * @param recursive receives the records that contain themselves
         */
        private static void findRecursive(@NotNull final Shape shape,
                                          @NotNull final Set<RecordShape> walking,
                                          @NotNull final Set<RecordShape> done,
                                          @NotNull final Set<RecordShape> recursive) {
            switch (shape) {
                case final Shape.ListOf list -> findRecursive(list.element(), walking, done, recursive);
                case final Shape.MapOf map -> findRecursive(map.value(), walking, done, recursive);
                case final RecordShape record -> {
                    if (walking.contains(record)) {
                        recursive.add(record);
                        return;
                    }
                    if (!done.add(record)) {
                        return;
                    }
                    walking.add(record);
                    for (final RecordShape.Component component : record.components()) {
                        findRecursive(component.shape(), walking, done, recursive);
                    }
                    walking.remove(record);
                }
                default -> {
                }
            }
        }

        /**
         * Writes the schema of a record in place.
         *
         * @param record the record
         * @return its schema
         */
        @NotNull
        private ObjectNode record(@NotNull final RecordShape record) {
            final ObjectNode schema = JsonNodeFactory.instance.objectNode();
            schema.put("type", "object");
            final ObjectNode properties = schema.putObject("properties");
            final ArrayNode required = JsonNodeFactory.instance.arrayNode();
            for (final RecordShape.Component component : record.components()) {
                final String where = "component '" + component.name() + "' of " + record.type().getName();
                final ObjectNode property = this.value(component.shape(), component.bounds(), where);
                if (component.description() != null) {
                    property.put("description", component.description());
                }
                if (component.example() != null) {
                    property.putArray("examples").add(example(component, where));
                }
                properties.set(component.name(), property);
                if (component.kind() == RecordShape.FieldKind.REQUIRED) {
                    required.add(component.name());
                }
            }
            if (!required.isEmpty()) {
                schema.set("required", required);
            }
            return schema;
        }

        /**
         * Writes the schema of a value.
         *
         * @param shape  the shape of the value
         * @param bounds the bounds of the component that holds it
         * @param where  the component, for error messages
         * @return its schema
         * @throws IllegalArgumentException if a type with its own codec declares no schema
         */
        @NotNull
        private ObjectNode value(@NotNull final Shape shape, @NotNull final Bounds bounds,
                                 @NotNull final String where) {
            final ObjectNode schema = JsonNodeFactory.instance.objectNode();
            switch (shape) {
                case final Shape.Scalar scalar -> scalar(schema, scalar.kind(), bounds);
                case final Shape.EnumValues values -> {
                    schema.put("type", "string");
                    final ArrayNode names = schema.putArray("enum");
                    values.names().forEach(names::add);
                }
                case final Shape.ListOf list -> {
                    schema.put("type", "array");
                    schema.set("items", this.value(list.element(), bounds.elements(), where));
                    if (bounds.maxItems() >= 0) {
                        schema.put("maxItems", bounds.maxItems());
                    }
                }
                case final Shape.MapOf map -> {
                    schema.put("type", "object");
                    schema.set("additionalProperties", this.value(map.value(), bounds.elements(), where));
                    if (bounds.maxItems() >= 0) {
                        schema.put("maxProperties", bounds.maxItems());
                    }
                }
                case final RecordShape record -> {
                    if (record == this.root && this.rootRecursive) {
                        schema.put("$ref", "#");
                    } else if (this.definitions.containsKey(record)) {
                        schema.put("$ref", "#/$defs/" + this.definitions.get(record));
                    } else {
                        schema.setAll(this.record(record));
                    }
                }
                case final Shape.Declared declared -> {
                    if (declared.schema() == null) {
                        throw new IllegalArgumentException(declared.type().getName() + " in " + where + " has its "
                                + "own codec, so its JSON Schema cannot be derived; declare it in a public static "
                                + "final JsonNode " + TypeWalk.SCHEMA_FIELD + " next to the " + TypeWalk.CODEC_FIELD);
                    }
                    schema.setAll((ObjectNode) declared.schema().deepCopy());
                }
            }
            return schema;
        }

        /**
         * Writes the schema of a scalar.
         *
         * @param schema receives the keywords
         * @param kind   the scalar type
         * @param bounds the bounds of the component
         */
        private static void scalar(@NotNull final ObjectNode schema, @NotNull final Shape.ScalarKind kind,
                                   @NotNull final Bounds bounds) {
            switch (kind) {
                case BOOLEAN -> schema.put("type", "boolean");
                case STRING -> {
                    schema.put("type", "string");
                    if (bounds.maxLength() >= 0) {
                        schema.put("maxLength", bounds.maxLength());
                    }
                }
                default -> {
                    schema.put("type", kind.integral() ? "integer" : "number");
                    final BigDecimal min = tighter(kind.min(), bounds.min(), true);
                    final BigDecimal max = tighter(kind.max(), bounds.max(), false);
                    if (min != null) {
                        schema.set("minimum", number(min));
                    }
                    if (max != null) {
                        schema.set("maximum", number(max));
                    }
                }
            }
        }

        /**
         * Returns the tighter of two bounds.
         *
         * @param type   the bound of the type, or {@code null}
         * @param field  the bound of the field, or {@code null}
         * @param lower  whether the bounds are lower bounds
         * @return the tighter bound, or {@code null} if neither applies
         */
        @Nullable
        private static BigDecimal tighter(@Nullable final BigDecimal type, @Nullable final BigDecimal field,
                                          final boolean lower) {
            if (type == null || field == null) {
                return type == null ? field : type;
            }
            final int order = type.compareTo(field);
            return lower == (order > 0) ? type : field;
        }

        /**
         * Writes a bound as the smallest JSON number node that holds it exactly.
         *
         * @param value the bound
         * @return a number node
         */
        @NotNull
        private static JsonNode number(@NotNull final BigDecimal value) {
            if (value.stripTrailingZeros().scale() <= 0 && value.abs().compareTo(BigDecimal.valueOf(Long.MAX_VALUE))
                    <= 0) {
                return JsonNodeFactory.instance.numberNode(value.longValueExact());
            }
            return JsonNodeFactory.instance.numberNode(value);
        }

        /**
         * Reads the example of a component and checks that its field decodes it.
         *
         * @param component the component
         * @param where     the component, for error messages
         * @return the example as JSON
         * @throws IllegalArgumentException if the example is not JSON or does not fit the field
         */
        @NotNull
        private static JsonNode example(@NotNull final RecordShape.Component component, @NotNull final String where) {
            final String text = Objects.requireNonNull(component.example());
            final boolean textual = (component.shape() instanceof final Shape.Scalar scalar
                    && scalar.kind() == Shape.ScalarKind.STRING) || component.shape() instanceof Shape.EnumValues;
            final JsonNode example;
            if (textual) {
                example = StringNode.valueOf(text);
            } else {
                try {
                    example = EXAMPLES.readTree(text);
                } catch (final JacksonException exception) {
                    throw new IllegalArgumentException("The example of " + where + " is not JSON: " + text,
                            exception);
                }
            }
            final DataResult<Object> decoded = RecordCodecs.codecOf(component.shape(), component.bounds())
                    .parse(JsonNodeOps.INSTANCE, example);
            if (decoded.isError()) {
                throw new IllegalArgumentException("The example of " + where + " does not fit the field: "
                        + decoded.error().orElse(""));
            }
            return example;
        }
    }
}
