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

package de.splatgames.parison.server.content.comment.dto;

import de.splatgames.parison.server.content.history.dto.HistoryViews;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import tools.jackson.databind.JsonNode;

/**
 * The request and response bodies of the comment endpoints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.comment.web.v1.CommentController
 */
public final class CommentViews {

    /**
     * The description of an anchor, shared by the bodies that carry one.
     */
    private static final String ANCHOR = "Where in the document the thread points, in the form of a contributed "
            + "payload: {\"$payload\": \"<module id>:<name>\", \"version\": <data version>, \"data\": <the module's "
            + "data>}. Its type is the comment anchor the document's type declares, such as core.map:comment-region "
            + "for maps, whose data names the region, the layer and the view as it was. null for a thread about the "
            + "whole document.";

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private CommentViews() {
    }

    /**
     * The comments of a document, as one list of threads.
     *
     * @param document the document
     * @param open     how many threads of the document are open
     * @param resolved how many are resolved
     * @param threads  the threads the request asked for
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CommentThreads", description = "The comments on a document: the threads the request asked for, "
            + "and how many threads are open and resolved in all.")
    public record Threads(
            @Schema(description = "The document id.") @NotNull UUID document,
            @Schema(description = "How many threads of the document are open.", example = "12") int open,
            @Schema(description = "How many threads of the document are resolved.", example = "397") int resolved,
            @ArraySchema(arraySchema = @Schema(description = "The threads: open ones first, then resolved ones; "
                    + "within each, the oldest first, in the order people started them."))
            @NotNull @Unmodifiable List<CommentThread> threads) {

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException if a component or a thread is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Threads {
            Objects.requireNonNull(document, "document");
            threads = List.copyOf(threads);
        }
    }

    /**
     * A thread of comments: its first comment and the replies, with the place it points at and its state.
     *
     * @param id         the thread's id, which is the id of its first comment
     * @param document   the document
     * @param anchor     where in the document it points, or {@code null} for the whole document
     * @param resolved   whether it is resolved
     * @param resolvedAt when it was resolved, or {@code null} while it is open
     * @param resolvedBy who resolved it, or {@code null}
     * @param comments   the first comment and the replies
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CommentThread", description = "A thread of comments on a document: the first comment, which "
            + "carries the place it points at, and the replies, oldest first.")
    public record CommentThread(
            @Schema(description = "The thread id, the same as its first comment's id.") @NotNull UUID id,
            @Schema(description = "The document id.") @NotNull UUID document,
            @Schema(description = ANCHOR, nullable = true) @Nullable JsonNode anchor,
            @Schema(description = "Whether the thread is resolved.") boolean resolved,
            @Schema(description = "When it was resolved; null while it is open.", nullable = true)
            @Nullable Instant resolvedAt,
            @Schema(description = "Who resolved it; null while it is open or once the account is gone.",
                    nullable = true) @Nullable HistoryViews.Person resolvedBy,
            @ArraySchema(arraySchema = @Schema(description = "The first comment, then the replies in the order they "
                    + "were written."))
            @NotNull @Unmodifiable List<Comment> comments) {

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException if {@code id}, {@code document} or {@code comments} is {@code null}, or
         *                              {@code comments} holds {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public CommentThread {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(document, "document");
            comments = List.copyOf(comments);
        }
    }

    /**
     * One comment.
     *
     * @param id        the comment's id
     * @param author    who wrote it, or {@code null} once the account is gone
     * @param body      what it says; empty for a first comment kept as deleted
     * @param images    the images it shows
     * @param createdAt when it was written
     * @param editedAt  when its author last changed it, or {@code null}
     * @param deleted   whether it is a first comment deleted while replies remain
     * @param own       whether the person asking wrote it, and so may change it
     * @param canDelete whether the person asking may delete it
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "Comment", description = "One comment of a thread.")
    public record Comment(
            @Schema(description = "The comment id.") @NotNull UUID id,
            @Schema(description = "Who wrote it; null once the account is gone.", nullable = true)
            @Nullable HistoryViews.Person author,
            @Schema(description = "What it says, as plain text; line breaks are kept. Empty for a first comment "
                    + "deleted while replies remain.", example = "The bridge ends one tile short of the bank.")
            @NotNull String body,
            @ArraySchema(arraySchema = @Schema(description = "The images it shows, in the order they were added."))
            @NotNull @Unmodifiable List<Image> images,
            @Schema(description = "When it was written.") @NotNull Instant createdAt,
            @Schema(description = "When its author last changed it; null if never.", nullable = true)
            @Nullable Instant editedAt,
            @Schema(description = "Whether it is the first comment of a thread, deleted while replies remain: the "
                    + "thread keeps its place and state, the comment says nothing.") boolean deleted,
            @Schema(description = "Whether the person asking wrote it, and so may change it.") boolean own,
            @Schema(description = "Whether the person asking may delete it: its author, and owners and "
                    + "administrators of the project.") boolean canDelete) {

        /**
         * Validates and copies the components.
         *
         * @throws NullPointerException if a component other than {@code author} and {@code editedAt} is {@code null},
         *                              or {@code images} holds {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Comment {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(body, "body");
            images = List.copyOf(images);
            Objects.requireNonNull(createdAt, "createdAt");
        }
    }

    /**
     * An image a comment shows: a file of the project.
     *
     * @param asset     the file id
     * @param revision  the revision the comment pins, or {@code null} to show the current one
     * @param available whether the person asking sees the file; when not, nothing else is said about it
     * @param name      the file's name, or {@code null} when it is not available
     * @param mediaType what the shown revision is, or {@code null}
     * @param width     its width in pixels, or {@code null}
     * @param height    its height in pixels, or {@code null}
     * @param content   the path that hands out the shown revision's bytes, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CommentImage", description = "An image a comment shows: a file of the project, referred to by "
            + "its id, so the file's \"used in\" names the document.")
    public record Image(
            @Schema(description = "The file id.") @NotNull UUID asset,
            @Schema(description = "The revision the comment pins; null to show the file's current revision.",
                    nullable = true) @Nullable Integer revision,
            @Schema(description = "Whether the person asking sees the file. A file that is gone and a file in a "
                    + "folder they do not see are both unavailable, the same way, and nothing more is said.")
            boolean available,
            @Schema(description = "The file's name; null when unavailable.", example = "sketch.png", nullable = true)
            @Nullable String name,
            @Schema(description = "What the shown revision is; null when unavailable.", example = "image/png",
                    nullable = true) @Nullable String mediaType,
            @Schema(description = "Its width in pixels; null when unavailable.", nullable = true)
            @Nullable Integer width,
            @Schema(description = "Its height in pixels; null when unavailable.", nullable = true)
            @Nullable Integer height,
            @Schema(description = "The path of GET .../assets/{id}/revisions/{number}/content that hands out the "
                    + "shown revision's bytes; null when unavailable.", nullable = true,
                    example = "/api/v1/projects/7f0c…/assets/0193…/revisions/1/content") @Nullable String content) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code asset} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Image {
            Objects.requireNonNull(asset, "asset");
        }
    }

    /**
     * A file a new or changed comment shows.
     *
     * @param asset    the file id
     * @param revision the revision to pin, or {@code null} to show the current one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CommentImageRef", description = "A file of the project a comment shows: an image the person sees.")
    public record ImageRef(
            @Schema(description = "The file id.", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable UUID asset,
            @Schema(description = "The revision to pin, from 1; absent to show the file's current revision.",
                    nullable = true) @Nullable Integer revision) {
    }

    /**
     * The body that starts a thread.
     *
     * @param body   what the first comment says
     * @param anchor where in the document the thread points, or {@code null} for the whole document
     * @param images the images it shows, or {@code null} for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "NewCommentThread", description = "Starts a thread of comments on a document.")
    public record NewThread(
            @Schema(description = "What the first comment says: 1 to 10,000 characters of plain text, not only "
                    + "white space.", requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String body,
            @Schema(description = ANCHOR + " A version older than the type's current one is migrated first; the "
                    + "data must then pass the module's checks.", nullable = true) @Nullable JsonNode anchor,
            @ArraySchema(arraySchema = @Schema(description = "The images the comment shows, at most 8; each a file "
                    + "the person sees that is an image Parison shows. Absent for none.", nullable = true))
            @Nullable List<ImageRef> images) {
    }

    /**
     * A thread after a comment was written in it, and the comment that was written.
     *
     * @param thread  the thread as it is now
     * @param comment the id of the comment the write stored
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Written(@NotNull CommentThread thread, @NotNull UUID comment) {
    }

    /**
     * The body of a reply, and of a change to a comment.
     *
     * @param body   what the comment says
     * @param images the images it shows, or {@code null} for none on a reply and for no change on an edit
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CommentText", description = "What a reply says, or what a comment says after a change.")
    public record Text(
            @Schema(description = "1 to 10,000 characters of plain text, not only white space.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String body,
            @ArraySchema(arraySchema = @Schema(description = "The images the comment shows, at most 8, each a file "
                    + "the person sees that is an image. On a reply absent means none; on a change absent keeps the "
                    + "images as they are and an empty list removes them.", nullable = true))
            @Nullable List<ImageRef> images) {
    }

    /**
     * A thread brought in from another tool, with its times and state.
     *
     * @param body       what the first comment says
     * @param anchor     where in the document the thread points, or {@code null}
     * @param images     the images the first comment shows, or {@code null}
     * @param author     the login name of the first comment's author, a member of the project, or {@code null} for
     *                   the importing person
     * @param createdAt  when it was written
     * @param resolvedAt when it was resolved, or {@code null} for an open thread
     * @param replies    the replies, or {@code null} for none
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ImportedCommentThread", description = "A thread of comments brought in from another tool, with "
            + "its times, authors and state.")
    public record ImportedThread(
            @Schema(description = "What the first comment says, as for a new thread.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable String body,
            @Schema(description = ANCHOR, nullable = true) @Nullable JsonNode anchor,
            @ArraySchema(arraySchema = @Schema(description = "The images, as for a new thread.", nullable = true))
            @Nullable List<ImageRef> images,
            @Schema(description = "The login name of the author, a member of the project; absent for the importing "
                    + "person.", nullable = true) @Nullable String author,
            @Schema(description = "When it was written; not in the future.",
                    requiredMode = Schema.RequiredMode.REQUIRED) @Nullable Instant createdAt,
            @Schema(description = "When it was resolved, by the importing person; absent for an open thread. Not "
                    + "before createdAt.", nullable = true) @Nullable Instant resolvedAt,
            @ArraySchema(arraySchema = @Schema(description = "The replies, at most 200, each written after the "
                    + "first comment.", nullable = true)) @Nullable List<ImportedReply> replies) {
    }

    /**
     * A reply brought in from another tool.
     *
     * @param body      what it says
     * @param images    the images it shows, or {@code null}
     * @param author    the login name of its author, or {@code null} for the importing person
     * @param createdAt when it was written
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ImportedCommentReply", description = "A reply brought in from another tool.")
    public record ImportedReply(
            @Schema(description = "What it says, as for a reply.", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable String body,
            @ArraySchema(arraySchema = @Schema(description = "The images, as for a reply.", nullable = true))
            @Nullable List<ImageRef> images,
            @Schema(description = "The login name of the author, a member of the project; absent for the importing "
                    + "person.", nullable = true) @Nullable String author,
            @Schema(description = "When it was written.", requiredMode = Schema.RequiredMode.REQUIRED)
            @Nullable Instant createdAt) {
    }

    /**
     * The body of an import of threads.
     *
     * @param threads the threads
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CommentImport", description = "Threads brought in from another tool, all of them or none.")
    public record Import(
            @ArraySchema(arraySchema = @Schema(description = "The threads, 1 to 2,000.",
                    requiredMode = Schema.RequiredMode.REQUIRED)) @Nullable List<ImportedThread> threads) {
    }

    /**
     * What an import brought in.
     *
     * @param threads the ids of the new threads, in the order of the request
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "CommentImportResult", description = "What an import brought in.")
    public record Imported(
            @ArraySchema(arraySchema = @Schema(description = "The ids of the new threads, in the order of the "
                    + "request.")) @NotNull @Unmodifiable List<UUID> threads) {

        /**
         * Copies the ids.
         *
         * @throws NullPointerException if {@code threads} is or holds {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Imported {
            threads = List.copyOf(threads);
        }
    }
}
