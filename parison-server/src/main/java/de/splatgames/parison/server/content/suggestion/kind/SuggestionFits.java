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

package de.splatgames.parison.server.content.suggestion.kind;

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.grid.Grid;
import de.splatgames.parison.module.api.parts.grid.GridChunk;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.tool.edit.Edit;
import de.splatgames.parison.module.api.tool.internal.EditApplier;
import de.splatgames.parison.module.api.tool.internal.JsonEditApplier;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.patch.JsonPaths;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentContent;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.content.document.service.RowSight;
import de.splatgames.parison.server.content.document.service.parts.PartedDocument;
import de.splatgames.parison.server.content.suggestion.service.Suggestion;
import de.splatgames.parison.server.content.suggestion.service.SuggestionKind;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * Tells how what a document holds now fits each of its suggestions' bases, reading the document once as a person may
 * read it, with all its rows: a row the person does not see is still there, so whoever looks never turns a suggestion
 * on it stale for everyone.
 *
 * <p>The rules per kind are the rules accepting applies, so a suggestion this reader calls fitting is one accepting
 * would apply, and one it calls changed is one accepting would refuse:
 * <ul>
 *   <li>a value fits by the module test kit's path rules, the rules of base-checked patches: it holds the base, or
 *       already the proposal;</li>
 *   <li>a chunk fits when every one of its cells holds its base or already its proposed value;</li>
 *   <li>an object fits by the base check of the live object operations: a proposed object whose id is free, a change
 *       or move whose read fields still hold what was read (or already what is proposed), a deletion of an object
 *       that is exactly as read (or gone already);</li>
 *   <li>a document fits while it exists in the version that was read; a proposed creation always fits.</li>
 * </ul>
 * A document that is gone makes every suggestion on it changed. When the reader may not read the document, or it
 * cannot be read now, the fits are {@link Fit#UNKNOWN}: whoever looked could not tell, and nothing turns stale on that.
 *
 * <p>The reader is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class SuggestionFits {

    /**
     * Applies value suggestions as a dry run, with the rules patches apply.
     */
    private static final EditApplier APPLIER = new JsonEditApplier(JsonEditApplier.WHOLE);

    /**
     * Reads the documents.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Finds the documents.
     */
    @NotNull
    private final DocumentRepository rows;

    /**
     * Creates the reader.
     *
     * @param documents reads the documents
     * @param rows      finds the documents
     * @throws NullPointerException if an argument is {@code null}
     */
    public SuggestionFits(@NotNull final DocumentService documents, @NotNull final DocumentRepository rows) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.rows = Objects.requireNonNull(rows, "rows");
    }

    /**
     * Tells how a document fits each of its suggestions.
     *
     * @param documentId  the document
     * @param suggestions suggestions on that document
     * @param reader      who reads the document
     * @return the fit of every suggestion, by id
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Map<UUID, Fit> fits(@NotNull final UUID documentId,
                               @NotNull final List<Suggestion> suggestions,
                               @NotNull final UserEntity reader) {
        Objects.requireNonNull(documentId, "documentId");
        Objects.requireNonNull(reader, "reader");
        final Map<UUID, Fit> fits = new LinkedHashMap<>();
        if (suggestions.isEmpty()) {
            return Map.of();
        }
        final Optional<DocumentEntity> found = this.rows.findById(documentId);
        if (found.isEmpty()) {
            suggestions.forEach(suggestion -> fits.put(suggestion.id(), Fit.CHANGED));
            return Map.copyOf(fits);
        }
        final DocumentEntity document = found.get();
        final List<Suggestion> paths = new ArrayList<>();
        final List<Suggestion> cells = new ArrayList<>();
        final List<Suggestion> objects = new ArrayList<>();
        for (final Suggestion suggestion : suggestions) {
            switch (suggestion.kind()) {
                case PATH -> paths.add(suggestion);
                case CELLS -> cells.add(suggestion);
                case OBJECT -> objects.add(suggestion);
                case DOCUMENT -> fits.put(suggestion.id(), suggestion.base() == null
                        || suggestion.base().path("version").asLong() == document.version() ? Fit.BASE : Fit.CHANGED);
            }
        }
        try {
            if (!paths.isEmpty()) {
                this.paths(document, paths, reader, fits);
            }
            if (!cells.isEmpty()) {
                this.cells(document, cells, reader, fits);
            }
            if (!objects.isEmpty()) {
                this.objects(document, objects, reader, fits);
            }
        } catch (final ApiException unreadable) {
            for (final Suggestion suggestion : suggestions) {
                fits.putIfAbsent(suggestion.id(), Fit.UNKNOWN);
            }
        }
        return Map.copyOf(fits);
    }

    /**
     * Returns which suggestions on a document change rows the reader does not see: value suggestions whose place lies
     * in such a row, in the stored content or in the content accepting them would make. Other kinds change nothing a
     * row hides.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param reader     who reads the document
     * @return whether a suggestion on the document is hidden from the reader
     * @throws de.splatgames.parison.server.common.web.ApiException with status 403/404 if the reader may not read the
     *                                                              document or it does not exist
     * @throws NullPointerException                                 if an argument is {@code null}
     */
    @NotNull
    public Predicate<Suggestion> hiddenRows(@NotNull final UUID projectId,
                                            @NotNull final UUID documentId,
                                            @NotNull final UserEntity reader) {
        final RowSight sight = this.documents.rowSight(projectId, documentId, reader);
        if (sight == RowSight.NONE) {
            return suggestion -> false;
        }
        return suggestion -> {
            if (suggestion.kind() != SuggestionKind.PATH) {
                return false;
            }
            final DocumentPath path = DocumentPath.parse(suggestion.target().path("path").asString());
            final JsonNode proposed = suggestion.proposed().isMissingNode() ? null : suggestion.proposed();
            return sight.hidden(path, content -> {
                JsonPaths.writeCreating(content, path, proposed);
                return content;
            });
        };
    }

    /**
     * Tells how a value fits a value suggestion, by the rules a base-checked patch applies.
     *
     * @param content    the document's content as read, a document stored in parts as its head alone
     * @param headOnly   whether the content is a head alone
     * @param suggestion the value suggestion
     * @return the fit
     */
    @NotNull
    public static Fit pathFit(@NotNull final JsonNode content, final boolean headOnly,
                              @NotNull final Suggestion suggestion) {
        final DocumentPath path = DocumentPath.parse(suggestion.target().path("path").asString());
        if (headOnly && (path.segments().getFirst().element()
                || !path.segments().getFirst().name().equals(DocumentParts.HEAD))) {
            return Fit.CHANGED;
        }
        final DocumentRef ref = DocumentRef.of(suggestion.id().toString());
        final JsonNode proposed = suggestion.proposed().isMissingNode() ? null : suggestion.proposed();
        final EditApplier.Applied applied = APPLIER.apply(Map.of(ref, content.deepCopy()),
                List.of(new Edit.PathEdit(ref, path, suggestion.base(), proposed)));
        return switch (applied.outcomes().getFirst().kind()) {
            case APPLIED -> Fit.BASE;
            case ALREADY -> Fit.ALREADY;
            case REFUSED -> Fit.CHANGED;
        };
    }

    /**
     * Tells how one chunk's cells fit a chunk suggestion.
     *
     * @param values     the chunk's values, row by row
     * @param suggestion the chunk suggestion
     * @return the fit
     */
    @NotNull
    public static Fit cellsFit(@NotNull final int[] values, @NotNull final Suggestion suggestion) {
        final long[][] base = SuggestionShapes.triples(Objects.requireNonNull(suggestion.base(), "base"));
        final long[][] proposed = SuggestionShapes.triples(suggestion.proposed());
        boolean already = false;
        for (int index = 0; index < base.length; index++) {
            final long now = Integer.toUnsignedLong(values[(int) (base[index][1] * GridChunk.SIZE + base[index][0])]);
            if (now == proposed[index][2] && now != base[index][2]) {
                already = true;
            } else if (now != base[index][2]) {
                return Fit.CHANGED;
            }
        }
        return already ? Fit.ALREADY : Fit.BASE;
    }

    /**
     * Tells how an object fits an object suggestion, by the base check of the live object operations.
     *
     * @param stored     the object as stored, or {@code null} if no object of its layer has its id
     * @param suggestion the object suggestion
     * @return the fit
     */
    @NotNull
    public static Fit objectFit(@Nullable final JsonNode stored, @NotNull final Suggestion suggestion) {
        final JsonNode data = suggestion.proposed().path("data");
        return switch (SuggestionShapes.objectAction(suggestion.proposed())) {
            case "create" -> stored == null ? Fit.BASE : same(stored, data.get("object")) ? Fit.ALREADY : Fit.CHANGED;
            case "delete" -> stored == null ? Fit.ALREADY : same(stored, suggestion.base()) ? Fit.BASE : Fit.CHANGED;
            default -> {
                if (stored == null) {
                    yield Fit.CHANGED;
                }
                final JsonNode content = data.has("changes") ? data.get("changes") : data;
                boolean already = false;
                boolean base = false;
                for (final Map.Entry<String, JsonNode> seen : Objects.requireNonNull(suggestion.base(), "base")
                        .properties()) {
                    final JsonNode now = stored.get(seen.getKey());
                    if (same(now, seen.getValue())) {
                        base |= !same(now, content.get(seen.getKey()));
                    } else if (same(now, content.get(seen.getKey()))) {
                        already = true;
                    } else {
                        yield Fit.CHANGED;
                    }
                }
                yield already && !base ? Fit.ALREADY : Fit.BASE;
            }
        };
    }

    /**
     * Tells whether two values of an object are the same for a person, as the live object operations compare them: an
     * absent value and {@code null} alike, numbers by value.
     *
     * @param left  one value, {@code null} when absent
     * @param right the other, {@code null} when absent
     * @return {@code true} when they are the same
     */
    public static boolean same(@Nullable final JsonNode left, @Nullable final JsonNode right) {
        final boolean leftNone = left == null || left.isNull() || left.isMissingNode();
        final boolean rightNone = right == null || right.isNull() || right.isMissingNode();
        if (leftNone || rightNone) {
            return leftNone && rightNone;
        }
        return JsonPaths.same(left, right);
    }

    /**
     * Fits value suggestions.
     *
     * @param document    the document
     * @param suggestions its value suggestions
     * @param reader      who reads
     * @param fits        collects the fits
     */
    private void paths(@NotNull final DocumentEntity document,
                       @NotNull final List<Suggestion> suggestions,
                       @NotNull final UserEntity reader,
                       @NotNull final Map<UUID, Fit> fits) {
        final DocumentContent read = this.documents.readAllRows(document.projectId(), document.id(), reader, true);
        for (final Suggestion suggestion : suggestions) {
            fits.put(suggestion.id(), pathFit(read.content(), read.headOnly(), suggestion));
        }
    }

    /**
     * Fits chunk suggestions.
     *
     * @param document    the document
     * @param suggestions its chunk suggestions
     * @param reader      who reads
     * @param fits        collects the fits
     */
    private void cells(@NotNull final DocumentEntity document,
                       @NotNull final List<Suggestion> suggestions,
                       @NotNull final UserEntity reader,
                       @NotNull final Map<UUID, Fit> fits) {
        final DocumentParts<?, ?> parts = this.parts(document);
        final Map<UUID, String> keys = new LinkedHashMap<>();
        for (final Suggestion suggestion : suggestions) {
            final String key = parts == null ? null : chunkKey(parts, suggestion);
            if (key == null) {
                fits.put(suggestion.id(), Fit.CHANGED);
            } else {
                keys.put(suggestion.id(), key);
            }
        }
        final Map<String, JsonNode> contents = this.read(document, new LinkedHashSet<>(keys.values()), reader);
        for (final Suggestion suggestion : suggestions) {
            final String key = keys.get(suggestion.id());
            if (key != null) {
                final JsonNode chunk = contents.get(key);
                final JsonNode text = chunk == null ? null : chunk.get("cells");
                final int[] values = text == null || !text.isString() ? new int[GridChunk.CELLS]
                        : GridChunk.valuesOf(text.stringValue());
                fits.put(suggestion.id(), cellsFit(values, suggestion));
            }
        }
    }

    /**
     * Fits object suggestions, reading each layer they name once.
     *
     * @param document    the document
     * @param suggestions its object suggestions
     * @param reader      who reads
     * @param fits        collects the fits
     */
    private void objects(@NotNull final DocumentEntity document,
                         @NotNull final List<Suggestion> suggestions,
                         @NotNull final UserEntity reader,
                         @NotNull final Map<UUID, Fit> fits) {
        final DocumentParts<?, ?> parts = this.parts(document);
        final Map<String, Map<String, JsonNode>> layers = new HashMap<>();
        for (final Suggestion suggestion : suggestions) {
            final String part = suggestion.target().path("part").asString();
            final Optional<PartKind<?>> kind = parts == null ? Optional.empty() : parts.kind(part);
            if (kind.isEmpty() || !ObjectSet.isObjectKind(kind.get())) {
                fits.put(suggestion.id(), Fit.CHANGED);
                continue;
            }
            final String prefix = part + "/" + suggestion.target().path("layer").asString() + "/";
            final Map<String, JsonNode> objects = layers.computeIfAbsent(prefix, ignored ->
                    this.layer(document, prefix, reader));
            fits.put(suggestion.id(), objectFit(objects.get(suggestion.target().path("id").asString()), suggestion));
        }
    }

    /**
     * Returns the parts of a document's type.
     *
     * @param document the document
     * @return the parts, or {@code null} for a type stored whole or one whose module is gone
     */
    @Nullable
    private DocumentParts<?, ?> parts(@NotNull final DocumentEntity document) {
        try {
            final DocumentDefinition<?> definition = this.documents.definition(document.moduleId(),
                    document.typeName());
            return definition.storedInParts() ? definition.requireParts() : null;
        } catch (final ApiException missing) {
            return null;
        }
    }

    /**
     * Returns the key of a chunk suggestion's chunk.
     *
     * @param parts      the document type's parts
     * @param suggestion the chunk suggestion
     * @return the key, or {@code null} when the suggestion names no grid of the type or an invalid layer
     */
    @Nullable
    public static String chunkKey(@NotNull final DocumentParts<?, ?> parts, @NotNull final Suggestion suggestion) {
        final Optional<PartKind<?>> kind = parts.kind(suggestion.target().path("part").asString());
        final String layer = suggestion.target().path("layer").asString();
        if (kind.isEmpty() || !Grid.isGridKind(kind.get()) || !Grid.isLayerId(layer)) {
            return null;
        }
        @SuppressWarnings("unchecked")
        final PartKind<GridChunk> grid = (PartKind<GridChunk>) kind.get();
        try {
            return Grid.key(grid, layer, suggestion.target().path("x").asInt(), suggestion.target().path("y").asInt())
                    .value();
        } catch (final IllegalArgumentException outside) {
            return null;
        }
    }

    /**
     * Reads every object of a layer by id.
     *
     * @param document the document
     * @param prefix   the layer's key prefix, {@code <kind>/<layer>/}
     * @param reader   who reads
     * @return the objects by id
     */
    @NotNull
    private Map<String, JsonNode> layer(@NotNull final DocumentEntity document,
                                        @NotNull final String prefix,
                                        @NotNull final UserEntity reader) {
        final List<String> keys = new ArrayList<>();
        String after = prefix.substring(0, prefix.length() - 1);
        while (true) {
            final PartedDocument.Index page = this.documents.partIndex(document.projectId(), document.id(), after,
                    null, reader);
            boolean past = false;
            for (final PartedDocument.Part part : page.parts()) {
                if (part.key().startsWith(prefix)) {
                    keys.add(part.key());
                } else if (part.key().compareTo(prefix) > 0) {
                    past = true;
                    break;
                }
            }
            if (past || page.next() == null) {
                break;
            }
            after = page.next();
        }
        final Map<String, JsonNode> objects = new HashMap<>();
        this.read(document, keys, reader).values().forEach(bucket -> {
            if (bucket instanceof final ObjectNode object) {
                object.properties().forEach(entry -> objects.put(entry.getKey(), entry.getValue()));
            }
        });
        return objects;
    }

    /**
     * Reads parts, as many requests as their number and size need.
     *
     * @param document the document
     * @param keys     the keys
     * @param reader   who reads
     * @return the content of every part that exists, by key
     */
    @NotNull
    private Map<String, JsonNode> read(@NotNull final DocumentEntity document,
                                       @NotNull final java.util.Collection<String> keys,
                                       @NotNull final UserEntity reader) {
        final Map<String, JsonNode> contents = new HashMap<>();
        final List<String> wanted = new ArrayList<>(keys);
        while (!wanted.isEmpty()) {
            final List<String> batch = List.copyOf(wanted.subList(0, Math.min(wanted.size(),
                    PartedDocument.MAX_READ_KEYS)));
            final PartedDocument.Read read = this.documents.readParts(document.projectId(), document.id(), batch,
                    false, reader);
            for (final PartedDocument.Part part : read.parts()) {
                if (part.content() != null) {
                    contents.put(part.key(), JsonText.read(part.content()));
                }
            }
            final Set<String> omitted = Set.copyOf(read.omitted());
            wanted.removeIf(key -> batch.contains(key) && !omitted.contains(key));
            if (!omitted.isEmpty() && omitted.size() == batch.size()) {
                throw ApiException.tooLarge("A part is too large to read");
            }
        }
        return contents;
    }
}
