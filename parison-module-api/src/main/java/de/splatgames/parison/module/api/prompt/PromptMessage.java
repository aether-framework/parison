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

import de.splatgames.parison.module.api.resource.ResourceUri;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * One message of a rendered prompt: a text or an attached resource, said by the person or by the model.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param role     who says the message
 * @param text     the text, or {@code null} for an attached resource
 * @param resource the attached resource, or {@code null} for a text
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PromptMessages
 */
public record PromptMessage(@NotNull Role role, @Nullable String text, @Nullable ResourceUri resource) {

    /**
     * Checks that the message is a text or a resource, not both.
     *
     * @throws NullPointerException     if {@code role} is {@code null}
     * @throws IllegalArgumentException if both or neither of {@code text} and {@code resource} are given
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PromptMessage {
        Objects.requireNonNull(role, "role");
        if ((text == null) == (resource == null)) {
            throw new IllegalArgumentException("A prompt message is a text or a resource, not both and not neither");
        }
    }

    /**
     * Who says a message.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Role {

        /**
         * The person who picked the prompt.
         */
        USER,

        /**
         * The model, as an example of how it answers.
         */
        ASSISTANT
    }
}
