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
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.service.DocumentMigrator;
import de.splatgames.parison.server.content.document.service.parts.PartedStorage;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Reads the stored content of documents as the project, not as a person: for the checks of modules and for the element
 * lists of reference kinds, which both look at what is stored, whoever may see it.
 *
 * <p>A document that cannot be read - its module is gone, its data is newer than the module, its migration or its
 * decoding fails, or it is too large to handle whole - reads as having no content. Nothing here is shown to a person;
 * the callers decide what of it anyone sees.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class ProjectContent {

    /**
     * Where failures to read are reported.
     */
    @NotNull
    private static final Logger LOG = LoggerFactory.getLogger(ProjectContent.class);

    /**
     * Finds the documents.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Brings stored content to the current data version.
     */
    @NotNull
    private final DocumentMigrator migrator;

    /**
     * Assembles documents stored in parts.
     */
    @NotNull
    private final PartedStorage parted;

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Runs each read in a read-only transaction of its own.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Creates the reader.
     *
     * @param documents    finds the documents
     * @param migrator     brings stored content to the current data version
     * @param parted       assembles documents stored in parts
     * @param registry     the installed modules
     * @param transactions the transaction manager
     * @throws NullPointerException if an argument is {@code null}
     */
    public ProjectContent(@NotNull final DocumentRepository documents,
                          @NotNull final DocumentMigrator migrator,
                          @NotNull final PartedStorage parted,
                          @NotNull final ModuleRegistry registry,
                          @NotNull final PlatformTransactionManager transactions) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.migrator = Objects.requireNonNull(migrator, "migrator");
        this.parted = Objects.requireNonNull(parted, "parted");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.transactions.setReadOnly(true);
    }

    /**
     * Returns the definition of a document type of an active module.
     *
     * @param moduleId the module id text
     * @param typeName the type's name
     * @return the definition, or empty if no active module defines the type
     */
    @NotNull
    public Optional<DocumentDefinition<?>> definition(@NotNull final String moduleId, @NotNull final String typeName) {
        if (!ModuleId.isValid(moduleId)) {
            return Optional.empty();
        }
        return this.registry.find(ModuleId.of(moduleId))
                .filter(module -> module.state() == InstalledModule.State.ACTIVE)
                .map(InstalledModule::definition).map(ModuleDefinition::documents)
                .flatMap(types -> types.stream().filter(type -> type.type().name().equals(typeName)).findFirst());
    }

    /**
     * Reads a document's content, decoded into its Java type.
     *
     * @param <T>        the Java type of the content
     * @param projectId  the project
     * @param documentId the document
     * @param type       the document's type
     * @return the content and the version it was read at, or empty if the document is not there or cannot be read
     */
    @NotNull
    public <T> Optional<Read<T>> read(@NotNull final UUID projectId,
                                      @NotNull final UUID documentId,
                                      @NotNull final DocumentType<T> type) {
        final Optional<DocumentDefinition<?>> found = this.definition(type.module().value(), type.name());
        if (found.isEmpty() || !found.get().type().equals(type)) {
            return Optional.empty();
        }
        @SuppressWarnings("unchecked")
        final DocumentDefinition<T> definition = (DocumentDefinition<T>) found.get();
        try {
            return Objects.requireNonNull(this.transactions.execute(status -> this.documents
                    .findByIdAndProjectId(documentId, projectId)
                    .filter(document -> document.moduleId().equals(type.module().value())
                            && document.typeName().equals(type.name()))
                    .map(document -> new Read<>(document.version(), document.name(), this.decode(document,
                            definition)))));
        } catch (final RuntimeException failure) {
            LOG.debug("The document {} of project {} could not be read for its checks", documentId, projectId,
                    failure);
            return Optional.empty();
        }
    }

    /**
     * Decodes a document's stored content.
     *
     * @param <T>        the Java type of the content
     * @param document   the document
     * @param definition its type's definition
     * @return the content
     * @throws IllegalStateException if the data is newer than the module or does not decode
     */
    @NotNull
    private <T> T decode(@NotNull final DocumentEntity document, @NotNull final DocumentDefinition<T> definition) {
        final int current = definition.currentVersion().getVersion();
        if (document.dataVersion() > current) {
            throw new IllegalStateException("The document's data is newer than its module");
        }
        final JsonNode stored = JsonText.read(document.content());
        final JsonNode content;
        if (definition.storedInParts()) {
            final JsonNode head = document.dataVersion() < current
                    ? this.migrator.migrateHead(definition, stored, document.dataVersion()) : stored;
            content = this.parted.assemble(document, definition, head);
        } else {
            content = document.dataVersion() < current
                    ? this.migrator.migrate(definition, stored, document.dataVersion()) : stored;
        }
        return definition.codec().parse(JsonNodeOps.INSTANCE, content)
                .getOrThrow(message -> new IllegalStateException("The content does not decode: " + message));
    }

    /**
     * A document's content as read.
     *
     * @param <T>     the Java type of the content
     * @param version the document's version when it was read
     * @param name    the document's name
     * @param content the content
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Read<T>(long version, @NotNull String name, @NotNull T content) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code name} or {@code content} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public Read {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(content, "content");
        }
    }
}
