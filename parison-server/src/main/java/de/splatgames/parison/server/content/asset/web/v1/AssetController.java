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

package de.splatgames.parison.server.content.asset.web.v1;

import de.splatgames.parison.server.common.names.PathProblem;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.asset.dto.AssetViews;
import de.splatgames.parison.server.content.asset.service.AssetService;
import de.splatgames.parison.server.content.blob.service.BlobHash;
import de.splatgames.parison.server.content.blob.service.BlobService;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.web.v1.FolderController;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.io.ByteArrayInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.core.io.AbstractResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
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
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody;
import tools.jackson.databind.json.JsonMapper;

/**
 * Adds, replaces, lists, hands out, renames, moves and deletes the files of a project's tree, at
 * {@code /api/v1/projects/{projectId}/assets}.
 *
 * <h2>Content</h2>
 * A revision's bytes are at {@code .../assets/{fileId}/revisions/{number}/content}: the address never names the
 * content's hash, and a revision never changes, so the answer is cached for a year as immutable and a new revision
 * has a new address. Every content answer carries {@code X-Content-Type-Options: nosniff}, a sandboxing
 * {@code Content-Security-Policy} and {@code Cross-Origin-Resource-Policy: same-origin}; an image or a sound the
 * server checked is sent inline with its exact media type, anything else, SVG included, as
 * {@code application/octet-stream} and an attachment. Ranges are served, so audio and large files can be read in parts.
 *
 * <p>Every refusal is an RFC 9457 problem document; {@link AssetService} has the rules. The controller is
 * thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Files", description = "Files in a project's tree: everything that is not a document. Images, sounds, "
        + "the artists' source files. A file keeps its id when it is renamed, moved or replaced; each replacement "
        + "adds a revision, and earlier revisions can be restored.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/assets", produces = MediaType.APPLICATION_JSON_VALUE)
public class AssetController {

    /**
     * The cache policy of a revision's content and preview, which never change.
     */
    static final String IMMUTABLE = "private, max-age=31536000, immutable";

    /**
     * The content security policy of every content answer: nothing in it runs, loads or submits anything.
     */
    static final String SANDBOX = "sandbox; default-src 'none'";

    /**
     * Writes a batch answer's index.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * What the upload endpoints expect, for the OpenAPI description.
     */
    private static final String LIMITS = "Each file may have as many bytes as the server's limit for one file, 64 MiB "
            + "unless the administrator changed it; an image is also held to the limits of pixels, sides and frames "
            + "from its header (64 Mpx, 16,384 pixels per side and 1,000 frames by default) and must end where its "
            + "format ends. A sound may last 60 minutes. What an image or a sound is comes from its bytes, "
            + "never from its name or the type the client sends.";

    /**
     * Applies the rules.
     */
    @NotNull
    private final AssetService files;

    /**
     * Reads stored content.
     */
    @NotNull
    private final BlobService blobs;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Creates the controller.
     *
     * @param files       applies the rules
     * @param blobs       reads stored content
     * @param currentUser returns the account of the current request
     * @throws NullPointerException if an argument is {@code null}
     */
    public AssetController(@NotNull final AssetService files,
                           @NotNull final BlobService blobs,
                           @NotNull final CurrentUser currentUser) {
        this.files = Objects.requireNonNull(files, "files");
        this.blobs = Objects.requireNonNull(blobs, "blobs");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
    }

    /**
     * Lists the files the person sees.
     *
     * @param projectId the project id
     * @return the files
     */
    @NotNull
    @Operation(summary = "Lists the files of a project", description = "Returns the files the person sees, in id "
            + "order, each with its folder and its current revision, so a client shows them in the tree next to "
            + "folders and documents. A file in a folder the person may not see is left out.")
    @ApiResponse(responseCode = "200", description = "The files.")
    @ApiResponse(responseCode = "404", description = "The project does not exist or the person is no member.")
    @GetMapping
    public List<AssetViews.Asset> list(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                       final UUID projectId) {
        return this.files.list(projectId, this.currentUser.require());
    }

    /**
     * Uploads one file.
     *
     * @param projectId the project id
     * @param file      the file
     * @param folder    the folder, or {@code null} for the top
     * @param name      the name to give it, or {@code null} for the uploaded file's name
     * @return the new file, with its location
     */
    @NotNull
    @Operation(summary = "Uploads a file", description = "Adds a file to a folder, or to the top of the project. "
            + "The multipart body has the part file and, optionally, folder (a folder id) and name (the name to give "
            + "the file instead of the uploaded file's name). Names are unique per folder among folders, documents "
            + "and files. " + LIMITS)
    @ApiResponse(responseCode = "201", description = "The new file; the Location header points to its revisions.")
    @ApiResponse(responseCode = "403", description = "The person may not change the folder.")
    @ApiResponse(responseCode = "404", description = "The project or the folder does not exist.")
    @ApiResponse(responseCode = "409", description = "The name is taken in the folder "
            + "(urn:parison:problem:name-taken).")
    @ApiResponse(responseCode = "413", description = "The file is larger than one file may be "
            + "(urn:parison:problem:file-too-large).")
    @ApiResponse(responseCode = "422", description = "The name is invalid; the image breaks the limits "
            + "(urn:parison:problem:image-too-large), cannot be read (urn:parison:problem:image-invalid) or carries "
            + "more than an image (urn:parison:problem:image-polyglot); a sound is longer than 60 minutes "
            + "(urn:parison:problem:sound-too-long); or the path breaks the project's limits "
            + "(urn:parison:problem:path-limit). " + PathProblem.MEMBERS)
    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AssetViews.Asset> upload(@Parameter(description = "The project id.") @NotNull
                                                   @PathVariable("projectId")
                                                   final UUID projectId,
                                                   @Parameter(description = "The file.") @NotNull
                                                   @RequestPart("file") final MultipartFile file,
                                                   @Parameter(description = "The folder id; absent for the top of the "
                                                           + "project.") @Nullable
                                                   @RequestParam(name = "folder", required = false) final UUID folder,
                                                   @Parameter(description = "The name to give the file.") @Nullable
                                                   @RequestParam(name = "name", required = false) final String name) {
        final AssetViews.Asset added = this.files.upload(projectId, folder, incoming(file, name),
                this.currentUser.require());
        return ResponseEntity.created(URI.create("/api/v1/projects/" + projectId + "/assets/" + added.id()
                + "/revisions")).body(added);
    }

    /**
     * Uploads several files.
     *
     * @param projectId the project id
     * @param files     the files
     * @param folder    the folder, or {@code null} for the top
     * @return the new files
     */
    @NotNull
    @Operation(summary = "Uploads several files", description = "Adds files to one folder, all of them or none. The "
            + "multipart body has a part files for each file, at most 2,000, and optionally folder. Each file keeps "
            + "its uploaded name; a refusal names the file in the problem's member file. " + LIMITS)
    @ApiResponse(responseCode = "201", description = "The new files, in the order of the parts.")
    @ApiResponse(responseCode = "403", description = "The person may not change the folder.")
    @ApiResponse(responseCode = "404", description = "The project or the folder does not exist.")
    @ApiResponse(responseCode = "409", description = "A name is taken in the folder, or two files of the upload have "
            + "the same name (urn:parison:problem:name-taken).")
    @ApiResponse(responseCode = "413", description = "A file is larger than one file may be "
            + "(urn:parison:problem:file-too-large).")
    @ApiResponse(responseCode = "422", description = "No files or more than 2,000, an invalid name, an image the "
            + "limits or checks refuse, or a path beyond the project's limits. " + PathProblem.MEMBERS)
    @PostMapping(path = "/many", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<List<AssetViews.Asset>> uploadMany(@Parameter(description = "The project id.") @NotNull
                                                             @PathVariable("projectId") final UUID projectId,
                                                             @Parameter(description = "The files.") @NotNull
                                                             @RequestPart("files") final List<MultipartFile> files,
                                                             @Parameter(description = "The folder id; absent for the "
                                                                     + "top of the project.") @Nullable
                                                             @RequestParam(name = "folder", required = false)
                                                             final UUID folder) {
        final List<AssetService.Incoming> incoming = new ArrayList<>();
        for (final MultipartFile file : files) {
            incoming.add(incoming(file, null));
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(this.files.uploadMany(projectId, folder, incoming,
                this.currentUser.require()));
    }

    /**
     * Lists a file's revisions.
     *
     * @param projectId the project id
     * @param fileId    the file id
     * @return the revisions
     */
    @NotNull
    @Operation(summary = "Lists a file's revisions", description = "Returns every revision of the file, newest first, "
            + "with who added it and when, and which one the file shows now.")
    @ApiResponse(responseCode = "200", description = "The revisions.")
    @ApiResponse(responseCode = "404", description = "The project or the file does not exist, or the person does not "
            + "see its folder.")
    @GetMapping("/{fileId}/revisions")
    public List<AssetViews.Revision> revisions(@Parameter(description = "The project id.") @NotNull
                                               @PathVariable("projectId")
                                               final UUID projectId,
                                               @Parameter(description = "The file id.") @NotNull @PathVariable("fileId")
                                               final UUID fileId) {
        return this.files.revisions(projectId, fileId, this.currentUser.require());
    }

    /**
     * Replaces a file's content.
     *
     * @param projectId the project id
     * @param fileId    the file id
     * @param file      the new content
     * @param version   the version the replacement is based on
     * @return the file after the replacement, with the location of its new revision
     */
    @NotNull
    @Operation(summary = "Replaces a file", description = "Adds a revision with new content and makes it the one the "
            + "file shows; the file keeps its id, name and folder, so everything that refers to it shows the new "
            + "content. The earlier revisions stay and can be restored. The multipart body has the part file and the "
            + "field version. " + LIMITS)
    @ApiResponse(responseCode = "201", description = "The file after the replacement; the Location header points to "
            + "the new revision's content. When the image's width or height changed and documents show the file's "
            + "current revision, sizeChange names the documents the person sees, so the client can warn.")
    @ApiResponse(responseCode = "403", description = "The person may not change the file's folder.")
    @ApiResponse(responseCode = "404", description = "The project or the file does not exist.")
    @ApiResponse(responseCode = "409", description = "The file changed since the client read it "
            + "(urn:parison:problem:version-conflict).")
    @ApiResponse(responseCode = "413", description = "The file is larger than one file may be "
            + "(urn:parison:problem:file-too-large).")
    @ApiResponse(responseCode = "422", description = "The version is missing, or the image breaks the limits or the "
            + "checks.")
    @PostMapping(path = "/{fileId}/revisions", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<AssetViews.Asset> replace(@Parameter(description = "The project id.") @NotNull
                                                    @PathVariable("projectId") final UUID projectId,
                                                    @Parameter(description = "The file id.") @NotNull
                                                    @PathVariable("fileId")
                                                    final UUID fileId,
                                                    @Parameter(description = "The new content.") @NotNull
                                                    @RequestPart("file") final MultipartFile file,
                                                    @Parameter(description = "The version the client read.") @Nullable
                                                    @RequestParam(name = "version", required = false)
                                                    final Long version) {
        final AssetViews.Asset replaced = this.files.replace(projectId, fileId, incoming(file, null), version,
                this.currentUser.require());
        return ResponseEntity.created(URI.create("/api/v1/projects/" + projectId + "/assets/" + fileId
                + "/revisions/" + replaced.revision() + "/content")).body(replaced);
    }

    /**
     * Restores an earlier revision.
     *
     * @param projectId the project id
     * @param fileId    the file id
     * @param number    the revision's number
     * @param body      the version the restore is based on
     * @return the file after the restore
     */
    @NotNull
    @Operation(summary = "Restores a revision", description = "Makes an earlier revision's content the one the file "
            + "shows, by adding it again as the newest revision, so no revision is lost and the restore can itself "
            + "be undone the same way.")
    @ApiResponse(responseCode = "200", description = "The file after the restore, with sizeChange as for a "
            + "replacement.")
    @ApiResponse(responseCode = "403", description = "The person may not change the file's folder.")
    @ApiResponse(responseCode = "404", description = "The project, the file or the revision does not exist.")
    @ApiResponse(responseCode = "409", description = "The file changed since the client read it "
            + "(urn:parison:problem:version-conflict).")
    @ApiResponse(responseCode = "422", description = "The version is missing.")
    @PostMapping(path = "/{fileId}/revisions/{number}/restore", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AssetViews.Asset restore(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                    final UUID projectId,
                                    @Parameter(description = "The file id.") @NotNull @PathVariable("fileId")
                                    final UUID fileId,
                                    @Parameter(description = "The revision's number.") @PathVariable("number")
                                    final int number,
                                    @NotNull @RequestBody final AssetViews.Restore body) {
        return this.files.restore(projectId, fileId, number, body.version(), this.currentUser.require());
    }

    /**
     * Hands out a revision's content.
     *
     * @param projectId the project id
     * @param fileId    the file id
     * @param number    the revision's number
     * @return the bytes
     */
    @NotNull
    @Operation(summary = "Hands out a revision's content", description = "Returns the revision byte for byte, as it "
            + "was uploaded. An image the server checked (PNG, JPEG, GIF, WebP) is sent inline with its media type; "
            + "anything else, SVG included, as application/octet-stream and an attachment named after the file. "
            + "The answer is cached for a year as immutable, with an entity tag; Range requests are answered with "
            + "206 and the parts asked for.")
    @ApiResponse(responseCode = "200", description = "The content.", content = @Content(
            mediaType = MediaType.APPLICATION_OCTET_STREAM_VALUE, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "206", description = "The parts of the content a Range header asked for.")
    @ApiResponse(responseCode = "304", description = "The client's copy is current (If-None-Match).")
    @ApiResponse(responseCode = "404", description = "The project, the file or the revision does not exist, or the "
            + "person does not see the file's folder.")
    @ApiResponse(responseCode = "416", description = "The Range header asks for bytes the content does not have.")
    @GetMapping(path = "/{fileId}/revisions/{number}/content", produces = MediaType.ALL_VALUE)
    public ResponseEntity<Resource> content(@Parameter(description = "The project id.") @NotNull
                                            @PathVariable("projectId")
                                            final UUID projectId,
                                            @Parameter(description = "The file id.") @NotNull @PathVariable("fileId")
                                            final UUID fileId,
                                            @Parameter(description = "The revision's number.") @PathVariable("number")
                                            final int number) {
        final AssetService.Content content = this.files.content(projectId, fileId, number,
                this.currentUser.require());
        return this.original(content);
    }

    /**
     * Hands out a revision's preview.
     *
     * @param projectId the project id
     * @param fileId    the file id
     * @param number    the revision's number
     * @param size      the preview's size
     * @return the preview, or the original where it stands in for one
     */
    @NotNull
    @Operation(summary = "Hands out a revision's preview", description = "Returns a PNG of the image's first frame "
            + "that fits a square of the size, made the first time it is asked for and kept beside the content, so "
            + "files with the same bytes share it. An image no larger than the size, or whose preview would not be "
            + "smaller than the image, is answered with the original, inline and with its own media type. Show "
            + "previews of pixel art with nearest-neighbor scaling. Cached for a year as immutable.")
    @ApiResponse(responseCode = "200", description = "The preview, or the original.", content = @Content(
            mediaType = MediaType.IMAGE_PNG_VALUE, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "404", description = "The project, the file or the revision does not exist, the "
            + "person does not see the file's folder, or the revision has no preview: it is no image the server "
            + "reads, or it could not be decoded within the server's bounds.")
    @ApiResponse(responseCode = "422", description = "The size is not one the server offers (64 or 256).")
    @ApiResponse(responseCode = "503", description = "The preview cannot be made now: the server is busy making other "
            + "previews, the decoding took too long, or the bytes could not be read. Nothing is remembered; the "
            + "Retry-After header says when to ask again.")
    @GetMapping(path = "/{fileId}/revisions/{number}/preview", produces = MediaType.ALL_VALUE)
    public ResponseEntity<Resource> preview(@Parameter(description = "The project id.") @NotNull
                                            @PathVariable("projectId")
                                            final UUID projectId,
                                            @Parameter(description = "The file id.") @NotNull @PathVariable("fileId")
                                            final UUID fileId,
                                            @Parameter(description = "The revision's number.") @PathVariable("number")
                                            final int number,
                                            @Parameter(description = "The longest side of the preview: 64 or 256.")
                                            @RequestParam(name = "size", defaultValue = "64") final int size) {
        final AssetService.Preview preview = this.files.preview(projectId, fileId, number, size,
                this.currentUser.require()).orElseThrow(() -> ApiException.notFound("Revision " + number + " of file "
                + fileId + " has no preview"));
        if (preview.file() == null) {
            return this.original(preview.content());
        }
        final byte[] png;
        try {
            png = Files.readAllBytes(preview.file());
        } catch (final IOException exception) {
            throw new UncheckedIOException(exception);
        }
        return ResponseEntity.ok().headers(guarded(IMMUTABLE)).eTag(tag(preview.content().revision(), "p" + size))
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline().filename("preview.png")
                        .build().toString())
                .contentType(MediaType.IMAGE_PNG).body(new BytesResource(png));
    }

    /**
     * Hands out many images at once.
     *
     * @param projectId the project id
     * @param body      the files and the preview size
     * @return the index and the bytes
     */
    @NotNull
    @Operation(summary = "Hands out many images at once", description = "Answers many small images in one response, "
            + "so a map that uses a thousand tiles or a folder of thumbnails needs a handful of requests. The body "
            + "names up to 500 files, each at a revision or at the current one, and optionally a preview size.\n\n"
            + "The answer is binary: 4 bytes, an unsigned big-endian length N; then N bytes of UTF-8 JSON, the index "
            + "(FileBatchIndex); then the bytes of the files listed in the index's files, back to back, each at its "
            + "offset counted from the first byte after the index. Only images are carried; an original larger than "
            + "1 MiB, or anything beyond 32 MiB in all, is listed in skipped with the reason, to be fetched on its "
            + "own. With a preview size, the batch never makes a preview: an image whose preview is not made yet "
            + "is listed in skipped as pending, to be fetched once on its own from its preview address. A file "
            + "that does not exist and a file the person may not see are both simply absent.")
    @ApiResponse(responseCode = "200", description = "The index and the bytes.", content = @Content(
            mediaType = MediaType.APPLICATION_OCTET_STREAM_VALUE, schema = @Schema(type = "string", format = "binary")))
    @ApiResponse(responseCode = "404", description = "The project does not exist or the person is no member.")
    @ApiResponse(responseCode = "422", description = "No files, more than 500, a file without an id, or a preview "
            + "size the server does not offer.")
    @PostMapping(path = "/batch", consumes = MediaType.APPLICATION_JSON_VALUE, produces = MediaType.ALL_VALUE)
    public ResponseEntity<StreamingResponseBody> batch(@Parameter(description = "The project id.") @NotNull
                                                       @PathVariable("projectId") final UUID projectId,
                                                       @NotNull @RequestBody final AssetViews.Batch body) {
        final AssetService.BatchAnswer answer = this.files.batch(projectId, body.files() == null ? List.of()
                : body.files(), body.preview(), this.currentUser.require());
        final List<AssetViews.BatchPart> parts = new ArrayList<>();
        long offset = 0;
        for (final AssetService.BatchFile file : answer.files()) {
            parts.add(new AssetViews.BatchPart(file.revision().assetId(), file.revision().number(), file.mediaType(),
                    file.preview(), offset, file.length()));
            offset += file.length();
        }
        final byte[] index = MAPPER.writeValueAsBytes(new AssetViews.BatchIndex(parts, answer.skipped()));
        final StreamingResponseBody stream = output -> this.writeBatch(output, index, answer.files());
        return ResponseEntity.ok().headers(guarded("private, no-store"))
                .contentType(MediaType.APPLICATION_OCTET_STREAM).body(stream);
    }

    /**
     * Renames or moves a file.
     *
     * @param projectId the project id
     * @param fileId    the file id
     * @param body      the new name or folder and the version the change is based on
     * @return the file after the change
     */
    @NotNull
    @Operation(summary = "Renames or moves a file", description = "Renames the file, moves it into another folder or "
            + "to the top of the project, or both, as one change; the file keeps its id and revisions. Names are "
            + "unique per folder among folders, documents and files. Moving a file out from under a folder only some "
            + "people see needs an owner or administrator of the project.")
    @ApiResponse(responseCode = "200", description = "The file after the change.")
    @ApiResponse(responseCode = "403", description = "The person may not change the file or the target folder, or "
            + "the move would show it to more people.")
    @ApiResponse(responseCode = "404", description = "The project, the file or the target folder does not exist.")
    @ApiResponse(responseCode = "409", description = "The file changed since the client read it "
            + "(urn:parison:problem:version-conflict), or the name is taken in the folder "
            + "(urn:parison:problem:name-taken).")
    @ApiResponse(responseCode = "422", description = "The name or version is missing or invalid, or the file would "
            + "break the path limits (urn:parison:problem:path-limit). " + PathProblem.MEMBERS)
    @PatchMapping(path = "/{fileId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public AssetViews.Asset change(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                   final UUID projectId,
                                   @Parameter(description = "The file id.") @NotNull @PathVariable("fileId")
                                   final UUID fileId,
                                   @NotNull @RequestBody final AssetViews.Change body) {
        return this.files.change(projectId, fileId, body.name(), body.folder() != null,
                FolderController.folderOf(body.folder()), body.version(), this.currentUser.require());
    }

    /**
     * Deletes a file.
     *
     * @param projectId the project id
     * @param fileId    the file id
     * @param version   the version the deletion is based on
     * @param force     whether to delete the file even if documents use it
     * @return what went, with the id that undoes it
     */
    @NotNull
    @Operation(summary = "Deletes a file", description = "Moves the file to the trash with all its revisions; the "
            + "next export no longer has it. The answer carries the id that brings it back for a day with "
            + "POST /api/v1/projects/{projectId}/entries/deletions/{deletion}/undo. It is the deletion of one entry "
            + "of the tree (POST /api/v1/projects/{projectId}/entries/deletions). A file that documents use is not "
            + "deleted: the answer lists the documents the person sees that use it. An owner or administrator may "
            + "delete it anyway with force=true; those documents then refer to a file that is not available.")
    @ApiResponse(responseCode = "200", description = "The file is in the trash; the body has the id that undoes the "
            + "deletion.")
    @ApiResponse(responseCode = "403", description = "The person may not change the file's folder, or sets force "
            + "without being an owner or administrator of the project.")
    @ApiResponse(responseCode = "404", description = "The project or the file does not exist.")
    @ApiResponse(responseCode = "409", description = "The file changed since the client read it "
            + "(urn:parison:problem:version-conflict), or documents use it (urn:parison:problem:file-in-use; the "
            + "member files names it with the documents the person sees that use it).")
    @ApiResponse(responseCode = "422", description = "The version is missing.")
    @ApiResponse(responseCode = "503", description = "The server is still finding where the project's files are used "
            + "after a start; the Retry-After header says when to try again.")
    @DeleteMapping("/{fileId}")
    public FolderViews.EntriesDeleted delete(@Parameter(description = "The project id.") @NotNull
                                             @PathVariable("projectId") final UUID projectId,
                                             @Parameter(description = "The file id.") @NotNull
                                             @PathVariable("fileId") final UUID fileId,
                                             @Parameter(description = "The version the client read.")
                                             @Nullable @RequestParam(name = "version", required = false)
                                             final Long version,
                                             @Parameter(description = "Delete the file even if documents use it; "
                                                     + "only for owners and administrators.")
                                             @RequestParam(name = "force", defaultValue = "false")
                                             final boolean force) {
        return this.files.delete(projectId, fileId, version, force, this.currentUser.require());
    }

    /**
     * Answers with a revision's original content.
     *
     * @param content the revision
     * @return the answer
     */
    @NotNull
    private ResponseEntity<Resource> original(@NotNull final AssetService.Content content) {
        final AssetService.StoredRevision revision = content.revision();
        final boolean inline = content.inline();
        final ContentDisposition disposition = (inline ? ContentDisposition.inline() : ContentDisposition.attachment())
                .filename(content.name(), StandardCharsets.UTF_8).build();
        return ResponseEntity.ok().headers(guarded(IMMUTABLE)).eTag(tag(revision, "c"))
                .header(HttpHeaders.CONTENT_DISPOSITION, disposition.toString())
                .contentType(inline ? MediaType.parseMediaType(revision.media().mediaType())
                        : MediaType.APPLICATION_OCTET_STREAM)
                .body(new StoredResource(this.blobs, revision.hash(), revision.size(), content.name()));
    }

    /**
     * Writes a batch answer.
     *
     * @param output the response body
     * @param index  the index's JSON
     * @param files  the files whose bytes follow
     * @throws IOException if a file cannot be read or the answer cannot be written
     */
    private void writeBatch(@NotNull final OutputStream output,
                            @NotNull final byte[] index,
                            @NotNull final List<AssetService.BatchFile> files) throws IOException {
        final DataOutputStream data = new DataOutputStream(output);
        data.writeInt(index.length);
        data.write(index);
        for (final AssetService.BatchFile file : files) {
            final long written;
            try (InputStream input = file.file() != null ? Files.newInputStream(file.file())
                    : this.blobs.open(file.revision().hash())) {
                written = input.transferTo(data);
            }
            if (written != file.length()) {
                throw new IOException("File " + file.revision().assetId() + " has " + written + " bytes, the index "
                        + "said " + file.length());
            }
        }
        data.flush();
    }

    /**
     * Turns an uploaded part into an incoming file.
     *
     * @param part the part
     * @param name the name to give it, or {@code null} for the part's file name
     * @return the incoming file
     */
    @NotNull
    private static AssetService.Incoming incoming(@NotNull final MultipartFile part, @Nullable final String name) {
        String chosen = name;
        if (chosen == null) {
            final String original = part.getOriginalFilename();
            chosen = original == null ? "" : original.substring(Math.max(original.lastIndexOf('/'),
                    original.lastIndexOf('\\')) + 1);
        }
        return new AssetService.Incoming(chosen, part::getInputStream);
    }

    /**
     * Returns the headers every content answer carries.
     *
     * @param cache the cache policy
     * @return the headers
     */
    @NotNull
    private static HttpHeaders guarded(@NotNull final String cache) {
        final HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CACHE_CONTROL, cache);
        headers.set("X-Content-Type-Options", "nosniff");
        headers.set("Content-Security-Policy", SANDBOX);
        headers.set("Cross-Origin-Resource-Policy", "same-origin");
        return headers;
    }

    /**
     * Returns the entity tag of something made from a revision; it names the revision, never its content's hash.
     *
     * @param revision the revision
     * @param what     what is made from it
     * @return the tag
     */
    @NotNull
    private static String tag(@NotNull final AssetService.StoredRevision revision, @NotNull final String what) {
        return "\"" + what + "-" + revision.id() + "\"";
    }

    /**
     * Stored content as a resource that opens a new stream each time, so ranges can be served from it.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class StoredResource extends AbstractResource {

        /**
         * Opens the content.
         */
        @NotNull
        private final BlobService blobs;

        /**
         * The content.
         */
        @NotNull
        private final BlobHash hash;

        /**
         * Its size.
         */
        private final long size;

        /**
         * The file's name.
         */
        @NotNull
        private final String name;

        /**
         * Creates the resource.
         *
         * @param blobs opens the content
         * @param hash  the content
         * @param size  its size
         * @param name  the file's name
         */
        StoredResource(@NotNull final BlobService blobs,
                       @NotNull final BlobHash hash,
                       final long size,
                       @NotNull final String name) {
            this.blobs = blobs;
            this.hash = hash;
            this.size = size;
            this.name = name;
        }

        /**
         * Opens the content.
         *
         * @return a new stream
         * @throws IOException if the content cannot be read
         */
        @NotNull
        @Override
        public InputStream getInputStream() throws IOException {
            return this.blobs.open(this.hash);
        }

        /**
         * Returns the content's size, without reading it.
         *
         * @return the size in bytes
         */
        @Override
        public long contentLength() {
            return this.size;
        }

        /**
         * Returns no file name, so no media type is guessed from it.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public String getFilename() {
            return null;
        }

        /**
         * Describes the resource for logs.
         *
         * @return the file's name
         */
        @NotNull
        @Override
        public String getDescription() {
            return "File content " + this.name;
        }

        /**
         * Tells whether two resources are the same content.
         *
         * @param other the other object
         * @return {@code true} for the same content
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final StoredResource resource && resource.hash.equals(this.hash);
        }

        /**
         * Returns a hash code consistent with {@link #equals}.
         *
         * @return the hash code
         */
        @Override
        public int hashCode() {
            return this.hash.hashCode();
        }
    }

    /**
     * Bytes in memory as a resource, for a preview.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class BytesResource extends AbstractResource {

        /**
         * The bytes.
         */
        @NotNull
        private final byte[] bytes;

        /**
         * Creates the resource.
         *
         * @param bytes the bytes; owned by the resource
         */
        BytesResource(@NotNull final byte[] bytes) {
            this.bytes = bytes;
        }

        /**
         * Opens the bytes.
         *
         * @return a new stream
         */
        @NotNull
        @Override
        public InputStream getInputStream() {
            return new ByteArrayInputStream(this.bytes);
        }

        /**
         * Returns the number of bytes.
         *
         * @return the length
         */
        @Override
        public long contentLength() {
            return this.bytes.length;
        }

        /**
         * Returns no file name, so no media type is guessed from it.
         *
         * @return {@code null}
         */
        @Nullable
        @Override
        public String getFilename() {
            return null;
        }

        /**
         * Describes the resource for logs.
         *
         * @return a description
         */
        @NotNull
        @Override
        public String getDescription() {
            return "Preview of " + this.bytes.length + " bytes";
        }

        /**
         * Tells whether two resources hold the same bytes.
         *
         * @param other the other object
         * @return {@code true} for the same bytes
         */
        @Override
        public boolean equals(@Nullable final Object other) {
            return other instanceof final BytesResource resource && Arrays.equals(resource.bytes,
                    this.bytes);
        }

        /**
         * Returns a hash code consistent with {@link #equals}.
         *
         * @return the hash code
         */
        @Override
        public int hashCode() {
            return Arrays.hashCode(this.bytes);
        }
    }
}
