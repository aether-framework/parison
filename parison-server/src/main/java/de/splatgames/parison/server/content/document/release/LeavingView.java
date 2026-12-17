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

package de.splatgames.parison.server.content.document.release;

import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.write.Leaving;
import de.splatgames.parison.module.api.extension.Extensions;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.server.content.document.release.persistence.ReleasedDocumentStore;
import de.splatgames.parison.server.content.document.service.DocumentRewriter;
import de.splatgames.parison.server.content.reference.service.ReferenceIndex;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.jetbrains.annotations.NotNull;

/**
 * The leaving documents as rules see them, each looked up and decoded once.
 *
 * <p>One view serves all rules of one deletion on one thread; {@link #as(DocumentRef)} names the document whose rule
 * runs.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class LeavingView {

    /**
     * Finds a leaving document by its id.
     */
    @NotNull
    private final Function<UUID, Optional<ReleasedDocumentStore.Trashed>> source;

    /**
     * Finds the definitions of types.
     */
    @NotNull
    private final ReferenceIndex index;

    /**
     * Reads contents.
     */
    @NotNull
    private final DocumentRewriter rewriter;

    /**
     * What the installed modules contribute.
     */
    @NotNull
    private final Extensions extensions;

    /**
     * The documents looked up so far, by id text.
     */
    @NotNull
    private final Map<String, Optional<ReleasedDocumentStore.Trashed>> found = new HashMap<>();

    /**
     * The contents decoded so far, by id text.
     */
    @NotNull
    private final Map<String, Object> decoded = new HashMap<>();

    /**
     * Creates the view.
     *
     * @param source     finds a leaving document by its id; empty for one that stays or is gone for good
     * @param index      finds the definitions of types
     * @param rewriter   reads contents
     * @param extensions what the installed modules contribute
     */
    LeavingView(@NotNull final Function<UUID, Optional<ReleasedDocumentStore.Trashed>> source,
                @NotNull final ReferenceIndex index,
                @NotNull final DocumentRewriter rewriter,
                @NotNull final Extensions extensions) {
        this.source = source;
        this.index = index;
        this.rewriter = rewriter;
        this.extensions = extensions;
    }

    /**
     * Returns the view one document's rule gets.
     *
     * @param self the document
     * @return the view
     */
    @NotNull
    Leaving as(@NotNull final DocumentRef self) {
        return new For(self);
    }

    /**
     * Looks a document up.
     *
     * @param documentId its id text
     * @return the document, or empty if it does not leave
     */
    @NotNull
    Optional<ReleasedDocumentStore.Trashed> find(@NotNull final String documentId) {
        return this.found.computeIfAbsent(Objects.requireNonNull(documentId, "documentId"), id -> {
            final UUID parsed;
            try {
                parsed = UUID.fromString(id);
            } catch (final IllegalArgumentException exception) {
                return Optional.empty();
            }
            return this.source.apply(parsed);
        });
    }

    /**
     * The view of one document's rule.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class For implements Leaving {

        /**
         * The document whose rule runs.
         */
        @NotNull
        private final DocumentRef self;

        /**
         * Creates the view.
         *
         * @param self the document whose rule runs
         */
        private For(@NotNull final DocumentRef self) {
            this.self = self;
        }

        /**
         * Returns the document whose rule runs.
         *
         * @return the document
         */
        @NotNull
        @Override
        public DocumentRef self() {
            return this.self;
        }

        /**
         * Tells whether a document leaves.
         *
         * @param documentId the document id
         * @return {@code true} if it does
         */
        @Override
        public boolean leaves(@NotNull final String documentId) {
            return LeavingView.this.find(documentId).isPresent();
        }

        /**
         * Returns the content of a leaving document.
         *
         * @param <C>        the Java type of the content
         * @param type       the document type
         * @param documentId the document id
         * @return the content, or empty if no document of the type leaves under this id
         */
        @NotNull
        @Override
        @SuppressWarnings("unchecked")
        public <C> Optional<C> find(@NotNull final DocumentType<C> type, @NotNull final String documentId) {
            Objects.requireNonNull(type, "type");
            final ReleasedDocumentStore.Trashed document = LeavingView.this.find(documentId).orElse(null);
            if (document == null || !document.moduleId().equals(type.module().value())
                    || !document.typeName().equals(type.name())) {
                return Optional.empty();
            }
            final Object known = LeavingView.this.decoded.get(documentId);
            if (known != null) {
                return Optional.of((C) known);
            }
            final DocumentDefinition<C> definition = (DocumentDefinition<C>) LeavingView.this.index.definition(
                    document.moduleId(), document.typeName()).orElseThrow(() -> new IllegalStateException(
                    "The module of " + type.id() + " is not installed"));
            final C content = LeavingView.this.rewriter.decode(definition, LeavingView.this.rewriter.current(
                    definition, document.content(), document.dataVersion()));
            LeavingView.this.decoded.put(documentId, content);
            return Optional.of(content);
        }

        /**
         * Returns what the installed modules contribute.
         *
         * @return the contributions
         */
        @NotNull
        @Override
        public Extensions extensions() {
            return LeavingView.this.extensions;
        }
    }
}
