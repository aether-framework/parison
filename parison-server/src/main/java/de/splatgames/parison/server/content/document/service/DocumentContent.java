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

package de.splatgames.parison.server.content.document.service;

import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import tools.jackson.databind.JsonNode;

/**
 * A document together with its content in the current data version.
 *
 * <p>Instances are confined to the request that created them, like the entity they hold.
 *
 * <p>When a read migrated the content for its answer, {@link #migrated()} is {@code true} and {@link #document()} is a
 * detached copy that carries the current data version and the migrated content but the stored version: nothing of it
 * is ever stored.
 *
 * <p>When a read of a document stored in parts asked for its head alone, {@link #headOnly()} is {@code true} and the
 * content is the whole form with no parts, {@code {"head": ..., "parts": {}}}: the parts exist, they were only not
 * read.
 *
 * @param document the stored document, or a detached copy for a migrated answer
 * @param content  the content, already migrated to the current data version
 * @param migrated whether the content was migrated for this answer and differs from the stored row
 * @param headOnly whether the content of a document stored in parts holds its head alone
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentService#read
 */
public record DocumentContent(@NotNull DocumentEntity document, @NotNull JsonNode content, boolean migrated,
                              boolean headOnly) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException if a component is {@code null}
     */
    @SuppressWarnings("RequireJavadocComplete")
    public DocumentContent {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(content, "content");
    }

    /**
     * Creates the content of a document as it is stored.
     *
     * @param document the stored document
     * @param content  the content in the current data version
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentContent(@NotNull final DocumentEntity document, @NotNull final JsonNode content) {
        this(document, content, false, false);
    }

    /**
     * Creates the whole content of a document, migrated for the answer or as it is stored.
     *
     * @param document the stored document, or a detached copy for a migrated answer
     * @param content  the content in the current data version
     * @param migrated whether the content was migrated for this answer
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentContent(@NotNull final DocumentEntity document, @NotNull final JsonNode content,
                           final boolean migrated) {
        this(document, content, migrated, false);
    }
}
