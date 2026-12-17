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

package de.splatgames.parison.server.content.document.service;

import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.ToIntBiFunction;
import java.util.function.UnaryOperator;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.databind.JsonNode;

/**
 * The project's documents as an edit guard reads them: stored whole, as stored before the write it judges, and only
 * those the writer may read.
 *
 * <p>Nothing is read until the guard asks for a type, and each type is read once; a write whose guard decides from
 * the content alone costs no read. A document that cannot be read in the current data version is left out and logged.
 * Documents stored in parts are not listed. A view lives for one write and is used on the writer's thread inside the
 * write's transaction.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
final class GuardDocuments implements ProjectDocuments {

    /**
     * Logs documents left out.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(GuardDocuments.class);

    /**
     * The document store.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * The installed modules, whose definitions decode the documents.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Brings older content to the current data version.
     */
    @NotNull
    private final DocumentMigrator migrator;

    /**
     * The project.
     */
    @NotNull
    private final UUID projectId;

    /**
     * Keeps the stored documents the writer may read, in their order.
     */
    @NotNull
    private final UnaryOperator<List<DocumentEntity>> readable;

    /**
     * Counts the documents that use a target of a kind, hidden and trashed ones included; {@code null} for a view that
     * cannot count.
     */
    @Nullable
    private final ToIntBiFunction<ReferenceKind, String> uses;

    /**
     * The documents read so far, by type.
     */
    @NotNull
    private final Map<DocumentType<?>, List<ProjectDocument<?>>> read = new HashMap<>();

    /**
     * The project's stored documents the writer may read, once listed.
     */
    @Nullable
    private List<DocumentEntity> listed;

    /**
     * Creates the view.
     *
     * @param documents the document store
     * @param registry  the installed modules
     * @param migrator  brings older content to the current data version
     * @param projectId the project
     * @param readable  keeps the stored documents the writer may read, in their order; the identity for a change the
     *                  server makes itself
     * @throws NullPointerException if an argument is {@code null}
     */
    GuardDocuments(@NotNull final DocumentRepository documents,
                   @NotNull final ModuleRegistry registry,
                   @NotNull final DocumentMigrator migrator,
                   @NotNull final UUID projectId,
                   @NotNull final UnaryOperator<List<DocumentEntity>> readable) {
        this(documents, registry, migrator, projectId, readable, null);
    }

    /**
     * Creates the view, counting the uses of targets.
     *
     * @param documents the document store
     * @param registry  the installed modules
     * @param migrator  brings older content to the current data version
     * @param projectId the project
     * @param readable  keeps the stored documents the writer may read, in their order; the identity for a change the
     *                  server makes itself
     * @param uses      counts the documents that use a target of a kind, hidden and trashed ones included; {@code null}
     *                  for a view that cannot count
     * @throws NullPointerException if an argument but {@code uses} is {@code null}
     */
    GuardDocuments(@NotNull final DocumentRepository documents,
                   @NotNull final ModuleRegistry registry,
                   @NotNull final DocumentMigrator migrator,
                   @NotNull final UUID projectId,
                   @NotNull final UnaryOperator<List<DocumentEntity>> readable,
                   @Nullable final ToIntBiFunction<ReferenceKind, String> uses) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.migrator = Objects.requireNonNull(migrator, "migrator");
        this.projectId = Objects.requireNonNull(projectId, "projectId");
        this.readable = Objects.requireNonNull(readable, "readable");
        this.uses = uses;
    }

    /**
     * Returns the view a guard of one module reads: the same documents, counting uses only of that module's kinds.
     *
     * <p>A view that is no guard view of the server, such as one a test gives, is returned as it is.
     *
     * @param view   the view of the write
     * @param module the module whose guard asks
     * @return the view for that guard
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    static ProjectDocuments askedBy(@NotNull final ProjectDocuments view, @NotNull final ModuleId module) {
        Objects.requireNonNull(module, "module");
        return Objects.requireNonNull(view, "view") instanceof final GuardDocuments guard
                ? new Asked(guard, module) : view;
    }

    /**
     * Returns the documents of one type the writer may read, as stored, ordered by name and then id.
     *
     * @param <T>  the Java type of the content
     * @param type the document type
     * @return the documents; empty for a type of a module that is not active, or a type stored in parts
     * @throws NullPointerException if {@code type} is {@code null}
     */
    @NotNull
    @Unmodifiable
    @Override
    @SuppressWarnings("unchecked")
    public <T> List<ProjectDocument<T>> documents(@NotNull final DocumentType<T> type) {
        Objects.requireNonNull(type, "type");
        final List<ProjectDocument<?>> known = this.read.get(type);
        if (known != null) {
            return (List<ProjectDocument<T>>) (List<?>) known;
        }
        final List<ProjectDocument<T>> fresh = this.readAll(type);
        this.read.put(type, List.copyOf(fresh));
        return fresh;
    }

    /**
     * Counts the documents that use a target, those the writer cannot see and those in the trash included.
     *
     * @param kind   the kind
     * @param target the target
     * @return the count, or empty for a view that cannot count
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Override
    public OptionalInt uses(@NotNull final ReferenceKind kind, @NotNull final String target) {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(target, "target");
        return this.uses == null ? OptionalInt.empty() : OptionalInt.of(this.uses.applyAsInt(kind, target));
    }

    /**
     * Returns a description for logs.
     *
     * @return the project of the view
     */
    @NotNull
    @Override
    public String toString() {
        return "GuardDocuments[" + this.projectId + "]";
    }

    /**
     * Reads the documents of one type.
     *
     * @param <T>  the Java type of the content
     * @param type the document type
     * @return the documents, ordered by name and then id
     */
    @NotNull
    @Unmodifiable
    private <T> List<ProjectDocument<T>> readAll(@NotNull final DocumentType<T> type) {
        final Optional<DocumentDefinition<T>> found = this.definition(type);
        if (found.isEmpty() || found.get().storedInParts()) {
            return List.of();
        }
        final DocumentDefinition<T> definition = found.get();
        final List<ProjectDocument<T>> result = new ArrayList<>();
        for (final DocumentEntity document : this.listed()) {
            if (!document.moduleId().equals(type.module().value()) || !document.typeName().equals(type.name())) {
                continue;
            }
            try {
                result.add(new ProjectDocument<>(type, document.id().toString(), document.name(),
                        this.decode(document, definition)));
            } catch (final RuntimeException exception) {
                LOG.warn("The document {} of type {} in project {} cannot be read for an edit guard and is left out: "
                        + "{}", document.id(), type.id(), this.projectId, exception.getMessage());
            }
        }
        result.sort(Comparator.comparing((ProjectDocument<T> document) -> document.name())
                .thenComparing(ProjectDocument::id));
        return List.copyOf(result);
    }

    /**
     * Tells whether an installed module declares a reference kind.
     *
     * @param module the module
     * @param kind   the kind
     * @return {@code true} if the module's definition lists a kind of that id
     */
    private boolean declares(@NotNull final ModuleId module, @NotNull final ReferenceKind kind) {
        return this.registry.find(module).map(InstalledModule::definition).filter(Objects::nonNull)
                .map(ModuleDefinition::referenceKinds).stream().flatMap(List::stream)
                .anyMatch(declared -> declared.id().equals(kind.id()));
    }

    /**
     * Returns the definition of a type, if its module is active and declares exactly this type.
     *
     * @param <T>  the Java type of the content
     * @param type the document type
     * @return the definition, or empty
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private <T> Optional<DocumentDefinition<T>> definition(@NotNull final DocumentType<T> type) {
        return this.registry.find(type.module())
                .filter(module -> module.state() == InstalledModule.State.ACTIVE)
                .map(InstalledModule::definition).map(ModuleDefinition::documents)
                .flatMap(types -> types.stream().filter(definition -> definition.type().equals(type)).findFirst())
                .map(definition -> (DocumentDefinition<T>) definition);
    }

    /**
     * Decodes a stored document in the current data version.
     *
     * @param <T>        the Java type of the content
     * @param document   the document
     * @param definition its type
     * @return the content
     * @throws IllegalStateException if the document is newer than its module or does not decode
     */
    @NotNull
    private <T> T decode(@NotNull final DocumentEntity document, @NotNull final DocumentDefinition<T> definition) {
        final int current = definition.currentVersion().getVersion();
        if (document.dataVersion() > current) {
            throw new IllegalStateException("The document's data is newer than its module");
        }
        final JsonNode stored = JsonText.read(document.content());
        final JsonNode content = document.dataVersion() < current
                ? this.migrator.migrate(definition, stored, document.dataVersion()) : stored;
        return definition.codec().parse(JsonNodeOps.INSTANCE, content)
                .getOrThrow(message -> new IllegalStateException("The content does not decode: " + message));
    }

    /**
     * Lists the project's stored documents the writer may read, once.
     *
     * @return the documents
     */
    @NotNull
    @Unmodifiable
    private List<DocumentEntity> listed() {
        if (this.listed == null) {
            this.listed = List.copyOf(this.readable.apply(
                    this.documents.findByProjectIdOrderByModuleIdAscTypeNameAscNameAsc(this.projectId)));
        }
        return this.listed;
    }

    /**
     * The view of one module's guard: the documents of the write's view, and counts only of the module's own kinds,
     * so no guard learns how often hidden documents use another module's targets.
     *
     * @param view   the write's view
     * @param module the module whose guard asks
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Asked(@NotNull GuardDocuments view, @NotNull ModuleId module) implements ProjectDocuments {

        /**
         * Returns the documents of one type, as the write's view does.
         *
         * @param <T>  the Java type of the content
         * @param type the document type
         * @return the documents
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @NotNull
        @Unmodifiable
        @Override
        public <T> List<ProjectDocument<T>> documents(@NotNull final DocumentType<T> type) {
            return this.view.documents(type);
        }

        /**
         * Returns one document, as the write's view does.
         *
         * @param <T>      the Java type of the content
         * @param type     the document type
         * @param document the document's id
         * @return the document, or empty
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public <T> Optional<ProjectDocument<T>> find(@NotNull final DocumentType<T> type,
                                                    @NotNull final DocumentRef document) {
            return this.view.find(type, document);
        }

        /**
         * Counts the uses of a target of a kind the module declares.
         *
         * @param kind   the kind
         * @param target the target
         * @return the count, or empty for another module's kind, a kind the module does not declare or a view that
         *         cannot count
         * @throws NullPointerException if an argument is {@code null}
         */
        @NotNull
        @Override
        public OptionalInt uses(@NotNull final ReferenceKind kind, @NotNull final String target) {
            Objects.requireNonNull(target, "target");
            return Objects.requireNonNull(kind, "kind").owner().filter(this.module::equals).isPresent()
                    && this.view.declares(this.module, kind) ? this.view.uses(kind, target) : OptionalInt.empty();
        }

        /**
         * Returns a description for logs.
         *
         * @return the project and the module
         */
        @NotNull
        @Override
        public String toString() {
            return this.view + " for " + this.module;
        }
    }
}
