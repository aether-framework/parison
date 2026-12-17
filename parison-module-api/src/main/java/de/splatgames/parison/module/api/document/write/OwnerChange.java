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

import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Objects;
import java.util.Set;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Documents of a project that changed their lives together, as an {@link OwnerFollower} is told.
 *
 * <p>Instances are immutable and thread-safe.
 *
 * @param documents the documents that changed, at least one
 * @param fate      what happened to them
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record OwnerChange(@NotNull @Unmodifiable Set<DocumentRef> documents, @NotNull Fate fate) {

    /**
     * Checks the components and copies the documents.
     *
     * @throws NullPointerException     if a component or a document is {@code null}
     * @throws IllegalArgumentException if {@code documents} is empty
     */
    @SuppressWarnings("RequireJavadocComplete")
    public OwnerChange {
        documents = Set.copyOf(Objects.requireNonNull(documents, "documents"));
        Objects.requireNonNull(fate, "fate");
        if (documents.isEmpty()) {
            throw new IllegalArgumentException("An owner change names at least one document");
        }
    }

    /**
     * Tells whether a document is one of the changed ones.
     *
     * @param document the document
     * @return {@code true} if it changed
     * @throws NullPointerException if {@code document} is {@code null}
     */
    public boolean concerns(@NotNull final DocumentRef document) {
        return this.documents.contains(Objects.requireNonNull(document, "document"));
    }

    /**
     * What happened to the documents.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public enum Fate {

        /**
         * The documents went to the trash, from where they can come back.
         */
        TRASHED,

        /**
         * The documents came back from the trash, or were made again under their ids.
         */
        RESTORED,

        /**
         * The documents are gone for good: the trash dropped them, or an import replaced the project without them.
         */
        REMOVED
    }
}
