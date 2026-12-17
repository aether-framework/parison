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

import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Optional;
import org.jetbrains.annotations.NotNull;

/**
 * The documents that leave a project together, as a {@link LettingGo} rule sees them.
 *
 * <p>Parison makes one per document that stays and calls the rule with it; it is valid during that call.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public interface Leaving {

    /**
     * Returns the document that stays and has to go on without the leaving ones.
     *
     * @return the document the rule returns the content of
     */
    @NotNull
    DocumentRef self();

    /**
     * Tells whether a document leaves.
     *
     * @param documentId the document id, as a reference holds it
     * @return {@code true} if the document leaves; {@code false} if it stays, or was gone before
     * @throws NullPointerException if {@code documentId} is {@code null}
     */
    boolean leaves(@NotNull final String documentId);

    /**
     * Returns the content of a document that leaves.
     *
     * @param <C>        the Java type of the content
     * @param type       the document type
     * @param documentId the document id
     * @return the content in the current data version, or empty if no document of the type leaves under this id
     * @throws NullPointerException  if an argument is {@code null}
     * @throws IllegalStateException if the stored content cannot be read; let it through, so the deletion is refused
     */
    @NotNull
    <C> Optional<C> find(@NotNull final DocumentType<C> type, @NotNull final String documentId);

    /**
     * Returns what the modules enabled in the project contribute to extension points.
     *
     * @return the contributions
     */
    @NotNull
    Extensions extensions();
}
