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

package de.splatgames.parison.server.content.suggestion.service;

import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * A suggestion about to be made; the connection, the person, the agent's name and the call come from the acting agent.
 *
 * @param projectId  the project
 * @param documentId the document, or {@code null} for a proposed creation
 * @param kind       what it changes
 * @param target     where, in the shape of its kind
 * @param base       what the agent read there, or {@code null} for "nothing"
 * @param proposed   what it proposes, in the shape of its kind
 * @param reason     a one-line reason, or {@code null}
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Suggestions#propose(de.splatgames.parison.server.common.actor.Actor, SuggestionDraft)
 */
public record SuggestionDraft(@NotNull UUID projectId,
                              @Nullable UUID documentId,
                              @NotNull SuggestionKind kind,
                              @NotNull JsonNode target,
                              @Nullable JsonNode base,
                              @NotNull JsonNode proposed,
                              @Nullable String reason) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component that is not nullable is {@code null}
     * @throws IllegalArgumentException if a suggestion other than a document creation names no document
     */
    @SuppressWarnings("RequireJavadocComplete")
    public SuggestionDraft {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(proposed, "proposed");
        if (documentId == null && kind != SuggestionKind.DOCUMENT) {
            throw new IllegalArgumentException("Only a proposed document has no document yet");
        }
    }
}
