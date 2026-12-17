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

package de.splatgames.parison.server.content.comment.web.v1;

import de.splatgames.parison.server.content.asset.dto.AssetViews;
import de.splatgames.parison.server.content.asset.service.AssetService;
import de.splatgames.parison.server.content.comment.dto.CommentViews;
import de.splatgames.parison.server.content.comment.service.CommentService;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URI;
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
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/**
 * Serves the comments on a document below {@code /api/v1/projects/{projectId}/documents/{documentId}/comments}.
 *
 * <p>{@link CommentService} has the rules. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Comments", description = "Comments on documents: threads of a first comment and replies, open or "
        + "resolved, each about the whole document or pinned to a place inside it that the document's module "
        + "defines, such as a region of a map with the view it was seen in. Images are files of the project, so a "
        + "file's \"used in\" names the document. Whoever sees a document reads its comments; the project role "
        + "COMMENTER and above writes them. People who have the document open hear of every change on the live "
        + "channel as a message comments with the thread's id, and read the thread again here.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/documents/{documentId}/comments",
        produces = MediaType.APPLICATION_JSON_VALUE)
public class CommentController {

    /**
     * The answer to a document the person cannot see.
     */
    private static final String HIDDEN = "The project or the document does not exist, the person is no member, or the "
            + "document sits in a folder the person does not see.";

    /**
     * The answer to a change by someone who may not comment.
     */
    private static final String NO_COMMENTER = "The person's project role is below COMMENTER.";

    /**
     * The answer to a change while the document's module is off.
     */
    private static final String MODULE_OFF = "The document's module is not installed or turned off in the project "
            + "(urn:parison:problem:module-missing); its comments are read only until it is on again.";

    /**
     * Applies the rules.
     */
    @NotNull
    private final CommentService comments;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param comments    applies the rules
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public CommentController(@NotNull final CommentService comments, @NotNull final CurrentUser currentUser) {
        this.comments = Objects.requireNonNull(comments, "comments");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists the threads of a document.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param state      which threads: open, resolved or all
     * @return the threads
     */
    @NotNull
    @Operation(summary = "Lists a document's comments", description = "Returns the threads of comments on the "
            + "document, each with its replies, its anchor in the current data version of its module where the "
            + "module can migrate it, and its images with the paths of their bytes: everything an agent needs to work "
            + "through the open comments of a map, in one call. Open threads come first, then resolved ones, each "
            + "part in the order the threads were started.")
    @ApiResponse(responseCode = "200", description = "The threads, with the number of open and resolved threads of "
            + "the document.")
    @ApiResponse(responseCode = "404", description = HIDDEN)
    @ApiResponse(responseCode = "422", description = "The state is not open, resolved or all.")
    @GetMapping
    public CommentViews.Threads list(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                     final UUID projectId,
                                     @Parameter(description = "The document id.") @NotNull @PathVariable("documentId")
                                     final UUID documentId,
                                     @Parameter(description = "Which threads: open (the default), resolved or all.")
                                     @Nullable @RequestParam(name = "state", required = false) final String state) {
        return this.comments.list(projectId, documentId, state, this.currentUser.require());
    }

    /**
     * Returns one thread.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param threadId   the thread id
     * @return the thread
     */
    @NotNull
    @Operation(summary = "Returns a thread of comments", description = "Returns one thread with its replies, as the "
            + "list does; a browser reads it again when the live channel says it changed.")
    @ApiResponse(responseCode = "200", description = "The thread.")
    @ApiResponse(responseCode = "404", description = HIDDEN + " Or the document has no such thread.")
    @GetMapping("/{threadId}")
    public CommentViews.CommentThread thread(@Parameter(description = "The project id.") @NotNull
                                             @PathVariable("projectId")
                                      final UUID projectId,
                                      @Parameter(description = "The document id.") @NotNull @PathVariable("documentId")
                                      final UUID documentId,
                                      @Parameter(description = "The thread id.") @NotNull @PathVariable("threadId")
                                      final UUID threadId) {
        return this.comments.thread(projectId, documentId, threadId, this.currentUser.require());
    }

    /**
     * Starts a thread.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param request    the first comment
     * @return the new thread
     */
    @NotNull
    @Operation(summary = "Starts a thread of comments", description = "Writes the first comment of a new thread, "
            + "about the whole document or, with an anchor, about a place in it. The anchor's type is the one the "
            + "document's type declares; an older data version of it is migrated first, and the data must pass the "
            + "module's checks. Images are files the person sees that are images; attach a new picture first with "
            + "POST .../comments/attachments. The project's activity records it as COMMENT_ADDED.")
    @ApiResponse(responseCode = "201", description = "The new thread; Location names it.")
    @ApiResponse(responseCode = "403", description = NO_COMMENTER)
    @ApiResponse(responseCode = "404", description = HIDDEN)
    @ApiResponse(responseCode = "409", description = MODULE_OFF)
    @ApiResponse(responseCode = "422", description = "The text is missing, blank or longer than 10,000 characters; "
            + "the anchor is not taken (the type declares none, another type, a version the module cannot migrate, "
            + "data its checks refuse, or more than 256 KiB); an image is no file the person sees, no image, or more "
            + "than 8; or the document's comments are at the server's bounds (20,000 comments and 16,000,000 "
            + "characters of text and anchors together by default, set by parison.comments.max-per-document and "
            + "parison.comments.max-text-per-document).")
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CommentViews.CommentThread> create(@Parameter(description = "The project id.") @NotNull
                                                      @PathVariable("projectId") final UUID projectId,
                                                      @Parameter(description = "The document id.") @NotNull
                                                      @PathVariable("documentId") final UUID documentId,
                                                      @NotNull @RequestBody final CommentViews.NewThread request) {
        final CommentViews.CommentThread thread = this.comments.create(projectId, documentId, request,
                this.currentUser.require());
        return ResponseEntity.created(URI.create("/api/v1/projects/" + projectId + "/documents/" + documentId
                + "/comments/" + thread.id())).body(thread);
    }

    /**
     * Replies to a thread.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param threadId   the thread id
     * @param request    the reply
     * @return the thread with the reply
     */
    @NotNull
    @Operation(summary = "Replies to a thread", description = "Adds a reply to a thread, open or resolved; a reply "
            + "leaves the state as it is. The project's activity records it as COMMENT_REPLIED.")
    @ApiResponse(responseCode = "200", description = "The thread with the reply last.")
    @ApiResponse(responseCode = "403", description = NO_COMMENTER)
    @ApiResponse(responseCode = "404", description = HIDDEN + " Or the document has no such thread.")
    @ApiResponse(responseCode = "409", description = MODULE_OFF)
    @ApiResponse(responseCode = "422", description = "The text or the images are refused, as for a new thread.")
    @PostMapping(path = "/{threadId}/replies", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CommentViews.CommentThread reply(@Parameter(description = "The project id.") @NotNull
                                            @PathVariable("projectId")
                                     final UUID projectId,
                                     @Parameter(description = "The document id.") @NotNull @PathVariable("documentId")
                                     final UUID documentId,
                                     @Parameter(description = "The thread id.") @NotNull @PathVariable("threadId")
                                     final UUID threadId,
                                     @NotNull @RequestBody final CommentViews.Text request) {
        return this.comments.reply(projectId, documentId, threadId, request, this.currentUser.require());
    }

    /**
     * Resolves a thread.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param threadId   the thread id
     * @return the resolved thread
     */
    @NotNull
    @Operation(summary = "Resolves a thread", description = "Marks a thread as done. Anyone who may comment resolves "
            + "any thread; resolving a resolved thread changes nothing. The project's activity records it as "
            + "COMMENT_RESOLVED.")
    @ApiResponse(responseCode = "200", description = "The thread, resolved.")
    @ApiResponse(responseCode = "403", description = NO_COMMENTER)
    @ApiResponse(responseCode = "404", description = HIDDEN + " Or the document has no such thread.")
    @ApiResponse(responseCode = "409", description = MODULE_OFF)
    @PostMapping("/{threadId}/resolve")
    public CommentViews.CommentThread resolve(@Parameter(description = "The project id.") @NotNull
                                              @PathVariable("projectId")
                                       final UUID projectId,
                                       @Parameter(description = "The document id.") @NotNull @PathVariable("documentId")
                                       final UUID documentId,
                                       @Parameter(description = "The thread id.") @NotNull @PathVariable("threadId")
                                       final UUID threadId) {
        return this.comments.resolve(projectId, documentId, threadId, true, this.currentUser.require());
    }

    /**
     * Reopens a thread.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param threadId   the thread id
     * @return the open thread
     */
    @NotNull
    @Operation(summary = "Reopens a thread", description = "Marks a resolved thread as open again; reopening an open "
            + "thread changes nothing. The project's activity records it as COMMENT_REOPENED.")
    @ApiResponse(responseCode = "200", description = "The thread, open.")
    @ApiResponse(responseCode = "403", description = NO_COMMENTER)
    @ApiResponse(responseCode = "404", description = HIDDEN + " Or the document has no such thread.")
    @ApiResponse(responseCode = "409", description = MODULE_OFF)
    @PostMapping("/{threadId}/reopen")
    public CommentViews.CommentThread reopen(@Parameter(description = "The project id.") @NotNull
                                             @PathVariable("projectId")
                                      final UUID projectId,
                                      @Parameter(description = "The document id.") @NotNull @PathVariable("documentId")
                                      final UUID documentId,
                                      @Parameter(description = "The thread id.") @NotNull @PathVariable("threadId")
                                      final UUID threadId) {
        return this.comments.resolve(projectId, documentId, threadId, false, this.currentUser.require());
    }

    /**
     * Changes what one's own comment says.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param threadId   the thread id
     * @param commentId  the comment id
     * @param request    the new text and images
     * @return the thread after the change
     */
    @NotNull
    @Operation(summary = "Changes a comment", description = "Replaces the text of the person's own comment, and its "
            + "images when the body names them. The anchor of a thread never changes. The comment shows when it "
            + "was changed.")
    @ApiResponse(responseCode = "200", description = "The thread after the change.")
    @ApiResponse(responseCode = "403", description = "The person did not write the comment, or is below COMMENTER.")
    @ApiResponse(responseCode = "404", description = HIDDEN + " Or the thread has no such comment.")
    @ApiResponse(responseCode = "409", description = "The comment is deleted. Or: " + MODULE_OFF)
    @ApiResponse(responseCode = "422", description = "The text or the images are refused, as for a new thread, or the "
            + "longer text would take the document's comments beyond their bound of characters.")
    @PatchMapping(path = "/{threadId}/comments/{commentId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public CommentViews.CommentThread edit(@Parameter(description = "The project id.") @NotNull
                                           @PathVariable("projectId")
                                    final UUID projectId,
                                    @Parameter(description = "The document id.") @NotNull @PathVariable("documentId")
                                    final UUID documentId,
                                    @Parameter(description = "The thread id.") @NotNull @PathVariable("threadId")
                                    final UUID threadId,
                                    @Parameter(description = "The comment id.") @NotNull @PathVariable("commentId")
                                    final UUID commentId,
                                    @NotNull @RequestBody final CommentViews.Text request) {
        return this.comments.edit(projectId, documentId, threadId, commentId, request, this.currentUser.require());
    }

    /**
     * Deletes a comment.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param threadId   the thread id
     * @param commentId  the comment id
     * @return the thread after the deletion, or no content when the thread is gone
     */
    @NotNull
    @Operation(summary = "Deletes a comment", description = "Deletes a comment; its author, and owners and "
            + "administrators of the project, may. A reply goes. The first comment goes with its thread when no "
            + "reply remains; otherwise it stays as deleted, saying nothing, so the replies keep their place. A "
            + "thread whose deleted first comment loses its last reply goes.")
    @ApiResponse(responseCode = "200", description = "The thread after the deletion.")
    @ApiResponse(responseCode = "204", description = "The thread is gone.")
    @ApiResponse(responseCode = "403", description = "The person is not the author, an owner or an administrator.")
    @ApiResponse(responseCode = "404", description = HIDDEN + " Or the thread has no such comment, or it is deleted "
            + "already.")
    @ApiResponse(responseCode = "409", description = MODULE_OFF)
    @DeleteMapping("/{threadId}/comments/{commentId}")
    public ResponseEntity<CommentViews.CommentThread> delete(@Parameter(description = "The project id.") @NotNull
                                                      @PathVariable("projectId") final UUID projectId,
                                                      @Parameter(description = "The document id.") @NotNull
                                                      @PathVariable("documentId") final UUID documentId,
                                                      @Parameter(description = "The thread id.") @NotNull
                                                      @PathVariable("threadId") final UUID threadId,
                                                      @Parameter(description = "The comment id.") @NotNull
                                                      @PathVariable("commentId") final UUID commentId) {
        return this.comments.delete(projectId, documentId, threadId, commentId, this.currentUser.require())
                .map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
    }

    /**
     * Adds an image to attach to a comment.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param file       the image
     * @param name       the name to give it
     * @return the new file
     */
    @NotNull
    @Operation(summary = "Adds an image for a comment", description = "Adds an image to the project's files, in the "
            + "folder of the document, so a comment can show it: a sketch, a screenshot, a picture of the map as "
            + "someone saw it. Anyone who may comment on the document may add one there, without the right to change "
            + "the folder. The file takes the name given, or the file's own, numbered when it is taken. Show it in a "
            + "comment by its id.")
    @ApiResponse(responseCode = "201", description = "The new file.")
    @ApiResponse(responseCode = "403", description = NO_COMMENTER)
    @ApiResponse(responseCode = "404", description = HIDDEN)
    @ApiResponse(responseCode = "409", description = MODULE_OFF)
    @ApiResponse(responseCode = "413", description = "The file is larger than an image of a comment may be (8 MB by "
            + "default, set by parison.comments.max-attachment-size) or than one file may be "
            + "(urn:parison:problem:file-too-large).")
    @ApiResponse(responseCode = "422", description = "The name is invalid, the file is no image Parison shows (PNG, "
            + "JPEG, GIF, WebP), the image breaks the limits, or the path breaks the project's limits.")
    @PostMapping(path = "/attachments", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AssetViews.Asset> attach(@Parameter(description = "The project id.") @NotNull
                                                   @PathVariable("projectId") final UUID projectId,
                                                   @Parameter(description = "The document id.") @NotNull
                                                   @PathVariable("documentId") final UUID documentId,
                                                   @Parameter(description = "The image.") @NotNull
                                                   @RequestPart("file") final MultipartFile file,
                                                   @Parameter(description = "The name to give the file, with its "
                                                           + "extension; absent for the file's own.") @Nullable
                                                   @RequestParam(name = "name", required = false) final String name) {
        final String original = file.getOriginalFilename();
        final String chosen = name != null ? name : original == null ? "" : original.substring(Math.max(
                original.lastIndexOf('/'), original.lastIndexOf('\\')) + 1);
        final AssetViews.Asset added = this.comments.attach(projectId, documentId, chosen,
                new AssetService.Incoming(chosen, file::getInputStream), this.currentUser.require());
        return ResponseEntity.created(URI.create("/api/v1/projects/" + projectId + "/assets/" + added.id()
                + "/revisions")).body(added);
    }

    /**
     * Brings in threads from another tool.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param request    the threads
     * @return the ids of the new threads
     */
    @NotNull
    @Operation(summary = "Imports threads of comments", description = "Brings in threads from another tool with their "
            + "times, authors (members of the project, by login name) and states, all of them or none. Needs the "
            + "project role ADMIN. Resolved threads count as resolved by the importing person. The project's "
            + "activity records nothing; people who have the document open hear of it once.")
    @ApiResponse(responseCode = "201", description = "The ids of the new threads.")
    @ApiResponse(responseCode = "403", description = "The person's project role is below ADMIN.")
    @ApiResponse(responseCode = "404", description = HIDDEN)
    @ApiResponse(responseCode = "409", description = MODULE_OFF)
    @ApiResponse(responseCode = "422", description = "No threads or more than 2,000, more than 200 replies to a "
            + "thread, a time missing, in the future or before its thread's, an author who is no member, or a text, "
            + "anchor or image refused as for a new thread.")
    @PostMapping(path = "/import", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<CommentViews.Imported> importThreads(@Parameter(description = "The project id.") @NotNull
                                                               @PathVariable("projectId") final UUID projectId,
                                                               @Parameter(description = "The document id.") @NotNull
                                                               @PathVariable("documentId") final UUID documentId,
                                                               @NotNull @RequestBody
                                                               final CommentViews.Import request) {
        return ResponseEntity.status(201).body(this.comments.importThreads(projectId, documentId, request,
                this.currentUser.require()));
    }
}
