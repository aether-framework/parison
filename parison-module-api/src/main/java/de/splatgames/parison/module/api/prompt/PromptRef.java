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
package de.splatgames.parison.module.api.prompt;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.ModuleSpec;
import de.splatgames.parison.module.api.tool.ToolField;
import de.splatgames.parison.module.api.tool.ToolRef;
import java.util.Objects;
import java.util.regex.Pattern;
import org.jetbrains.annotations.Contract;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Range;

/**
 * The name and the typed arguments of a prompt a module offers to agents: a ready-made request a person picks in their
 * client, such as "review untranslated strings", which the client sends to its model.
 *
 * <p>The module declares the prompt with {@link ModuleSpec#prompt(PromptRef, PromptProvider)}:
 * {@snippet lang=java id=declarePromptRef :
 * public static final PromptRef<ReviewArguments> REVIEW =
 *         PromptRef.of(GlossaryModule.ID, "review_terms", 1, ReviewArguments.class);
 * }
 *
 * <h2>Arguments</h2>
 * Clients fill a prompt's arguments as text, so every component of the argument record is a {@link String}, required,
 * or an {@code Optional<String>}, optional, and carries a {@link ToolField} description. The name follows the rules of
 * a {@link ToolRef tool's name}; agents see {@code <module>.<name>}.
 *
 * <p>Instances are immutable and thread-safe; two references are equal when module, name, version and argument record
 * are equal.
 *
 * @param <A>       the argument record
 * @param module    the module that offers the prompt
 * @param name      the prompt's name within the module
 * @param version   the version of the arguments, at least 1
 * @param arguments the argument record
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PromptProvider
 */
public record PromptRef<A extends Record>(@NotNull ModuleId module,
                                          @NotNull String name,
                                          int version,
                                          @NotNull Class<A> arguments) {

    /**
     * The form of a prompt's name, that of a tool's name.
     */
    @NotNull
    private static final Pattern NAME = Pattern.compile("[a-z][a-z0-9_]{0," + (ToolRef.MAX_NAME_LENGTH - 1) + "}");

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component is {@code null}
     * @throws IllegalArgumentException if {@code name} breaks the rules of a tool's name, {@code <module>.<name>} is
     *                                  longer than {@value ToolRef#MAX_ID_LENGTH} characters, or {@code version} is
     *                                  less than 1
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PromptRef {
        Objects.requireNonNull(module, "module");
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(arguments, "arguments");
        if (!NAME.matcher(name).matches() || module.value().length() + 1 + name.length() > ToolRef.MAX_ID_LENGTH) {
            throw new IllegalArgumentException("Invalid prompt name \"" + name + "\": use 1 to "
                    + ToolRef.MAX_NAME_LENGTH + " lower-case letters a-z, digits and underscores, starting with a "
                    + "letter, at most " + ToolRef.MAX_ID_LENGTH + " characters together with the module id");
        }
        if (version < 1) {
            throw new IllegalArgumentException("The version of prompt " + name + " is " + version
                    + "; versions start at 1");
        }
    }

    /**
     * Returns the reference of a module's prompt.
     *
     * @param <A>       the argument record
     * @param module    the module that offers the prompt
     * @param name      the prompt's name within the module, for example {@code review_strings}
     * @param version   the version of the arguments, at least 1
     * @param arguments the argument record
     * @return the reference
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if {@code name} or {@code version} breaks the rules
     */
    @NotNull
    @Contract("_, _, _, _ -> new")
    public static <A extends Record> PromptRef<A> of(@NotNull final ModuleId module,
                                                     @NotNull final String name,
                                                     @Range(from = 1, to = Integer.MAX_VALUE) final int version,
                                                     @NotNull final Class<A> arguments) {
        return new PromptRef<>(module, name, version, arguments);
    }

    /**
     * Returns the id agents see.
     *
     * @return {@code <module>.<name>}
     */
    @NotNull
    public String id() {
        return this.module.value() + "." + this.name;
    }
}
