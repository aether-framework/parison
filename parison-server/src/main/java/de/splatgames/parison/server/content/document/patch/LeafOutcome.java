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
 * What became of one value of a patch.
 *
 * @param documentId the document
 * @param path       the value's place
 * @param kind       what became of it
 * @param current    for {@link LeafKind#REFUSED}, the value the document holds now, or {@code null} if it holds none
 *                   there; {@code null} otherwise
 * @param by         for a {@link LeafRefusal#CONFLICT}, who changed the value last, or {@code null} if the history
 *                   does not know; {@code null} otherwise
 * @param refusal    for {@link LeafKind#REFUSED}, why; {@code null} otherwise
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PatchResult
 */
public record LeafOutcome(@NotNull UUID documentId,
                          @NotNull DocumentPath path,
                          @NotNull LeafKind kind,
                          @Nullable JsonNode current,
                          @Nullable ChangedBy by,
                          @Nullable LeafRefusal refusal) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if {@code documentId}, {@code path} or {@code kind} is {@code null}
     * @throws IllegalArgumentException if an outcome other than {@link LeafKind#REFUSED} names a current value, a
     *                                  person or a refusal, a refused one names no refusal, or one that is no
     *                                  {@link LeafRefusal#CONFLICT} names a person
     */
    @SuppressWarnings("RequireJavadocComplete")
    public LeafOutcome {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(kind, "kind");
        if (kind != LeafKind.REFUSED && (current != null || by != null || refusal != null)) {
            throw new IllegalArgumentException("Only a refused value names what it holds now, who changed it and why");
        }
        if (kind == LeafKind.REFUSED && refusal == null) {
            throw new IllegalArgumentException("A refused value says why");
        }
        if (by != null && refusal != LeafRefusal.CONFLICT) {
            throw new IllegalArgumentException("Only a conflict names who changed the value");
        }
    }

    /**
     * Creates an outcome; a refused value is a {@link LeafRefusal#CONFLICT}.
     *
     * @param documentId the document
     * @param path       the value's place
     * @param kind       what became of it
     * @param current    for {@link LeafKind#REFUSED}, the value the document holds now, or {@code null}
     * @param by         for {@link LeafKind#REFUSED}, who changed the value last, or {@code null}
     * @throws NullPointerException     if {@code documentId}, {@code path} or {@code kind} is {@code null}
     * @throws IllegalArgumentException if a value that was not refused names what it holds or who changed it
     */
    public LeafOutcome(@NotNull final UUID documentId,
                       @NotNull final DocumentPath path,
                       @NotNull final LeafKind kind,
                       @Nullable final JsonNode current,
                       @Nullable final ChangedBy by) {
        this(documentId, path, kind, current, by, kind == LeafKind.REFUSED ? LeafRefusal.CONFLICT : null);
    }
}
