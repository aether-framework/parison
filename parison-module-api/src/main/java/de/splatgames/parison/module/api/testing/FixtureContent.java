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
package de.splatgames.parison.module.api.testing;

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ListedDocument;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.PartedContent;
import de.splatgames.parison.module.api.reference.DocumentRef;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.SortedMap;
import java.util.TreeMap;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Unmodifiable;

/**
 * Lists fixture documents and reads their heads and parts the way the server answers a tool's, a prompt's or a
 * resource provider's {@code listed(...)}, {@code head(...)} and {@code parts(...)}.
 *
 * <p>A fixture document holds its whole content; for a type stored in parts, the parts are those the type's
 * {@link DocumentParts#split(Object)} makes of it, exactly as the server stores them.
 *
 * <p>The class is stateless and thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class FixtureContent {

    /**
     * Prevents instantiation; the class only has static methods.
     */
    private FixtureContent() {
    }

    /**
     * Lists the fixture documents of one type of the module or of a module it reads.
     *
     * @param modules   the module and the modules it reads
     * @param documents the fixture documents
     * @param type      the type
     * @return the documents ordered by name and then id; empty for a type of a module the run does not read
     */
    @NotNull
    @Unmodifiable
    static List<ListedDocument> listed(@NotNull final FixtureModules modules,
                                       @NotNull final List<ProjectDocument<?>> documents,
                                       @NotNull final DocumentType<?> type) {
        Objects.requireNonNull(type, "type");
        if (!modules.reads(type.module())) {
            return List.of();
        }
        return documents.stream().filter(document -> document.type().equals(type))
                .sorted(Comparator.comparing((ProjectDocument<?> document) -> document.name())
                        .thenComparing(ProjectDocument::id))
                .map(document -> new ListedDocument(document.type(), document.id(), document.name())).toList();
    }

    /**
     * Returns the parts of one kind and layer of a fixture document stored in parts.
     *
     * @param <P>       the Java type of the kind's content
     * @param modules   the module and the modules it reads
     * @param documents the fixture documents
     * @param document  the document
     * @param kind      the kind
     * @param layer     the layer
     * @return the parts by key; empty if there is no such fixture document of a module the run reads
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the document is not stored in parts, its type has no such kind, or the layer
     *                                  is not one key segment
     */
    @NotNull
    @Unmodifiable
    static <P> SortedMap<PartKey, P> parts(@NotNull final FixtureModules modules,
                                           @NotNull final List<ProjectDocument<?>> documents,
                                           @NotNull final DocumentRef document,
                                           @NotNull final PartKind<P> kind,
                                           @NotNull final String layer) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(layer, "layer");
        if (layer.indexOf('/') >= 0 || !PartKey.isValid(kind.name() + "/" + layer)) {
            throw new IllegalArgumentException("The layer \"" + layer + "\" is not one segment of a part key");
        }
        final Optional<ProjectDocument<?>> found = find(modules, documents, document);
        if (found.isEmpty()) {
            return Collections.emptySortedMap();
        }
        final Optional<? extends DocumentDefinition<?>> definition = modules.document(found.get().type());
        if (definition.isEmpty()) {
            return Collections.emptySortedMap();
        }
        final DocumentParts<?, ?> parts = definition.get().parts();
        if (parts == null) {
            throw new IllegalArgumentException("The document " + document.id() + " is stored whole, not in parts");
        }
        if (!parts.kind(kind.name()).map(kind::equals).orElse(false)) {
            throw new IllegalArgumentException("The documents of " + definition.get().type().id() + " have no parts "
                    + "of the kind " + kind.name());
        }
        final String prefix = kind.name() + "/" + layer + "/";
        final SortedMap<PartKey, P> chosen = new TreeMap<>();
        for (final Map.Entry<PartKey, P> part : split(definition.get(), found.get().content()).parts(kind)
                .entrySet()) {
            if (part.getKey().value().startsWith(prefix)) {
                chosen.put(part.getKey(), part.getValue());
            }
        }
        return Collections.unmodifiableSortedMap(chosen);
    }

    /**
     * Returns the head of a fixture document stored in parts, as the server reads it without the parts.
     *
     * @param <H>       the Java type of the head
     * @param modules   the module and the modules it reads
     * @param documents the fixture documents
     * @param document  the document
     * @param head      the class of the head
     * @return the head; empty if there is no such fixture document of a module the run reads
     * @throws NullPointerException     if an argument is {@code null}
     * @throws IllegalArgumentException if the document is stored whole, or its head is not of that class
     */
    @NotNull
    static <H> Optional<H> head(@NotNull final FixtureModules modules,
                                @NotNull final List<ProjectDocument<?>> documents,
                                @NotNull final DocumentRef document,
                                @NotNull final Class<H> head) {
        Objects.requireNonNull(document, "document");
        Objects.requireNonNull(head, "head");
        final Optional<ProjectDocument<?>> found = find(modules, documents, document);
        if (found.isEmpty()) {
            return Optional.empty();
        }
        final Optional<? extends DocumentDefinition<?>> definition = modules.document(found.get().type());
        if (definition.isEmpty()) {
            return Optional.empty();
        }
        if (definition.get().parts() == null) {
            throw new IllegalArgumentException("The document " + document.id() + " is stored whole, not in parts");
        }
        final Object value = split(definition.get(), found.get().content()).head();
        if (!head.isInstance(value)) {
            throw new IllegalArgumentException("The head of " + definition.get().type().id() + " is a "
                    + value.getClass().getName() + ", not a " + head.getName());
        }
        return Optional.of(head.cast(value));
    }

    /**
     * Finds a fixture document of a module the run reads.
     *
     * @param modules   the module and the modules it reads
     * @param documents the fixture documents
     * @param document  the document
     * @return the fixture, or empty if there is none of that id of a module the run reads
     */
    @NotNull
    private static Optional<ProjectDocument<?>> find(@NotNull final FixtureModules modules,
                                                     @NotNull final List<ProjectDocument<?>> documents,
                                                     @NotNull final DocumentRef document) {
        return documents.stream().filter(candidate -> candidate.id().equals(document.id())
                && modules.reads(candidate.type().module())).findFirst();
    }

    /**
     * Splits whole content into the parts the server would store.
     *
     * @param <T>        the content type
     * @param definition the parted type
     * @param content    the whole content
     * @return the parted content
     */
    @NotNull
    private static <T> PartedContent<?> split(
            @NotNull final DocumentDefinition<T> definition, @NotNull final Object content) {
        return Objects.requireNonNull(definition.parts(), "parts").split(definition.type().valueType().cast(content));
    }
}
