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

package de.splatgames.parison.server.content.suggestion.web.v1;

import de.splatgames.parison.server.common.actor.Actor;
import de.splatgames.parison.server.common.actor.Actors;
import de.splatgames.parison.server.common.actor.dto.AgentView;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.suggestion.dto.SuggestionViews;
import de.splatgames.parison.server.content.suggestion.service.AcceptResult;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionAgents;
import de.splatgames.parison.server.content.suggestion.service.Suggestions;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * The suggestions agents leave on a project's documents, at {@code /api/v1/projects/{projectId}}: reading them,
 * accepting and rejecting them one by one or a whole tool call at once, and clearing the stale ones.
 *
 * <p>Everyone who may read a document sees its open and stale suggestions; an agent sees only its own. Accepting
 * needs someone who may make the change at that place, never an agent. Every refusal is an RFC 9457 problem document;
 * an unknown suggestion and one the asker may not see are both 404. Whenever suggestions change, the live channel
 * sends {@code {"t": "suggestions", "project", "doc"}} to the document's subscribers and the project's watchers, who
 * read them again here. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see Suggestions
 */
@Tag(name = "Suggestions", description = "Changes agents proposed instead of storing them, waiting for a person: "
        + "values of documents, objects and painted tiles of maps (one suggestion per 32 by 32 chunk), and whole "
        + "documents created, deleted, renamed or moved.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class SuggestionController {

    /**
     * What accepting does, for the descriptions.
     */
    private static final String ACCEPTING = " Accepting applies exactly the proposal or nothing, as the agent for its "
            + "person with the tool call it came from, so the history names them; the suggestion keeps who accepted "
            + "it. What the agent read must still be there: otherwise nothing is applied and the suggestion turns "
            + "stale. Accepting needs a person who may make the change there, and in a project whose agent policy "
            + "says so, someone other than the person behind the agent. When the agent can no longer make the "
            + "change itself (its connection was revoked or narrowed since), the accepting person takes the "
            + "suggestion over and the change is written in their own name; the suggestion still names the agent "
            + "and its person.";

    /**
     * Builds JSON.
     */
    private static final JsonNodeFactory NODES = JsonNodeFactory.instance;

    /**
     * Keeps and decides the suggestions.
     */
    @NotNull
    private final Suggestions suggestions;

    /**
     * Tells who asks.
     */
    @NotNull
    private final Actors actors;

    /**
     * Names the agents of suggestions.
     */
    @NotNull
    private final SuggestionAgents agents;

    /**
     * Creates the controller.
     *
     * @param suggestions keeps and decides the suggestions
     * @param actors      tells who asks
     * @param agents      names the agents of suggestions
     * @throws NullPointerException if an argument is {@code null}
     */
    public SuggestionController(@NotNull final Suggestions suggestions,
                                @NotNull final Actors actors,
                                @NotNull final SuggestionAgents agents) {
        this.suggestions = Objects.requireNonNull(suggestions, "suggestions");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.agents = Objects.requireNonNull(agents, "agents");
    }

    /**
     * Lists a document's open and stale suggestions.
     *
     * @param projectId  the project
     * @param documentId the document
     * @return the suggestions, oldest first
     */
    @NotNull
    @Operation(summary = "Lists a document's suggestions", description = "Returns the open and the stale suggestions "
            + "of a document, oldest first, after marking those whose base no longer holds as stale. Open ones can "
            + "be accepted; stale ones only read and rejected. Accepted and rejected ones are not listed. Nothing "
            + "of a pending suggestion is ever part of the document's content, its exports or what agents read.")
    @ApiResponse(responseCode = "200", description = "The suggestions; empty when there are none or the asker may "
            + "not read the document.", content = @Content(array = @ArraySchema(schema = @Schema(implementation =
                    SuggestionViews.SuggestionView.class))))
    @GetMapping("/documents/{documentId}/suggestions")
    public ArrayNode ofDocument(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @Parameter(description = "The document id.") @NotNull @PathVariable("documentId") final UUID documentId) {
        return this.views(this.suggestions.open(this.actors.current(), projectId, documentId));
    }

    /**
     * Lists the open and stale suggestions of a project.
     *
     * @param projectId  the project
     * @param documentId one document, or {@code null}
     * @param limit      the most to return, or {@code null}
     * @return the suggestions, oldest first
     */
    @NotNull
    @Operation(summary = "Lists a project's suggestions", description = "Returns the open and the stale suggestions "
            + "of every document of the project the asker may read, and the proposed new documents, oldest first: "
            + "the project's inbox of agents' work waiting for review.")
    @ApiResponse(responseCode = "200", description = "The suggestions; empty when there are none.",
            content = @Content(array = @ArraySchema(schema = @Schema(implementation =
                    SuggestionViews.SuggestionView.class))))
    @ApiResponse(responseCode = "422", description = "The limit is not between 1 and 500.")
    @GetMapping("/suggestions")
    public ArrayNode ofProject(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @Parameter(description = "Only this document's suggestions.") @Nullable
            @RequestParam(name = "document", required = false) final UUID documentId,
            @Parameter(description = "The most suggestions to return, 1 to 500; 500 when absent.") @Nullable
            @RequestParam(name = "limit", required = false) final Integer limit) {
        final int most = limit == null ? 500 : limit;
        if (most < 1 || most > 500) {
            throw ApiException.invalid("The limit must be between 1 and 500; it is " + most);
        }
        final List<Suggestion> listed = this.suggestions.open(this.actors.current(), projectId, documentId);
        return this.views(listed.subList(0, Math.min(most, listed.size())));
    }

    /**
     * Accepts a suggestion.
     *
     * @param projectId the project
     * @param id        the suggestion
     * @return what became of it
     */
    @NotNull
    @Operation(summary = "Accepts a suggestion", description = "Applies the suggestion's proposal." + ACCEPTING
            + " The answer is 200 whatever became of it: accepted with the new document version, stale, or refused "
            + "with the reason.")
    @ApiResponse(responseCode = "200", description = "What became of it.",
            content = @Content(schema = @Schema(implementation = SuggestionViews.AcceptanceView.class)))
    @ApiResponse(responseCode = "403", description = "An agent tried to accept a suggestion.")
    @ApiResponse(responseCode = "404", description = "The suggestion does not exist in this project or is not "
            + "visible.")
    @PostMapping("/suggestions/{id}/accept")
    public ObjectNode accept(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @Parameter(description = "The suggestion id.") @NotNull @PathVariable("id") final UUID id) {
        final Actor by = this.actors.current();
        this.inProject(by, projectId, id);
        return SuggestionViews.acceptance(this.suggestions.accept(by, id));
    }

    /**
     * Rejects a suggestion.
     *
     * @param projectId the project
     * @param id        the suggestion
     */
    @Operation(summary = "Rejects a suggestion", description = "Rejects an open or stale suggestion; no document "
            + "changes. Someone who may make the change rejects it, and so may the person behind the agent; an "
            + "agent may withdraw its own.")
    @ApiResponse(responseCode = "204", description = "Rejected, or rejected already.")
    @ApiResponse(responseCode = "403", description = "The asker may not reject it.")
    @ApiResponse(responseCode = "404", description = "The suggestion does not exist in this project or is not "
            + "visible.")
    @ApiResponse(responseCode = "409", description = "The suggestion was accepted already.")
    @PostMapping("/suggestions/{id}/reject")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void reject(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @Parameter(description = "The suggestion id.") @NotNull @PathVariable("id") final UUID id) {
        final Actor by = this.actors.current();
        this.inProject(by, projectId, id);
        this.suggestions.reject(by, id);
    }

    /**
     * Accepts every open suggestion of a tool call in the project; its stale ones are answered as stale, and its
     * suggestions in other projects stay as they are.
     *
     * @param projectId  the project
     * @param callId     the call
     * @param documentId one document, or {@code null}
     * @return what became of each, by id
     */
    @NotNull
    @Operation(summary = "Accepts a tool call's suggestions", description = "Accepts every open suggestion of one "
            + "tool call in this project that the asker sees, each on its own; the call's suggestions in other "
            + "projects stay open. For a painted area, the chunks still holding what "
            + "the agent read are applied and the others turn stale. Suggestions of the call that were already "
            + "stale are answered as stale and change nothing." + ACCEPTING)
    @ApiResponse(responseCode = "200", description = "What became of each suggestion, by id.",
            content = @Content(schema = @Schema(type = "object", additionalPropertiesSchema =
                    SuggestionViews.AcceptanceView.class)))
    @ApiResponse(responseCode = "403", description = "An agent tried to accept suggestions.")
    @PostMapping("/suggestions/accept")
    public ObjectNode acceptCall(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @Parameter(description = "The tool call id.", required = true) @NotNull
            @RequestParam("call") final UUID callId,
            @Parameter(description = "Only this document's suggestions of the call.") @Nullable
            @RequestParam(name = "document", required = false) final UUID documentId) {
        final Map<UUID, AcceptResult> results = new LinkedHashMap<>();
        for (final AcceptResult result : this.suggestions.acceptCall(this.actors.current(), projectId, callId,
                documentId)) {
            results.put(result.suggestion().id(), result);
        }
        return SuggestionViews.acceptances(results);
    }

    /**
     * Rejects every open and stale suggestion of a tool call.
     *
     * @param projectId  the project
     * @param callId     the call
     * @param documentId one document, or {@code null}
     * @return how many were rejected
     */
    @NotNull
    @Operation(summary = "Rejects a tool call's suggestions", description = "Rejects every open and stale suggestion "
            + "of one tool call that the asker may reject; no document changes.")
    @ApiResponse(responseCode = "200", description = "How many were rejected.")
    @PostMapping("/suggestions/reject")
    public SuggestionViews.Rejected rejectCall(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @Parameter(description = "The tool call id.", required = true) @NotNull
            @RequestParam("call") final UUID callId,
            @Parameter(description = "Only this document's suggestions of the call.") @Nullable
            @RequestParam(name = "document", required = false) final UUID documentId) {
        return new SuggestionViews.Rejected(this.suggestions.rejectCall(this.actors.current(), projectId, callId,
                documentId));
    }

    /**
     * Clears the stale suggestions of a project or a document.
     *
     * @param projectId  the project
     * @param documentId one document, or {@code null}
     * @return how many were cleared
     */
    @NotNull
    @Operation(summary = "Clears stale suggestions", description = "Rejects at once every stale suggestion of the "
            + "project, or of one document, that the asker may reject. Stale suggestions can never be accepted; "
            + "they do not expire on their own.")
    @ApiResponse(responseCode = "200", description = "How many were cleared.")
    @PostMapping("/suggestions/clear-stale")
    public SuggestionViews.Cleared clearStale(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @Parameter(description = "Only this document's stale suggestions.") @Nullable
            @RequestParam(name = "document", required = false) final UUID documentId) {
        return new SuggestionViews.Cleared(this.suggestions.clearStale(this.actors.current(), projectId,
                documentId));
    }

    /**
     * Checks that a suggestion belongs to the project of the request.
     *
     * @param by        who asks
     * @param projectId the project of the request
     * @param id        the suggestion
     * @throws ApiException with status 404 if it does not exist, is not seen or belongs to another project
     */
    private void inProject(@NotNull final Actor by, @NotNull final UUID projectId, @NotNull final UUID id) {
        final Optional<Suggestion> found = this.suggestions.find(by, id);
        if (found.isEmpty() || !found.get().projectId().equals(projectId)) {
            throw ApiException.notFound("The suggestion " + id + " does not exist");
        }
    }

    /**
     * Writes suggestions with their agents.
     *
     * @param listed the suggestions
     * @return the JSON array
     */
    @NotNull
    private ArrayNode views(@NotNull final List<Suggestion> listed) {
        final List<AgentView> agents = this.agents.of(listed);
        final ArrayNode array = NODES.arrayNode();
        for (int index = 0; index < listed.size(); index++) {
            array.add(SuggestionViews.json(listed.get(index), agents.get(index)));
        }
        return array;
    }
}
