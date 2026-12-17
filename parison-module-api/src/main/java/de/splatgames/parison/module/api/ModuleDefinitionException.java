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

package de.splatgames.parison.module.api;

import java.io.Serial;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Reports every problem of a module declaration at once.
 *
 * <p>{@link ModuleDefinition#of(ParisonModule)} throws it when the declaration is incomplete or contradictory. The
 * message lists each problem on its own line, and {@link #problems()} returns them as a list, so a module author sees
 * everything to fix in one run.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModuleDefinition#of(ParisonModule)
 */
public final class ModuleDefinitionException extends IllegalStateException {

    /**
     * The serialization version of the exception.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * The problems in the order they were found.
     */
    @NotNull
    @SuppressWarnings("serial")
    private final List<String> problems;

    /**
     * Creates the exception for a module.
     *
     * @param module   the class of the module whose declaration failed
     * @param problems the problems in the order they were found; not empty
     * @throws NullPointerException if an argument is {@code null}
     * @throws IllegalArgumentException if {@code problems} is empty
     */
    public ModuleDefinitionException(@NotNull final Class<?> module, @NotNull final List<String> problems) {
        super(message(module, problems));
        this.problems = List.copyOf(problems);
    }

    /**
     * Returns the problems of the declaration.
     *
     * @return the problems in the order they were found, one sentence each
     */
    @NotNull
    @Unmodifiable
    public List<String> problems() {
        return this.problems;
    }

    /**
     * Builds the message: a heading naming the module, then one indented line per problem.
     *
     * @param module   the module class
     * @param problems the problems
     * @return the message
     * @throws IllegalArgumentException if {@code problems} is empty
     */
    @NotNull
    private static String message(@NotNull final Class<?> module, @NotNull final List<String> problems) {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(problems, "problems");
        if (problems.isEmpty()) {
            throw new IllegalArgumentException("problems is empty");
        }
        final StringBuilder message = new StringBuilder("The declaration of module ").append(module.getName())
                .append(" has ").append(problems.size()).append(problems.size() == 1 ? " problem:" : " problems:");
        for (final String problem : problems) {
            message.append("\n  - ").append(problem);
        }
        return message.toString();
    }
}
