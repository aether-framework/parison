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
package de.splatgames.parison.server.platform.modules.agent;

import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.permission.ModuleAccess;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.SortedMap;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.BooleanSupplier;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * The documents of a project as module code sees them on behalf of one actor: what the person may read, narrowed by
 * the actor's effective access.
 *
 * <p>A document is here only when its module is one the actor may see in the project, its module access is not
 * {@link ModuleAccess#NONE}, and {@link EffectiveAccess#may(Action, DocumentPlace)} allows {@link Action#READ} on it.
 * A document the actor may not read is absent, exactly as one that does not exist. Documents are listed once and read
 * per type on first use, in the current data version of their module; a document that cannot be read or decoded is
 * left out of {@link #documents(DocumentType)} and logged; {@link #listed(DocumentType)} names every readable document
 * without reading it, and {@link #head(DocumentRef, Class)} and {@link #parts(DocumentRef, PartKind, String)} read a
 * document stored in parts piece by piece, so a document too large to read whole is never out of reach. Pending
 * suggestions are never part of a stored document, so they never appear.
 *
 * <p>Module code receives a view that reads its own module's types and those of the modules it depends on
 * ({@link #only(Set)}); it reads them, and never changes another module's documents through them.
 *
 * <p>Instances belong to one call and are confined to its thread: once the call ends, or from another thread, every
 * read is refused with an {@link IllegalStateException}.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
public final class CappedDocuments implements ProjectDocuments {

    /**
     * Logs documents that cannot be read.
     */
    private static final Logger LOG = LoggerFactory.getLogger(CappedDocuments.class);

    /**
     * The project.
     */
    @NotNull
    private final UUID projectId;

    /**
     * The modules the actor may see in the project.
     */
    @NotNull
    @Unmodifiable
    private final Set<ModuleId> modules;

    /**
     * The actor's effective access to the project.
     */
    @NotNull
    private final EffectiveAccess access;

    /**
     * The definitions of the active modules.
     */
    @NotNull
    private final ActiveDefinitions definitions;

    /**
     * Lists and reads the documents the person may read.
     */
    @NotNull
    private final Source source;

    /**
     * Tells whether the call the documents belong to is still going on, on the calling thread.
     */
    @NotNull
    private final BooleanSupplier open;

    /**
     * The shared state of every view of the same call.
     */
    @NotNull
    private final Shared shared;

    /**
     * The only modules whose types this view reads, or {@code null} for every visible module.
     */
    @Nullable
    @Unmodifiable
    private final Set<ModuleId> only;

    /**
     * Creates the documents of one call.
     *
     * @param projectId   the project
     * @param modules     the modules the actor may see in the project
     * @param access      the actor's effective access to the project
     * @param definitions the definitions of the active modules
     * @param source      lists and reads the documents the person may read
     * @param open        tells whether the call is still going on and the calling thread is its own
     * @throws NullPointerException if an argument is {@code null}
     */
    public CappedDocuments(@NotNull final UUID projectId,
                           @NotNull final Set<ModuleId> modules,
                           @NotNull final EffectiveAccess access,
                           @NotNull final ActiveDefinitions definitions,
                           @NotNull final Source source,
                           @NotNull final BooleanSupplier open) {
        this(Objects.requireNonNull(projectId, "projectId"), Set.copyOf(modules),
                Objects.requireNonNull(access, "access"), Objects.requireNonNull(definitions, "definitions"),
                Objects.requireNonNull(source, "source"), Objects.requireNonNull(open, "open"), new Shared(), null);
    }

    /**
     * Creates a view.
     *
     * @param projectId   the project
     * @param modules     the modules the actor may see in the project
     * @param access      the actor's effective access
     * @param definitions the definitions of the active modules
     * @param source      lists and reads the documents
     * @param open        tells whether the call is still going on
     * @param shared      the shared state of the call's views
     * @param only        the only modules this view reads, or {@code null}
     */
    private CappedDocuments(@NotNull final UUID projectId,
                            @NotNull final Set<ModuleId> modules,
                            @NotNull final EffectiveAccess access,
                            @NotNull final ActiveDefinitions definitions,
                            @NotNull final Source source,
                            @NotNull final BooleanSupplier open,
                            @NotNull final Shared shared,
                            @Nullable final Set<ModuleId> only) {
        this.projectId = projectId;
        this.modules = modules;
        this.access = access;
        this.definitions = definitions;
        this.source = source;
        this.open = open;
        this.shared = shared;
        this.only = only;
    }

    /**
     * Returns a view of the same documents that reads only one module's types, as module code receives it.
     *
     * @param module the module
     * @return the view; it shares what was read with this one
     * @throws NullPointerException if {@code module} is {@code null}
     */
    @NotNull
    public CappedDocuments only(@NotNull final ModuleId module) {
        return this.only(Set.of(Objects.requireNonNull(module, "module")));
    }

    /**
     * Returns a view of the same documents that reads only some modules' types: a module's own and those of the
     * modules it depends on, as module code receives them. Reading another module's documents is not changing them;
     * the host refuses every edit of module code to a document of another module.
     *
     * @param readable the modules whose types the view reads
     * @return the view; it shares what was read with this one
     * @throws NullPointerException if {@code readable} or one of its modules is {@code null}
     */
    @NotNull
    public CappedDocuments only(@NotNull final Set<ModuleId> readable) {
        return new CappedDocuments(this.projectId, this.modules, this.access, this.definitions, this.source,
                this.open, this.shared, Set.copyOf(readable));
    }

    /**
     * Returns the documents of one type the actor may read.
     *
     * @param <T>  the Java type of the content
     * @param type the document type
     * @return the documents ordered by name and then id; empty for a type of a module the actor may not see, of
     *         another module than this view's, or of a module that is not active
     * @throws NullPointerException  if {@code type} is {@code null}
     * @throws IllegalStateException if the call ended or the calling thread is not the call's
     */
    @NotNull
    @Unmodifiable
    @Override
    @SuppressWarnings("unchecked")
    public <T> List<ProjectDocument<T>> documents(@NotNull final DocumentType<T> type) {
        Objects.requireNonNull(type, "type");
        this.requireOpen();
        if ((this.only != null && !this.only.contains(type.module())) || !this.modules.contains(type.module())
                || this.access.module(type.module().value()) == ModuleAccess.NONE) {
            return List.of();
        }
        final List<ProjectDocument<?>> known = this.shared.read.get(type);
        if (known != null) {
            return (List<ProjectDocument<T>>) (List<?>) known;
        }
        final List<ProjectDocument<T>> fresh = this.readAll(type);
        this.shared.read.put(type, List.copyOf(fresh));
        return fresh;
    }

    /**
     * Returns one document of a type the actor may read, reading no other document's content unless the type
     * was read already.
     *
     * @param <T>      the Java type of the content
     * @param type     the document type
     * @param document the document
     * @return the document; empty if it does not exist, is of another type, belongs to a module this view does not
     *         read, the actor may not read it, its id is no id, or its content does not decode, which is logged
     * @throws NullPointerException  if an argument is {@code null}
     * @throws IllegalStateException if the call ended or the calling thread is not the call's
     */
    @NotNull
    @Override
    public <T> Optional<ProjectDocument<T>> find(@NotNull final DocumentType<T> type,
                                                 @NotNull final DocumentRef document) {
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(document, "document");
        this.requireOpen();
        if (this.shared.read.containsKey(type)) {
            return ProjectDocuments.super.find(type, document);
        }
        final DocumentDefinition<T> definition = this.definitions.find(type.module())
                .flatMap(module -> module.document(type)).orElse(null);
        final UUID id = idOf(document);
        if (definition == null || id == null) {
            return Optional.empty();
        }
        // A listing the call made already answers without a query; otherwise one document is looked up alone.
        final Optional<Stored> known = this.shared.listed != null ? this.readable(document)
                : this.source.find(id).filter(this::visible);
        return known.filter(stored -> stored.moduleId().equals(type.module().value())
                        && stored.typeName().equals(type.name()))
                .flatMap(stored -> this.decoded(type, definition, stored));
    }

    /**
     * Lists the documents of one type the actor may read, without reading their content, so a document stored in parts
     * that is too large to read whole is listed too.
     *
     * @param type the document type
     * @return the documents ordered by name and then id; empty for a type of a module the actor may not see or of
     *         another module than this view's
     * @throws NullPointerException  if {@code type} is {@code null}
     * @throws IllegalStateException if the call ended or the calling thread is not the call's
     */
    @NotNull
    @Unmodifiable
    public List<ListedDocument> listed(@NotNull final DocumentType<?> type) {
        Objects.requireNonNull(type, "type");
        this.requireOpen();
        return this.listed().stream().filter(stored -> stored.moduleId().equals(type.module().value())
                        && stored.typeName().equals(type.name()) && this.visible(stored))
                .sorted(Comparator.comparing(Stored::name).thenComparing(stored -> stored.id().toString()))
                .map(stored -> new ListedDocument(type, stored.id().toString(), stored.name())).toList();
    }

    /**
     * Returns the parts of one kind and layer of a document stored in parts, as stored, if the actor may read the
     * document; the reading behind a tool's {@code parts(...)}.
     *
     * @param <P>      the Java type of the kind's content
     * @param document the document
     * @param kind     the kind of the parts
     * @param layer    the layer, the key segment after the kind's name
     * @return the parts by key, sorted; empty if the document does not exist, belongs to another module than this
     *         view's, or the actor may not read it; a part that does not decode is left out and logged
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the document's type is not stored in parts, has no such kind, or the layer
     *                                  is not one key segment
     * @throws IllegalStateException    if the call ended or the calling thread is not the call's
     */
    @NotNull
    @Unmodifiable
    public <P> SortedMap<PartKey, P> parts(@NotNull final DocumentRef document,
                                           @NotNull final PartKind<P> kind,
                                           @NotNull final String layer) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(layer, "layer");
        this.requireOpen();
        if (layer.indexOf('/') >= 0 || !PartKey.isValid(kind.name() + "/" + layer)) {
            throw new IllegalArgumentException("The layer \"" + layer + "\" is not one segment of a part key");
        }
        final Optional<Stored> found = this.readable(document);
        if (found.isEmpty()) {
            return Collections.emptySortedMap();
        }
        final Stored stored = found.get();
        final DocumentDefinition<?> definition = this.definitions.find(stored.moduleId()).flatMap(module -> module
                .documents().stream().filter(type -> type.type().name().equals(stored.typeName())).findFirst())
                .orElse(null);
        if (definition == null) {
            return Collections.emptySortedMap();
        }
        if (definition.parts() == null) {
            throw new IllegalArgumentException("The document " + document.id() + " is stored whole, not in parts");
        }
        if (!definition.parts().kind(kind.name()).map(kind::equals).orElse(false)) {
            throw new IllegalArgumentException("The documents of " + definition.type().id() + " have no parts of the "
                    + "kind " + kind.name());
        }
        final SortedMap<PartKey, P> parts = new TreeMap<>();
        for (final Map.Entry<String, JsonNode> part : this.source.parts(stored.id(), kind.name() + "/" + layer + "/")) {
            try {
                parts.put(PartKey.of(part.getKey()), kind.codec().parse(JsonNodeOps.INSTANCE, part.getValue())
                        .getOrThrow(message -> new IllegalStateException("The part does not decode: " + message)));
            } catch (final RuntimeException exception) {
                LOG.warn("The part {} of document {} in project {} cannot be read for module code and is left out: "
                        + "{}", part.getKey(), stored.id(), this.projectId, exception.getMessage());
            }
        }
        return Collections.unmodifiableSortedMap(parts);
    }

    /**
     * Returns the head of a document stored in parts, read without any of its parts, if the actor may read the
     * document; the reading behind a tool's {@code head(...)}. A document too large to read whole has a head too.
     *
     * @param <H>      the Java type of the head
     * @param document the document
     * @param head     the class of the head of the document's type
     * @return the head in the current data version; empty if the document does not exist, belongs to a module this
     *         view does not read, the actor may not read it, or its head does not decode, which is logged
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the document's type is stored whole, or its head is not of that class
     * @throws IllegalStateException    if the call ended or the calling thread is not the call's
     */
    @NotNull
    public <H> Optional<H> head(@NotNull final DocumentRef document, @NotNull final Class<H> head) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(head, "head");
        this.requireOpen();
        final Optional<Stored> found = this.readable(document);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        final Stored stored = found.get();
        final DocumentDefinition<?> definition = this.definitions.find(stored.moduleId()).flatMap(module -> module
                .documents().stream().filter(type -> type.type().name().equals(stored.typeName())).findFirst())
                .orElse(null);
        if (definition == null) {
            return Optional.empty();
        }
        if (definition.parts() == null) {
            throw new IllegalArgumentException("The document " + document.id() + " is stored whole, not in parts");
        }
        final Object value;
        try {
            value = definition.parts().headCodec().parse(JsonNodeOps.INSTANCE, this.source.head(stored.id()))
                    .getOrThrow(message -> new IllegalStateException("The head does not decode: " + message));
        } catch (final RuntimeException exception) {
            LOG.warn("The head of document {} in project {} cannot be read for module code: {}", stored.id(),
                    this.projectId, exception.getMessage());
            return Optional.empty();
        }
        if (!head.isInstance(value)) {
            throw new IllegalArgumentException("The head of " + definition.type().id() + " is a "
                    + value.getClass().getName() + ", not a " + head.getName());
        }
        return Optional.of(head.cast(value));
    }

    /**
     * Describes the view.
     *
     * @return for example {@code CappedDocuments[p1, only [acme.glossary]]}
     */
    @NotNull
    @Override
    public String toString() {
        return "CappedDocuments[" + this.projectId + (this.only == null ? "" : ", only " + this.only) + "]";
    }

    /**
     * Refuses use after the call ended or from another thread.
     *
     * @throws IllegalStateException if the call ended or the calling thread is not the call's
     */
    private void requireOpen() {
        if (!this.open.getAsBoolean()) {
            throw new IllegalStateException("The documents of a call to module code were used after the call ended "
                    + "or from another thread; use the call's documents only while it runs");
        }
    }

    /**
     * Finds a listed document the actor may read, of a module this view reads.
     *
     * @param document the document
     * @return the document, or empty if it is not listed, of another module, or not readable for the actor
     */
    @NotNull
    private Optional<Stored> readable(@NotNull final DocumentRef document) {
        final UUID id = idOf(document);
        return this.listed().stream().filter(stored -> stored.id().equals(id)).findFirst().filter(this::visible);
    }

    /**
     * Reads the id of a document reference, which module code may have made from any text.
     *
     * @param document the document
     * @return the id, or {@code null} if the text is none
     */
    @Nullable
    private static UUID idOf(@NotNull final DocumentRef document) {
        try {
            return UUID.fromString(document.id());
        } catch (final IllegalArgumentException exception) {
            return null;
        }
    }

    /**
     * Tells whether a listed document is one the actor may read, of a module this view reads.
     *
     * @param stored the document
     * @return {@code true} if its module is visible to the actor and read by this view, and the actor may read it
     */
    private boolean visible(@NotNull final Stored stored) {
        final ModuleId module = ModuleId.isValid(stored.moduleId()) ? ModuleId.of(stored.moduleId()) : null;
        return module != null && (this.only == null || this.only.contains(module)) && this.modules.contains(module)
                && this.access.module(stored.moduleId()) != ModuleAccess.NONE
                && this.access.may(Action.READ, new DocumentPlace(this.projectId, stored.id(), stored.moduleId(),
                stored.typeName(), stored.folderId()));
    }

    /**
     * Reads every document of a type the actor may read.
     *
     * @param <T>  the Java type of the content
     * @param type the document type
     * @return the documents ordered by name and then id
     * @throws IllegalStateException if the call ends while the documents are read
     */
    @NotNull
    @Unmodifiable
    private <T> List<ProjectDocument<T>> readAll(@NotNull final DocumentType<T> type) {
        final Optional<DocumentDefinition<T>> definition = this.definitions.find(type.module())
                .flatMap(module -> module.document(type));
        if (definition.isEmpty()) {
            return List.of();
        }
        final List<ProjectDocument<T>> result = new ArrayList<>();
        for (final Stored stored : this.listed()) {
            if (!stored.moduleId().equals(type.module().value()) || !stored.typeName().equals(type.name())
                    || !this.access.may(Action.READ, new DocumentPlace(this.projectId, stored.id(), stored.moduleId(),
                    stored.typeName(), stored.folderId()))) {
                continue;
            }
            // Checked per document, outside the catch below: code cut off mid-loop stops reading here.
            this.requireOpen();
            this.decoded(type, definition.get(), stored).ifPresent(result::add);
        }
        result.sort(Comparator.comparing((ProjectDocument<T> document) -> document.name())
                .thenComparing(ProjectDocument::id));
        return List.copyOf(result);
    }

    /**
     * Reads and decodes one document.
     *
     * @param <T>        the Java type of the content
     * @param type       the document type
     * @param definition the type's definition
     * @param stored     the document
     * @return the document, or empty if it cannot be read or decoded, which is logged
     */
    @NotNull
    private <T> Optional<ProjectDocument<T>> decoded(@NotNull final DocumentType<T> type,
                                                    @NotNull final DocumentDefinition<T> definition,
                                                    @NotNull final Stored stored) {
        try {
            final T content = definition.codec().parse(JsonNodeOps.INSTANCE, this.source.read(stored.id()))
                    .getOrThrow(message -> new IllegalStateException("The content does not decode: " + message));
            return Optional.of(new ProjectDocument<>(type, stored.id().toString(), stored.name(), content));
        } catch (final RuntimeException exception) {
            LOG.warn("The document {} of type {} in project {} cannot be read whole for module code and is left "
                    + "out of documents(); listed() names it and parts() reads it if it is stored in parts: {}",
                    stored.id(), type.id(), this.projectId, exception.getMessage());
            return Optional.empty();
        }
    }

    /**
     * Returns the documents the person may read, listed on first use.
     *
     * @return the documents without content
     */
    @NotNull
    @Unmodifiable
    private List<Stored> listed() {
        if (this.shared.listed == null) {
            this.shared.listed = List.copyOf(this.source.list());
        }
        return this.shared.listed;
    }

    /**
     * Lists and reads the documents the person may read in the project.
     *
     * <p>Implementations apply the person's own rights, folder rules included; the documents narrow them further by
     * the actor's effective access.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public interface Source {

        /**
         * Lists the documents the person may read.
         *
         * @return the documents without content
         */
        @NotNull
        List<Stored> list();

        /**
         * Finds one document the person may read.
         *
         * <p>The default looks it up in {@link #list()}; a source that can look one document up alone, as the
         * server's does, overrides it.
         *
         * @param documentId the document
         * @return the document without its content, or empty if {@link #list()} does not name it
         */
        @NotNull
        default Optional<Stored> find(@NotNull final UUID documentId) {
            return this.list().stream().filter(stored -> stored.id().equals(documentId)).findFirst();
        }

        /**
         * Reads the content of one listed document, in the current data version of its module.
         *
         * @param documentId the document
         * @return the content
         * @throws RuntimeException if the document cannot be read
         */
        @NotNull
        JsonNode read(@NotNull final UUID documentId);

        /**
         * Reads the head of one listed document stored in parts, in the current data version of its module, without
         * its parts.
         *
         * <p>The default reads the whole document and takes its head; a source that can read the head alone, as the
         * server's does, overrides it so a large document costs no more than an empty one.
         *
         * @param documentId the document, stored in parts
         * @return the head
         * @throws RuntimeException if the document cannot be read or has no head
         */
        @NotNull
        default JsonNode head(@NotNull final UUID documentId) {
            final JsonNode head = this.read(documentId).get(DocumentParts.HEAD);
            if (head == null) {
                throw new IllegalStateException("The document " + documentId + " has no head");
            }
            return head;
        }

        /**
         * Reads the parts of one listed document whose keys start with a prefix, in the current data version of its
         * module.
         *
         * @param documentId the document, stored in parts
         * @param prefix     the start of the keys, such as {@code grid/ground/}
         * @return the parts as key and content, sorted by key
         * @throws RuntimeException if the document cannot be read
         */
        @NotNull
        List<Map.Entry<String, JsonNode>> parts(@NotNull final UUID documentId, @NotNull final String prefix);
    }

    /**
     * One listed document, without its content.
     *
     * @param id       the document
     * @param moduleId the id of its module
     * @param typeName the name of its type within the module
     * @param name     its name
     * @param folderId its folder, or {@code null} at the top of the project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Stored(@NotNull UUID id,
                         @NotNull String moduleId,
                         @NotNull String typeName,
                         @NotNull String name,
                         @Nullable UUID folderId) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if a component other than {@code folderId} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Stored {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(moduleId, "moduleId");
            Objects.requireNonNull(typeName, "typeName");
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * What the views of one call share: the listing and the documents read so far.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class Shared {

        /**
         * The documents read so far, by type.
         */
        @NotNull
        private final Map<DocumentType<?>, List<ProjectDocument<?>>> read = new HashMap<>();

        /**
         * The listing, or {@code null} before the first read.
         */
        @Nullable
        private List<Stored> listed;

        /**
         * Creates the empty state.
         */
        Shared() {
            // Filled on first use.
        }
    }
}
