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

package de.splatgames.parison.server.content.document.release;

import java.util.Collection;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * The documents an action deletes one after the other in one transaction, so a document built on another does not
 * refuse the deletion of that one when it is about to go as well, whichever of them goes first.
 *
 * <p>An action that takes many steps, such as the undo of everything an agent did, deletes each document in a step of
 * its own, to tell which one was refused. It names all of them here first. {@link HeldDocuments} then treats them as
 * leaving together, and refuses to commit the transaction if one it relied on is still there at its end, so nothing
 * loses what it was given even if a later step does not take place.
 *
 * <p>The documents are bound for the dynamic extent of {@link #run} on the thread that deletes.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class DeletedTogether {

    /**
     * The documents the current action deletes.
     */
    @NotNull
    private static final ScopedValue<Set<UUID>> BOUND = ScopedValue.newInstance();

    /**
     * Prevents instantiation.
     */
    private DeletedTogether() {
    }

    /**
     * Runs the deletions of an action, inside its transaction.
     *
     * @param documents every document the action deletes
     * @param deletions the deletions
     * @throws NullPointerException if an argument or an element is {@code null}
     */
    public static void run(@NotNull final Collection<UUID> documents, @NotNull final Runnable deletions) {
        Objects.requireNonNull(documents, "documents");
        Objects.requireNonNull(deletions, "deletions");
        ScopedValue.where(BOUND, Set.copyOf(documents)).run(deletions);
    }

    /**
     * Returns the documents the current action deletes.
     *
     * @return the ids; empty outside such an action
     */
    @NotNull
    @Unmodifiable
    static Set<UUID> current() {
        return BOUND.isBound() ? BOUND.get() : Set.of();
    }
}
