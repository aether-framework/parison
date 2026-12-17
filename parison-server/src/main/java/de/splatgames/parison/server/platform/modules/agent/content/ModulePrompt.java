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
package de.splatgames.parison.server.platform.modules.agent.content;

import de.splatgames.parison.module.api.prompt.PromptDefinition;
import de.splatgames.parison.module.api.tool.internal.PromptArguments;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A prompt a module offers, as a client lists it.
 *
 * @param name        the published name, {@code <module>.<name>}
 * @param title       the title people read
 * @param description what the prompt asks the model to do
 * @param arguments   its arguments, in the order of the argument record
 * @param moduleId    the module that offers it
 * @param definition  the module's checked declaration
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ModulePrompts
 */
public record ModulePrompt(@NotNull String name,
                           @NotNull String title,
                           @NotNull String description,
                           @NotNull @Unmodifiable List<PromptArguments.Argument> arguments,
                           @NotNull String moduleId,
                           @NotNull PromptDefinition<?> definition) {

    /**
     * Validates the components and copies the arguments.
     *
     * @throws NullPointerException if a component or an argument is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ModulePrompt {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(description, "description");
        arguments = List.copyOf(arguments);
        Objects.requireNonNull(moduleId, "moduleId");
        Objects.requireNonNull(definition, "definition");
    }

    /**
     * Returns the prompt of a checked declaration.
     *
     * @param definition the declaration
     * @return the prompt
     * @throws NullPointerException if {@code definition} is {@code null}
     */
    @NotNull
    public static ModulePrompt of(@NotNull final PromptDefinition<?> definition) {
        Objects.requireNonNull(definition, "definition");
        return new ModulePrompt(definition.ref().id(), definition.title(), definition.description(),
                PromptArguments.describe(definition.ref().arguments()), definition.ref().module().value(),
                definition);
    }
}
