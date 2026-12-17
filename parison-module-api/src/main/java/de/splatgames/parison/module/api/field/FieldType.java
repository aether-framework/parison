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

import de.splatgames.parison.module.api.document.DocumentType;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The type of a field's value: what a person enters and what the value looks like as JSON.
 *
 * <p>Simple types are constants ({@link #TEXT}, {@link #INT}, {@link #COLOR}, ...); the others are made with a factory
 * that takes what they need ({@link #choice(String...)}, {@link #listOf(FieldType)}, {@link #group(Field...)},
 * {@link #reference(DocumentType...)}, {@link #custom(String)}). The JSON form of each value is listed with its
 * {@link Kind}.
 *
 * <p>Instances are immutable and thread-safe. Two types are equal when all their components are.
 *
 * @param kind           what kind of value the field holds
 * @param options        the allowed values of a {@link Kind#CHOICE} or {@link Kind#FLAGS} type, in the order they are
 *                       offered; empty for every other kind
 * @param item           the type of each item of a {@link Kind#LIST}; empty for every other kind
 * @param fields         the fields of a {@link Kind#GROUP}, in the order they are shown; empty for every other kind
 * @param documentTypes  the ids of the document types a {@link Kind#REFERENCE} may point at, such as
 *                       {@code core.npc:character}; empty for every other kind
 * @param custom         the id of a {@link Kind#CUSTOM} type, {@code <module>/<name>}; empty for every other kind
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Field
 */
public record FieldType(@NotNull Kind kind,
                        @NotNull @Unmodifiable List<String> options,
                        @NotNull Optional<FieldType> item,
                        @NotNull @Unmodifiable List<Field> fields,
                        @NotNull @Unmodifiable List<String> documentTypes,
                        @NotNull Optional<String> custom) {

    /**
     * One line of text: a JSON string without line breaks.
     */
    @NotNull
    public static final FieldType TEXT = simple(Kind.TEXT);

    /**
     * Text over several lines: a JSON string.
     */
    @NotNull
    public static final FieldType MULTILINE = simple(Kind.MULTILINE);

    /**
     * A whole number: a JSON integer that fits a {@code long}; {@code 3.0} is not one.
     */
    @NotNull
    public static final FieldType INT = simple(Kind.INT);

    /**
     * A number: any finite JSON number.
     */
    @NotNull
    public static final FieldType FLOAT = simple(Kind.FLOAT);

    /**
     * Yes or no: a JSON boolean.
     */
    @NotNull
    public static final FieldType BOOL = simple(Kind.BOOL);

    /**
     * A color: a JSON string {@code #rrggbb} or {@code #rrggbbaa} in hexadecimal digits.
     */
    @NotNull
    public static final FieldType COLOR = simple(Kind.COLOR);

    /**
     * A file of the project's tree: the JSON form of an {@link de.splatgames.parison.module.api.reference.AssetRef}.
     */
    @NotNull
    public static final FieldType FILE = simple(Kind.FILE);

    /**
     * The most characters of an option and of a custom type id.
     */
    public static final int MAX_NAME_LENGTH = 64;

    /**
     * The most options of a choice or flags type.
     */
    public static final int MAX_OPTIONS = 256;

    /**
     * The form of a custom type id: a module id, a slash and a name.
     */
    @NotNull
    private static final Pattern CUSTOM = Pattern.compile("[a-z][a-z0-9._-]*/[a-z](?:-?[a-z0-9])*");

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if a component is set that the kind does not use, or one the kind needs is
     *                                  missing or malformed
     */
    @SuppressWarnings("RequireJavadocComplete")
    public FieldType {
        Objects.requireNonNull(kind, "kind");
        options = List.copyOf(options);
        Objects.requireNonNull(item, "item");
        fields = List.copyOf(fields);
        documentTypes = List.copyOf(documentTypes);
        Objects.requireNonNull(custom, "custom");
        final boolean choice = kind == Kind.CHOICE || kind == Kind.FLAGS;
        require(choice == !options.isEmpty(), kind, "options", choice);
        require(kind == Kind.LIST == item.isPresent(), kind, "an item type", kind == Kind.LIST);
        require(kind == Kind.GROUP == !fields.isEmpty(), kind, "fields", kind == Kind.GROUP);
        require(kind == Kind.REFERENCE == !documentTypes.isEmpty(), kind, "document types",
                kind == Kind.REFERENCE);
        require(kind == Kind.CUSTOM == custom.isPresent(), kind, "a custom type id", kind == Kind.CUSTOM);
        if (options.size() > MAX_OPTIONS) {
            throw new IllegalArgumentException("A " + kind + " type has " + options.size() + " options; the maximum "
                    + "is " + MAX_OPTIONS);
        }
        distinct(options, "option");
        distinct(documentTypes, "document type");
        for (final String option : options) {
            if (option.isBlank() || option.length() > MAX_NAME_LENGTH) {
                throw new IllegalArgumentException("The option \"" + option + "\" is blank or longer than "
                        + MAX_NAME_LENGTH + " characters");
            }
        }
        final Set<String> ids = new HashSet<>();
        for (final Field field : fields) {
            if (!ids.add(field.id())) {
                throw new IllegalArgumentException("The group has two fields with the id " + field.id());
            }
        }
        custom.ifPresent(id -> {
            if (id.length() > MAX_NAME_LENGTH || !CUSTOM.matcher(id).matches()) {
                throw new IllegalArgumentException("Invalid custom type id \"" + id + "\": use the module id, a "
                        + "slash and a name, for example core.world/condition");
            }
        });
    }

    /**
     * Returns a choice of one of several options: a JSON string that is one of them.
     *
     * @param options the options, in the order they are offered; each once
     * @return the type
     * @throws NullPointerException     if {@code options} or an option is {@code null}
     * @throws IllegalArgumentException if there is no option, an option repeats, is blank or too long
     */
    @NotNull
    @Contract("_ -> new")
    public static FieldType choice(@NotNull final String... options) {
        return new FieldType(Kind.CHOICE, List.of(options), Optional.empty(), List.of(), List.of(), Optional.empty());
    }

    /**
     * Returns a set of flags: a JSON array of distinct strings, each one of the options.
     *
     * @param options the options, in the order they are offered; each once
     * @return the type
     * @throws NullPointerException     if {@code options} or an option is {@code null}
     * @throws IllegalArgumentException if there is no option, an option repeats, is blank or too long
     */
    @NotNull
    @Contract("_ -> new")
    public static FieldType flags(@NotNull final String... options) {
        return new FieldType(Kind.FLAGS, List.of(options), Optional.empty(), List.of(), List.of(), Optional.empty());
    }

    /**
     * Returns a list: a JSON array whose items each have the given type.
     *
     * @param item the type of every item
     * @return the type
     * @throws NullPointerException if {@code item} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static FieldType listOf(@NotNull final FieldType item) {
        return new FieldType(Kind.LIST, List.of(), Optional.of(item), List.of(), List.of(), Optional.empty());
    }

    /**
     * Returns a group of fields shown together: a JSON object keyed by the fields' ids, checked like a schema.
     *
     * @param fields the fields, in the order they are shown; each id once
     * @return the type
     * @throws NullPointerException     if {@code fields} or a field is {@code null}
     * @throws IllegalArgumentException if there is no field or an id repeats
     */
    @NotNull
    @Contract("_ -> new")
    public static FieldType group(@NotNull final Field... fields) {
        return new FieldType(Kind.GROUP, List.of(), Optional.empty(), List.of(fields), List.of(), Optional.empty());
    }

    /**
     * Returns a reference to a document of one of the given types: the JSON form of a
     * {@link de.splatgames.parison.module.api.reference.DocumentRef}, {@code {"document": "<id>"}}. The schema checks
     * the form; that the document exists and has an allowed type is checked by the core with every other reference.
     *
     * @param types the document types the reference may point at; each once
     * @return the type
     * @throws NullPointerException     if {@code types} or a type is {@code null}
     * @throws IllegalArgumentException if there is no type or a type repeats
     */
    @NotNull
    @Contract("_ -> new")
    public static FieldType reference(@NotNull final DocumentType<?>... types) {
        return new FieldType(Kind.REFERENCE, List.of(), Optional.empty(), List.of(),
                Arrays.stream(Objects.requireNonNull(types, "types")).map(DocumentType::id).toList(),
                Optional.empty());
    }

    /**
     * Returns a type another module defines, such as the world module's condition: the module decides what a value
     * looks like and checks it; {@link FieldSchema#check(tools.jackson.databind.JsonNode)} accepts any non-null value.
     *
     * @param id the type's id, the module id, a slash and a name, for example {@code core.world/condition}
     * @return the type
     * @throws NullPointerException     if {@code id} is {@code null}
     * @throws IllegalArgumentException if the id breaks the rules
     */
    @NotNull
    @Contract("_ -> new")
    public static FieldType custom(@NotNull final String id) {
        return new FieldType(Kind.CUSTOM, List.of(), Optional.empty(), List.of(), List.of(),
                Optional.of(Objects.requireNonNull(id, "id")));
    }

    /**
     * Returns a type without parameters.
     *
     * @param kind the kind
     * @return the type
     */
    @NotNull
    private static FieldType simple(@NotNull final Kind kind) {
        return new FieldType(kind, List.of(), Optional.empty(), List.of(), List.of(), Optional.empty());
    }

    /**
     * Fails if a component is set without being used or missing while needed.
     *
     * @param consistent whether presence and need agree
     * @param kind       the kind
     * @param what       the component
     * @param needed     whether the kind needs it
     * @throws IllegalArgumentException if {@code consistent} is {@code false}
     */
    private static void require(final boolean consistent,
                                @NotNull final Kind kind,
                                @NotNull final String what,
                                final boolean needed) {
        if (!consistent) {
            throw new IllegalArgumentException(needed ? "A " + kind + " type needs " + what
                    : "A " + kind + " type has no " + what);
        }
    }

    /**
     * Fails if a list repeats a value.
     *
     * @param values the values
     * @param what   what a value is
     * @throws IllegalArgumentException if a value repeats
     */
    private static void distinct(@NotNull final List<String> values, @NotNull final String what) {
        final Set<String> seen = new HashSet<>();
        for (final String value : values) {
            if (!seen.add(value)) {
                throw new IllegalArgumentException("The " + what + " \"" + value + "\" is listed twice");
            }
        }
    }

    /**
     * What kind of value a field holds.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Kind {

        /**
         * One line of text, see {@link FieldType#TEXT}.
         */
        TEXT,

        /**
         * Text over several lines, see {@link FieldType#MULTILINE}.
         */
        MULTILINE,

        /**
         * A whole number, see {@link FieldType#INT}.
         */
        INT,

        /**
         * A number, see {@link FieldType#FLOAT}.
         */
        FLOAT,

        /**
         * Yes or no, see {@link FieldType#BOOL}.
         */
        BOOL,

        /**
         * A color, see {@link FieldType#COLOR}.
         */
        COLOR,

        /**
         * One of several options, see {@link FieldType#choice(String...)}.
         */
        CHOICE,

        /**
         * Any of several options, see {@link FieldType#flags(String...)}.
         */
        FLAGS,

        /**
         * A list of values of one type, see {@link FieldType#listOf(FieldType)}.
         */
        LIST,

        /**
         * Fields shown together, see {@link FieldType#group(Field...)}.
         */
        GROUP,

        /**
         * A file of the project's tree, see {@link FieldType#FILE}.
         */
        FILE,

        /**
         * A reference to a document of allowed types, see {@link FieldType#reference(DocumentType...)}.
         */
        REFERENCE,

        /**
         * A type another module defines, see {@link FieldType#custom(String)}.
         */
        CUSTOM
    }
}
