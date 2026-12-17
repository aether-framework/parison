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

package de.splatgames.parison.module.api.document.write;

import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;

/**
 * A change of a document as a {@link ProjectGuard} judges it: the change of a stored document, or the creation of
 * a new one with content.
 *
 * <p>{@code before} and {@code after} are decoded with the type's codec in the current data version, as an
 * {@link EditGuard} receives them. {@code documents} reads the project as stored before the change and as far as the
 * writer may read it; the changed document appears there with its stored content.
 *
 * <p>A creation is judged as a change from the type's initial content, so a rule about what the content may hold
 * applies to it as to any save. That initial content was never stored, though, and nothing anyone held in it can be
 * lost: a rule that keeps what a document held, such as a key games find it by, asks {@link #creation()} and keeps
 * only what was stored. For a creation, {@code documents} does not list the new document.
 * {@snippet lang=java :
 * spec.guard(edit -> edit.creation() || edit.after().keys().containsAll(edit.before().keys())
 *         ? null
 *         : "A key a game finds the deck by stays with it. Nothing was changed.");
 * }
 *
 * @param document  the changed or created document
 * @param before    the content stored now; for a creation, the type's initial content
 * @param after     the content the change would store
 * @param source    where the change comes from
 * @param documents the project's documents as the writer may read them, read when first asked for
 * @param creation  whether the change creates the document, so that {@code before} was never stored
 * @param <T>       the Java type of the document content
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record GuardedEdit<T>(@NotNull DocumentRef document,
                             @NotNull T before,
                             @NotNull T after,
                             @NotNull EditSource source,
                             @NotNull ProjectDocuments documents,
                             boolean creation) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public GuardedEdit {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(before, "before");
        Objects.requireNonNull(after, "after");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(documents, "documents");
    }

    /**
     * Creates the change of a stored document, which is no creation.
     *
     * @param document  the changed document
     * @param before    the content stored now
     * @param after     the content the change would store
     * @param source    where the change comes from
     * @param documents the project's documents as the writer may read them, read when first asked for
     * @throws NullPointerException if an argument is {@code null}
     */
    public GuardedEdit(@NotNull final DocumentRef document,
                       @NotNull final T before,
                       @NotNull final T after,
                       @NotNull final EditSource source,
                       @NotNull final ProjectDocuments documents) {
        this(document, before, after, source, documents, false);
    }
}
