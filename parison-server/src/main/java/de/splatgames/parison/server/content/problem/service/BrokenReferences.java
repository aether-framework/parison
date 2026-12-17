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

package de.splatgames.parison.server.content.problem.service;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore.IndexRow;
import de.splatgames.parison.server.content.problem.persistence.ProblemStore.Listed;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.springframework.stereotype.Component;

/**
 * Finds the references in a project's documents whose target is gone, from the reference index, as one viewer sees
 * them.
 *
 * <p>The answer is computed when it is asked for, from the index and the documents as they are stored then, so it is
 * never behind: a deleted or trashed target breaks its references at once and a restored one mends them at once. Only
 * kinds whose targets are documents count - plain document references and kinds that declare target types. A reference
 * is broken for a viewer when its target document is missing or hidden from the viewer, the two read alike, or when
 * the kind lists the elements of the target's type and the target, seen by the viewer, no longer holds the element.
 * References held by comments do not count, nor do references in documents the viewer cannot see.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class BrokenReferences {

    /**
     * The most element lists kept between requests; past that the cache starts over.
     */
    private static final int MOST_CACHED = 4096;

    /**
     * The index rows and documents.
     */
    @NotNull
    private final ProblemStore store;

    /**
     * Reads documents as the project, for their element lists.
     */
    @NotNull
    private final ProjectContent content;

    /**
     * The installed modules, whose reference kinds count.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * The element lists read so far, by document, version and kind.
     */
    @NotNull
    private final Map<Listing, Optional<Set<String>>> listings = new ConcurrentHashMap<>();

    /**
     * Creates the finder.
     *
     * @param store    the index rows and documents
     * @param content  reads documents as the project
     * @param registry the installed modules
     * @throws NullPointerException if an argument is {@code null}
     */
    public BrokenReferences(@NotNull final ProblemStore store,
                            @NotNull final ProjectContent content,
                            @NotNull final ModuleRegistry registry) {
        this.store = Objects.requireNonNull(store, "store");
        this.content = Objects.requireNonNull(content, "content");
        this.registry = Objects.requireNonNull(registry, "registry");
    }

    /**
     * Finds the broken references of a project as a viewer sees them.
     *
     * @param projectId  the project
     * @param documents  the project's documents
     * @param sees       whether the viewer sees a document
     * @param documentId the only referring document to look at, or {@code null} for every one
     * @return the broken references, ordered by referring document, part and path
     */
    @NotNull
    @Unmodifiable
    public List<Broken> find(@NotNull final UUID projectId,
                             @NotNull final Map<UUID, Listed> documents,
                             @NotNull final Predicate<Listed> sees,
                             @Nullable final UUID documentId) {
        final Map<String, ReferenceKind> kinds = this.kinds();
        final List<Broken> broken = new ArrayList<>();
        for (final IndexRow row : this.store.references(projectId, kinds.keySet())) {
            if (documentId != null && !documentId.equals(row.documentId())) {
                continue;
            }
            final Listed referrer = documents.get(row.documentId());
            if (referrer == null || !sees.test(referrer)) {
                continue;
            }
            final Listed target = target(documents, row.target());
            if (target == null || !sees.test(target) || !targetable(kinds.get(row.kind()), target)) {
                broken.add(new Broken(row, null, null));
                continue;
            }
            final Optional<String> element = ReferenceKind.elementOf(row.target());
            if (element.isPresent() && !this.holds(projectId, target, kinds.get(row.kind()), element.get())) {
                broken.add(new Broken(row, target, element.get()));
            }
        }
        return List.copyOf(broken);
    }

    /**
     * Returns the kinds whose targets are documents, by id.
     *
     * @return the kinds
     */
    @NotNull
    private Map<String, ReferenceKind> kinds() {
        final Map<String, ReferenceKind> kinds = new HashMap<>();
        kinds.put(ReferenceKind.DOCUMENT.id(), ReferenceKind.DOCUMENT);
        for (final InstalledModule module : this.registry.active()) {
            final ModuleDefinition definition = module.definition();
            if (definition != null) {
                definition.referenceKinds().stream().filter(kind -> !kind.targetTypes().isEmpty())
                        .forEach(kind -> kinds.put(kind.id(), kind));
            }
        }
        return kinds;
    }

    /**
     * Returns the document a target id names.
     *
     * @param documents the project's documents
     * @param target    the target id
     * @return the document, or {@code null} if the project holds none of that id
     */
    @Nullable
    private static Listed target(@NotNull final Map<UUID, Listed> documents, @NotNull final String target) {
        try {
            return documents.get(UUID.fromString(ReferenceKind.documentOf(target)));
        } catch (final IllegalArgumentException notADocument) {
            return null;
        }
    }

    /**
     * Returns whether a document is of a type a reference kind may point to; a reference to a document of another
     * type points to nothing it could mean, and counts as pointing to something missing.
     *
     * @param kind   the reference kind, {@code null} if no active module declares it any more
     * @param target the target document
     * @return whether the kind may point to the document
     */
    private static boolean targetable(@Nullable final ReferenceKind kind, @NotNull final Listed target) {
        return kind == null || kind.targetTypes().isEmpty() || kind.targetTypes().stream()
                .anyMatch(type -> type.module().value().equals(target.moduleId())
                        && type.name().equals(target.typeName()));
    }

    /**
     * Tells whether a target still holds an element; without an element list for the target's type it does.
     *
     * @param projectId the project
     * @param target    the target document
     * @param kind      the reference kind
     * @param element   the element id
     * @return {@code false} only if the kind lists the type's elements and the element is not among them
     */
    private boolean holds(@NotNull final UUID projectId,
                          @NotNull final Listed target,
                          @Nullable final ReferenceKind kind,
                          @NotNull final String element) {
        if (kind == null) {
            return true;
        }
        final Optional<DocumentDefinition<?>> definition = this.content.definition(target.moduleId(),
                target.typeName());
        if (definition.isEmpty() || !kind.listsElements(definition.get().type())) {
            return true;
        }
        if (this.listings.size() > MOST_CACHED) {
            this.listings.clear();
        }
        final Optional<Set<String>> ids = this.listings.computeIfAbsent(new Listing(target.id(), target.version(),
                kind.id()), key -> this.list(projectId, target, kind, definition.get()));
        return ids.map(set -> set.contains(element)).orElse(true);
    }

    /**
     * Lists the element ids a document holds under a kind.
     *
     * @param <T>        the Java type of the content
     * @param projectId  the project
     * @param target     the document
     * @param kind       the reference kind
     * @param definition the document type's definition
     * @return the ids, or empty if the document cannot be read or the list fails
     */
    @NotNull
    private <T> Optional<Set<String>> list(@NotNull final UUID projectId,
                                           @NotNull final Listed target,
                                           @NotNull final ReferenceKind kind,
                                           @NotNull final DocumentDefinition<T> definition) {
        try {
            return this.content.read(projectId, target.id(), definition.type())
                    .flatMap(read -> kind.elementIds(definition.type(), read.content()));
        } catch (final RuntimeException failed) {
            return Optional.empty();
        }
    }

    /**
     * A broken reference.
     *
     * @param row     the index row of the reference
     * @param target  the target document if the viewer sees it and only its element is gone, or {@code null} if the
     *                target is missing or hidden
     * @param element the element that is gone, or {@code null} if the target is missing or hidden
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Broken(@NotNull IndexRow row, @Nullable Listed target, @Nullable String element) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code row} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Broken {
            Objects.requireNonNull(row, "row");
        }
    }

    /**
     * What an element list was read from.
     *
     * @param document the document
     * @param version  its version
     * @param kind     the reference kind's id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Listing(@NotNull UUID document, long version, @NotNull String kind) {
    }
}
