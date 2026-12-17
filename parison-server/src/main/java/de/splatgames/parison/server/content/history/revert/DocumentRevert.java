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

package de.splatgames.parison.server.content.history.revert;

import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;

/**
 * What an undo does in one document.
 *
 * <p>A document the server or its module refuses to change as planned (the content the undo would leave breaks the
 * module's rules, or a save is refused) is left alone as a whole: nothing in it is undone, {@code undone} is
 * {@code 0}, its steps stay with {@link DocumentStep.Reason#REFUSED}, and {@code refused} says why. The rest of the
 * undo still runs.
 *
 * @param documentId the document
 * @param name       its name, for the preview
 * @param undone     how many of the agent's changes of values, cells and objects are undone
 * @param left       the changes left alone, with who built on them
 * @param steps      what the agent did to the document as a whole (created, deleted, renamed, moved) and what the
 *                   undo does with it
 * @param refused    why the document is left alone as a whole, or {@code null} if it is not
 * @author Erik Pförtner
 * @since 0.1.0
 * @see RevertPreview
 */
public record DocumentRevert(@NotNull UUID documentId,
                             @NotNull String name,
                             int undone,
                             @NotNull @Unmodifiable List<LeftAlone> left,
                             @NotNull @Unmodifiable List<DocumentStep> steps,
                             @Nullable String refused) {

    /**
     * Validates the components and copies the lists.
     *
     * @throws NullPointerException     if a component other than {@code refused} or an element is {@code null}
     * @throws IllegalArgumentException if {@code undone} is negative, or a refused document undoes something
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentRevert {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(name, "name");
        left = List.copyOf(left);
        steps = List.copyOf(steps);
        if (undone < 0) {
            throw new IllegalArgumentException("A count is not negative");
        }
        if (refused != null && (undone > 0 || steps.stream().anyMatch(DocumentStep::undone))) {
            throw new IllegalArgumentException("A document left alone as a whole undoes nothing");
        }
    }

    /**
     * Creates the undo of a document's values, cells and objects, without steps.
     *
     * @param documentId the document
     * @param name       its name, for the preview
     * @param undone     how many of the agent's changes are undone
     * @param left       the changes left alone, with who built on them
     * @throws NullPointerException     if an argument or an element is {@code null}
     * @throws IllegalArgumentException if {@code undone} is negative
     */
    public DocumentRevert(@NotNull final UUID documentId,
                          @NotNull final String name,
                          final int undone,
                          @NotNull final List<LeftAlone> left) {
        this(documentId, name, undone, left, List.of(), null);
    }

    /**
     * Returns this document left alone as a whole.
     *
     * @param reason why
     * @return the document with nothing undone, its steps staying
     * @throws NullPointerException if {@code reason} is {@code null}
     */
    @NotNull
    public DocumentRevert refuse(@NotNull final String reason) {
        Objects.requireNonNull(reason, "reason");
        return new DocumentRevert(this.documentId, this.name, 0, this.left, this.steps.stream().map(step ->
                step.undone() ? DocumentStep.stays(step.kind(), DocumentStep.Reason.REFUSED, null) : step).toList(),
                reason);
    }

    /**
     * Tells whether the undo does or leaves anything here.
     *
     * @return {@code true} if there is nothing to show
     */
    public boolean isEmpty() {
        return this.undone == 0 && this.left.isEmpty() && this.steps.isEmpty() && this.refused == null;
    }
}
