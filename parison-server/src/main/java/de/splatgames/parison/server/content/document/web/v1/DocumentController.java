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

package de.splatgames.parison.server.content.document.web.v1;

import de.splatgames.parison.server.common.names.PathProblem;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.EntityTags;
import de.splatgames.parison.server.common.web.Names;
import de.splatgames.parison.server.content.document.dto.DocumentViews;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import de.splatgames.parison.server.content.document.service.DocumentResponses;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.DocumentSummaries;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.web.v1.FolderController;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Lists, creates, reads, changes and deletes the documents of a project at
 * {@code /api/v1/projects/{projectId}/documents}.
 *
 * <p>Every refusal is an RFC 9457 problem document; see {@link DocumentService} for the rules: reading needs the
 * project role {@code VIEWER}, changes need {@code EDITOR}, and a user who is no member gets {@code 404}. Numbers in a
 * body must be whole JSON numbers; a string, a fraction or a number out of range is refused with {@code 422} rather
 * than converted. The controller is thread-safe.
 *
 * <h2>Entity tags</h2>
 * A document's entity tag is the weak tag {@code W/"v<version>"}. The version changes with every change of the
 * document's name, content or data version, so equal tags mean equal content; parts of the response that do not
 * belong to the document, such as the display name of the user who changed it last, may differ under the same tag.
 * Clients may send the tag back either way, {@code W/"v3"} or {@code "v3"}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Documents", description = "The documents of a project.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/documents", produces = MediaType.APPLICATION_JSON_VALUE)
public class DocumentController {

    /**
     * An entity tag a whole read answers: {@code "v<version>"} or {@code "v<version>-migrated"}, weak or strong.
     */
    private static final Pattern WHOLE_TAG = Pattern.compile("(?:W/)?\"v([0-9]{1,19})(?:-migrated)?\"");

    /**
     * Applies the document rules.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Returns the account of the current request.
     */
    @NotNull
    private final CurrentUser currentUser;

    /**
     * Describes documents with their users and progress.
     */
    @NotNull
    private final DocumentSummaries summaries;

    /**
     * Carries out the endpoints that take more than one step: creating, reading and migrating.
     */
    @NotNull
    private final DocumentResponses responses;

    /**
     * Creates the controller.
     *
     * @param documents   applies the document rules
     * @param currentUser returns the account of the current request
     * @param summaries   describes documents with their users and progress
     * @param responses   carries out the endpoints that take more than one step
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentController(@NotNull final DocumentService documents,
                              @NotNull final CurrentUser currentUser,
                              @NotNull final DocumentSummaries summaries,
                              @NotNull final DocumentResponses responses) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.summaries = Objects.requireNonNull(summaries, "summaries");
        this.responses = Objects.requireNonNull(responses, "responses");
    }

    /**
     * Lists the documents of a project.
     *
     * @param projectId the project id
     * @return the documents without content, ordered by module, type and name
     */
    @NotNull
    @Operation(summary = "Lists the documents of a project", description = "Returns the documents without their "
            + "content, ordered by module, type and name, each with its folder, who last changed it and the progress "
            + "its module reports. Progress is a list of facets, each counting done of total items of one kind: a "
            + "LANGUAGE facet per target language of a translation table, for example, whose id is a BCP 47 tag to "
            + "show as the language's name in the user's interface language; a PLAIN facet's id is shown as written. "
            + "The list is empty for document types that report no progress. A document in a folder the person may not "
            + "see is left out, as if it did not exist.")
    @ApiResponse(responseCode = "200", description = "The documents.")
    @ApiResponse(responseCode = "404", description = "The project does not exist.")
    @GetMapping
    public List<DocumentViews.Summary> list(@Parameter(description = "The project id.") @NotNull
                                            @PathVariable("projectId")
                                            final UUID projectId) {
        return this.summaries.of(this.documents.list(projectId, this.currentUser.require()));
    }

    /**
     * Creates a document.
     *
     * @param projectId the project id
     * @param body      the module, type and name
     * @return the new document with its content, with its location
     */
    @NotNull
    @Operation(summary = "Creates a document", description = "Creates a document of a module the project uses, with "
            + "the initial content the module declares, at the top of the project or in a folder.")
    @ApiResponse(responseCode = "201", description = "The new document; the Location header points to it.")
    @ApiResponse(responseCode = "403", description = "The role is below EDITOR, or the folder admits only some people "
            + "to changes.")
    @ApiResponse(responseCode = "404", description = "The project or the folder does not exist.")
    @ApiResponse(responseCode = "409", description = "The folder already holds a folder or document of that name, "
            + "ignoring case (urn:parison:problem:name-taken).")
    @ApiResponse(responseCode = "422", description = "The project does not use the module, the type does not exist, "
            + "a value is missing or invalid, or the document would break the path limits "
            + "(urn:parison:problem:path-limit). " + PathProblem.MEMBERS)
    @PostMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DocumentViews.Document> create(@Parameter(description = "The project id.") @NotNull
                                                         @PathVariable("projectId") final UUID projectId,
                                                         @NotNull @RequestBody final DocumentViews.Create body) {
        final DocumentViews.Document created = this.responses.create(projectId, body.module(), body.type(),
                body.name(), body.folder(), this.currentUser.require());
        return ResponseEntity.created(URI.create("/api/v1/projects/" + projectId + "/documents/"
                + created.summary().id())).body(created);
    }

    /**
     * Returns a document with its content.
     *
     * @param projectId   the project id
     * @param documentId  the document id
     * @param open        whether the request counts as opening the document
     * @param parts       {@code all} for the whole content, {@code head} for the head alone of a document stored in
     *                    parts
     * @param ifNoneMatch the entity tags the client holds, or {@code null}
     * @return the document in the current data version with its entity tag, or {@code 304 Not Modified} if the
     *         client holds the current version
     */
    @NotNull
    @Operation(summary = "Returns a document", description = "Returns the document with its content in the current "
            + "data version. Fetching a document in a browser session counts as opening it and moves it to the top "
            + "of the user's recent documents, unless the request says open=false; fetching it with an API token "
            + "never does. The "
            + "response carries the weak entity tag W/\"v<version>\" of the document's version, which changes with "
            + "every change of the document's name, content or data version; a request whose If-None-Match names "
            + "the current tag, weak or not (W/\"v3\" or \"v3\"), or * is answered with 304 and no body, so a client "
            + "that checks for other people's changes downloads the content only when it changed. A document stored "
            + "in an older data version, or holding data of another module in an older version of that module, is "
            + "answered migrated without being stored, since a read never writes; its tag is "
            + "W/\"v<version>-migrated\", "
            + "which no held tag matches, and the next save stores the migration. A 409 "
            + "names its reason in the problem type: urn:parison:problem:module-missing if the module is not "
            + "installed or failed to load, urn:parison:problem:data-version if the document is newer than the "
            + "installed module, and urn:parison:problem:migration-failed if the module's data fixes failed. With "
            + "parts=head, a document stored in parts is answered with its head alone, {\"head\": ..., \"parts\": "
            + "{}}, with the field parts set to head; that read costs the same whatever the parts hold and is never "
            + "refused as too large, which a whole read of a document above the whole-document bound is (413). Such "
            + "an answer carries the tag W/\"v<version>-head\" (W/\"v<version>-head-migrated\" when migrated), so a "
            + "tag held for the whole content never matches a head read, nor the other way round.")
    @ApiResponse(responseCode = "200", description = "The document, with the header ETag: W/\"v<version>\", or "
            + "W/\"v<version>-head\" for a head read of a document stored in parts.")
    @ApiResponse(responseCode = "304", description = "The document still has the version named in If-None-Match; "
            + "no body.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist.")
    @ApiResponse(responseCode = "409", description = "The module is missing, the document is newer than the "
            + "module, or the migration failed; the problem type says which.")
    @GetMapping("/{documentId}")
    public ResponseEntity<DocumentViews.Document> get(@Parameter(description = "The project id.") @NotNull
                                                      @PathVariable("projectId") final UUID projectId,
                                                      @Parameter(description = "The document id.") @NotNull
                                                      @PathVariable("documentId") final UUID documentId,
                                                      @Parameter(description = "Whether the request counts as "
                                                              + "opening the document for the recent documents; "
                                                              + "false for background checks.")
                                                      @RequestParam(name = "open", defaultValue = "true")
                                                      final boolean open,
                                                      @Parameter(description = "all reads the whole content; head "
                                                              + "reads a document stored in parts with its head "
                                                              + "alone. A document of another type is read whole "
                                                              + "either way.", schema = @Schema(allowableValues = {
                                                                      "all", "head"}))
                                                      @NotNull @RequestParam(name = "parts", defaultValue = "all")
                                                      final String parts,
                                                      @Parameter(description = "Entity tags the client holds, such "
                                                              + "as \"v3\".", in = ParameterIn.HEADER)
                                                      @Nullable @RequestHeader(name = HttpHeaders.IF_NONE_MATCH,
                                                              required = false) final String ifNoneMatch) {
        final boolean headOnly = switch (parts) {
            case "all" -> false;
            case "head" -> true;
            default -> throw ApiException.invalid("parts must be all or head, not " + parts);
        };
        final DocumentContent read = this.responses.read(projectId, documentId, open, headOnly,
                this.currentUser.require());
        final String tag = tagOf(read);
        if (EntityTags.matches(ifNoneMatch, tag)) {
            return ResponseEntity.status(HttpStatus.NOT_MODIFIED).eTag(tag).build();
        }
        return ResponseEntity.ok().eTag(tag).body(this.summaries.of(read));
    }

    /**
     * Replaces the content of a document.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param body       the new content, its data version and the version the change is based on
     * @param changeKind the kind of change the content history records, or {@code null} for an edit
     * @param parts      {@code keep} to refuse removing parts of a document stored in parts, {@code replace} to
     *                   remove the parts the content lacks
     * @param ifMatch    the entity tags the client holds, or {@code null}; with {@code parts=replace} it must name
     *                   a whole read of the current version
     * @return the document with its stored content and its new entity tag
     */
    @NotNull
    @Operation(summary = "Replaces the content of a document", description = "Replaces the content after the module "
            + "checked it, if the document still has the version the client sends and the content is in the "
            + "installed module's current data version. The stored content is the module's canonical encoding of "
            + "what was sent, and the response carries the new entity tag W/\"v<version>\". A 409 names its reason "
            + "in the problem type, checked in this order: urn:parison:problem:module-missing if the module is not "
            + "installed or failed to load; urn:parison:problem:data-version if the stored document or the sent "
            + "dataVersion is not the module's current data version, which a client must not resolve by merging; "
            + "urn:parison:problem:version-conflict if the document changed since the client read it. The content "
            + "history records every leaf property the save changed, with the user and the kind the header "
            + ContentChangeKind.HEADER + " names: edit if absent, restore for an earlier value written back from "
            + "the history, import for content read from a file. For a document stored in parts the content is the "
            + "whole form, {\"head\": ..., \"parts\": {...}}, and names every part the document keeps; content that "
            + "lacks a part the document has is refused with 409 urn:parison:problem:parts-removed, so a client that "
            + "read the head alone cannot remove every part by saving it. A tool that writes such a document whole "
            + "on purpose sends parts=replace and proves it holds the whole content with If-Match naming the entity "
            + "tag of a whole read of the current version (W/\"v<version>\", \"v<version>\" or "
            + "W/\"v<version>-migrated\"); the parts its content lacks are then removed. Without If-Match that is "
            + "428; with only other tags (a head read's W/\"v<version>-head\", *, or an older version's) 412. "
            + "A save may carry saveId, an id the client chose for it. The document keeps the id of the save that "
            + "produced its current version and shows it as summary.saveId. A save whose saveId is that id was "
            + "stored already and its answer was lost: it is answered 200 with the document as it is, whatever "
            + "version it names, and stores nothing. Only the latest id is kept, so once anything else changed the "
            + "document the same request is a version-conflict like any other. A version-conflict carries the "
            + "members currentVersion and, if that version's save had an id, currentSaveId.")
    @ApiResponse(responseCode = "200", description = "The document with its stored content.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist.")
    @ApiResponse(responseCode = "409", description = "The module is missing or turned off in the project, the data "
            + "version differs, the document changed since the client read it, or the content of a document stored "
            + "in parts lacks parts it has and parts=replace is not sent (urn:parison:problem:parts-removed); the "
            + "problem type says which.")
    @ApiResponse(responseCode = "412", description = "parts=replace for a document stored in parts, and If-Match "
            + "names no entity tag of a whole read of the current version.")
    @ApiResponse(responseCode = "422", description = "The content, the version or the data version is missing or "
            + "no whole number, the module rejects the content, " + ContentChangeKind.HEADER + " names no kind, "
            + "parts is neither keep nor replace, saveId is not 1 to 64 of the characters A-Z, a-z, 0-9, - and _, or "
            + "the content newly builds on a document that is in the trash, as a character on an archetype.")
    @ApiResponse(responseCode = "428", description = "parts=replace for a document stored in parts without "
            + "If-Match.")
    @PutMapping(path = "/{documentId}/content", consumes = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<DocumentViews.Document> replace(@Parameter(description = "The project id.") @NotNull
                                                          @PathVariable("projectId") final UUID projectId,
                                                          @Parameter(description = "The document id.") @NotNull
                                                          @PathVariable("documentId") final UUID documentId,
                                                          @NotNull @RequestBody
                                                          final DocumentViews.ReplaceContent body,
                                                          @Parameter(description = "Why the content changes, as the "
                                                                  + "content history records it: edit (the "
                                                                  + "default), restore or import.", example = "edit",
                                                                  in = ParameterIn.HEADER)
                                                          @Nullable @RequestHeader(name = ContentChangeKind.HEADER,
                                                                  required = false) final String changeKind,
                                                          @Parameter(description = "What happens to parts of a "
                                                                  + "document stored in parts that the content "
                                                                  + "lacks: keep (the default) refuses the replace "
                                                                  + "with 409 parts-removed, replace removes them. "
                                                                  + "Ignored for a document of another type.",
                                                                  schema = @Schema(allowableValues = {"keep",
                                                                          "replace"}))
                                                          @NotNull @RequestParam(name = "parts", defaultValue = "keep")
                                                          final String parts,
                                                          @Parameter(description = "With parts=replace for a "
                                                                  + "document stored in parts: the entity tag of a "
                                                                  + "whole read of the current version, such as "
                                                                  + "W/\"v3\".", in = ParameterIn.HEADER)
                                                          @Nullable @RequestHeader(name = HttpHeaders.IF_MATCH,
                                                                  required = false) final String ifMatch) {
        final ContentChangeKind kind = ContentChangeKind.fromLabel(changeKind);
        final boolean removeParts = switch (parts) {
            case "keep" -> false;
            case "replace" -> true;
            default -> throw ApiException.invalid("parts must be keep or replace, not " + parts);
        };
        final DocumentContent stored = this.documents.replace(projectId, documentId, body.content(),
                intValue(body.dataVersion(), "data version"), longValue(body.version(), "version"), kind,
                removeParts, wholeVersions(ifMatch), Names.saveId(body.saveId()), this.currentUser.require());
        return ResponseEntity.ok().eTag(entityTag(stored.document().version())).body(this.summaries.of(
                new DocumentContent(this.documents.measuredFor(List.of(stored.document()),
                        this.currentUser.require()).getFirst(), stored.content(), stored.migrated(),
                        stored.headOnly())));
    }

    /**
     * Brings content of a document's type forward to the current data version, without storing anything.
     *
     * @param projectId  the project id
     * @param documentId the id of the document whose type the content has
     * @param body       the content and its data version
     * @return the content in the current data version
     */
    @NotNull
    @Operation(summary = "Migrates content to the current data version", description = "Runs the module's data "
            + "fixes on the given content, from its data version to the installed module's current one, and "
            + "returns the result in the module's canonical encoding. Content already in the current data version "
            + "is only checked and encoded. Nothing is stored and the document is not changed; it names the "
            + "document type and the project whose access rules apply, so reading the project is enough. Clients "
            + "use it to keep unsaved changes made with an editor for an older version of the module, then merge "
            + "the result into the current document and save it as usual. A 409 names its reason in the problem "
            + "type: urn:parison:problem:module-missing if the module is not installed or failed to load, "
            + "urn:parison:problem:data-version if the content is newer than the installed module, and "
            + "urn:parison:problem:migration-failed if a fix fails or produces content the module rejects. The "
            + "request body may have at most 16 MiB, and one user may run at most 4 migrations at the same time.")
    @ApiResponse(responseCode = "200", description = "The content in the current data version.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist.")
    @ApiResponse(responseCode = "409", description = "The module is missing, the content is newer than the module, "
            + "or the migration failed; the problem type says which.")
    @ApiResponse(responseCode = "413", description = "The request body is larger than the server's limit.")
    @ApiResponse(responseCode = "422", description = "The content or the data version is missing, the data version "
            + "is no positive whole number, or the module rejects content that needed no migration.")
    @ApiResponse(responseCode = "429", description = "The user already runs as many migrations as allowed.")
    @PostMapping(path = "/{documentId}/migrations", consumes = MediaType.APPLICATION_JSON_VALUE)
    public DocumentViews.MigrationResponse migrate(@Parameter(description = "The project id.") @NotNull
                                                   @PathVariable("projectId") final UUID projectId,
                                                   @Parameter(description = "The document id.") @NotNull
                                                   @PathVariable("documentId") final UUID documentId,
                                                   @NotNull @RequestBody final DocumentViews.MigrationRequest body) {
        return this.responses.migrate(this.currentUser.require(), projectId, documentId, body.content(),
                intValue(body.dataVersion(), "data version"));
    }

    /**
     * Renames or moves a document.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param body       the new name or folder and the version the change is based on
     * @return the document after the change, without content
     */
    @NotNull
    @Operation(summary = "Renames or moves a document", description = "Renames the document, moves it into another "
            + "folder or to the top of the project, or both, as one change; the document keeps its id. To undo, send "
            + "the old name or folder with the new version. The project's activity records renames and moves; "
            + "neither is part of the content history. Moving a document out from under a folder that only some "
            + "people see needs an owner or administrator of the project, since it shows the document to more "
            + "people.")
    @ApiResponse(responseCode = "200", description = "The document after the change.")
    @ApiResponse(responseCode = "403", description = "The person may not change the document or the target folder, "
            + "or the move would show it to more people.")
    @ApiResponse(responseCode = "404", description = "The project, the document or the target folder does not "
            + "exist.")
    @ApiResponse(responseCode = "409", description = "The document changed since the client read it "
            + "(urn:parison:problem:version-conflict, with the members currentVersion and, if that version's save "
            + "had an id, currentSaveId), or the name is taken in the folder (urn:parison:problem:name-taken).")
    @ApiResponse(responseCode = "422", description = "The name or version is missing or invalid, or the document "
            + "would break the path limits (urn:parison:problem:path-limit). " + PathProblem.MEMBERS)
    @PatchMapping(path = "/{documentId}", consumes = MediaType.APPLICATION_JSON_VALUE)
    public DocumentViews.Summary change(@Parameter(description = "The project id.") @NotNull @PathVariable("projectId")
                                        final UUID projectId,
                                        @Parameter(description = "The document id.") @NotNull
                                        @PathVariable("documentId")
                                        final UUID documentId,
                                        @NotNull @RequestBody final DocumentViews.Change body) {
        final JsonNode folder = body.folder();
        return this.summaries.of(this.documents.measuredFor(List.of(this.documents.change(projectId, documentId,
                body.name(), folder != null, FolderController.folderOf(folder), body.version(),
                this.currentUser.require())), this.currentUser.require()).getFirst());
    }

    /**
     * Deletes a document by moving it to the trash.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param version    the version the deletion is based on
     * @return what went, with the id that undoes it
     */
    @NotNull
    @Operation(summary = "Deletes a document", description = "Moves the document to the trash with its content, "
            + "history, comments and each person's preferences of it, based on the version the client read: a "
            + "document someone changed since is not deleted. The answer carries the id that brings it back for a "
            + "day with POST /api/v1/projects/{projectId}/entries/deletions/{deletion}/undo. It is the deletion of "
            + "one entry of the tree (POST /api/v1/projects/{projectId}/entries/deletions).")
    @ApiResponse(responseCode = "200", description = "The document is in the trash; the body has the id that undoes "
            + "the deletion.")
    @ApiResponse(responseCode = "403", description = "The user's role is below EDITOR, or the person may not change "
            + "the document's folder.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist.")
    @ApiResponse(responseCode = "409", description = "The document changed since the client read it "
            + "(urn:parison:problem:version-conflict); the members currentVersion and currentSaveId say what it is "
            + "now. Or other documents take their content from it (urn:parison:problem:document-in-use; the member "
            + "documents names them); delete it through POST /entries/deletions to agree to it.")
    @ApiResponse(responseCode = "428", description = "The version is missing.")
    @DeleteMapping("/{documentId}")
    public FolderViews.EntriesDeleted delete(@Parameter(description = "The project id.") @NotNull
                                             @PathVariable("projectId") final UUID projectId,
                                             @Parameter(description = "The document id.") @NotNull
                                             @PathVariable("documentId") final UUID documentId,
                                             @Parameter(description = "The document's version the client read.")
                                             @Nullable @RequestParam(name = "version", required = false)
                                             final Long version) {
        return this.documents.delete(projectId, documentId, version, this.currentUser.require());
    }

    /**
     * Reads the document versions whose whole content an {@code If-Match} header says the client holds.
     *
     * <p>Only the tags a whole read answers count: {@code W/"v<version>"}, its strong form and
     * {@code W/"v<version>-migrated"}. A head read's tag and {@code *} name no version, since neither proves that the
     * client held the parts.
     *
     * @param header the header, or {@code null} if the request has none
     * @return the versions, or {@code null} if there is no header
     */
    @Nullable
    static List<Long> wholeVersions(@Nullable final String header) {
        if (header == null) {
            return null;
        }
        final List<Long> versions = new ArrayList<>();
        for (final String candidate : header.split(",", -1)) {
            final Matcher tag = WHOLE_TAG.matcher(candidate.strip());
            if (tag.matches()) {
                try {
                    versions.add(Long.parseLong(tag.group(1)));
                } catch (final NumberFormatException tooLong) {
                    // A version beyond a long is no version of any document.
                }
            }
        }
        return versions;
    }

    /**
     * Returns the entity tag of a document version.
     *
     * @param version the document's version
     * @return the weak tag, for example {@code W/"v3"}
     */
    @NotNull
    static String entityTag(final long version) {
        return "W/" + EntityTags.quote("v" + version);
    }

    /**
     * Returns the entity tag of a read's answer.
     *
     * <p>An answer that holds a head alone carries a tag of its own, {@code W/"v<version>-head"}, or
     * {@code W/"v<version>-head-migrated"} when it was migrated. A client that holds the whole content therefore never
     * gets a {@code 304} for a head read of the same version, nor the other way round: the two bodies differ.
     *
     * @param read the read
     * @return the weak tag of the answer
     */
    @NotNull
    static String tagOf(@NotNull final DocumentContent read) {
        final long version = read.document().version();
        if (read.headOnly()) {
            return "W/" + EntityTags.quote("v" + version + (read.migrated() ? "-head-migrated" : "-head"));
        }
        return read.migrated() ? migratedTag(version) : entityTag(version);
    }

    /**
     * Returns the entity tag of an answer a read migrated without storing it.
     *
     * <p>It differs from the stored version's tag, so a client that holds the stored content, perhaps in an older data
     * version, never gets a {@code 304} for it; it gets the migrated content until a save stores the migration.
     *
     * @param version the stored document version
     * @return the weak tag {@code W/"v<version>-migrated"}
     */
    @NotNull
    static String migratedTag(final long version) {
        return "W/" + EntityTags.quote("v" + version + "-migrated");
    }

    /**
     * Reads a whole number of a request body that must fit an {@code int}, without converting other JSON values.
     *
     * @param value the value, or {@code null} if the body has none
     * @param name  the value's name for the message
     * @return the number, or {@code null} if the value is missing or JSON {@code null}
     * @throws ApiException with status 422 if the value is not a whole number in the range of an {@code int}
     */
    @Nullable
    static Integer intValue(@Nullable final JsonNode value, @NotNull final String name) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isIntegralNumber() || !value.canConvertToInt()) {
            throw ApiException.invalid("The " + name + " must be a whole number of at most " + Integer.MAX_VALUE
                    + "; it is " + value);
        }
        return value.intValue();
    }

    /**
     * Reads a whole number of a request body that must fit a {@code long}, without converting other JSON values.
     *
     * @param value the value, or {@code null} if the body has none
     * @param name  the value's name for the message
     * @return the number, or {@code null} if the value is missing or JSON {@code null}
     * @throws ApiException with status 422 if the value is not a whole number in the range of a {@code long}
     */
    @Nullable
    static Long longValue(@Nullable final JsonNode value, @NotNull final String name) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (!value.isIntegralNumber() || !value.canConvertToLong()) {
            throw ApiException.invalid("The " + name + " must be a whole number; it is " + value);
        }
        return value.longValue();
    }
}
