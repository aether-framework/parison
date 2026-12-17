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

package de.splatgames.parison.server.content.document.patch;

import de.splatgames.parison.module.api.document.DocumentPath;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * One base-checked change of one value: set the value at a path from what was read to something new.
 *
 * <p>Java {@code null} means "no value": a {@code null} base says the value did not exist when it was read, a
 * {@code null} value removes it. A JSON {@code null} node is a value like any other.
 *
 * @param documentId the document
 * @param path       the value's place in the content
 * @param base       the value as it was read, or {@code null} if there was none
 * @param value      the value to write, or {@code null} to remove it
 * @author Erik Pförtner
 * @since 0.1.0
 * @see DocumentPatches
 */
public record PathEdit(@NotNull UUID documentId,
                       @NotNull DocumentPath path,
                       @Nullable JsonNode base,
                       @Nullable JsonNode value) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code documentId} or {@code path} is {@code null}
     * @throws IllegalArgumentException if {@code path} is the root, which a patch never replaces
     */
    @SuppressWarnings("RequireJavadocComplete")
    public PathEdit {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(path, "path");
        if (path.isRoot()) {
            throw new IllegalArgumentException("A patch changes values inside a document, never the whole content");
        }
    }
}
