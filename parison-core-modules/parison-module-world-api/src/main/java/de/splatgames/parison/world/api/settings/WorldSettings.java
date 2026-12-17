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

package de.splatgames.parison.world.api.settings;

import de.splatgames.parison.world.api.calendar.Calendar;
import de.splatgames.parison.world.api.declaration.FlagDeclaration;
import de.splatgames.parison.world.api.declaration.VariableDeclaration;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The world settings of a project, the content of its {@code core.world:world} document: the game calendar and the
 * flags and variables of the game, declared once and referred to by id everywhere else.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param calendar  the game calendar
 * @param flags     the flags, in the order they are shown; distinct ids and keys
 * @param variables the variables, in the order they are shown; distinct ids and keys, also among the flags
 * @param bindings  how maps' variant dimensions follow the situation; distinct dimensions
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record WorldSettings(@NotNull Calendar calendar,
                            @NotNull @Unmodifiable List<FlagDeclaration> flags,
                            @NotNull @Unmodifiable List<VariableDeclaration> variables,
                            @NotNull @Unmodifiable List<VariantBinding> bindings) {

    /**
     * The settings of a new project: the plain calendar, no flags, no variables.
     */
    @NotNull
    public static final WorldSettings EMPTY = new WorldSettings(Calendar.PLAIN, List.of(), List.of(), List.of());

    /**
     * Validates and copies the components.
     *
     * @throws NullPointerException     if a component or an element is {@code null}
     * @throws IllegalArgumentException if two declarations share an id or a key, or two bindings a dimension
     */
    @SuppressWarnings("RequireJavadocComplete")
    public WorldSettings {
        Objects.requireNonNull(calendar, "calendar");
        flags = List.copyOf(flags);
        variables = List.copyOf(variables);
        bindings = List.copyOf(bindings);
        final Set<String> dimensions = new HashSet<>();
        for (final VariantBinding binding : bindings) {
            requireNew(dimensions, binding.dimension(), "dimension");
        }
        final Set<String> ids = new HashSet<>();
        final Set<String> keys = new HashSet<>();
        for (final FlagDeclaration flag : flags) {
            requireNew(ids, flag.id(), "id");
            requireNew(keys, flag.key(), "key");
        }
        for (final VariableDeclaration variable : variables) {
            requireNew(ids, variable.id(), "id");
            requireNew(keys, variable.key(), "key");
        }
    }

    /**
     * Creates settings whose maps follow no part of the situation.
     *
     * @param calendar  the game calendar
     * @param flags     the flags
     * @param variables the variables
     * @throws NullPointerException     if an argument or an element is {@code null}
     * @throws IllegalArgumentException if two declarations share an id or a key
     */
    public WorldSettings(@NotNull final Calendar calendar,
                         @NotNull final List<FlagDeclaration> flags,
                         @NotNull final List<VariableDeclaration> variables) {
        this(calendar, flags, variables, List.of());
    }

    /**
     * Returns a declared flag.
     *
     * @param id the flag's stable id
     * @return the flag, or empty
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<FlagDeclaration> flag(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.flags.stream().filter(flag -> flag.id().equals(id)).findFirst();
    }

    /**
     * Returns a declared variable.
     *
     * @param id the variable's stable id
     * @return the variable, or empty
     * @throws NullPointerException if {@code id} is {@code null}
     */
    @NotNull
    public Optional<VariableDeclaration> variable(@NotNull final String id) {
        Objects.requireNonNull(id, "id");
        return this.variables.stream().filter(variable -> variable.id().equals(id)).findFirst();
    }

    /**
     * Adds a value to the ones seen, rejecting a repeat.
     *
     * @param seen  the values seen
     * @param value the value
     * @param what  what the value is, for the message
     * @throws IllegalArgumentException if the value was seen
     */
    private static void requireNew(@NotNull final Set<String> seen, @NotNull final String value,
                                   @NotNull final String what) {
        if (!seen.add(value)) {
            throw new IllegalArgumentException("Two declarations have the " + what + " " + value);
        }
    }
}
