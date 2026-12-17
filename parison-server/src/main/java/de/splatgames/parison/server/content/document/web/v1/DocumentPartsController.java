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

import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.Names;
import de.splatgames.parison.server.content.document.dto.PartViews;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.DocumentSummaries;
import de.splatgames.parison.server.content.document.service.parts.ObjectSearch;
import de.splatgames.parison.server.content.document.service.parts.PartedDocument;
import de.splatgames.parison.server.content.document.service.parts.PartedStorage;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.reference.dto.ReferenceViews;
import de.splatgames.parison.server.identity.account.service.CurrentUser;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.databind.JsonNode;

/**
 * Reads and saves documents stored in parts part by part, at
 * {@code /api/v1/projects/{projectId}/documents/{documentId}/parts}.
 *
 * <p>A document whose type is stored in parts is a head and named parts; see {@link DocumentService#saveParts} for
 * the rules. Reading needs the project role {@code VIEWER}, saving and restoring {@code EDITOR}; a document in a
 * folder the person may not see is {@code 404}, as for every document request. The whole content of such a document
 * can still be read and replaced through the document endpoints, in its whole form: the head under {@code head} and
 * the parts under {@code parts}. Every refusal is an RFC 9457 problem document. The controller is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Tag(name = "Document parts", description = "The parts of documents stored in parts, read and saved one by one.")
@RestController
@RequestMapping(path = "/api/v1/projects/{projectId}/documents/{documentId}/parts",
        produces = MediaType.APPLICATION_JSON_VALUE)
public class DocumentPartsController {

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
     * Creates the controller.
     *
     * @param documents   applies the document rules
     * @param currentUser returns the account of the current request
     * @param summaries   describes documents with their users and progress
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentPartsController(@NotNull final DocumentService documents,
                                   @NotNull final CurrentUser currentUser,
                                   @NotNull final DocumentSummaries summaries) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");
        this.summaries = Objects.requireNonNull(summaries, "summaries");
    }

    /**
     * Lists a page of the parts of a document without their content.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param after      only parts whose key comes after this one, or {@code null} for the first page
     * @param limit      the page size, or {@code null} for the largest
     * @return the page, sorted by key
     */
    @NotNull
    @Operation(summary = "Lists the parts of a document", description = "Returns a page of the parts of a document "
            + "stored in parts with their key, revision, hash, size and data version, sorted by key character by "
            + "character, and the head's revision, without any content. A page holds at most limit parts (1 to 4096, "
            + "4096 if absent); next is the key to pass as after for the following page, null on the last one. A "
            + "client compares revisions or hashes with what it holds and reads only the parts that changed.")
    @ApiResponse(responseCode = "200", description = "The parts.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist, or the person may "
            + "not see it.")
    @ApiResponse(responseCode = "409", description = "urn:parison:problem:module-missing: the module is not "
            + "installed.")
    @ApiResponse(responseCode = "422", description = "The document's type is stored whole, the limit is out of range, "
            + "or after is no valid key.")
    @GetMapping
    public PartViews.Index index(@Parameter(description = "The project id.") @NotNull
                                 @PathVariable("projectId") final UUID projectId,
                                 @Parameter(description = "The document id.") @NotNull
                                 @PathVariable("documentId") final UUID documentId,
                                 @Parameter(description = "Only parts whose key comes after this one; the next of "
                                         + "the previous page.")
                                 @Nullable @RequestParam(name = "after", required = false)
                                 final String after,
                                 @Parameter(description = "The page size, 1 to 4096.") @Nullable
                                 @RequestParam(name = "limit", required = false) final Integer limit) {
        final PartedDocument.Index index = this.documents.partIndex(projectId, documentId, after, limit,
                this.currentUser.require());
        final List<PartViews.IndexEntry> parts = new ArrayList<>(index.parts().size());
        for (final PartedDocument.Part row : index.parts()) {
            parts.add(new PartViews.IndexEntry(row.key(), row.revision(), Objects.requireNonNull(row.hash()),
                    row.bytes(), row.dataVersion(), row.saveId()));
        }
        return new PartViews.Index(this.summaries.of(index.document()), index.document().headRevision(), parts,
                index.next());
    }

    /**
     * Reads the head and some parts of a document.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param body       the keys and whether to read the head
     * @return the head and the parts
     */
    @NotNull
    @Operation(summary = "Reads parts of a document", description = "Returns the named parts of a document stored in "
            + "parts, and its head when asked, in the module's current data version: a head or part stored in an "
            + "older data version is migrated and stored first. Keys that name no part are listed under absent. The "
            + "answer holds at most 8 MiB of part content; parts beyond it, in the order asked, are listed under "
            + "omitted for the next read. A read names at most 2048 keys. It is a POST because the keys of a "
            + "viewport do not fit a URL.")
    @ApiResponse(responseCode = "200", description = "The head and the parts.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist, or the person may "
            + "not see it.")
    @ApiResponse(responseCode = "409", description = "The module is missing, the document is newer than the module, "
            + "or a migration failed; the problem type says which.")
    @ApiResponse(responseCode = "422", description = "The keys are missing or malformed, there are more than 2048, "
            + "or the document's type is stored whole.")
    @PostMapping(path = "/read", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PartViews.Read read(@Parameter(description = "The project id.") @NotNull
                               @PathVariable("projectId") final UUID projectId,
                               @Parameter(description = "The document id.") @NotNull
                               @PathVariable("documentId") final UUID documentId,
                               @NotNull @RequestBody final PartViews.ReadRequest body) {
        if (body.keys() == null) {
            throw ApiException.invalid("The keys are missing; send the keys of the parts to read");
        }
        final List<String> keys = new ArrayList<>(body.keys().size());
        for (final String key : body.keys()) {
            if (key == null) {
                throw ApiException.invalid("A key is null; send the keys as strings");
            }
            keys.add(key);
        }
        final PartedDocument.Read read = this.documents.readParts(projectId, documentId, keys,
                Boolean.TRUE.equals(body.head()), this.currentUser.require());
        return new PartViews.Read(this.summaries.of(read.document()), read.dataVersion(), read.head() == null ? null
                : new PartViews.Head(read.head(), read.document().headRevision(), read.document().headSaveId()),
                views(read.parts()),
                read.absent(), read.omitted());
    }

    /**
     * Tells which documents use the objects of some layers.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param kind       the object kind's name
     * @param layers     the layer ids
     * @return the uses
     */
    @NotNull
    @Operation(summary = "Lists where the objects of layers are used", description = "Returns the documents the "
            + "person sees that refer to an object on one of the named layers, such as the characters that stand at "
            + "places on an object layer of a map. References held by objects of the same layers do not count. A save "
            + "whose head drops a layer in use is refused by the same rule, so a client asks here before it deletes "
            + "a layer. Objects of a kind no reference kind guards are never in use.")
    @ApiResponse(responseCode = "200", description = "The uses.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist, or the person may "
            + "not see it.")
    @ApiResponse(responseCode = "409", description = "The module of the document is missing or turned off.")
    @ApiResponse(responseCode = "422", description = "No layer or more than 100 are named, the kind is missing, or "
            + "the document's type stores no objects of the kind.")
    @GetMapping("/layer-uses")
    public ReferenceViews.Uses layerUses(@Parameter(description = "The project id.") @NotNull
                                         @PathVariable("projectId") final UUID projectId,
                                         @Parameter(description = "The document id.") @NotNull
                                         @PathVariable("documentId") final UUID documentId,
                                         @Parameter(description = "The object kind's name, such as objects.") @NotNull
                                         @RequestParam(name = "kind", defaultValue = "") final String kind,
                                         @Parameter(description = "The layer ids, 1 to 100; repeat the parameter for "
                                                 + "each.") @NotNull
                                         @RequestParam(name = "layer", defaultValue = "") final List<String> layers) {
        return this.documents.layerUses(projectId, documentId, kind, layers, this.currentUser.require());
    }

    /**
     * Saves the head and some parts of a document.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param body       the data version, the head and the parts
     * @param changeKind the kind of change the content history records, or {@code null} for an edit
     * @return what the save stored
     */
    @NotNull
    @Operation(summary = "Saves parts of a document", description = "Stores the head and the named parts of a "
            + "document stored in parts in one transaction, each based on the revision the client read. The module "
            + "checks the head with its head codec and every part with the codec of its kind, and the stored content "
            + "is their canonical encoding; JSON null as a part's content removes the part. A part that equals its "
            + "stored content is not written; when anything changes, the document's version rises by one and becomes "
            + "the revision of every part and of the head the save writes, and the content history records the "
            + "changed leaves of each written part with the kind the header " + ContentChangeKind.HEADER + " names. "
            + "A save names at most 1024 parts of at most 1 MiB each, and the body has at most 16 MiB; a large "
            + "document is saved over several calls. A 409 names its reason in the problem type, checked in this "
            + "order: urn:parison:problem:module-missing if the module is not installed or turned off; "
            + "urn:parison:problem:data-version if the stored head or the sent dataVersion is not the module's "
            + "current data version; urn:parison:problem:version-conflict if a part or the head changed since the "
            + "client read it, with the problem property conflicts listing every such key, the head as @head, "
            + "currentVersion with the document's version, and current with, per conflicting key, its revision "
            + "now (0 for a part that does not exist) and the saveId of the save that wrote it last, if it had "
            + "one. Saves of different parts never conflict. A save may carry saveId, an id the client chose for "
            + "it; the head and each part keep the id of the save that wrote them last. A head or part that this "
            + "save's id wrote last counts as written, whatever base revision is sent, and so does the removal of "
            + "an absent part while the document's current version comes from this id: a save that was stored but "
            + "never answered is sent again unchanged and answered 200 with what is stored, raising no version; "
            + "urn:parison:problem:edit-refused if the head drops a layer whose objects documents the person sees "
            + "refer to, with the problem property usedLayers listing every layer that has to stay, as kind, layer "
            + "and documents, and documents listing all those documents: a head that keeps these layers besides its "
            + "own is accepted. Nothing is stored then.")
    @ApiResponse(responseCode = "200", description = "What the save stored.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist, or the person may "
            + "not see it.")
    @ApiResponse(responseCode = "409", description = "The module is missing or turned off, the data version differs, "
            + "or a part changed since the client read it; the problem type says which.")
    @ApiResponse(responseCode = "413", description = "A part or the body is larger than allowed.")
    @ApiResponse(responseCode = "422", description = "A value is missing or malformed, a key is named twice, there "
            + "are more than 1024 parts, the module rejects the content, the document's type is stored whole, "
            + ContentChangeKind.HEADER + " names no kind, or saveId is not 1 to 64 of the characters A-Z, a-z, 0-9, "
            + "- and _.")
    @PatchMapping(consumes = MediaType.APPLICATION_JSON_VALUE)
    public PartViews.Saved save(@Parameter(description = "The project id.") @NotNull
                                @PathVariable("projectId") final UUID projectId,
                                @Parameter(description = "The document id.") @NotNull
                                @PathVariable("documentId") final UUID documentId,
                                @NotNull @RequestBody final PartViews.SaveRequest body,
                                @Parameter(description = "Why the content changes, as the content history records "
                                        + "it: edit (the default), restore or import.", example = "edit",
                                        in = ParameterIn.HEADER)
                                @Nullable @RequestHeader(name = ContentChangeKind.HEADER, required = false)
                                final String changeKind) {
        final ContentChangeKind kind = ContentChangeKind.fromLabel(changeKind);
        final Integer dataVersion = DocumentController.intValue(body.dataVersion(), "data version");
        if (dataVersion == null) {
            throw ApiException.invalid("The data version is missing; send the data version of the content");
        }
        PartedDocument.HeadChange head = null;
        if (body.head() != null) {
            if (body.head().content() == null || body.head().content().isNull()) {
                throw ApiException.invalid("The head's content is missing; leave out the head to keep it");
            }
            head = new PartedDocument.HeadChange(body.head().content(), required(body.head().baseRevision(),
                    "head's base revision"));
        }
        final List<PartedDocument.PartChange> parts = new ArrayList<>();
        if (body.parts() != null) {
            for (final PartViews.PartChange change : body.parts()) {
                if (change == null || change.key() == null) {
                    throw ApiException.invalid("A part change has no key");
                }
                if (change.content() == null) {
                    throw ApiException.invalid("The part " + change.key() + " has no content; send null as its "
                            + "content to remove it");
                }
                parts.add(new PartedDocument.PartChange(change.key(), change.content().isNull() ? null
                        : change.content(), required(change.baseRevision(), "base revision of " + change.key())));
            }
        }
        return this.saved(this.documents.saveParts(projectId, documentId, new PartedDocument.Save(dataVersion, head,
                parts, Names.saveId(body.saveId())), kind, this.currentUser.require()));
    }

    /**
     * Restores one part, or the whole document, as it was at a time.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param body       the time and the part
     * @return what the restore stored
     */
    @NotNull
    @Operation(summary = "Restores parts of a document as they were", description = "Writes back one part, or the "
            + "head and every part, as they were at the given time: the newest state the history kept at or before "
            + "it. A part that did not exist then is removed. The restore is an ordinary save without a revision "
            + "check, recorded in the content history as a restore, so restoring a later time undoes it. The time "
            + "may not lie more than a minute in the future, which allows for clocks that disagree a little, nor "
            + "before what the history keeps (365 days by default).")
    @ApiResponse(responseCode = "200", description = "What the restore stored.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist, or the person may "
            + "not see it.")
    @ApiResponse(responseCode = "409", description = "The module is missing or turned off, the data version differs, "
            + "or migrating a kept state failed; the problem type says which.")
    @ApiResponse(responseCode = "422", description = "The time is missing, more than a minute in the future or too "
            + "old, the key is malformed, or the document's type is stored whole.")
    @PostMapping(path = "/restore", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PartViews.Saved restore(@Parameter(description = "The project id.") @NotNull
                                   @PathVariable("projectId") final UUID projectId,
                                   @Parameter(description = "The document id.") @NotNull
                                   @PathVariable("documentId") final UUID documentId,
                                   @NotNull @RequestBody final PartViews.RestoreRequest body) {
        return this.saved(this.documents.restoreParts(projectId, documentId, body.at(), body.key(),
                this.currentUser.require()));
    }

    /**
     * Searches the objects of one object kind of a document stored in parts by name, class and display name.
     *
     * @param projectId  the project id
     * @param documentId the document id
     * @param body       the kind, the query, the layers and the limit
     * @return the matching objects, whether more matched, the document version and the skipped buckets
     */
    @NotNull
    @Operation(summary = "Searches the objects of a document by name", description = "Finds the objects of one "
            + "object kind of a document stored in parts in every bucket the server stores, not only those a client "
            + "loaded. An object matches when its name, its class (the field type), its name in words "
            + "(chimney_market_inn as chimney market inn) or its display name (the first non-blank text property "
            + "displayName, display_name, title or label, from properties stored as an object or as a list of "
            + "{name, value} entries) contains the query; both are compared in Unicode normalization form NFC with "
            + "their case folded, so STRASSE finds Straße. Other properties, numbers and booleans are not searched. "
            + "The search reads a name index that every save keeps in step, never the buckets; a document stored "
            + "before the index existed is indexed once, at its first search. layers limits the search to those "
            + "layers (absent: every layer of the kind, however many; empty: none). The results come by layer id "
            + "and then by object id, character by character, at most limit of them (1 to 200, 50 if absent); "
            + "truncated says whether more matched. Each result carries what a list shows: layer, id, name, type, "
            + "displayName and the anchor x and y; read the bucket for the whole object. version is the document "
            + "version the answer was computed at, so a client whose document moved on searches again; skipped "
            + "counts the buckets of the searched layers whose content could not be read, whose objects are never "
            + "found. A person may search 5 times a second with bursts of 10 over all their requests; beyond that "
            + "the answer is 429 with Retry-After. The database answers within 5 seconds or the search fails. "
            + "Reading needs the project role VIEWER, as a parts read; a document in a folder the person may not see "
            + "is 404. It is a POST because the layers of a map do not fit a URL.")
    @ApiResponse(responseCode = "200", description = "The matching objects.")
    @ApiResponse(responseCode = "404", description = "The project or the document does not exist, or the person may "
            + "not see it.")
    @ApiResponse(responseCode = "409", description = "urn:parison:problem:module-missing: the module is not "
            + "installed.")
    @ApiResponse(responseCode = "422", description = "The document's type is stored whole, the kind is missing or no "
            + "object kind of the type, the query is missing, blank or longer than 100 characters, a layer is no "
            + "valid layer id or more than 256 are named, or the limit is no whole number from 1 to 200.")
    @ApiResponse(responseCode = "429", description = "The person searched more than 5 times a second, beyond a burst "
            + "of 10; the Retry-After header says in how many seconds the next search fits.")
    @PostMapping(path = "/objects/search", consumes = MediaType.APPLICATION_JSON_VALUE)
    public PartViews.ObjectSearch searchObjects(@Parameter(description = "The project id.") @NotNull
                                                @PathVariable("projectId") final UUID projectId,
                                                @Parameter(description = "The document id.") @NotNull
                                                @PathVariable("documentId") final UUID documentId,
                                                @NotNull @RequestBody final PartViews.ObjectSearchRequest body) {
        final List<String> layers = body.layers() == null ? null : new ArrayList<>(body.layers().size());
        if (layers != null) {
            for (final String layer : Objects.requireNonNull(body.layers())) {
                if (layer == null) {
                    throw ApiException.invalid("A layer is null; send the layers as strings");
                }
                layers.add(layer);
            }
        }
        final ObjectSearch.Result found = this.documents.searchObjects(projectId, documentId, body.kind(),
                body.query(), layers, DocumentController.intValue(body.limit(), "limit"), this.currentUser.require());
        final List<PartViews.ObjectSearchResult> results = new ArrayList<>(found.results().size());
        for (final ObjectSearch.Found object : found.results()) {
            results.add(new PartViews.ObjectSearchResult(object.layer(), object.id(), object.name(), object.type(),
                    object.displayName(), object.x(), object.y()));
        }
        return new PartViews.ObjectSearch(results, found.truncated(), found.version(), found.skipped());
    }

    /**
     * Describes what a save or a restore stored.
     *
     * @param saved the outcome
     * @return the body
     */
    @NotNull
    private PartViews.Saved saved(@NotNull final PartedDocument.Saved saved) {
        return new PartViews.Saved(this.summaries.of(saved.document()), saved.document().headRevision(),
                saved.head(), views(saved.parts()), saved.document().headSaveId());
    }

    /**
     * Describes parts with their content.
     *
     * @param rows the parts; a row without content is a part that does not exist
     * @return the parts
     */
    @NotNull
    private static List<PartViews.Part> views(@NotNull final List<PartedDocument.Part> rows) {
        final List<PartViews.Part> parts = new ArrayList<>(rows.size());
        for (final PartedDocument.Part row : rows) {
            parts.add(row.content() == null ? new PartViews.Part(row.key(), null, 0, null, null)
                    : new PartViews.Part(row.key(), PartedStorage.parse(row.content()), row.revision(), row.hash(),
                    row.saveId()));
        }
        return parts;
    }

    /**
     * Reads a required whole number of a request body.
     *
     * @param value the value, or {@code null} if the body has none
     * @param name  the value's name for the message
     * @return the number
     * @throws ApiException with status 422 if the value is missing or not a whole number
     */
    private static long required(@Nullable final JsonNode value, @NotNull final String name) {
        final Long number = DocumentController.longValue(value, name);
        if (number == null) {
            throw ApiException.invalid("The " + name + " is missing; send 0 for a part you believe absent");
        }
        return number;
    }
}
