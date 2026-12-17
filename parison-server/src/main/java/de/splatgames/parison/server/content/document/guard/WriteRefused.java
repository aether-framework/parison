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

package de.splatgames.parison.server.content.document.guard;

import java.io.Serial;
import java.util.List;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Refuses a write that holds changes the actor may not make.
 *
 * <p>The exception is unchecked so that it rolls back the transaction it is thrown in; the web layer answers it with
 * the refused changes, so the client keeps the person's values and marks exactly those as not allowed. A refusal of an
 * agent's write carries a second sentence for the agent as well ({@link #forAgent()}), in its own terms: what the
 * limit allows, what the call changes, and whose limit it is; the message stays the one people read.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see WriteGuard
 */
public final class WriteRefused extends RuntimeException {

    /**
     * The serialization version of the exception.
     */
    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * The refused changes.
     */
    @NotNull
    private final transient List<DocumentChange> refused;

    /**
     * What the agent reads, or {@code null} when the write was not an agent's or nothing more can be said.
     */
    @Nullable
    private final String forAgent;

    /**
     * Creates the refusal of a person's write.
     *
     * @param message what was refused and why, for people
     * @param refused the refused changes, at least one
     * @throws NullPointerException     if an argument or a change is {@code null}
     * @throws IllegalArgumentException if {@code refused} is empty
     */
    public WriteRefused(@NotNull final String message, @NotNull final List<DocumentChange> refused) {
        this(message, refused, null);
    }

    /**
     * Creates the refusal, with what an agent reads about it.
     *
     * @param message  what was refused and why, for people
     * @param refused  the refused changes, at least one
     * @param forAgent the same for the agent that wrote, in its terms, or {@code null}
     * @throws NullPointerException     if {@code message}, {@code refused} or a change is {@code null}
     * @throws IllegalArgumentException if {@code refused} is empty
     * @since 0.1.0
     */
    public WriteRefused(@NotNull final String message,
                        @NotNull final List<DocumentChange> refused,
                        @Nullable final String forAgent) {
        super(Objects.requireNonNull(message, "message"));
        this.refused = List.copyOf(refused);
        if (this.refused.isEmpty()) {
            throw new IllegalArgumentException("A refusal names at least one change");
        }
        this.forAgent = forAgent;
    }

    /**
     * Returns what the agent that wrote reads about the refusal.
     *
     * @return the sentences, such as "Kenji may change only Japanese (ja) here; this call changes German (de). ...",
     *         or {@code null} for a person's write
     * @since 0.1.0
     */
    @Nullable
    public String forAgent() {
        return this.forAgent;
    }

    /**
     * Returns the refused changes.
     *
     * @return the changes, in the order the write held them
     */
    @NotNull
    @Unmodifiable
    public List<DocumentChange> refused() {
        return this.refused;
    }
}
