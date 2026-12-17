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

package de.splatgames.parison.server.content.history.revert.web.v1;

import de.splatgames.parison.server.common.actor.Actors;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.history.revert.AgentRevert;
import de.splatgames.parison.server.content.history.revert.AgentReverts;
import de.splatgames.parison.server.content.history.revert.DocumentRevert;
import de.splatgames.parison.server.content.history.revert.RevertPreview;
import de.splatgames.parison.server.content.history.revert.RevertScope;
import de.splatgames.parison.server.content.history.revert.RevertWindow;
import de.splatgames.parison.server.content.history.revert.dto.RevertViews;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Undoing an agent's work, at {@code /api/v1/agents/{connectionId}/revert}: a preview first, then the undo the
 * person confirmed.
 *
 * <p>The undo covers what the agent did for the signed-in person; another person's request finds nothing. Every
 * refusal is an RFC 9457 problem document. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see AgentRevert
 */
@Tag(name = "Agent undo", description = "Undoing what an agent did, everywhere or in one document, while keeping "
        + "everything anyone changed since.")
@RestController
@RequestMapping(path = "/api/v1/agents/{connectionId}/revert", produces = MediaType.APPLICATION_JSON_VALUE)
public class AgentRevertController {

    /**
     * What every endpoint undoes, for the descriptions.
     */
    private static final String RULE = "An undo puts back, per value of a document, per tile and per object of a "
            + "map, what was there before the agent's last writes, but only where nobody changed it since: what "
            + "someone else, or the person themselves, changed after the agent is left as it is and listed with who "
            + "changed it. A place that holds the earlier value already is not listed, so an undo run twice does "
            + "nothing the second time. The undo is one change in each document's history, made by the person, and "
            + "can itself be undone there.";

    /**
     * What an undo does with suggestions, for the descriptions.
     */
    private static final String SUGGESTIONS = " Open suggestions of the agent stay open; rejecting them is a separate "
            + "action, and a suggestion whose base the undo changes turns stale.";

    /**
     * Undoes agents' work.
     */
    @NotNull
    private final AgentRevert reverts;

    /**
     * Tells who asks.
     */
    @NotNull
    private final Actors actors;

    /**
     * Finds the documents' projects.
     */
    @NotNull
    private final AgentReverts projects;

    /**
     * Creates the controller.
     *
     * @param reverts   undoes agents' work
     * @param actors    tells who asks
     * @param projects  finds the documents' projects
     * @throws NullPointerException if an argument is {@code null}
     */
    public AgentRevertController(@NotNull final AgentRevert reverts,
                                 @NotNull final Actors actors,
                                 @NotNull final AgentReverts projects) {
        this.reverts = Objects.requireNonNull(reverts, "reverts");
        this.actors = Objects.requireNonNull(actors, "actors");
        this.projects = Objects.requireNonNull(projects, "projects");
    }

    /**
     * Shows what an undo would do.
     *
     * @param connectionId the agent's connection
     * @param request      what to undo
     * @return the preview
     */
    @NotNull
    @Operation(summary = "Shows what undoing an agent's work would do", description = "Returns, per document the "
            + "agent changed for the signed-in person within the window, how many values, tiles and objects would be "
            + "undone and what would be left because someone changed it since, with who did. Nothing is changed. "
            + RULE + SUGGESTIONS + " The answer carries a "
            + "token; the undo runs only with it, only for the same person and scope, and only while everything "
            + "the preview shows is still so.")
    @ApiResponse(responseCode = "200", description = "The preview; it lists no document when there is nothing to "
            + "undo.")
    @ApiResponse(responseCode = "403", description = "An agent asked about another agent's work.")
    @ApiResponse(responseCode = "422", description = "The window is missing.")
    @PostMapping(path = "/preview", consumes = MediaType.APPLICATION_JSON_VALUE)
    public RevertViews.PreviewView preview(
            @Parameter(description = "The agent's connection id.") @NotNull @PathVariable("connectionId")
            final UUID connectionId,
            @NotNull @RequestBody final RevertViews.PreviewRequest request) {
        final RevertPreview preview = this.reverts.preview(this.actors.current(), scope(connectionId,
                request.window(), request.document()));
        return RevertViews.PreviewView.of(preview, this.projects(preview.documents()));
    }

    /**
     * Runs an undo the person confirmed.
     *
     * @param connectionId the agent's connection
     * @param request      what to undo, with the preview's token
     * @return what it did, or the fresh preview
     */
    @NotNull
    @Operation(summary = "Undoes an agent's work as previewed", description = "Runs the undo a preview showed, in "
            + "one step across every document. " + RULE + SUGGESTIONS + " When anything the preview showed "
            + "changed since, nothing is stored: the answer has ran=false and the fresh preview, for the person to "
            + "confirm again.")
    @ApiResponse(responseCode = "200", description = "What the undo did, or ran=false with the fresh preview.")
    @ApiResponse(responseCode = "403", description = "An agent asked to undo another agent's work, or the person "
            + "may not change a document any more.")
    @ApiResponse(responseCode = "422", description = "The window or the token is missing, or the module rejects a "
            + "document as it would be.")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public RevertViews.ResultView run(
            @Parameter(description = "The agent's connection id.") @NotNull @PathVariable("connectionId")
            final UUID connectionId,
            @NotNull @RequestBody final RevertViews.RunRequest request) {
        if (request.token() == null || request.token().isBlank()) {
            throw ApiException.invalid("The token of the preview is missing; ask for a preview first");
        }
        final var result = this.reverts.run(this.actors.current(), scope(connectionId, request.window(),
                request.document()), request.token());
        final List<DocumentRevert> named = new ArrayList<>(result.documents());
        if (result.fresh() != null) {
            named.addAll(result.fresh().documents());
        }
        return RevertViews.ResultView.of(result, this.projects(named));
    }

    /**
     * Builds the scope of a request.
     *
     * @param connectionId the agent's connection
     * @param window       how far back, or {@code null} if the request has none
     * @param document     one document, or {@code null}
     * @return the scope
     * @throws ApiException with status 422 if the window is missing
     */
    @NotNull
    private static RevertScope scope(@NotNull final UUID connectionId,
                                     @Nullable final RevertWindow window,
                                     @Nullable final UUID document) {
        if (window == null) {
            throw ApiException.invalid("The window is missing: LAST_RUN, TODAY or ALL");
        }
        return new RevertScope(connectionId, window, document);
    }

    /**
     * Finds the projects of documents.
     *
     * @param reverts the documents' parts of an undo
     * @return the project per document; documents that are gone are missing
     */
    @NotNull
    private Map<UUID, UUID> projects(@NotNull final List<DocumentRevert> reverts) {
        return this.projects.projectsOf(reverts.stream().map(DocumentRevert::documentId).toList());
    }
}
