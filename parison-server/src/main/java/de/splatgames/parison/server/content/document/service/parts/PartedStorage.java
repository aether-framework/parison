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

package de.splatgames.parison.server.content.document.service.parts;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.server.common.change.DocumentStored;
import de.splatgames.parison.server.common.change.DocumentWritten;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.PartRow;
import de.splatgames.parison.server.content.document.persistence.PartState;
import de.splatgames.parison.server.content.document.persistence.PartStore;
import de.splatgames.parison.server.content.document.rules.service.DocumentKeys;
import de.splatgames.parison.server.content.document.service.DocumentMigrator;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.PayloadMigrator;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.history.service.ContentJournal;
import de.splatgames.parison.server.content.history.service.ContentPaths;
import de.splatgames.parison.server.content.reference.service.ReferenceIndex;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Keeps the parts of documents stored in parts: writes them, reads and migrates them, assembles the whole form,
 * records their states and their history.
 *
 * <p>The component applies no access rules and takes no locks; {@link DocumentService} does both before it calls
 * here, in its own transaction.
 *
 * <h2>Revisions</h2>
 * Every save of such a document raises the document's version once, and every part the save writes gets the new
 * version as its revision. A part that does not exist has revision 0. A save based on a part's revision therefore
 * succeeds exactly when nobody wrote the part since, whatever happened to the other parts.
 *
 * <h2>States</h2>
 * Each write of the head or a part also stores the content it wrote as a {@link PartState}, one per save and never
 * changed afterwards, so a part, or the whole document, can be restored exactly as it was at any time; a part that
 * does not change stores nothing, and its last state stands for every later time. Only the nightly pruning thins
 * states older than a day to the newest one per part and ten minutes.
 *
 * <h2>Reads and migrations</h2>
 * Reading never writes: a head or part of an older data version is migrated for the answer only. A save, which holds
 * the document's lock, stores the migrations of the parts it reads, and only over the row it read; see
 * {@link PartStore#storeMigrated}.
 *
 * <h2>Bounds</h2>
 * A part has at most {@link PartedDocument#MAX_PART_BYTES} on every path that writes one, and whatever handles a
 * document whole (a whole read, an export, a whole replace, a whole restore) is refused once its parts hold more than
 * {@link PartsProperties#maxWholeSize()}, with {@link ProblemType#TOO_LARGE}.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see PartStore
 */
@Component
public class PartedStorage {

    /**
     * The path of the head in the content history.
     */
    public static final String HEAD_PATH = ContentPaths.property(ContentPaths.ROOT, DocumentParts.HEAD);

    /**
     * The most object buckets read at once when the objects of a layer are listed.
     */
    private static final int OBJECT_PAGE = 64;

    /**
     * The text every stored payload holds: a JSON text that lacks it holds no payload.
     */
    @NotNull
    private static final String PAYLOAD_MARK = "\"" + ContributedPayload.TYPE_FIELD + "\"";

    /**
     * Reads and writes the stored JSON text.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Logs the failures of module fixes, which the client sees only as a sentence.
     */
    private static final Logger LOG = LoggerFactory.getLogger(PartedStorage.class);

    /**
     * Stores the parts and their states.
     */
    @NotNull
    private final PartStore store;

    /**
     * Migrates parts of older data versions.
     */
    @NotNull
    private final DocumentMigrator migrator;

    /**
     * Records the content history.
     */
    @NotNull
    private final ContentJournal journal;

    /**
     * The source of state ids.
     */
    @NotNull
    private final Clock clock;

    /**
     * The bounds of whole-document operations.
     */
    @NotNull
    private final PartsProperties properties;

    /**
     * Keeps the index of references in step with what a save writes.
     */
    @NotNull
    private final ReferenceIndex references;

    /**
     * Keeps the name index of objects in step with what a save writes.
     */
    @NotNull
    private final ObjectNameIndex names;

    /**
     * Migrates the payloads other modules keep in parts.
     */
    @NotNull
    private final PayloadMigrator payloads;

    /**
     * Tells which modules a project uses, for the payloads' contributors.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Announces each stored document once its transaction committed.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * Enforces the rules a document type declares: one per project, and unique keys.
     */
    @NotNull
    private final DocumentKeys keys;

    /**
     * Creates the component.
     *
     * @param store      stores the parts and their states
     * @param migrator   migrates parts of older data versions
     * @param journal    records the content history
     * @param clock      the source of state ids
     * @param properties the bounds of whole-document operations
     * @param references keeps the index of references in step with what a save writes
     * @param names      keeps the name index of objects in step with what a save writes
     * @param payloads   migrates the payloads other modules keep in parts
     * @param projects   tells which modules a project uses
     * @param events     announces each stored document once its transaction committed
     * @param keys       enforces the rules a document type declares: one per project, and unique keys
     * @throws NullPointerException if an argument is {@code null}
     */
    public PartedStorage(@NotNull final PartStore store,
                         @NotNull final DocumentMigrator migrator,
                         @NotNull final ContentJournal journal,
                         @NotNull final Clock clock,
                         @NotNull final PartsProperties properties,
                         @NotNull final ReferenceIndex references,
                         @NotNull final ObjectNameIndex names,
                         @NotNull final PayloadMigrator payloads,
                         @NotNull final ProjectService projects,
                         @NotNull final ApplicationEventPublisher events,
                         @NotNull final DocumentKeys keys) {
        this.keys = Objects.requireNonNull(keys, "keys");
        this.payloads = Objects.requireNonNull(payloads, "payloads");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.events = Objects.requireNonNull(events, "events");
        this.names = Objects.requireNonNull(names, "names");
        this.properties = Objects.requireNonNull(properties, "properties");
        this.references = Objects.requireNonNull(references, "references");
        this.store = Objects.requireNonNull(store, "store");
        this.migrator = Objects.requireNonNull(migrator, "migrator");
        this.journal = Objects.requireNonNull(journal, "journal");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * Returns the path of a part in the content history: its place in the whole form.
     *
     * @param key the part's key
     * @return {@code /parts/} and the key, with {@code /} written as {@code ~1}
     */
    @NotNull
    public static String pathOf(@NotNull final String key) {
        return ContentPaths.property(ContentPaths.property(ContentPaths.ROOT, DocumentParts.PARTS), key);
    }

    /**
     * Returns the head of a whole form.
     *
     * @param whole the whole form in the module's canonical encoding
     * @return the head
     * @throws IllegalArgumentException if the whole form has no head
     */
    @NotNull
    public static JsonNode headOf(@NotNull final JsonNode whole) {
        final JsonNode head = whole.get(DocumentParts.HEAD);
        if (head == null) {
            throw new IllegalArgumentException("A document stored in parts has a head");
        }
        return head;
    }

    /**
     * Returns the parts of a whole form by key.
     *
     * @param whole the whole form in the module's canonical encoding
     * @return the parts sorted by key; empty if it has none
     */
    @NotNull
    @Unmodifiable
    public static SortedMap<String, JsonNode> partsOf(@NotNull final JsonNode whole) {
        final SortedMap<String, JsonNode> parts = new TreeMap<>();
        final JsonNode object = whole.get(DocumentParts.PARTS);
        if (object != null && object.isObject()) {
            for (final Map.Entry<String, JsonNode> entry : object.properties()) {
                parts.put(entry.getKey(), entry.getValue());
            }
        }
        return parts;
    }

    /**
     * Stores the parts of a new document and their first states.
     *
     * @param created     the new document, stored with its head
     * @param dataVersion the data version of the content
     * @param whole       the whole form in the module's canonical encoding
     * @param kind        the kind the content history records the parts as, or {@code null} to record nothing there,
     *                    as for a document created with its type's initial content
     * @param user        the person who creates the document
     * @param now         the time of the creation
     */
    public void create(@NotNull final DocumentEntity created,
                       final int dataVersion,
                       @NotNull final JsonNode whole,
                       @Nullable final ContentChangeKind kind,
                       @NotNull final UserEntity user,
                       @NotNull final Instant now) {
        final Map<String, JsonNode> written = new LinkedHashMap<>(partsOf(whole));
        this.write(created, dataVersion, null, headOf(whole), Map.of(), written,
                kind == null ? ContentChangeKind.EDIT : kind, kind != null, user, now);
    }

    /**
     * Lists a page of the parts of a document without content.
     *
     * @param documentId the document
     * @param after      only keys after this one; the empty text for the first page
     * @param limit      the most parts to return
     * @return the parts sorted by key
     */
    @NotNull
    @Unmodifiable
    public List<PartRow> page(@NotNull final UUID documentId, @NotNull final String after, final int limit) {
        return this.store.page(documentId, after, limit);
    }

    /**
     * Finds the parts somebody else than a person wrote after a document version, without loading them.
     *
     * @param documentId the document
     * @param keys       the part keys
     * @param seen       the version
     * @param person     the person's account
     * @param now        the time now; a state too old to be kept exactly counts as somebody else's
     * @return the keys of those parts, sorted
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Set<String> contested(@NotNull final UUID documentId,
                                 @NotNull final Collection<String> keys,
                                 final long seen,
                                 @NotNull final UUID person,
                                 @NotNull final Instant now) {
        return this.store.contested(documentId, keys, seen, person, exact(now));
    }

    /**
     * Returns the states of one part after a document version.
     *
     * @param documentId  the document
     * @param key         the part key
     * @param seen        the version
     * @param person      the account whose own states are not somebody else's
     * @param dataVersion the data version a content must have to be read
     * @param now         the time now; a state too old to be kept exactly counts as somebody else's
     * @param limit       the most states to load
     * @return the states as {@link LivePartsEdit.Context#later} gives them
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public List<LivePartsEdit.Context.State> later(@NotNull final UUID documentId,
                                                   @NotNull final String key,
                                                   final long seen,
                                                   @NotNull final UUID person,
                                                   final int dataVersion,
                                                   @NotNull final Instant now,
                                                   final int limit) {
        return this.store.later(documentId, key, seen, person, exact(now), limit).stream().map(row -> {
            final boolean readable = row.dataVersion() == dataVersion;
            return new LivePartsEdit.Context.State(row.revision(), row.others(), readable,
                    readable && row.content() != null ? parse(row.content()) : null);
        }).toList();
    }

    /**
     * Returns from when on every state is kept exactly: an hour later than it is, so a pruning that is just running
     * and the window it thins count as thinned.
     *
     * @param now the time now
     * @return the time
     */
    @NotNull
    private static Instant exact(@NotNull final Instant now) {
        return Objects.requireNonNull(now, "now").minus(PartStore.EXACT_STATES).plus(Duration.ofHours(1));
    }

    /**
     * Lists some parts of a document without content.
     *
     * @param documentId the document
     * @param keys       the keys
     * @return the parts that exist, sorted by key
     */
    @NotNull
    @Unmodifiable
    public List<PartRow> sizes(@NotNull final UUID documentId, @NotNull final Collection<String> keys) {
        return this.store.sizes(documentId, keys);
    }

    /**
     * Lists the stable ids of the objects stored on some layers.
     *
     * @param documentId the document
     * @param kind       the name of the object kind
     * @param layers     the layer ids
     * @return the ids
     */
    @NotNull
    @Unmodifiable
    public Set<String> objectIds(@NotNull final UUID documentId,
                                 @NotNull final String kind,
                                 @NotNull final Collection<String> layers) {
        final Set<String> ids = new HashSet<>();
        for (final String layer : layers) {
            final String prefix = kind + "/" + layer + "/";
            // The digit zero is the character after the slash, so this key lies behind every bucket of the layer.
            final String behind = kind + "/" + layer + "0";
            String after = prefix;
            List<PartRow> page;
            do {
                page = this.store.range(documentId, after, behind, OBJECT_PAGE);
                for (final PartRow row : page) {
                    if (row.content() != null) {
                        ids.addAll(parse(row.content()).propertyNames());
                    }
                    after = row.key();
                }
            } while (page.size() == OBJECT_PAGE);
        }
        return Set.copyOf(ids);
    }

    /**
     * Checks that a document may be handled whole: that its parts hold at most the configured bound.
     *
     * @param document the document
     * @throws ApiException with status 413 {@link ProblemType#TOO_LARGE} if its parts hold more
     */
    public void requireWhole(@NotNull final DocumentEntity document) {
        final long total = this.store.totalBytes(document.id());
        final long bound = this.properties.maxWholeSize().toBytes();
        if (total > bound) {
            throw ApiException.tooLarge(ProblemType.TOO_LARGE, "The document's parts hold " + total + " bytes; it "
                    + "is handled whole only up to " + bound + " bytes. Read and save it by parts, and restore it "
                    + "part by part");
        }
    }

    /**
     * Reads parts of a document, migrating those of an older data version.
     *
     * @param document   the document
     * @param definition the document type's definition
     * @param keys       the keys to read, or {@code null} for every part
     * @param store      whether to store the migrations, which only a save holding the document's lock does
     * @return the parts that exist, sorted by key, each in the current data version and canonical encoding
     * @throws ApiException with status 409 {@link ProblemType#MIGRATION_FAILED} if a part's migration fails or its
     *                      result is not valid
     */
    @NotNull
    @Unmodifiable
    public List<PartRow> read(@NotNull final DocumentEntity document,
                              @NotNull final DocumentDefinition<?> definition,
                              @Nullable final Collection<String> keys,
                              final boolean store) {
        final List<PartRow> rows = keys == null ? this.store.readAll(document.id())
                : this.store.read(document.id(), keys);
        final int current = definition.currentVersion().getVersion();
        final List<PartRow> result = new ArrayList<>(rows.size());
        final List<PartStore.Migrated> migrated = new ArrayList<>();
        final Predicate<ModuleId> enabled = this.enabledIn(document);
        for (final PartRow row : rows) {
            if (row.dataVersion() >= current) {
                final PartRow withPayloads = this.withPayloadsMigrated(document, definition, row, enabled);
                if (withPayloads != null) {
                    migrated.add(new PartStore.Migrated(withPayloads, row.dataVersion()));
                }
                result.add(withPayloads == null ? row : withPayloads);
                continue;
            }
            final JsonNode content = this.payloads.during(enabled, "document " + document.id(),
                    () -> this.migrated(document, definition, row.key(), parse(Objects.requireNonNull(
                            row.content())), row.dataVersion()));
            final PartRow upgraded = PartRow.of(row.key(), current, MAPPER.writeValueAsString(content),
                    row.revision()).withSaveId(row.saveId());
            migrated.add(new PartStore.Migrated(upgraded, row.dataVersion()));
            result.add(upgraded);
        }
        if (store) {
            this.store.storeMigrated(document.id(), migrated);
            if (!migrated.isEmpty()) {
                // A stored migration is a write: the index follows what is stored, as for every save.
                final Map<String, JsonNode> written = new LinkedHashMap<>();
                migrated.forEach(part -> written.put(part.row().key(), parse(Objects.requireNonNull(
                        part.row().content()))));
                this.references.indexParts(document, null, written, false);
                this.names.indexParts(document, written, false);
            }
        }
        return List.copyOf(result);
    }

    /**
     * Migrates the payloads of a head in the current data version for an answer: a head whose text holds a payload is
     * decoded and encoded again with the payloads' contributors' fixes in place.
     *
     * @param document   the document
     * @param definition the document type's definition
     * @param head       the head in the current data version and canonical encoding
     * @return the head with its payloads migrated, or {@code head} itself when it holds none or nothing changed
     */
    @NotNull
    public JsonNode headWithPayloadsMigrated(@NotNull final DocumentEntity document,
                                             @NotNull final DocumentDefinition<?> definition,
                                             @NotNull final JsonNode head) {
        if (!MAPPER.writeValueAsString(head).contains(PAYLOAD_MARK)) {
            return head;
        }
        final JsonNode canonical = this.payloads.during(this.enabledIn(document), "document " + document.id(),
                () -> definition.requireParts().canonicalHead(head).result().orElse(null));
        return canonical == null ? head : canonical;
    }

    /**
     * Migrates the payloads of a part in the current data version for an answer.
     *
     * <p>Only a part whose text holds a payload is decoded: the payloads' data versions are their contributors' and
     * may be older than the contributors' current ones while the part is current. A part the kind's codec cannot read
     * stays as it is.
     *
     * @param document   the document
     * @param definition the document type's definition
     * @param row        the part, in the current data version
     * @param enabled    tells which modules the project uses, asked once per module for a whole read
     * @return the part with its payloads migrated, or {@code null} when it holds none or nothing changed
     */
    @Nullable
    private PartRow withPayloadsMigrated(@NotNull final DocumentEntity document,
                                         @NotNull final DocumentDefinition<?> definition,
                                         @NotNull final PartRow row,
                                         @NotNull final Predicate<ModuleId> enabled) {
        final String text = Objects.requireNonNull(row.content());
        if (!text.contains(PAYLOAD_MARK) || !PartKey.isValid(row.key())) {
            return null;
        }
        final JsonNode canonical = this.payloads.during(enabled, "document " + document.id(),
                () -> definition.requireParts().canonicalPart(PartKey.of(row.key()), parse(text)).result()
                        .orElse(null));
        if (canonical == null) {
            return null;
        }
        final String migrated = MAPPER.writeValueAsString(canonical);
        return migrated.equals(text) ? null : PartRow.of(row.key(), row.dataVersion(), migrated, row.revision())
                .withSaveId(row.saveId());
    }

    /**
     * Tells which modules the document's project uses, for the payloads' contributors.
     *
     * <p>The test remembers each answer, so one read of many parts with payloads asks the database once per module,
     * not once per part.
     *
     * @param document the document
     * @return the test, confined to the read that made it
     */
    @NotNull
    private Predicate<ModuleId> enabledIn(
            @NotNull final DocumentEntity document) {
        final Map<ModuleId, Boolean> known = new HashMap<>();
        return module -> known.computeIfAbsent(module, asked -> this.projects.uses(document.projectId(),
                asked.value()));
    }

    /**
     * Assembles the whole form of a document: its head and every part.
     *
     * @param document   the document
     * @param definition the document type's definition
     * @param head       the head in the current data version
     * @return the whole form, parts sorted by key
     * @throws ApiException with status 409 {@link ProblemType#MIGRATION_FAILED} if a part's migration fails, 413
     *                      {@link ProblemType#TOO_LARGE} if the parts hold more than a document handled whole may
     */
    @NotNull
    public JsonNode assemble(@NotNull final DocumentEntity document,
                             @NotNull final DocumentDefinition<?> definition,
                             @NotNull final JsonNode head) {
        this.requireWhole(document);
        final ObjectNode whole = JsonNodeFactory.instance.objectNode();
        whole.set(DocumentParts.HEAD, head);
        final ObjectNode parts = whole.putObject(DocumentParts.PARTS);
        for (final PartRow row : this.read(document, definition, null, false)) {
            parts.set(row.key(), parse(Objects.requireNonNull(row.content())));
        }
        return whole;
    }

    /**
     * Returns the whole form of a document with its head alone and no parts, {@code {"head": ..., "parts": {}}}, for a
     * read that asked only for the head: what a client opens a large document with before it reads parts for its view.
     *
     * @param head the head in the current data version
     * @return the form, without any part
     */
    @NotNull
    public static JsonNode headForm(@NotNull final JsonNode head) {
        final ObjectNode whole = JsonNodeFactory.instance.objectNode();
        whole.set(DocumentParts.HEAD, head);
        whole.putObject(DocumentParts.PARTS);
        return whole;
    }

    /**
     * Records the id its client gave a save at every part the save wrote, and returns the written parts with it.
     *
     * @param saved   the document as the save stored it
     * @param written what {@link #write} returned for the save
     * @param saveId  the id the client gave the save, or {@code null} if it gave none
     * @return the parts of {@code written}, those the save wrote carrying the id
     */
    @NotNull
    @Unmodifiable
    public Map<String, PartRow> markSaved(@NotNull final DocumentEntity saved,
                                          @NotNull final Map<String, PartRow> written,
                                          @Nullable final String saveId) {
        if (saveId == null) {
            return written;
        }
        this.store.markSaved(saved.id(), saved.version(), saveId);
        final Map<String, PartRow> marked = new TreeMap<>();
        for (final Map.Entry<String, PartRow> entry : written.entrySet()) {
            final PartRow row = entry.getValue();
            marked.put(entry.getKey(), row.content() != null && row.revision() == saved.version()
                    ? row.withSaveId(saveId) : row);
        }
        return Collections.unmodifiableMap(marked);
    }

    /**
     * Writes a save: the head if it changed and the parts that changed, their states and their history.
     *
     * <p>A part whose new content equals its stored content is not written; one with {@code null} content is removed.
     * The caller has stored the document row already, so its version is the save's revision. The references of the
     * written head and parts replace theirs in the index, and a removed part loses its references; a new document is
     * indexed whole. The name index of objects follows the written buckets the same way. A type that declares unique
     * keys or one document per project has the keys of the stored document claimed; a key another document holds
     * refuses the save, and the caller's transaction is rolled back.
     *
     * @param saved       the document as stored by the save
     * @param dataVersion the data version of the written content
     * @param headBefore  the head before the save, or {@code null} for a new document
     * @param headAfter   the head after the save, or {@code null} if the save leaves it
     * @param before      the stored parts the save writes, by key; keys without a part are missing
     * @param after       the new content per key, {@code null} to remove the part
     * @param kind        why the content changed
     * @param journaled   whether the content history records the save
     * @param user        the person who saves, or {@code null} for a change the server makes itself
     * @param now         the time of the save
     * @return the parts as stored after the save, by key, removed parts with {@code null} content
     */
    @NotNull
    @Unmodifiable
    public Map<String, PartRow> write(@NotNull final DocumentEntity saved,
                                      final int dataVersion,
                                      @Nullable final JsonNode headBefore,
                                      @Nullable final JsonNode headAfter,
                                      @NotNull final Map<String, PartRow> before,
                                      @NotNull final Map<String, JsonNode> after,
                                      @NotNull final ContentChangeKind kind,
                                      final boolean journaled,
                                      @Nullable final UserEntity user,
                                      @NotNull final Instant now) {
        final long revision = saved.version();
        final Map<String, PartRow> result = new TreeMap<>();
        final List<PartRow> writes = new ArrayList<>();
        final List<ContentJournal.Piece> pieces = new ArrayList<>();
        final Map<String, String> states = new LinkedHashMap<>();
        final Map<String, JsonNode> indexed = new LinkedHashMap<>();
        final boolean headWritten = headAfter != null && !headAfter.equals(headBefore);
        if (headWritten) {
            pieces.add(new ContentJournal.Piece(HEAD_PATH, headBefore, headAfter));
            states.put(PartState.HEAD, MAPPER.writeValueAsString(headAfter));
        }
        for (final Map.Entry<String, JsonNode> entry : after.entrySet()) {
            final String key = entry.getKey();
            final PartRow stored = before.get(key);
            final JsonNode content = entry.getValue();
            if (content == null) {
                if (stored == null) {
                    result.put(key, PartRow.removal(key, 0));
                    continue;
                }
                final PartRow removal = PartRow.removal(key, revision);
                writes.add(removal);
                result.put(key, removal);
                pieces.add(new ContentJournal.Piece(pathOf(key), parse(Objects.requireNonNull(stored.content())),
                        null));
                states.put(key, null);
                indexed.put(key, null);
                continue;
            }
            final String text = MAPPER.writeValueAsString(content);
            requireSize(key, text);
            if (stored != null && sameContent(text, Objects.requireNonNull(stored.content()))) {
                result.put(key, stored);
                continue;
            }
            final PartRow row = PartRow.of(key, dataVersion, text, revision);
            writes.add(row);
            result.put(key, row);
            pieces.add(new ContentJournal.Piece(pathOf(key), stored == null ? null
                    : parse(Objects.requireNonNull(stored.content())), content));
            states.put(key, text);
            indexed.put(key, content);
        }
        this.store.write(saved.id(), writes, before.keySet());
        // The keys of a type that declares them are read from the whole document as stored now, parts included.
        final DocumentDefinition<?> governed = this.keys.governing(saved).orElse(null);
        if (governed != null) {
            this.keys.claim(saved, governed, () -> this.assemble(saved, governed, parse(saved.content())), user);
        }
        new DocumentStored(saved.projectId(), saved.id(), saved.moduleId(), saved.typeName(), saved.version())
                .publishAfterCommit(this.events);
        this.events.publishEvent(new DocumentWritten(saved.projectId(), saved.id(), saved.moduleId(),
                saved.typeName(), null, user == null ? null : user.id()));
        if (headWritten || !indexed.isEmpty()) {
            this.references.indexParts(saved, headWritten ? headAfter : null, indexed, headBefore == null);
        }
        if (!indexed.isEmpty() || headBefore == null) {
            this.names.indexParts(saved, indexed, headBefore == null);
        }
        this.recordStates(saved, dataVersion, states, kind, user, now);
        if (journaled && !pieces.isEmpty()) {
            this.journal.recordPieces(saved, pieces, kind, user, now);
        }
        return result;
    }

    /**
     * Returns the stored state of each of some keys at a time.
     *
     * @param documentId the document
     * @param keys       the part keys, {@link PartState#HEAD} for the head, or {@code null} for every key the document
     *                   ever had
     * @param at         the time
     * @return the newest state per key at or before the time; keys without one are missing
     */
    @NotNull
    @Unmodifiable
    public Map<String, PartState> statesAt(@NotNull final UUID documentId,
                                           @Nullable final Collection<String> keys,
                                           @NotNull final Instant at) {
        return this.store.statesAt(documentId, keys, at);
    }

    /**
     * Brings a stored state's content to the current data version.
     *
     * @param document   the document
     * @param definition the document type's definition
     * @param state      the state, with content
     * @return the content in the current data version and canonical encoding
     * @throws ApiException with status 409 {@link ProblemType#MIGRATION_FAILED} if the migration fails or its result
     *                      is not valid
     */
    @NotNull
    public JsonNode current(@NotNull final DocumentEntity document,
                            @NotNull final DocumentDefinition<?> definition,
                            @NotNull final PartState state) {
        final JsonNode content = parse(Objects.requireNonNull(state.content()));
        if (state.dataVersion() >= definition.currentVersion().getVersion()) {
            return content;
        }
        if (PartState.HEAD.equals(state.key())) {
            final JsonNode migrated;
            try {
                migrated = this.migrator.migrateHead(definition, content, state.dataVersion());
            } catch (final RuntimeException exception) {
                throw failed(document, exception);
            }
            return definition.requireParts().canonicalHead(migrated).getOrThrow(message -> ApiException.conflict(
                    ProblemType.MIGRATION_FAILED, "The module " + document.moduleId() + " migrated an earlier head, "
                            + "but the result is not valid: " + message));
        }
        return this.migrated(document, definition, state.key(), content, state.dataVersion());
    }

    /**
     * Parses stored JSON text.
     *
     * @param text the text
     * @return the tree
     * @throws IllegalStateException if the text is not JSON, which means the database was changed by hand
     */
    @NotNull
    public static JsonNode parse(@NotNull final String text) {
        try {
            return MAPPER.readTree(text);
        } catch (final JacksonException exception) {
            throw new IllegalStateException("A stored part is not valid JSON", exception);
        }
    }

    /**
     * Migrates a part to the current data version and checks it with its kind's codec.
     *
     * @param document    the document, for the messages
     * @param definition  the document type's definition
     * @param key         the part's key
     * @param content     the part's content
     * @param dataVersion the data version of {@code content}
     * @return the part in the current data version and canonical encoding
     * @throws ApiException with status 409 {@link ProblemType#MIGRATION_FAILED} if the key's kind is unknown, the
     *                      migration fails or its result is not valid
     */
    @NotNull
    private JsonNode migrated(@NotNull final DocumentEntity document,
                              @NotNull final DocumentDefinition<?> definition,
                              @NotNull final String key,
                              @NotNull final JsonNode content,
                              final int dataVersion) {
        final DocumentParts<?, ?> parts = definition.requireParts();
        final PartKind<?> kind = PartKey.isValid(key) ? parts.kind(PartKey.of(key).kind()).orElse(null) : null;
        if (kind == null) {
            throw ApiException.conflict(ProblemType.MIGRATION_FAILED, "The part " + key + " is of a kind the module "
                    + document.moduleId() + " no longer stores; install the module version that wrote it");
        }
        final JsonNode migrated;
        try {
            migrated = this.migrator.migratePart(definition, kind, content, dataVersion);
        } catch (final RuntimeException exception) {
            throw failed(document, exception);
        }
        return parts.canonicalPart(PartKey.of(key), migrated).getOrThrow(message -> ApiException.conflict(
                ProblemType.MIGRATION_FAILED, "The module " + document.moduleId() + " migrated the part " + key
                        + ", but the result is not valid: " + message));
    }

    /**
     * Stores the states a save wrote, one per written key.
     *
     * @param saved       the document as stored by the save
     * @param dataVersion the data version of the content
     * @param written     the content per key the save wrote, {@code null} where it removed the part
     * @param kind        why the content changed
     * @param user        the person who saves, or {@code null} for a change the server makes itself
     * @param now         the time of the save
     */
    private void recordStates(@NotNull final DocumentEntity saved,
                              final int dataVersion,
                              @NotNull final Map<String, String> written,
                              @NotNull final ContentChangeKind kind,
                              @Nullable final UserEntity user,
                              @NotNull final Instant now) {
        final List<PartState> added = new ArrayList<>(written.size());
        for (final Map.Entry<String, String> entry : written.entrySet()) {
            added.add(new PartState(UUID.fromString(OrderedIds.next(this.clock)), entry.getKey(), saved.version(),
                    dataVersion, entry.getValue(), user == null ? null : user.id(), now, kind.label()));
        }
        this.store.insertStates(saved.id(), added);
    }

    /**
     * Tells whether a part's new text holds the same content as its stored text.
     *
     * <p>Texts are compared first. A grid chunk, an object with the one text property {@code cells}, is compared by its
     * cells: its compressed text depends on the deflate implementation, so the same cells written by another JDK, or
     * by a client, must not count as a change.
     *
     * @param text   the new canonical text
     * @param stored the stored text
     * @return {@code true} if they hold the same content
     */
    public static boolean sameContent(@NotNull final String text, @NotNull final String stored) {
        if (text.equals(stored)) {
            return true;
        }
        if (!text.startsWith("{\"cells\":\"") || !stored.startsWith("{\"cells\":\"")) {
            return false;
        }
        final JsonNode left = parse(text);
        final JsonNode right = parse(stored);
        if (left.size() != 1 || right.size() != 1 || !left.path("cells").isString()
                || !right.path("cells").isString()) {
            return false;
        }
        try {
            return Arrays.equals(GridChunk.valuesOf(left.path("cells").stringValue()),
                    GridChunk.valuesOf(right.path("cells").stringValue()));
        } catch (final IllegalArgumentException notChunks) {
            return false;
        }
    }

    /**
     * Checks the size of a part's canonical text.
     *
     * @param key  the part's key
     * @param text the canonical JSON text
     * @throws ApiException with status 413 if the part has more than {@link PartedDocument#MAX_PART_BYTES}
     */
    static void requireSize(@NotNull final String key, @NotNull final String text) {
        if ((long) text.length() * 3 <= PartedDocument.MAX_PART_BYTES) {
            return;
        }
        final int bytes = text.getBytes(StandardCharsets.UTF_8).length;
        if (bytes > PartedDocument.MAX_PART_BYTES) {
            throw ApiException.tooLarge("The part " + key + " has " + bytes + " bytes; a part has at most "
                    + PartedDocument.MAX_PART_BYTES + ". Split it into smaller parts");
        }
    }

    /**
     * Describes a failed fix of a module.
     *
     * @param document  the document
     * @param exception the module's exception, logged
     * @return the exception to throw, with status 409 {@link ProblemType#MIGRATION_FAILED}
     */
    @NotNull
    private static ApiException failed(@NotNull final DocumentEntity document,
                                       @NotNull final RuntimeException exception) {
        LOG.warn("Migrating a part of document {} failed in the module {}", document.id(), document.moduleId(),
                exception);
        return ApiException.conflict(ProblemType.MIGRATION_FAILED, "Migrating a part of the document failed in the "
                + "module " + document.moduleId() + "; the server log has the details");
    }

    /**
     * Returns the keys of the parts that exist among some stored parts.
     *
     * @param rows the stored parts
     * @return their keys
     */
    @NotNull
    static Set<String> keysOf(@NotNull final Collection<PartRow> rows) {
        final Set<String> keys = new HashSet<>();
        for (final PartRow row : rows) {
            keys.add(row.key());
        }
        return keys;
    }

    /**
     * Returns stored parts by key.
     *
     * @param rows the stored parts
     * @return the parts by key
     */
    @NotNull
    public static Map<String, PartRow> byKey(@NotNull final Collection<PartRow> rows) {
        final Map<String, PartRow> map = new HashMap<>();
        for (final PartRow row : rows) {
            map.put(row.key(), row);
        }
        return map;
    }
}
