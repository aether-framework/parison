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

import de.splatgames.parison.module.api.LocalizedText;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * One field of a {@link FieldSchema}: a value a person enters, with its type and the attributes that shape the input
 * and the check.
 *
 * <p>A field is made with {@link #of(String, LocalizedText, FieldType)} and refined with the {@code with...} and
 * {@code as...} methods, each of which returns a copy:
 * <pre>{@code
 * Field.of("health", label, FieldType.INT).asMandatory().withBounds(0, 9999).withUnit("HP")
 * }</pre>
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param id               the field's key in the values object: 1 to {@value #MAX_ID_LENGTH} characters, a lower-case
 *                         letter, then lower-case letters, digits and underscores; stable across releases
 * @param label            the field's name, as a person reads it
 * @param type             the type of its value
 * @param mandatory        whether the value must be present and not empty
 * @param readOnly         whether a person sees the value without changing it
 * @param unit             a unit shown after the value, such as {@code px} or {@code HP}
 * @param placeholder      a hint shown while the value is empty
 * @param defaultValue     the value a new entry starts with, in the field's JSON form
 * @param min              the least number for {@link FieldType.Kind#INT} and {@link FieldType.Kind#FLOAT}
 * @param max              the greatest number for {@link FieldType.Kind#INT} and {@link FieldType.Kind#FLOAT}
 * @param pattern          a regular expression a {@link FieldType.Kind#TEXT} value must match as a whole
 * @param maxLength        the most characters of a text value, or the most items of a list or flags
 * @param includedInExport whether the value is written by exports; a field kept only for the team is not
 * @param preset           the id of a preset of the schema whose attributes the field takes where it has none
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FieldSchema
 */
public record Field(@NotNull String id,
                    @NotNull LocalizedText label,
                    @NotNull FieldType type,
                    boolean mandatory,
                    boolean readOnly,
                    @NotNull Optional<String> unit,
                    @NotNull Optional<LocalizedText> placeholder,
                    @NotNull Optional<JsonNode> defaultValue,
                    @NotNull OptionalDouble min,
                    @NotNull OptionalDouble max,
                    @NotNull Optional<String> pattern,
                    @NotNull OptionalInt maxLength,
                    boolean includedInExport,
                    @NotNull Optional<String> preset) {

    /**
     * The most characters of a field id and of a preset id.
     */
    public static final int MAX_ID_LENGTH = 48;

    /**
     * The form of a field id and of a preset id.
     */
    @NotNull
    private static final Pattern ID = Pattern.compile("[a-z][a-z0-9_]*");

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the id or the preset id breaks the rules, the bounds are not finite or
     *                                  reversed, the pattern does not compile, or the maximum length is below one
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Field {
        checkId(Objects.requireNonNull(id, "id"), "field id");
        Objects.requireNonNull(label, "label");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(unit, "unit");
        Objects.requireNonNull(placeholder, "placeholder");
        Objects.requireNonNull(defaultValue, "defaultValue");
        Objects.requireNonNull(min, "min");
        Objects.requireNonNull(max, "max");
        Objects.requireNonNull(pattern, "pattern");
        Objects.requireNonNull(maxLength, "maxLength");
        Objects.requireNonNull(preset, "preset");
        if ((min.isPresent() && !Double.isFinite(min.getAsDouble()))
                || (max.isPresent() && !Double.isFinite(max.getAsDouble()))) {
            throw new IllegalArgumentException("The bounds of the field " + id + " are not finite");
        }
        if (min.isPresent() && max.isPresent() && min.getAsDouble() > max.getAsDouble()) {
            throw new IllegalArgumentException("The field " + id + " has a least value above its greatest");
        }
        pattern.ifPresent(regex -> {
            try {
                Pattern.compile(regex);
            } catch (final PatternSyntaxException e) {
                throw new IllegalArgumentException("The pattern of the field " + id + " does not compile: "
                        + e.getDescription(), e);
            }
        });
        if (maxLength.isPresent() && maxLength.getAsInt() < 1) {
            throw new IllegalArgumentException("The maximum length of the field " + id + " is below one");
        }
        preset.ifPresent(name -> checkId(name, "preset id"));
    }

    /**
     * Returns an optional field of a type, included in exports, without further attributes.
     *
     * @param id    the field's key
     * @param label the field's name
     * @param type  the type of its value
     * @return the field
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the id breaks the rules
     */
    @NotNull
    @Contract("_, _, _ -> new")
    public static Field of(@NotNull final String id,
                           @NotNull final LocalizedText label,
                           @NotNull final FieldType type) {
        return new Field(id, label, type, false, false, Optional.empty(), Optional.empty(), Optional.empty(),
                OptionalDouble.empty(), OptionalDouble.empty(), Optional.empty(), OptionalInt.empty(), true,
                Optional.empty());
    }

    /**
     * Returns this field as mandatory.
     *
     * @return a copy
     */
    @NotNull
    @Contract("-> new")
    public Field asMandatory() {
        return new Field(this.id, this.label, this.type, true, this.readOnly, this.unit, this.placeholder,
                this.defaultValue, this.min, this.max, this.pattern, this.maxLength, this.includedInExport,
                this.preset);
    }

    /**
     * Returns this field as read-only.
     *
     * @return a copy
     */
    @NotNull
    @Contract("-> new")
    public Field asReadOnly() {
        return new Field(this.id, this.label, this.type, this.mandatory, true, this.unit, this.placeholder,
                this.defaultValue, this.min, this.max, this.pattern, this.maxLength, this.includedInExport,
                this.preset);
    }

    /**
     * Returns this field left out of exports.
     *
     * @return a copy
     */
    @NotNull
    @Contract("-> new")
    public Field asNotExported() {
        return new Field(this.id, this.label, this.type, this.mandatory, this.readOnly, this.unit, this.placeholder,
                this.defaultValue, this.min, this.max, this.pattern, this.maxLength, false, this.preset);
    }

    /**
     * Returns this field with a unit.
     *
     * @param unit the unit shown after the value
     * @return a copy
     * @throws NullPointerException if {@code unit} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public Field withUnit(@NotNull final String unit) {
        return new Field(this.id, this.label, this.type, this.mandatory, this.readOnly, Optional.of(unit),
                this.placeholder, this.defaultValue, this.min, this.max, this.pattern, this.maxLength,
                this.includedInExport, this.preset);
    }

    /**
     * Returns this field with a placeholder.
     *
     * @param placeholder the hint shown while the value is empty
     * @return a copy
     * @throws NullPointerException if {@code placeholder} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public Field withPlaceholder(@NotNull final LocalizedText placeholder) {
        return new Field(this.id, this.label, this.type, this.mandatory, this.readOnly, this.unit,
                Optional.of(placeholder), this.defaultValue, this.min, this.max, this.pattern, this.maxLength,
                this.includedInExport, this.preset);
    }

    /**
     * Returns this field with a default value.
     *
     * @param value the value a new entry starts with, in the field's JSON form
     * @return a copy
     * @throws NullPointerException if {@code value} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public Field withDefault(@NotNull final JsonNode value) {
        return new Field(this.id, this.label, this.type, this.mandatory, this.readOnly, this.unit, this.placeholder,
                Optional.of(value), this.min, this.max, this.pattern, this.maxLength, this.includedInExport,
                this.preset);
    }

    /**
     * Returns this field with bounds for its number.
     *
     * @param min the least value
     * @param max the greatest value
     * @return a copy
     * @throws IllegalArgumentException if a bound is not finite or {@code min} is above {@code max}
     */
    @NotNull
    @Contract("_, _ -> new")
    public Field withBounds(final double min, final double max) {
        return new Field(this.id, this.label, this.type, this.mandatory, this.readOnly, this.unit, this.placeholder,
                this.defaultValue, OptionalDouble.of(min), OptionalDouble.of(max), this.pattern, this.maxLength,
                this.includedInExport, this.preset);
    }

    /**
     * Returns this field with a pattern its text must match.
     *
     * @param regex the regular expression, matched against the whole value
     * @return a copy
     * @throws NullPointerException     if {@code regex} is {@code null}
     * @throws IllegalArgumentException if the expression does not compile
     */
    @NotNull
    @Contract("_ -> new")
    public Field withPattern(@NotNull final String regex) {
        return new Field(this.id, this.label, this.type, this.mandatory, this.readOnly, this.unit, this.placeholder,
                this.defaultValue, this.min, this.max, Optional.of(regex), this.maxLength, this.includedInExport,
                this.preset);
    }

    /**
     * Returns this field with a maximum length.
     *
     * @param maxLength the most characters of a text, or items of a list or flags
     * @return a copy
     * @throws IllegalArgumentException if {@code maxLength} is below one
     */
    @NotNull
    @Contract("_ -> new")
    public Field withMaxLength(final int maxLength) {
        return new Field(this.id, this.label, this.type, this.mandatory, this.readOnly, this.unit, this.placeholder,
                this.defaultValue, this.min, this.max, this.pattern, OptionalInt.of(maxLength), this.includedInExport,
                this.preset);
    }

    /**
     * Returns this field taking the attributes of a preset where it has none of its own.
     *
     * @param preset the preset id, as the schema declares it
     * @return a copy
     * @throws NullPointerException     if {@code preset} is {@code null}
     * @throws IllegalArgumentException if the id breaks the rules
     */
    @NotNull
    @Contract("_ -> new")
    public Field withPreset(@NotNull final String preset) {
        return new Field(this.id, this.label, this.type, this.mandatory, this.readOnly, this.unit, this.placeholder,
                this.defaultValue, this.min, this.max, this.pattern, this.maxLength, this.includedInExport,
                Optional.of(preset));
    }

    /**
     * Returns this field with every attribute it lacks taken from a preset: its own attribute wins, the preset fills
     * the gaps; it is mandatory or read-only if either is, and exported only if both are.
     *
     * @param from the preset
     * @return the merged field, without a preset id
     */
    @NotNull
    @Contract("_ -> new")
    Field mergedWith(@NotNull final Field from) {
        return new Field(this.id, this.label, this.type, this.mandatory || from.mandatory,
                this.readOnly || from.readOnly, this.unit.or(from::unit), this.placeholder.or(from::placeholder),
                this.defaultValue.or(from::defaultValue), this.min.isPresent() ? this.min : from.min,
                this.max.isPresent() ? this.max : from.max, this.pattern.or(from::pattern),
                this.maxLength.isPresent() ? this.maxLength : from.maxLength,
                this.includedInExport && from.includedInExport, Optional.empty());
    }

    /**
     * Checks a field or preset id.
     *
     * @param id   the id
     * @param what what the id names, for the message
     * @throws IllegalArgumentException if the id breaks the rules
     */
    static void checkId(@NotNull final String id, @NotNull final String what) {
        if (id.isEmpty() || id.length() > MAX_ID_LENGTH || !ID.matcher(id).matches()) {
            throw new IllegalArgumentException("Invalid " + what + " \"" + id + "\": use 1 to " + MAX_ID_LENGTH
                    + " characters, a lower-case letter, then lower-case letters, digits and underscores");
        }
    }
}
