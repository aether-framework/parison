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

package de.splatgames.parison.server.content.folder.web.v1;

import de.splatgames.parison.server.common.names.PathProblem;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URI;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * The folder tree of a project, access per folder, and the limits on exported paths.
 *
 * <p>A folder or project the person cannot see answers {@code 404}, the same as one that does not exist, so nobody
 * learns of a folder hidden from them.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see FolderService
 */
@Tag(name = "Folders", description = "The folder tree of a project: folders the team creates, with documents of any "
        + "module inside them.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}", produces = MediaType.APPLICATION_JSON_VALUE)
public class FolderController {

    /**
     * Changes the tree.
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
     * @param folders     changes the tree
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public FolderController(@NotNull final FolderService folders, @NotNull final CurrentUser currentUser) {
        this.folders = Objects.requireNonNull(folders, "folders");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists the folders the person sees.
     *
     * @param projectId the project id
     * @return the tree
     */
    @NotNull
    @Operation(summary = "Lists the folders of a project", description = "Returns the folders the person sees, in id "
            + "order, each with its parent; documents name their folder in DocumentSummary.folder, so the client "
            + "builds the tree from both lists and sorts it as it shows it (folders first, then documents, by "
            + "name). A folder the person may not see is left out with everything below it, and so are the "
            + "documents inside. canChange says where the person may create and change things. The limits say "
            + "how deep and how long exported paths may be.")
    @ApiResponse(responseCode = "200", description = "The tree.")
    @ApiResponse(responseCode = "404", description = "The project does not exist.")
    @GetMapping("/folders")
    public FolderViews.Tree tree(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                 final UUID projectId) {
        return this.folders.tree(projectId, this.currentUser.require());
    }

    /**
     * Creates a folder.
     *
     * @param projectId the project id
     * @param body      the parent and the name
     * @return the new folder, with its location
     */
    @NotNull
    @Operation(summary = "Creates a folder", description = "Creates an empty folder at the top of the project or in "
            + "another folder. Empty folders are kept. The project's activity records it.")
    @ApiResponse(responseCode = "201", description = "The new folder; the Location header points to the tree.")
    @ApiResponse(responseCode = "403", description = "The role is below EDITOR, or the parent folder admits only "
            + "some people to changes.")
    @ApiResponse(responseCode = "404", description = "The project or the parent folder does not exist.")
    @ApiResponse(responseCode = "409", description = "The name is taken in the parent folder "
            + "(urn:parison:problem:name-taken).")
    @ApiResponse(responseCode = "422", description = "The name is missing or invalid, or the folder would be nested "
            + "deeper or on a longer exported path than the project's limits allow "
            + "(urn:parison:problem:path-limit). " + PathProblem.MEMBERS)
    @PostMapping(path = "/folders", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<FolderViews.Folder> create(@Parameter(description = "The project id.") @NotNull
                                                     @PathVariable("projectId") final UUID projectId,
                                                     @NotNull @RequestBody final FolderViews.Create body) {
        final FolderViews.Folder created = this.folders.create(projectId, body.parent(), body.name(),
                this.currentUser.require());
        return ResponseEntity.created(URI.create("/api/v1/projects/" + projectId + "/folders")).body(created);
    }

    /**
     * Renames or moves a folder.
     *
     * @param projectId the project id
     * @param folderId  the folder id
     * @param body      the new name and parent, and the version
     * @return the folder after the change
     */
    @NotNull
    @Operation(summary = "Renames or moves a folder", description = "Renames the folder, moves it into another "
            + "folder or to the top, or both, as one change; everything inside moves with it and keeps its id. "
            + "To undo, send the old name or parent with the new version. The project's activity records the rename "
            + "and the move. Moving a folder out from under a folder that only some people see needs an owner or "
            + "administrator of the project, since it shows the folder to more people.")
    @ApiResponse(responseCode = "200", description = "The folder after the change.")
    @ApiResponse(responseCode = "403", description = "The person may not change the folder or the new parent, or the "
            + "move would show the folder to more people.")
    @ApiResponse(responseCode = "404", description = "The project, the folder or the new parent does not exist.")
    @ApiResponse(responseCode = "409", description = "The folder changed since the client read it "
            + "(urn:parison:problem:version-conflict), the name is taken (urn:parison:problem:name-taken), or the "
            + "new parent is the folder itself or inside it (urn:parison:problem:move-cycle).")
    @ApiResponse(responseCode = "422", description = "The name or version is invalid, or the folder or something "
            + "inside it would break the path limits (urn:parison:problem:path-limit). " + PathProblem.MEMBERS)
    @PatchMapping(path = "/folders/{folderId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public FolderViews.Folder change(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                     final UUID projectId,
                                     @Parameter(description = "The folder id.") @NotNull @PathVariable("folderId")
                                     final UUID folderId,
                                     @NotNull @RequestBody final FolderViews.Change body) {
        final JsonNode parent = body.parent();
        return this.folders.change(projectId, folderId, body.name(), parent != null, folderOf(parent),
                body.version(), this.currentUser.require());
    }

    /**
     * Counts what a folder holds.
     *
     * @param projectId the project id
     * @param folderId  the folder id
     * @return the counts
     */
    @NotNull
    @Operation(summary = "Counts what a folder holds", description = "Counts the documents and files in the "
            + "folder and below it and the folders below it, as far as the person sees them, so the delete dialog "
            + "can name how much goes.")
    @ApiResponse(responseCode = "200", description = "The counts.")
    @ApiResponse(responseCode = "404", description = "The project or the folder does not exist.")
    @GetMapping("/folders/{folderId}/contents")
    public FolderViews.Contents contents(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                         final UUID projectId,
                                         @Parameter(description = "The folder id.") @NotNull @PathVariable("folderId")
                                         final UUID folderId) {
        return this.folders.contents(projectId, folderId, this.currentUser.require());
    }

    /**
     * Deletes a folder.
     *
     * @param projectId the project id
     * @param folderId  the folder id
     * @param mode      what happens to the contents
     * @param version   the folder's version the client read
     * @param force     whether to delete files inside that documents outside use
     * @return what happened, with the id that undoes it
     */
    @NotNull
    @Operation(summary = "Deletes a folder", description = "Deletes the folder. With mode KEEP, the default, its "
            + "documents and folders move to the folder above; a name taken there gets a number added, such as "
            + "\"Harbor (2)\", and the answer lists every rename. With mode EVERYTHING, everything inside is "
            + "deleted too. Either can be undone for a day with the deletion id in the answer. Deleting a folder "
            + "that holds something the person may not change is refused; keeping the contents of a folder that "
            + "only some people see needs an owner or administrator of the project.")
    @ApiResponse(responseCode = "200", description = "What the deletion did.")
    @ApiResponse(responseCode = "403", description = "The person may not change the folder or something inside it, "
            + "or keeping its contents would show them to more people.")
    @ApiResponse(responseCode = "404", description = "The project or the folder does not exist.")
    @ApiResponse(responseCode = "409", description = "The folder changed since the client read it, or, with mode "
            + "EVERYTHING, documents outside the folder use a file inside it (urn:parison:problem:file-in-use; the "
            + "member files names each such file with the documents the person sees that use it). An owner or "
            + "administrator may delete anyway with force=true. Documents outside the folder that take their "
            + "content from one inside it refuse it as well (urn:parison:problem:document-in-use; the member "
            + "documents names them); delete the folder through POST /entries/deletions to agree to it.")
    @ApiResponse(responseCode = "422", description = "The mode is unknown or the version is missing.")
    @ApiResponse(responseCode = "503", description = "The server is still finding where the project's files are used "
            + "after a start; the Retry-After header says when to try again.")
    @DeleteMapping("/folders/{folderId}")
    public FolderViews.Deleted delete(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                      final UUID projectId,
                                      @Parameter(description = "The folder id.") @NotNull @PathVariable("folderId")
                                      final UUID folderId,
                                      @Parameter(description = "KEEP to move the contents to the folder above, "
                                              + "EVERYTHING to delete them too; KEEP when absent.")
                                      @Nullable @RequestParam(name = "mode", required = false) final String mode,
                                      @Parameter(description = "The folder's version the client read.")
                                      @Nullable @RequestParam(name = "version", required = false) final Long version,
                                      @Parameter(description = "With EVERYTHING, delete files inside that documents "
                                              + "outside use; only for owners and administrators.")
                                      @RequestParam(name = "force", defaultValue = "false") final boolean force) {
        return this.folders.delete(projectId, folderId, mode, version, force, this.currentUser.require());
    }

    /**
     * Undoes a folder deletion.
     *
     * @param projectId  the project id
     * @param deletionId the deletion id
     * @return the folder, back again
     */
    @NotNull
    @Operation(summary = "Undoes a folder deletion", description = "Brings back a deleted folder with its id and "
            + "access rules. After KEEP, what moved out moves back if it is still in the folder above, with its "
            + "name before; after EVERYTHING, every folder and document comes back with its id, versions and "
            + "history. If the folder above was deleted meanwhile, the folder comes back at the top; if its name "
            + "was taken, with a number added. Only the person who deleted it, or an owner or administrator, can "
            + "undo it, once, for a day.")
    @ApiResponse(responseCode = "200", description = "The folder, back again.")
    @ApiResponse(responseCode = "403", description = "The person may no longer change the folder above, or, not "
            + "being an owner or administrator, would bring the folder back at the top out of a folder above that "
            + "was seen only by some people and is gone.")
    @ApiResponse(responseCode = "404", description = "The project or the deletion does not exist, was undone, is "
            + "older than a day, or belongs to someone else.")
    @PostMapping("/folders/deletions/{deletionId}/undo")
    public FolderViews.Restored undo(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                     final UUID projectId,
                                     @Parameter(description = "The deletion id from the answer to the deletion.")
                                     @NotNull @PathVariable("deletionId") final UUID deletionId) {
        return this.folders.undo(projectId, deletionId, this.currentUser.require());
    }

    /**
     * Returns who sees and who changes a folder.
     *
     * @param projectId the project id
     * @param folderId  the folder id
     * @return the folder's access
     */
    @NotNull
    @Operation(summary = "Returns a folder's access", description = "Returns who sees and who changes the folder, and "
            + "which folders above restrict it too. Only owners and administrators of the project manage access.")
    @ApiResponse(responseCode = "200", description = "The access.")
    @ApiResponse(responseCode = "403", description = "The role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project or the folder does not exist.")
    @GetMapping("/folders/{folderId}/access")
    public FolderViews.Access access(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                     final UUID projectId,
                                     @Parameter(description = "The folder id.") @NotNull @PathVariable("folderId")
                                     final UUID folderId) {
        return this.folders.accessOf(projectId, folderId, this.currentUser.require());
    }

    /**
     * Sets who sees and who changes a folder.
     *
     * @param projectId the project id
     * @param folderId  the folder id
     * @param body      the restrictions and the version
     * @return the folder's access after the change
     */
    @NotNull
    @Operation(summary = "Sets a folder's access", description = "Restricts who sees the folder, who changes it, or "
            + "both, to chosen teams and people; the rules hold for everything below it too and only narrow what "
            + "the project role allows. Owners and administrators of the project always see and change everything. "
            + "A restriction with no team and nobody leaves the folder to owners and administrators. Every change "
            + "is written to the security log.")
    @ApiResponse(responseCode = "200", description = "The access after the change.")
    @ApiResponse(responseCode = "403", description = "The role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project or the folder does not exist.")
    @ApiResponse(responseCode = "409", description = "The folder changed since the client read it.")
    @ApiResponse(responseCode = "422", description = "A team has no role in the project, a person cannot reach it, "
            + "or the version is missing.")
    @PutMapping(path = "/folders/{folderId}/access", consumes = MediaType.APPLICATION_JSON_VALUE)
    public FolderViews.Access setAccess(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                        final UUID projectId,
                                        @Parameter(description = "The folder id.") @NotNull @PathVariable("folderId")
                                        final UUID folderId,
                                        @NotNull @RequestBody final FolderViews.SetAccess body) {
        return this.folders.setAccess(projectId, folderId, body.view(), body.change(), body.version(),
                this.currentUser.require());
    }

    /**
     * Returns the limits on exported paths.
     *
     * @param projectId the project id
     * @return the limits
     */
    @NotNull
    @Operation(summary = "Returns the path limits", description = "Returns how deep folders may be nested and how "
            + "long an exported path may be, and whether the project lifted these limits.")
    @ApiResponse(responseCode = "200", description = "The limits.")
    @ApiResponse(responseCode = "404", description = "The project does not exist.")
    @GetMapping("/path-limits")
    public FolderViews.Limits limits(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                     final UUID projectId) {
        return this.folders.limits(projectId, this.currentUser.require());
    }

    /**
     * Lifts the limits on exported paths, or makes them apply again.
     *
     * @param projectId the project id
     * @param body      whether to lift them, and the acknowledgment
     * @return the limits after the change
     */
    @NotNull
    @Operation(summary = "Lifts or restores the path limits", description = "Lifts the limits, which needs the "
            + "acknowledgment that an export may then fail to unpack on Windows, or makes them apply again, which "
            + "only works while nothing in the project breaks them (see the violations). Written to the security "
            + "log.")
    @ApiResponse(responseCode = "200", description = "The limits after the change.")
    @ApiResponse(responseCode = "403", description = "The role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = "The project does not exist.")
    @ApiResponse(responseCode = "409", description = "Something breaks the limits, so they cannot apply again "
            + "(urn:parison:problem:path-limit). " + PathProblem.MEMBERS)
    @ApiResponse(responseCode = "422", description = "lifted is missing, or lifting was not acknowledged.")
    @PutMapping(path = "/path-limits", consumes = MediaType.APPLICATION_JSON_VALUE)
    public FolderViews.Limits setLimits(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                        final UUID projectId,
                                        @NotNull @RequestBody final FolderViews.SetLimits body) {
        if (body.lifted() == null) {
            throw ApiException.invalid("Say whether to lift the limits: send lifted true or false");
        }
        return this.folders.setLimits(projectId, body.lifted(), Boolean.TRUE.equals(body.acknowledged()),
                this.currentUser.require());
    }

    /**
     * Lists what breaks the limits on exported paths.
     *
     * @param projectId the project id
     * @return the folders, documents and files beyond the limits
     */
    @NotNull
    @Operation(summary = "Lists what breaks the path limits", description = "Lists the folders, documents and "
            + "files the person sees whose exported path is too deep or too long, ordered by that path, so the "
            + "limits can apply again once each is renamed or moved. Empty while the limits apply, since changes "
            + "beyond them are refused.")
    @ApiResponse(responseCode = "200", description = "The violations.")
    @ApiResponse(responseCode = "404", description = "The project does not exist.")
    @GetMapping("/path-limits/violations")
    public List<FolderViews.Violation> violations(@Parameter(description = "The project id.") @NotNull
                                                  @PathVariable("projectId")
                                                  final UUID projectId) {
        return this.folders.violations(projectId, this.currentUser.require());
    }

    /**
     * Reads a folder id of a request body that may also be JSON {@code null}.
     *
     * @param value the value, or {@code null} if the body has none
     * @return the folder id, or {@code null} for JSON {@code null} or no value
     * @throws ApiException with status 422 if the value is neither {@code null} nor a UUID text
     */
    @Nullable
    public static UUID folderOf(@Nullable final JsonNode value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isString()) {
            throw ApiException.invalid("The folder must be a folder id or null; it is " + value);
        }
        try {
            return UUID.fromString(value.asString());
        } catch (final IllegalArgumentException exception) {
            throw ApiException.invalid("\"" + value.asString() + "\" is not a folder id");
        }
    }
}
