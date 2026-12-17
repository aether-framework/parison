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
package de.splatgames.parison.module.api.tool;

import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Ends a tool call with a message for the agent: the input names something the tool cannot work on.
 *
 * <p>The message is the whole answer the agent receives, as an error result it can act on; write it so the agent knows
 * what to change, for example {@code There is no table with the id 019a; strings_read lists the tables}. The call
 * applies no edit. The message never contains anything the caller may not read.
 *
 * <p>Use the failure for mistakes an agent can correct. A bug in the tool is any other exception, which the host
 * reports against the module and answers with a generic failure.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ToolProvider
 */
public final class ToolFailure extends Exception {

    /**
     * The serialization version.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a failure.
     *
     * @param message what is wrong with the input and how to correct it, written for the agent; not blank
     * @throws NullPointerException     if {@code message} is {@code null}
     * @throws IllegalArgumentException if {@code message} is blank
     */
    public ToolFailure(@NotNull final String message) {
        super(checked(message));
    }

    /**
     * Returns the message for the agent.
     *
     * @return the message, not blank
     */
    @NotNull
    @Override
    public String getMessage() {
        return Objects.requireNonNull(super.getMessage());
    }

    /**
     * Checks a message.
     *
     * @param message the message
     * @return the message
     * @throws NullPointerException     if {@code message} is {@code null}
     * @throws IllegalArgumentException if {@code message} is blank
     */
    @NotNull
    private static String checked(@NotNull final String message) {
        Objects.requireNonNull(message, "message");
        if (message.isBlank()) {
            throw new IllegalArgumentException("A tool failure tells the agent what is wrong; the message is blank");
        }
        return message;
    }
}
