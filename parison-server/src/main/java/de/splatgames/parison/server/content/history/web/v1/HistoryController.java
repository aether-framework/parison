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

package de.splatgames.parison.server.content.history.web.v1;

import de.splatgames.parison.server.content.history.dto.HistoryViews;
import de.splatgames.parison.server.content.history.service.ContentJournal;
import de.splatgames.parison.server.content.history.service.HistoryService;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * The content history of a document, at {@code /api/v1/projects/{projectId}/documents/{documentId}/history}: what
 * changed in which property, by whom and when.
 *
 * <p>Every save of a document's content records one change per leaf property it changed, in the same transaction;
 * see {@link ContentJournal}. Reading needs the project role
 * {@code VIEWER}, and a user who is no member gets {@code 404}; see {@link HistoryService}. Every refusal is an
 * RFC 9457 problem document. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see HistoryService
 */
@Tag(name = "History", description = "What changed in a document's content: per property, the value before and "
        + "after, who changed it and when.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/documents/{documentId}/history",
        produces = MediaType.APPLICATION_JSON_VALUE)
public class HistoryController {

    /**
     * The description of the path parameter, shared by both endpoints.
     */
    private static final String PATH_FORMAT = "A path is a sequence of segments, each introduced by '/': a property "
            + "name, with '~' written as ~0, '/' as ~1 and '{' as ~2, or the element of an array whose elements are "
            + "all objects with a unique string id, as that id in braces with '~' written as ~0 and '/' as ~1. For "
            + "example /entries/{019a0000-0000-7000-8000-000000000001}/texts/ja/text. Other arrays are one property "
            + "each. A path names that property and everything below it.";

    /**
     * Answers the history questions.
     */
    @NotNull
    private final HistoryService history;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param history     answers the history questions
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public HistoryController(@NotNull final HistoryService history, @NotNull final CurrentUser currentUser) {
        this.history = Objects.requireNonNull(history, "history");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists the changes of a document's content at or below a path, newest first.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param path       only changes at or below this path, or {@code null} for the whole content
     * @param before     the id of the last change of the previous page, or {@code null} for the first page
     * @param limit      the page size, or {@code null} for 50
     * @param by         only changes of the account with this login name, or {@code null} for everyone's
     * @param agent      only changes made by the agent with this connection id, or {@code null} for changes with or
     *                   without an agent
     * @param since      only changes strictly after this time, or {@code null} for no lower bound
     * @param until      only changes at or before this time, or {@code null} for no upper bound
     * @return the changes, newest first
     */
    @NotNull
    @Operation(summary = "Lists the changes of a document's content", description = "Returns the recorded changes "
            + "of the document's content at or below a path, newest first by time, then by id. Each change is one "
            + "leaf property: its path, the value before and after (ABSENT if the property did not exist or was "
            + "removed, TOO_LARGE with the length if it was longer than 16 KiB of JSON), why it changed (EDIT, "
            + "RESTORE, IMPORT), the document version and data version it belongs to, when it happened, and who "
            + "made it with their display name and color place, and the agent if one made it for the person. A "
            + "person's changes of one property within ten minutes of each other are one change, unless an agent made "
            + "one of them: a person's changes and their agent's, or two tool calls of an agent, are never one "
            + "change, from the first value before to the latest value after, so "
            + "the history reads like the edits a person made, not like every save. The server keeps changes for "
            + "365 days and at most 200 per property by default, and deletes them with the document; they are not "
            + "part of project archives. " + PATH_FORMAT + " To page, pass the id of the last change of a page as "
            + "'before'; the next page holds the changes strictly older than it. A page shorter than the limit is "
            + "the last one. A change continued by a later save moves to that save's time, so a client that pages "
            + "while someone edits keeps the newest copy of an id. 'by', 'agent', 'since' and 'until' narrow the "
            + "changes to one person, one agent and a time range, for example what a colleague changed since the "
            + "user's last visit; they apply before the limit, so a filtered page is as full as an unfiltered one, "
            + "and 'before' pages through the filtered changes. A login name that names no account matches nothing, "
            + "and the changes of a deleted account cannot be asked for by name.")
    @ApiResponse(responseCode = "200", description = "The changes, newest first; empty if there are none.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist, or the user is "
            + "no member of the project.")
    @ApiResponse(responseCode = "422", description = "The path is malformed or longer than 512 characters, the "
            + "limit is not between 1 and 1000, 'before' names no change of the document, for example because "
            + "it was pruned, or 'since' is later than 'until'.")
    @GetMapping
    public List<HistoryViews.Revision> revisions(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @Parameter(description = "The document id.") @NotNull @PathVariable("documentId") final UUID documentId,
            @Parameter(description = "Only changes at or below this path; absent or empty for the whole content.",
                    example = "/entries/{019a0000-0000-7000-8000-000000000001}/texts/ja")
            @Nullable @RequestParam(name = "path", required = false) final String path,
            @Parameter(description = "The id of the last change of the previous page; only older changes follow.")
            @Nullable @RequestParam(name = "before", required = false) final UUID before,
            @Parameter(description = "The page size: 1 to 1000, 50 if absent.") @Nullable
            @RequestParam(name = "limit", required = false) final Integer limit,
            @Parameter(description = "Only changes made by the account with this login name; absent for everyone's. "
                    + "A name that names no account matches nothing.", example = "aiko")
            @Nullable @RequestParam(name = "by", required = false) final String by,
            @Parameter(description = "Only changes made by the agent with this connection id; absent for changes "
                    + "with or without an agent.")
            @Nullable @RequestParam(name = "agent", required = false) final UUID agent,
            @Parameter(description = "Only changes strictly after this ISO 8601 instant; absent for no lower bound.",
                    example = "2026-11-26T18:00:00Z")
            @Nullable @RequestParam(name = "since", required = false) final Instant since,
            @Parameter(description = "Only changes at or before this ISO 8601 instant; absent for no upper bound. "
                    + "Not earlier than 'since'.", example = "2026-11-27T09:00:00Z")
            @Nullable @RequestParam(name = "until", required = false) final Instant until) {
        return this.history.revisions(projectId, documentId, path, before, limit, by, agent, since, until,
                this.currentUser.require());
    }

    /**
     * Lists the strokes of a document's live edits, newest first.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param agent      only strokes made by the agent with this connection id, or {@code null} for strokes with or
     *                   without an agent
     * @param before     the id of the last stroke of the previous page, or {@code null} for the first page
     * @param limit      the page size, or {@code null} for 50
     * @return the strokes, newest first
     */
    @NotNull
    @Operation(summary = "Lists the strokes of a document's live edits", description = "Returns the stroke journal "
            + "of a document edited live, such as a tile map: one entry per stroke however many slices it was sent "
            + "in, newest first by the time it started, then by id. Each entry says what the stroke did "
            + "(paint, fill, clear, create, update, move, delete), which part kind and layer it changed, how many "
            + "cells or objects, the rectangle it touched, the document version after it, when it started and "
            + "ended, and who made it, with the agent if one made it for the person; 'agent' narrows the list to one "
            + "agent's strokes. Live edits are not listed among the property changes; this is their "
            + "history. Entries are kept as long as the content history keeps changes. To page, pass the id of "
            + "the last entry of a page as 'before'; a page shorter than the limit is the last one.")
    @ApiResponse(responseCode = "200", description = "The strokes, newest first; empty if there are none.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist, or the user may "
            + "not see it.")
    @ApiResponse(responseCode = "422", description = "The limit is not between 1 and 1000, or 'before' names no "
            + "stroke of the document, for example because it was pruned.")
    @GetMapping("/strokes")
    public List<HistoryViews.Stroke> strokes(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @Parameter(description = "The document id.") @NotNull @PathVariable("documentId") final UUID documentId,
            @Parameter(description = "Only strokes made by the agent with this connection id; absent for strokes with "
                    + "or without an agent.")
            @Nullable @RequestParam(name = "agent", required = false) final UUID agent,
            @Parameter(description = "The id of the last entry of the previous page; only older entries follow.")
            @Nullable @RequestParam(name = "before", required = false) final UUID before,
            @Parameter(description = "The page size: 1 to 1000, 50 if absent.") @Nullable
            @RequestParam(name = "limit", required = false) final Integer limit) {
        return this.history.strokes(projectId, documentId, agent, before, limit, this.currentUser.require());
    }

    /**
     * Returns the cells a grid stroke changed, before and after it.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param strokeId   the journal entry's id
     * @return the cells
     */
    @NotNull
    @Operation(summary = "Returns the cells a grid stroke changed", description = "Returns every cell a paint, fill "
            + "or clear stroke changed: each cell its slices wrote, as it was just before the stroke first wrote it "
            + "and as its last write left it. The cells are read from the part states the stroke's own slices wrote, "
            + "never by a time; cells others wrote between its slices are not listed. A client restores the stroke by "
            + "writing each value back where the cell still holds the value after it, so later edits stay. Each "
            + "person may read about one stroke a second, twenty at once.")
    @ApiResponse(responseCode = "200", description = "The cells.")
    @ApiResponse(responseCode = "404", description = "The project, the document or the stroke does not exist, or the "
            + "user may not see it.")
    @ApiResponse(responseCode = "409", description = "The stroke changed objects, or was recorded before the journal "
            + "marked its states.")
    @ApiResponse(responseCode = "410", description = "The stroke is older than a day, after which its states are "
            + "thinned; its cells can no longer be read exactly.")
    @ApiResponse(responseCode = "422", description = "The stroke wrote more than 64 chunks, or a chunk changed too "
            + "often while it was painted.")
    @ApiResponse(responseCode = "429", description = "The person read too many strokes' cells just now.")
    @GetMapping("/strokes/{strokeId}/cells")
    public HistoryViews.StrokeCells strokeCells(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @Parameter(description = "The document id.") @NotNull @PathVariable("documentId") final UUID documentId,
            @Parameter(description = "The stroke's journal entry id.") @NotNull @PathVariable("strokeId")
            final UUID strokeId) {
        return this.history.strokeCells(projectId, documentId, strokeId, this.currentUser.require());
    }

    /**
     * Returns who changed each property at or below a path last.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param prefix     only properties at or below this path, or {@code null} for the whole content
     * @return the latest change per property path
     */
    @NotNull
    @Operation(summary = "Returns the latest change per property", description = "Returns, for every property at or "
            + "below a path that has a recorded change, who changed it last and when, as an object whose keys are "
            + "the property paths in ascending order. Properties without a recorded change, such as those "
            + "unchanged since the document was created, are missing. Views use it for a one-glance \"last "
            + "changed by\" and to find the user's own changes. " + PATH_FORMAT)
    @ApiResponse(responseCode = "200", description = "The latest change per property path; empty if there is none.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist, or the user is "
            + "no member of the project.")
    @ApiResponse(responseCode = "422", description = "The path is malformed or longer than 512 characters.")
    @GetMapping("/latest")
    public Map<String, HistoryViews.LastChange> latest(
            @Parameter(description = "The project id.") @NotNull @PathVariable("projectId") final UUID projectId,
            @Parameter(description = "The document id.") @NotNull @PathVariable("documentId") final UUID documentId,
            @Parameter(description = "Only properties at or below this path; absent or empty for the whole "
                    + "content.", example = "/entries")
            @Nullable @RequestParam(name = "prefix", required = false) final String prefix) {
        return this.history.latest(projectId, documentId, prefix, this.currentUser.require());
    }
}
