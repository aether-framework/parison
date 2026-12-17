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

package de.splatgames.parison.server.content.suggestion.dto;

import de.splatgames.parison.server.common.actor.dto.AgentView;
import de.splatgames.parison.server.content.suggestion.service.AcceptResult;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import de.splatgames.parison.server.content.suggestion.service.SuggestionStatus;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The JSON bodies of the suggestions API.
 *
 * <p>A suggestion is written as an object by hand rather than by a record, because a value suggestion's {@code base}
 * and {@code proposed} tell "no value" (absent) from "the value null" ({@code null}); the records here describe the
 * shape for the API description.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.suggestion.web.v1.SuggestionController
 */
public final class SuggestionViews {

    /**
     * Builds JSON.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private SuggestionViews() {
    }

    /**
     * Writes a suggestion as the API answers it.
     *
     * @param suggestion the suggestion
     * @param agent      the agent and its person
     * @return the JSON object
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    public static ObjectNode json(@NotNull final Suggestion suggestion, @NotNull final AgentView agent) {
        Objects.requireNonNull(suggestion, "suggestion");
        Objects.requireNonNull(agent, "agent");
        final ObjectNode json = NODES.objectNode();
        json.put("id", suggestion.id().toString());
        json.put("projectId", suggestion.projectId().toString());
        json.put("documentId", suggestion.documentId() == null ? null : suggestion.documentId().toString());
        json.put("kind", suggestion.kind().name());
        final ObjectNode by = json.putObject("agent");
        by.put("connectionId", agent.connectionId().toString());
        by.put("name", agent.name());
        by.put("ownParticipant", agent.ownParticipant());
        by.put("personId", agent.personId().toString());
        by.put("personName", agent.personName());
        json.put("callId", suggestion.callId().toString());
        json.put("reason", suggestion.reason());
        json.put("status", suggestion.status().name());
        json.put("created", suggestion.created().toString());
        json.put("decidedBy", suggestion.decidedBy() == null ? null : suggestion.decidedBy().toString());
        json.put("decidedAt", suggestion.decidedAt() == null ? null : suggestion.decidedAt().toString());
        json.put("withdrawn", suggestion.withdrawn());
        if (suggestion.acceptedVersion() == null) {
            json.putNull("acceptedVersion");
        } else {
            json.put("acceptedVersion", suggestion.acceptedVersion());
        }
        json.set("target", suggestion.target().deepCopy());
        if (suggestion.kind() == SuggestionKind.PATH) {
            if (suggestion.base() != null) {
                json.set("base", suggestion.base().deepCopy());
            }
            if (!suggestion.proposed().isMissingNode()) {
                json.set("proposed", suggestion.proposed().deepCopy());
            }
        } else {
            json.set("base", suggestion.base() == null ? NODES.nullNode() : suggestion.base().deepCopy());
            json.set("proposed", suggestion.proposed().deepCopy());
        }
        return json;
    }

    /**
     * Writes what accepting did as the API answers it.
     *
     * @param result what accepting did
     * @return the JSON object: {@code {"status": "accepted", "version"}}, {@code {"status": "stale", "reason"}} or
     *         {@code {"status": "refused", "reason"}}
     * @throws NullPointerException if {@code result} is {@code null}
     */
    @NotNull
    public static ObjectNode acceptance(@NotNull final AcceptResult result) {
        final ObjectNode json = NODES.objectNode();
        switch (result.outcome()) {
            case ACCEPTED -> {
                json.put("status", "accepted");
                final Long version = result.suggestion().acceptedVersion();
                json.put("version", version == null ? 0L : version);
            }
            case STALE -> {
                json.put("status", "stale");
                json.put("reason", Objects.requireNonNullElse(result.message(), "What the agent read changed "
                        + "since"));
            }
            case REFUSED -> {
                json.put("status", "refused");
                json.put("reason", Objects.requireNonNullElse(result.message(), "The change could not be "
                        + "applied"));
            }
        }
        return json;
    }

    /**
     * A suggestion, for the API description; the answers are written by {@link #json}.
     *
     * @param id              the suggestion's id
     * @param projectId       the project
     * @param documentId      the document, or {@code null} for a proposed creation
     * @param kind            what it changes
     * @param agent           the agent and its person
     * @param callId          the tool call it came from
     * @param reason          the agent's one-line reason, or {@code null}
     * @param status          where it stands
     * @param created         when it was proposed
     * @param decidedBy       who accepted or rejected it, or {@code null}
     * @param decidedAt       when, or {@code null}
     * @param withdrawn       whether its own agent took it back
     * @param acceptedVersion the document version accepting produced, or {@code null}
     * @param target          where, in the shape of its kind
     * @param base            what the agent read
     * @param proposed        what it proposes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Suggestion", description = "A change an agent proposed instead of storing it. The shapes of "
            + "target, base and proposed depend on kind. PATH: target {path} in the history's path form, base and "
            + "proposed the leaf's values, each absent for \"no value\" (null is the JSON value null). OBJECT: "
            + "target {part, layer, id, name}, name being the object's name when it was proposed, for reading only "
            + "(absent when it had none); base the object's fields the agent read (null for a creation), proposed "
            + "{kind, data} as the live objects.* operation. CELLS: one 32 by 32 chunk, target {part, layer, x, y} "
            + "in chunks, base and proposed flat arrays [x, y, value, ...] of the same cells in chunk-local "
            + "coordinates. DOCUMENT: target {action: create|delete|rename|move}, base {version} (null for a "
            + "creation), proposed {type, folder, name, content} for a creation, {} for a deletion, {name} for a "
            + "renaming, {folder} for a move.")
    public record SuggestionView(
            @Schema(description = "The suggestion's id.") @NotNull UUID id,
            @Schema(description = "The project.") @NotNull UUID projectId,
            @Schema(description = "The document, or null for a proposed creation.", nullable = true)
            @Nullable UUID documentId,
            @Schema(description = "What it changes.") @NotNull SuggestionKind kind,
            @Schema(description = "The agent and the person it acts for.") @NotNull AgentView agent,
            @Schema(description = "The tool call it came from; the suggestions of one call, above all the chunks "
                    + "of one painted area, are reviewed together.") @NotNull UUID callId,
            @Schema(description = "The agent's one-line reason, or null.", nullable = true) @Nullable String reason,
            @Schema(description = "OPEN waits for a decision; STALE can no longer be accepted, because what it was "
                    + "based on changed, and can be rejected or cleared; ACCEPTED and REJECTED are decided.")
            @NotNull SuggestionStatus status,
            @Schema(description = "When it was proposed.") @NotNull Instant created,
            @Schema(description = "The account id of who accepted or rejected it, or null; null as well when its "
                    + "own agent withdrew it.", nullable = true)
            @Nullable UUID decidedBy,
            @Schema(description = "When it was accepted, rejected or withdrawn, or null.", nullable = true)
            @Nullable Instant decidedAt,
            @Schema(description = "True if its own agent took it back: REJECTED with no person in decidedBy, shown "
                    + "as withdrawn by the agent rather than rejected by its person.") boolean withdrawn,
            @Schema(description = "The document version accepting produced, or null.", nullable = true)
            @Nullable Long acceptedVersion,
            @Schema(description = "Where it changes, in the shape of its kind.") @NotNull JsonNode target,
            @Schema(description = "What the agent read there, in the shape of its kind.", nullable = true)
            @Nullable JsonNode base,
            @Schema(description = "What it proposes, in the shape of its kind.", nullable = true)
            @Nullable JsonNode proposed) {
    }

    /**
     * What became of accepting a suggestion, for the API description; the answers are written by
     * {@link #acceptance}.
     *
     * @param status  {@code accepted}, {@code stale} or {@code refused}
     * @param version the document version accepting produced, for {@code accepted}
     * @param reason  why nothing was applied, for {@code stale} and {@code refused}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SuggestionAcceptance", description = "What became of accepting a suggestion: accepted with the "
            + "document version it produced; stale, because what it was based on changed (nothing was applied and "
            + "it can no longer be accepted); or refused, with the reason (nothing was applied, it stays open).")
    public record AcceptanceView(
            @Schema(description = "accepted, stale or refused.", allowableValues = {"accepted", "stale", "refused"})
            @NotNull String status,
            @Schema(description = "The document version accepting produced; only for accepted.", nullable = true)
            @Nullable Long version,
            @Schema(description = "Why nothing was applied; for stale and refused.", nullable = true)
            @Nullable String reason) {
    }

    /**
     * How many suggestions a bulk decision rejected.
     *
     * @param rejected how many
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SuggestionsRejected", description = "How many suggestions were rejected.")
    public record Rejected(@Schema(description = "How many were rejected.") int rejected) {
    }

    /**
     * How many stale suggestions were cleared.
     *
     * @param cleared how many
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "SuggestionsCleared", description = "How many stale suggestions were cleared.")
    public record Cleared(@Schema(description = "How many were cleared.") int cleared) {
    }

    /**
     * Collects acceptances by suggestion id.
     *
     * @param results the results by id
     * @return the JSON object, one acceptance per id
     */
    @NotNull
    public static ObjectNode acceptances(@NotNull final Map<UUID, AcceptResult> results) {
        final ObjectNode json = NODES.objectNode();
        results.forEach((id, result) -> json.set(id.toString(), acceptance(result)));
        return json;
    }
}
