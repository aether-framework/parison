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

package de.splatgames.parison.server.platform.mcp.content;

import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A prompt as agents see it in a list; clients offer prompts as commands, such as "review untranslated strings".
 *
 * @param name        the published name, {@code <module>.<name>} for a module's prompt
 * @param title       the title people read
 * @param description what the prompt is for
 * @param arguments   its arguments, in order
 * @param moduleId    the module that declares it, or {@code null} for a core prompt
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PromptRegistry
 */
public record RegisteredPrompt(@NotNull String name,
                               @NotNull String title,
                               @NotNull String description,
                               @NotNull @Unmodifiable List<PromptArgument> arguments,
                               @Nullable String moduleId) {

    /**
     * Validates the components and copies the arguments.
     *
     * @throws NullPointerException if a component that is not nullable, or an argument, is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public RegisteredPrompt {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(description, "description");
        arguments = List.copyOf(arguments);
    }
}
