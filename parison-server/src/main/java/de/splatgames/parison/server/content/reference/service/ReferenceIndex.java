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

package de.splatgames.parison.server.content.reference.service;

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.payload.PayloadDefinition;
import de.splatgames.parison.module.api.reference.AssetRef;
import de.splatgames.parison.module.api.reference.FoundReference;
import de.splatgames.parison.module.api.reference.ReferenceFinder;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.module.api.reference.References;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.service.PayloadMigrator;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.content.reference.persistence.ReferenceStore;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Keeps the index of references in step with what documents store.
 *
 * <p>Every path that writes a document's content calls here in the same transaction, with the content it stores: the
 * service finds the references with the type's codecs ({@link References#find}) and replaces the document's rows, or
 * the rows of the parts it wrote. Nothing in a module writes an extractor; a value counts as a reference because its
 * codec is marked.
 *
 * <h2>Rows</h2>
 * A document stored whole has its rows under the empty part key. A document stored in parts has the head's rows under
 * {@value #HEAD} and each part's rows under the part's key; a save replaces only the rows of the head and the parts it
 * writes, and a removed part loses its rows. Only rows that changed are written, and the files that new rows point at
 * are locked first, so a deletion of such a file at the same time cannot miss them.
 *
 * <h2>Marks</h2>
 * A document indexed whole is marked with its module, the module's version and the data version; the
 * {@link ReferenceRebuild} indexes every document again whose mark differs from what its installed module gives now. A
 * save of some parts leaves the mark as it is, so a document stored in parts that was never indexed whole is found by
 * the next rebuild.
 *
 * <h2>A finder that fails</h2>
 * Where a type's {@link ReferenceFinder} or a contribution it reads fails, the references it found before stay for
 * as long as the content names them at the same place, and the document is marked as one to index again, so the next
 * start asks the finder once more.
 *
 * <h2>Content that does not decode</h2>
 * Stored content always decoded when it was stored. Should a codec refuse it anyway (a module changed its rules without
 * a data fix), its references are dropped and the server log says which document, so the save still goes through.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ReferenceStore
 */
@Component
public class ReferenceIndex {

    /**
     * The part key of the rows of a document stored whole.
     */
    public static final String WHOLE = "";

    /**
     * The part key of the rows of a head.
     */
    public static final String HEAD = "@head";

    /**
     * What the mark of a document ends with whose finder failed; no module gives such a mark, so the document is
     * indexed again at the next start.
     */
    private static final String AGAIN = " again";

    /**
     * Logs content that does not decode.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ReferenceIndex.class);

    /**
     * Stores the rows.
     */
    @NotNull
    private final ReferenceStore store;

    /**
     * The installed modules, for the definitions and versions of document types.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Brings payloads older than their contributor to its current data version in memory, so their references are
     * found as the contributor reads them.
     */
    @NotNull
    private final PayloadMigrator payloads;

    /**
     * Creates the component.
     *
     * @param store    stores the rows
     * @param registry the installed modules
     * @param payloads migrates payloads in memory
     * @throws NullPointerException if an argument is {@code null}
     */
    public ReferenceIndex(@NotNull final ReferenceStore store,
                          @NotNull final ModuleRegistry registry,
                          @NotNull final PayloadMigrator payloads) {
        this.store = Objects.requireNonNull(store, "store");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.payloads = Objects.requireNonNull(payloads, "payloads");
    }

    /**
     * Indexes the whole content of a document stored whole.
     *
     * @param document   the document, as stored
     * @param definition its type's definition
     * @param content    its content in the current data version
     * @return the documents the content newly holds that the project does not have
     */
    @NotNull
    @Unmodifiable
    public Set<UUID> indexWhole(@NotNull final DocumentEntity document,
                           @NotNull final DocumentDefinition<?> definition,
                           @NotNull final JsonNode content) {
        return this.indexWhole(document, definition, content, true);
    }

    /**
     * Indexes the whole content of a document stored whole as {@link #indexWhole} does, but fails instead of waiting
     * when another transaction holds a file or document the content points at.
     *
     * @param document   the document, as stored
     * @param definition its type's definition
     * @param content    its content in the current data version
     * @throws org.springframework.dao.CannotAcquireLockException if another transaction holds a target
     */
    public void indexWholeAtOnce(@NotNull final DocumentEntity document,
                                 @NotNull final DocumentDefinition<?> definition,
                                 @NotNull final JsonNode content) {
        this.indexWhole(document, definition, content, false);
    }

    /**
     * Indexes the whole content of a document stored whole.
     *
     * @param document   the document, as stored
     * @param definition its type's definition
     * @param content    its content in the current data version
     * @param waiting    whether a target another transaction holds is waited for; otherwise it is a failure
     * @return the documents the content newly holds that the project does not have
     */
    @NotNull
    @Unmodifiable
    private Set<UUID> indexWhole(@NotNull final DocumentEntity document,
                                 @NotNull final DocumentDefinition<?> definition,
                                 @NotNull final JsonNode content,
                                 final boolean waiting) {
        final List<ReferenceStore.Row> rows = new ArrayList<>();
        final ContributedReferences contributed = this.contributed(definition);
        this.collect(document.id(), WHOLE, definition.codec(), content, rows,
                PayloadRows.once(() -> this.store.ofDocument(document.id())), contributed);
        final Set<UUID> missing = waiting
                ? this.store.replace(document.projectId(), document.id(), null, rows, ReferenceKind.ASSET.id(),
                        this.holdingKinds())
                : this.store.replaceAtOnce(document.projectId(), document.id(), rows, ReferenceKind.ASSET.id(),
                        this.holdingKinds());
        this.mark(document, definition, contributed);
        return missing;
    }

    /**
     * Indexes what a save of a document stored in parts wrote.
     *
     * <p>When the finder failed, the document's mark is replaced by one no module gives, so it is indexed again.
     *
     * @param document the document, as stored
     * @param head     the head the save wrote, or {@code null} if it left the head
     * @param parts    the content per part key the save wrote, {@code null} for a removed part
     * @param whole    whether these are the head and every part the document has, as when it is created or replaced
     *                 whole; its other rows are then dropped and the document is marked
     */
    public void indexParts(@NotNull final DocumentEntity document,
                           @Nullable final JsonNode head,
                           @NotNull final Map<String, JsonNode> parts,
                           final boolean whole) {
        final DocumentDefinition<?> definition = this.definition(document.moduleId(), document.typeName())
                .filter(DocumentDefinition::storedInParts).orElse(null);
        if (definition == null) {
            LOG.warn("Document {} of {}:{} is stored in parts by a type no installed module declares so; its "
                    + "references are left as they were", document.id(), document.moduleId(), document.typeName());
            return;
        }
        final ContributedReferences contributed = this.contributed(definition);
        final List<String> keys = new ArrayList<>(parts.keySet());
        if (head != null) {
            keys.add(HEAD);
        }
        final List<ReferenceStore.Row> rows = this.rowsOfParts(document.id(), definition, head, parts, contributed,
                () -> this.store.ofDocument(document.id()));
        this.store.replace(document.projectId(), document.id(), whole ? null : keys, rows,
                ReferenceKind.ASSET.id(), this.holdingKinds());
        if (whole || contributed.failed()) {
            this.mark(document, definition, contributed);
        }
    }

    /**
     * Finds the rows of some parts of a document again, without writing them.
     *
     * @param document    the document, whose lock the caller holds
     * @param definition  its type's definition, stored in parts
     * @param head        the head, or {@code null} if it is not part of this
     * @param parts       the content per part key
     * @param contributed finds what the type's finder knows; one instance serves every page of a document
     * @param known       the rows of the document's content by part key, as {@link #known} read them
     * @return the parts' rows
     */
    @NotNull
    List<ReferenceStore.Row> read(@NotNull final DocumentEntity document,
                                  @NotNull final DocumentDefinition<?> definition,
                                  @Nullable final JsonNode head,
                                  @NotNull final Map<String, JsonNode> parts,
                                  @NotNull final ContributedReferences contributed,
                                  @NotNull final Map<String, List<ReferenceStore.Row>> known) {
        final List<String> keys = new ArrayList<>(parts.keySet());
        if (head != null) {
            keys.add(HEAD);
        }
        return this.rowsOfParts(document.id(), definition, head, parts, contributed, () -> rowsOf(known, keys));
    }

    /**
     * Replaces the rows of a document's whole content and marks it, in one step: the files all of them point at are
     * locked together, in the order every save locks them, so the two never wait for each other.
     *
     * @param document    the document, whose lock the caller holds
     * @param definition  its type's definition
     * @param rows        the rows of its head and of every part it has
     * @param contributed what the pieces were asked with
     * @param known       the rows the document's content has now, as {@link #known} read them
     */
    void rewrite(@NotNull final DocumentEntity document,
                 @NotNull final DocumentDefinition<?> definition,
                 @NotNull final List<ReferenceStore.Row> rows,
                 @NotNull final ContributedReferences contributed,
                 @NotNull final Map<String, List<ReferenceStore.Row>> known) {
        this.store.replaceRows(document.projectId(), document.id(), known.values().stream().flatMap(List::stream)
                .toList(), rows, ReferenceKind.ASSET.id(), this.holdingKinds());
        this.mark(document, definition, contributed);
    }

    /**
     * Finds the rows of a head and of some parts.
     *
     * @param documentId  the document, for the log
     * @param definition  its type's definition, stored in parts
     * @param head        the head, or {@code null} if it is not part of this
     * @param parts       the content per part key, {@code null} for a removed part
     * @param contributed finds what the type's finder knows
     * @param before      reads the rows the document has now, asked at most once and only where they are needed
     * @return the rows
     */
    @NotNull
    private List<ReferenceStore.Row> rowsOfParts(@NotNull final UUID documentId,
                                                 @NotNull final DocumentDefinition<?> definition,
                                                 @Nullable final JsonNode head,
                                                 @NotNull final Map<String, JsonNode> parts,
                                                 @NotNull final ContributedReferences contributed,
                                                 @NotNull final Supplier<List<ReferenceStore.Row>> before) {
        final DocumentParts<?, ?> declared = definition.requireParts();
        final List<ReferenceStore.Row> rows = new ArrayList<>();
        final Supplier<List<ReferenceStore.Row>> previous = PayloadRows.once(before);
        if (head != null) {
            this.collect(documentId, HEAD, declared.headCodec(), head, rows, previous, contributed);
        }
        for (final Map.Entry<String, JsonNode> part : parts.entrySet()) {
            final JsonNode content = part.getValue();
            if (content == null) {
                continue;
            }
            final PartKind<?> kind = PartKey.isValid(part.getKey())
                    ? declared.kind(PartKey.of(part.getKey()).kind()).orElse(null) : null;
            if (kind == null) {
                LOG.warn("Part {} of document {} is of a kind its module does not declare; its references are not "
                        + "indexed", part.getKey(), documentId);
                continue;
            }
            this.collect(documentId, part.getKey(), kind.codec(), content, rows, previous, contributed);
        }
        return rows;
    }

    /**
     * Points the file references of a document's content at other files, as an import does when the files it brings
     * get new ids.
     *
     * <p>A file reference's encoding is the core's ({@link AssetRef}), so its id can be replaced wherever a marked
     * codec found one, whatever the module's record looks like. A reference to a file the map does not name is left as
     * it is. A document stored in parts is searched head and part by part, with the codecs a save uses.
     *
     * <p>No revision moves along: a reference that pinned a revision follows the new file from then on, and
     * {@code losses} is told once per document that lost a pin. It is told as well which old ids a document still names
     * because the module that knows its references failed or is missing: such content is re-pointed by the form of its
     * values ({@link ReferenceRemap#byShape(JsonNode)}), which leaves an id inside a longer text.
     *
     * @param definition the type's definition
     * @param content    the whole content in the current data version and canonical encoding; it is not changed
     * @param fileIds    the new id of each file by its old id
     * @param losses     called once if a pin was lost or old ids are left
     * @return the content with the references changed, a copy if anything changed, else {@code content} itself
     */
    @NotNull
    public JsonNode remapFiles(@NotNull final DocumentDefinition<?> definition,
                               @NotNull final JsonNode content,
                               @NotNull final Map<UUID, UUID> fileIds,
                               @NotNull final Consumer<RemapLosses> losses) {
        return this.remapFiles(definition, content, fileIds, Map.of(), losses);
    }

    /**
     * Points the file references of a document's content at other files and their pins at the revisions the new files
     * hold, as an archive import does when the files it brings get new ids and new revision numbers.
     *
     * <p>As {@link #remapFiles(DocumentDefinition, JsonNode, Map, Consumer)}; a reference that pinned a revision the
     * new file holds keeps its pin, with the revision's new number. A pin on a revision the new file does not hold is
     * dropped, and {@code losses} is told once per document that lost one.
     *
     * @param definition the type's definition
     * @param content    the whole content in the current data version and canonical encoding; it is not changed
     * @param fileIds    the new id of each file by its old id
     * @param revisions  the new number of each revision the new files hold, by old file id and old number
     * @param losses     called once if a pin was lost or old ids are left
     * @return the content with the references changed, a copy if anything changed, else {@code content} itself
     */
    @NotNull
    public JsonNode remapFiles(@NotNull final DocumentDefinition<?> definition,
                               @NotNull final JsonNode content,
                               @NotNull final Map<UUID, UUID> fileIds,
                               @NotNull final Map<UUID, Map<Integer, Integer>> revisions,
                               @NotNull final Consumer<RemapLosses> losses) {
        return this.remapFiles(definition, content, fileIds, revisions, Map.of(), losses);
    }

    /**
     * Points the file references of a document's content at other files and revisions, and its document references
     * at other documents, as an archive import does when the files and documents it brings get new ids.
     *
     * <p>As {@link #remapFiles(DocumentDefinition, JsonNode, Map, Map, Consumer)}; a reference of the core's kind
     * {@code document} to a document named in {@code documentIds} is changed to that document's new id, and so is
     * every reference of a module's kind whose target is such a document or an element inside it, the owners of parts
     * ({@link ReferenceKind#OWNER}) and what the type's {@link ReferenceFinder} finds.
     *
     * @param definition  the type's definition
     * @param content     the whole content in the current data version and canonical encoding; it is not changed
     * @param fileIds     the new id of each file by its old id
     * @param revisions   the new number of each revision the new files hold, by old file id and old number
     * @param documentIds the new id of each document by its old id
     * @param losses      called once if a pin was lost or old ids are left
     * @return the content with the references changed, a copy if anything changed, else {@code content} itself
     */
    @NotNull
    public JsonNode remapFiles(@NotNull final DocumentDefinition<?> definition,
                               @NotNull final JsonNode content,
                               @NotNull final Map<UUID, UUID> fileIds,
                               @NotNull final Map<UUID, Map<Integer, Integer>> revisions,
                               @NotNull final Map<String, String> documentIds,
                               @NotNull final Consumer<RemapLosses> losses) {
        final ReferenceRemap remap = new ReferenceRemap(fileIds, revisions, documentIds);
        if (remap.isEmpty()) {
            return content;
        }
        final JsonNode copy = content.deepCopy();
        final PayloadRows.Contributors contributors = this.contributors("imported " + definition.type());
        final ContributedReferences finder = this.contributed(definition);
        boolean changed = false;
        if (!definition.storedInParts()) {
            changed = remap(copy, definition.codec(), contributors, remap);
            changed |= follow(WHOLE, copy, finder, remap);
        } else {
            final DocumentParts<?, ?> declared = definition.requireParts();
            final JsonNode head = copy.get(DocumentParts.HEAD);
            if (head != null) {
                changed = remap(head, declared.headCodec(), contributors, remap);
                changed |= follow(HEAD, head, finder, remap);
            }
            final JsonNode parts = copy.get(DocumentParts.PARTS);
            if (parts != null && parts.isObject()) {
                for (final Map.Entry<String, JsonNode> part : parts.properties()) {
                    final PartKind<?> kind = PartKey.isValid(part.getKey())
                            ? declared.kind(PartKey.of(part.getKey()).kind()).orElse(null) : null;
                    if (kind != null) {
                        changed |= remap(part.getValue(), kind.codec(), contributors, remap);
                        changed |= follow(part.getKey(), part.getValue(), finder, remap);
                    }
                }
            }
        }
        final RemapLosses lost = new RemapLosses(remap.lostPin(), remap.left());
        if (!lost.isEmpty()) {
            losses.accept(lost);
        }
        return changed ? copy : content;
    }

    /**
     * Re-points the references of one piece that the type's finder knows; where the finder failed, what has the form
     * of a reference.
     *
     * @param partKey the piece's part key
     * @param piece   the piece, a copy the caller owns
     * @param finder  finds what the type's finder knows
     * @param remap   the new ids
     * @return {@code true} if a reference was changed
     */
    private static boolean follow(@NotNull final String partKey,
                                  @NotNull final JsonNode piece,
                                  @NotNull final ContributedReferences finder,
                                  @NotNull final ReferenceRemap remap) {
        final boolean found = remap.follow(piece, finder.of(partKey, piece));
        return finder.failed() ? remap.byShape(piece) || found : found;
    }

    /**
     * Re-points the references of one piece of content in place: the host's own, then those inside its payloads.
     *
     * <p>The host's references are found first, on the piece as it is; the payloads are found after, and their data is
     * the contributors', which the host's codec does not look into.
     *
     * @param piece        the content, a copy the caller owns
     * @param codec        the codec of the piece
     * @param contributors reads payloads
     * @param remap        the new ids
     * @return {@code true} if a reference was changed
     */
    static boolean remap(@NotNull final JsonNode piece,
                         @NotNull final Codec<?> codec,
                         @NotNull final PayloadRows.Contributors contributors,
                         @NotNull final ReferenceRemap remap) {
        final boolean own = remap.viaCodec(piece, codec);
        return PayloadRows.remap(piece, codec, contributors, remap) || own;
    }

    /**
     * Counts the documents that use one target of a kind, those nobody but the server may see included, and those in
     * the trash while they can still be restored; the rows of comments do not count.
     *
     * @param projectId  the project
     * @param kind       the target's kind
     * @param target     the target
     * @param restorable the moment after which a deletion can still be undone; documents deleted at or before it do
     *                   not count
     * @return the number of documents
     * @throws NullPointerException if an argument is {@code null}
     */
    public int userCount(@NotNull final UUID projectId, @NotNull final ReferenceKind kind,
                         @NotNull final String target, @NotNull final Instant restorable) {
        return this.store.userCount(Objects.requireNonNull(projectId, "projectId"),
                Objects.requireNonNull(kind, "kind").id(), Objects.requireNonNull(target, "target"),
                Objects.requireNonNull(restorable, "restorable"));
    }

    /**
     * Tells whether a document the person sees refers to a target, leaving out the references that objects of one
     * document hold when those objects are being deleted.
     *
     * <p>A row of {@code self} outside its head and whole form belongs to the object whose stable id is the first
     * segment of its path, as an object bucket encodes its objects by id; when that id is in {@code leaving}, the row
     * goes with the object and does not count. Every other row of a document the person sees counts; documents in the
     * trash hold no rows and never count.
     *
     * @param lens      what the person sees
     * @param projectId the project
     * @param kind      the reference kind's id
     * @param target    the target id
     * @param self      the document whose objects are leaving
     * @param leaving   the stable ids of the leaving objects of {@code self}
     * @return {@code true} if a reference that stays exists
     */
    public boolean usedIn(@NotNull final FolderLens lens,
                          @NotNull final UUID projectId,
                          @NotNull final String kind,
                          @NotNull final String target,
                          @NotNull final UUID self,
                          @NotNull final Set<String> leaving) {
        boolean selfUses = false;
        for (final ReferenceStore.Use use : this.store.users(projectId, kind, List.of(target))) {
            if (!lens.seesDocument(use.folderId(), use.documentId())) {
                continue;
            }
            if (!use.documentId().equals(self)) {
                return true;
            }
            selfUses = true;
        }
        if (!selfUses) {
            return false;
        }
        for (final ReferenceStore.Row row : this.store.ofDocument(self)) {
            if (!row.kind().equals(kind) || !row.target().equals(target)) {
                continue;
            }
            if (row.partKey().equals(WHOLE) || row.partKey().equals(HEAD) || !leaving.contains(holder(row.path()))) {
                return true;
            }
        }
        return false;
    }

    /**
     * Lists every reference to objects of a document, also those the document itself holds.
     *
     * @param projectId the project
     * @param kind      the reference kind's id
     * @param target    the document that holds the objects
     * @return the references with where they sit, ordered by document name, document, part key and path
     */
    @NotNull
    @Unmodifiable
    public List<ReferenceStore.Located> toElements(@NotNull final UUID projectId,
                                                   @NotNull final String kind,
                                                   @NotNull final UUID target) {
        return this.store.ofElements(projectId, kind, target);
    }

    /**
     * Returns the first segment of a JSON pointer: in an object bucket, the stable id of the object that holds the
     * reference.
     *
     * @param path the pointer, such as {@code /019a…/properties/0}
     * @return the first segment, or empty for the root
     */
    @NotNull
    public static String holder(@NotNull final String path) {
        if (path.length() < 2 || path.charAt(0) != '/') {
            return "";
        }
        final int end = path.indexOf('/', 1);
        return path.substring(1, end < 0 ? path.length() : end);
    }

    /**
     * Drops every row of a document, before it is indexed again piece by piece.
     *
     * @param document the document
     */
    public void clear(@NotNull final DocumentEntity document) {
        this.store.replace(document.projectId(), document.id(), null, List.of(), ReferenceKind.ASSET.id(),
                this.holdingKinds());
    }

    /**
     * Reads the rows of a document's content once, for a caller that indexes it page by page.
     *
     * @param document the document, whose lock the caller holds
     * @return the rows by part key, without those of its comments
     */
    @NotNull
    Map<String, List<ReferenceStore.Row>> known(@NotNull final DocumentEntity document) {
        return this.store.ofContent(document.id()).stream()
                .collect(Collectors.groupingBy(ReferenceStore.Row::partKey));
    }

    /**
     * Returns the rows of some parts.
     *
     * @param known the rows by part key
     * @param keys  the part keys
     * @return their rows
     */
    @NotNull
    private static List<ReferenceStore.Row> rowsOf(@NotNull final Map<String, List<ReferenceStore.Row>> known,
                                                   @NotNull final List<String> keys) {
        return keys.stream().flatMap(key -> known.getOrDefault(key, List.of()).stream()).toList();
    }

    /**
     * Marks a document as indexed by its type's current codecs, once every piece of it was indexed, or as one to index
     * again if its finder failed on a piece.
     *
     * @param document    the document
     * @param definition  its type's definition
     * @param contributed what the pieces were asked with
     */
    void mark(@NotNull final DocumentEntity document,
              @NotNull final DocumentDefinition<?> definition,
              @NotNull final ContributedReferences contributed) {
        this.store.mark(document.id(), this.markAfter(definition, contributed));
    }

    /**
     * Returns the mark a document gets once its pieces were indexed: the type's current one, or one no module gives
     * if the finder failed on a piece, so the document is indexed again.
     *
     * @param definition  its type's definition
     * @param contributed what the pieces were asked with
     * @return the mark
     */
    @NotNull
    String markAfter(@NotNull final DocumentDefinition<?> definition,
                     @NotNull final ContributedReferences contributed) {
        return this.markOf(definition) + (contributed.failed() ? AGAIN : "");
    }

    /**
     * Finds the rows of a document the trash keeps again, without writing them.
     *
     * @param documentId  the document, for the log
     * @param definition  its type's definition
     * @param content     its whole content or its head, in the current data version
     * @param parts       the content of each of its parts by part key, in the current data version; empty for a type
     *                    stored whole
     * @param contributed finds what the type's finder knows
     * @param before      the rows the trash keeps for its content now
     * @return the rows
     */
    @NotNull
    List<ReferenceStore.Row> readKept(@NotNull final UUID documentId,
                                      @NotNull final DocumentDefinition<?> definition,
                                      @NotNull final JsonNode content,
                                      @NotNull final Map<String, JsonNode> parts,
                                      @NotNull final ContributedReferences contributed,
                                      @NotNull final List<ReferenceStore.Row> before) {
        if (definition.storedInParts()) {
            return this.rowsOfParts(documentId, definition, content, parts, contributed, () -> before);
        }
        final List<ReferenceStore.Row> rows = new ArrayList<>();
        this.collect(documentId, WHOLE, definition.codec(), content, rows, () -> before, contributed);
        return rows;
    }

    /**
     * Returns the mark a document of a type gets when it is indexed now.
     *
     * <p>When installed modules read payloads with a codec, the mark ends with a digest of those payload types and
     * their current data versions, so a document is indexed again when a contributor comes, goes or reads a newer
     * version, and the references inside its payloads follow. For a type with a {@link ReferenceFinder} it also ends
     * with a digest of the modules that contribute to the extension points of the type's module and their versions, so
     * the references only their contributions know are found again when such a module comes, goes or changes.
     *
     * @param definition the type's definition
     * @return the module id, its version and the type's current data version, such as {@code acme.maps 1.2.0 4},
     *         followed by {@code p} and the digest when payloads are read, such as {@code acme.maps 1.2.0 4
     *         p3fa9c2d1}, and by {@code f} and the other digest for a type with a finder
     */
    @NotNull
    public String markOf(@NotNull final DocumentDefinition<?> definition) {
        final ModuleId module = definition.type().module();
        final String version = this.registry.find(module).map(InstalledModule::definition).filter(Objects::nonNull)
                .map(found -> found.version().toString()).orElse("?");
        final String mark = module.value() + " " + version + " " + definition.currentVersion().getVersion();
        final List<String> read = new ArrayList<>();
        for (final InstalledModule installed : this.registry.active()) {
            final ModuleDefinition contributor = installed.definition();
            if (contributor == null) {
                continue;
            }
            for (final PayloadDefinition payload : contributor.payloads()) {
                if (contributor.payloadCodec(payload.type()).isPresent()) {
                    read.add(payload.type().id() + "@" + payload.current().getVersion());
                }
            }
        }
        read.sort(null);
        return mark + (read.isEmpty() ? "" : " p" + digest(read)) + (definition.referenceFinder().isEmpty() ? ""
                : " f" + digest(this.registry.contributorsTo(module).stream().map(this::versionOf).sorted().toList()));
    }

    /**
     * Returns a short digest of names.
     *
     * @param names the names, in a fixed order
     * @return the digest in hexadecimal digits
     */
    @NotNull
    private static String digest(@NotNull final List<String> names) {
        return Integer.toHexString(String.join(",", names).hashCode());
    }

    /**
     * Returns an installed module's id with its version.
     *
     * @param module the module
     * @return such as {@code acme.maps@1.2.0}
     */
    @NotNull
    private String versionOf(@NotNull final ModuleId module) {
        return module.value() + "@" + this.registry.find(module).map(InstalledModule::definition)
                .filter(Objects::nonNull).map(found -> found.version().toString()).orElse("?");
    }

    /**
     * Prepares asking a type's finder for the references of one document.
     *
     * <p>The finder reads the contributions of every installed module, whatever projects use, so what the index holds
     * does not depend on the modules a project has switched on.
     *
     * @param definition the type's definition
     * @return what serves every piece of the document
     */
    @NotNull
    ContributedReferences contributed(@NotNull final DocumentDefinition<?> definition) {
        return new ContributedReferences(definition, failures -> this.registry.extensions(this.registry.active()
                .stream().map(InstalledModule::definition).filter(Objects::nonNull).map(ModuleDefinition::id).toList(),
                failures));
    }

    /**
     * Returns the documents that a content, stored or not, holds: those it would lose something with.
     *
     * @param document   the document the content is of
     * @param definition its type's definition
     * @param content    its whole content in the current data version
     * @return the ids of the held documents; empty if the module cannot read the content
     */
    @NotNull
    @Unmodifiable
    public Set<UUID> heldBy(@NotNull final DocumentEntity document,
                            @NotNull final DocumentDefinition<?> definition,
                            @NotNull final JsonNode content) {
        return this.holding(document, definition, content).map(row -> ReferenceStore.uuidOrNull(
                ReferenceKind.documentOf(row.target()))).filter(Objects::nonNull)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Returns the places of the references in a content, stored or not, that hold a document.
     *
     * @param document   the document the content is of
     * @param definition its type's definition
     * @param content    its whole content in the current data version
     * @return the JSON Pointers of the references, those inside an embedded payload excluded; empty if the module
     *         cannot read the content
     */
    @NotNull
    @Unmodifiable
    public Set<String> holdingPlaces(@NotNull final DocumentEntity document,
                                     @NotNull final DocumentDefinition<?> definition,
                                     @NotNull final JsonNode content) {
        return this.holding(document, definition, content).map(ReferenceStore.Row::path)
                .filter(path -> PayloadRows.typeOf(path) == null).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Finds the references in a content, stored or not, that hold a document.
     *
     * @param document   the document the content is of
     * @param definition its type's definition
     * @param content    its whole content in the current data version
     * @return the references; empty if the module cannot read the content
     */
    @NotNull
    private Stream<ReferenceStore.Row> holding(@NotNull final DocumentEntity document,
                                               @NotNull final DocumentDefinition<?> definition,
                                               @NotNull final JsonNode content) {
        final List<ReferenceStore.Row> rows = new ArrayList<>();
        this.collect(document.id(), WHOLE, definition.codec(), content, rows,
                PayloadRows.once(() -> this.store.ofDocument(document.id())), this.contributed(definition));
        final Set<String> kinds = this.holdingKinds();
        return rows.stream().filter(row -> kinds.contains(row.kind()));
    }

    /**
     * Returns the kinds of references that hold a document of some installed module.
     *
     * @return the kind ids
     */
    @NotNull
    @Unmodifiable
    public Set<String> holdingKinds() {
        return this.registry.active().stream().map(InstalledModule::definition).filter(Objects::nonNull)
                .flatMap(module -> module.documents().stream())
                .flatMap(definition -> definition.heldBy().stream()).map(ReferenceKind::id)
                .collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Returns the definition of a document type of an installed module.
     *
     * @param moduleId the module id text
     * @param typeName the type's name
     * @return the definition; empty if the module is not installed or has no such type
     */
    @NotNull
    public Optional<DocumentDefinition<?>> definition(@NotNull final String moduleId, @NotNull final String typeName) {
        if (!ModuleId.isValid(moduleId)) {
            return Optional.empty();
        }
        return this.registry.find(ModuleId.of(moduleId)).map(InstalledModule::definition).filter(Objects::nonNull)
                .flatMap(module -> module.documents().stream()
                        .filter(document -> document.type().name().equals(typeName)).findFirst());
    }

    /**
     * Finds the references in one piece of content and adds them as rows.
     *
     * @param documentId the document, for the log
     * @param partKey  the part key the rows get
     * @param codec    the codec of the content
     * @param content  the content
     * @param rows     receives the rows
     * @param previous the rows the document has now, asked only when a payload in it cannot be read or the finder
     *                 failed
     * @param finder   finds what the type's finder knows
     */
    private void collect(@NotNull final UUID documentId,
                         @NotNull final String partKey,
                         @NotNull final Codec<?> codec,
                         @NotNull final JsonNode content,
                         @NotNull final List<ReferenceStore.Row> rows,
                         @NotNull final Supplier<List<ReferenceStore.Row>> previous,
                         @NotNull final ContributedReferences finder) {
        final DataResult<List<FoundReference>> found = References.find(codec, content);
        if (found.isError()) {
            LOG.warn("The references of document {} ({}) cannot be read, since its module no longer decodes the "
                    + "stored content: {}", documentId, partKey.isEmpty() ? "whole" : partKey,
                    found.error().orElse(""));
            return;
        }
        final List<FoundReference> contributed = finder.of(partKey, content);
        final Set<String> places = contributed.stream().map(FoundReference::path).collect(Collectors.toSet());
        Stream.concat(found.result().orElseThrow().stream().filter(reference -> isUse(reference)
                && !places.contains(reference.path())), contributed.stream().filter(ReferenceIndex::isUse))
                .forEach(reference -> rows.add(new ReferenceStore.Row(partKey, reference.path(), reference.kind(),
                        reference.target(), reference.revision())));
        if (finder.failed()) {
            keepKnown(partKey, content, previous.get(), rows);
        }
        rows.addAll(PayloadRows.rows(partKey, codec, content, this.contributors("document " + documentId),
                previous));
    }

    /**
     * Adds the rows a piece has now that a failed finder could not find again, as long as the piece still names the
     * target at the same place.
     *
     * @param partKey the piece's part key
     * @param content the piece
     * @param known   the rows the document has now
     * @param rows    the rows found so far; receives the others
     */
    private static void keepKnown(@NotNull final String partKey,
                                  @NotNull final JsonNode content,
                                  @NotNull final List<ReferenceStore.Row> known,
                                  @NotNull final List<ReferenceStore.Row> rows) {
        final Set<String> places = rows.stream().filter(row -> row.partKey().equals(partKey))
                .map(ReferenceStore.Row::path).collect(Collectors.toSet());
        for (final ReferenceStore.Row row : known) {
            if (row.partKey().equals(partKey) && PayloadRows.typeOf(row.path()) == null && !places.contains(row.path())
                    && names(row.path().isEmpty() ? content : content.at(row.path()), row.target())) {
                rows.add(row);
            }
        }
    }

    /**
     * Tells whether a value is a target's id, or holds it or the id of the document the target is inside.
     *
     * @param value  the value
     * @param target the target's id
     * @return {@code true} if one of the texts in {@code value} is one of them
     */
    private static boolean names(@NotNull final JsonNode value, @NotNull final String target) {
        if (value.isString()) {
            return value.stringValue().equals(target)
                    || value.stringValue().equals(ReferenceKind.documentOf(target));
        }
        return value.values().stream().anyMatch(inner -> names(inner, target));
    }

    /**
     * Tells whether a reference is a use of its target; the owner of a part is named, not used.
     *
     * @param reference the reference
     * @return {@code true} for every kind but {@link ReferenceKind#OWNER}
     */
    static boolean isUse(@NotNull final FoundReference reference) {
        return !reference.kind().equals(ReferenceKind.OWNER.id());
    }

    /**
     * Reads payloads as their installed contributors do: with the codec a contributor declared for the type, in its
     * current data version, after its fixes in memory where the payload is older.
     *
     * @param document what the payloads belong to, for the log
     * @return the reader; it answers {@code null} for a payload whose contributor is not installed, declares no codec
     *         for the type, is older than the payload, or whose fixes fail
     */
    @NotNull
    private PayloadRows.Contributors contributors(@NotNull final Object document) {
        return payload -> {
            final PayloadDefinition declared = this.registry.payload(payload.type()).orElse(null);
            final Codec<?> codec = declared == null ? null : this.registry.find(payload.type().module())
                    .map(InstalledModule::definition).filter(Objects::nonNull)
                    .flatMap(module -> module.payloadCodec(payload.type())).orElse(null);
            if (declared == null || codec == null) {
                return null;
            }
            final ContributedPayload current = payload.version().compareTo(declared.current()) < 0
                    ? this.payloads.current(payload, document) : payload;
            return current.version().equals(declared.current())
                    ? new PayloadRows.Reading(codec, current.data(), !current.version().equals(payload.version()))
                    : null;
        };
    }
}
