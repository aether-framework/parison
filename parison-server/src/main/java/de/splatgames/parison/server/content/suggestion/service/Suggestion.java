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

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;

/**
 * One stored suggestion.
 *
 * @param id              the suggestion's id
 * @param projectId       the project
 * @param documentId      the document, or {@code null} for a proposed creation
 * @param connectionId    the agent's connection
 * @param personId        the person behind the agent, or {@code null} once their account is gone
 * @param agentName       the agent's name when it suggested
 * @param callId          the tool call that suggested it; suggestions of one call are reviewed together
 * @param kind            what it changes
 * @param target          where, in the shape of its kind
 * @param base            what the agent read there, or {@code null} for "nothing"
 * @param proposed        what it proposes, in the shape of its kind
 * @param reason          the agent's one-line reason, or {@code null}
 * @param status          where it stands
 * @param created         when it was suggested
 * @param decidedBy       who accepted or rejected it, or {@code null}; {@code null} as well when its own agent
 *                        withdrew it
 * @param decidedAt       when it was accepted or rejected, or {@code null}
 * @param acceptedVersion the document's version after accepting, or {@code null}
 * @param withdrawn       whether its own agent took it back; such a suggestion is {@link SuggestionStatus#REJECTED}
 *                        with no person as who decided it
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Suggestions
 */
public record Suggestion(@NotNull UUID id,
                         @NotNull UUID projectId,
                         @Nullable UUID documentId,
                         @NotNull UUID connectionId,
                         @Nullable UUID personId,
                         @NotNull String agentName,
                         @NotNull UUID callId,
                         @NotNull SuggestionKind kind,
                         @NotNull JsonNode target,
                         @Nullable JsonNode base,
                         @NotNull JsonNode proposed,
                         @Nullable String reason,
                         @NotNull SuggestionStatus status,
                         @NotNull Instant created,
                         @Nullable UUID decidedBy,
                         @Nullable Instant decidedAt,
                         @Nullable Long acceptedVersion,
                         boolean withdrawn) {

    /**
     * Validates the components.
     *
     * @throws NullPointerException     if a component that is not nullable is {@code null}
     * @throws IllegalArgumentException if a withdrawn suggestion is not rejected or names who decided it
     */
    @SuppressWarnings("RequireJavadocComplete")
    public Suggestion {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(connectionId, "connectionId");
        Objects.requireNonNull(agentName, "agentName");
        Objects.requireNonNull(callId, "callId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(target, "target");
        Objects.requireNonNull(proposed, "proposed");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(created, "created");
        if (withdrawn && (status != SuggestionStatus.REJECTED || decidedBy != null)) {
            throw new IllegalArgumentException("A withdrawn suggestion is rejected, by no person");
        }
    }

    /**
     * Creates a suggestion its own agent did not withdraw.
     *
     * @param id              the suggestion's id
     * @param projectId       the project
     * @param documentId      the document, or {@code null} for a proposed creation
     * @param connectionId    the agent's connection
     * @param personId        the person behind the agent, or {@code null} once their account is gone
     * @param agentName       the agent's name when it suggested
     * @param callId          the tool call that suggested it
     * @param kind            what it changes
     * @param target          where, in the shape of its kind
     * @param base            what the agent read there, or {@code null} for "nothing"
     * @param proposed        what it proposes, in the shape of its kind
     * @param reason          the agent's one-line reason, or {@code null}
     * @param status          where it stands
     * @param created         when it was suggested
     * @param decidedBy       who accepted or rejected it, or {@code null}
     * @param decidedAt       when it was accepted or rejected, or {@code null}
     * @param acceptedVersion the document's version after accepting, or {@code null}
     * @throws NullPointerException if a component that is not nullable is {@code null}
     */
    public Suggestion(@NotNull final UUID id,
                      @NotNull final UUID projectId,
                      @Nullable final UUID documentId,
                      @NotNull final UUID connectionId,
                      @Nullable final UUID personId,
                      @NotNull final String agentName,
                      @NotNull final UUID callId,
                      @NotNull final SuggestionKind kind,
                      @NotNull final JsonNode target,
                      @Nullable final JsonNode base,
                      @NotNull final JsonNode proposed,
                      @Nullable final String reason,
                      @NotNull final SuggestionStatus status,
                      @NotNull final Instant created,
                      @Nullable final UUID decidedBy,
                      @Nullable final Instant decidedAt,
                      @Nullable final Long acceptedVersion) {
        this(id, projectId, documentId, connectionId, personId, agentName, callId, kind, target, base, proposed,
                reason, status, created, decidedBy, decidedAt, acceptedVersion, false);
    }
}
