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
import de.splatgames.parison.module.api.LocalizedText;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The checks of {@link PropertySchema#check(List)}: properties against fields, texts against value types.
 *
 * <p>An empty text counts as no value: it is only checked against {@link SchemaField#required()}, since Tiled writes
 * empty colors and files, and a property a person just added holds nothing yet. Messages are built in English, German
 * and Japanese; inserted names and values are cut to 60 characters and stripped of control characters, so a message
 * never breaks the limits of {@link LocalizedText}.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class SchemaChecks {

    /**
     * How many characters of a name or value a message quotes.
     */
    private static final int QUOTED = 60;

    /**
     * A Tiled color: six or eight hexadecimal digits after a number sign.
     */
    @NotNull
    private static final Pattern COLOR = Pattern.compile("#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})");

    /**
     * Prevents instantiation; the class only holds checks.
     */
    private SchemaChecks() {
    }

    /**
     * Checks properties against a schema.
     *
     * @param schema     the schema
     * @param prefix     the path of the properties' owner with a trailing dot, or empty at the top
     * @param properties the properties
     * @param problems   receives the problems
     */
    static void checkProperties(@NotNull final PropertySchema schema,
                                @NotNull final String prefix,
                                @NotNull final List<Property> properties,
                                @NotNull final List<SchemaProblem> problems) {
        final Map<String, Property> byName = new LinkedHashMap<>();
        for (final Property property : properties) {
            byName.putIfAbsent(property.name(), property);
        }
        if (schema.closed()) {
            for (final String name : byName.keySet()) {
                if (schema.field(name).isEmpty()) {
                    problems.add(new SchemaProblem(prefix + name, "unknown", text(
                            "The schema has no field \"" + quote(name) + "\".",
                            "Das Schema kennt kein Feld „" + quote(name) + "“.",
                            "スキーマにフィールド「" + quote(name) + "」はありません。")));
                }
            }
        }
        for (final SchemaField field : schema.fields()) {
            final Property property = byName.get(field.name());
            if (property == null) {
                if (field.required() && field.defaultValue().isEmpty()) {
                    problems.add(required(prefix + field.name()));
                }
                continue;
            }
            checkProperty(field, prefix + field.name(), property, problems);
        }
    }

    /**
     * Checks one property against its field.
     *
     * @param field    the field
     * @param path     the property's path
     * @param property the property
     * @param problems receives the problems
     */
    static void checkProperty(@NotNull final SchemaField field,
                              @NotNull final String path,
                              @NotNull final Property property,
                              @NotNull final List<SchemaProblem> problems) {
        final String expected = field.tiledType();
        final boolean typed = expected.equals(property.type())
                || (field.type() == ValueType.FLOAT && field.codec().isEmpty() && "int".equals(property.type()));
        if (!typed) {
            problems.add(new SchemaProblem(path, "type", text(
                    "Expected a " + expected + " property, not " + quote(property.type()) + ".",
                    "Erwartet wird eine Eigenschaft vom Typ " + expected + ", nicht " + quote(property.type()) + ".",
                    quote(property.type()) + " ではなく " + expected + " 型のプロパティが必要です。")));
            return;
        }
        switch (field.type()) {
            case CLASS -> checkProperties(field.members().orElseThrow(), path + ".", property.members(), problems);
            case LIST -> {
                final SchemaField item = field.item().orElseThrow();
                for (int index = 0; index < property.items().size(); index++) {
                    checkProperty(item, path + "[" + index + "]", property.items().get(index), problems);
                }
                if (field.required() && property.items().isEmpty()) {
                    problems.add(required(path));
                }
            }
            default -> checkText(field, path, property.value(), problems);
        }
    }

    /**
     * Checks a text against a field of a scalar type.
     *
     * @param field    the field
     * @param path     the property's path
     * @param text     the text
     * @param problems receives the problems
     */
    static void checkText(@NotNull final SchemaField field,
                          @NotNull final String path,
                          @NotNull final String text,
                          @NotNull final List<SchemaProblem> problems) {
        if (text.isEmpty()) {
            if (field.required() && field.defaultValue().orElse("").isEmpty()) {
                problems.add(required(path));
            }
            return;
        }
        final Optional<ValueCodec> codec = field.codec();
        if (codec.isPresent()) {
            codec.get().check(text).ifPresent(message -> problems.add(new SchemaProblem(path, "format", message)));
            return;
        }
        switch (field.type()) {
            case TEXT, MULTILINE -> checkWords(field, path, text, problems);
            case INT -> {
                try {
                    checkNumber(field, path, (double) Long.parseLong(text.strip()), problems);
                } catch (final NumberFormatException exception) {
                    problems.add(invalid(path, field));
                }
            }
            case FLOAT -> {
                final Double number = parseDouble(text);
                if (number == null) {
                    problems.add(invalid(path, field));
                } else {
                    checkNumber(field, path, number, problems);
                }
            }
            case BOOL -> {
                if (!text.equals("true") && !text.equals("false")) {
                    problems.add(invalid(path, field));
                }
            }
            case COLOR -> {
                if (!COLOR.matcher(text).matches()) {
                    problems.add(invalid(path, field));
                }
            }
            case ENUM -> checkEnum(field, path, text, problems);
            case VECTOR -> checkVector(field, path, text, problems);
            case OBJECT -> {
                try {
                    if (Long.parseLong(text.strip()) < 0) {
                        problems.add(invalid(path, field));
                    }
                } catch (final NumberFormatException exception) {
                    problems.add(invalid(path, field));
                }
            }
            case LOCATION -> {
                final int hash = text.indexOf('#');
                if (hash <= 0 || hash == text.length() - 1 || text.indexOf('#', hash + 1) >= 0) {
                    problems.add(invalid(path, field));
                }
            }
            default -> {
                // Files, maps and references of other kinds hold any text; what they name is checked where it resolves.
            }
        }
    }

    /**
     * Checks a text's pattern and length.
     *
     * @param field    the field
     * @param path     the property's path
     * @param text     the text
     * @param problems receives the problems
     */
    private static void checkWords(@NotNull final SchemaField field,
                                   @NotNull final String path,
                                   @NotNull final String text,
                                   @NotNull final List<SchemaProblem> problems) {
        final Pattern pattern = field.compiledPattern();
        if (pattern != null && !pattern.matcher(text).matches()) {
            problems.add(new SchemaProblem(path, "pattern", text("The text does not have the expected form.",
                    "Der Text hat nicht die erwartete Form.", "テキストの形式が正しくありません。")));
        }
        if (field.maxLength().isPresent() && text.codePointCount(0, text.length()) > field.maxLength().getAsInt()) {
            final int most = field.maxLength().getAsInt();
            problems.add(new SchemaProblem(path, "max-length", text("The text is longer than " + most
                    + " characters.", "Der Text ist länger als " + most + " Zeichen.", "テキストが " + most
                    + " 文字を超えています。"), OptionalDouble.of(most)));
        }
    }

    /**
     * Checks an enum's text.
     *
     * @param field    the field
     * @param path     the property's path
     * @param text     the text
     * @param problems receives the problems
     */
    private static void checkEnum(@NotNull final SchemaField field,
                                  @NotNull final String path,
                                  @NotNull final String text,
                                  @NotNull final List<SchemaProblem> problems) {
        final List<String> values = field.values();
        if (field.storage() == EnumStorage.INT) {
            final long number;
            try {
                number = Long.parseLong(text.strip());
            } catch (final NumberFormatException exception) {
                problems.add(invalid(path, field));
                return;
            }
            final long limit = field.flags() ? (1L << values.size()) - 1 : values.size() - 1L;
            if (number < 0 || number > limit) {
                problems.add(notAValue(path, text));
            }
            return;
        }
        if (field.flags()) {
            for (final String name : text.split(",", -1)) {
                if (!values.contains(name)) {
                    problems.add(notAValue(path, name));
                    return;
                }
            }
        } else if (!values.contains(text)) {
            problems.add(notAValue(path, text));
        }
    }

    /**
     * Checks a vector's text.
     *
     * @param field    the field
     * @param path     the property's path
     * @param text     the text
     * @param problems receives the problems
     */
    private static void checkVector(@NotNull final SchemaField field,
                                    @NotNull final String path,
                                    @NotNull final String text,
                                    @NotNull final List<SchemaProblem> problems) {
        final String[] parts = text.split(",", -1);
        if (parts.length != field.arity()) {
            problems.add(invalid(path, field));
            return;
        }
        for (final String part : parts) {
            final Double number = parseDouble(part);
            if (number == null) {
                problems.add(invalid(path, field));
                return;
            }
            final int before = problems.size();
            checkNumber(field, path, number, problems);
            if (problems.size() > before) {
                return;
            }
        }
    }

    /**
     * Checks a number's range and step.
     *
     * @param field    the field
     * @param path     the property's path
     * @param number   the number
     * @param problems receives the problems
     */
    private static void checkNumber(@NotNull final SchemaField field,
                                    @NotNull final String path,
                                    final double number,
                                    @NotNull final List<SchemaProblem> problems) {
        if (field.min().isPresent() && number < field.min().getAsDouble()) {
            final String min = number(field.min().getAsDouble());
            problems.add(new SchemaProblem(path, "min", text("The value is below the minimum " + min + ".",
                    "Der Wert liegt unter dem Minimum " + min + ".", "値が最小値 " + min + " を下回っています。"),
                    field.min()));
            return;
        }
        if (field.max().isPresent() && number > field.max().getAsDouble()) {
            final String max = number(field.max().getAsDouble());
            problems.add(new SchemaProblem(path, "max", text("The value is above the maximum " + max + ".",
                    "Der Wert liegt über dem Maximum " + max + ".", "値が最大値 " + max + " を超えています。"),
                    field.max()));
            return;
        }
        if (field.step().isPresent()) {
            final double step = field.step().getAsDouble();
            final double steps = (number - field.min().orElse(0.0)) / step;
            if (Math.abs(steps - Math.rint(steps)) > 1e-9 * Math.max(1.0, Math.abs(steps))) {
                final String size = number(step);
                problems.add(new SchemaProblem(path, "step", text("The value is not a step of " + size + ".",
                        "Der Wert liegt nicht auf einem Schritt von " + size + ".",
                        "値が " + size + " 刻みではありません。"), field.step()));
            }
        }
    }

    /**
     * Parses a finite number.
     *
     * @param text the text
     * @return the number, or {@code null} if the text is none or not finite
     */
    @Nullable
    private static Double parseDouble(@NotNull final String text) {
        try {
            final double parsed = Double.parseDouble(text.strip());
            return Double.isFinite(parsed) ? parsed : null;
        } catch (final NumberFormatException exception) {
            return null;
        }
    }

    /**
     * Returns the problem of a missing value.
     *
     * @param path the property's path
     * @return the problem
     */
    @NotNull
    private static SchemaProblem required(@NotNull final String path) {
        return new SchemaProblem(path, "required", text("A value is required.", "Ein Wert ist erforderlich.",
                "値が必要です。"));
    }

    /**
     * Returns the problem of a text that is no value of its field's type.
     *
     * <p>The code names what the text should have been, with the names the browser's checks use as well:
     * {@code integer}, {@code number}, {@code bool}, {@code color}, {@code enum}, {@code vector} with the field's
     * arity as its limit, {@code object} and {@code location}.
     *
     * @param path  the property's path
     * @param field the field
     * @return the problem
     */
    @NotNull
    private static SchemaProblem invalid(@NotNull final String path, @NotNull final SchemaField field) {
        final ValueType type = field.type();
        final String code = switch (type) {
            case INT -> "integer";
            case FLOAT -> "number";
            default -> type.jsonName();
        };
        return new SchemaProblem(path, code, text("Not a valid " + type.jsonName() + " value.",
                "Kein gültiger Wert vom Typ " + type.jsonName() + ".", type.jsonName() + " 型の値として無効です。"),
                type == ValueType.VECTOR ? OptionalDouble.of(field.arity()) : OptionalDouble.empty());
    }

    /**
     * Returns the problem of an enum value the field does not name.
     *
     * @param path  the property's path
     * @param value the value
     * @return the problem
     */
    @NotNull
    private static SchemaProblem notAValue(@NotNull final String path, @NotNull final String value) {
        return new SchemaProblem(path, "enum", text("\"" + quote(value) + "\" is not one of the values.",
                "„" + quote(value) + "“ ist keiner der Werte.", "「" + quote(value) + "」は選択肢にありません。"));
    }

    /**
     * Makes a message in three languages.
     *
     * @param english  the English text
     * @param german   the German text
     * @param japanese the Japanese text
     * @return the message
     */
    @NotNull
    static LocalizedText text(@NotNull final String english,
                              @NotNull final String german,
                              @NotNull final String japanese) {
        return LocalizedText.of(english, Map.of("de", german, "ja", japanese));
    }

    /**
     * Makes a name or a value safe to quote in a message.
     *
     * @param text the text
     * @return the text without control characters, cut to {@value #QUOTED} characters
     */
    @NotNull
    static String quote(@NotNull final String text) {
        final StringBuilder safe = new StringBuilder();
        text.codePoints().limit(QUOTED).forEach(point -> safe.appendCodePoint(Character.isISOControl(point) ? ' '
                : point));
        final String result = safe.toString().strip();
        return result.isEmpty() ? "?" : result;
    }

    /**
     * Writes a number for a message: whole numbers without a fraction.
     *
     * @param number the number
     * @return the text
     */
    @NotNull
    static String number(final double number) {
        return number == Math.rint(number) && Math.abs(number) < 1e15 ? Long.toString((long) number)
                : Double.toString(number);
    }
}
