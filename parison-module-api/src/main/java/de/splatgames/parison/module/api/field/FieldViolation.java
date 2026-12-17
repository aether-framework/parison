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

import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;

/**
 * One way a value breaks its field schema, as {@link FieldValues#check(FieldSchema, tools.jackson.databind.JsonNode,
 * FieldTypes)} reports it.
 *
 * <p>The code says what kind of break it is, in a form a browser and a problem list can rely on; the message says it
 * for the person, in English. The codes of the built-in types are the constants of this record; a
 * {@link CustomFieldType} adds codes of its own in the same form.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param path    where the value sits: the field id, then {@code .id} for a field inside a group and {@code [n]} for
 *                the n-th item of a list, for example {@code stats.health} or {@code tags[2]}; empty for the values
 *                as a whole
 * @param code    what kind of break it is, such as {@value #REQUIRED} or {@value #TYPE}: a lower-case letter, then
 *                lower-case letters, digits and single inner hyphens, at most {@value #MAX_CODE_LENGTH} characters
 * @param message what is wrong, for the person, in one line
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record FieldViolation(@NotNull String path, @NotNull String code, @NotNull String message) {

    /**
     * A mandatory field has no value, or blank text, or an empty list.
     */
    @NotNull
    public static final String REQUIRED = "required";

    /**
     * The value has another JSON form than the type takes: text for a number, {@code 3.5} for a whole number, an
     * object for a list, a malformed color, a file or document without its id.
     */
    @NotNull
    public static final String TYPE = "type";

    /**
     * One-line text holds a line break.
     */
    @NotNull
    public static final String ONE_LINE = "one-line";

    /**
     * Text is longer than the field's maximum length.
     */
    @NotNull
    public static final String MAX_LENGTH = "max-length";

    /**
     * Text does not match the field's pattern.
     */
    @NotNull
    public static final String PATTERN = "pattern";

    /**
     * A number is below the field's least value.
     */
    @NotNull
    public static final String MIN = "min";

    /**
     * A number is above the field's greatest value.
     */
    @NotNull
    public static final String MAX = "max";

    /**
     * A choice or a flag is not one of the type's options.
     */
    @NotNull
    public static final String OPTION = "option";

    /**
     * A flag is listed twice.
     */
    @NotNull
    public static final String REPEATED = "repeated";

    /**
     * A list or a set of flags has more items than the field's maximum length.
     */
    @NotNull
    public static final String MAX_ITEMS = "max-items";

    /**
     * An item of a list is {@code null}.
     */
    @NotNull
    public static final String EMPTY_ITEM = "empty-item";

    /**
     * The values hold a key the schema has no field for.
     */
    @NotNull
    public static final String UNKNOWN_FIELD = "unknown-field";

    /**
     * The check of a {@link CustomFieldType} failed, so its value is not known to fit.
     */
    @NotNull
    public static final String CUSTOM_FAILED = "custom-failed";

    /**
     * The most characters of a code.
     */
    public static final int MAX_CODE_LENGTH = 48;

    /**
     * The form of a code.
     */
    @NotNull
    private static final Pattern CODE = Pattern.compile("[a-z](?:-?[a-z0-9])*");

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if the code breaks its form
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FieldViolation {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(code, "code");
        Objects.requireNonNull(message, "message");
        if (code.length() > MAX_CODE_LENGTH || !CODE.matcher(code).matches()) {
            throw new IllegalArgumentException("Invalid violation code \"" + code + "\": use a lower-case letter, "
                    + "then lower-case letters, digits and single inner hyphens, at most " + MAX_CODE_LENGTH
                    + " characters");
        }
    }

    /**
     * Returns this violation moved below a path, as the check does with what a {@link CustomFieldType} reports
     * about its own value.
     *
     * @param prefix the path of the value this violation's path is relative to; empty for the values as a whole
     * @return the violation at {@code prefix} followed by this path
     * @throws NullPointerException if {@code prefix} is {@code null}
     */
    @NotNull
    public FieldViolation below(@NotNull final String prefix) {
        Objects.requireNonNull(prefix, "prefix");
        if (prefix.isEmpty()) {
            return this;
        }
        final String at = this.path.isEmpty() ? prefix
                : this.path.startsWith("[") ? prefix + this.path : prefix + "." + this.path;
        return new FieldViolation(at, this.code, this.message);
    }
}
