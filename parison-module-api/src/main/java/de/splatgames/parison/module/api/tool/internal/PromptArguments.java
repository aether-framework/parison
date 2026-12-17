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

import de.splatgames.parison.module.api.tool.ToolField;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.RecordComponent;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeSet;
import org.jetbrains.annotations.ApiStatus;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Describes the arguments of a prompt and turns the text a client sends into the prompt's argument record, the same
 * way for the server and the module test kit.
 *
 * <p>Clients fill prompt arguments as text. A {@link String} component is a required argument, an
 * {@code Optional<String>} component an optional one; a declaration check has made sure there are no others. A
 * required argument must be given and not blank; an optional one that is absent or blank is empty. An argument the
 * record does not have, or one longer than {@value #MAX_LENGTH} characters, is refused, so a client learns about a
 * typo instead of having it ignored.
 *
 * <p>The class is internal to Parison and not for modules. It is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@ApiStatus.Internal
public final class PromptArguments {

    /**
     * The most characters of one argument.
     */
    public static final int MAX_LENGTH = 10_000;

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private PromptArguments() {
    }

    /**
     * Describes the arguments of a prompt, in the order of the record's components.
     *
     * @param type the argument record
     * @return the arguments
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Unmodifiable
    public static List<Argument> describe(@NotNull final Class<? extends Record> type) {
        Objects.requireNonNull(type, "type");
        final List<Argument> arguments = new ArrayList<>();
        for (final RecordComponent component : type.getRecordComponents()) {
            final ToolField field = component.getAnnotation(ToolField.class);
            arguments.add(new Argument(component.getName(), field == null ? "" : field.value(),
                    !optional(component)));
        }
        return List.copyOf(arguments);
    }

    /**
     * Turns the arguments a client sent into the argument record.
     *
     * @param <A>       the argument record
     * @param type      the argument record's class, whose components are {@code String} or {@code Optional<String>}
     * @param arguments the arguments by name, as the client sent them
     * @return the record
     * @throws NullPointerException     if an argument, a name or a value is {@code null}
     * @throws IllegalArgumentException if a required argument is missing or blank, an argument is unknown or too long,
     *                                  or the record's constructor refuses the values; the message says which, for the
     *                                  person who filled them in
     */
    @NotNull
    public static <A extends Record> A decode(@NotNull final Class<A> type,
                                              @NotNull final Map<String, String> arguments) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(arguments, "arguments");
        final RecordComponent[] components = type.getRecordComponents();
        final TreeSet<String> known = new TreeSet<>();
        for (final RecordComponent component : components) {
            known.add(component.getName());
        }
        for (final Map.Entry<String, String> argument : arguments.entrySet()) {
            final String name = Objects.requireNonNull(argument.getKey(), "name");
            Objects.requireNonNull(argument.getValue(), "value");
            if (!known.contains(name)) {
                throw new IllegalArgumentException("The prompt has no argument \"" + name + "\"; its arguments are "
                        + known);
            }
            if (argument.getValue().length() > MAX_LENGTH) {
                throw new IllegalArgumentException("The argument " + name + " has " + argument.getValue().length()
                        + " characters; the most are " + MAX_LENGTH);
            }
        }
        final Object[] values = new Object[components.length];
        final Class<?>[] types = new Class<?>[components.length];
        for (int index = 0; index < components.length; index++) {
            final RecordComponent component = components[index];
            final String value = arguments.get(component.getName());
            final boolean given = value != null && !value.isBlank();
            types[index] = component.getType();
            if (optional(component)) {
                values[index] = given ? Optional.of(value) : Optional.empty();
            } else if (given) {
                values[index] = value;
            } else {
                throw new IllegalArgumentException("The argument " + component.getName() + " is required"
                        + described(component));
            }
        }
        try {
            final Constructor<A> constructor = type.getDeclaredConstructor(types);
            constructor.setAccessible(true);
            return constructor.newInstance(values);
        } catch (final InvocationTargetException exception) {
            final Throwable cause = exception.getCause();
            throw new IllegalArgumentException("The arguments are not accepted: "
                    + (cause == null || cause.getMessage() == null ? String.valueOf(cause) : cause.getMessage()),
                    cause);
        } catch (final ReflectiveOperationException | RuntimeException exception) {
            throw new IllegalStateException("The argument record " + type.getName() + " cannot be created: "
                    + exception, exception);
        }
    }

    /**
     * Tells whether a component is an optional argument.
     *
     * @param component the component
     * @return {@code true} for {@code Optional<String>}
     */
    private static boolean optional(@NotNull final RecordComponent component) {
        return component.getGenericType() instanceof final ParameterizedType parameterized
                && parameterized.getRawType() == Optional.class;
    }

    /**
     * Returns the description of a component for a message.
     *
     * @param component the component
     * @return {@code : <description>}, or an empty text if it has none
     */
    @NotNull
    private static String described(@NotNull final RecordComponent component) {
        final ToolField field = component.getAnnotation(ToolField.class);
        return field == null || field.value().isBlank() ? "" : ": " + field.value();
    }

    /**
     * One argument of a prompt, as a client lists it.
     *
     * @param name        the argument's name, the record component's
     * @param description what the argument is, from its {@link ToolField}
     * @param required    whether the prompt needs it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Argument(@NotNull String name, @NotNull String description, boolean required) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Argument {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(description, "description");
        }
    }
}
