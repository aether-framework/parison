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

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * Checks stored values against a field schema, reporting what does not fit and never changing a value.
 *
 * <p>Values are a JSON object with one property per field, keyed by the field id. A value is checked exactly as it
 * is stored: {@code "12"} is text, not a number, {@code 3.0} is not a whole number, and {@code "Calm"} is not the
 * option {@code calm}. A value that does not fit stays as it is and is reported, so a schema change, a new type, other
 * bounds or fewer options, never loses what a person entered; the person decides what becomes of it.
 *
 * <p>The JSON form of each type:
 * <ul>
 *   <li>text and multi-line text: a string; one-line text without a line break;</li>
 *   <li>a whole number: an integral JSON number of at most 2<sup>53</sup> - 1 either way, the range a browser holds
 *       exactly; a number: any finite JSON number;</li>
 *   <li>yes or no: {@code true} or {@code false}; a color: {@code "#rrggbb"} or {@code "#rrggbbaa"};</li>
 *   <li>a choice: one option as a string; flags: an array of distinct options;</li>
 *   <li>a list: an array of items of its item type, none of them {@code null}; a group: an object of its fields;</li>
 *   <li>a file: {@code {"asset": "<id>"}}; a reference: {@code {"document": "<id>"}};</li>
 *   <li>a custom type: what its {@link CustomFieldType} checks, or anything but {@code null} if none is known.</li>
 * </ul>
 * A missing value and JSON {@code null} are the same: no value. Mandatory, the bounds, the pattern and the maximum
 * length apply to a field's own value, not to the items of a list; the maximum length of a list or of flags counts
 * its items. Each violation carries a {@linkplain FieldViolation#code() code} from {@link FieldViolation}.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FieldSchema
 */
public final class FieldValues {

    /**
     * The largest whole number a browser holds exactly, 2<sup>53</sup> - 1.
     */
    public static final long MAX_SAFE_INTEGER = 9_007_199_254_740_991L;

    /**
     * The form of a color.
     */
    @NotNull
    private static final Pattern COLOR = Pattern.compile("#(?:[0-9a-fA-F]{6}|[0-9a-fA-F]{8})");

    /**
     * Text of white space only, by the Unicode property, as the browser reads it too.
     */
    @NotNull
    private static final Pattern BLANK = Pattern.compile("\\p{IsWhite_Space}*");

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private FieldValues() {
    }

    /**
     * Checks values against a schema without custom types: every custom value but {@code null} is accepted.
     *
     * @param schema the schema
     * @param values the values, a JSON object keyed by field id
     * @return the violations in field order, then keys the schema lacks; empty if every value fits
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<FieldViolation> check(@NotNull final FieldSchema schema, @NotNull final JsonNode values) {
        return check(schema, values, FieldTypes.NONE);
    }

    /**
     * Checks values against a schema.
     *
     * @param schema the schema
     * @param values the values, a JSON object keyed by field id; never changed
     * @param types  the custom types the check knows
     * @return the violations in field order, then keys the schema lacks; empty if every value fits
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<FieldViolation> check(@NotNull final FieldSchema schema,
                                             @NotNull final JsonNode values,
                                             @NotNull final FieldTypes types) {
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(values, "values");
        Objects.requireNonNull(types, "types");
        final Run run = new Run(schema, types);
        run.object("", schema.fields(), values);
        return List.copyOf(run.violations);
    }

    /**
     * One check: the schema, the custom types, the patterns compiled so far and what was found.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Run {

        /**
         * The schema, for its presets.
         */
        @NotNull
        private final FieldSchema schema;

        /**
         * The custom types.
         */
        @NotNull
        private final FieldTypes types;

        /**
         * The patterns compiled in this run, by their text.
         */
        @NotNull
        private final Map<String, Pattern> patterns = new HashMap<>();

        /**
         * What was found.
         */
        @NotNull
        private final List<FieldViolation> violations = new ArrayList<>();

        /**
         * Creates the run.
         *
         * @param schema the schema
         * @param types  the custom types
         */
        Run(@NotNull final FieldSchema schema, @NotNull final FieldTypes types) {
            this.schema = schema;
            this.types = types;
        }

        /**
         * Records a violation.
         *
         * @param at      the path
         * @param code    the code
         * @param message the message
         */
        private void report(@NotNull final String at, @NotNull final String code, @NotNull final String message) {
            this.violations.add(new FieldViolation(at, code, message));
        }

        /**
         * Checks an object of fields.
         *
         * @param path   the object's path
         * @param fields its fields, presets not yet applied
         * @param values the object
         */
        void object(@NotNull final String path, @NotNull final List<Field> fields, @NotNull final JsonNode values) {
            if (!values.isObject()) {
                this.report(path, FieldViolation.TYPE, "Expected an object of fields");
                return;
            }
            final Set<String> known = new HashSet<>();
            for (final Field declared : fields) {
                final Field field = this.schema.resolve(declared);
                known.add(field.id());
                final String at = path.isEmpty() ? field.id() : path + "." + field.id();
                final JsonNode value = values.get(field.id());
                if (value == null || value.isNull() || value.isMissingNode()) {
                    if (field.mandatory()) {
                        this.report(at, FieldViolation.REQUIRED, "A value is required");
                    }
                    continue;
                }
                this.value(at, field, field.type(), false, value);
            }
            for (final String name : values.propertyNames()) {
                if (!known.contains(name)) {
                    this.report(path.isEmpty() ? name : path + "." + name, FieldViolation.UNKNOWN_FIELD,
                            "Not a field of the schema");
                }
            }
        }

        /**
         * Checks one value that is not {@code null}.
         *
         * @param at    the value's path
         * @param field the field it belongs to, with its preset applied
         * @param type  the value's type: the field's, or its item type
         * @param item  whether the value is an item of a list, to which the field's constraints do not apply
         * @param value the value
         */
        private void value(@NotNull final String at,
                           @NotNull final Field field,
                           @NotNull final FieldType type,
                           final boolean item,
                           @NotNull final JsonNode value) {
            switch (type.kind()) {
                case TEXT, MULTILINE -> this.text(at, field, type, item, value);
                case INT -> {
                    if (!value.isIntegralNumber() || !(value.isInt() || value.isLong())
                            || value.longValue() > MAX_SAFE_INTEGER || value.longValue() < -MAX_SAFE_INTEGER) {
                        this.report(at, FieldViolation.TYPE, "Expected a whole number");
                        return;
                    }
                    this.bounds(at, field, item, value.doubleValue());
                }
                case FLOAT -> {
                    if (!value.isNumber() || !Double.isFinite(value.doubleValue())) {
                        this.report(at, FieldViolation.TYPE, "Expected a number");
                        return;
                    }
                    this.bounds(at, field, item, value.doubleValue());
                }
                case BOOL -> {
                    if (!value.isBoolean()) {
                        this.report(at, FieldViolation.TYPE, "Expected yes or no");
                    }
                }
                case COLOR -> {
                    if (!value.isString() || !COLOR.matcher(value.stringValue()).matches()) {
                        this.report(at, FieldViolation.TYPE, "Expected a color such as #a0c4ff");
                    }
                }
                case CHOICE -> {
                    if (!value.isString()) {
                        this.report(at, FieldViolation.TYPE, "Expected one of " + String.join(", ", type.options()));
                    } else if (!type.options().contains(value.stringValue())) {
                        this.report(at, FieldViolation.OPTION, "Expected one of "
                                + String.join(", ", type.options()));
                    }
                }
                case FLAGS -> this.flags(at, field, type, item, value);
                case LIST -> this.list(at, field, type, item, value);
                case GROUP -> this.object(at, type.fields(), value);
                case FILE -> {
                    if (!value.isObject() || !value.path("asset").isString()) {
                        this.report(at, FieldViolation.TYPE, "Expected a file");
                    }
                }
                case REFERENCE -> {
                    if (!value.isObject() || !value.path("document").isString()
                            || BLANK.matcher(value.path("document").stringValue()).matches()) {
                        this.report(at, FieldViolation.TYPE, "Expected a document");
                    }
                }
                case CUSTOM -> this.custom(at, type.custom().orElseThrow(), value);
            }
        }

        /**
         * Checks text.
         *
         * @param at    the path
         * @param field the field
         * @param type  the type, text or multi-line text
         * @param item  whether the text is an item of a list
         * @param value the value
         */
        private void text(@NotNull final String at,
                          @NotNull final Field field,
                          @NotNull final FieldType type,
                          final boolean item,
                          @NotNull final JsonNode value) {
            if (!value.isString()) {
                this.report(at, FieldViolation.TYPE, "Expected text");
                return;
            }
            final String text = value.stringValue();
            if (type.kind() == FieldType.Kind.TEXT && (text.indexOf('\n') >= 0 || text.indexOf('\r') >= 0)) {
                this.report(at, FieldViolation.ONE_LINE, "Expected one line of text");
            }
            if (item) {
                return;
            }
            if (field.mandatory() && BLANK.matcher(text).matches()) {
                this.report(at, FieldViolation.REQUIRED, "A value is required");
            }
            if (field.maxLength().isPresent() && text.length() > field.maxLength().getAsInt()) {
                this.report(at, FieldViolation.MAX_LENGTH, "At most " + field.maxLength().getAsInt()
                        + " characters");
            }
            final Optional<String> pattern = field.pattern();
            if (pattern.isPresent() && !text.isEmpty()
                    && !this.patterns.computeIfAbsent(pattern.get(), Pattern::compile).matcher(text).matches()) {
                this.report(at, FieldViolation.PATTERN, "Does not match the required pattern");
            }
        }

        /**
         * Checks flags.
         *
         * @param at    the path
         * @param field the field
         * @param type  the flags type
         * @param item  whether the flags are an item of a list
         * @param value the value
         */
        private void flags(@NotNull final String at,
                           @NotNull final Field field,
                           @NotNull final FieldType type,
                           final boolean item,
                           @NotNull final JsonNode value) {
            if (!value.isArray()) {
                this.report(at, FieldViolation.TYPE, "Expected a list of options");
                return;
            }
            final Set<String> seen = new HashSet<>();
            for (int i = 0; i < value.size(); i++) {
                final JsonNode flag = value.get(i);
                if (!flag.isString() || !type.options().contains(flag.stringValue())) {
                    this.report(at + "[" + i + "]", flag.isString() ? FieldViolation.OPTION : FieldViolation.TYPE,
                            "Expected one of " + String.join(", ", type.options()));
                } else if (!seen.add(flag.stringValue())) {
                    this.report(at + "[" + i + "]", FieldViolation.REPEATED, "Listed twice");
                }
            }
            this.count(at, field, item, value.size());
        }

        /**
         * Checks a list.
         *
         * @param at    the path
         * @param field the field
         * @param type  the list type
         * @param item  whether the list is an item of a list
         * @param value the value
         */
        private void list(@NotNull final String at,
                          @NotNull final Field field,
                          @NotNull final FieldType type,
                          final boolean item,
                          @NotNull final JsonNode value) {
            if (!value.isArray()) {
                this.report(at, FieldViolation.TYPE, "Expected a list");
                return;
            }
            final FieldType itemType = type.item().orElseThrow();
            for (int i = 0; i < value.size(); i++) {
                final JsonNode entry = value.get(i);
                if (entry.isNull()) {
                    this.report(at + "[" + i + "]", FieldViolation.EMPTY_ITEM, "An item is empty");
                } else {
                    this.value(at + "[" + i + "]", field, itemType, true, entry);
                }
            }
            this.count(at, field, item, value.size());
        }

        /**
         * Checks a value of a custom type with its type's check, on a copy.
         *
         * @param at    the path
         * @param id    the custom type's id
         * @param value the value
         */
        private void custom(@NotNull final String at, @NotNull final String id, @NotNull final JsonNode value) {
            final Optional<CustomFieldType> type = this.types.find(id);
            if (type.isEmpty()) {
                return;
            }
            final List<FieldViolation> found;
            try {
                found = List.copyOf(type.get().check(value.deepCopy()));
            } catch (final RuntimeException failure) {
                this.report(at, FieldViolation.CUSTOM_FAILED, "The type " + id + " could not check the value");
                return;
            }
            for (final FieldViolation violation : found) {
                this.violations.add(violation.below(at));
            }
        }

        /**
         * Checks the bounds of a number of the field's own value.
         *
         * @param at     the path
         * @param field  the field
         * @param item   whether the number is an item of a list
         * @param number the number
         */
        private void bounds(@NotNull final String at,
                            @NotNull final Field field,
                            final boolean item,
                            final double number) {
            if (item) {
                return;
            }
            if (field.min().isPresent() && number < field.min().getAsDouble()) {
                this.report(at, FieldViolation.MIN, "At least " + plain(field.min().getAsDouble()));
            }
            if (field.max().isPresent() && number > field.max().getAsDouble()) {
                this.report(at, FieldViolation.MAX, "At most " + plain(field.max().getAsDouble()));
            }
        }

        /**
         * Checks the number of items of the field's own list or flags.
         *
         * @param at    the path
         * @param field the field
         * @param item  whether the list is an item of a list
         * @param count the number of items
         */
        private void count(@NotNull final String at,
                           @NotNull final Field field,
                           final boolean item,
                           final int count) {
            if (item) {
                return;
            }
            if (field.maxLength().isPresent() && count > field.maxLength().getAsInt()) {
                this.report(at, FieldViolation.MAX_ITEMS, "At most " + field.maxLength().getAsInt() + " items");
            }
            if (field.mandatory() && count == 0) {
                this.report(at, FieldViolation.REQUIRED, "A value is required");
            }
        }
    }

    /**
     * Writes a bound without a needless fraction.
     *
     * @param number the bound
     * @return {@code 99} for 99.0, {@code 2.5} for 2.5
     */
    @NotNull
    static String plain(final double number) {
        return number == Math.rint(number) && Math.abs(number) < 1e15 ? Long.toString((long) number)
                : Double.toString(number);
    }
}
