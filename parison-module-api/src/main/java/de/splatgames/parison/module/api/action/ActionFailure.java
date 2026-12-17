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


package de.splatgames.parison.module.api.action;

import java.io.Serial;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * Ends an action call because of its input, with a message for the person who started it; no edit of the call is
 * applied.
 *
 * <p>The message is shown to the person as it is, so it says what is wrong in their terms and how to correct it, for
 * example "Another character already uses the key mira; choose another one". The failure carries no stack trace,
 * since it is an answer, not an error.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ActionProvider
 */
public final class ActionFailure extends Exception {

    /**
     * The serialization version.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a failure.
     *
     * @param message what is wrong and how to correct it, written for the person; not blank
     * @throws NullPointerException     if {@code message} is {@code null}
     * @throws IllegalArgumentException if {@code message} is blank
     */
    public ActionFailure(@NotNull final String message) {
        super(checked(message), null, false, false);
    }

    /**
     * Returns the message for the person.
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
        if (Objects.requireNonNull(message, "message").isBlank()) {
            throw new IllegalArgumentException("A failure tells the person what to change; the message is blank");
        }
        return message;
    }
}
