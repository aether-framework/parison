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

import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.server.common.change.DocumentWritten;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.history.service.ContentJournal;
import de.splatgames.parison.server.content.reference.service.ReferenceIndex;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.workspace.activity.service.ActivityRecorder;
import de.splatgames.parison.server.workspace.activity.service.ChangeKind;
import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import org.jetbrains.annotations.NotNull;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;

/**
 * Reads documents stored whole in their current data version and stores changes the platform makes to them itself.
 *
 * <p>Such a change is bookkeeping that follows from what a person did to another document, not an edit of this one:
 * the type's guard is not asked. Everything else is as for any content change: progress and work are computed again,
 * history and activity name the person whose action caused it, the reference index stays in step, and the version
 * grows, so an open editor sees it. The caller runs the transaction and tells the open editors.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class DocumentRewriter {

    /**
     * Stores documents.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Migrates older content in memory.
     */
    @NotNull
    private final DocumentMigrator migrator;

    /**
     * Computes the progress and work of written content.
     */
    @NotNull
    private final DocumentProgress progress;

    /**
     * Records who changed what.
     */
    @NotNull
    private final ActivityRecorder activity;

    /**
     * Records which properties each change touched.
     */
    @NotNull
    private final ContentJournal journal;

    /**
     * Keeps the index of references in step with what a change writes.
     */
    @NotNull
    private final ReferenceIndex references;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Announces what is written to whoever stores something together with it.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * Creates the component.
     *
     * @param documents  stores documents
     * @param migrator   migrates older content in memory
     * @param progress   computes the progress and work of written content
     * @param activity   records who changed what
     * @param journal    records which properties each change touched
     * @param references keeps the index of references in step with what a change writes
     * @param clock      the source of timestamps
     * @param events     announces what is written
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentRewriter(@NotNull final DocumentRepository documents,
                            @NotNull final DocumentMigrator migrator,
                            @NotNull final DocumentProgress progress,
                            @NotNull final ActivityRecorder activity,
                            @NotNull final ContentJournal journal,
                            @NotNull final ReferenceIndex references,
                            @NotNull final Clock clock,
                            @NotNull final ApplicationEventPublisher events) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.migrator = Objects.requireNonNull(migrator, "migrator");
        this.progress = Objects.requireNonNull(progress, "progress");
        this.activity = Objects.requireNonNull(activity, "activity");
        this.journal = Objects.requireNonNull(journal, "journal");
        this.references = Objects.requireNonNull(references, "references");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Reads stored content in the current data version of its type.
     *
     * @param definition  the type's definition
     * @param content     the stored content
     * @param dataVersion the data version it is stored in
     * @return the content, migrated if it is older
     * @throws IllegalStateException if it is stored by a newer version of the module
     * @throws RuntimeException      if a fix fails
     */
    @NotNull
    public JsonNode current(@NotNull final DocumentDefinition<?> definition,
                            @NotNull final String content,
                            final int dataVersion) {
        final int current = definition.currentVersion().getVersion();
        if (dataVersion > current) {
            throw new IllegalStateException("The content is stored by a newer version of its module");
        }
        final JsonNode stored = JsonText.read(content);
        return dataVersion < current ? this.migrator.migrate(definition, stored, dataVersion) : stored;
    }

    /**
     * Decodes content in the current data version.
     *
     * @param <T>        the content type
     * @param definition the type's definition
     * @param content    the content
     * @return the value
     * @throws IllegalStateException if the codec refuses it
     */
    @NotNull
    public <T> T decode(@NotNull final DocumentDefinition<T> definition, @NotNull final JsonNode content) {
        return definition.codec().parse(JsonNodeOps.INSTANCE, content).getOrThrow(IllegalStateException::new);
    }

    /**
     * Encodes a value in the current data version.
     *
     * @param <T>        the content type
     * @param definition the type's definition
     * @param value      the value
     * @return the content
     * @throws IllegalStateException if the codec refuses it
     */
    @NotNull
    public <T> JsonNode encode(@NotNull final DocumentDefinition<T> definition, @NotNull final T value) {
        return definition.codec().encodeStart(JsonNodeOps.INSTANCE, value).getOrThrow(IllegalStateException::new);
    }

    /**
     * Stores new content of a document.
     *
     * @param document   the document
     * @param definition its type's definition
     * @param before     its content until now, in the current data version
     * @param after      its new content, as the codec writes it
     * @param user       the person whose action caused the change
     */
    public void store(@NotNull final DocumentEntity document,
                      @NotNull final DocumentDefinition<?> definition,
                      @NotNull final JsonNode before,
                      @NotNull final JsonNode after,
                      @NotNull final UserEntity user) {
        final Instant now = this.clock.instant();
        final DocumentProgress.Computed measured = this.progress.compute(definition, after);
        document.replaceContent(definition.currentVersion().getVersion(), JsonText.write(after), measured.progress(),
                measured.work(), now, user.id());
        final DocumentEntity saved = this.documents.saveAndFlush(document);
        this.references.indexWhole(saved, definition, after);
        this.activity.changed(saved, ChangeKind.UPDATED, user, now);
        this.journal.record(saved, before, after, ContentChangeKind.EDIT, user, now);
        this.events.publishEvent(new DocumentWritten(saved.projectId(), saved.id(), saved.moduleId(),
                saved.typeName(), before, user.id()));
    }
}
