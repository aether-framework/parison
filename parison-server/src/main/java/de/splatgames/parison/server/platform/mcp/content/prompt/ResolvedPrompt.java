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

package de.splatgames.parison.server.platform.mcp.content.prompt;

import de.splatgames.parison.server.platform.mcp.content.ResourceRead;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * A prompt rendered for an agent with every resource it attaches already read, under the same check as any read.
 *
 * @param name        the prompt's published name
 * @param description what the rendered prompt does
 * @param messages    the messages, in order
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HostPromptRegistry#resolve
 */
public record ResolvedPrompt(@NotNull String name,
                             @NotNull String description,
                             @NotNull @Unmodifiable List<Message> messages) {

    /**
     * Validates the components and copies the messages.
     *
     * @throws NullPointerException if a component or a message is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public ResolvedPrompt {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        messages = List.copyOf(messages);
    }

    /**
     * One message: text, or a resource with its content.
     *
     * @param assistant {@code true} for a message of the assistant, {@code false} for one of the user
     * @param text      the text, or {@code null} for a resource
     * @param resource  the resource as read, or {@code null} for text
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Message(boolean assistant, @Nullable String text, @Nullable ResourceRead resource) {

        /**
         * Validates that the message holds text or a resource.
         *
         * @throws IllegalArgumentException if it holds both or neither
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Message {
            if ((text == null) == (resource == null)) {
                throw new IllegalArgumentException("A message holds text or a resource");
            }
        }
    }
}
