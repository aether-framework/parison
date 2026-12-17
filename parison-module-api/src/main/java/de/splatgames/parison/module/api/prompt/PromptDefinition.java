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

import java.util.Map;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A checked prompt declaration, as the server reads it from a module's definition.
 *
 * <p>Instances are immutable and thread-safe as far as the functions are.
 *
 * @param <A>         the argument record
 * @param ref         the prompt
 * @param title       the name people see
 * @param description what the prompt asks the model to do
 * @param completers  the completers by argument name
 * @param provider    renders the prompt
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PromptSpec
 */
public record PromptDefinition<A extends Record>(@NotNull PromptRef<A> ref,
                                                 @NotNull String title,
                                                 @NotNull String description,
                                                 @NotNull @Unmodifiable Map<String, ArgumentCompleter> completers,
                                                 @NotNull PromptProvider<A> provider) {

    /**
     * Validates the components and copies the completers.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PromptDefinition {
        Objects.requireNonNull(ref, "ref");
        Objects.requireNonNull(title, "title");
        Objects.requireNonNull(description, "description");
        completers = Map.copyOf(completers);
        Objects.requireNonNull(provider, "provider");
    }
}
