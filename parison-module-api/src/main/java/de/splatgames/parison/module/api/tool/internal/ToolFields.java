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

package de.splatgames.parison.module.api.tool.internal;

import de.splatgames.parison.module.api.data.RecordCodecs;
import de.splatgames.parison.module.api.data.RecordSchemas;
import de.splatgames.parison.module.api.tool.ToolField;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.lang.reflect.Type;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;

/**
 * Checks that every component of a tool's input or a prompt's arguments carries a {@link ToolField} description.
 *
 * <p>The walk enters every record a component holds: directly, as the element of a {@link List}, the value of a
 * {@link java.util.Map} or the content of an {@link Optional}, the type arguments the module API's record codecs
 * accept. Each record is checked once, so a record that contains itself ends the walk. A problem names the component
 * by its path from the top record, such as {@code SetTerms.items[].term}.
 *
 * <p>The class is internal to Parison and not for modules. It is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class ToolFields {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private ToolFields() {
    }

    /**
     * Reports a record that cannot be described to agents or sent as JSON: one whose codec or JSON Schema cannot be
     * derived, because a component has an unsupported type, a bound that cannot apply, an example that does not fit,
     * or the record is not public.
     *
     * @param type     the top record
     * @param what     what the record is, for example {@code the input of tool acme.terms_change}
     * @param problems receives the problem, if any
     */
    public static void checkDerivable(@NotNull final Class<? extends Record> type,
                                      @NotNull final String what,
                                      @NotNull final List<String> problems) {
        try {
            RecordCodecs.exact(type);
            RecordSchemas.derive(type);
        } catch (final IllegalArgumentException exception) {
            problems.add("The record " + type.getSimpleName() + " of " + what + " cannot be sent as JSON: "
                    + exception.getMessage());
        }
    }

    /**
     * Reports every component of a record, and of the records it holds, without a description.
     *
     * @param type     the top record
     * @param what     what the record is, for example {@code the input of tool acme.terms_change}
     * @param problems receives one problem per undescribed component
     */
    public static void checkDescribed(@NotNull final Class<? extends Record> type,
                                      @NotNull final String what,
                                      @NotNull final List<String> problems) {
        walk(type, type.getSimpleName(), what, new HashSet<>(), problems);
    }

    /**
     * Reports every component of a prompt's argument record that is no {@link String} or {@code Optional<String>}, or
     * has no description.
     *
     * @param type     the argument record
     * @param what     what the record is, for example {@code the arguments of prompt acme.review}
     * @param problems receives the problems
     */
    public static void checkArguments(@NotNull final Class<? extends Record> type,
                                      @NotNull final String what,
                                      @NotNull final List<String> problems) {
        for (final RecordComponent component : type.getRecordComponents()) {
            final Type generic = component.getGenericType();
            final boolean text = generic == String.class
                    || (generic instanceof final ParameterizedType parameterized
                    && parameterized.getRawType() == Optional.class
                    && parameterized.getActualTypeArguments()[0] == String.class);
            if (!text) {
                problems.add("The component " + type.getSimpleName() + "." + component.getName() + " of " + what
                        + " has the type " + generic.getTypeName() + "; clients fill prompt arguments as text, so use "
                        + "String for a required argument and Optional<String> for an optional one");
            }
        }
        checkDescribed(type, what, problems);
    }

    /**
     * Checks one record and the records its components hold.
     *
     * @param type     the record
     * @param path     the path of the record from the top record
     * @param what     what the top record is
     * @param seen     the records checked so far
     * @param problems receives the problems
     */
    private static void walk(@NotNull final Class<?> type,
                             @NotNull final String path,
                             @NotNull final String what,
                             @NotNull final Set<Class<?>> seen,
                             @NotNull final List<String> problems) {
        if (!type.isRecord() || !seen.add(type)) {
            return;
        }
        for (final RecordComponent component : type.getRecordComponents()) {
            final String at = path + "." + component.getName();
            final ToolField field = component.getAnnotation(ToolField.class);
            if (field == null) {
                problems.add("The component " + at + " of " + what + " has no description; an agent knows a field "
                        + "only from it, so annotate it with @ToolField(\"what the value is and where it comes "
                        + "from\")");
            } else if (field.value().isBlank()) {
                problems.add("The description of " + at + " of " + what + " is blank");
            }
            enter(component.getGenericType(), at, what, seen, problems);
        }
    }

    /**
     * Walks into the records a component type holds.
     *
     * @param type     the component's type
     * @param path     the component's path
     * @param what     what the top record is
     * @param seen     the records checked so far
     * @param problems receives the problems
     */
    private static void enter(@NotNull final Type type,
                              @NotNull final String path,
                              @NotNull final String what,
                              @NotNull final Set<Class<?>> seen,
                              @NotNull final List<String> problems) {
        if (type instanceof final Class<?> plain) {
            walk(plain, path, what, seen, problems);
        } else if (type instanceof final ParameterizedType parameterized) {
            final Type[] arguments = parameterized.getActualTypeArguments();
            final Type inner = arguments[arguments.length - 1];
            final String suffix = parameterized.getRawType() == List.class ? "[]"
                    : parameterized.getRawType() == Optional.class ? "" : "{}";
            enter(inner, path + suffix, what, seen, problems);
        }
    }
}
