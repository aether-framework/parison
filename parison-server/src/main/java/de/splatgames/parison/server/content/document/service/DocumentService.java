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
import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentPath;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.module.api.parts.DocumentParts;
import de.splatgames.parison.module.api.parts.PartKey;
import de.splatgames.parison.module.api.parts.PartKind;
import de.splatgames.parison.module.api.parts.object.ObjectSet;
import de.splatgames.parison.module.api.payload.ContributedPayload;
import de.splatgames.parison.module.api.reference.DocumentRef;
import de.splatgames.parison.module.api.reference.ReferenceKind;
import de.splatgames.parison.server.common.change.DocumentStored;
import de.splatgames.parison.server.common.change.DocumentWritten;
import de.splatgames.parison.server.common.change.DocumentsChanged;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.names.EntryNames;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.Names;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.document.guard.DocumentChange;
import de.splatgames.parison.server.content.document.guard.DocumentChanges;
import de.splatgames.parison.server.content.document.guard.DocumentGuard;
import de.splatgames.parison.server.content.document.guard.EditSources;
import de.splatgames.parison.server.content.document.guard.TrashSight;
import de.splatgames.parison.server.content.document.persistence.DocumentEntity;
import de.splatgames.parison.server.content.document.persistence.DocumentRepository;
import de.splatgames.parison.server.content.document.persistence.KnownDocuments;
import de.splatgames.parison.server.content.document.persistence.PartRow;
import de.splatgames.parison.server.content.document.persistence.PartState;
import de.splatgames.parison.server.content.document.rules.service.DocumentKeys;
import de.splatgames.parison.server.content.document.service.parts.LivePartsEdit;
import de.splatgames.parison.server.content.document.service.parts.ObjectNameIndex;
import de.splatgames.parison.server.content.document.service.parts.ObjectSearch;
import de.splatgames.parison.server.content.document.service.parts.PartedDocument;
import de.splatgames.parison.server.content.document.service.parts.PartedStorage;
import de.splatgames.parison.server.content.document.service.parts.SearchBudget;
import de.splatgames.parison.server.content.folder.dto.FolderViews;
import de.splatgames.parison.server.content.folder.service.FolderLens;
import de.splatgames.parison.server.content.folder.service.FolderService;
import de.splatgames.parison.server.content.history.service.ContentChangeKind;
import de.splatgames.parison.server.content.history.service.ContentJournal;
import de.splatgames.parison.server.content.history.service.HistoryProperties;
import de.splatgames.parison.server.content.reference.dto.ReferenceViews;
import de.splatgames.parison.server.content.reference.service.ReferenceIndex;
import de.splatgames.parison.server.content.reference.service.ReferenceRebuild;
import de.splatgames.parison.server.content.reference.service.RemapLosses;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.workspace.activity.service.ActivityRecorder;
import de.splatgames.parison.server.workspace.activity.service.ChangeKind;
import de.splatgames.parison.server.workspace.project.permission.Action;
import de.splatgames.parison.server.workspace.project.permission.DocumentPlace;
import de.splatgames.parison.server.workspace.project.permission.EffectiveAccess;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.service.ProjectLanguageStore;
import de.splatgames.parison.server.workspace.project.service.ProjectRole;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.LockModeType;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntBiFunction;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.jetbrains.annotations.Unmodifiable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Creates, reads, changes and deletes the documents of projects.
 *
 * <h2>Access</h2>
 * Reading needs the project role {@code VIEWER}, every change {@code EDITOR}; see {@link ProjectService}.
 *
 * <h2>Rules</h2>
 * <ul>
 *   <li>A document belongs to a document type of a module the project uses; its name follows {@link Names} and is
 *       unique per project, module and type.</li>
 *   <li>New documents start with the content the module declares as initial content, with the project's languages
 *       taken on if the type works in languages; see {@link LanguageAdoption}.</li>
 *   <li>Content is always checked by the module: it must decode with the document type's codec, which applies the
 *       module's rules. It is stored in the codec's canonical encoding, so equal content is stored identically.</li>
 *   <li>Reading a document stored in an older data version migrates it with the module's fixes and stores the result
 *       at once. When several requests read such a document at the same time, one of them stores the migration and
 *       the others read again and return what it stored, so every reader gets the document; see
 *       {@link #read(UUID, UUID, UserEntity)}. A document of a newer data version than the installed module is
 *       refused, because an older module cannot know its data.</li>
 *   <li>A change names the version it was based on and fails with {@code 409} if the document changed since.</li>
 *   <li>New content names the data version it is in, which must be the installed module's current one; content of
 *       an older data version is first brought forward with {@link #migrate}, which stores nothing.</li>
 *   <li>A document whose module is no longer installed cannot be read or changed, but can be listed and deleted.</li>
 *   <li>A document whose module the project has turned off stays in the project: it can be listed, read, renamed and
 *       deleted, but its content cannot be changed until the module is turned on again, so no data is written that
 *       the project's module set does not stand behind.</li>
 *   <li>Every {@code 409} of a read, a content change or a migration carries a {@link ProblemType}:
 *       {@link ProblemType#VERSION_CONFLICT} for an outdated version, {@link ProblemType#DATA_VERSION} for a document
 *       or content in another data version than the module's, {@link ProblemType#MIGRATION_FAILED} when the module's
 *       fixes fail, and {@link ProblemType#MODULE_MISSING} when the module is not installed or not loaded. A failing
 *       fix is described to the client without the module's exception, which may carry internals of the module or
 *       of the content; the server log has it.</li>
 *   <li>Content that is JSON {@code null} counts as missing.</li>
 *   <li>Every creation, import, content change, rename and deletion records the acting user on the document and in
 *       the change history; see {@link ActivityRecorder}. Migrating stored content when it is read is no change by
 *       anyone and records nothing.</li>
 *   <li>Writing content also stores the progress and the open work the module reports for it; see
 *       {@link DocumentProgress}.</li>
 *   <li>Every content change and import records, in the same transaction, one row per leaf property it changed in
 *       the content history, with the acting user; see {@link ContentJournal}. Creating a document with its type's
 *       initial content and migrating stored content when it is read record nothing there.</li>
 * </ul>
 *
 * <p>Every public method runs in its own transaction; {@link #read(UUID, UUID, UserEntity)} runs each of its
 * attempts in one. The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class DocumentService {

    /**
     * Reads and writes the stored JSON text.
     */
    private static final JsonMapper MAPPER = JsonMapper.builder().build();

    /**
     * Logs the failures of module fixes, which the client sees only as a sentence.
     */
    private static final Logger LOG = LoggerFactory.getLogger(DocumentService.class);

    /**
     * How far a time to restore may lie ahead of the server's clock and still count as now.
     *
     * <p>A time to restore comes from the server itself, out of the history or a document's last change, or from a
     * person's device. Time synchronization may step the server's clock back between giving a time out and getting it
     * back, across a restart as well, and a device's clock may run ahead of the server's; either makes a time meant
     * as a moment of the past look a little ahead. Such a time restores what the history kept at or before it, which
     * is the newest state; only a time further ahead is refused.
     */
    private static final Duration RESTORE_CLOCK_SKEW = Duration.ofMinutes(1);

    /**
     * When a person may try again a write whose guard asked for a count while the start-up job of the reference index
     * had not finished the project.
     */
    private static final Duration RETRY_DURING_REBUILD = Duration.ofSeconds(5);

    /**
     * The text every stored payload contains, the key of {@link ContributedPayload#TYPE_FIELD}: a document whose stored
     * JSON lacks it holds no payload, and a read of it in the current data version needs no decoding.
     */
    private static final String PAYLOAD_MARK = "\"" + ContributedPayload.TYPE_FIELD + "\"";

    /**
     * The stored form of no progress and of no work.
     */
    @NotNull
    private static final String NO_MEASURES = "[]";

    /**
     * The id a document held once is judged under before it is created; no rule names it, so only the module, the
     * type and the folder decide.
     */
    @NotNull
    private static final UUID NOT_YET_CREATED = new UUID(0L, 0L);

    /**
     * Stores documents.
     */
    @NotNull
    private final DocumentRepository documents;

    /**
     * Checks projects and the modules they use.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Migrates older content.
     */
    @NotNull
    private final DocumentMigrator migrator;

    /**
     * Migrates the payloads other modules keep in a document.
     */
    @NotNull
    private final PayloadMigrator payloads;

    /**
     * Computes the progress and the open work of written content.
     */
    @NotNull
    private final DocumentProgress progress;

    /**
     * Records who changed what.
     */
    @NotNull
    private final ActivityRecorder activity;

    /**
     * Records which properties of the content each save changed.
     */
    @NotNull
    private final ContentJournal journal;

    /**
     * Starts new documents with the project's languages.
     */
    @NotNull
    private final LanguageAdoption languages;

    /**
     * Reads the project's languages.
     */
    @NotNull
    private final ProjectLanguageStore projectLanguages;

    /**
     * The source of timestamps.
     */
    @NotNull
    private final Clock clock;

    /**
     * Runs a read that is called outside a transaction in a read-only transaction of its own.
     */
    @NotNull
    private final TransactionTemplate readOnly;

    /**
     * Runs a search that has to index its document first in a writing transaction of its own.
     */
    @NotNull
    private final TransactionTemplate writing;

    /**
     * Keeps and searches the name index of the objects of documents stored in parts.
     */
    @NotNull
    private final ObjectNameIndex names;

    /**
     * Bounds the object searches of each person.
     */
    @NotNull
    private final SearchBudget searches;

    /**
     * Places documents in the folder tree and decides who sees and changes them.
     */
    @NotNull
    private final FolderService folders;

    /**
     * Asks, for every read and write of a document, what the actor's access allows, down to the module's scopes.
     */
    @NotNull
    private final DocumentGuard guard;

    /**
     * Judges who reads what is left of documents that are no longer in their project.
     */
    @NotNull
    private final TrashSight trash;

    /**
     * Keeps the parts of documents stored in parts.
     */
    @NotNull
    private final PartedStorage parted;

    /**
     * How long the history keeps states, the earliest time a restore may go back to.
     */
    @NotNull
    private final HistoryProperties history;

    /**
     * Refreshes a document under a row lock for saves of parts.
     */
    @NotNull
    private final EntityManager entities;

    /**
     * Keeps the index of references in step with what documents store.
     */
    @NotNull
    private final ReferenceIndex references;

    /**
     * Tells the live channel about documents changed outside it.
     */
    @NotNull
    private final ApplicationEventPublisher events;

    /**
     * Enforces the rules a document type declares: one per project, and unique keys.
     */
    @NotNull
    private final DocumentKeys keys;

    /**
     * Tells which layers have to stay because documents refer to their objects.
     */
    @NotNull
    private final LayerUses layerUses;

    /**
     * Tells which document ids were ever used.
     */
    @NotNull
    private final KnownDocuments known;

    /**
     * Tells which projects the start-up job of the reference index has not finished, whose counts of uses may miss
     * documents.
     */
    @NotNull
    private final ReferenceRebuild rebuild;

    /**
     * Creates the service.
     *
     * @param documents    stores documents
     * @param projects     checks projects and their modules
     * @param registry     the installed modules
     * @param migrator     migrates older content
     * @param payloads     migrates the payloads other modules keep in a document
     * @param progress     computes the progress and the open work of written content
     * @param activity     records who changed what
     * @param journal      records which properties of the content each save changed
     * @param languages    starts new documents with the project's languages
     * @param projectLanguages reads the project's languages
     * @param clock        the source of timestamps
     * @param transactions the transaction manager, for reads called outside a transaction
     * @param folders      places documents in the folder tree and decides who sees and changes them
     * @param parted       keeps the parts of documents stored in parts
     * @param history      how long the history keeps states
     * @param entities     refreshes a document under a row lock for saves of parts
     * @param references   keeps the index of references in step with what documents store
     * @param events       tells the live channel about documents changed outside it
     * @param names        keeps and searches the name index of the objects of documents stored in parts
     * @param searches     bounds the object searches of each person
     * @param guard        asks what the actor's access allows for every read and write of a document
     * @param trash        judges who reads what is left of documents that are no longer in their project
     * @param keys         enforces the rules a document type declares: one per project, and unique keys
     * @param layerUses    tells which layers have to stay because documents refer to their objects
     * @param known        tells which document ids were ever used
     * @param rebuild      tells which projects the start-up job of the reference index has not finished
     * @throws NullPointerException if an argument is {@code null}
     */
    public DocumentService(@NotNull final DocumentRepository documents,
                           @NotNull final ProjectService projects,
                           @NotNull final ModuleRegistry registry,
                           @NotNull final DocumentMigrator migrator,
                           @NotNull final PayloadMigrator payloads,
                           @NotNull final DocumentProgress progress,
                           @NotNull final ActivityRecorder activity,
                           @NotNull final ContentJournal journal,
                           @NotNull final LanguageAdoption languages,
                           @NotNull final ProjectLanguageStore projectLanguages,
                           @NotNull final Clock clock,
                           @NotNull final PlatformTransactionManager transactions,
                           @NotNull final FolderService folders,
                           @NotNull final PartedStorage parted,
                           @NotNull final HistoryProperties history,
                           @NotNull final EntityManager entities,
                           @NotNull final ReferenceIndex references,
                           @NotNull final ApplicationEventPublisher events,
                           @NotNull final ObjectNameIndex names,
                           @NotNull final SearchBudget searches,
                           @NotNull final DocumentGuard guard,
                           @NotNull final TrashSight trash,
                           @NotNull final DocumentKeys keys,
                           @NotNull final LayerUses layerUses,
                           @NotNull final KnownDocuments known,
                           @NotNull final ReferenceRebuild rebuild) {
        this.rebuild = Objects.requireNonNull(rebuild, "rebuild");
        this.known = Objects.requireNonNull(known, "known");
        this.layerUses = Objects.requireNonNull(layerUses, "layerUses");
        this.keys = Objects.requireNonNull(keys, "keys");
        this.guard = Objects.requireNonNull(guard, "guard");
        this.trash = Objects.requireNonNull(trash, "trash");
        this.names = Objects.requireNonNull(names, "names");
        this.searches = Objects.requireNonNull(searches, "searches");
        this.events = Objects.requireNonNull(events, "events");
        this.entities = Objects.requireNonNull(entities, "entities");
        this.references = Objects.requireNonNull(references, "references");
        this.folders = Objects.requireNonNull(folders, "folders");
        this.parted = Objects.requireNonNull(parted, "parted");
        this.history = Objects.requireNonNull(history, "history");
        this.languages = Objects.requireNonNull(languages, "languages");
        this.projectLanguages = Objects.requireNonNull(projectLanguages, "projectLanguages");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.migrator = Objects.requireNonNull(migrator, "migrator");
        this.payloads = Objects.requireNonNull(payloads, "payloads");
        this.progress = Objects.requireNonNull(progress, "progress");
        this.activity = Objects.requireNonNull(activity, "activity");
        this.journal = Objects.requireNonNull(journal, "journal");
        this.clock = Objects.requireNonNull(clock, "clock");
        this.readOnly = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.readOnly.setReadOnly(true);
        this.writing = new TransactionTemplate(transactions);
    }

    /**
     * Returns the documents of a project, without their content.
     *
     * <p>A document type a project holds once ({@link DocumentDefinition#onePerProject()}) is created on the first
     * list of a project that uses its module and has none of it, neither in the project nor in the trash: with its
     * type's initial content, at the top of the tree, named after the type, and attributed to the person whose list
     * created it. That happens only when the list is called outside a transaction, in a transaction of its own, so a
     * caller that holds locks of the project never waits on itself; such a caller lists what is there.
     *
     * @param projectId the project
     * @param user      the acting user
     * @return the documents the user sees, ordered by module, type and name; a document in a folder hidden from
     *         the user is left out
     * @throws ApiException with status 404 if the project does not exist or the user is no member
     */
    @NotNull
    public List<DocumentEntity> list(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            this.readOnly.executeWithoutResult(status -> this.access(projectId, user, ProjectRole.VIEWER));
            this.createOnes(projectId, user);
        }
        return Objects.requireNonNull(this.readOnly.execute(status -> {
            final EffectiveAccess access = this.access(projectId, user, ProjectRole.VIEWER);
            return this.measuredOnce(this.guard.readable(access, access.folders().filterDocuments(
                    this.documents.findByProjectIdOrderByModuleIdAscTypeNameAscNameAsc(projectId),
                    DocumentEntity::folderId, DocumentEntity::id), DocumentGuard::place), user);
        }));
    }

    /**
     * Gives documents the progress and work of the rows a reader sees.
     *
     * <p>A document whose rows follow other documents' visibility stores the progress and work of all its rows. For a
     * reader who does not see every row, it is measured again over the rows the reader sees and handed out detached,
     * so nothing is stored; other documents are returned as they are. Use it before describing documents to a reader
     * that were not read through this service.
     *
     * @param documents documents the reader may read
     * @param user      the reader
     * @return the documents, in the same order
     */
    @NotNull
    @Unmodifiable
    public List<DocumentEntity> measuredFor(@NotNull final List<DocumentEntity> documents,
                                            @NotNull final UserEntity user) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            return this.measuredOnce(documents, user);
        }
        return Objects.requireNonNull(this.readOnly.execute(status -> this.measuredOnce(documents, user)));
    }

    /**
     * Gives documents the progress and work of the rows a reader sees, in the current transaction.
     *
     * @param documents documents the reader may read
     * @param user      the reader
     * @return the documents, in the same order
     */
    @NotNull
    @Unmodifiable
    private List<DocumentEntity> measuredOnce(@NotNull final List<DocumentEntity> documents,
                                              @NotNull final UserEntity user) {
        final List<DocumentEntity> measured = new ArrayList<>(documents.size());
        for (final DocumentEntity document : documents) {
            measured.add(this.measuredFor(document, user));
        }
        return List.copyOf(measured);
    }

    /**
     * Gives one document the progress and work of the rows a reader sees.
     *
     * @param document a document the reader may read
     * @param user     the reader
     * @return the document, detached with its measures replaced if the reader does not see every row
     */
    @NotNull
    private DocumentEntity measuredFor(@NotNull final DocumentEntity document, @NotNull final UserEntity user) {
        final DocumentDefinition<?> definition;
        try {
            definition = this.definition(document.moduleId(), document.typeName());
        } catch (final ApiException missing) {
            return document;
        }
        if (definition.rowVisibility().isEmpty() || definition.storedInParts()
                || (!definition.reportsProgress() && !definition.reportsWork())
                || document.dataVersion() > definition.currentVersion().getVersion()) {
            return document;
        }
        final JsonNode stored = read(document.content());
        final JsonNode current;
        try {
            current = (document.dataVersion() < definition.currentVersion().getVersion()
                    || document.content().contains(PAYLOAD_MARK))
                    ? this.currentContent(document.projectId(), document, definition, stored) : stored;
        } catch (final ApiException failed) {
            // Content that cannot be brought up to date cannot be measured for the reader; it shows no counts.
            return this.measured(document, NO_MEASURES, NO_MEASURES);
        }
        return this.measured(document, definition, current,
                this.shown(document.projectId(), user, definition, current));
    }

    /**
     * Gives a document the progress and work of the content a reader is shown, if that is not all of it.
     *
     * @param document   the document
     * @param definition its type's definition
     * @param current    its whole content in the current data version
     * @param shown      the content the reader is shown
     * @return the document, detached with its measures replaced if {@code shown} differs from {@code current}
     */
    @NotNull
    private DocumentEntity measured(@NotNull final DocumentEntity document,
                                    @NotNull final DocumentDefinition<?> definition,
                                    @NotNull final JsonNode current,
                                    @NotNull final JsonNode shown) {
        if (shown.equals(current) || (!definition.reportsProgress() && !definition.reportsWork())) {
            return document;
        }
        final DocumentProgress.Computed computed = this.progress.compute(definition, shown);
        return this.measured(document, computed.progress(), computed.work());
    }

    /**
     * Detaches a document and replaces its measures, so the change is never stored.
     *
     * @param document the document
     * @param progress the progress to show, in its stored form
     * @param work     the work to show, in its stored form
     * @return the document
     */
    @NotNull
    private DocumentEntity measured(@NotNull final DocumentEntity document,
                                    @NotNull final String progress,
                                    @NotNull final String work) {
        this.entities.detach(document);
        document.migrateContent(document.dataVersion(), document.content(), progress, work, document.updatedAt());
        return document;
    }

    /**
     * Creates the missing documents of the types a project holds once, each in a transaction of its own.
     *
     * <p>A creation that loses a race against another list, or that the module refuses, is logged and left out; the
     * next list tries again.
     *
     * @param projectId the project
     * @param user      the person whose list creates them
     */
    private void createOnes(@NotNull final UUID projectId, @NotNull final UserEntity user) {
        for (final InstalledModule module : this.registry.active()) {
            final ModuleDefinition loaded = module.definition();
            if (loaded == null) {
                continue;
            }
            final String moduleId = loaded.id().value();
            for (final DocumentDefinition<?> definition : loaded.documents()) {
                if (!definition.onePerProject()
                        || this.keys.one(projectId, moduleId, definition.type().name()).isPresent()
                        || !this.projects.uses(projectId, moduleId)) {
                    continue;
                }
                try {
                    this.writing.executeWithoutResult(status -> this.createOne(projectId, definition, null, user));
                } catch (final ApiException | DataIntegrityViolationException refused) {
                    LOG.warn("The one {} of project {} was not created: {}", definition.type().id(), projectId,
                            refused.getMessage());
                }
            }
        }
    }

    /**
     * Returns the documents that turning modules on would create: the one document of every type the modules hold
     * once and the project has neither in its tree nor in its trash, with the name and the folder each would get.
     *
     * <p>{@link #createOnesOf(UUID, List, UUID, UserEntity)} with the same arguments, in the same state of the
     * project, creates exactly these documents, in this order. The modules need not be on yet; a module id that is
     * not installed and active contributes nothing.
     *
     * @param projectId the project
     * @param moduleIds the modules, in the order they are turned on
     * @param folderId  the folder the documents go into, or {@code null} for the top of the project
     * @param user      the acting user, at least {@code EDITOR} and allowed to change the folder
     * @return the documents in module order, then in the order each module declares its types
     * @throws ApiException with status 403/404 per the project and folder access rules and the module rules of the
     *                      types, 422 if a document would break the path limits
     */
    @NotNull
    @Unmodifiable
    @Transactional(readOnly = true)
    public List<PlannedOne> plannedOnes(@NotNull final UUID projectId,
                                        @NotNull final List<String> moduleIds,
                                        @Nullable final UUID folderId,
                                        @NotNull final UserEntity user) {
        final EffectiveAccess access = this.access(projectId, user, ProjectRole.EDITOR);
        access.folders().requireChange(folderId);
        final ProjectEntity project = this.projects.require(projectId, user, ProjectRole.EDITOR);
        final List<PlannedOne> planned = new ArrayList<>();
        final Set<String> taken = new HashSet<>();
        final List<DocumentDefinition<?>> missing = this.missingOnes(projectId, moduleIds);
        this.requireMayAddOnes(projectId, access, missing, folderId);
        for (final DocumentDefinition<?> definition : missing) {
            final String name = this.freeName(projectId, folderId, oneName(definition), taken);
            taken.add(EntryNames.key(name));
            this.requireOneWithinLimits(project, access.folders(), folderId, name);
            planned.add(new PlannedOne(definition.type().module().value(), definition.type().name(), name,
                    folderId));
        }
        return List.copyOf(planned);
    }

    /**
     * Creates the documents {@link #plannedOnes(UUID, List, UUID, UserEntity)} announces, in the current
     * transaction, which must already hold the modules turned on.
     *
     * <p>The project is locked for a change of its tree first, so a list that creates the documents of a type held
     * once waits and then finds them; the call runs inside the caller's transaction, so nothing of a refused call
     * stays.
     *
     * @param projectId the project
     * @param moduleIds the modules, in the order they were turned on
     * @param folderId  the folder the documents go into, or {@code null} for the top of the project
     * @param user      the acting user, at least {@code EDITOR} and allowed to change the folder
     * @return the created documents, in the order of {@link #plannedOnes(UUID, List, UUID, UserEntity)}
     * @throws ApiException with status 403/404 per the project and folder access rules and the module rules of the
     *                      types, 422 if a document would break the path limits
     */
    @NotNull
    @Unmodifiable
    @Transactional
    public List<DocumentEntity> createOnesOf(@NotNull final UUID projectId,
                                             @NotNull final List<String> moduleIds,
                                             @Nullable final UUID folderId,
                                             @NotNull final UserEntity user) {
        final EffectiveAccess access = this.access(projectId, user, ProjectRole.EDITOR);
        final ProjectEntity project = this.folders.lock(projectId);
        access.folders().requireChange(folderId);
        final List<DocumentEntity> created = new ArrayList<>();
        final List<DocumentDefinition<?>> missing = this.missingOnes(projectId, moduleIds);
        this.requireMayAddOnes(projectId, access, missing, folderId);
        for (final DocumentDefinition<?> definition : missing) {
            final DocumentEntity document = this.createOne(projectId, definition, folderId, user);
            if (document != null) {
                this.requireOneWithinLimits(project, access.folders(), folderId, document.name());
                created.add(document);
            }
        }
        return List.copyOf(created);
    }

    /**
     * Returns the types held once of the given modules that the project has neither in its tree nor in its trash.
     *
     * @param projectId the project
     * @param moduleIds the modules, in order
     * @return the types in module order, then in declaration order
     */
    @NotNull
    private List<DocumentDefinition<?>> missingOnes(@NotNull final UUID projectId,
                                                    @NotNull final List<String> moduleIds) {
        final List<DocumentDefinition<?>> missing = new ArrayList<>();
        for (final String moduleId : new LinkedHashSet<>(moduleIds)) {
            if (!ModuleId.isValid(moduleId)) {
                continue;
            }
            final ModuleDefinition loaded = this.registry.find(ModuleId.of(moduleId))
                    .map(InstalledModule::definition).orElse(null);
            if (loaded == null) {
                continue;
            }
            for (final DocumentDefinition<?> definition : loaded.documents()) {
                if (definition.onePerProject()
                        && this.keys.one(projectId, moduleId, definition.type().name()).isEmpty()) {
                    missing.add(definition);
                }
            }
        }
        return missing;
    }

    /**
     * Checks that the acting person may add a document of each type, in the folder the documents go into, before
     * any is named or created, so a module rule that only lets them read a module refuses the whole call.
     *
     * @param projectId   the project
     * @param access      the acting person's access
     * @param definitions the types about to be created
     * @param folderId    the folder, or {@code null} for the top
     * @throws ApiException with status 403 if the person may not add one of them
     */
    private void requireMayAddOnes(@NotNull final UUID projectId,
                                   @NotNull final EffectiveAccess access,
                                   @NotNull final List<DocumentDefinition<?>> definitions,
                                   @Nullable final UUID folderId) {
        for (final DocumentDefinition<?> definition : definitions) {
            final DocumentPlace place = DocumentGuard.place(projectId, NOT_YET_CREATED,
                    definition.type().module().value(), definition.type().name(), folderId);
            if (!this.guard.allows(access, place, Action.ADD)) {
                throw DocumentGuard.refusal(access, place, Action.ADD);
            }
        }
    }

    /**
     * Checks that a document held once keeps the project's path limits in its folder.
     *
     * @param project  the project
     * @param lens     the acting person's lens
     * @param folderId the folder, or {@code null} for the top
     * @param name     the document's name
     * @throws ApiException with status 422 if the path breaks a limit
     */
    private void requireOneWithinLimits(@NotNull final ProjectEntity project,
                                        @NotNull final FolderLens lens,
                                        @Nullable final UUID folderId,
                                        @NotNull final String name) {
        final List<String> names = new ArrayList<>(lens.names(folderId));
        names.add(name);
        this.folders.requireWithinLimits(project, names, false, "The document");
    }

    /**
     * Returns the name a document held once starts with: its type name with a capital first letter and spaces for
     * underscores and hyphens, such as {@code World} for the type {@code world}.
     *
     * @param definition the type
     * @return the name
     */
    @NotNull
    private static String oneName(@NotNull final DocumentDefinition<?> definition) {
        return DocumentKeys.humanized(definition.type().name());
    }

    /**
     * Returns a name that no folder, document or kept file of a folder has, nor one of the names already given out,
     * with a number added where needed.
     *
     * @param projectId the project
     * @param folderId  the folder, or {@code null} for the top of the project
     * @param name      the name wanted
     * @param taken     the keys of names given out already and not yet stored
     * @return {@code name}, or {@code name} with the smallest free number from 2 on
     */
    @NotNull
    private String freeName(@NotNull final UUID projectId,
                            @Nullable final UUID folderId,
                            @NotNull final String name,
                            @NotNull final Set<String> taken) {
        String candidate = name;
        int number = 2;
        while (taken.contains(EntryNames.key(candidate)) || !this.folders.isFree(projectId, folderId, candidate)) {
            candidate = EntryNames.numbered(name, number);
            number++;
        }
        return candidate;
    }

    /**
     * Creates the one document of a type in a project, unless the project has it by now.
     *
     * @param projectId  the project
     * @param definition the type, one per project
     * @param folderId   the folder it goes into, or {@code null} for the top of the project
     * @param user       the person whose list or change creates it
     * @return the created document, or {@code null} if the project has one by now
     */
    @Nullable
    private DocumentEntity createOne(@NotNull final UUID projectId,
                                     @NotNull final DocumentDefinition<?> definition,
                                     @Nullable final UUID folderId,
                                     @NotNull final UserEntity user) {
        final String moduleId = definition.type().module().value();
        final String typeName = definition.type().name();
        this.folders.lock(projectId);
        if (this.keys.one(projectId, moduleId, typeName).isPresent()) {
            return null;
        }
        final String name = this.freeName(projectId, folderId, oneName(definition), Set.of());
        final JsonNode initial = this.languages.initial(definition, this.projectLanguages.read(projectId).languages());
        final DocumentProgress.Computed measured = this.progress.compute(definition, initial);
        final Instant now = this.clock.instant();
        final int current = definition.currentVersion().getVersion();
        final DocumentEntity created = this.documents.saveAndFlush(new DocumentEntity(
                UUID.fromString(OrderedIds.next(this.clock)), projectId, moduleId, typeName, name, current,
                write(definition.storedInParts() ? PartedStorage.headOf(initial) : initial), measured.progress(),
                measured.work(), now, user.id()).placedIn(folderId));
        if (definition.storedInParts()) {
            this.parted.create(created, current, initial, null, user, now);
        } else {
            this.keys.claim(created, definition, () -> initial, user);
            this.references.indexWhole(created, definition, initial);
            this.stored(created, null, user.id());
        }
        this.activity.changed(created, ChangeKind.CREATED, user, now);
        return created;
    }

    /**
     * Creates a document with the initial content of its type.
     *
     * @param projectId the project
     * @param moduleId  the module id text, or {@code null} if the request has none
     * @param typeName  the document type name, or {@code null} if the request has none
     * @param name      the document name, or {@code null} if the request has none
     * @param user      the acting user, at least {@code EDITOR}
     * @return the new document, at the top of the project
     * @throws ApiException with status 403/404 per the project access rules, 409 if the name is taken, 422 if the
     *                      module is not used by the project, the type does not exist, or a value is missing or
     *                      invalid
     */
    @NotNull
    @Transactional
    public DocumentEntity create(@NotNull final UUID projectId,
                                 @Nullable final String moduleId,
                                 @Nullable final String typeName,
                                 @Nullable final String name,
                                 @NotNull final UserEntity user) {
        return this.create(projectId, moduleId, typeName, name, null, user);
    }

    /**
     * Creates a document with the initial content of its type in a folder.
     *
     * @param projectId the project
     * @param moduleId  the module id text, or {@code null} if the request has none
     * @param typeName  the document type name, or {@code null} if the request has none
     * @param name      the document name, or {@code null} if the request has none
     * @param folderId  the folder, or {@code null} for the top of the project
     * @param user      the acting user, at least {@code EDITOR} and allowed to change the folder
     * @return the new document
     * @throws ApiException with status 403/404 per the project and folder access rules, 409 if the name is taken in
     *                      the folder, 422 if the module is not used by the project, the type does not exist, a value
     *                      is missing or invalid, or the document would break the path limits
     */
    @NotNull
    @Transactional
    public DocumentEntity create(@NotNull final UUID projectId,
                                 @Nullable final String moduleId,
                                 @Nullable final String typeName,
                                 @Nullable final String name,
                                 @Nullable final UUID folderId,
                                 @NotNull final UserEntity user) {
        final EffectiveAccess access = this.access(projectId, user, ProjectRole.EDITOR);
        if (moduleId == null || typeName == null) {
            throw ApiException.invalid("The module and the document type are required");
        }
        final String checked = EntryNames.require("document name", name);
        this.requireUsed(projectId, moduleId);
        final DocumentDefinition<?> definition = this.definition(moduleId, typeName);
        final ProjectEntity project = this.folders.lock(projectId);
        final FolderLens lens = access.folders();
        if (access.agent() == null) {
            lens.requireChange(folderId);
        }
        final UUID id = UUID.fromString(OrderedIds.next(this.clock));
        final DocumentPlace place = DocumentGuard.place(projectId, id, moduleId, typeName, folderId);
        if (!this.guard.allows(access, place, Action.ADD)) {
            throw DocumentGuard.refusal(access, place, Action.ADD);
        }
        this.folders.requireFree(lens, folderId, checked, null);
        final List<String> names = new ArrayList<>(lens.names(folderId));
        names.add(checked);
        this.folders.requireWithinLimits(project, names, false, "The document");
        final JsonNode initial = this.languages.initial(definition, this.projectLanguages.read(projectId).languages());
        final DocumentProgress.Computed measured = this.progress.compute(definition, initial);
        final Instant now = this.clock.instant();
        final int current = definition.currentVersion().getVersion();
        final DocumentEntity created = this.documents.saveAndFlush(new DocumentEntity(id, projectId, moduleId,
                typeName, checked, current,
                write(definition.storedInParts() ? PartedStorage.headOf(initial) : initial), measured.progress(),
                measured.work(), now, user.id()).placedIn(folderId));
        if (definition.storedInParts()) {
            this.parted.create(created, current, initial, null, user, now);
        } else {
            this.keys.claim(created, definition, () -> initial, user);
            this.references.indexWhole(created, definition, initial);
            this.stored(created, null, user.id());
        }
        this.activity.changed(created, ChangeKind.CREATED, user, now);
        return created;
    }

    /**
     * Returns the content a new document of a type starts with in a project, exactly as
     * {@link #create(UUID, String, String, String, UUID, UserEntity)} would store it: the type's initial content
     * with the project's languages taken on.
     *
     * <p>Agents read it to learn the shape of a type before they create a document of it, and the generic creation
     * tool starts from it when the agent gives no content.
     *
     * @param projectId the project
     * @param moduleId  the module id text
     * @param typeName  the document type name
     * @return the content, in the type's current data version
     * @throws ApiException with status 422 if the project does not use the module or the type does not exist
     */
    @NotNull
    @Transactional(readOnly = true)
    public JsonNode initialContent(@NotNull final UUID projectId, @NotNull final String moduleId,
                                   @NotNull final String typeName) {
        this.requireUsed(projectId, moduleId);
        return this.languages.initial(this.definition(moduleId, typeName),
                this.projectLanguages.read(projectId).languages());
    }

    /**
     * Refuses a module the project does not use, as a creation refuses it.
     *
     * @param projectId the project
     * @param moduleId  the module id text
     * @throws ApiException with status 422 if the project does not use the module
     */
    @Transactional(readOnly = true)
    public void requireUsed(@NotNull final UUID projectId, @NotNull final String moduleId) {
        if (!this.projects.uses(projectId, moduleId)) {
            throw ApiException.invalid("The project does not use the module " + moduleId + "; enable it first");
        }
    }

    /**
     * Returns content a module made for a new document of its type with the project's languages taken on.
     *
     * <p>Documents made from their type's initial content start in the project's languages; a module that makes the
     * content itself, through a tool or an action, gets the same through this before
     * {@link #createWithContent(UUID, UUID, UUID, String, String, String, int, JsonNode, UserEntity)}.
     *
     * @param projectId the project
     * @param moduleId  the module id text
     * @param typeName  the document type name
     * @param content   the content, in the type's current data version
     * @return the content with the project's languages, or {@code content} if the type does not work in languages
     * @throws ApiException with status 422 if the type does not exist
     */
    @NotNull
    @Transactional(readOnly = true)
    public JsonNode inProjectLanguages(@NotNull final UUID projectId, @NotNull final String moduleId,
                                       @NotNull final String typeName, @NotNull final JsonNode content) {
        return this.languages.created(this.definition(moduleId, typeName), content,
                this.projectLanguages.read(projectId).languages());
    }

    /**
     * Creates a document with given content, for imports: older content is migrated, and the module checks it.
     *
     * <p>The module must be installed but need not be turned on in the project: an archive keeps the documents of
     * modules its project had turned off, and they arrive the same way, read only until the module is turned on.
     *
     * @param projectId   the project
     * @param moduleId    the module id text
     * @param typeName    the document type name
     * @param name        the document name
     * @param dataVersion the data version of {@code content}
     * @param content     the content
     * @param user        the acting user, at least {@code EDITOR}
     * @return the new document, stored in the current data version
     * @throws ApiException with status 403/404 per the project access rules, 409 if the name is taken, 422 if the
     *                      type does not exist, the content is newer than the installed module, the migration fails
     *                      or the module rejects the content
     */
    @NotNull
    @Transactional
    public DocumentEntity createWithContent(@NotNull final UUID projectId,
                                            @NotNull final String moduleId,
                                            @NotNull final String typeName,
                                            @NotNull final String name,
                                            final int dataVersion,
                                            @NotNull final JsonNode content,
                                            @NotNull final UserEntity user) {
        return this.createWithContent(projectId, null, null, moduleId, typeName, name, dataVersion, content, user);
    }

    /**
     * Creates a document with given content in a folder, for imports: older content is migrated, and the module
     * checks it.
     *
     * <p>As {@link #createWithContent(UUID, String, String, String, int, JsonNode, UserEntity)}, with the id and the
     * place chosen by the caller. A name taken in the folder gets the smallest free number from 2 on. The caller
     * makes sure the id is free and the folder belongs to the project; the folder is not checked for access, since
     * an import creates the project and its folders itself. The type's edit guard judges the content as a change
     * from the type's initial content, made by the current edit source: a creation brings nothing the guard would
     * refuse in a write.
     *
     * @param projectId   the project
     * @param id          the id the document gets, or {@code null} for a new one
     * @param folderId    the folder of the project to put it in, or {@code null} for the top
     * @param moduleId    the module id text
     * @param typeName    the document type name
     * @param name        the document name
     * @param dataVersion the data version of {@code content}
     * @param content     the content
     * @param user        the acting user, at least {@code EDITOR}
     * @return the new document, stored in the current data version
     * @throws ApiException with status 403/404 per the project access rules, 409 {@link ProblemType#EDIT_REFUSED}
     *                      if the type's guard refuses the content, 422 if the type does not exist, the content is
     *                      newer than the installed module, the migration fails or the module rejects the content
     */
    @NotNull
    @Transactional
    public DocumentEntity createWithContent(@NotNull final UUID projectId,
                                            @Nullable final UUID id,
                                            @Nullable final UUID folderId,
                                            @NotNull final String moduleId,
                                            @NotNull final String typeName,
                                            @NotNull final String name,
                                            final int dataVersion,
                                            @NotNull final JsonNode content,
                                            @NotNull final UserEntity user) {
        return this.createWithContent(projectId, id, folderId, moduleId, typeName, name, dataVersion, content,
                Map.of(), lost -> { }, user);
    }

    /**
     * Creates a document under an id its sender chose, at most once.
     *
     * <p>As {@link #createWithContent(UUID, UUID, UUID, String, String, String, int, JsonNode, UserEntity)}, with the
     * content in the type's current data version and its texts in the project's languages. Nothing happens when the
     * server has ever known a document of that id, see {@link KnownDocuments}; the caller does not learn which it
     * was, since the document may be one the user must not see. The check runs under the project's folder lock, so of
     * two requests at the same moment the second one finds the document of the first.
     *
     * @param projectId the project
     * @param id        the id the document gets
     * @param folderId  the folder of the project to put it in, or {@code null} for the top
     * @param moduleId  the module id text
     * @param typeName  the document type name
     * @param name      the document name
     * @param content   the content in the type's current data version
     * @param user      the acting user, at least {@code EDITOR}
     * @throws ApiException as {@link #createWithContent(UUID, UUID, UUID, String, String, String, int, JsonNode,
     *                      UserEntity)}; a user who may not add the document is refused whether or not it is known
     */
    @Transactional
    public void createOnce(@NotNull final UUID projectId,
                           @NotNull final UUID id,
                           @Nullable final UUID folderId,
                           @NotNull final String moduleId,
                           @NotNull final String typeName,
                           @NotNull final String name,
                           @NotNull final JsonNode content,
                           @NotNull final UserEntity user) {
        final EffectiveAccess access = this.access(projectId, user, ProjectRole.EDITOR);
        final DocumentPlace place = DocumentGuard.place(projectId, id, moduleId, typeName, folderId);
        if (!this.guard.allows(access, place, Action.ADD)) {
            throw DocumentGuard.refusal(access, place, Action.ADD);
        }
        this.folders.lock(projectId);
        if (this.known.contains(id)) {
            return;
        }
        this.createWithContent(projectId, id, folderId, moduleId, typeName, name,
                this.definition(moduleId, typeName).currentVersion().getVersion(),
                this.inProjectLanguages(projectId, moduleId, typeName, content), user);
    }

    /**
     * Creates a document with given content in a folder, for imports, pointing its file references at the files the
     * import created.
     *
     * <p>As {@link #createWithContent(UUID, UUID, UUID, String, String, String, int, JsonNode, UserEntity)}; after the
     * content is migrated, every file reference to a file named in {@code fileIds} is changed to that file's new id,
     * since files an import brings get new ids. Such a reference that pinned a revision follows the new file from then
     * on, since the imported file holds only the revision the archive carried; {@code losses} is told so.
     *
     * @param projectId   the project
     * @param id          the id the document gets, or {@code null} for a new one
     * @param folderId    the folder of the project to put it in, or {@code null} for the top
     * @param moduleId    the module id text
     * @param typeName    the document type name
     * @param name        the document name
     * @param dataVersion the data version of {@code content}
     * @param content     the content
     * @param fileIds     the new id of each file the import created, by the id it had in the archive
     * @param losses      called once if a pin was lost or the document still names ids of the archive
     * @param user        the acting user, at least {@code EDITOR}
     * @return the new document, stored in the current data version
     * @throws ApiException as {@link #createWithContent(UUID, UUID, UUID, String, String, String, int, JsonNode,
     *                      UserEntity)}
     */
    @NotNull
    @Transactional
    public DocumentEntity createWithContent(@NotNull final UUID projectId,
                                            @Nullable final UUID id,
                                            @Nullable final UUID folderId,
                                            @NotNull final String moduleId,
                                            @NotNull final String typeName,
                                            @NotNull final String name,
                                            final int dataVersion,
                                            @NotNull final JsonNode content,
                                            @NotNull final Map<UUID, UUID> fileIds,
                                            @NotNull final Consumer<RemapLosses> losses,
                                            @NotNull final UserEntity user) {
        return this.created(projectId, id, folderId, moduleId, typeName, name, dataVersion, content, fileIds,
                Map.of(), Map.of(), losses, false, user);
    }

    /**
     * Creates a document with given content in a folder, for archive imports, pointing its file references at the
     * files the import created and its pins at the revisions those files hold.
     *
     * <p>As {@link #createWithContent(UUID, UUID, UUID, String, String, String, int, JsonNode, Map, Consumer,
     * UserEntity)}; a reference that pinned a revision the imported file holds keeps its pin, with the revision's new
     * number, and only a pin on a revision the import did not bring is dropped and reported to {@code losses}. Every
     * {@link DocumentRef} to a document of the import is pointed at the id
     * the import gave that document. The content is restored as the archive holds it: in the project the import made,
     * with the importer as its owner, the type's guard is not asked, since what the archive's modules made, such as
     * rows only a module makes, belongs there. Anyone else, an agent included, is judged by the guard as for a
     * creation.
     *
     * @param projectId   the project
     * @param id          the id the document gets, or {@code null} for a new one
     * @param folderId    the folder of the project to put it in, or {@code null} for the top
     * @param moduleId    the module id text
     * @param typeName    the document type name
     * @param name        the document name
     * @param dataVersion the data version of {@code content}
     * @param content     the content
     * @param fileIds     the new id of each file the import created, by the id it had in the archive
     * @param revisions   the new number of each revision the imported files hold, by archive file id and number
     * @param documentIds the new id of each document the import creates, by the id it had in the archive
     * @param losses      called once if a pin was lost or the document still names ids of the archive
     * @param user        the acting user, at least {@code EDITOR}
     * @return the new document, stored in the current data version
     * @throws ApiException as {@link #createWithContent(UUID, UUID, UUID, String, String, String, int, JsonNode,
     *                      UserEntity)}
     */
    @NotNull
    @Transactional
    public DocumentEntity createWithContent(@NotNull final UUID projectId,
                                            @Nullable final UUID id,
                                            @Nullable final UUID folderId,
                                            @NotNull final String moduleId,
                                            @NotNull final String typeName,
                                            @NotNull final String name,
                                            final int dataVersion,
                                            @NotNull final JsonNode content,
                                            @NotNull final Map<UUID, UUID> fileIds,
                                            @NotNull final Map<UUID, Map<Integer, Integer>> revisions,
                                            @NotNull final Map<String, String> documentIds,
                                            @NotNull final Consumer<RemapLosses> losses,
                                            @NotNull final UserEntity user) {
        return this.created(projectId, id, folderId, moduleId, typeName, name, dataVersion, content, fileIds,
                revisions, documentIds, losses, true, user);
    }

    /**
     * Creates a document with given content: the work of every {@code createWithContent} overload.
     *
     * <p>A restore puts back the content an archive holds into the project its import made, where the importer is
     * the owner and the archive's documents are all there is: what the archive's modules made, such as rows owned by
     * other documents of the archive, is restored as it was, without asking the type's guard. Every other creation,
     * and a restore by anyone but the project's owner in person, is judged by the guard as a change from the type's
     * initial content.
     *
     * @param projectId   the project
     * @param id          the id the document gets, or {@code null} for a new one
     * @param folderId    the folder of the project to put it in, or {@code null} for the top
     * @param moduleId    the module id text
     * @param typeName    the document type name
     * @param name        the document name
     * @param dataVersion the data version of {@code content}
     * @param content     the content
     * @param fileIds     the new id of each file the import created, by the id it had in the archive
     * @param revisions   the new number of each revision the imported files hold, by archive file id and number
     * @param documentIds the new id of each document the import creates, by the id it had in the archive
     * @param losses      called once if a pin was lost or the document still names ids of the archive
     * @param restore     whether the content is restored from an archive into the project its import made
     * @param user        the acting user, at least {@code EDITOR}
     * @return the new document, stored in the current data version
     * @throws ApiException as {@link #createWithContent(UUID, UUID, UUID, String, String, String, int, JsonNode,
     *                      UserEntity)}
     */
    @NotNull
    private DocumentEntity created(@NotNull final UUID projectId,
                                   @Nullable final UUID id,
                                   @Nullable final UUID folderId,
                                   @NotNull final String moduleId,
                                   @NotNull final String typeName,
                                   @NotNull final String name,
                                   final int dataVersion,
                                   @NotNull final JsonNode content,
                                   @NotNull final Map<UUID, UUID> fileIds,
                                   @NotNull final Map<UUID, Map<Integer, Integer>> revisions,
                                   @NotNull final Map<String, String> documentIds,
                                   @NotNull final Consumer<RemapLosses> losses,
                                   final boolean restore,
                                   @NotNull final UserEntity user) {
        final EffectiveAccess access = this.access(projectId, user, ProjectRole.EDITOR);
        final String given = EntryNames.require("document name", name);
        final DocumentDefinition<?> definition = this.definition(moduleId, typeName);
        final UUID createdId = id != null ? id : UUID.fromString(OrderedIds.next(this.clock));
        final DocumentPlace place = DocumentGuard.place(projectId, createdId, moduleId, typeName, folderId);
        if (!this.guard.allows(access, place, Action.ADD)) {
            throw DocumentGuard.refusal(access, place, Action.ADD);
        }
        this.folders.lock(projectId);
        final String checked = this.freeIn(projectId, folderId, given);
        final int current = definition.currentVersion().getVersion();
        if (dataVersion > current) {
            throw ApiException.invalid("The document \"" + checked + "\" has data version " + dataVersion + ", but the "
                    + "installed module " + moduleId + " knows versions up to " + current);
        }
        final JsonNode migrated;
        try {
            migrated = dataVersion < current ? this.migrator.migrate(definition, content, dataVersion) : content;
        } catch (final RuntimeException exception) {
            LOG.warn("Migrating the imported document \"{}\" from data version {} failed in the module {}", checked,
                    dataVersion, moduleId, exception);
            throw ApiException.invalid("Migrating the document \"" + checked + "\" from data version " + dataVersion
                    + " failed in the module " + moduleId + "; the server log has the details");
        }
        final JsonNode checkedContent = this.canonicalIn(projectId, definition, migrated, "the imported document \""
                + checked + "\"").getOrThrow(message -> ApiException.invalid("The document \"" + checked
                + "\" is not a valid " + definition.type().id() + ": " + message));
        // The paths of references are places in the canonical encoding, so the ids are changed there.
        final JsonNode canonical = this.references.remapFiles(definition, checkedContent, fileIds, revisions,
                documentIds, losses);
        final boolean restored = restore && access.agent() == null
                && access.role().filter(role -> role == ProjectRole.OWNER).isPresent();
        if (!restored) {
            // A creation is a write from the type's initial content: it brings nothing the guard refuses in a write,
            // such as rows only the module itself makes.
            final String refusal = DocumentWriteRules.creationRefusal(definition, DocumentRef.of(createdId.toString()),
                    canonical, EditSources.current(createdId.toString()), this.guardDocuments(projectId, access));
            if (refusal != null) {
                throw ApiException.conflict(ProblemType.EDIT_REFUSED, refusal);
            }
        }
        // A new document's content is a change of every value it holds, judged like any other write.
        if (definition.storedInParts()) {
            final List<DocumentChange> changes = new ArrayList<>(DocumentChanges.head(null,
                    PartedStorage.headOf(canonical)));
            changes.addAll(DocumentChanges.parts(Map.<String, JsonNode>of(), PartedStorage.partsOf(canonical),
                    JsonNode::equals));
            this.guard.check(access, place, changes);
        } else {
            this.guard.check(access, place, DocumentChanges.whole(null, canonical));
        }
        final DocumentProgress.Computed measured = this.progress.compute(definition, canonical);
        final Instant now = this.clock.instant();
        final DocumentEntity created = this.documents.saveAndFlush(new DocumentEntity(createdId, projectId, moduleId,
                typeName, checked, current,
                write(definition.storedInParts() ? PartedStorage.headOf(canonical) : canonical), measured.progress(),
                measured.work(), now, user.id()).placedIn(folderId));
        this.activity.changed(created, ChangeKind.IMPORTED, user, now);
        if (definition.storedInParts()) {
            this.parted.create(created, current, canonical, ContentChangeKind.IMPORT, user, now);
        } else {
            this.keys.claim(created, definition, () -> canonical, user);
            final Set<UUID> missing = this.references.indexWhole(created, definition, canonical);
            // An import may bring a document whose archetype is gone; nobody is told to repair a file first.
            if (!restore && definition.lettingGo().isPresent() && !missing.isEmpty()) {
                this.folders.requireNotDeleted(projectId, missing);
            }
            this.journal.record(created, null, canonical, ContentChangeKind.IMPORT, user, now);
            this.stored(created, null, user.id());
        }
        return created;
    }

    /**
     * Reads a document, migrated for the answer to the module's current data version and, for the payloads other
     * modules keep in it, to their contributors' current versions; a read never writes.
     *
     * <p>A document stored in an older data version, or holding a payload that an enabled contributor migrates
     * ({@link PayloadMigrator}), is answered migrated, with the current data version, while its row stays as it is: a
     * viewer's read, an export or a service never changes a document, never raises its version and never races a save.
     * The migration is stored by the next save of the document, which checks the version it read.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the acting user
     * @return the document with its content in the current data version; when the content was migrated for the answer,
     *         {@link DocumentContent#migrated()} says so and the document is a detached copy that is never stored
     * @throws ApiException with status 404 if the project or document does not exist or the user is no member, 409
     *                      {@link ProblemType#MODULE_MISSING} if the module is not installed,
     *                      {@link ProblemType#DATA_VERSION} if the document is newer than the module, or
     *                      {@link ProblemType#MIGRATION_FAILED} if the migration fails
     */
    @NotNull
    public DocumentContent read(@NotNull final UUID projectId,
                                @NotNull final UUID documentId,
                                @NotNull final UserEntity user) {
        return this.read(projectId, documentId, user, false);
    }

    /**
     * Reads a document as {@link #read(UUID, UUID, UserEntity)} does, or, for a document stored in parts and when
     * asked to, its head alone.
     *
     * <p>A head-only read loads and migrates the head and no part, so it costs the same for a map of thirty megabytes
     * as for an empty one, and it is never refused as too large; its content is {@code {"head": ..., "parts": {}}} and
     * {@link DocumentContent#headOnly()} says the parts were left out. A document whose type is not stored in parts is
     * read whole either way.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the acting user
     * @param headOnly   whether a document stored in parts is read with its head alone
     * @return the document with its content in the current data version
     * @throws ApiException as {@link #read(UUID, UUID, UserEntity)} does
     */
    @NotNull
    public DocumentContent read(@NotNull final UUID projectId,
                                @NotNull final UUID documentId,
                                @NotNull final UserEntity user,
                                final boolean headOnly) {
        return this.read(projectId, documentId, user, headOnly, true);
    }

    /**
     * Reads a document as {@link #read(UUID, UUID, UserEntity, boolean)} does, with every row of it: the rows a type
     * hides from {@code user} are kept. It is for judging the stored content on the server's side, such as whether a
     * suggestion still fits what the document holds, and its answer never reaches {@code user}.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the acting user, who must be allowed to read the document
     * @param headOnly   whether a document stored in parts is read with its head alone
     * @return the document with all its content in the current data version
     * @throws ApiException as {@link #read(UUID, UUID, UserEntity)} does
     */
    @NotNull
    public DocumentContent readAllRows(@NotNull final UUID projectId,
                                       @NotNull final UUID documentId,
                                       @NotNull final UserEntity user,
                                       final boolean headOnly) {
        return this.read(projectId, documentId, user, headOnly, false);
    }

    /**
     * Reads a document in a read-only transaction unless one is running.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the acting user
     * @param headOnly   whether a document stored in parts is read with its head alone
     * @param shown      whether the rows hidden from {@code user} are left out
     * @return the document with its content in the current data version
     */
    @NotNull
    private DocumentContent read(@NotNull final UUID projectId,
                                 @NotNull final UUID documentId,
                                 @NotNull final UserEntity user,
                                 final boolean headOnly,
                                 final boolean shown) {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            return this.readOnce(projectId, documentId, user, headOnly, shown);
        }
        return Objects.requireNonNull(this.readOnly.execute(status -> this.readOnce(projectId, documentId, user,
                headOnly, shown)));
    }

    /**
     * Reads a document once in the current transaction, migrating it for the answer only.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the acting user
     * @param headOnly   whether a document stored in parts is read with its head alone
     * @param shown      whether the rows hidden from {@code user} are left out
     * @return the document with its content in the current data version
     * @throws ApiException as {@link #read(UUID, UUID, UserEntity)} does
     */
    @NotNull
    private DocumentContent readOnce(@NotNull final UUID projectId,
                                     @NotNull final UUID documentId,
                                     @NotNull final UserEntity user,
                                     final boolean headOnly,
                                     final boolean shown) {
        final DocumentEntity document = this.find(projectId, documentId, user, Action.READ);
        final DocumentDefinition<?> definition = this.installedDefinition(document);
        final int current = definition.currentVersion().getVersion();
        if (document.dataVersion() > current) {
            throw ApiException.conflict(ProblemType.DATA_VERSION, "The document has data version "
                    + document.dataVersion() + ", but the installed module " + document.moduleId() + " knows versions "
                    + "up to " + current + "; install a newer version of the module");
        }
        if (definition.storedInParts() && headOnly) {
            final JsonNode head = this.currentHead(document, definition);
            if (document.dataVersion() < current) {
                // The answer names the data version its head is in; the row stays as it is, as for a whole read.
                this.entities.detach(document);
                document.migrateContent(current, write(head), document.progress(), document.work(),
                        document.updatedAt());
                return new DocumentContent(document, PartedStorage.headForm(head), true, true);
            }
            return new DocumentContent(document, PartedStorage.headForm(head), false, true);
        }
        if (definition.storedInParts()) {
            return new DocumentContent(document, this.parted.assemble(document, definition,
                    this.currentHead(document, definition)));
        }
        final JsonNode stored = read(document.content());
        final boolean older = document.dataVersion() < current;
        if (!older && !document.content().contains(PAYLOAD_MARK)) {
            return this.shownContent(projectId, user, definition, document, stored, shown);
        }
        final JsonNode canonical = this.currentContent(projectId, document, definition, stored);
        if (!older && canonical.equals(stored)) {
            return this.shownContent(projectId, user, definition, document, stored, shown);
        }
        // The answer is the migration; the row is not changed, so the entity leaves the persistence context first.
        this.entities.detach(document);
        final DocumentProgress.Computed measured = this.progress.compute(definition, canonical);
        document.migrateContent(current, write(canonical), measured.progress(), measured.work(), document.updatedAt());
        if (!shown) {
            return new DocumentContent(document, canonical, true);
        }
        final JsonNode seen = this.shown(projectId, user, definition, canonical);
        return new DocumentContent(this.measured(document, definition, canonical, seen), seen, true);
    }

    /**
     * Answers a read of a whole document in the current data version, with the rows and the measures the reader
     * sees if asked to.
     *
     * @param projectId  the project
     * @param user       the reader
     * @param definition the document type's definition
     * @param document   the document
     * @param content    its whole content
     * @param shown      whether to leave out the rows the reader does not see
     * @return the answer
     */
    @NotNull
    private DocumentContent shownContent(@NotNull final UUID projectId,
                                         @NotNull final UserEntity user,
                                         @NotNull final DocumentDefinition<?> definition,
                                         @NotNull final DocumentEntity document,
                                         @NotNull final JsonNode content,
                                         final boolean shown) {
        if (!shown) {
            return new DocumentContent(document, content);
        }
        final JsonNode seen = this.shown(projectId, user, definition, content);
        return new DocumentContent(this.measured(document, definition, content, seen), seen);
    }

    /**
     * Returns which places of a document belong to rows the reader does not see, for whatever shows the document's
     * values outside its content, such as its history.
     *
     * <p>A place is hidden when the document's type lets its rows follow other documents' visibility and the row at
     * the place, in the stored content, follows a document the reader may not read. Types that hide nothing, and
     * parted documents, hide no place.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the reader
     * @return whether a place is hidden from the reader
     * @throws ApiException with status 403/404 per the project access rules, or 404 if the document does not exist
     */
    @NotNull
    @Transactional(readOnly = true)
    public Predicate<DocumentPath> hiddenPlaces(@NotNull final UUID projectId,
                                                @NotNull final UUID documentId,
                                                @NotNull final UserEntity user) {
        final Guarded guarded = this.guarded(projectId, documentId, user, Action.READ);
        final DocumentEntity document = guarded.document();
        final DocumentDefinition<?> definition = this.installedDefinition(document);
        if (definition.rowVisibility().isEmpty() || definition.storedInParts()
                || document.dataVersion() > definition.currentVersion().getVersion()) {
            return place -> false;
        }
        final JsonNode stored = read(document.content());
        final JsonNode current = document.dataVersion() < definition.currentVersion().getVersion()
                ? this.currentContent(projectId, document, definition, stored) : stored;
        return new DocumentWriteRules(this.documents, this.guard, this.trash, projectId, guarded.access())
                .hiddenPlaces(definition, current, place -> this.journal.recorded(document.id(), place));
    }

    /**
     * Returns the project's documents as an edit guard of a write reads them: those the writer may read, folder rules
     * applied, read when the guard first asks.
     *
     * @param projectId the project
     * @param access    the writer's access
     * @return the documents
     */
    @NotNull
    private ProjectDocuments guardDocuments(@NotNull final UUID projectId, @NotNull final EffectiveAccess access) {
        return new GuardDocuments(this.documents, this.registry, this.migrator, projectId, all -> this.guard.readable(
                access, access.folders().filterDocuments(all, DocumentEntity::folderId, DocumentEntity::id),
                DocumentGuard::place), this.useCounter(projectId));
    }

    /**
     * Returns what counts the uses of a target for an edit guard: the documents of the index that use it, those in the
     * trash only while they can be restored.
     *
     * <p>While the start-up job of the reference index has not finished the project, a count may miss documents, so
     * the counter refuses with 503 and the write that asked is not made.
     *
     * @param projectId the project
     * @return the counter
     */
    @NotNull
    private ToIntBiFunction<ReferenceKind, String> useCounter(@NotNull final UUID projectId) {
        return (kind, target) -> {
            if (this.rebuild.pending(projectId)) {
                throw ApiException.unavailable("The server is still finding which documents of this project use "
                        + "what; try again in a moment. Nothing was changed.", RETRY_DURING_REBUILD);
            }
            return this.references.userCount(projectId, kind, target, this.clock.instant()
                    .minus(FolderService.UNDO_WINDOW));
        };
    }

    /**
     * Returns what a reader sees of a document's rows, for whatever shows proposed changes of the document's values
     * outside its content, such as suggestions: see {@link RowSight}.
     *
     * <p>Types that hide nothing, and parted documents, hide no place.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the reader
     * @return the reader's sight of the document's rows
     * @throws ApiException with status 403/404 per the project access rules, or 404 if the document does not exist
     */
    @NotNull
    @Transactional(readOnly = true)
    public RowSight rowSight(@NotNull final UUID projectId,
                             @NotNull final UUID documentId,
                             @NotNull final UserEntity user) {
        final Guarded guarded = this.guarded(projectId, documentId, user, Action.READ);
        final DocumentEntity document = guarded.document();
        final DocumentDefinition<?> definition = this.installedDefinition(document);
        if (definition.rowVisibility().isEmpty() || definition.storedInParts()
                || document.dataVersion() > definition.currentVersion().getVersion()) {
            return RowSight.NONE;
        }
        final JsonNode stored = read(document.content());
        final JsonNode current = document.dataVersion() < definition.currentVersion().getVersion()
                ? this.currentContent(projectId, document, definition, stored) : stored;
        final DocumentWriteRules rules = new DocumentWriteRules(this.documents, this.guard, this.trash, projectId,
                guarded.access());
        final Function<DocumentPath, Optional<JsonNode>> recorded = place -> this.journal.recorded(document.id(),
                place);
        return new RowSight(current, rules.hiddenPlaces(definition, current, recorded),
                content -> rules.hiddenPlaces(definition, content, recorded));
    }

    /**
     * Returns the content of a whole document as a reader sees it: without the rows of documents they may not read,
     * where the type lets its rows follow other documents' visibility.
     *
     * @param projectId  the project
     * @param user       the reader
     * @param definition the type
     * @param content    the content in the current data version
     * @return the content the reader sees; {@code content} itself where the type hides nothing
     */
    @NotNull
    private JsonNode shown(@NotNull final UUID projectId,
                           @NotNull final UserEntity user,
                           @NotNull final DocumentDefinition<?> definition,
                           @NotNull final JsonNode content) {
        if (definition.rowVisibility().isEmpty()) {
            return content;
        }
        return new DocumentWriteRules(this.documents, this.guard, this.trash, projectId,
                this.guard.access(projectId, user))
                .shown(definition, content);
    }

    /**
     * Narrows a document already read to the rows an access sees, where the type lets its rows follow other
     * documents' visibility. An agent acts with less than its person may: what its person reads is narrowed once
     * more to what the agent itself may read, so a row owned by a document beyond the agent's grant stays hidden
     * from it, as it would stay from a person without that document.
     *
     * @param projectId the project
     * @param read      the document as its person reads it
     * @param access    the access of the actor the content is for
     * @return the content the access sees; the read content itself where the type hides nothing
     * @throws NullPointerException if an argument is {@code null}
     * @throws ApiException         with status 409 if the document's module is not installed
     */
    @NotNull
    public JsonNode shownTo(@NotNull final UUID projectId,
                            @NotNull final DocumentContent read,
                            @NotNull final EffectiveAccess access) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(access, "access");
        final DocumentDefinition<?> definition = this.installedDefinition(read.document());
        if (definition.rowVisibility().isEmpty()) {
            return read.content();
        }
        return new DocumentWriteRules(this.documents, this.guard, this.trash, projectId, access).shown(definition,
                read.content());
    }

    /**
     * Brings a stored whole document's content to the module's current data version and its payloads to their
     * contributors' versions, without storing anything.
     *
     * @param projectId  the project, whose enabled modules migrate their payloads
     * @param document   the document
     * @param definition the document type's definition
     * @param stored     the stored content
     * @return the content in the current data version, in the module's canonical encoding
     * @throws ApiException with status 409 {@link ProblemType#MIGRATION_FAILED} if a fix of the module fails or its
     *                      result is no valid content
     */
    @NotNull
    private JsonNode currentContent(@NotNull final UUID projectId,
                                    @NotNull final DocumentEntity document,
                                    @NotNull final DocumentDefinition<?> definition,
                                    @NotNull final JsonNode stored) {
        final int current = definition.currentVersion().getVersion();
        final JsonNode migrated;
        try {
            migrated = document.dataVersion() < current
                    ? this.migrator.migrate(definition, stored, document.dataVersion()) : stored;
        } catch (final RuntimeException exception) {
            LOG.warn("Migrating document {} from data version {} to {} failed in the module {}", document.id(),
                    document.dataVersion(), current, document.moduleId(), exception);
            throw ApiException.conflict(ProblemType.MIGRATION_FAILED, "Migrating the document from data version "
                    + document.dataVersion() + " to " + current + " failed in the module " + document.moduleId()
                    + "; the server log has the details");
        }
        return this.canonicalIn(projectId, definition, migrated, "document " + document.id())
                .getOrThrow(message -> ApiException.conflict(ProblemType.MIGRATION_FAILED, "The module "
                        + document.moduleId() + " migrated the document to data version " + current + ", but the "
                        + "result is not valid: " + message));
    }

    /**
     * Decodes and encodes content with the document type's codec, migrating the payloads the codec decodes for the
     * contributors enabled in a project.
     *
     * @param projectId  the project
     * @param definition the document type's definition
     * @param content    the content
     * @param what       what the content belongs to, for the log
     * @return the canonical encoding, or the codec's error
     */
    @NotNull
    private DataResult<JsonNode> canonicalIn(@NotNull final UUID projectId,
                                             @NotNull final DocumentDefinition<?> definition,
                                             @NotNull final JsonNode content,
                                             @NotNull final String what) {
        return Objects.requireNonNull(this.payloads.during(module -> this.projects.uses(projectId, module.value()),
                what, () -> canonical(definition, content)));
    }

    /**
     * Tells whether the module would accept content for a document stored whole, without storing anything.
     *
     * <p>The check is the one a save of the whole document makes: the document type's codec decodes the content in the
     * project, with the payloads of the contributors the project uses. A caller that plans several saves checks them
     * all first, so a refused one never leaves the others half written.
     *
     * @param projectId  the project
     * @param definition the document type's definition
     * @param content    the content
     * @return the module's reason for refusing it, or {@code null} if it accepts it
     * @throws NullPointerException if an argument is {@code null}
     */
    @Nullable
    public String refusal(@NotNull final UUID projectId,
                          @NotNull final DocumentDefinition<?> definition,
                          @NotNull final JsonNode content) {
        Objects.requireNonNull(projectId, "projectId");
        Objects.requireNonNull(definition, "definition");
        Objects.requireNonNull(content, "content");
        final DataResult<JsonNode> checked = this.canonicalIn(projectId, definition, content, "a planned change");
        return checked.isError() || checked.result().isEmpty() ? "The content is not a valid "
                + definition.type().id() + ": " + checked.error().orElse("") : null;
    }

    /**
     * Finds the references to the documents a document stored whole is built on: those it takes over what it was
     * given from when they are deleted.
     *
     * @param document the document
     * @param content  its content, in the current data version
     * @return their JSON Pointers in the content; empty for a type that does not take over what it was given
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Set<String> builtOn(@NotNull final DocumentEntity document, @NotNull final JsonNode content) {
        final DocumentDefinition<?> definition = this.definition(document.moduleId(), document.typeName());
        return definition.lettingGo().isEmpty() ? Set.of()
                : this.references.holdingPlaces(document, definition, content);
    }

    /**
     * Finds the documents that a planned change of a document stored whole would build it on although the project does
     * not have them, without storing anything.
     *
     * @param document the document
     * @param now      its content now, in the current data version
     * @param planned  the content the change would leave
     * @return the ids of the missing documents; empty for a type that does not take over what it was given
     * @throws NullPointerException if an argument is {@code null}
     */
    @NotNull
    @Unmodifiable
    public Set<UUID> newlyMissing(@NotNull final DocumentEntity document,
                                  @NotNull final JsonNode now,
                                  @NotNull final JsonNode planned) {
        final DocumentDefinition<?> definition = this.definition(document.moduleId(), document.typeName());
        if (definition.lettingGo().isEmpty()) {
            return Set.of();
        }
        final Set<UUID> held = new HashSet<>(this.references.heldBy(document, definition, planned));
        held.removeAll(this.references.heldBy(document, definition, now));
        held.removeIf(id -> this.documents.findById(id).filter(found -> found.projectId()
                .equals(document.projectId())).isPresent());
        return Set.copyOf(held);
    }

    /**
     * Tells whether an undo would take layers or objects out of a document stored in parts that others still refer to,
     * without storing anything.
     *
     * <p>A {@linkplain ContentChangeKind#RESTORE restore} is never refused for that, so a caller that plans one by
     * itself, rather than for a person who saw what goes, asks here first.
     *
     * @param document the document
     * @param head     the head the undo leaves, in the current data version, or {@code null} if it leaves the head
     * @param objects  the ids of the objects the undo takes away, by the name of their object kind
     * @param leaving  the documents the same undo moves to the trash, whose references go with them
     * @param user     the person, at least {@code EDITOR}
     * @return the reason to leave the document alone, naming the documents the person sees, or {@code null} if nothing
     *         would be left without its target
     * @throws ApiException with status 404 if the person may not see the project
     * @throws NullPointerException if an argument other than {@code head} is {@code null}
     */
    @Nullable
    public String undoRefusal(@NotNull final DocumentEntity document,
                              @Nullable final JsonNode head,
                              @NotNull final Map<String, Set<String>> objects,
                              @NotNull final Set<UUID> leaving,
                              @NotNull final UserEntity user) {
        if (head == null && objects.isEmpty()) {
            return null;
        }
        final DocumentDefinition<?> definition = this.partedDefinition(document);
        final JsonNode before = this.currentHead(document, definition);
        final List<ReferenceViews.User> documents = this.layerUses.leftBehind(document, definition.requireParts(),
                before, head == null ? before : head, objects, leaving, this.access(document.projectId(), user,
                ProjectRole.EDITOR), user);
        return documents.isEmpty() ? null : LayerUses.kept(documents);
    }

    /**
     * Replaces the content of a document after the module checked it, as an {@linkplain ContentChangeKind#EDIT edit}.
     *
     * @param projectId       the project
     * @param documentId      the document
     * @param content         the new content, or {@code null} if the request has none
     * @param dataVersion     the data version {@code content} is in, or {@code null} if the request has none
     * @param expectedVersion the version the change is based on, or {@code null} if the request has none
     * @param user            the acting user, at least {@code EDITOR}
     * @return the document with the stored, canonical content
     * @throws ApiException as the replace with a change kind does, never removing a part of a document stored in
     *                      parts
     */
    @NotNull
    @Transactional
    public DocumentContent replace(@NotNull final UUID projectId,
                                   @NotNull final UUID documentId,
                                   @Nullable final JsonNode content,
                                   @Nullable final Integer dataVersion,
                                   @Nullable final Long expectedVersion,
                                   @NotNull final UserEntity user) {
        return this.replace(projectId, documentId, content, dataVersion, expectedVersion, ContentChangeKind.EDIT,
                false, null, null, user);
    }

    /**
     * Replaces the content of a document after the module checked it.
     *
     * <p>The checks run in this order, so a client learns first what it cannot repair by merging: the module must be
     * installed and turned on in the project, the stored document and the sent content must both be in the module's
     * current data version, and only then must {@code expectedVersion} still be the document's version.
     *
     * <p>The content history records the leaf properties in which the stored content differs from the content it
     * replaced, with {@code kind} and the acting user, after the document row is written; see
     * {@link ContentJournal}. A save that changes nothing records nothing there.
     *
     * <p>Once the save committed, everyone who has the document open on the live channel hears {@code resync} and
     * reads it again, so an editor of a whole document sees another person's saved change within moments.
     *
     * <p>The whole content of a document stored in parts names every part it keeps. Content that lacks a part the
     * document has would remove that part; such a replace is refused with {@link ProblemType#PARTS_REMOVED} unless
     * {@code removeParts} says the caller means it, as a tool that writes a document whole does. Saying it needs proof
     * that the caller held the whole content: {@code heldWhole} must name the current version, which a client takes
     * from the entity tag of a whole read; a head read's tag gives none. A client that read the head alone,
     * {@code {"head": ..., "parts": {}}}, can therefore never remove every part by saving what it read.
     *
     * <p>A save may carry an id its client chose. The document keeps the id of the save that produced its current
     * version; a save whose id is that id was stored already, so it is answered with the document as it is, whatever
     * version it names, and stores nothing. That is how a client whose save was stored but never answered learns so
     * by sending the save again. Only the latest id is kept: once anything else changed the document, the same
     * request is checked like any other and meets {@link ProblemType#VERSION_CONFLICT}.
     *
     * @param projectId       the project
     * @param documentId      the document
     * @param content         the new content, or {@code null} if the request has none
     * @param dataVersion     the data version {@code content} is in, or {@code null} if the request has none
     * @param expectedVersion the version the change is based on, or {@code null} if the request has none
     * @param kind            why the content changes, as the content history records it
     * @param removeParts     whether parts of a document stored in parts that {@code content} lacks are removed;
     *                        {@code false} refuses such a replace
     * @param heldWhole       the document versions whose whole content the client holds, from the entity tags of
     *                        whole reads it names, or {@code null} if it names none; needed when {@code removeParts}
     *                        is {@code true} for a document stored in parts
     * @param saveId          the id the client gave the save, checked by {@link Names#saveId(String)}, or
     *                        {@code null} if it gave none
     * @param user            the acting user, at least {@code EDITOR}
     * @return the document with the stored, canonical content
     * @throws ApiException with status 404 if the project or document does not exist, 409
     *                      {@link ProblemType#MODULE_MISSING} if its module is not installed or the project turned
     *                      it off, {@link ProblemType#DATA_VERSION} if {@code dataVersion} is not the module's current
     *                      data version or the stored document is newer, {@link ProblemType#MIGRATION_FAILED} if the
     *                      stored content of an older data version cannot be migrated for the history,
     *                      {@link ProblemType#VERSION_CONFLICT} if the document changed since {@code expectedVersion},
     *                      {@link ProblemType#PARTS_REMOVED} if the content lacks existing parts and
     *                      {@code removeParts} is {@code false}, 422 if a value is missing or the module rejects the
     *                      content, 428 if {@code removeParts} is {@code true} for a document stored in parts and
     *                      {@code heldWhole} is {@code null}, 412 if it does not name the current version
     * @throws NullPointerException if {@code kind} is {@code null}
     */
    @NotNull
    @Transactional
    public DocumentContent replace(@NotNull final UUID projectId,
                                   @NotNull final UUID documentId,
                                   @Nullable final JsonNode content,
                                   @Nullable final Integer dataVersion,
                                   @Nullable final Long expectedVersion,
                                   @NotNull final ContentChangeKind kind,
                                   final boolean removeParts,
                                   @Nullable final Collection<Long> heldWhole,
                                   @Nullable final String saveId,
                                   @NotNull final UserEntity user) {
        Objects.requireNonNull(kind, "kind");
        if (content == null || content.isNull()) {
            throw ApiException.invalid("The content is missing");
        }
        if (dataVersion == null) {
            throw ApiException.invalid("The data version is missing; send the data version of the content, so "
                    + "content written for another version of the module is not stored");
        }
        final long version = Names.requireVersion(expectedVersion);
        final Writable writable = this.writable(projectId, documentId, user);
        final Guarded guarded = writable.guarded();
        final DocumentEntity document = guarded.document();
        final DocumentDefinition<?> definition = this.installedDefinition(document);
        if (!this.projects.uses(projectId, document.moduleId())) {
            throw ApiException.conflict(ProblemType.MODULE_MISSING, "The module " + document.moduleId() + " is turned "
                    + "off in this project; turn it on to change the document");
        }
        final int current = definition.currentVersion().getVersion();
        if (document.dataVersion() > current) {
            throw ApiException.conflict(ProblemType.DATA_VERSION, "The document is stored in data version "
                    + document.dataVersion() + ", but the installed module " + document.moduleId() + " has data "
                    + "version " + current + "; install a newer version of the module");
        }
        if (dataVersion != current) {
            throw ApiException.conflict(ProblemType.DATA_VERSION, "The content is in data version " + dataVersion
                    + ", but the installed module " + document.moduleId() + " has data version " + current
                    + "; reload the editor, and migrate unsaved content before saving it");
        }
        if (saveId != null && saveId.equals(document.saveId()) && document.dataVersion() == current) {
            // This very save produced the current version; its first answer never arrived.
            return this.readOnce(projectId, documentId, user, false, true);
        }
        if (definition.storedInParts() && removeParts) {
            requireWholeHeld(document, heldWhole);
        }
        requireVersion(document, version);
        final JsonNode canonical = this.canonicalIn(projectId, definition, content, "document " + document.id())
                .getOrThrow(message -> ApiException.invalid("The content is not a valid " + definition.type().id()
                        + ": " + message));
        if (definition.storedInParts()) {
            return this.replaceParted(document, definition, canonical, kind, removeParts, saveId, user, guarded);
        }
        final JsonNode replaced = document.dataVersion() < current
                ? this.currentContent(projectId, document, definition, read(document.content()))
                : read(document.content());
        // The type's rules come first: rows the writer does not see are put back, its guard judges the result, and
        // places another document governs are left to that document's rights.
        final DocumentWriteRules rules = new DocumentWriteRules(this.documents, this.guard, this.trash, projectId,
                guarded.access());
        final DocumentWriteRules.Outcome outcome = rules.write(definition, DocumentRef.of(document.id().toString()),
                replaced, canonical, EditSources.current(document.id().toString()),
                this.guardDocuments(projectId, guarded.access()),
                writable.denied());
        final JsonNode stored = outcome.content();
        this.checkChanges(guarded, outcome.scoped());
        this.keys.claim(document, definition, () -> stored, user);
        final DocumentProgress.Computed measured = this.progress.compute(definition, stored);
        final Instant now = this.clock.instant();
        document.replaceContent(current, write(stored), measured.progress(), measured.work(), now, user.id());
        document.savedAs(saveId);
        final DocumentEntity saved = saveRacing(this.documents, document);
        final Set<UUID> missing = this.references.indexWhole(saved, definition, stored);
        if (definition.lettingGo().isPresent() && !missing.isEmpty()) {
            this.folders.requireNotDeleted(projectId, missing);
        }
        this.activity.changed(saved, ChangeKind.UPDATED, user, now);
        this.journal.record(saved, replaced, stored, kind, user, now);
        // Whoever has the document open reads it again at once, instead of at the next periodic re-read.
        this.events.publishEvent(new DocumentsChanged(List.of(saved.id()), null));
        this.stored(saved, kind == ContentChangeKind.EDIT ? replaced : null, user.id());
        return new DocumentContent(saved, rules.shown(definition, stored));
    }

    /**
     * Checks that a client that replaces a document stored in parts on purpose held its whole content.
     *
     * @param document  the document
     * @param heldWhole the versions whose whole content the client holds, or {@code null} if it names none
     * @throws ApiException with status 428 if it names none, 412 if it does not name the current version
     */
    private static void requireWholeHeld(@NotNull final DocumentEntity document,
                                         @Nullable final Collection<Long> heldWhole) {
        if (heldWhole == null) {
            throw ApiException.preconditionRequired("Replacing a document stored in parts with parts=replace removes "
                    + "every part its content lacks, so it needs If-Match with the entity tag of a whole read of the "
                    + "current version, such as W/\"v" + document.version() + "\"; read the document whole first");
        }
        if (!heldWhole.contains(document.version())) {
            throw ApiException.preconditionFailed("If-Match names no entity tag of a whole read of the current "
                    + "version " + document.version() + "; the tag of a head read does not count. Read the document "
                    + "whole again and replace what you read");
        }
    }

    /**
     * Points a document's file references at other files, as a change the server makes itself.
     *
     * <p>A file that comes to the place where documents wait for a file that did not exist yet makes the documents
     * point at it. The person whose move put the file there has not asked to change the documents and may not see
     * them, so the change is nobody's: the document's last editor is cleared, the content history records the change
     * without a person, so nobody undoes it as their own edit, and no activity is recorded, so it shows in nobody's
     * feed. The document is locked, read in the module's current data version, its references to the files named in
     * {@code fileIds} are changed where the codec marks them, and the result is stored with its history and index, as
     * a save. A reference that pinned a revision keeps no pin, since the revision belonged to the reserved file. A
     * document whose module is missing or not current, that cannot be migrated or is stored in parts too large to
     * handle whole, or that holds none of the files, is left as it is, and the reason is logged.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param fileIds    the new file id of each file id to replace
     * @return {@code true} if the document was changed
     * @throws ApiException with status 409 {@link ProblemType#VERSION_CONFLICT} if the row changed at the same time
     */
    @Transactional
    public boolean retargetFiles(@NotNull final UUID projectId,
                                 @NotNull final UUID documentId,
                                 @NotNull final Map<UUID, UUID> fileIds) {
        final DocumentEntity document = this.documents.findById(documentId)
                .filter(found -> found.projectId().equals(projectId)).orElse(null);
        if (document == null || fileIds.isEmpty()) {
            return false;
        }
        this.entities.refresh(document, LockModeType.PESSIMISTIC_WRITE);
        final DocumentDefinition<?> definition;
        try {
            definition = this.installedDefinition(document);
        } catch (final ApiException missing) {
            return false;
        }
        final int current = definition.currentVersion().getVersion();
        if (document.dataVersion() > current) {
            return false;
        }
        final JsonNode whole;
        try {
            if (definition.storedInParts()) {
                this.parted.requireWhole(document);
                whole = this.parted.assemble(document, definition, this.currentHead(document, definition));
            } else {
                whole = this.currentContent(projectId, document, definition, read(document.content()));
            }
        } catch (final ApiException refused) {
            // Thrown here, inside the transaction, so the caller's change is not rolled back with it.
            LOG.warn("Document {} cannot be pointed at other files: {}", documentId, refused.getMessage());
            return false;
        }
        final JsonNode remapped = this.references.remapFiles(definition, whole, fileIds, lost -> { });
        if (remapped.equals(whole)) {
            return false;
        }
        if (definition.storedInParts()) {
            this.replaceParted(document, definition, remapped, ContentChangeKind.EDIT, true, null, null, null);
            return true;
        }
        final String guardRefusal = DocumentWriteRules.serverRefusal(definition,
                DocumentRef.of(document.id().toString()), whole, remapped,
                new GuardDocuments(this.documents, this.registry, this.migrator, projectId, all -> all,
                        this.useCounter(projectId)));
        if (guardRefusal != null) {
            LOG.warn("Document {} cannot be pointed at other files: {}", documentId, guardRefusal);
            return false;
        }
        try {
            this.keys.claim(document, definition, () -> remapped, null);
        } catch (final ApiException refused) {
            // Checked before anything is written, so the caller's change is not rolled back with it.
            LOG.warn("Document {} cannot be pointed at other files: {}", documentId, refused.getMessage());
            return false;
        }
        final DocumentProgress.Computed measured = this.progress.compute(definition, remapped);
        final Instant now = this.clock.instant();
        document.replaceContent(current, write(remapped), measured.progress(), measured.work(), now, null);
        final DocumentEntity saved = saveRacing(this.documents, document);
        this.references.indexWhole(saved, definition, remapped);
        this.journal.record(saved, whole, remapped, ContentChangeKind.EDIT, null, now);
        this.events.publishEvent(new DocumentsChanged(List.of(saved.id()), null));
        this.stored(saved, whole, null);
        return true;
    }

    /**
     * Brings content of a document's type forward to the installed module's current data version, without storing
     * anything.
     *
     * <p>The content runs through the module's data fixes from {@code dataVersion} on, exactly as a stored document
     * does when it is read, and is then checked and encoded by the module's codec. Content already in the current data
     * version is only checked and encoded. The document itself is neither read nor changed: it only names the
     * document type and the project whose access rules apply. Clients use this to keep changes that were made with an
     * editor for an older version of the module.
     *
     * @param projectId   the project
     * @param documentId  the document whose type the content has
     * @param content     the content, or {@code null} if the request has none
     * @param dataVersion the data version of {@code content}, or {@code null} if the request has none
     * @param user        the acting user, at least {@code VIEWER}
     * @return the content in the current data version, in the module's canonical encoding
     * @throws ApiException with status 404 if the project or document does not exist or the user is no member, 409
     *                      {@link ProblemType#MODULE_MISSING} if the module is not installed,
     *                      {@link ProblemType#DATA_VERSION} if {@code dataVersion} is newer than the module's,
     *                      {@link ProblemType#MIGRATION_FAILED} if a fix fails or its result is no valid content, 422
     *                      if a value is missing, {@code dataVersion} is not positive, or the module rejects content
     *                      that needed no migration
     */
    @NotNull
    @Transactional(readOnly = true)
    public MigratedContent migrate(@NotNull final UUID projectId,
                                   @NotNull final UUID documentId,
                                   @Nullable final JsonNode content,
                                   @Nullable final Integer dataVersion,
                                   @NotNull final UserEntity user) {
        if (content == null || content.isNull()) {
            throw ApiException.invalid("The content is missing");
        }
        if (dataVersion == null) {
            throw ApiException.invalid("The data version is missing; send the data version the content is in");
        }
        if (dataVersion < 1) {
            throw ApiException.invalid("The data version must be positive; it is " + dataVersion);
        }
        final DocumentEntity document = this.find(projectId, documentId, user, Action.READ);
        final DocumentDefinition<?> definition = this.installedDefinition(document);
        final int current = definition.currentVersion().getVersion();
        if (dataVersion > current) {
            throw ApiException.conflict(ProblemType.DATA_VERSION, "The content has data version " + dataVersion
                    + ", but the installed module " + document.moduleId() + " knows versions up to " + current
                    + "; install a newer version of the module");
        }
        if (dataVersion == current) {
            return new MigratedContent(this.canonicalIn(projectId, definition, content, "content of document "
                    + documentId).getOrThrow(message -> ApiException.invalid("The content is not a valid "
                    + definition.type().id() + ": " + message)), current);
        }
        final JsonNode migrated;
        try {
            migrated = this.migrator.migrate(definition, content, dataVersion);
        } catch (final RuntimeException exception) {
            LOG.warn("Migrating content of document {} from data version {} to {} failed in the module {}",
                    document.id(), dataVersion, current, document.moduleId(), exception);
            throw ApiException.conflict(ProblemType.MIGRATION_FAILED, "Migrating the content from data version "
                    + dataVersion + " to " + current + " failed in the module " + document.moduleId()
                    + "; the server log has the details");
        }
        return new MigratedContent(this.canonicalIn(projectId, definition, migrated, "content of document "
                + documentId).getOrThrow(message -> ApiException.conflict(
                ProblemType.MIGRATION_FAILED, "The module " + document.moduleId() + " migrated the content to data "
                        + "version " + current + ", but the result is not valid: " + message)), current);
    }

    /**
     * Renames a document.
     *
     * @param projectId       the project
     * @param documentId      the document
     * @param name            the new name, or {@code null} if the request has none
     * @param expectedVersion the version the change is based on, or {@code null} if the request has none
     * @param user            the acting user, at least {@code EDITOR}
     * @return the renamed document
     * @throws ApiException with status 403/404 per the access rules, 409 if the name is taken or the document changed
     *                      since {@code expectedVersion}, 422 if the name or the version is missing or invalid
     */
    @NotNull
    @Transactional
    public DocumentEntity rename(@NotNull final UUID projectId,
                                 @NotNull final UUID documentId,
                                 @Nullable final String name,
                                 @Nullable final Long expectedVersion,
                                 @NotNull final UserEntity user) {
        EntryNames.require("document name", name);
        return this.change(projectId, documentId, name, false, null, expectedVersion, user);
    }

    /**
     * Renames a document, moves it into another folder, or both, as one change.
     *
     * <p>A move is recorded in the project's activity, not in the content history: it changes where the document
     * is, not what it holds. The document keeps its id, so open tabs, pins and references follow it. Moving it out
     * from under a folder that only some people see needs an owner or administrator of the project.
     *
     * @param projectId       the project
     * @param documentId      the document
     * @param name            the new name, or {@code null} to keep it
     * @param move            whether to move it
     * @param folderId        the folder to move it to, or {@code null} for the top; ignored unless {@code move}
     * @param expectedVersion the version the change is based on, or {@code null} if the request has none
     * @param user            the acting user, at least {@code EDITOR}, allowed to change both folders
     * @return the document after the change
     * @throws ApiException with status 403/404 per the access rules, 409 if the name is taken in the folder or the
     *                      document changed since {@code expectedVersion}, 422 if the name or version is invalid or the
     *                      document would break the path limits
     */
    @NotNull
    @Transactional
    public DocumentEntity change(@NotNull final UUID projectId,
                                 @NotNull final UUID documentId,
                                 @Nullable final String name,
                                 final boolean move,
                                 @Nullable final UUID folderId,
                                 @Nullable final Long expectedVersion,
                                 @NotNull final UserEntity user) {
        final long version = Names.requireVersion(expectedVersion);
        final String checked = name == null ? null : EntryNames.require("document name", name);
        this.projects.require(projectId, user, ProjectRole.EDITOR);
        // The lock comes before anything of the tree is read, so the folders judged are those after any move that
        // held the lock first, not copies loaded before it.
        final ProjectEntity project = this.folders.lock(projectId);
        final Guarded guarded = this.guarded(projectId, documentId, user, Action.CHANGE);
        final DocumentEntity document = guarded.document();
        requireVersion(document, version);
        final String newName = checked == null ? document.name() : checked;
        final UUID from = document.folderId();
        final UUID target = move ? folderId : from;
        final boolean moving = !Objects.equals(from, target);
        final boolean renaming = !newName.equals(document.name());
        if (!moving && !renaming) {
            return document;
        }
        final FolderLens lens = guarded.access().folders();
        if (moving) {
            lens.requireChange(target);
            this.folders.requireNotWidening(lens, from, target);
            final DocumentPlace there = DocumentGuard.place(projectId, document.id(), document.moduleId(),
                    document.typeName(), target);
            if (!this.guard.allows(guarded.access(), there, Action.CHANGE)) {
                throw DocumentGuard.refusal(guarded.access(), there, Action.CHANGE);
            }
        }
        if (moving || !EntryNames.key(newName).equals(document.nameKey())) {
            this.folders.requireFree(lens, target, newName, document.id());
        }
        final List<String> names = new ArrayList<>(lens.names(target));
        names.add(newName);
        this.folders.requireWithinLimits(project, names, false, "The document");
        final String previousName = document.name();
        final Instant now = this.clock.instant();
        if (renaming) {
            document.rename(newName, now, user.id());
        }
        if (moving) {
            document.moveTo(target, now, user.id());
        }
        final DocumentEntity saved = saveRacing(this.documents, document);
        if (renaming) {
            this.activity.renamed(saved, previousName, user, now);
        }
        if (moving) {
            this.activity.moved(saved, from, user, now);
        }
        return saved;
    }

    /**
     * Deletes a document by moving it to the trash, from where it can be brought back for a day.
     *
     * <p>Nothing deletes a document for good at once: the deletion is based on the version the person read, so it
     * never takes a change they have not seen, and it answers with the id that undoes it. It is the deletion of a
     * selection of one, {@link FolderService#deleteEntries(UUID, List, UserEntity)}.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param version    the version the person read, or {@code null} if the request names none
     * @param user       the acting user, at least {@code EDITOR}
     * @return what went, with the id that undoes it
     * @throws ApiException with status 428 if no version is named, 403/404 per the project and folder access rules,
     *                      404 if the document does not exist, 409 {@link ProblemType#VERSION_CONFLICT} if the
     *                      document changed since
     */
    @NotNull
    @Transactional
    public FolderViews.EntriesDeleted delete(@NotNull final UUID projectId,
                                             @NotNull final UUID documentId,
                                             @Nullable final Long version,
                                             @NotNull final UserEntity user) {
        if (version == null) {
            // Someone who may not see or change the document learns that first, as from every other request.
            this.find(projectId, documentId, user, Action.DELETE);
            throw ApiException.preconditionRequired("The version is missing; send the version you read as the "
                    + "query parameter version, so the deletion does not take a change you have not seen");
        }
        return this.folders.deleteDocument(projectId, documentId, version, user);
    }

    /**
     * Lists a page of the parts of a document stored in parts, without their content.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param after      only parts whose key comes after this one, or {@code null} for the first page
     * @param limit      the page size, or {@code null} for {@link PartedDocument#MAX_INDEX_PAGE}
     * @param user       the acting user, at least {@code VIEWER}
     * @return the document and a page of its parts, sorted by key
     * @throws ApiException with status 404 if the project or document does not exist or the user may not see it, 409
     *                      {@link ProblemType#MODULE_MISSING} if its module is not installed, 422 if its type is
     *                      stored whole, the limit is not between 1 and {@link PartedDocument#MAX_INDEX_PAGE}, or
     *                      {@code after} is no valid key
     */
    @NotNull
    @Transactional(readOnly = true)
    public PartedDocument.Index partIndex(@NotNull final UUID projectId,
                                          @NotNull final UUID documentId,
                                          @Nullable final String after,
                                          @Nullable final Integer limit,
                                          @NotNull final UserEntity user) {
        final int size = limit == null ? PartedDocument.MAX_INDEX_PAGE : limit;
        if (size < 1 || size > PartedDocument.MAX_INDEX_PAGE) {
            throw ApiException.invalid("The limit must be between 1 and " + PartedDocument.MAX_INDEX_PAGE
                    + "; it is " + size);
        }
        if (after != null) {
            requireKeys(List.of(after), 1, "page");
        }
        final DocumentEntity document = this.find(projectId, documentId, user, Action.READ);
        this.partedDefinition(document);
        final List<PartRow> page = this.parted.page(document.id(), after == null ? "" : after, size + 1);
        final boolean more = page.size() > size;
        final List<PartRow> shown = more ? page.subList(0, size) : page;
        return new PartedDocument.Index(document, PartedDocument.Part.of(shown),
                more ? shown.getLast().key() : null);
    }

    /**
     * Reads the head and some parts of a document stored in parts, in the current data version.
     *
     * <p>A head or part stored in an older data version is migrated for the answer; a read never writes, so a viewer's
     * read neither changes the document nor races a save. The answer holds at most
     * {@link PartedDocument#READ_BUDGET_BYTES} of part content: the parts are
     * taken in the order asked, at least one, and those that do not fit any more are named as omitted, for the next
     * read.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param keys       the keys of the parts to read, at most {@link PartedDocument#MAX_READ_KEYS}; a key named twice
     *                   counts once
     * @param head       whether to read the head too
     * @param user       the acting user, at least {@code VIEWER}
     * @return the head if asked for, the parts that exist, and the keys that are absent or omitted
     * @throws ApiException with status 404 if the project or document does not exist or the user may not see it, 409
     *                      {@link ProblemType#MODULE_MISSING}, {@link ProblemType#DATA_VERSION} or
     *                      {@link ProblemType#MIGRATION_FAILED} as for {@link #read}, 422 if a key is malformed, there
     *                      are too many, or the type is stored whole
     */
    @NotNull
    @Transactional(readOnly = true)
    public PartedDocument.Read readParts(@NotNull final UUID projectId,
                                         @NotNull final UUID documentId,
                                         @NotNull final List<String> keys,
                                         final boolean head,
                                         @NotNull final UserEntity user) {
        final List<String> wanted = requireKeys(keys, PartedDocument.MAX_READ_KEYS, "read");
        final DocumentEntity document = this.find(projectId, documentId, user, Action.READ);
        final DocumentDefinition<?> definition = this.partedDefinition(document);
        final JsonNode currentHead = this.currentHead(document, definition);
        final Map<String, PartRow> sizes = PartedStorage.byKey(this.parted.sizes(document.id(), wanted));
        final List<String> chosen = new ArrayList<>();
        final List<String> absent = new ArrayList<>();
        final List<String> omitted = new ArrayList<>();
        long budget = PartedDocument.READ_BUDGET_BYTES;
        for (final String key : wanted) {
            final PartRow size = sizes.get(key);
            if (size == null) {
                absent.add(key);
            } else if (omitted.isEmpty() && (chosen.isEmpty() || size.bytes() <= budget)) {
                chosen.add(key);
                budget -= size.bytes();
            } else {
                omitted.add(key);
            }
        }
        return new PartedDocument.Read(document, definition.currentVersion().getVersion(),
                head ? currentHead : null, PartedDocument.Part.of(this.parted.read(document, definition, chosen,
                false)), absent,
                omitted);
    }

    /**
     * Tells which documents use the objects of some layers of a document, by the rule that refuses to drop those
     * layers from the head.
     *
     * @param projectId  the project
     * @param documentId the document, stored in parts
     * @param kind       the name of the object kind
     * @param layers     the layer ids, 1 to {@link PartedDocument#MAX_USE_LAYERS}
     * @param user       the acting user, at least {@code VIEWER}
     * @return the documents the person sees that refer to an object of one of the layers; none for a kind whose
     *         objects no reference kind guards
     * @throws ApiException with status 404 if the project or document does not exist or the user may not see it, 409
     *                      {@link ProblemType#MODULE_MISSING}, 422 if no or too many layers are named, or the
     *                      document's type stores no objects of the kind
     * @throws NullPointerException if {@code kind}, {@code layers} or {@code user} is {@code null}
     */
    @NotNull
    @Transactional(readOnly = true)
    public ReferenceViews.Uses layerUses(@NotNull final UUID projectId,
                                         @NotNull final UUID documentId,
                                         @NotNull final String kind,
                                         @NotNull final List<String> layers,
                                         @NotNull final UserEntity user) {
        if (layers.isEmpty() || layers.size() > PartedDocument.MAX_USE_LAYERS) {
            throw ApiException.invalid("Name 1 to " + PartedDocument.MAX_USE_LAYERS + " layers");
        }
        final DocumentEntity document = this.find(projectId, documentId, user, Action.READ);
        final DocumentParts<?, ?> parts = this.partedDefinition(document).requireParts();
        if (parts.kind(kind).filter(ObjectSet::isObjectKind).isEmpty()) {
            throw ApiException.invalid("The document's type stores no objects of the kind " + kind);
        }
        final List<ReferenceViews.User> users = LayerUses.documents(this.layerUses.inUse(document, parts,
                Map.of(kind, Set.copyOf(layers)), this.access(projectId, user, ProjectRole.VIEWER), user));
        return new ReferenceViews.Uses(!users.isEmpty(), users, false);
    }

    /**
     * Searches the objects of one object kind of a document stored in parts by name, class and display name, in every
     * bucket stored, never only those a client loaded.
     *
     * <p>The search reads the name index alone, never a bucket; see {@link ObjectSearch} for what matches and
     * {@link ObjectNameIndex} for how the index follows every write. The results come by layer and then by object id,
     * at most {@code limit} of them, and the answer names the document version it was computed at and the buckets
     * the index could not read. A document the index does not describe completely yet, as one stored before the
     * index existed, is indexed whole first, under its row lock, in a transaction of its own; every later search
     * reads only the index.
     *
     * <p>Every call, refused or not, counts against the person's {@link SearchBudget}, before any other work. The
     * method runs its own transactions and must be called outside one.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param kind       the name of an object kind of the document's type, or {@code null} if the request has none
     * @param query      the text to find, 1 to {@link ObjectSearch#MAX_QUERY_LENGTH} code points and not blank, or
     *                   {@code null} if the request has none
     * @param layers     the layers to search, at most {@link ObjectSearch#MAX_LAYERS}, or {@code null} for every
     *                   layer however many; an empty list searches none
     * @param limit      the most results, 1 to {@link ObjectSearch#MAX_LIMIT}, or {@code null} for
     *                   {@link ObjectSearch#DEFAULT_LIMIT}
     * @param user       the acting user, at least {@code VIEWER}
     * @return the matching objects, whether more matched than the limit let through, the document version and the
     *         number of skipped buckets
     * @throws ApiException with status 404 if the project or document does not exist or the user may not see it, 409
     *                      {@link ProblemType#MODULE_MISSING} if its module is not installed, 422 if the type is
     *                      stored whole, the kind is no object kind of the type, the query is missing, blank or too
     *                      long, a layer is no valid layer id, more than {@link ObjectSearch#MAX_LAYERS} layers are
     *                      named, or the limit is out of range, 429 if the person searched too often
     */
    @NotNull
    public ObjectSearch.Result searchObjects(@NotNull final UUID projectId,
                                             @NotNull final UUID documentId,
                                             @Nullable final String kind,
                                             @Nullable final String query,
                                             @Nullable final List<String> layers,
                                             @Nullable final Integer limit,
                                             @NotNull final UserEntity user) {
        this.searches.take(user.id());
        if (kind == null || kind.isBlank()) {
            throw ApiException.invalid("The kind is missing; name the object kind to search, such as objects");
        }
        if (query == null || query.isBlank()) {
            throw ApiException.invalid("The query is missing or blank; send the text to find");
        }
        if (query.codePointCount(0, query.length()) > ObjectSearch.MAX_QUERY_LENGTH) {
            throw ApiException.invalid("The query has more than " + ObjectSearch.MAX_QUERY_LENGTH + " characters");
        }
        final int size = limit == null ? ObjectSearch.DEFAULT_LIMIT : limit;
        if (size < 1 || size > ObjectSearch.MAX_LIMIT) {
            throw ApiException.invalid("The limit must be between 1 and " + ObjectSearch.MAX_LIMIT + "; it is "
                    + size);
        }
        final String layerProblem = ObjectSearch.layerProblem(layers);
        if (layerProblem != null) {
            throw ApiException.invalid(layerProblem);
        }
        final ObjectSearch.Result indexed = this.readOnly.execute(status -> this.searchIndex(projectId, documentId,
                kind, query, layers, size, user, false));
        if (indexed != null) {
            return indexed;
        }
        return Objects.requireNonNull(this.writing.execute(status -> this.searchIndex(projectId, documentId, kind,
                query, layers, size, user, true)));
    }

    /**
     * Searches the name index of a document in the caller's transaction, indexing the document first if asked to.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param kind       the object kind
     * @param query      the query
     * @param layers     the layers, or {@code null} for every layer
     * @param limit      the most results
     * @param user       the acting user, at least {@code VIEWER}
     * @param index      whether to lock the document and index it whole when the index does not describe it
     *                   completely; without it such a document answers {@code null}
     * @return the result, or {@code null} if the document has to be indexed first
     * @throws ApiException as {@link #searchObjects} describes
     */
    @Nullable
    private ObjectSearch.Result searchIndex(@NotNull final UUID projectId,
                                            @NotNull final UUID documentId,
                                            @NotNull final String kind,
                                            @NotNull final String query,
                                            @Nullable final List<String> layers,
                                            final int limit,
                                            @NotNull final UserEntity user,
                                            final boolean index) {
        final DocumentEntity document = this.find(projectId, documentId, user, Action.READ);
        final DocumentDefinition<?> definition = this.partedDefinition(document);
        final PartKind<?> found = definition.requireParts().kind(kind).orElse(null);
        if (found == null || !ObjectSet.isObjectKind(found)) {
            throw ApiException.invalid("The type " + definition.type().id() + " has no object kind " + kind);
        }
        if (!this.names.indexed(document.id())) {
            if (!index) {
                return null;
            }
            try {
                this.entities.refresh(document, LockModeType.PESSIMISTIC_WRITE);
            } catch (final EntityNotFoundException gone) {
                throw missing(projectId, documentId);
            }
            if (!this.names.indexed(document.id())) {
                this.names.rebuild(document, definition);
            }
        }
        return this.names.search(document.id(), kind, layers, query, limit, document.version());
    }

    /**
     * Saves the head and some parts of a document stored in parts, in one transaction.
     *
     * <h4>Rules</h4>
     * <ul>
     *   <li>The checks of {@link #replace} apply in the same order: the module is installed and turned on, the
     *       stored head and the sent content are in the module's current data version.</li>
     *   <li>Every part and the head name the revision they are based on. When one of them was written since by
     *       someone else, nothing is stored, and the {@code 409} {@link ProblemType#VERSION_CONFLICT} names every such
     *       key in its property {@code conflicts}, the head as {@code @head}. Saves of different parts never
     *       conflict.</li>
     *   <li>The module checks the head with its head codec and each part with its kind's codec, and the stored
     *       content is their canonical encoding. A part has at most {@link PartedDocument#MAX_PART_BYTES}, a save at
     *       most {@link PartedDocument#MAX_SAVE_PARTS} parts.</li>
     *   <li>A part whose content equals what is stored is not written, and a save that changes nothing stores
     *       nothing. Otherwise the document's version rises by one and becomes the revision of every part and of the
     *       head it writes; the content history records the leaves of the changed parts.</li>
     *   <li>An edit whose head drops a layer is refused while a document the person sees uses an object of it, if the
     *       type guards its layers; a restore and an import go ahead.</li>
     *   <li>A save may carry an id its client chose. The head and each part keep the id of the save that last wrote
     *       them. A head or part the save's own id wrote last counts as written already: it is not held against its
     *       base revision, and since its content equals what is stored it is not written again. The removal of a part
     *       that is absent counts the same way while the document's current version comes from that id. So a save
     *       that was stored but never answered can be sent again and is answered with what is stored.</li>
     * </ul>
     *
     * @param projectId  the project
     * @param documentId the document
     * @param save       the head and parts to save
     * @param kind       why the content changes, as the content history records it
     * @param user       the acting user, at least {@code EDITOR}
     * @return the document after the save, the head as stored, and every named part as stored
     * @throws ApiException with status 404 if the project or document does not exist or the user may not see it, 409
     *                      {@link ProblemType#MODULE_MISSING}, {@link ProblemType#DATA_VERSION} or
     *                      {@link ProblemType#VERSION_CONFLICT} as described, or {@link ProblemType#EDIT_REFUSED} if a
     *                      dropped layer is in use, 413 if a part is too large, 422 if a key
     *                      is malformed or named twice, there are too many parts, the module rejects the content, or
     *                      the type is stored whole
     * @throws NullPointerException if {@code save} or {@code kind} is {@code null}
     */
    @NotNull
    @Transactional
    public PartedDocument.Saved saveParts(@NotNull final UUID projectId,
                                          @NotNull final UUID documentId,
                                          @NotNull final PartedDocument.Save save,
                                          @NotNull final ContentChangeKind kind,
                                          @NotNull final UserEntity user) {
        return this.saveParts(projectId, documentId, save, kind, false, user);
    }

    /**
     * Saves the head and parts of a document stored in parts as {@link #saveParts(UUID, UUID, PartedDocument.Save,
     * ContentChangeKind, UserEntity)} does, and, for an agent's generic change of values, checks the head against the
     * type's agent rule under the document's row lock.
     *
     * <p>The agent rule is checked once when the change is proposed, against the head the agent read. A person may
     * change the head between that check and this save, say lock a group around the layer the agent renames, at a path
     * the change does not touch; checked again here, against the head as stored now, the change cannot slip past such
     * a lock.
     *
     * @param projectId   the project
     * @param documentId  the document
     * @param save        the head and parts to save
     * @param kind        why the content changes, as the content history records it
     * @param agentValues whether the save is an agent's change of values by path, which the type's agent head rule
     *                    checks when an agent acts; {@code false} for every other save
     * @param user        the acting user, at least {@code EDITOR}
     * @return the document after the save, the head as stored, and every named part as stored
     * @throws ApiException         as {@link #saveParts(UUID, UUID, PartedDocument.Save, ContentChangeKind,
     *                              UserEntity)} describes, and with status 409 {@link ProblemType#EDIT_REFUSED} if
     *                              the agent head rule refuses the head
     * @throws NullPointerException if {@code save} or {@code kind} is {@code null}
     */
    @NotNull
    @Transactional
    public PartedDocument.Saved saveParts(@NotNull final UUID projectId,
                                          @NotNull final UUID documentId,
                                          @NotNull final PartedDocument.Save save,
                                          @NotNull final ContentChangeKind kind,
                                          final boolean agentValues,
                                          @NotNull final UserEntity user) {
        Objects.requireNonNull(save, "save");
        Objects.requireNonNull(kind, "kind");
        final List<String> keys = new ArrayList<>(save.parts().size());
        for (final PartedDocument.PartChange change : save.parts()) {
            keys.add(change.key());
        }
        if (new HashSet<>(keys).size() != keys.size()) {
            throw ApiException.invalid("A save names each part once; merge the changes of a part into one");
        }
        requireKeys(keys, PartedDocument.MAX_SAVE_PARTS, "save");
        final Guarded guarded = this.lockForParts(projectId, documentId, user);
        final DocumentEntity document = guarded.document();
        final DocumentDefinition<?> definition = this.partedDefinition(document);
        this.requireChangeable(projectId, document, definition, save.dataVersion());
        final DocumentParts<?, ?> parts = definition.requireParts();
        final JsonNode headAfter = save.head() == null ? null : parts.canonicalHead(save.head().content())
                .getOrThrow(message -> ApiException.invalid("The head is not valid: " + message));
        final Map<String, JsonNode> after = new LinkedHashMap<>();
        for (final PartedDocument.PartChange change : save.parts()) {
            after.put(change.key(), change.content() == null ? null : checkedPart(parts, change.key(),
                    change.content()));
        }
        final Map<String, PartRow> before = PartedStorage.byKey(this.parted.read(document, definition, keys, true));
        final String id = save.saveId();
        final boolean latest = id != null && id.equals(document.saveId());
        final List<String> conflicts = new ArrayList<>();
        final Map<String, Object> current = new LinkedHashMap<>();
        if (save.head() != null && save.head().baseRevision() != document.headRevision()
                && (id == null || !id.equals(document.headSaveId()))) {
            conflicts.add(PartState.HEAD);
            current.put(PartState.HEAD, stateOf(document.headRevision(), document.headSaveId()));
        }
        for (final PartedDocument.PartChange change : save.parts()) {
            final PartRow stored = before.get(change.key());
            if ((stored == null ? 0L : stored.revision()) == change.baseRevision()) {
                continue;
            }
            // What this very save wrote last is no conflict with itself; neither is its removal of a part that is
            // gone, as long as nothing changed the document after it.
            final boolean written = stored == null ? latest && change.content() == null
                    : id != null && id.equals(stored.saveId());
            if (!written) {
                conflicts.add(change.key());
                current.put(change.key(), stored == null ? stateOf(0L, null)
                        : stateOf(stored.revision(), stored.saveId()));
            }
        }
        if (!conflicts.isEmpty()) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "Someone else changed " + conflicts.size()
                    + " of the parts since they were read; read them again, merge and save").with("conflicts",
                    List.copyOf(conflicts)).with("currentVersion", document.version()).with("current", current);
        }
        if (headAfter != null && agentValues && guarded.access().agent() != null) {
            // Checked again under the row lock: a person's lock set since the change was proposed holds.
            final Optional<String> ruled = parts.checkAgentHead(this.currentHead(document, definition), headAfter);
            if (ruled.isPresent()) {
                throw ApiException.conflict(ProblemType.EDIT_REFUSED, ruled.get()
                        + (ruled.get().endsWith("Nothing was changed.") ? "" : " Nothing was changed."));
            }
        }
        if (headAfter != null && kind == ContentChangeKind.EDIT) {
            final Map<String, Set<String>> dropped = LayerUses.dropped(parts, this.currentHead(document, definition),
                    headAfter);
            if (!dropped.isEmpty()) {
                LayerUses.refuse(this.layerUses.inUse(document, parts, dropped, guarded.access(), user));
                if (guarded.access().agent() != null) {
                    // An agent's grant may hide documents its person sees; what would stop the person stops the agent.
                    LayerUses.refuseUnseen(this.layerUses.inUse(document, parts, dropped,
                            this.guard.personAccess(projectId, user), user));
                }
            }
        }
        return this.applyParts(guarded, definition, headAfter, before, after, kind, true, id, user);
    }

    /**
     * Applies a live edit to the parts of a document stored in parts, durably, under the document's row lock.
     *
     * <p>The access rules are those of a save: the user needs the role {@code EDITOR} and must see and be allowed to
     * change the document's folder, and the project must use the module. The edit reads the parts it changes in the
     * current data version and returns their new content, which is checked with the kinds' codecs and stored as one
     * save: the document's version rises once, each written part's revision becomes that version, and the part states
     * the history restores from are kept. A head the edit writes through {@link LivePartsEdit.Context#writeHead}, such
     * as a counter an object stamp raised, is checked with the head codec and stored in the same save, its revision
     * becoming the new version, so a head save based on the older head conflicts. The content history's leaf journal
     * is not written: the caller records the edit as one stroke.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the acting user, at least {@code EDITOR}
     * @param edit       computes the new content of the parts it changes
     * @return the document after the save and every part the edit named, as stored
     * @throws ApiException                with status 404 if the project or document does not exist or the user may
     *                                     not see it, 403 if the user may not change it, 409
     *                                     {@link ProblemType#MODULE_MISSING}, {@link ProblemType#DATA_VERSION} or
     *                                     {@link ProblemType#MIGRATION_FAILED}, 413 if a part grows too large, 422 if
     *                                     a part is not valid or the type is stored whole
     * @throws LivePartsEdit.Rejection     if the edit refuses itself
     * @throws NullPointerException        if {@code edit} is {@code null}
     */
    @NotNull
    @Transactional
    public PartedDocument.Saved applyLive(@NotNull final UUID projectId,
                                          @NotNull final UUID documentId,
                                          @NotNull final UserEntity user,
                                          @NotNull final LivePartsEdit edit) {
        Objects.requireNonNull(edit, "edit");
        final Guarded guarded = this.lockForParts(projectId, documentId, user);
        final DocumentEntity document = guarded.document();
        final DocumentDefinition<?> definition = this.partedDefinition(document);
        final int current = definition.currentVersion().getVersion();
        this.requireChangeable(projectId, document, definition, current);
        final DocumentParts<?, ?> parts = definition.requireParts();
        final JsonNode head = read(document.content());
        final Map<String, PartRow> before = new TreeMap<>();
        final LiveContext context = new LiveContext(document, definition, parts, head, before, user);
        final Map<String, JsonNode> changed = edit.apply(context);
        final JsonNode headAfter = context.written == null ? null : parts.canonicalHead(context.written)
                .getOrThrow(message -> ApiException.invalid("The head is not valid: " + message));
        final Map<String, JsonNode> after = new TreeMap<>();
        for (final Map.Entry<String, JsonNode> entry : changed.entrySet()) {
            requireKeys(List.of(entry.getKey()), 1, "save");
            after.put(entry.getKey(), entry.getValue() == null ? null : checkedPart(parts, entry.getKey(),
                    entry.getValue()));
        }
        if (after.size() > PartedDocument.MAX_SAVE_PARTS) {
            throw ApiException.invalid("A live edit changes at most " + PartedDocument.MAX_SAVE_PARTS + " parts");
        }
        final List<String> unread = new ArrayList<>();
        for (final String key : after.keySet()) {
            if (!before.containsKey(key)) {
                unread.add(key);
            }
        }
        if (!unread.isEmpty()) {
            this.readLive(document, definition, unread, before);
        }
        final Map<String, PartRow> stored = new TreeMap<>();
        for (final String key : after.keySet()) {
            final PartRow row = before.get(key);
            if (row != null && row.content() != null) {
                stored.put(key, row);
            }
        }
        return this.applyParts(guarded, definition, headAfter, stored, after, ContentChangeKind.EDIT, false, null,
                user);
    }

    /**
     * Reads parts for a live edit and remembers what was read, absent parts included.
     *
     * @param document   the locked document
     * @param definition the document type's definition
     * @param keys       the keys
     * @param read       collects every key read: the stored row, or a removal row for an absent part
     * @return the content of the parts that exist
     */
    @NotNull
    @Unmodifiable
    private Map<String, JsonNode> readLive(@NotNull final DocumentEntity document,
                                           @NotNull final DocumentDefinition<?> definition,
                                           @NotNull final Collection<String> keys,
                                           @NotNull final Map<String, PartRow> read) {
        final List<String> wanted = new ArrayList<>(new LinkedHashSet<>(keys));
        for (final String key : wanted) {
            requireKeys(List.of(key), 1, "read");
        }
        final Map<String, JsonNode> contents = new TreeMap<>();
        for (int from = 0; from < wanted.size(); from += PartedDocument.MAX_READ_KEYS) {
            final List<String> batch = wanted.subList(from, Math.min(wanted.size(), from
                    + PartedDocument.MAX_READ_KEYS));
            for (final String key : batch) {
                read.putIfAbsent(key, PartRow.removal(key, 0));
            }
            for (final PartRow row : this.parted.read(document, definition, batch, true)) {
                read.put(row.key(), row);
                contents.put(row.key(), PartedStorage.parse(Objects.requireNonNull(row.content())));
            }
        }
        return Collections.unmodifiableMap(contents);
    }

    /**
     * Lists every part key of a document that starts with a prefix.
     *
     * @param documentId the document
     * @param prefix     the prefix
     * @return the keys, sorted
     */
    @NotNull
    @Unmodifiable
    private List<String> keysWith(@NotNull final UUID documentId, @NotNull final String prefix) {
        final List<String> keys = new ArrayList<>();
        String after = prefix;
        while (true) {
            final List<PartRow> page = this.parted.page(documentId, after, PartedDocument.MAX_INDEX_PAGE);
            for (final PartRow row : page) {
                if (!row.key().startsWith(prefix)) {
                    return List.copyOf(keys);
                }
                keys.add(row.key());
            }
            if (page.size() < PartedDocument.MAX_INDEX_PAGE) {
                return List.copyOf(keys);
            }
            after = page.getLast().key();
        }
    }

    /**
     * Restores one part, or the head and every part, of a document stored in parts as it was at a time.
     *
     * <p>What a part held at a time is the newest state the history kept for it at or before that time; a part
     * without such a state did not exist then and is removed. The restore is an ordinary save without a revision
     * check, recorded in the content history as a {@linkplain ContentChangeKind#RESTORE restore}, so it can be undone
     * by restoring again. Content kept in an older data version is migrated first.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param at         the time to go back to; not more than {@link #RESTORE_CLOCK_SKEW} ahead of the server's
     *                   clock and not before the history's retention
     * @param key        the part to restore, or {@code null} for the head and every part
     * @param user       the acting user, at least {@code EDITOR}
     * @return the document after the restore, the head if it was restored, and every restored part as stored
     * @throws ApiException with status 404 if the project or document does not exist or the user may not see it, 409
     *                      {@link ProblemType#MODULE_MISSING}, {@link ProblemType#DATA_VERSION} or
     *                      {@link ProblemType#MIGRATION_FAILED}, 422 if the time is missing, more than a minute in
     *                      the future or older than the history keeps, the key is malformed, or the type is stored
     *                      whole
     */
    @NotNull
    @Transactional
    public PartedDocument.Saved restoreParts(@NotNull final UUID projectId,
                                             @NotNull final UUID documentId,
                                             @Nullable final Instant at,
                                             @Nullable final String key,
                                             @NotNull final UserEntity user) {
        if (at == null) {
            throw ApiException.invalid("The time to restore is missing");
        }
        final boolean headOnly = PartState.HEAD.equals(key);
        if (key != null && !headOnly) {
            requireKeys(List.of(key), 1, "restore");
        }
        final Instant now = this.clock.instant();
        if (at.isAfter(now.plus(RESTORE_CLOCK_SKEW))) {
            throw ApiException.invalid("The time to restore, " + at + ", is in the future");
        }
        if (at.isBefore(now.minus(this.history.retention()))) {
            throw ApiException.invalid("The history keeps " + this.history.retention().toDays() + " days; " + at
                    + " is older");
        }
        final Guarded guarded = this.lockForParts(projectId, documentId, user);
        final DocumentEntity document = guarded.document();
        final DocumentDefinition<?> definition = this.partedDefinition(document);
        this.requireChangeable(projectId, document, definition, definition.currentVersion().getVersion());
        if (key == null) {
            this.parted.requireWhole(document);
        }
        final Map<String, PartState> states = this.parted.statesAt(document.id(),
                key == null ? null : List.of(key), at);
        final Map<String, PartRow> before = headOnly ? Map.of() : PartedStorage.byKey(this.parted.read(document,
                definition, key == null ? null : List.of(key), true));
        final Map<String, JsonNode> after = new TreeMap<>();
        for (final String existing : before.keySet()) {
            after.put(existing, null);
        }
        for (final PartState state : states.values()) {
            if (!PartState.HEAD.equals(state.key())) {
                after.put(state.key(), state.content() == null ? null
                        : this.parted.current(document, definition, state));
            }
        }
        if (key != null && !headOnly) {
            after.putIfAbsent(key, null);
        }
        final PartState headState = key == null || headOnly ? states.get(PartState.HEAD) : null;
        final JsonNode headAfter = headState == null || headState.content() == null ? null
                : this.parted.current(document, definition, headState);
        return this.applyParts(guarded, definition, headAfter, before, after, ContentChangeKind.RESTORE, true,
                null, user);
    }

    /**
     * Writes a checked save of a document stored in parts: raises the version once if anything changed and writes
     * the changed head and parts with it.
     *
     * <p>Before anything is written, the changed leaves of the head and the changed parts are checked against the
     * writer's scopes; a refusal stores nothing.
     *
     * @param guarded    the locked document with the writer's access
     * @param definition the document type's definition
     * @param headAfter  the head's new canonical content, or {@code null} to leave it
     * @param before     the stored parts the save names, by key, in the current data version
     * @param after      the new canonical content per key, {@code null} to remove the part
     * @param kind       why the content changes
     * @param journaled  whether the content history's leaf journal records the save
     * @param saveId     the id the client gave the save, or {@code null} for a save without one and for every other
     *                   change of parts
     * @param user       the acting user
     * @return the outcome
     * @throws de.splatgames.parison.server.content.document.guard.WriteRefused if the writer may not make one of the
     *                                                                         changes
     */
    @NotNull
    private PartedDocument.Saved applyParts(@NotNull final Guarded guarded,
                                            @NotNull final DocumentDefinition<?> definition,
                                            @Nullable final JsonNode headAfter,
                                            @NotNull final Map<String, PartRow> before,
                                            @NotNull final Map<String, JsonNode> after,
                                            @NotNull final ContentChangeKind kind,
                                            final boolean journaled,
                                            @Nullable final String saveId,
                                            @NotNull final UserEntity user) {
        final DocumentEntity document = guarded.document();
        final JsonNode headBefore = read(document.content());
        final boolean headChanged = headAfter != null && !headAfter.equals(headBefore);
        final List<DocumentChange> changes = new ArrayList<>(headChanged ? DocumentChanges.head(headBefore,
                headAfter) : List.of());
        changes.addAll(DocumentChanges.parts(before, after, (stored, content) -> stored.content() != null
                && PartedStorage.sameContent(write(content), stored.content())));
        this.checkChanges(guarded, changes);
        boolean partsChanged = false;
        for (final Map.Entry<String, JsonNode> entry : after.entrySet()) {
            final PartRow stored = before.get(entry.getKey());
            partsChanged |= entry.getValue() == null ? stored != null
                    : stored == null || !PartedStorage.sameContent(write(entry.getValue()),
                    Objects.requireNonNull(stored.content()));
        }
        if (journaled) {
            // Whatever a save outside the live channel touched, migrations stored under the lock included, the people
            // who have the document open read those parts again once the save committed.
            final List<String> keys = new ArrayList<>(after.keySet());
            keys.add(PartState.HEAD);
            this.events.publishEvent(new DocumentsChanged(List.of(document.id()), keys));
        }
        if (!headChanged && !partsChanged) {
            final List<PartRow> unchanged = new ArrayList<>();
            for (final String key : new TreeMap<>(after).keySet()) {
                final PartRow stored = before.get(key);
                unchanged.add(stored == null ? PartRow.removal(key, 0) : stored);
            }
            // A head migrated under the lock is stored even when the save changes nothing else.
            return new PartedDocument.Saved(this.documents.saveAndFlush(document), headAfter,
                    PartedDocument.Part.of(unchanged));
        }
        final Instant now = this.clock.instant();
        final long revision = document.version() + 1;
        document.saveParts(headChanged ? write(headAfter) : null, revision, now, user.id());
        document.savedAs(saveId);
        if (headChanged) {
            document.headSavedAs(saveId);
        }
        final DocumentEntity saved = this.documents.saveAndFlush(document);
        if (saved.version() != revision) {
            throw new IllegalStateException("The locked document " + saved.id() + " was saved as version "
                    + saved.version() + " instead of " + revision);
        }
        final Map<String, PartRow> written = this.parted.markSaved(saved, this.parted.write(saved,
                definition.currentVersion().getVersion(), headBefore, headChanged ? headAfter : null, before, after,
                kind, journaled, user, now), saveId);
        this.activity.changed(saved, ChangeKind.UPDATED, user, now);
        return new PartedDocument.Saved(saved, headAfter, PartedDocument.Part.of(written.values()));
    }

    /**
     * Replaces the whole content of a document stored in parts: writes the head if it changed and the parts that
     * were added, changed or removed, and records each of them in the content history.
     *
     * @param document   the document, checked by {@link #replace}
     * @param definition the document type's definition
     * @param canonical  the new whole form in the module's canonical encoding
     * @param kind        why the content changes
     * @param removeParts whether parts that {@code canonical} lacks are removed; {@code false} refuses the replace
     *                    when there are any
     * @param saveId      the id the client gave the save, or {@code null} if it gave none
     * @param user        the acting user, or {@code null} for a change the server makes itself, which records no
     *                    activity and no editor
     * @param guarded     the document with the writer's access, whose scopes the changes are checked against, or
     *                    {@code null} for a change the server makes itself
     * @return the document with the stored whole form
     * @throws ApiException with status 409 {@link ProblemType#VERSION_CONFLICT} if the row changed since it was read,
     *                      {@link ProblemType#PARTS_REMOVED} if {@code canonical} lacks existing parts and
     *                      {@code removeParts} is {@code false}
     * @throws de.splatgames.parison.server.content.document.guard.WriteRefused if the writer may not make one of the
     *                                                                         changes; nothing is stored
     */
    @NotNull
    private DocumentContent replaceParted(@NotNull final DocumentEntity document,
                                          @NotNull final DocumentDefinition<?> definition,
                                          @NotNull final JsonNode canonical,
                                          @NotNull final ContentChangeKind kind,
                                          final boolean removeParts,
                                          @Nullable final String saveId,
                                          @Nullable final UserEntity user,
                                          @Nullable final Guarded guarded) {
        final int current = definition.currentVersion().getVersion();
        final JsonNode headBefore = read(document.content());
        final UUID editor = user == null ? null : user.id();
        final JsonNode headAfter = PartedStorage.headOf(canonical);
        this.parted.requireWhole(document);
        final Map<String, PartRow> before = PartedStorage.byKey(this.parted.read(document, definition, null, false));
        final Map<String, JsonNode> after = new TreeMap<>(PartedStorage.partsOf(canonical));
        final List<String> removed = new ArrayList<>();
        for (final String existing : before.keySet()) {
            if (!after.containsKey(existing)) {
                removed.add(existing);
                after.put(existing, null);
            }
        }
        if (!removed.isEmpty() && !removeParts) {
            Collections.sort(removed);
            throw ApiException.conflict(ProblemType.PARTS_REMOVED, "The content lacks " + removed.size() + " of the "
                    + before.size() + " parts the document has (first " + removed.getFirst() + "), so replacing it "
                    + "would remove them. Save the changed parts with PATCH .../parts");
        }
        final List<DocumentChange> changes = new ArrayList<>(DocumentChanges.head(headBefore, headAfter));
        changes.addAll(DocumentChanges.parts(before, after, (stored, content) -> stored.content() != null
                && PartedStorage.sameContent(write(content), stored.content())));
        this.checkChanges(guarded, changes);
        final Instant now = this.clock.instant();
        final DocumentProgress.Computed measured = this.progress.compute(definition, canonical);
        document.replaceContent(current, write(headAfter), measured.progress(), measured.work(), now, editor);
        document.saveParts(headAfter.equals(headBefore) ? null : write(headAfter), document.version() + 1, now,
                editor);
        document.savedAs(saveId);
        if (!headAfter.equals(headBefore)) {
            document.headSavedAs(saveId);
        }
        final DocumentEntity saved = saveRacing(this.documents, document);
        this.parted.markSaved(saved, this.parted.write(saved, current, headBefore, headAfter, before, after, kind,
                true, user, now), saveId);
        if (user != null) {
            this.activity.changed(saved, ChangeKind.UPDATED, user, now);
        }
        this.events.publishEvent(new DocumentsChanged(List.of(saved.id()), null));
        return new DocumentContent(saved, canonical);
    }

    /**
     * Returns the head of a document stored in parts in the current data version, migrating it in memory.
     *
     * @param document   the document
     * @param definition the document type's definition
     * @return the head in the current data version and canonical encoding
     * @throws ApiException with status 409 {@link ProblemType#DATA_VERSION} if the head is newer than the module, or
     *                      {@link ProblemType#MIGRATION_FAILED} if the migration fails
     */
    @NotNull
    private JsonNode currentHead(@NotNull final DocumentEntity document,
                                 @NotNull final DocumentDefinition<?> definition) {
        final int current = definition.currentVersion().getVersion();
        if (document.dataVersion() > current) {
            throw ApiException.conflict(ProblemType.DATA_VERSION, "The document has data version "
                    + document.dataVersion() + ", but the installed module " + document.moduleId() + " knows versions "
                    + "up to " + current + "; install a newer version of the module");
        }
        if (document.dataVersion() == current) {
            return this.parted.headWithPayloadsMigrated(document, definition, read(document.content()));
        }
        final JsonNode migrated;
        try {
            migrated = this.migrator.migrateHead(definition, read(document.content()), document.dataVersion());
        } catch (final RuntimeException exception) {
            LOG.warn("Migrating the head of document {} from data version {} to {} failed in the module {}",
                    document.id(), document.dataVersion(), current, document.moduleId(), exception);
            throw ApiException.conflict(ProblemType.MIGRATION_FAILED, "Migrating the document from data version "
                    + document.dataVersion() + " to " + current + " failed in the module " + document.moduleId()
                    + "; the server log has the details");
        }
        return this.parted.headWithPayloadsMigrated(document, definition, definition.requireParts()
                .canonicalHead(migrated).getOrThrow(message -> ApiException.conflict(ProblemType.MIGRATION_FAILED,
                        "The module " + document.moduleId() + " migrated the head to data version " + current
                                + ", but the result is not valid: " + message)));
    }

    /**
     * Locks a document for a save of parts and returns it after the access checks.
     *
     * <p>The access rules are checked first, so nobody locks a document they may not see; the entity is then refreshed
     * under the row lock, so it holds the locked row's state, and the access rules are checked again on that state.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the acting user, at least {@code EDITOR}
     * @return the locked document with the access the second check computed
     * @throws ApiException with status 403/404 per the access rules, before and after the lock, and 404 if the document
     *                      was deleted while the lock was awaited
     */
    @NotNull
    private Guarded lockForParts(@NotNull final UUID projectId,
                                 @NotNull final UUID documentId,
                                 @NotNull final UserEntity user) {
        final DocumentEntity document = this.find(projectId, documentId, user, Action.CHANGE);
        try {
            this.entities.refresh(document, LockModeType.PESSIMISTIC_WRITE);
        } catch (final EntityNotFoundException gone) {
            // Deleted, or moved to the trash, while this call waited for the lock.
            throw missing(projectId, documentId);
        }
        // The checks before the lock saw the row as it was; a move into a folder the user may not see or change, a
        // lost membership or a changed rule may have committed while this call waited, so the locked row is checked
        // again.
        final EffectiveAccess access = this.access(projectId, user, ProjectRole.EDITOR);
        final FolderLens lens = access.folders();
        if (!lens.seesDocument(document.folderId(), document.id())) {
            throw missing(projectId, documentId);
        }
        if (access.agent() == null) {
            lens.requireChange(document.folderId());
        }
        final DocumentPlace place = DocumentGuard.place(document);
        this.guard.require(access, place, Action.CHANGE);
        return new Guarded(document, access, place);
    }

    /**
     * Returns the definition of a stored document's type, which must be stored in parts.
     *
     * @param document the document
     * @return the definition
     * @throws ApiException with status 409 {@link ProblemType#MODULE_MISSING} if the type is not installed, 422 if
     *                      it is stored whole
     */
    @NotNull
    private DocumentDefinition<?> partedDefinition(@NotNull final DocumentEntity document) {
        final DocumentDefinition<?> definition = this.installedDefinition(document);
        if (!definition.storedInParts()) {
            throw ApiException.invalid("Documents of the type " + definition.type().id() + " are stored whole; read "
                    + "and save their content instead of parts");
        }
        return definition;
    }

    /**
     * Checks that a document stored in parts may be changed with content of a data version.
     *
     * <p>A head stored in an older data version is migrated on the locked document, to be stored with the save.
     *
     * @param projectId   the project
     * @param document    the locked document
     * @param definition  the document type's definition
     * @param dataVersion the data version of the content to store
     * @throws ApiException with status 409 {@link ProblemType#MODULE_MISSING} if the project turned the module off,
     *                      {@link ProblemType#DATA_VERSION} if the content is not in the module's current data version
     *                      or the stored head is newer, {@link ProblemType#MIGRATION_FAILED} if the head's migration
     *                      fails
     */
    private void requireChangeable(@NotNull final UUID projectId,
                                   @NotNull final DocumentEntity document,
                                   @NotNull final DocumentDefinition<?> definition,
                                   final int dataVersion) {
        if (!this.projects.uses(projectId, document.moduleId())) {
            throw ApiException.conflict(ProblemType.MODULE_MISSING, "The module " + document.moduleId() + " is turned "
                    + "off in this project; turn it on to change the document");
        }
        final int current = definition.currentVersion().getVersion();
        if (document.dataVersion() != current) {
            final JsonNode head = this.currentHead(document, definition);
            final DocumentProgress.Computed measured = this.progress.compute(definition, head);
            document.migrateContent(current, write(head), measured.progress(), measured.work(),
                    this.clock.instant());
            this.references.indexParts(document, head, Map.of(), false);
        }
        if (dataVersion != current) {
            throw ApiException.conflict(ProblemType.DATA_VERSION, "The content is in data version " + dataVersion
                    + ", but the installed module " + document.moduleId() + " has data version " + current
                    + "; reload the editor, and migrate unsaved content before saving it");
        }
    }

    /**
     * Checks the keys of a request.
     *
     * @param keys    the keys
     * @param maximum the most keys the request may name
     * @param what    the request, for the message
     * @return the keys in their order, each once
     * @throws ApiException with status 422 if a key is malformed or there are too many
     */
    @NotNull
    private static List<String> requireKeys(@NotNull final List<String> keys,
                                            final int maximum,
                                            @NotNull final String what) {
        if (keys.size() > maximum) {
            throw ApiException.invalid("A " + what + " names at most " + maximum + " parts; this one names "
                    + keys.size() + ". Split it into several calls");
        }
        for (final String key : keys) {
            final String problem = PartKey.problem(key);
            if (problem != null) {
                throw ApiException.invalid("The part key \"" + key + "\" is not valid: " + problem);
            }
        }
        return List.copyOf(new LinkedHashSet<>(keys));
    }

    /**
     * Checks a part with its kind's codec and its size.
     *
     * @param parts   the document type's parts
     * @param key     the part's key
     * @param content the part's content
     * @return the canonical content
     * @throws ApiException with status 413 if the part is too large, 422 if the module rejects it
     */
    @NotNull
    private static JsonNode checkedPart(@NotNull final DocumentParts<?, ?> parts,
                                        @NotNull final String key,
                                        @NotNull final JsonNode content) {
        final JsonNode canonical = parts.canonicalPart(PartKey.of(key), content).getOrThrow(message ->
                ApiException.invalid("The part " + key + " is not valid: " + message));
        final int bytes = write(canonical).getBytes(StandardCharsets.UTF_8).length;
        if (bytes > PartedDocument.MAX_PART_BYTES) {
            throw ApiException.tooLarge("The part " + key + " has " + bytes + " bytes; a part has at most "
                    + PartedDocument.MAX_PART_BYTES + ". Split it into smaller parts");
        }
        return canonical;
    }

    /**
     * Returns a document of a project after checking that the actor may take an action on it.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the acting user
     * @param action     the action
     * @return the document
     * @throws ApiException with status 403/404 per the project access rules, or 404 if the document does not exist
     * @see #guarded(UUID, UUID, UserEntity, Action)
     */
    @NotNull
    private DocumentEntity find(@NotNull final UUID projectId,
                                @NotNull final UUID documentId,
                                @NotNull final UserEntity user,
                                @NotNull final Action action) {
        return this.guarded(projectId, documentId, user, action).document();
    }

    /**
     * Returns a document the actor writes, with whether the write is delegated.
     *
     * <p>A person who may read but not change a document may still write it when its type lets other documents
     * govern some of its places: the write is then delegated, and every change it makes must lie in a place governed
     * by a document the person may change. Agents never write by delegation, so an agent's mode and grant decide all
     * of its writes.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the acting user
     * @return the document with the access, and for a delegated write the refusal the person's own access gave
     * @throws ApiException as {@link #guarded(UUID, UUID, UserEntity, Action)} does for {@link Action#CHANGE}, unless
     *                      the write may be delegated
     */
    @NotNull
    private Writable writable(@NotNull final UUID projectId,
                              @NotNull final UUID documentId,
                              @NotNull final UserEntity user) {
        try {
            return new Writable(this.guarded(projectId, documentId, user, Action.CHANGE), null);
        } catch (final ApiException refused) {
            if (refused.status().value() != HttpStatus.FORBIDDEN.value()) {
                throw refused;
            }
            final Guarded reading = this.guarded(projectId, documentId, user, Action.READ);
            final boolean editor = reading.access().role().filter(role -> role.includes(ProjectRole.EDITOR))
                    .isPresent();
            if (reading.access().agent() != null || !editor
                    || !DocumentWriteRules.delegates(this.installedDefinition(reading.document()))) {
                throw refused;
            }
            return new Writable(reading, refused);
        }
    }

    /**
     * Returns a document of a project with the actor's access, after checking that the actor may take an action on
     * it.
     *
     * <p>The checks keep the order and the answers they always had: no way into the project reads as an absent
     * project, a role below {@code VIEWER} (reading) or {@code EDITOR} (anything else) is {@code 403}, a document in a
     * folder the actor does not see reads as absent, a folder a person may not change is {@code 403}. Then the
     * actor's {@link EffectiveAccess} decides as well: a document of a module the actor may not read reads as absent,
     * an action its module rules or its grant leave out is {@code 403}.
     *
     * @param projectId  the project
     * @param documentId the document
     * @param user       the acting user
     * @param action     the action
     * @return the document with the access
     * @throws ApiException with status 403/404 per the project access rules, or 404 if the document does not exist
     */
    @NotNull
    private Guarded guarded(@NotNull final UUID projectId,
                            @NotNull final UUID documentId,
                            @NotNull final UserEntity user,
                            @NotNull final Action action) {
        final EffectiveAccess access = this.access(projectId, user, action == Action.READ ? ProjectRole.VIEWER
                : ProjectRole.EDITOR);
        final DocumentEntity document = this.documents.findByIdAndProjectId(documentId, projectId)
                .orElseThrow(() -> missing(projectId, documentId));
        final FolderLens lens = access.folders();
        if (!lens.seesDocument(document.folderId(), document.id())) {
            throw missing(projectId, documentId);
        }
        if (action != Action.READ && access.agent() == null) {
            lens.requireChange(document.folderId());
        }
        final DocumentPlace place = DocumentGuard.place(document);
        this.guard.require(access, place, action);
        return new Guarded(document, access, place);
    }

    /**
     * Returns the access of whoever acts for a user on a project, after checking their role.
     *
     * @param projectId the project
     * @param user      the acting user
     * @param minimum   the role the action needs
     * @return the access
     * @throws ApiException with status 404 if the actor cannot reach the project, 403 below {@code minimum}
     */
    @NotNull
    private EffectiveAccess access(@NotNull final UUID projectId,
                                   @NotNull final UserEntity user,
                                   @NotNull final ProjectRole minimum) {
        final EffectiveAccess access = this.guard.access(projectId, user);
        final ProjectRole role = access.role().orElseThrow(() -> ApiException.notFound("Project " + projectId
                + " does not exist"));
        if (!role.includes(minimum)) {
            throw ApiException.forbidden("This needs the role " + minimum + " in the project; you are " + role);
        }
        return access;
    }

    /**
     * Checks the changes a write is about to store against the writer's scopes.
     *
     * @param guarded the document with the writer's access, or {@code null} for a change the server makes itself
     * @param changes the changes
     * @throws de.splatgames.parison.server.content.document.guard.WriteRefused if one of them is not allowed
     */
    private void checkChanges(@Nullable final Guarded guarded, @NotNull final List<DocumentChange> changes) {
        if (guarded != null) {
            this.guard.check(guarded.access(), guarded.place(), changes);
        }
    }

    /**
     * Describes a document that does not exist, or that the user may not see; both read the same.
     *
     * @param projectId  the project
     * @param documentId the document
     * @return the exception, with status 404
     */
    @NotNull
    private static ApiException missing(@NotNull final UUID projectId, @NotNull final UUID documentId) {
        return ApiException.notFound("Project " + projectId + " has no document " + documentId);
    }

    /**
     * Returns a name that no document of a folder has, with a number added where needed.
     *
     * <p>An archive written before names were unique across types may hold two documents of one name; the second is
     * imported with a number added rather than refused.
     *
     * @param projectId the project
     * @param folderId  the folder, or {@code null} for the top of the project
     * @param name      the name wanted
     * @return {@code name}, or {@code name} with the smallest free number from 2 on
     */
    @NotNull
    private String freeIn(@NotNull final UUID projectId, @Nullable final UUID folderId, @NotNull final String name) {
        String candidate = name;
        int number = 2;
        final UUID nobody = new UUID(0L, 0L);
        while (folderId == null
                ? this.documents.existsByProjectIdAndFolderIdIsNullAndNameKeyAndIdNot(projectId,
                        EntryNames.key(candidate), nobody)
                : this.documents.existsByProjectIdAndFolderIdAndNameKeyAndIdNot(projectId, folderId,
                        EntryNames.key(candidate), nobody)) {
            candidate = EntryNames.numbered(name, number);
            number++;
        }
        return candidate;
    }

    /**
     * Returns the definition of a document type of an installed module.
     *
     * @param moduleId the module id text
     * @param typeName the document type name
     * @return the definition
     * @throws ApiException with status 422 if the module is not installed or has no such type
     */
    @NotNull
    public DocumentDefinition<?> definition(@NotNull final String moduleId, @NotNull final String typeName) {
        if (!ModuleId.isValid(moduleId)) {
            throw ApiException.invalid("\"" + moduleId + "\" is not a valid module id");
        }
        return this.registry.find(ModuleId.of(moduleId))
                .flatMap(module -> Objects.requireNonNull(module.definition()).documents().stream()
                        .filter(document -> document.type().name().equals(typeName)).findFirst())
                .orElseThrow(() -> ApiException.invalid("The module " + moduleId + " has no document type \""
                        + typeName + "\" or is not installed"));
    }

    /**
     * Returns the definition of a stored document's type.
     *
     * @param document the document
     * @return the definition
     * @throws ApiException with status 409 {@link ProblemType#MODULE_MISSING} if the module or the type is not
     *                      installed, or the module failed to load
     */
    @NotNull
    private DocumentDefinition<?> installedDefinition(@NotNull final DocumentEntity document) {
        try {
            return this.definition(document.moduleId(), document.typeName());
        } catch (final ApiException exception) {
            throw ApiException.conflict(ProblemType.MODULE_MISSING, "The document belongs to "
                    + document.moduleId() + ":" + document.typeName()
                    + ", which is not installed on this server; install the module to open it");
        }
    }


    /**
     * Decodes content with the document type's codec and encodes it again.
     *
     * @param <T>        the content type
     * @param definition the document type's definition
     * @param content    the content
     * @return the canonical encoding, or the codec's error
     */
    @NotNull
    private static <T> DataResult<JsonNode> canonical(@NotNull final DocumentDefinition<T> definition,
                                                      @NotNull final JsonNode content) {
        final Codec<T> codec = definition.codec();
        return codec.parse(JsonNodeOps.INSTANCE, content)
                .flatMap(value -> codec.encodeStart(JsonNodeOps.INSTANCE, value));
    }

    /**
     * Checks that a document still has the version a change is based on.
     *
     * @param document the document
     * @param version  the expected version
     * @throws ApiException with status 409 {@link ProblemType#VERSION_CONFLICT} if the document changed since
     */
    private static void requireVersion(@NotNull final DocumentEntity document, final long version) {
        if (document.version() != version) {
            throw Names.outdated(ApiException.conflict(ProblemType.VERSION_CONFLICT, "The document was changed in "
                    + "the meantime (version " + document.version() + ", expected " + version + "); reload it and "
                    + "try again"), document.version(), document.saveId());
        }
    }

    /**
     * Describes the head or a part as it is, for the refusal of a save that was based on an older revision of it.
     *
     * @param revision its revision, 0 for a part that does not exist
     * @param saveId   the id of the save that wrote it last, or {@code null}
     * @return the members {@code revision} and, when there is one, {@code saveId}
     */
    @NotNull
    private static Map<String, Object> stateOf(final long revision, @Nullable final String saveId) {
        final Map<String, Object> state = new LinkedHashMap<>();
        state.put("revision", revision);
        if (saveId != null) {
            state.put("saveId", saveId);
        }
        return state;
    }

    /**
     * Announces that the content of a document kept whole was stored: at once to whoever stores something together
     * with it, and to everyone else once the transaction committed.
     *
     * <p>A document kept in parts is announced by {@link PartedStorage} when it writes the parts.
     *
     * @param saved  the stored document
     * @param before its content until now, in the current data version, or {@code null} if it is new or was replaced
     *               by another state
     * @param userId the person who stored it, or {@code null} if the platform did on its own
     */
    private void stored(@NotNull final DocumentEntity saved, @Nullable final JsonNode before,
                        @Nullable final UUID userId) {
        this.events.publishEvent(new DocumentWritten(saved.projectId(), saved.id(), saved.moduleId(),
                saved.typeName(), before, userId));
        new DocumentStored(saved.projectId(), saved.id(), saved.moduleId(), saved.typeName(), saved.version())
                .publishAfterCommit(this.events);
    }

    /**
     * Stores a changed document, reporting a lost race against a concurrent change as a version conflict.
     *
     * <p>{@link #requireVersion} sees only the version this transaction read; a change committed in between is caught
     * by the optimistic lock when the row is written, and the client reacts to it exactly like to an outdated
     * version: it re-reads, merges and saves again.
     *
     * @param documents the repository
     * @param document  the changed document
     * @return the stored document
     * @throws ApiException with status 409 {@link ProblemType#VERSION_CONFLICT} if the row changed since it was read
     */
    @NotNull
    private static DocumentEntity saveRacing(@NotNull final DocumentRepository documents,
                                             @NotNull final DocumentEntity document) {
        try {
            return documents.saveAndFlush(document);
        } catch (final ObjectOptimisticLockingFailureException exception) {
            throw ApiException.conflict(ProblemType.VERSION_CONFLICT, "The document was changed by someone else at "
                    + "the same time; reload it and try again");
        }
    }

    /**
     * Parses stored JSON text.
     *
     * @param text the stored text
     * @return the tree
     * @throws IllegalStateException if the stored text is not JSON, which means the database was changed by hand
     */
    @NotNull
    private static JsonNode read(@NotNull final String text) {
        try {
            return MAPPER.readTree(text);
        } catch (final JacksonException exception) {
            throw new IllegalStateException("A stored document is not valid JSON", exception);
        }
    }

    /**
     * Writes a tree as compact JSON text.
     *
     * @param tree the tree
     * @return the text
     */
    @NotNull
    private static String write(@NotNull final JsonNode tree) {
        return MAPPER.writeValueAsString(tree);
    }

    /**
     * A document a write may change, with whether the write is delegated.
     *
     * @param guarded the document with the writer's access
     * @param denied  for a delegated write, the refusal the writer's own access to the document gave: only places
     *                governed by documents they may change may change, and a write that changes none of them is
     *                answered with this refusal; {@code null} when the writer may change the document itself
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Writable(@NotNull Guarded guarded, @Nullable ApiException denied) {
    }

    /**
     * A document with the access of the actor who reads or writes it, as the checks computed them.
     *
     * @param document the document
     * @param access   the actor's access to its project
     * @param place    where the document sits
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Guarded(@NotNull DocumentEntity document,
                           @NotNull EffectiveAccess access,
                           @NotNull DocumentPlace place) {
    }

    /**
     * A document that turning modules on would create: the one document of a type the project holds once.
     *
     * @param module the module id
     * @param type   the document type name
     * @param name   the name it gets, free in its folder
     * @param folder the folder it goes into, or {@code null} for the top of the project
     * @author Erik Pförtner
     * @since 0.1.0
     */
    public record PlannedOne(
            @NotNull String module, @NotNull String type, @NotNull String name, @Nullable UUID folder) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code module}, {@code type} or {@code name} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public PlannedOne {
            Objects.requireNonNull(module, "module");
            Objects.requireNonNull(type, "type");
            Objects.requireNonNull(name, "name");
        }
    }

    /**
     * Content brought forward to the current data version of its document type.
     *
     * @param content     the content in the module's canonical encoding
     * @param dataVersion the data version of {@code content}, the module's current one
     * @author Erik Pförtner
     * @since 0.1.0
     * @see DocumentService#migrate(UUID, UUID, JsonNode, Integer, UserEntity)
     */
    public record MigratedContent(@NotNull JsonNode content, int dataVersion) {

        /**
         * Validates the components.
         *
         * @throws NullPointerException if {@code content} is {@code null}
         */
        @SuppressWarnings("RequireJavadocComplete")
        public MigratedContent {
            Objects.requireNonNull(content, "content");
        }
    }

    /**
     * What a live edit sees of the locked document: the declaration, the head, and reads of parts that are remembered
     * as the save's state before.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private final class LiveContext implements LivePartsEdit.Context {

        /**
         * The locked document.
         */
        @NotNull
        private final DocumentEntity document;

        /**
         * The document type's definition.
         */
        @NotNull
        private final DocumentDefinition<?> definition;

        /**
         * The declaration of the parts.
         */
        @NotNull
        private final DocumentParts<?, ?> parts;

        /**
         * The head in the current data version.
         */
        @NotNull
        private final JsonNode head;

        /**
         * Every part read, by key; a removal row for an absent part.
         */
        @NotNull
        private final Map<String, PartRow> read;

        /**
         * The head the edit wrote, or {@code null} if it leaves the head.
         */
        @Nullable
        private JsonNode written;

        /**
         * The acting person.
         */
        @NotNull
        private final UserEntity user;

        /**
         * Creates the context.
         *
         * @param document   the locked document
         * @param definition the document type's definition
         * @param parts      the declaration of the parts
         * @param head       the head in the current data version
         * @param read       collects every part read
         * @param user       the acting person
         */
        LiveContext(@NotNull final DocumentEntity document,
                    @NotNull final DocumentDefinition<?> definition,
                    @NotNull final DocumentParts<?, ?> parts,
                    @NotNull final JsonNode head,
                    @NotNull final Map<String, PartRow> read,
                    @NotNull final UserEntity user) {
            this.document = document;
            this.definition = definition;
            this.parts = parts;
            this.head = head;
            this.read = read;
            this.user = user;
        }

        /**
         * Returns the declaration of the document type's parts.
         *
         * @return the declaration
         */
        @NotNull
        @Override
        public DocumentParts<?, ?> parts() {
            return this.parts;
        }

        /**
         * Returns the head in the current data version.
         *
         * @return the head
         */
        @NotNull
        @Override
        public JsonNode head() {
            return this.head;
        }

        /**
         * Returns the document's version as it was locked.
         *
         * @return the version
         */
        @Override
        public long version() {
            return this.document.version();
        }

        /**
         * Reads parts under the lock and remembers what they held.
         *
         * @param keys the keys
         * @return the content of the parts that exist
         */
        @NotNull
        @Override
        public Map<String, JsonNode> read(@NotNull final Collection<String> keys) {
            return DocumentService.this.readLive(this.document, this.definition, keys, this.read);
        }

        /**
         * Finds the parts somebody else wrote since a version, under the document's lock.
         *
         * @param keys the keys
         * @param seen the version
         * @return the keys of those parts
         */
        @NotNull
        @Unmodifiable
        @Override
        public Set<String> contested(@NotNull final Collection<String> keys, final long seen) {
            return DocumentService.this.parted.contested(this.document.id(), keys, seen, this.user.id(),
                    DocumentService.this.clock.instant());
        }

        /**
         * Returns the states of one part since a version, read under the document's lock.
         *
         * @param key   the key
         * @param seen  the version
         * @param limit the most states to load
         * @return the states
         */
        @NotNull
        @Unmodifiable
        @Override
        public List<State> later(@NotNull final String key, final long seen, final int limit) {
            return DocumentService.this.parted.later(this.document.id(), key, seen, this.user.id(),
                    this.definition.currentVersion().getVersion(), DocumentService.this.clock.instant(), limit);
        }

        /**
         * Lists the keys with a prefix.
         *
         * @param prefix the prefix
         * @return the keys, sorted
         */
        @NotNull
        @Override
        public List<String> keys(@NotNull final String prefix) {
            return DocumentService.this.keysWith(this.document.id(), prefix);
        }

        /**
         * Remembers the head to store with the edit's parts.
         *
         * @param head the head after the edit
         */
        @Override
        public void writeHead(@NotNull final JsonNode head) {
            this.written = Objects.requireNonNull(head, "head");
        }

        /**
         * Tells whether a document the acting person sees refers to a target.
         *
         * <p>The reference index is read as it stands, without a lock on the referring documents: the delete guard is a
         * safeguard against accidental deletion, and a referring save that commits at the same moment may add its use
         * just after this check.
         *
         * @param kind    the reference kind's id
         * @param target  the target id
         * @param leaving the stable ids of this document's objects the edit deletes
         * @return {@code true} if such a document exists
         */
        @Override
        public boolean referenced(@NotNull final String kind,
                                  @NotNull final String target,
                                  @NotNull final Set<String> leaving) {
            return DocumentService.this.references.usedIn(DocumentService.this.folders.lens(
                    this.document.projectId(), this.user), this.document.projectId(), kind, target,
                    this.document.id(), leaving);
        }
    }
}
