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
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.ObjectNameStore;
import de.splatgames.parison.server.content.document.persistence.PartRow;
import de.splatgames.parison.server.content.document.persistence.PartStore;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Keeps the name index of the objects of documents stored in parts in step with what they store, and searches it.
 *
 * <h2>When rows are written</h2>
 * Every write of a bucket replaces the bucket's rows in the same transaction: {@link PartedStorage#write} for every
 * save, live edit, restore, whole replace, creation and import, and the migrations a save stores; a removed bucket
 * loses its rows. A document's rows go with its row when it is deleted, and move to the trash and back with it.
 *
 * <h2>Complete or not</h2>
 * A document created after the index existed is indexed whole when it is created and marked with {@link #MARK}. A
 * document stored before, or indexed by other rules, has no such mark; its first search indexes it whole, under its
 * row lock, with {@link #rebuild}, and marks it. Writes before that index what they write, which the rebuild replaces.
 *
 * <h2>Content that cannot be read</h2>
 * Indexing never fails a write. A bucket that is not JSON or not an object, or an object without an id, a JSON object
 * or a numeric anchor, is left out with a warning in the server log, and the bucket gets a marker row that a search
 * reports as skipped. Buckets of an older data version are indexed as stored: the fields read here are stable.
 *
 * <p>The component applies no access rules and takes no locks; {@link DocumentService} does both. It is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 * @see ObjectSearch
 * @see ObjectNameStore
 */
@Component
public class ObjectNameIndex {

    /**
     * The mark of a document the index describes completely by the current rules.
     */
    public static final String MARK = "names-1";

    /**
     * The most buckets read at once while a document is indexed whole; with buckets of at most 1 MiB, a page holds
     * at most 32 MiB.
     */
    static final int PAGE_PARTS = 32;

    /**
     * Parses stored bucket text.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Logs content the index cannot read.
     */
    private static final Logger LOG = LoggerFactory.getLogger(ObjectNameIndex.class);

    /**
     * Stores the rows.
     */
    @NotNull
    private final ObjectNameStore store;

    /**
     * Reads the stored buckets for a rebuild.
     */
    @NotNull
    private final PartStore parts;

    /**
     * The installed modules, for the object kinds of document types.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Creates the component.
     *
     * @param store    stores the rows
     * @param parts    reads the stored buckets for a rebuild
     * @param registry the installed modules
     * @throws NullPointerException if an argument is {@code null}
     */
    public ObjectNameIndex(@NotNull final ObjectNameStore store,
                           @NotNull final PartStore parts,
                           @NotNull final ModuleRegistry registry) {
        this.store = Objects.requireNonNull(store, "store");
        this.parts = Objects.requireNonNull(parts, "parts");
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Indexes what a save of a document stored in parts wrote.
     *
     * @param document the document, as stored
     * @param written  the content per part key the save wrote, {@code null} for a removed part; keys of other kinds
     *                 than object kinds are ignored
     * @param whole    whether these are every part the document has, as when it is created; it is then marked as
     *                 described completely
     */
    public void indexParts(@NotNull final DocumentEntity document,
                           @NotNull final Map<String, JsonNode> written,
                           final boolean whole) {
        final DocumentDefinition<?> definition = this.definition(document).orElse(null);
        if (definition == null) {
            LOG.warn("Document {} of {}:{} is stored in parts by a type no installed module declares so; its object "
                    + "names are left as they were", document.id(), document.moduleId(), document.typeName());
            return;
        }
        final Set<String> kinds = objectKinds(definition);
        final List<String> keys = new ArrayList<>();
        final List<ObjectNameStore.Row> rows = new ArrayList<>();
        for (final Map.Entry<String, JsonNode> entry : written.entrySet()) {
            final String[] segments = segments(entry.getKey(), kinds);
            if (segments == null) {
                continue;
            }
            keys.add(entry.getKey());
            if (entry.getValue() != null) {
                rows.addAll(this.rowsOf(document, entry.getKey(), segments, entry.getValue()));
            }
        }
        if (!keys.isEmpty()) {
            this.store.replace(document.id(), keys, rows);
        }
        if (whole) {
            this.store.mark(document.id(), MARK);
        }
    }

    /**
     * Tells whether the index describes a document completely by the current rules.
     *
     * @param documentId the document
     * @return {@code true} if it does
     */
    public boolean indexed(@NotNull final UUID documentId) {
        return MARK.equals(this.store.markOf(documentId));
    }

    /**
     * Indexes every bucket of a document again and marks it, reading the stored buckets a page at a time.
     *
     * <p>The caller holds the document's row lock, so no save writes a bucket in between.
     *
     * @param document   the document
     * @param definition its type's definition
     */
    public void rebuild(@NotNull final DocumentEntity document, @NotNull final DocumentDefinition<?> definition) {
        this.store.replace(document.id(), null, List.of());
        final Set<String> kinds = objectKinds(definition);
        for (final String kind : kinds) {
            // Every key of the kind lies between "<kind>/" and "<kind>0", "0" being the character after "/".
            String after = kind + "/";
            final String before = kind + "0";
            while (true) {
                final List<PartRow> page = this.parts.range(document.id(), after, before, PAGE_PARTS);
                final List<ObjectNameStore.Row> rows = new ArrayList<>();
                for (final PartRow row : page) {
                    final String[] segments = segments(row.key(), kinds);
                    if (segments != null) {
                        rows.addAll(this.rowsOf(document, row.key(), segments, parsed(document, row)));
                    }
                }
                this.store.replace(document.id(), List.of(), rows);
                if (page.size() < PAGE_PARTS) {
                    break;
                }
                after = page.getLast().key();
            }
        }
        this.store.mark(document.id(), MARK);
    }

    /**
     * Searches the index of one object kind of a document.
     *
     * @param documentId the document
     * @param kind       the object kind
     * @param layers     the layers to search, or {@code null} for every layer; an empty list searches none
     * @param query      the query, not blank
     * @param limit      the most results
     * @param version    the document version the index describes, which the result carries
     * @return the objects found, by layer and id, and whether more matched
     */
    @NotNull
    public ObjectSearch.Result search(@NotNull final UUID documentId,
                                      @NotNull final String kind,
                                      @Nullable final List<String> layers,
                                      @NotNull final String query,
                                      final int limit,
                                      final long version) {
        if (layers != null && layers.isEmpty()) {
            return new ObjectSearch.Result(List.of(), false, version, 0);
        }
        final List<String> distinct = layers == null ? null : List.copyOf(new TreeSet<>(layers));
        final List<ObjectNameStore.Hit> hits = this.store.search(documentId, kind, distinct,
                ObjectSearch.likePattern(query), limit + 1);
        final List<ObjectSearch.Found> found = new ArrayList<>(Math.min(hits.size(), limit));
        for (final ObjectNameStore.Hit hit : hits.subList(0, Math.min(hits.size(), limit))) {
            found.add(new ObjectSearch.Found(hit.layer(), hit.id(), hit.name(), hit.type(), hit.displayName(),
                    hit.x(), hit.y()));
        }
        return new ObjectSearch.Result(found, hits.size() > limit, version,
                this.store.skipped(documentId, kind, distinct));
    }

    /**
     * Describes one bucket as rows, never failing.
     *
     * @param document the document, for the log
     * @param key      the bucket's key
     * @param segments the key's kind, layer and position
     * @param bucket   the bucket's content, or {@code null} if it could not be parsed
     * @return the rows
     */
    @NotNull
    private List<ObjectNameStore.Row> rowsOf(@NotNull final DocumentEntity document,
                                             @NotNull final String key,
                                             @NotNull final String[] segments,
                                             @Nullable final JsonNode bucket) {
        final List<ObjectNameStore.Row> rows;
        try {
            rows = ObjectSearch.rows(key, segments[0], segments[1], bucket);
        } catch (final RuntimeException unreadable) {
            LOG.warn("The objects of part {} of document {} cannot be indexed", key, document.id(), unreadable);
            return List.of(ObjectNameStore.Row.marker(key, segments[0], segments[1]));
        }
        if (!rows.isEmpty() && ObjectNameStore.MARKER.equals(rows.getLast().objectId())) {
            LOG.warn("Part {} of document {} holds content that is no object with an id and a numeric anchor; "
                    + "that content is left out of the name index", key, document.id());
        }
        return rows;
    }

    /**
     * Parses a stored bucket.
     *
     * @param document the document, for the log
     * @param row      the stored bucket
     * @return the content, or {@code null} if it is no JSON
     */
    @Nullable
    private static JsonNode parsed(@NotNull final DocumentEntity document, @NotNull final PartRow row) {
        final String content = row.content();
        if (content == null) {
            return null;
        }
        try {
            return MAPPER.readTree(content);
        } catch (final JacksonException unreadable) {
            LOG.warn("Part {} of document {} is no valid JSON", row.key(), document.id(), unreadable);
            return null;
        }
    }

    /**
     * Splits the key of a bucket of an object kind.
     *
     * @param key   the part key
     * @param kinds the object kinds of the document's type
     * @return the kind, the layer and the position, or {@code null} for a key of no object kind's bucket
     */
    @Nullable
    private static String[] segments(@NotNull final String key, @NotNull final Set<String> kinds) {
        final String[] segments = key.split("/", -1);
        if (segments.length != 3 || !kinds.contains(segments[0]) || !Grid.isLayerId(segments[1])) {
            return null;
        }
        return segments;
    }

    /**
     * Returns the names of a type's object kinds.
     *
     * @param definition the type's definition
     * @return the names; empty for a type stored whole
     */
    @NotNull
    private static Set<String> objectKinds(@NotNull final DocumentDefinition<?> definition) {
        final Set<String> kinds = new TreeSet<>();
        if (definition.storedInParts()) {
            for (final PartKind<?> kind : definition.requireParts().kinds()) {
                if (ObjectSet.isObjectKind(kind)) {
                    kinds.add(kind.name());
                }
            }
        }
        return kinds;
    }

    /**
     * Returns the definition of a document's type, if its module is installed and stores it in parts.
     *
     * @param document the document
     * @return the definition; empty otherwise
     */
    @NotNull
    private Optional<DocumentDefinition<?>> definition(@NotNull final DocumentEntity document) {
        if (!ModuleId.isValid(document.moduleId())) {
            return Optional.empty();
        }
        return this.registry.find(ModuleId.of(document.moduleId())).map(InstalledModule::definition)
                .filter(Objects::nonNull).flatMap(module -> module.documents().stream()
                        .filter(type -> type.type().name().equals(document.typeName())).findFirst())
                .filter(DocumentDefinition::storedInParts);
    }
}
