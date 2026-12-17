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

package de.splatgames.parison.server.common.actor;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

/**
 * The suggestion whose accept the current work writes, for the history rows it leaves.
 *
 * <p>Accepting a suggestion writes as the agent for its person, or, when the agent can no longer make the change, as
 * the accepting person; either way the rows of the history name the suggestion here, and the suggestion keeps the
 * agent, its person and who accepted it. A history row's suggestion is part of its author: rows of two suggestions,
 * or a suggestion's row and a direct write, are never merged into one.
 *
 * <p>The suggestion is bound for the dynamic extent of {@link #call}, like {@link ActingAs}, on the thread that
 * writes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class AcceptedSuggestion {

    /**
     * The suggestion being accepted in the current scope.
     */
    @NotNull
    private static final ScopedValue<UUID> BOUND = ScopedValue.newInstance();

    /**
     * Prevents instantiation.
     */
    private AcceptedSuggestion() {
    }

    /**
     * Runs work that writes an accepted suggestion.
     *
     * @param suggestionId the suggestion
     * @param task         the work
     * @param <T>          the result's type
     * @param <X>          the work's checked exception
     * @return the work's result
     * @throws X                    if the work throws it
     * @throws NullPointerException if an argument or the result is {@code null}
     */
    @NotNull
    public static <T, X extends Throwable> T call(@NotNull final UUID suggestionId,
                                                  @NotNull final ScopedValue.CallableOp<T, X> task) throws X {
        Objects.requireNonNull(suggestionId, "suggestionId");
        Objects.requireNonNull(task, "task");
        return Objects.requireNonNull(ScopedValue.where(BOUND, suggestionId).call(task), "result");
    }

    /**
     * Returns the suggestion the current work accepts.
     *
     * @return the suggestion's id, or {@code null} outside an accept
     */
    @Nullable
    public static UUID current() {
        return BOUND.isBound() ? BOUND.get() : null;
    }
}
