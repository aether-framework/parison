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

package de.splatgames.parison.server.content.entry.web.v1;

import de.splatgames.parison.server.common.names.PathProblem;
import de.splatgames.parison.server.content.entry.service.EntryMoves;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Moves and deletes several folders, documents and files of a project as one change, as the explorer does with a
 * selection.
 *
 * <p>Every entry is checked as a single change of it would be; one refusal refuses the whole request, nothing
 * changes, and the problem document names the entry in the members {@code entry} and {@code id}. A folder, document
 * or file the person cannot see answers {@code 404}, the same as one that does not exist.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see EntryMoves
 * @see FolderService#deleteEntries(UUID, List, de.splatgames.parison.server.identity.account.persistence.UserEntity)
 */
@Tag(name = "Folders", description = "The folder tree of a project: folders the team creates, with documents of any "
        + "module inside them.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/entries", produces = MediaType.APPLICATION_JSON_VALUE)
public class EntryController {

    /**
     * Moves several entries.
     */
    @NotNull
    private final EntryMoves moves;

    /**
     * Deletes several entries and undoes it.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param moves       moves several entries
     * @param folders     deletes several entries and undoes it
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public EntryController(@NotNull final EntryMoves moves,
                           @NotNull final FolderService folders,
                           @NotNull final CurrentUser currentUser) {
        this.moves = Objects.requireNonNull(moves, "moves");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Moves several entries as one change.
     *
     * @param projectId the project id
     * @param body      the moves
     * @return every entry after the move
     */
    @NotNull
    @Operation(summary = "Moves several entries as one change", description = "Moves folders, documents and kept "
            + "files, mixed, each into its own folder or to the top of the project, in the order given. All of them "
            + "move, or none does: each move is checked as a single move would be, against the moves before it, and "
            + "the first refusal rolls everything back and names the entry in the problem members entry and id. The "
            + "answer gives each entry's folder before (from) and after and its new version; sending the folders "
            + "before back with the new versions undoes the change. The project's activity records every move.")
    @ApiResponse(responseCode = "200", description = "Every entry after the move, in the order of the request.")
    @ApiResponse(responseCode = "403", description = "The role is below EDITOR, the person may not change an entry or "
            + "the folder it goes into, or a move would show an entry to more people.")
    @ApiResponse(responseCode = "404", description = "The project, an entry or a target folder does not exist.")
    @ApiResponse(responseCode = "409", description = "An entry changed since the client read it "
            + "(urn:parison:problem:version-conflict), its name is taken where it goes, also by an entry moved "
            + "before it (urn:parison:problem:name-taken), or a folder would go into itself "
            + "(urn:parison:problem:move-cycle).")
    @ApiResponse(responseCode = "422", description = "The list is empty, longer than 500 or names an entry twice, an "
            + "entry has an unknown kind or no id or version, or a move would break the path limits "
            + "(urn:parison:problem:path-limit). " + PathProblem.MEMBERS)
    @PostMapping(path = "/moves", consumes = MediaType.APPLICATION_JSON_VALUE)
    public FolderViews.EntriesMoved move(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                         final UUID projectId,
                                         @NotNull @RequestBody final FolderViews.MoveEntries body) {
        return this.moves.move(projectId, body.moves() == null ? List.of() : body.moves(),
                this.currentUser.require());
    }

    /**
     * Deletes several entries as one deletion.
     *
     * @param projectId the project id
     * @param body      what to delete
     * @return what went, with the id that undoes it
     */
    @NotNull
    @Operation(summary = "Deletes several entries as one deletion", description = "Deletes folders, each with "
            + "everything inside it, documents and files, mixed, as one deletion. Everything is checked first: "
            + "the person must see every entry and may change it and everything inside a folder, and every version "
            + "must be the one the client read; one refusal deletes nothing and names the entry in the problem "
            + "members entry and id. An entry inside a folder that is deleted too goes with that folder. Folders, "
            + "documents and files keep their ids, versions, access rules and history, and one undo with the "
            + "deletion id in the answer brings all of them back, for a day.")
    @ApiResponse(responseCode = "200", description = "What went, with the id that undoes it.")
    @ApiResponse(responseCode = "403", description = "The role is below EDITOR, or the person may not change an entry "
            + "or something inside a folder.")
    @ApiResponse(responseCode = "404", description = "The project or an entry does not exist.")
    @ApiResponse(responseCode = "409", description = "An entry changed since the client read it "
            + "(urn:parison:problem:version-conflict), or documents outside the deletion use a file of it "
            + "(urn:parison:problem:file-in-use; the member files names each such file with the documents the "
            + "person sees that use it). An owner or administrator may delete anyway with force. Or documents outside "
            + "the deletion are built on a document of it, as characters are on an archetype "
            + "(urn:parison:problem:document-in-use; the member documents names each such document with those the "
            + "person sees that are built on it and what would become of each). Sent again with their ids in "
            + "confirmedUsers, the deletion lets each of them keep what it was given; the undo takes that back. "
            + "When that is not possible, documents is empty and the member reason says why: texts-in-trash if the "
            + "document with the texts they would keep was deleted, or cannot-take-over.")
    @ApiResponse(responseCode = "422", description = "The list is empty, longer than 500 or names an entry twice, or "
            + "an entry has an unknown kind or no id or version.")
    @ApiResponse(responseCode = "503", description = "The server is still finding where the project's files are used "
            + "after a start; the Retry-After header says when to try again.")
    @PostMapping(path = "/deletions", consumes = MediaType.APPLICATION_JSON_VALUE)
    public FolderViews.EntriesDeleted delete(@Parameter(description = "The project id.") @NotNull
                                             @PathVariable("projectId")
                                             final UUID projectId,
                                             @NotNull @RequestBody final FolderViews.DeleteEntries body) {
        return this.folders.deleteEntries(projectId, body.entries() == null ? List.of() : body.entries(),
                Boolean.TRUE.equals(body.force()), body.confirmedUsers(), this.currentUser.require());
    }

    /**
     * Undoes a deletion of several entries.
     *
     * @param projectId  the project id
     * @param deletionId the deletion id
     * @return what came back
     */
    @NotNull
    @Operation(summary = "Undoes a deletion of several entries", description = "Brings back every folder, document "
            + "and file the deletion took, with their ids, versions, access rules and history. Each comes back "
            + "into the folder it was in; if that folder is gone, at the top; if its name was taken meanwhile, with "
            + "a number added. Only the person who deleted them, or an owner or administrator, can undo it, once, for "
            + "a day.")
    @ApiResponse(responseCode = "200", description = "What came back.")
    @ApiResponse(responseCode = "403", description = "The person may no longer change a folder something comes back "
            + "into, or, not being an owner or administrator, would bring something back at the top out of a folder "
            + "that was seen only by some people and is gone.")
    @ApiResponse(responseCode = "404", description = "The project or the deletion does not exist, was undone, is "
            + "older than a day, belongs to someone else, or is the deletion of one folder (undone at "
            + "/folders/deletions/{deletionId}/undo).")
    @PostMapping("/deletions/{deletionId}/undo")
    public FolderViews.EntriesRestored undo(@Parameter(description = "The project id.") @NotNull
                                            @PathVariable("projectId")
                                            final UUID projectId,
                                            @Parameter(description = "The deletion id from the answer to the "
                                                    + "deletion.")
                                            @NotNull @PathVariable("deletionId") final UUID deletionId) {
        return this.folders.undoEntries(projectId, deletionId, this.currentUser.require());
    }
}
