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

package de.splatgames.parison.map.api.form;

import java.util.List;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A JSON value kept as the file wrote it: a member the reader does not know, a world pattern, the value of a
 * project type's member.
 *
 * <p>A scalar keeps its text: a number its digits as written ({@code 1.50} stays {@code 1.50}), a string its
 * unescaped characters, a boolean {@code true} or {@code false}, null the empty text. An object keeps its members in
 * the order written, an array its items.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param kind    one of {@code object}, {@code array}, {@code string}, {@code number}, {@code boolean} and
 *                {@code null}
 * @param text    the text of a scalar; empty for objects, arrays and null
 * @param members the members of an object, in the order written; empty for every other kind
 * @param items   the items of an array; empty for every other kind
 * @author Erik Pförtner
 * @since 0.1.0
 * @see JsonMember
 */
public record JsonValue(@NotNull String kind,
                        @NotNull String text,
                        @NotNull @Unmodifiable List<JsonMember> members,
                        @NotNull @Unmodifiable List<JsonValue> items) {

    /**
     * The kinds a value may have.
     */
    @NotNull
    private static final Set<String> KINDS = Set.of("object", "array", "string", "number", "boolean", "null");

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException if a component or an element of one is {@code null}
     * @throws IllegalArgumentException if the kind is unknown, or members or items are given for another kind
     */
    @SuppressWarnings("RequireJavadocComplete")
    public JsonValue {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(text, "text");
        members = List.copyOf(members);
        items = List.copyOf(items);
        if (!KINDS.contains(kind)) {
            throw new IllegalArgumentException("\"" + kind + "\" is no JSON kind; use one of " + KINDS);
        }
        if ((!members.isEmpty() && !"object".equals(kind)) || (!items.isEmpty() && !"array".equals(kind))) {
            throw new IllegalArgumentException("Only an object has members and only an array has items");
        }
    }

    /**
     * Returns a string value.
     *
     * @param text the characters
     * @return the value
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static JsonValue string(@NotNull final String text) {
        return new JsonValue("string", text, List.of(), List.of());
    }

    /**
     * Returns a number value.
     *
     * @param text the number as JSON writes it
     * @return the value
     * @throws NullPointerException if {@code text} is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static JsonValue number(@NotNull final String text) {
        return new JsonValue("number", text, List.of(), List.of());
    }

    /**
     * Returns a boolean value.
     *
     * @param value the boolean
     * @return the value
     */
    @NotNull
    @Contract("_ -> new")
    public static JsonValue bool(final boolean value) {
        return new JsonValue("boolean", Boolean.toString(value), List.of(), List.of());
    }

    /**
     * Returns an object value.
     *
     * @param members the members, in order
     * @return the value
     * @throws NullPointerException if {@code members} or one of them is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static JsonValue object(@NotNull final List<JsonMember> members) {
        return new JsonValue("object", "", members, List.of());
    }

    /**
     * Returns an array value.
     *
     * @param items the items, in order
     * @return the value
     * @throws NullPointerException if {@code items} or one of them is {@code null}
     */
    @NotNull
    @Contract("_ -> new")
    public static JsonValue array(@NotNull final List<JsonValue> items) {
        return new JsonValue("array", "", List.of(), items);
    }
}
