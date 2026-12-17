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

package de.splatgames.parison.map.tiled.json;

import de.splatgames.parison.map.api.form.JsonForm;
import de.splatgames.parison.map.api.form.JsonMember;
import de.splatgames.parison.map.api.form.JsonValue;
import de.splatgames.parison.map.api.form.KeptText;
import de.splatgames.parison.map.tiled.TiledException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * Reads the members of one JSON object into a typed record and writes them back, keeping what the file wrote
 * beyond the record: the order of members where it is not Qt's sorted order, the text of numbers, members the reader
 * does not know, and members Tiled writes that the file left out.
 *
 * <p>The rules are those of the XML forms: a writer lists the members Tiled writes for the record, each with whether
 * Tiled leaves it out; the same list tells the reader what the file did differently.
 *
 * <p>Readers belong to one object being read; the class is otherwise stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class JsonFields {

    /**
     * Prevents instantiation; the class only offers static methods and nested types.
     */
    private JsonFields() {
    }

    /**
     * One member as Tiled writes it for a value.
     *
     * @param name  the member's name
     * @param value the value Tiled writes
     * @param omit  whether Tiled leaves the member out
     * @author Erik Pförtner
     * @since 0.1.0
     */
    record Field(@NotNull String name, @NotNull JsonValue value, boolean omit) {
    }

    /**
     * Returns the text a value is compared by when the file left its member out.
     *
     * @param value the value
     * @return a scalar's text, or the kind and size of an object or array
     */
    @NotNull
    private static String compared(@NotNull final JsonValue value) {
        return switch (value.kind()) {
            case "object" -> "object:" + value.members().size();
            case "array" -> "array:" + value.items().size();
            default -> value.text();
        };
    }

    /**
     * Writes an object: its fields in the form's order where it gives one, kept numbers and unknown members, and
     * every other field Tiled writes in sorted order.
     *
     * @param fields  the fields Tiled writes, in any order
     * @param unknown the members the reader did not know
     * @param form    the object's form
     * @return the object
     */
    @NotNull
    static JsonValue write(@NotNull final List<Field> fields,
                           @NotNull final List<JsonMember> unknown,
                           @NotNull final Optional<JsonForm> form) {
        final Map<String, JsonValue> values = new LinkedHashMap<>();
        final Set<String> omitted = new HashSet<>();
        for (final Field field : fields) {
            JsonValue value = field.value();
            if ("number".equals(value.kind()) && form.isPresent()) {
                final String text = value.text();
                value = form.get().text(field.name()).filter(kept -> !kept.written().isEmpty())
                        .map(kept -> JsonValue.number(kept.textFor(text))).orElse(value);
            }
            values.put(field.name(), value);
            if (field.omit() || leftOut(field, form)) {
                omitted.add(field.name());
            }
        }
        for (final JsonMember member : unknown) {
            values.putIfAbsent(member.name(), member.value());
        }
        final List<JsonMember> members = new ArrayList<>();
        final Set<String> written = new HashSet<>();
        if (form.isPresent()) {
            for (final String name : form.get().order()) {
                final JsonValue value = values.get(name);
                if (value != null && written.add(name) && (!omitted.contains(name) || wroteDefault(name, value,
                        form.get()))) {
                    members.add(new JsonMember(name, value));
                }
            }
        }
        final List<String> rest = new ArrayList<>();
        for (final String name : values.keySet()) {
            if (!written.contains(name) && !omitted.contains(name)) {
                rest.add(name);
            }
        }
        rest.sort(Comparator.naturalOrder());
        for (final String name : rest) {
            members.add(new JsonMember(name, values.get(name)));
        }
        return JsonValue.object(members);
    }

    /**
     * Tells whether the file wrote a member Tiled leaves out, for the value it still has: a kept text of the member
     * whose canonical text is the member's text now says so.
     *
     * @param name  the member's name
     * @param value the member's value now
     * @param form  the object's form
     * @return {@code true} if the member is written as the file wrote it
     */
    private static boolean wroteDefault(@NotNull final String name,
                                        @NotNull final JsonValue value,
                                        @NotNull final JsonForm form) {
        return form.text(name).filter(kept -> kept.canonical().equals(compared(value))).isPresent();
    }

    /**
     * Tells whether the file left out a member Tiled writes, and its value is unchanged since.
     *
     * @param field the field
     * @param form  the object's form
     * @return {@code true} if the member stays out
     */
    private static boolean leftOut(@NotNull final Field field, @NotNull final Optional<JsonForm> form) {
        return form.isPresent() && !form.get().order().contains(field.name()) && form.get().text(field.name())
                .filter(kept -> kept.written().isEmpty() && kept.canonical().equals(compared(field.value())))
                .isPresent();
    }

    /**
     * The members of one object being read.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    static final class Reader {

        /**
         * The object's name, for messages.
         */
        @NotNull
        private final String owner;

        /**
         * The members, in the order written.
         */
        @NotNull
        private final List<JsonMember> members;

        /**
         * The names read.
         */
        @NotNull
        private final Set<String> used = new HashSet<>();

        /**
         * Starts reading an object.
         *
         * @param value the value, which must be an object
         * @param owner the object's name, for messages
         * @throws TiledException if the value is not an object or names a member twice
         */
        Reader(@NotNull final JsonValue value, @NotNull final String owner) {
            if (!"object".equals(value.kind())) {
                throw new TiledException(owner + " is not a JSON object");
            }
            this.owner = owner;
            this.members = value.members();
            final Set<String> names = new HashSet<>();
            for (final JsonMember member : this.members) {
                if (!names.add(member.name())) {
                    throw new TiledException(owner + " names the member \"" + member.name() + "\" twice");
                }
            }
        }

        /**
         * Returns a member's value and marks it read.
         *
         * @param name the member's name
         * @return the value, or {@code null} if the object has no such member
         */
        @Nullable
        JsonValue take(@NotNull final String name) {
            for (final JsonMember member : this.members) {
                if (member.name().equals(name)) {
                    this.used.add(name);
                    return member.value();
                }
            }
            return null;
        }

        /**
         * Reads a string member.
         *
         * @param name the member's name
         * @return the string, or empty if the object has no such member
         * @throws TiledException if the member is not a string
         */
        @NotNull
        Optional<String> string(@NotNull final String name) {
            final JsonValue value = this.take(name);
            if (value == null) {
                return Optional.empty();
            }
            if (!"string".equals(value.kind())) {
                throw new TiledException(this.owner + "." + name + " is not a string");
            }
            return Optional.of(value.text());
        }

        /**
         * Reads a number member.
         *
         * @param name the member's name
         * @return the number, or empty if the object has no such member
         * @throws TiledException if the member is not a finite number
         */
        @NotNull
        Optional<Double> number(@NotNull final String name) {
            final JsonValue value = this.take(name);
            if (value == null) {
                return Optional.empty();
            }
            if (!"number".equals(value.kind())) {
                throw new TiledException(this.owner + "." + name + " is not a number");
            }
            final double number = Double.parseDouble(value.text());
            if (!Double.isFinite(number)) {
                throw new TiledException(this.owner + "." + name + " is not a finite number");
            }
            return Optional.of(number);
        }

        /**
         * Reads a boolean member.
         *
         * @param name the member's name
         * @return the boolean, or empty if the object has no such member
         * @throws TiledException if the member is not a boolean
         */
        @NotNull
        Optional<Boolean> bool(@NotNull final String name) {
            final JsonValue value = this.take(name);
            if (value == null) {
                return Optional.empty();
            }
            if (!"boolean".equals(value.kind())) {
                throw new TiledException(this.owner + "." + name + " is not a boolean");
            }
            return Optional.of(Boolean.parseBoolean(value.text()));
        }

        /**
         * Reads an array member.
         *
         * @param name the member's name
         * @return the items, or empty if the object has no such member
         * @throws TiledException if the member is not an array
         */
        @NotNull
        List<JsonValue> array(@NotNull final String name) {
            final JsonValue value = this.take(name);
            if (value == null) {
                return List.of();
            }
            if (!"array".equals(value.kind())) {
                throw new TiledException(this.owner + "." + name + " is not an array");
            }
            return value.items();
        }

        /**
         * Returns the members not read.
         *
         * @return the members, in the order written
         */
        @NotNull
        List<JsonMember> unknown() {
            final List<JsonMember> unknown = new ArrayList<>();
            for (final JsonMember member : this.members) {
                if (!this.used.contains(member.name())) {
                    unknown.add(member);
                }
            }
            return unknown;
        }

        /**
         * Returns the form of the object: how the file wrote it, where that differs from how Tiled writes the record
         * read from it.
         *
         * @param fields the fields Tiled writes for the record read
         * @return the form, or empty if the file wrote the object as Tiled does
         */
        @NotNull
        Optional<JsonForm> form(@NotNull final List<Field> fields) {
            final List<String> names = new ArrayList<>();
            for (final JsonMember member : this.members) {
                names.add(member.name());
            }
            final Set<String> canonical = new HashSet<>();
            for (final Field field : fields) {
                if (!field.omit()) {
                    canonical.add(field.name());
                }
            }
            for (final JsonMember member : this.unknown()) {
                canonical.add(member.name());
            }
            final List<String> sorted = new ArrayList<>(names);
            sorted.sort(Comparator.naturalOrder());
            final boolean same = names.equals(sorted) && canonical.equals(new HashSet<>(names));
            final List<String> order = same ? List.of() : names;
            final List<KeptText> texts = new ArrayList<>();
            for (final Field field : fields) {
                final JsonValue written = this.find(field.name());
                if (written != null && "number".equals(written.kind()) && "number".equals(field.value().kind())
                        && !written.text().equals(field.value().text())) {
                    texts.add(new KeptText(field.name(), written.text(), field.value().text()));
                } else if (written != null && field.omit()) {
                    texts.add(new KeptText(field.name(), compared(written), compared(field.value())));
                } else if (written == null && !order.isEmpty() && !field.omit()) {
                    texts.add(new KeptText(field.name(), "", compared(field.value())));
                }
            }
            return JsonForm.of(order, texts);
        }

        /**
         * Finds a member's value without marking it.
         *
         * @param name the member's name
         * @return the value, or {@code null}
         */
        @Nullable
        private JsonValue find(@NotNull final String name) {
            for (final JsonMember member : this.members) {
                if (member.name().equals(name)) {
                    return member.value();
                }
            }
            return null;
        }
    }
}
