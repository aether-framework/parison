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

import de.splatgames.aether.datafixers.api.codec.Codec;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.write.EditSource;
import de.splatgames.parison.module.api.document.write.GuardedEdit;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentSpec;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.server.common.change.DocumentWritten;
import de.splatgames.parison.server.common.json.JsonText;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.rules.service.DocumentKeys;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.history.service.ContentJournal;
import de.splatgames.parison.server.content.reference.service.ReferenceIndex;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.workspace.activity.service.ActivityRecorder;
import de.splatgames.parison.server.workspace.activity.service.ChangeKind;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.databind.JsonNode;

/**
 * Carries a project's languages into the documents whose types work in languages, and tells how each differs.
 *
 * <p>The module decides what a language means for its documents through
 * {@link DocumentSpec#languages(java.util.function.Function,
 * java.util.function.BiFunction)}; this component only calls it, with the checks of
 * {@link DocumentDefinition#adoptLanguages(Object, ProjectLanguages)}, and stores the result like any other content
 * change: the progress and work are computed again, the change history and the content history record the acting
 * user.
 *
 * <p>A document whose module the project has turned off is read only, so it keeps its languages and the difference
 * shows until the module is turned on again.
 *
 * <p>A module that fails is contained per document. Its document stays as it was and the failure is described in a
 * sentence without the module's exception, which the server log has; the other documents are not affected. No access
 * checks happen here: the callers check them.
 *
 * <p>The component is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Component
public class LanguageAdoption {

    /**
     * Logs the failures of modules, which the client sees only as a sentence.
     */
    private static final Logger LOG = LoggerFactory.getLogger(LanguageAdoption.class);

    /**
     * Stores documents.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Tells which modules a project has turned on.
     */
    @NotNull
    private final ProjectService projects;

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
     * Keeps the unique keys of documents.
     */
    @NotNull
    private final DocumentKeys keys;

    /**
     * Creates the component.
     *
     * @param documents stores documents
     * @param registry  the installed modules
     * @param projects  tells which modules a project has turned on
     * @param migrator  migrates older content in memory
     * @param progress  computes the progress and work of written content
     * @param activity  records who changed what
     * @param journal   records which properties each change touched
     * @param references keeps the index of references in step with what a change writes
     * @param clock     the source of timestamps
     * @param keys      keeps the unique keys of documents
     * @param events    announces what is written
     * @throws NullPointerException if an argument is {@code null}
     */
    public LanguageAdoption(@NotNull final DocumentRepository documents,
                             @NotNull final ModuleRegistry registry,
                             @NotNull final ProjectService projects,
                             @NotNull final DocumentMigrator migrator,
                             @NotNull final DocumentProgress progress,
                             @NotNull final ActivityRecorder activity,
                             @NotNull final ContentJournal journal,
                             @NotNull final ReferenceIndex references,
                             @NotNull final Clock clock,
                             @NotNull final DocumentKeys keys,
                             @NotNull final ApplicationEventPublisher events) {
        this.documents = Objects.requireNonNull(documents, "documents");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.migrator = Objects.requireNonNull(migrator, "migrator");
        this.progress = Objects.requireNonNull(progress, "progress");
        this.activity = Objects.requireNonNull(activity, "activity");
        this.journal = Objects.requireNonNull(journal, "journal");
        this.references = Objects.requireNonNull(references, "references");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.events = Objects.requireNonNull(events, "events");
    }

    /**
     * Returns the initial content of a new document, made from the project's languages and with them taken on.
     *
     * @param <T>        the content type
     * @param definition the document type's definition
     * @param languages  the project's languages
     * @return the encoded content; the plain initial content if the type does not work in languages, the project has
     *         none, or the module fails, which is logged
     * @throws IllegalStateException if the module's codec cannot encode its own initial content
     */
    @NotNull
    <T> JsonNode initial(@NotNull final DocumentDefinition<T> definition, @NotNull final ProjectLanguages languages) {
        final T content = definition.newContent(languages);
        if (definition.worksInLanguages() && !languages.isEmpty()) {
            try {
                return encode(definition, definition.adoptLanguages(content, languages));
            } catch (final RuntimeException exception) {
                LOG.warn("The language function of {} failed for a new document; it starts without the project's "
                        + "languages", definition.type().id(), exception);
            }
        }
        return encode(definition, content);
    }

    /**
     * Returns content a module made for a new document with the project's languages taken on, as every new document
     * of a type that works in languages starts with them.
     *
     * <p>A module that makes a document itself, such as a table for the texts another module keeps, cannot know the
     * project's languages; without this the document would work only in the languages the module guessed.
     *
     * @param <T>        the content type
     * @param definition the document type's definition
     * @param content    the content in the type's current data version
     * @param languages  the project's languages
     * @return the content with the languages taken on; {@code content} itself if the type does not work in languages,
     *         the project has none, or the content does not decode or the module fails, which the creation then
     *         reports or the log has
     */
    @NotNull
    <T> JsonNode created(@NotNull final DocumentDefinition<T> definition, @NotNull final JsonNode content,
                         @NotNull final ProjectLanguages languages) {
        if (!definition.worksInLanguages() || languages.isEmpty()) {
            return content;
        }
        try {
            final T decoded = definition.codec().parse(JsonNodeOps.INSTANCE, content)
                    .getOrThrow(IllegalStateException::new);
            return encode(definition, definition.adoptLanguages(decoded, languages));
        } catch (final RuntimeException exception) {
            LOG.warn("The language function of {} failed for a document a module made; it starts with the module's "
                    + "languages", definition.type().id(), exception);
            return content;
        }
    }

    /**
     * Returns the documents of a project whose types work in languages, compared with the project's languages.
     *
     * @param projectId the project
     * @param languages the project's languages
     * @return one state per such document, ordered by module, type and name
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<State> states(@NotNull final UUID projectId, @NotNull final ProjectLanguages languages) {
        return this.states(projectId, languages, folder -> true);
    }

    /**
     * Returns the documents of a project whose types work in languages and that lie in folders a person sees,
     * compared with the project's languages.
     *
     * @param projectId the project
     * @param languages the project's languages
     * @param sees      tells whether the person sees a folder, given its id or {@code null} for the top
     * @return one state per such document, ordered by module, type and name
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<State> states(@NotNull final UUID projectId,
                              @NotNull final ProjectLanguages languages,
                              @NotNull final Predicate<UUID> sees) {
        final List<State> states = new ArrayList<>();
        for (final DocumentEntity document : this.documents.findByProjectIdOrderByModuleIdAscTypeNameAscNameAsc(
                projectId)) {
            if (!sees.test(document.folderId())) {
                continue;
            }
            final Optional<DocumentDefinition<?>> definition = this.definition(document);
            if (definition.isEmpty() || !definition.get().worksInLanguages()) {
                continue;
            }
            states.add(this.state(document, definition.get(), languages));
        }
        return List.copyOf(states);
    }

    /**
     * Carries the project's languages into one document and stores it if it changed.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param languages  the project's languages
     * @param user       the acting user
     * @return what happened
     * @throws ObjectOptimisticLockingFailureException if the document changed at the same time; the caller tries
     *                                                 again
     */
    @NotNull
    @Transactional
    public Adoption adopt(@NotNull final UUID projectId,
                          @NotNull final UUID documentId,
                          @NotNull final ProjectLanguages languages,
                          @NotNull final UserEntity user) {
        final Optional<DocumentEntity> found = this.documents.findById(documentId)
                .filter(document -> document.projectId().equals(projectId));
        if (found.isEmpty()) {
            return Adoption.UNCHANGED;
        }
        final DocumentEntity document = found.get();
        final Optional<DocumentDefinition<?>> definition = this.definition(document);
        if (definition.isEmpty()) {
            return new Adoption(false, "The module " + document.moduleId() + " is not installed, so the document "
                    + "keeps its languages");
        }
        if (!definition.get().worksInLanguages()) {
            return Adoption.UNCHANGED;
        }
        if (!this.projects.uses(projectId, document.moduleId())) {
            return new Adoption(false, "The module " + document.moduleId() + " is turned off in this project, so the "
                    + "document keeps its languages until the module is turned on again");
        }
        return this.adopt(document, definition.get(), languages, user);
    }

    /**
     * Carries the languages into a document of a known type.
     *
     * @param <T>        the content type
     * @param document   the document
     * @param definition its type's definition
     * @param languages  the project's languages
     * @param user       the acting user
     * @return what happened
     */
    @NotNull
    private <T> Adoption adopt(@NotNull final DocumentEntity document,
                               @NotNull final DocumentDefinition<T> definition,
                               @NotNull final ProjectLanguages languages,
                               @NotNull final UserEntity user) {
        final int current = definition.currentVersion().getVersion();
        if (document.dataVersion() > current) {
            return new Adoption(false, "The document is stored by a newer version of its module, so it keeps its "
                    + "languages; update the module");
        }
        final JsonNode stored = JsonText.read(document.content());
        final JsonNode before;
        final JsonNode after;
        try {
            before = document.dataVersion() < current
                    ? this.migrator.migrate(definition, stored, document.dataVersion()) : stored;
            final Codec<T> codec = definition.codec();
            final T content = codec.parse(JsonNodeOps.INSTANCE, before).getOrThrow(IllegalStateException::new);
            final T adopted = definition.adoptLanguages(content, languages);
            final String refusal = definition.guard().map(guard -> guard.refusal(new GuardedEdit<>(
                    DocumentRef.of(document.id().toString()), content, adopted, EditSource.direct(),
                    new GuardDocuments(this.documents, this.registry, this.migrator, document.projectId(),
                            all -> all)))).orElse(null);
            if (refusal != null) {
                LOG.warn("Document {} of {} refused the project's languages: {}", document.id(),
                        definition.type().id(), refusal);
                return new Adoption(false, refusal);
            }
            after = codec.encodeStart(JsonNodeOps.INSTANCE, adopted).getOrThrow(IllegalStateException::new);
        } catch (final RuntimeException exception) {
            LOG.warn("Taking the project's languages into document {} of {} failed", document.id(),
                    definition.type().id(), exception);
            return new Adoption(false, "The module could not add the project's languages to this document; it "
                    + "keeps its languages");
        }
        if (after.equals(before) && document.dataVersion() == current) {
            return Adoption.UNCHANGED;
        }
        try {
            this.keys.claim(document, definition, () -> after, user);
        } catch (final ApiException taken) {
            // A key another document holds: the document keeps its languages, as for any refusal of the module.
            LOG.info("Document {} of {} keeps its languages: {}", document.id(), definition.type().id(),
                    taken.getMessage());
            return new Adoption(false, Objects.requireNonNullElse(taken.getMessage(), "A key of the document with "
                    + "the project's languages is held by another document; it keeps its languages"));
        }
        final Instant now = this.clock.instant();
        final DocumentProgress.Computed measured = this.progress.compute(definition, after);
        document.replaceContent(current, JsonText.write(after), measured.progress(), measured.work(), now,
                user.id());
        final DocumentEntity saved = this.documents.saveAndFlush(document);
        this.references.indexWhole(saved, definition, after);
        this.activity.changed(saved, ChangeKind.UPDATED, user, now);
        this.journal.record(saved, before, after, ContentChangeKind.EDIT, user, now);
        this.events.publishEvent(new DocumentWritten(saved.projectId(), saved.id(), saved.moduleId(),
                saved.typeName(), before, user.id()));
        return new Adoption(true, null);
    }

    /**
     * Compares one document's languages with the project's.
     *
     * @param <T>        the content type
     * @param document   the document
     * @param definition its type's definition
     * @param languages  the project's languages
     * @return the state; with a problem and no languages if the content cannot be read
     */
    @NotNull
    private <T> State state(@NotNull final DocumentEntity document,
                            @NotNull final DocumentDefinition<T> definition,
                            @NotNull final ProjectLanguages languages) {
        final int current = definition.currentVersion().getVersion();
        if (document.dataVersion() > current) {
            return State.unreadable(document, "The document is stored by a newer version of its module");
        }
        try {
            final JsonNode stored = JsonText.read(document.content());
            final JsonNode content = document.dataVersion() < current
                    ? this.migrator.migrate(definition, stored, document.dataVersion()) : stored;
            final T value = definition.codec().parse(JsonNodeOps.INSTANCE, content)
                    .getOrThrow(IllegalStateException::new);
            final List<String> own = definition.languagesOf(value);
            return new State(document.id(), document.moduleId(), document.typeName(), document.name(), own,
                    languages.missingFrom(own), languages.extraIn(own), null);
        } catch (final RuntimeException exception) {
            LOG.warn("Reading the languages of document {} of {} failed", document.id(), definition.type().id(),
                    exception);
            return State.unreadable(document, "The module could not read the languages of this document");
        }
    }

    /**
     * Returns the definition of a document's type, if its module is installed.
     *
     * @param document the document
     * @return the definition, or empty if the module or the type is not installed
     */
    @NotNull
    private Optional<DocumentDefinition<?>> definition(@NotNull final DocumentEntity document) {
        if (!ModuleId.isValid(document.moduleId())) {
            return Optional.empty();
        }
        return this.registry.find(ModuleId.of(document.moduleId()))
                .flatMap(module -> Objects.requireNonNull(module.definition()).documents().stream()
                        .filter(type -> type.type().name().equals(document.typeName())).findFirst());
    }

    /**
     * Encodes content with the type's codec.
     *
     * @param <T>        the content type
     * @param definition the type's definition
     * @param content    the content
     * @return the encoded content
     * @throws IllegalStateException if the codec cannot encode it
     */
    @NotNull
    private static <T> JsonNode encode(@NotNull final DocumentDefinition<T> definition, @NotNull final T content) {
        return definition.codec().encodeStart(JsonNodeOps.INSTANCE, content).getOrThrow(
                message -> new IllegalStateException("The module cannot encode the initial content of "
                        + definition.type().id() + ": " + message));
    }

    /**
     * What happened when the project's languages were carried into one document.
     *
     * @param changed whether the document was changed and stored
     * @param problem why it was left as it was, or {@code null} if nothing went wrong
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record Adoption(boolean changed, @Nullable String problem) {

        /**
         * A document that needed no change.
         */
        static final Adoption UNCHANGED = new Adoption(false, null);
    }

    /**
     * A document whose type works in languages, compared with the project's languages.
     *
     * @param id        the document id
     * @param module    the module id
     * @param type      the document type name
     * @param name      the document name
     * @param languages the languages the document works in, or {@code null} if they cannot be read
     * @param missing   the project's languages the document lacks
     * @param extra     the document's languages the project does not have
     * @param problem   why the languages cannot be read, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record State(@NotNull UUID id,
                        @NotNull String module,
                        @NotNull String type,
                        @NotNull String name,
                        @Nullable List<String> languages,
                        @NotNull List<String> missing,
                        @NotNull List<String> extra,
                        @Nullable String problem) {

        /**
         * Returns the state of a document whose languages cannot be read.
         *
         * @param document the document
         * @param problem  why
         * @return the state
         */
        @NotNull
        static State unreadable(@NotNull final DocumentEntity document, @NotNull final String problem) {
            return new State(document.id(), document.moduleId(), document.typeName(), document.name(), null,
                    List.of(), List.of(), problem);
        }
    }
}
