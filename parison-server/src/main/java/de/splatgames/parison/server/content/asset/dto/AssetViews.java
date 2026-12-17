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

package de.splatgames.parison.server.content.asset.dto;

import de.splatgames.parison.server.content.reference.dto.ReferenceViews;
import de.splatgames.parison.server.identity.account.dto.AccountViews;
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
 * The request and response bodies of the file endpoints.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see de.splatgames.parison.server.content.asset.web.v1.AssetController
 */
public final class AssetViews {

    /**
     * Prevents instantiation; the class only groups the body types.
     */
    private AssetViews() {
    }

    /**
     * A file as the tree lists it.
     *
     * @param id        the file id
     * @param folder    the folder it sits in, or {@code null} at the top
     * @param name      its name with its extension
     * @param revision  the number of the revision it shows
     * @param revisions how many revisions it has
     * @param size      the current revision's size in bytes
     * @param mediaType what the current revision's bytes are
     * @param width     the image's width in pixels, or {@code null} for a file that is no image
     * @param height    the image's height in pixels, or {@code null}
     * @param frames    the image's frames, or {@code null}
     * @param durationMs the sound's length in milliseconds, or {@code null} for a file that is no sound
     * @param updatedAt when the file was added, last replaced, renamed or moved
     * @param version   the version to send with a change
     * @param canChange whether the person asking may replace, rename, move and delete it
     * @param usedBy    the documents the person asking sees that refer to the file, by id
     * @param sizeChange how a replacement or restore changed the size of an image documents show, in the answer of
     *                  that replacement or restore only; {@code null} otherwise
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "File", description = "A file in the project's tree: anything that is not a document. It keeps its "
            + "id when it is renamed, moved or replaced; each replacement adds a revision.")
    public record Asset(
            @Schema(description = "The file id; it never changes.") @NotNull UUID id,
            @Schema(description = "The folder it sits in; null at the top of the project.", nullable = true)
            @Nullable UUID folder,
            @Schema(description = "The name with its extension.", example = "forest_terrain.png") @NotNull String name,
            @Schema(description = "The number of the revision the file shows now; its content is at "
                    + "revisions/{revision}/content.", example = "2") int revision,
            @Schema(description = "How many revisions the file has.", example = "2") int revisions,
            @Schema(description = "The size of the current revision in bytes.", example = "18311") long size,
            @Schema(description = "What the current revision's bytes are, read from the bytes themselves: image/png, "
                    + "image/jpeg, image/gif, image/webp, audio/wav, audio/ogg, "
                    + "audio/mpeg, or application/octet-stream for anything else, SVG included.",
                    example = "image/png") @NotNull String mediaType,
            @Schema(description = "The image's width in pixels; null for a file that is no image.", nullable = true,
                    example = "256") @Nullable Integer width,
            @Schema(description = "The image's height in pixels; null for a file that is no image.", nullable = true,
                    example = "512") @Nullable Integer height,
            @Schema(description = "The image's frames, 1 for a still image; null for a file that is no image.",
                    nullable = true, example = "1") @Nullable Integer frames,
            @Schema(description = "The sound's length in milliseconds; null for a file that is no sound.",
                    nullable = true, example = "61500") @Nullable Integer durationMs,
            @Schema(description = "When the file was added, last replaced, renamed or moved.")
            @NotNull Instant updatedAt,
            @Schema(description = "The version to send with a change.", example = "0") long version,
            @Schema(description = "Whether the person asking may replace, rename, move and delete the file.")
            boolean canChange,
            @ArraySchema(arraySchema = @Schema(description = "The ids of the documents the person asking sees that "
                    + "refer to the file, ordered by name. Documents they do not see are not counted."))
            @NotNull @Unmodifiable List<UUID> usedBy,
            @Schema(description = "Only in the answer of a replacement or a restore: the image's width or height "
                    + "changed, and documents show the file's current revision. Null otherwise.", nullable = true)
            @Nullable ReferenceViews.SizeChange sizeChange) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code id}, {@code name}, {@code mediaType}, {@code updatedAt} or
         *                              {@code usedBy} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Asset {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(mediaType, "mediaType");
            Objects.requireNonNull(updatedAt, "updatedAt");
            usedBy = List.copyOf(usedBy);
        }
    }

    /**
     * A revision of a file.
     *
     * @param number       its number, from 1
     * @param current      whether the file shows it now
     * @param size         its size in bytes
     * @param mediaType    what its bytes are
     * @param width        the image's width, or {@code null}
     * @param height       the image's height, or {@code null}
     * @param frames       the image's frames, or {@code null}
     * @param durationMs   the sound's length in milliseconds, or {@code null}
     * @param originalName the name of the file it was made from
     * @param createdAt    when it was added
     * @param createdBy    who added it, or {@code null} if the account is gone
     * @param sameAs       the earliest revision with the same content, or {@code null} when this one is the first
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FileRevision", description = "One revision of a file: the content it had from an upload, a "
            + "replacement or a restore.")
    public record Revision(
            @Schema(description = "The revision's number, from 1.", example = "1") int number,
            @Schema(description = "Whether the file shows this revision now.") boolean current,
            @Schema(description = "The size in bytes.", example = "18311") long size,
            @Schema(description = "What the bytes are.", example = "image/png") @NotNull String mediaType,
            @Schema(description = "The image's width in pixels; null for a file that is no image.", nullable = true)
            @Nullable Integer width,
            @Schema(description = "The image's height in pixels; null for a file that is no image.", nullable = true)
            @Nullable Integer height,
            @Schema(description = "The image's frames; null for a file that is no image.", nullable = true)
            @Nullable Integer frames,
            @Schema(description = "The sound's length in milliseconds; null for a file that is no sound.",
                    nullable = true, example = "61500") @Nullable Integer durationMs,
            @Schema(description = "The name of the file the revision was made from, as it was uploaded.",
                    example = "forest_terrain.png") @NotNull String originalName,
            @Schema(description = "When the revision was added.") @NotNull Instant createdAt,
            @Schema(description = "Who added it; null if the account no longer exists.", nullable = true)
            @Nullable AccountViews.UserReference createdBy,
            @Schema(description = "The earliest revision with exactly the same content, as after a restore of it or an "
                    + "upload of the same bytes; null when this revision is the first to hold its content.",
                    nullable = true, example = "1") @Nullable Integer sameAs) {
    }

    /**
     * The body of a request that renames or moves a file, or both at once.
     *
     * @param name    the new name, or {@code null} to keep it
     * @param folder  the new folder: absent to stay, JSON {@code null} for the top, or a folder id
     * @param version the version the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "ChangeFile", description = "Renames a file, moves it into another folder, or both.")
    public record Change(
            @Schema(description = "The new name with its extension, under the rules of every name in the tree; "
                    + "absent to keep the name.", nullable = true, example = "logo-dark.png") @Nullable String name,
            @Schema(description = "Where to move the file: absent to leave it where it is, null for the top of the "
                    + "project, or the id of a folder.", nullable = true, implementation = UUID.class)
            @Nullable JsonNode folder,
            @Schema(description = "The version the client read; the change fails with 409 version-conflict if the "
                    + "file changed since.", example = "0") @Nullable Long version) {
    }

    /**
     * The body of a request that makes an earlier revision current again.
     *
     * @param version the version the change is based on
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "RestoreFileRevision", description = "Makes an earlier revision's content current again, as a new "
            + "revision, so no revision is lost.")
    public record Restore(
            @Schema(description = "The version the client read; the restore fails with 409 version-conflict if the "
                    + "file changed since.", example = "1") @Nullable Long version) {
    }

    /**
     * One file a batch asks for.
     *
     * @param id       the file
     * @param revision the revision's number, or {@code null} for the current one
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FileBatchItem", description = "A file a batch asks for, at a revision.")
    public record BatchItem(
            @Schema(description = "The file id.") @Nullable UUID id,
            @Schema(description = "The revision's number; absent or null for the revision the file shows now.",
                    nullable = true, example = "2") @Nullable Integer revision) {
    }

    /**
     * A request for many small images at once.
     *
     * @param files   the files, at most 500
     * @param preview the preview size to answer with instead of the originals, or {@code null} for the originals
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FileBatch", description = "Many images in one request, such as the tiles of a map or the "
            + "thumbnails of a folder.")
    public record Batch(
            @ArraySchema(arraySchema = @Schema(description = "The files, at most 500; a file named twice is answered "
                    + "once.")) @Nullable List<BatchItem> files,
            @Schema(description = "Answer with the previews of this size (64 or 256) instead of the originals; an "
                    + "image no larger than the size is answered with its original.", nullable = true,
                    example = "64") @Nullable Integer preview) {
    }

    /**
     * One file in the answer of a batch.
     *
     * @param id        the file
     * @param revision  the revision's number
     * @param mediaType the media type of the bytes
     * @param preview   whether the bytes are a preview rather than the original
     * @param offset    where the bytes start, counted from the first byte after the index
     * @param length    how many bytes
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FileBatchPart", description = "Where one file's bytes lie in a batch answer.")
    public record BatchPart(
            @Schema(description = "The file id.") @NotNull UUID id,
            @Schema(description = "The revision's number.", example = "2") int revision,
            @Schema(description = "The media type of the bytes.", example = "image/png") @NotNull String mediaType,
            @Schema(description = "True if the bytes are a preview, false if they are the original.") boolean preview,
            @Schema(description = "Where the bytes start, counted from the first byte after the index.",
                    example = "0") long offset,
            @Schema(description = "How many bytes.", example = "404") long length) {
    }

    /**
     * A file a batch leaves out although the person sees it.
     *
     * @param id     the file
     * @param reason why: {@code not-image}, {@code too-large}, {@code no-preview} or {@code pending}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FileBatchSkip", description = "A file the batch leaves out, and why.")
    public record BatchSkip(
            @Schema(description = "The file id.") @NotNull UUID id,
            @Schema(description = "Why: not-image (the file is no image Parison shows), too-large (the original is "
                    + "larger than a batch carries; fetch it on its own), no-preview (the image cannot be decoded), "
                    + "pending (its preview is not made yet; fetch it on its own, which makes it, and later batches "
                    + "carry it).", allowableValues = {"not-image", "too-large", "no-preview", "pending"})
            @NotNull String reason) {
    }

    /**
     * The index at the start of a batch answer.
     *
     * @param files   the files whose bytes follow, in the order of their bytes
     * @param skipped the files left out although the person sees them
     * @author Erik Pförtner
     * @since 0.1.0
     */
    @Schema(name = "FileBatchIndex", description = "The index at the start of a batch answer. Files that do not exist "
            + "or that the person may not see are in neither list.")
    public record BatchIndex(
            @ArraySchema(arraySchema = @Schema(description = "The files whose bytes follow the index, in order."))
            @NotNull List<BatchPart> files,
            @ArraySchema(arraySchema = @Schema(description = "The files left out, and why."))
            @NotNull List<BatchSkip> skipped) {
    }
}
