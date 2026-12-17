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
package de.splatgames.parison.server.common.change;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * Published inside the transaction that writes the content of a document, so that what depends on the content can be
 * stored together with it.
 *
 * <p>Every path that writes content publishes it: a save, an agent's or an action's change, an import, a restored
 * version, a revert, a deletion taken back. {@link DocumentStored} is its counterpart after the commit. A change of
 * the name, place or other attributes only, and a migration of stored content to a newer data version, publish none.
 *
 * <p>A listener runs on the writing thread before the write is finished; it only takes note and never throws.
 *
 * @param projectId  the project of the document
 * @param documentId the document
 * @param moduleId   the id of the module whose type the document has
 * @param typeName   the name of the document type within the module
 * @param before     the content until now in the current data version of its type, or {@code null} if the document
 *                   arrived, was brought back or replaced by another state, or is stored in parts
 * @param userId     the person whose action caused the write, or {@code null} if the platform wrote it on its own
 * @author Erik Pförtner
 * @since 0.1.0
 */
public record DocumentWritten(@NotNull UUID projectId,
                              @NotNull UUID documentId,
                              @NotNull String moduleId,
                              @NotNull String typeName,
                              @Nullable JsonNode before,
                              @Nullable UUID userId) {

    /**
     * Checks the components.
     *
     * @throws NullPointerException if a component other than {@code before} and {@code userId} is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentWritten {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(moduleId, "moduleId");
        Objects.requireNonNull(typeName, "typeName");
    }
}
