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

import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * One argument of a prompt.
 *
 * @param name        the argument's name
 * @param description what it is, for people and the model
 * @param required    whether the prompt needs it
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RegisteredPrompt
 */
public record PromptArgument(@NotNull String name, @NotNull String description, boolean required) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PromptArgument {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
    }
}
