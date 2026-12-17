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

import de.splatgames.parison.map.api.MapApi;
import de.splatgames.parison.map.api.property.Property;
import de.splatgames.parison.module.api.LocalizedText;
import de.splatgames.parison.module.api.field.Field;
import de.splatgames.parison.module.api.field.FieldSchema;
import de.splatgames.parison.module.api.field.FieldType;
import de.splatgames.parison.module.api.field.FieldValues;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.DecimalNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * A {@link PropertySchema} seen as the platform's {@link FieldSchema}: its fields as core fields, and each property's
 * Tiled text as the core value of its field.
 *
 * <p>The property schema stays the map's own model and its {@link PropertySchema#check(List) check} the one that
 * counts: Tiled's text forms, {@link SchemaField#tiledType() Tiled types}, {@link SchemaField#propertyType() project
 * types}, class members, steps, vectors, grammars and enum storage are the map's. This view lets code that knows only
 * the core schema, such as a generic form or an agent tool, show and read the same fields. It never changes a
 * property; it only reads them.
 *
 * <h2>Fields</h2>
 * A field keeps its name as its id when the name is a valid core id ({@code [a-z][a-z0-9_]*}, at most
 * {@value Field#MAX_ID_LENGTH} characters) and does not have the form {@code p_<digits>}; any other name, such as
 * {@code Spawn Point}, gets {@code p_<position>}. {@link #id(String)} and {@link #field(String)} translate between the
 * two. The label is the field's label, or its name (its id for a blank name). A field is mandatory when it is required
 * and has no default, because the schema's check counts a default as a value. Types map as follows:
 * <ul>
 *   <li>text, multi-line text, int, float, bool and color become the core types of the same name, with the unit,
 *       range, pattern and maximum length; a step is not carried.</li>
 *   <li>An enum becomes a {@link FieldType#choice(String...) choice}, or {@link FieldType#flags(String...) flags} when
 *       it has flags, whatever its storage; values the core cannot list (more than {@value FieldType#MAX_OPTIONS},
 *       or one longer than {@value FieldType#MAX_NAME_LENGTH} characters) make it the custom type {@link #ENUM}.</li>
 *   <li>A list becomes a list of its item's type; a class becomes a group of its members' fields, or the custom type
 *       {@link #CLASS} when it has none.</li>
 *   <li>A map field becomes a reference to {@link MapApi#MAP map documents}.</li>
 *   <li>Vectors, files, objects, locations, references of other kinds and fields with a {@link ValueCodec} become the
 *       custom types {@link #VECTOR}, {@link #FILE}, {@link #OBJECT}, {@link #LOCATION}, {@link #REFERENCE} and
 *       {@link #CODEC}, whose value is the Tiled text. The core leaves custom types it does not know unchecked.</li>
 * </ul>
 *
 * <h2>Values</h2>
 * {@link #value(SchemaField, String)} turns a text into its core value: an empty text into JSON {@code null}, a whole
 * number into a JSON number, a float into a JSON number with its digits as written, {@code true} into
 * {@code true}, an enum into the names of its values (an int-stored {@code 2} into {@code "South"}, flags into a list
 * of names), a map into {@code {"document": id}}, and everything else into its text. A text that does not have the
 * field's form, such as {@code 1.5} for an int or {@code 07} for an int-stored enum, becomes
 * <code>{"tiled": "1.5"}</code>, which the core reports as the wrong type, so it is shown and never lost.
 * {@link #text(SchemaField, JsonNode)} goes the other way, and gives back every text exactly as it was read:
 * {@code text(field, value(field, text))} is {@code text} for every field and every text.
 *
 * <p>Instances are immutable and thread-safe.
 * <pre>{@code
 * PropertyFields form = PropertyFields.of(schema);
 * FieldSchema fields = form.schema();                 // for a generic form
 * JsonNode values = form.values(object.properties()); // {"radius": 64, "face": "up"}
 * }</pre>
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PropertySchema
 * @see FieldSchema
 */
public final class PropertyFields {

    /**
     * The custom type of a vector field; its value is the Tiled text, such as {@code 1,0.5,0}.
     */
    @NotNull
    public static final String VECTOR = "core.map/vector";

    /**
     * The custom type of a file field; its value is the path as written.
     */
    @NotNull
    public static final String FILE = "core.map/file";

    /**
     * The custom type of an object field; its value is the Tiled id of an object of the same map.
     */
    @NotNull
    public static final String OBJECT = "core.map/object";

    /**
     * The custom type of a location field; its value is {@code <map document id>#<object id>}.
     */
    @NotNull
    public static final String LOCATION = "core.map/location";

    /**
     * The custom type of a reference field of another module's kind; its value is the target id.
     */
    @NotNull
    public static final String REFERENCE = "core.map/reference";

    /**
     * The custom type of an enum whose values the core cannot list; its value is the Tiled text.
     */
    @NotNull
    public static final String ENUM = "core.map/enum";

    /**
     * The custom type of a class without members; its value is an empty object.
     */
    @NotNull
    public static final String CLASS = "core.map/class";

    /**
     * The custom type of a field with a {@link ValueCodec}; its value is the Tiled text.
     */
    @NotNull
    public static final String CODEC = "core.map/codec";

    /**
     * The key of the object that holds a text which does not have its field's form: <code>{"tiled": "1.5"}</code>.
     */
    @NotNull
    public static final String TILED = "tiled";

    /**
     * Builds the values.
     */
    @NotNull
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * A name that is a valid core id.
     */
    @NotNull
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9_]*");

    /**
     * The form of the ids given to other names, which a name of that form therefore does not keep.
     */
    @NotNull
    private static final Pattern GENERATED = Pattern.compile("p_[0-9]+");

    /**
     * The property schema.
     */
    @NotNull
    private final PropertySchema source;

    /**
     * The core form.
     */
    @NotNull
    private final FieldSchema schema;

    /**
     * The core id of each field, by the field's name, in the schema's order.
     */
    @NotNull
    private final Map<String, String> ids;

    /**
     * The fields, by their core id.
     */
    @NotNull
    private final Map<String, SchemaField> fields;

    /**
     * Builds the view.
     *
     * @param source the property schema
     */
    private PropertyFields(@NotNull final PropertySchema source) {
        this.source = source;
        final Map<String, String> byName = new LinkedHashMap<>();
        final Map<String, SchemaField> byId = new LinkedHashMap<>();
        final List<Field> core = new ArrayList<>();
        final List<SchemaField> declared = source.fields();
        for (int index = 0; index < declared.size(); index++) {
            final SchemaField field = declared.get(index);
            final String id = id(field.name(), index);
            byName.put(field.name(), id);
            byId.put(id, field);
            core.add(field(id, field));
        }
        this.ids = Collections.unmodifiableMap(byName);
        this.fields = Collections.unmodifiableMap(byId);
        this.schema = FieldSchema.of(core.toArray(Field[]::new));
    }

    /**
     * Returns the core view of a property schema.
     *
     * @param schema the property schema
     * @return the view
     * @throws NullPointerException if {@code schema} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static PropertyFields of(@NotNull final PropertySchema schema) {
        return new PropertyFields(Objects.requireNonNull(schema, "schema"));
    }

    /**
     * Returns the property schema this view shows.
     *
     * @return the property schema
     */
    @NotNull
    @Contract(pure = true)
    public PropertySchema source() {
        return this.source;
    }

    /**
     * Returns the schema's fields as a core schema; see the type's description for how each maps.
     *
     * @return the core schema
     */
    @NotNull
    @Contract(pure = true)
    public FieldSchema schema() {
        return this.schema;
    }

    /**
     * Returns the core id of the field of a name.
     *
     * @param name the field's name, as properties carry it
     * @return the id, or empty if the schema has no field of that name
     * @throws NullPointerException if {@code name} is {@code null}
     */
    @NotNull
    public Optional<String> id(@NotNull final String name) {
        return Optional.ofNullable(this.ids.get(Objects.requireNonNull(name, "name")));
    }

    /**
     * Returns the field of a core id.
     *
     * @param id the core id
     * @return the field, or empty if no field has that id
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<SchemaField> field(@NotNull final String id) {
        return Optional.ofNullable(this.fields.get(Objects.requireNonNull(id, "id")));
    }

    /**
     * Returns the core values of properties: an object with the value of each field that has a property, under the
     * field's id.
     *
     * <p>The first property of a field's name counts, as in the schema's check; properties of other names are left
     * out, and so is a field whose text is empty. A property whose Tiled type does not fit its field is
     * <code>{"tiled": value}</code>. A list is a JSON array of its items' values, an empty item {@code null}; a class
     * is an object of its members' values.
     *
     * @param properties the properties
     * @return the values, a new object
     * @throws NullPointerException if {@code properties} or a property is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public ObjectNode values(@NotNull final List<Property> properties) {
        final Map<String, Property> byName = new LinkedHashMap<>();
        for (final Property property : Objects.requireNonNull(properties, "properties")) {
            byName.putIfAbsent(Objects.requireNonNull(property, "property").name(), property);
        }
        final ObjectNode values = NODES.objectNode();
        for (final Map.Entry<String, SchemaField> entry : this.fields.entrySet()) {
            final Property property = byName.get(entry.getValue().name());
            if (property != null) {
                final JsonNode value = encode(entry.getValue(), property);
                if (!value.isNull()) {
                    values.set(entry.getKey(), value);
                }
            }
        }
        return values;
    }

    /**
     * Returns the core value of a text of a field that is neither a list nor a class; see the type's description.
     *
     * @param field the field
     * @param text  the text, as Tiled writes it
     * @return the value: JSON {@code null} for an empty text, <code>{"tiled": text}</code> for a text that does not
     *         have the field's form
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the field is a list or a class
     */
    @NotNull
    public static JsonNode value(@NotNull final SchemaField field, @NotNull final String text) {
        Objects.requireNonNull(text, "text");
        simple(field);
        if (text.isEmpty()) {
            return NODES.nullNode();
        }
        final JsonNode candidate = candidate(field, text);
        if (candidate != null && text.equals(decode(field, candidate))) {
            return candidate;
        }
        return raw(text);
    }

    /**
     * Returns the Tiled text of a core value of a field that is neither a list nor a class: the inverse of
     * {@link #value(SchemaField, String)}.
     *
     * @param field the field
     * @param value the core value; JSON {@code null} and a missing node are the empty text
     * @return the text, or empty if the value is not one of the field's
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the field is a list or a class
     */
    @NotNull
    public static Optional<String> text(@NotNull final SchemaField field, @NotNull final JsonNode value) {
        Objects.requireNonNull(value, "value");
        simple(field);
        return Optional.ofNullable(decode(field, value));
    }

    /**
     * Refuses a list or a class field, which has no single text.
     *
     * @param field the field
     * @throws NullPointerException     if {@code field} is {@code null}
     * @throws IllegalArgumentException if the field is a list or a class
     */
    private static void simple(@NotNull final SchemaField field) {
        final ValueType type = Objects.requireNonNull(field, "field").type();
        if (type == ValueType.LIST || type == ValueType.CLASS) {
            throw new IllegalArgumentException("The field \"" + field.name() + "\" is a " + type.jsonName()
                    + " and has no single text");
        }
    }

    /**
     * Returns the core id of a field's name.
     *
     * @param name  the name
     * @param index the field's position
     * @return the name, or {@code p_<index>}
     */
    @NotNull
    private static String id(@NotNull final String name, final int index) {
        return name.length() <= Field.MAX_ID_LENGTH && ID.matcher(name).matches()
                && !GENERATED.matcher(name).matches() ? name : "p_" + index;
    }

    /**
     * Returns the core field of a schema field.
     *
     * @param id    the core id
     * @param field the schema field
     * @return the core field, without a default for a list or a class, whose default has no single value
     */
    @NotNull
    private static Field field(@NotNull final String id, @NotNull final SchemaField field) {
        final FieldType type = type(field);
        final boolean numeric = type.kind() == FieldType.Kind.INT || type.kind() == FieldType.Kind.FLOAT;
        final boolean textual = type.kind() == FieldType.Kind.TEXT || type.kind() == FieldType.Kind.MULTILINE;
        final boolean structured = field.type() == ValueType.LIST || field.type() == ValueType.CLASS;
        final Optional<JsonNode> defaultValue = structured ? Optional.empty()
                : field.defaultValue().map(text -> value(field, text)).filter(value -> !value.isNull());
        final LocalizedText label = field.label()
                .orElseGet(() -> LocalizedText.of(field.name().isBlank() ? id : field.name()));
        return new Field(id, label, type,
                field.required() && field.defaultValue().isEmpty(), false,
                numeric ? field.unit().map(Unit::jsonName) : Optional.empty(), Optional.empty(), defaultValue,
                numeric ? field.min() : OptionalDouble.empty(), numeric ? field.max() : OptionalDouble.empty(),
                textual ? field.pattern() : Optional.empty(), textual ? field.maxLength() : OptionalInt.empty(),
                true, Optional.empty());
    }

    /**
     * Returns the core type of a schema field.
     *
     * @param field the schema field
     * @return the core type
     */
    @NotNull
    private static FieldType type(@NotNull final SchemaField field) {
        if (field.codec().isPresent()) {
            return FieldType.custom(CODEC);
        }
        return switch (field.type()) {
            case TEXT -> FieldType.TEXT;
            case MULTILINE -> FieldType.MULTILINE;
            case INT -> FieldType.INT;
            case FLOAT -> FieldType.FLOAT;
            case BOOL -> FieldType.BOOL;
            case COLOR -> FieldType.COLOR;
            case ENUM -> listable(field.values()) ? (field.flags()
                    ? FieldType.flags(field.values().toArray(String[]::new))
                    : FieldType.choice(field.values().toArray(String[]::new))) : FieldType.custom(ENUM);
            case VECTOR -> FieldType.custom(VECTOR);
            case LIST -> FieldType.listOf(type(field.item().orElseThrow()));
            case CLASS -> {
                final FieldSchema members = of(field.members().orElseThrow()).schema();
                yield members.fields().isEmpty() ? FieldType.custom(CLASS)
                        : FieldType.group(members.fields().toArray(Field[]::new));
            }
            case FILE -> FieldType.custom(FILE);
            case OBJECT -> FieldType.custom(OBJECT);
            case LOCATION -> FieldType.custom(LOCATION);
            case MAP -> new FieldType(FieldType.Kind.REFERENCE, List.of(), Optional.empty(), List.of(),
                    List.of(MapApi.MAP.id()), Optional.empty());
            case REFERENCE -> FieldType.custom(REFERENCE);
        };
    }

    /**
     * Tells whether the core can offer an enum's values as options.
     *
     * @param values the values
     * @return whether there are few enough, each short enough
     */
    private static boolean listable(@NotNull final List<String> values) {
        return values.size() <= FieldType.MAX_OPTIONS
                && values.stream().allMatch(value -> value.length() <= FieldType.MAX_NAME_LENGTH);
    }

    /**
     * Returns the core value of a property of a field.
     *
     * @param field    the field
     * @param property the property
     * @return the value; JSON {@code null} for an empty text
     */
    @NotNull
    private static JsonNode encode(@NotNull final SchemaField field, @NotNull final Property property) {
        final boolean fits = field.tiledType().equals(property.type())
                || (field.type() == ValueType.FLOAT && field.codec().isEmpty() && "int".equals(property.type()));
        if (!fits) {
            return raw(property.value());
        }
        return switch (field.type()) {
            case CLASS -> of(field.members().orElseThrow()).values(property.members());
            case LIST -> {
                final SchemaField item = field.item().orElseThrow();
                final ArrayNode items = NODES.arrayNode();
                for (final Property entry : property.items()) {
                    items.add(encode(item, entry));
                }
                yield items;
            }
            default -> value(field, property.value());
        };
    }

    /**
     * Returns the value a text would have if it had the field's form, or {@code null} when it cannot have one.
     * {@link #value(SchemaField, String)} keeps it only if it reads back as the same text.
     *
     * @param field the field, neither a list nor a class
     * @param text  the text, not empty
     * @return the candidate, or {@code null}
     */
    @Nullable
    private static JsonNode candidate(@NotNull final SchemaField field, @NotNull final String text) {
        if (field.codec().isPresent()) {
            return NODES.stringNode(text);
        }
        return switch (field.type()) {
            case INT -> {
                final Long number = whole(text);
                final long most = FieldValues.MAX_SAFE_INTEGER;
                yield number == null || number > most || number < -most ? null : NODES.numberNode(number.longValue());
            }
            case FLOAT -> {
                try {
                    final BigDecimal number = new BigDecimal(text);
                    yield Double.isFinite(number.doubleValue()) ? DecimalNode.valueOf(number) : null;
                } catch (final NumberFormatException exception) {
                    yield null;
                }
            }
            case BOOL -> "true".equals(text) || "false".equals(text) ? NODES.booleanNode(Boolean.parseBoolean(text))
                    : null;
            case ENUM -> enumCandidate(field, text);
            case MAP -> NODES.objectNode().put("document", text);
            default -> NODES.stringNode(text);
        };
    }

    /**
     * Returns the candidate value of an enum's text.
     *
     * @param field the enum field
     * @param text  the text, not empty
     * @return the candidate, or {@code null}
     */
    @Nullable
    private static JsonNode enumCandidate(@NotNull final SchemaField field, @NotNull final String text) {
        final List<String> values = field.values();
        if (!listable(values)) {
            return NODES.stringNode(text);
        }
        if (field.storage() == EnumStorage.STRING) {
            if (!field.flags()) {
                return NODES.stringNode(text);
            }
            final ArrayNode names = NODES.arrayNode();
            for (final String name : text.split(",", -1)) {
                if (!values.contains(name)) {
                    return NODES.stringNode(text);
                }
                names.add(name);
            }
            return names;
        }
        final Long number = whole(text);
        if (number == null || number < 0) {
            return null;
        }
        if (!field.flags()) {
            return number < values.size() ? NODES.stringNode(values.get(number.intValue())) : null;
        }
        if (number >= 1L << values.size()) {
            return null;
        }
        final ArrayNode names = NODES.arrayNode();
        for (int bit = 0; bit < values.size(); bit++) {
            if ((number & 1L << bit) != 0) {
                names.add(values.get(bit));
            }
        }
        return names;
    }

    /**
     * Returns the text of a value, or {@code null} when the value is not one of the field's.
     *
     * @param field the field, neither a list nor a class
     * @param value the value
     * @return the text, or {@code null}
     */
    @Nullable
    private static String decode(@NotNull final SchemaField field, @NotNull final JsonNode value) {
        if (value.isNull() || value.isMissingNode()) {
            return "";
        }
        if (value.isObject() && value.size() == 1 && value.path(TILED).isString()) {
            return value.get(TILED).stringValue();
        }
        if (field.codec().isPresent()) {
            return value.isString() ? value.stringValue() : null;
        }
        return switch (field.type()) {
            case INT -> value.isIntegralNumber() ? value.bigIntegerValue().toString() : null;
            case FLOAT -> decimal(value);
            case BOOL -> value.isBoolean() ? Boolean.toString(value.booleanValue()) : null;
            case ENUM -> enumText(field, value);
            case MAP -> value.isObject() && value.size() == 1 && value.path("document").isString()
                    ? value.get("document").stringValue() : null;
            default -> value.isString() ? value.stringValue() : null;
        };
    }

    /**
     * Returns the text of a number value of a float field.
     *
     * @param value the value
     * @return the digits as written for an exact decimal, the whole number, or the shortest form of a double; {@code
     *         null} for no finite number
     */
    @Nullable
    private static String decimal(@NotNull final JsonNode value) {
        if (!value.isNumber()) {
            return null;
        }
        if (value.isBigDecimal()) {
            return value.decimalValue().toString();
        }
        if (value.isIntegralNumber()) {
            return value.bigIntegerValue().toString();
        }
        final double number = value.doubleValue();
        return Double.isFinite(number) ? SchemaChecks.number(number) : null;
    }

    /**
     * Returns the text of an enum value.
     *
     * @param field the enum field
     * @param value the value
     * @return the text, or {@code null}
     */
    @Nullable
    private static String enumText(@NotNull final SchemaField field, @NotNull final JsonNode value) {
        final List<String> values = field.values();
        if (!listable(values) || (field.storage() == EnumStorage.STRING && (!field.flags() || value.isString()))) {
            return value.isString() ? value.stringValue() : null;
        }
        if (!field.flags()) {
            final int index = value.isString() ? values.indexOf(value.stringValue()) : -1;
            return index < 0 ? null : Integer.toString(index);
        }
        if (!value.isArray()) {
            return null;
        }
        final List<String> names = new ArrayList<>();
        long bits = 0;
        for (final JsonNode name : value) {
            final int index = name.isString() ? values.indexOf(name.stringValue()) : -1;
            if (index < 0) {
                return null;
            }
            names.add(name.stringValue());
            bits |= 1L << index;
        }
        return field.storage() == EnumStorage.STRING ? String.join(",", names) : Long.toString(bits);
    }

    /**
     * Reads a whole number of 64 bits.
     *
     * @param text the text
     * @return the number, or {@code null} if the text is none
     */
    @Nullable
    private static Long whole(@NotNull final String text) {
        try {
            return Long.parseLong(text);
        } catch (final NumberFormatException exception) {
            return null;
        }
    }

    /**
     * Returns the value of a text that does not have its field's form.
     *
     * @param text the text
     * @return <code>{"tiled": text}</code>, or JSON {@code null} for an empty text
     */
    @NotNull
    private static JsonNode raw(@NotNull final String text) {
        return text.isEmpty() ? NODES.nullNode() : NODES.objectNode().put(TILED, text);
    }

    /**
     * Compares the view by its property schema, from which everything else follows.
     *
     * @param other the other object
     * @return whether it is a view of an equal schema
     */
    @Override
    public boolean equals(@Nullable final Object other) {
        return this == other || (other instanceof PropertyFields that && this.source.equals(that.source));
    }

    /**
     * Hashes the view by its property schema.
     *
     * @return the hash
     */
    @Override
    public int hashCode() {
        return this.source.hashCode();
    }

    /**
     * Describes the view by its core schema.
     *
     * @return the description
     */
    @NotNull
    @Override
    public String toString() {
        return "PropertyFields" + this.schema.fields().stream().map(Field::id).toList();
    }
}
