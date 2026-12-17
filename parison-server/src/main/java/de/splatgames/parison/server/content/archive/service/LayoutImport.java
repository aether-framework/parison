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

package de.splatgames.parison.server.content.archive.service;

import de.splatgames.aether.datafixers.api.result.DataResult;
import de.splatgames.parison.module.api.ModuleApi;
import de.splatgames.parison.module.api.ModuleDefinition;
import de.splatgames.parison.module.api.ModuleId;
import de.splatgames.parison.module.api.data.JsonNodeOps;
import de.splatgames.parison.module.api.document.DocumentDefinition;
import de.splatgames.parison.module.api.document.DocumentType;
import de.splatgames.parison.module.api.document.ProjectLanguages;
import de.splatgames.parison.module.api.format.DocumentFormat;
import de.splatgames.parison.module.api.format.FileSet;
import de.splatgames.parison.module.api.format.FormatContext;
import de.splatgames.parison.module.api.format.ProjectDocument;
import de.splatgames.parison.module.api.format.ProjectDocuments;
import de.splatgames.parison.server.common.files.TemporaryFile;
import de.splatgames.parison.server.common.files.TemporaryFiles;
import de.splatgames.parison.server.common.ids.OrderedIds;
import de.splatgames.parison.server.common.names.PathProblem;
import de.splatgames.parison.server.common.web.ApiException;
import de.splatgames.parison.server.common.web.ProblemType;
import de.splatgames.parison.server.content.archive.dto.ArchiveViews;
import de.splatgames.parison.server.content.archive.dto.LayoutViews;
import de.splatgames.parison.server.content.asset.persistence.PendingFileStore;
import de.splatgames.parison.server.content.asset.service.PendingFiles;
import de.splatgames.parison.server.content.blob.service.BlobService;
import de.splatgames.parison.server.content.document.rules.persistence.KeyStore;
import de.splatgames.parison.server.content.document.rules.service.DocumentKeys;
import de.splatgames.parison.server.content.document.service.DocumentService;
import de.splatgames.parison.server.identity.account.persistence.UserEntity;
import de.splatgames.parison.server.platform.modules.loading.InstalledModule;
import de.splatgames.parison.server.platform.modules.loading.ModuleRegistry;
import de.splatgames.parison.server.platform.settings.service.ServerSettings;
import de.splatgames.parison.server.workspace.project.persistence.ProjectEntity;
import de.splatgames.parison.server.workspace.project.service.ProjectLanguageStore;
import de.splatgames.parison.server.workspace.project.service.ProjectService;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.JsonNode;

/**
 * Brings a directory layout from elsewhere, such as a game repository's directories, into a new project: first a
 * preview of what it would become, then the import.
 *
 * <h2>Preview</h2>
 * The upload is read within the limits of {@link ForeignUpload} and planned by {@link LayoutPlan}: every file and
 * directory with the modules that recognize it, the folders that appear, conflicts where several modules claim the
 * same file, and files no module recognizes, which are left out unless the person keeps them or a document of the
 * upload names them. Every document the plan would create is read with its format, so a file its module cannot read
 * shows its problem before anything is created. The folders and documents are then planned as an archive import
 * plans them ({@link ArchiveTree#plan}), so names that clash are numbered the same way and a layout beyond the path
 * limits is reported. A project archive exported by Parison is recognized and answered with the kind
 * {@code parison-archive}.
 *
 * <h2>Files and links</h2>
 * Every file and document of the upload has its id before any document is read, and formats read with an
 * {@link ImportPlaces} context: a relative path in a file finds the file or document of the upload at that place, or,
 * for a place in the project without a file, a reserved id that a file later uploaded or moved there takes over
 * ({@link PendingFiles}). After every document is read, each format's
 * linking pass completes its document with the others in view. Every path that found nothing is listed per document
 * in the import's notes.
 *
 * <h2>Import</h2>
 * The import plans the upload again with the same choices and refuses it while a conflict is open, a document cannot
 * be read, or the layout breaks the path limits; otherwise it creates a project owned by the importer, enables the
 * modules that take documents, creates the folders, the files, the reservations of the places documents wait for, and
 * each document through {@link DocumentService#createWithContent(java.util.UUID, java.util.UUID, java.util.UUID,
 * String, String, String, int, JsonNode, java.util.Map, java.util.function.Consumer, UserEntity)} so the module
 * checks it and its references point at the files created, and gives the project the languages its documents work in.
 * Any problem aborts the whole import.
 *
 * <p>Each public method unpacks the upload first, with no transaction and no database connection held, and then
 * plans and writes in a transaction of its own (read-only for the preview). The service is thread-safe.
 *
 * @author Erik Pförtner
 * @since 0.1.0
 */
@Service
public class LayoutImport {

    /**
     * Logs a module that threw while it read files.
     */
    private static final Logger LOG = LoggerFactory.getLogger(LayoutImport.class);

    /**
     * The name of a project when the upload suggests none.
     */
    private static final String DEFAULT_NAME = "Imported files";

    /**
     * The most bytes one document's files may have when a module reads them; a module reads them from memory.
     */
    static final long MAX_DOCUMENT_BYTES = 64L << 20;

    /**
     * The most bytes the modules read from memory in one preview or import, all documents together.
     */
    static final long MAX_READ_BYTES = 256L << 20;

    /**
     * The most problems an import refusal lists.
     */
    private static final int LISTED_PROBLEMS = 10;

    /**
     * The most paths an import note lists for one document; the note counts the rest.
     */
    static final int MAX_LISTED_PATHS = 100;

    /**
     * The installed modules.
     */
    @NotNull
    private final ModuleRegistry registry;

    /**
     * Creates projects and enables modules.
     */
    @NotNull
    private final ProjectService projects;

    /**
     * Plans and creates folders.
     */
    @NotNull
    private final ArchiveTree tree;

    /**
     * Keeps the kept files.
     */
    @NotNull
    private final ArchiveService archives;

    /**
     * Creates documents.
     */
    @NotNull
    private final DocumentService documents;

    /**
     * Stores the project's languages.
     */
    @NotNull
    private final ProjectLanguageStore languages;

    /**
     * Creates the files an upload is unpacked into.
     */
    @NotNull
    private final TemporaryFiles temporary;

    /**
     * The limits of one file.
     */
    @NotNull
    private final ServerSettings settings;

    /**
     * Runs the database side of an import, once the upload is unpacked.
     */
    @NotNull
    private final TransactionTemplate transactions;

    /**
     * Runs the database side of a preview, once the upload is unpacked.
     */
    @NotNull
    private final TransactionTemplate readOnly;

    /**
     * The source of the ids the documents of an upload get before they are read.
     */
    @NotNull
    private final Clock clock;

    /**
     * Reserves the places where documents expect a file the upload does not have.
     */
    @NotNull
    private final PendingFileStore pendingFiles;

    /**
     * Computes the keys of the documents read, so two that a project could not hold together are found in the plan.
     */
    @NotNull
    private final DocumentKeys keys;

    /**
     * Creates the service.
     *
     * @param registry  the installed modules
     * @param projects  creates projects and enables modules
     * @param tree      plans and creates folders
     * @param archives  keeps the kept files
     * @param documents creates documents
     * @param languages stores the project's languages
     * @param temporary creates the files an upload is unpacked into
     * @param settings  the limits of one file
     * @param transactions the transaction manager the database side runs with, once the upload is unpacked
     * @param clock     the source of the ids the documents of an upload get before they are read
     * @param pendingFiles reserves the places where documents expect a file the upload does not have
     * @param keys      computes the keys of the documents read, so two a project cannot hold together are found
     * @throws NullPointerException if an argument is {@code null}
     */
    public LayoutImport(@NotNull final ModuleRegistry registry,
                        @NotNull final ProjectService projects,
                        @NotNull final ArchiveTree tree,
                        @NotNull final ArchiveService archives,
                        @NotNull final DocumentService documents,
                        @NotNull final ProjectLanguageStore languages,
                        @NotNull final TemporaryFiles temporary,
                        @NotNull final ServerSettings settings,
                        @NotNull final PlatformTransactionManager transactions,
                        @NotNull final Clock clock,
                        @NotNull final PendingFileStore pendingFiles,
                        @NotNull final DocumentKeys keys) {
        this.keys = Objects.requireNonNull(keys, "keys");
        this.registry = Objects.requireNonNull(registry, "registry");
        this.projects = Objects.requireNonNull(projects, "projects");
        this.tree = Objects.requireNonNull(tree, "tree");
        this.archives = Objects.requireNonNull(archives, "archives");
        this.documents = Objects.requireNonNull(documents, "documents");
        this.languages = Objects.requireNonNull(languages, "languages");
        this.temporary = Objects.requireNonNull(temporary, "temporary");
        this.settings = Objects.requireNonNull(settings, "settings");
        this.transactions = new TransactionTemplate(Objects.requireNonNull(transactions, "transactions"));
        this.readOnly = new TransactionTemplate(transactions);
        this.readOnly.setReadOnly(true);
        this.clock = Objects.requireNonNull(clock, "clock");
        this.pendingFiles = Objects.requireNonNull(pendingFiles, "pendingFiles");
    }

    /**
     * Shows what an upload would become.
     *
     * <p>The files of the upload are unpacked into temporary files for the preview and removed before it returns.
     *
     * @param upload  the ZIP
     * @param choices the person's choices by path: a claim's key, {@code keep}, {@code skip} or {@code folder}
     * @return the preview
     * @throws ApiException with status 413 if the upload is too large, 422 if it is not a readable ZIP, breaks a limit
     *                      or has an unsafe entry name
     */
    @NotNull
    public LayoutViews.Preview preview(@NotNull final TemporaryFile upload,
                                       @NotNull final Map<String, String> choices) {
        try (ForeignUpload read = this.read(upload)) {
            return Objects.requireNonNull(this.readOnly.execute(status -> this.preview(read, choices)));
        }
    }

    /**
     * Shows what an unpacked upload would become.
     *
     * @param read    the upload
     * @param choices the person's choices by path
     * @return the preview
     */
    @NotNull
    private LayoutViews.Preview preview(@NotNull final ForeignUpload read, @NotNull final Map<String, String> choices) {
        if (read.parisonArchive()) {
            return new LayoutViews.Preview("parison-archive", read.wrapper(), List.of(), List.of(), List.of(),
                    read.systemFiles(), null, null, List.of(), new LayoutViews.Counts(0, 0, 0, 0));
        }
        final Planned planned = this.plan(read, choices);
        String problem = null;
        String problemType = null;
        List<PathProblem.Place> problemPlaces = List.of();
        try {
            this.tree.plan(planned.manifest());
        } catch (final ApiException refused) {
            problem = refused.getMessage();
            problemType = refused.type() == null ? null : refused.type().uri().toString();
            if (refused.properties().get(PathProblem.PLACES) instanceof final List<?> places) {
                problemPlaces = places.stream().filter(PathProblem.Place.class::isInstance)
                        .map(PathProblem.Place.class::cast).toList();
            }
        }
        int documents = 0;
        int kept = 0;
        int skipped = 0;
        int conflicts = 0;
        final List<LayoutViews.Item> items = new ArrayList<>();
        for (final LayoutPlan.Item item : planned.plan().items()) {
            if (item.choice() == null) {
                conflicts++;
            } else if (LayoutPlan.SKIP.equals(item.choice())) {
                skipped++;
            } else if (LayoutPlan.KEEP.equals(item.choice())) {
                kept++;
            } else {
                documents++;
            }
            items.add(view(item));
        }
        return new LayoutViews.Preview("layout", read.wrapper(), planned.plan().folders(), items,
                read.skipped().stream().map(each -> new LayoutViews.Skipped(each.path(), each.reason())).toList(),
                read.systemFiles(), problem, problemType, problemPlaces,
                new LayoutViews.Counts(documents, kept, skipped, conflicts));
    }

    /**
     * Imports an upload as a new project, as its preview with the same choices shows it.
     *
     * <p>The files of the upload are unpacked into temporary files and removed before the method returns; kept files
     * are streamed from them into the project.
     *
     * @param upload  the ZIP
     * @param name    the project name, or {@code null} for the suggested one
     * @param choices the person's choices by path
     * @param user    the importer, who becomes the owner
     * @return the new project
     * @throws ApiException with status 403 if the person may not create projects, 413 if the upload is too large,
     *                      422 if it is not a readable ZIP, breaks a limit, is a Parison archive
     *                      ({@link ProblemType#PARISON_ARCHIVE}), still has a conflict
     *                      ({@link ProblemType#CHOICE_NEEDED}), has a document its module cannot read, or breaks the
     *                      path limits ({@link ProblemType#PATH_LIMIT})
     */
    @NotNull
    public LayoutViews.Imported importLayout(@NotNull final TemporaryFile upload,
                                             @Nullable final String name,
                                             @NotNull final Map<String, String> choices,
                                             @NotNull final UserEntity user) {
        try (ForeignUpload read = this.read(upload)) {
            if (read.parisonArchive()) {
                throw ApiException.invalid(ProblemType.PARISON_ARCHIVE, "The upload is a project archive exported by "
                        + "Parison; import it with POST /api/v1/projects/import, which restores everything Parison "
                        + "keeps");
            }
            final Planned planned = Objects.requireNonNull(this.readOnly.execute(status -> this.plan(read, choices)));
            final Map<String, BlobService.Blob> kept = this.archives.storeKept(read.files(), planned.manifest()
                    .files().stream().map(ArchiveManifest.File::path).toList());
            return Objects.requireNonNull(this.transactions.execute(status -> this.importLayout(read, planned, kept,
                    name, user)));
        }
    }

    /**
     * Imports an unpacked upload as a new project.
     *
     * @param read    the upload
     * @param planned the plan of the upload with the person's choices, made before the transaction
     * @param stored  the kept files' stored content by path
     * @param name    the project name, or {@code null} for the suggested one
     * @param user    the importer, who becomes the owner
     * @return the new project
     * @throws ApiException as {@link #importLayout(TemporaryFile, String, Map, UserEntity)} does
     */
    @NotNull
    private LayoutViews.Imported importLayout(@NotNull final ForeignUpload read,
                                              @NotNull final Planned planned,
                                              @NotNull final Map<String, BlobService.Blob> stored,
                                              @Nullable final String name,
                                              @NotNull final UserEntity user) {
        final List<String> open = new ArrayList<>();
        final List<String> unreadable = new ArrayList<>();
        for (final LayoutPlan.Item item : planned.plan().items()) {
            if (item.choice() == null) {
                open.add(item.path());
            } else if (!item.problem().isEmpty() && !LayoutPlan.SKIP.equals(item.choice())) {
                unreadable.add(item.path() + ": " + item.problem());
            }
        }
        if (!open.isEmpty()) {
            throw ApiException.invalid(ProblemType.CHOICE_NEEDED, "Several modules recognize " + listed(open)
                    + "; choose which one takes " + (open.size() == 1 ? "it" : "each") + ", or keep or skip it");
        }
        if (!unreadable.isEmpty()) {
            throw ApiException.invalid("Some files cannot be read by the module that recognizes them: "
                    + listed(unreadable) + ". Keep or skip them, or fix them and try again");
        }
        final ArchiveTree.Plan plan = this.tree.plan(planned.manifest());
        final String wanted = name != null && !name.isBlank() ? name
                : Optional.ofNullable(read.wrapper()).orElse(DEFAULT_NAME);
        final ProjectEntity project = this.projects.create(wanted, null, user);
        for (final ArchiveManifest.Module module : planned.manifest().modules()) {
            this.projects.enable(project.id(), module.id(), user);
        }
        final List<ArchiveViews.Note> notes = new ArrayList<>(plan.notes());
        this.tree.create(project, plan, path -> null, user, notes);
        // Files come first, so the documents' references to them, read with the ids of the manifest, find them.
        final Map<UUID, UUID> fileIds = new HashMap<>();
        final Map<String, UUID> filesAt = new HashMap<>();
        for (final ArchiveService.KeptFile file : this.archives.keepFiles(project, plan,
                planned.manifest().files(), stored, user, notes)) {
            fileIds.put(UUID.fromString(file.archived()), file.id());
            filesAt.put(PendingFileStore.keyOf(file.names()), file.id());
        }
        // A place a file of the upload now holds, as the tree compares names, is no place to wait for.
        for (final ArchiveManifest.Pending reservation : planned.manifest().pending()) {
            final List<String> names = List.of(reservation.path().split("/", -1));
            final UUID present = filesAt.get(PendingFileStore.keyOf(names));
            fileIds.put(UUID.fromString(reservation.id()), present != null ? present : this.pendingFiles.reserve(
                    project.id(), UUID.fromString(OrderedIds.next(this.clock)), names));
        }
        final Map<String, String> documentIds = new HashMap<>();
        for (final ArchiveTree.PlannedDocument document : plan.documents()) {
            if (!document.archived().id().equals(document.id().toString())) {
                documentIds.put(document.archived().id(), document.id().toString());
            }
        }
        final Map<String, String> archivedNames = ArchiveService.archivedNames(planned.manifest(), plan);
        final Set<String> languages = new LinkedHashSet<>();
        String source = null;
        for (final ArchiveTree.PlannedDocument document : plan.documents()) {
            final Read content = Objects.requireNonNull(planned.read().get(document.archived().id()));
            this.documents.createWithContent(project.id(), document.id(), document.folder(),
                    document.archived().module(), document.archived().type(), document.name(),
                    document.archived().dataVersion(), content.tree(), fileIds, Map.of(), documentIds,
                    lost -> ArchiveService.noteLeft(lost, content.folder(), document.name(), archivedNames, notes),
                    user);
            if (!content.unresolved().isEmpty()) {
                final List<String> paths = List.copyOf(content.unresolved());
                notes.add(ArchiveViews.Note.unresolved(content.folder(), document.name(),
                        paths.subList(0, Math.min(paths.size(), MAX_LISTED_PATHS)), paths.size()));
            }
            for (final String language : content.languages()) {
                if (source == null) {
                    source = language;
                }
                languages.add(language);
            }
        }
        if (source != null) {
            final List<String> others = new ArrayList<>(languages);
            others.remove(source);
            this.languages.replace(project.id(), ProjectLanguages.of(source, others.toArray(String[]::new)),
                    this.languages.read(project.id()).version(), user);
        }
        return new LayoutViews.Imported(project.id(), project.name(), plan.documents().size(), plan.folders().size(),
                planned.manifest().files().size(), notes);
    }

    /**
     * Unpacks an upload into temporary files, within the limits.
     *
     * @param upload the ZIP
     * @return the unpacked upload, which the caller closes
     * @throws ApiException with status 413 if the upload is too large, 422 if it is not a readable ZIP, breaks a limit
     *                      or has an unsafe entry name
     */
    @NotNull
    private ForeignUpload read(@NotNull final TemporaryFile upload) {
        if (upload.size() > ArchiveService.MAX_ARCHIVE_BYTES) {
            throw ApiException.tooLarge("The upload is larger than " + ArchiveService.MAX_ARCHIVE_BYTES + " bytes");
        }
        return ForeignUpload.read(upload, ForeignUpload.Budget.forFiles(this.settings.fileLimits().fileBytes()),
                this.temporary);
    }

    /**
     * Plans an upload, reads every document it would create, and describes the plan as an archive manifest.
     *
     * @param upload  the upload
     * @param choices the person's choices
     * @return the plan with the problems reading found, its manifest and the read contents
     */
    @NotNull
    private Planned plan(@NotNull final ForeignUpload upload, @NotNull final Map<String, String> choices) {
        final Map<String, List<DocumentDefinition<?>>> modules = new LinkedHashMap<>();
        for (final InstalledModule module : this.registry.active()) {
            final ModuleDefinition definition = Objects.requireNonNull(module.definition());
            modules.put(definition.id().value(), definition.documents());
        }
        LayoutPlan plan = LayoutPlan.of(upload, LayoutPlan.Recognizer.of(modules, this.registry.contributedFormats()),
                choices);
        // Every file and document gets its id before any document is read, so formats can name them. A file no module
        // recognizes and the person has not chosen for is a candidate: it is kept if a document names it.
        final Map<String, ImportPlaces.Upload> uploads = new LinkedHashMap<>();
        final Set<String> candidates = new LinkedHashSet<>();
        final Map<String, String> documentAt = new LinkedHashMap<>();
        for (final LayoutPlan.Item item : plan.items()) {
            if (!item.problem().isEmpty() || item.directory()) {
                if (item.imported() && item.problem().isEmpty()) {
                    documentAt.put(item.path(), "");
                }
                continue;
            }
            final boolean candidate = !item.imported() && item.claims().isEmpty()
                    && !choices.containsKey(item.path());
            if (candidate) {
                candidates.add(item.path());
            }
            if (candidate || (item.imported() && item.chosen() == null)) {
                uploads.put(item.path(), new ImportPlaces.Upload(UUID.randomUUID(), item.name(),
                        Objects.requireNonNull(upload.files().get(item.path()))));
            } else if (item.imported()) {
                documentAt.put(item.path(), "");
            }
        }
        // The import orders documents by id, so the ids are handed out in ascending order, in the order of the plan.
        final List<String> ids = new ArrayList<>();
        for (int count = 0; count < documentAt.size(); count++) {
            ids.add(OrderedIds.next(this.clock));
        }
        ids.sort(Comparator.naturalOrder());
        final Iterator<String> next = ids.iterator();
        documentAt.replaceAll((path, none) -> next.next());
        final ImportPlaces places = new ImportPlaces(uploads, documentAt, this.settings.fileLimits());
        final Map<String, LayoutPlan.Item> failed = new HashMap<>();
        final List<Read> reads = new ArrayList<>();
        long readBytes = 0;
        for (final LayoutPlan.Item item : plan.items()) {
            final LayoutPlan.Claim claim = item.chosen();
            if (!item.imported() || !item.problem().isEmpty() || claim == null) {
                continue;
            }
            final String tooLarge = readProblem(item.size(), readBytes, MAX_DOCUMENT_BYTES, MAX_READ_BYTES);
            if (tooLarge != null) {
                failed.put(item.path(), item.withProblem(tooLarge));
                continue;
            }
            readBytes += item.size();
            final LayoutPlan.Recognizer recognizer = claim.recognizer();
            final FileSet files = item.directory() ? directoryFiles(upload, item.path())
                    : FileSet.builder().add(recognizer.shape().path().orElseThrow(),
                    content(Objects.requireNonNull(upload.files().get(item.path())))).build();
            final String place = item.directory() ? item.path() : item.folder();
            final Set<String> unresolved = new LinkedHashSet<>();
            final Set<String> named = new LinkedHashSet<>();
            final ReadResult result = readNew(recognizer, files, item.path(), places.context(ProjectDocuments.none(),
                    place, unresolved, named));
            if (result.problem() != null) {
                failed.put(item.path(), item.withProblem(result.problem()));
                continue;
            }
            reads.add(new Read(Objects.requireNonNull(documentAt.get(item.path())), item, recognizer,
                    Objects.requireNonNull(result.tree()), result.languages(), place, unresolved, named));
        }
        // The linking pass: every document is read, so each format can complete its document from the others.
        final ProjectDocuments imported = new ImportedDocuments(reads);
        final List<Read> linked = new ArrayList<>();
        for (final Read read : reads) {
            final Set<ModuleId> own = new LinkedHashSet<>(List.of(ModuleId.of(read.recognizer().module()),
                    ModuleId.of(read.recognizer().reader())));
            final ReadResult result = link(read, places.context(new ArchiveService.OwnDocuments(imported, own),
                    read.place(), read.unresolved(), read.named()));
            if (result.problem() != null) {
                failed.put(read.item().path(), read.item().withProblem(result.problem()));
                continue;
            }
            linked.add(read.with(Objects.requireNonNull(result.tree()), result.languages()));
        }
        this.refuseClashes(linked, failed);
        // Only documents that were read and linked keep the files they name; a failed one refuses the import anyway.
        final Set<String> named = new LinkedHashSet<>();
        linked.forEach(read -> named.addAll(read.named()));
        named.retainAll(candidates);
        plan = plan.with(failed).keeping(named);
        final Map<String, String> folderIds = new LinkedHashMap<>();
        final List<ArchiveManifest.Folder> manifestFolders = new ArrayList<>();
        for (final String folder : plan.foldersTopDown()) {
            final String id = "folder-" + (folderIds.size() + 1);
            folderIds.put(folder, id);
            final String parent = LayoutPlan.parentOf(folder);
            manifestFolders.add(new ArchiveManifest.Folder(id, parent.isEmpty() ? Optional.empty()
                    : Optional.of(Objects.requireNonNull(folderIds.get(parent))), LayoutPlan.nameOf(folder), folder));
        }
        final List<ArchiveManifest.File> manifestKept = new ArrayList<>();
        for (final LayoutPlan.Item item : plan.items()) {
            if (item.imported() && item.problem().isEmpty() && item.chosen() == null) {
                manifestKept.add(new ArchiveManifest.File(Objects.requireNonNull(uploads.get(item.path())).id()
                        .toString(), item.name(), folderOf(item, folderIds), item.path()));
            }
        }
        final Map<String, Read> byId = new LinkedHashMap<>();
        final List<ArchiveManifest.Document> manifestDocuments = new ArrayList<>();
        final Map<String, String> moduleVersions = new LinkedHashMap<>();
        for (final Read read : linked) {
            byId.put(read.id(), read);
            final LayoutPlan.Recognizer recognizer = read.recognizer();
            final DocumentDefinition<?> definition = recognizer.definition();
            manifestDocuments.add(new ArchiveManifest.Document(read.id(), recognizer.module(),
                    definition.type().name(), read.item().name(), folderOf(read.item(), folderIds),
                    definition.currentVersion().getVersion(), Optional.of(recognizer.name()), List.of()));
            // The module that recognized a file is turned on with the type's, so the project can write it out again.
            for (final String module : new LinkedHashSet<>(List.of(recognizer.module(), recognizer.reader()))) {
                moduleVersions.computeIfAbsent(module, key -> this.registry.find(ModuleId.of(key))
                        .map(installed -> Objects.requireNonNull(installed.manifest()).version().toString())
                        .orElse("unknown"));
            }
        }
        final List<ArchiveManifest.Module> manifestModules = new ArrayList<>();
        moduleVersions.forEach((module, version) -> manifestModules.add(new ArchiveManifest.Module(module, version)));
        final List<ArchiveManifest.Pending> manifestPending = new ArrayList<>();
        places.pending().forEach((path, id) -> manifestPending.add(new ArchiveManifest.Pending(id.toString(), path)));
        manifestPending.sort(Comparator.comparing(ArchiveManifest.Pending::path));
        final ArchiveManifest manifest = new ArchiveManifest(ArchiveManifest.FORMAT_VERSION,
                ModuleApi.version().toString(), DEFAULT_NAME, Optional.empty(), false, manifestModules,
                manifestFolders, manifestDocuments, manifestKept, manifestPending);
        return new Planned(plan, manifest, byId);
    }

    /**
     * Returns the manifest's id of the folder an item lands in.
     *
     * @param item      the item
     * @param folderIds the manifest's folder ids by path
     * @return the id, empty at the top
     */
    @NotNull
    private static Optional<String> folderOf(@NotNull final LayoutPlan.Item item,
                                             @NotNull final Map<String, String> folderIds) {
        return item.folder().isEmpty() ? Optional.empty()
                : Optional.of(Objects.requireNonNull(folderIds.get(item.folder())));
    }

    /**
     * Collects the files below a directory of the upload, with paths relative to it.
     *
     * @param upload    the upload
     * @param directory the directory's path
     * @return the files
     */
    @NotNull
    private static FileSet directoryFiles(@NotNull final ForeignUpload upload, @NotNull final String directory) {
        final FileSet.Builder files = FileSet.builder();
        LayoutPlan.below(upload, directory).forEach((path, file) -> files.add(path, content(file)));
        return files.build();
    }

    /**
     * Reads an unpacked file whole, for a format that reads it; the upload's budget has bounded its size already.
     *
     * @param file the file
     * @return its bytes
     */
    @NotNull
    private static byte[] content(@NotNull final TemporaryFile file) {
        return file.bytes(Integer.MAX_VALUE);
    }

    /**
     * Reads files into a new document with a recognizing format.
     *
     * @param recognizer the format
     * @param files      the files
     * @param path       the path in the upload, for the log
     * @param context    the files and documents of the upload, from the place of the files
     * @return the content, or the problem
     */
    @NotNull
    private static ReadResult readNew(@NotNull final LayoutPlan.Recognizer recognizer,
                                      @NotNull final FileSet files,
                                      @NotNull final String path,
                                      @NotNull final FormatContext context) {
        try {
            return typedRead(recognizer.definition(), recognizer.format(), files, context);
        } catch (final RuntimeException | LinkageError exception) {
            LOG.warn("The format {} of {} from {} failed while it read {}", recognizer.name(),
                    recognizer.definition().type().id(), recognizer.reader(), path, exception);
            return new ReadResult(null, List.of(), "The module " + recognizer.reader() + " failed while it read the "
                    + "file; the server log has the details");
        }
    }

    /**
     * Reads files into a new document and encodes it, keeping the types together.
     *
     * @param <T>        the content type
     * @param definition the document type
     * @param format     the format, one of the type's
     * @param files      the files
     * @param context    the files and documents of the upload
     * @return the content, or the format's problem
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <T> ReadResult typedRead(@NotNull final DocumentDefinition<T> definition,
                                            @NotNull final DocumentFormat<?> format,
                                            @NotNull final FileSet files,
                                            @NotNull final FormatContext context) {
        return encoded(definition, ((DocumentFormat<T>) format).readNew(files, definition.newContent(), context));
    }

    /**
     * Completes a document read from files with its format's linking pass.
     *
     * @param read    the document as read
     * @param context the documents, files and links of the upload, from the place of the document's files
     * @return the completed content, or the problem
     */
    @NotNull
    private static ReadResult link(@NotNull final Read read, @NotNull final FormatContext context) {
        final LayoutPlan.Recognizer recognizer = read.recognizer();
        try {
            return typedLink(recognizer.definition(), recognizer.format(), read.tree(), context);
        } catch (final RuntimeException | LinkageError exception) {
            LOG.warn("The format {} of {} from {} failed while it linked {}", recognizer.name(),
                    recognizer.definition().type().id(), recognizer.reader(), read.item().path(), exception);
            return new ReadResult(null, List.of(), "The module " + recognizer.reader() + " failed while it linked "
                    + "the file to the others; the server log has the details");
        }
    }

    /**
     * Decodes a read document, runs its format's linking pass and encodes it again, keeping the types together.
     *
     * @param <T>        the content type
     * @param definition the document type
     * @param format     the format, one of the type's
     * @param tree       the content as read
     * @param context    the documents, files and links of the upload
     * @return the completed content, or the format's problem
     */
    @NotNull
    @SuppressWarnings("unchecked")
    private static <T> ReadResult typedLink(@NotNull final DocumentDefinition<T> definition,
                                            @NotNull final DocumentFormat<?> format,
                                            @NotNull final JsonNode tree,
                                            @NotNull final FormatContext context) {
        final DataResult<T> decoded = definition.codec().parse(JsonNodeOps.INSTANCE, tree);
        if (decoded.isError() || decoded.result().isEmpty()) {
            return new ReadResult(null, List.of(), "The module cannot read back what it read: "
                    + decoded.error().orElse(""));
        }
        return encoded(definition, ((DocumentFormat<T>) format).link(decoded.result().orElseThrow(), context));
    }

    /**
     * Encodes what a format read.
     *
     * @param <T>        the content type
     * @param definition the document type
     * @param result     what the format answered
     * @return the content with its languages, or the problem
     */
    @NotNull
    private static <T> ReadResult encoded(@NotNull final DocumentDefinition<T> definition,
                                          @NotNull final DataResult<T> result) {
        if (result.isError() || result.result().isEmpty()) {
            return new ReadResult(null, List.of(), result.error().orElse("The module read nothing"));
        }
        final T content = result.result().orElseThrow();
        final DataResult<JsonNode> encoded = definition.codec().encodeStart(JsonNodeOps.INSTANCE, content);
        if (encoded.isError() || encoded.result().isEmpty()) {
            return new ReadResult(null, List.of(), "The module cannot store what it read: "
                    + encoded.error().orElse(""));
        }
        final List<String> languages = definition.worksInLanguages() ? definition.languagesOf(content) : List.of();
        return new ReadResult(encoded.result().orElseThrow(), languages, null);
    }

    /**
     * Tells why a document's files cannot be handed to its module, which reads them from memory.
     *
     * @param size     the bytes of the document's files
     * @param read     the bytes handed to modules so far in this preview or import
     * @param document the most bytes of one document
     * @param total    the most bytes of all documents together
     * @return the problem, or {@code null} if the files may be read
     */
    @Nullable
    static String readProblem(final long size, final long read, final long document, final long total) {
        if (size > document) {
            return "The files have " + size + " bytes, more than the " + document + " bytes a module reads at once; "
                    + "keep or skip them";
        }
        if (read + size > total) {
            return "The documents of this upload have more than " + total + " bytes together, more than the modules "
                    + "read at once; bring them in in parts, or keep or skip some";
        }
        return null;
    }

    /**
     * Turns a planned candidate into its view.
     *
     * @param item the candidate
     * @return the view
     */
    @NotNull
    private static LayoutViews.Item view(@NotNull final LayoutPlan.Item item) {
        final List<LayoutViews.Claim> claims = new ArrayList<>();
        for (final LayoutPlan.Claim claim : item.claims()) {
            final LayoutPlan.Recognizer recognizer = claim.recognizer();
            claims.add(new LayoutViews.Claim(recognizer.key(), recognizer.module(),
                    recognizer.definition().type().name(), recognizer.name()));
        }
        return new LayoutViews.Item(item.path(), item.directory(), item.size(), item.folder(), item.name(), claims,
                item.choice(), item.status().name().toLowerCase(Locale.ROOT),
                item.problem().isEmpty() ? null : item.problem());
    }

    /**
     * Lists some paths for a message.
     *
     * @param paths the paths
     * @return the first ten, joined, with how many more
     */
    @NotNull
    private static String listed(@NotNull final List<String> paths) {
        final List<String> first = paths.subList(0, Math.min(paths.size(), LISTED_PROBLEMS));
        return String.join("; ", first) + (paths.size() > first.size() ? "; and " + (paths.size() - first.size())
                + " more" : "");
    }

    /**
     * A planned upload.
     *
     * @param plan     the plan, with the problems reading found
     * @param manifest the plan as an archive manifest, with every readable document, every file and every place where
     *                 a document expects a file the upload does not have
     * @param read     the documents read, by the manifest's document id
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Planned(@NotNull LayoutPlan plan,
                           @NotNull ArchiveManifest manifest,
                           @NotNull Map<String, Read> read) {
    }

    /**
     * Takes out the documents a project cannot hold next to another one of the upload, and marks them as failed.
     *
     * <p>A type a project holds once may come once; a key a type declares unique, or several types share, may be held
     * by one document. The first document in the order of the plan keeps its place; each later one gets a problem
     * that names the first, so the person leaves one of them out or changes a key before importing. Nothing is
     * renamed or re-keyed on the person's behalf.
     *
     * @param linked the documents read and linked, in the order of the plan; the refused ones are removed
     * @param failed the problems by path; a refused document's problem is added
     */
    private void refuseClashes(@NotNull final List<Read> linked, @NotNull final Map<String, LayoutPlan.Item> failed) {
        final Map<String, String> holders = new HashMap<>();
        final Iterator<Read> each = linked.iterator();
        while (each.hasNext()) {
            final Read read = each.next();
            final DocumentDefinition<?> definition = read.recognizer().definition();
            if (!DocumentKeys.governs(definition)) {
                continue;
            }
            String problem = null;
            final List<String> claimed = new ArrayList<>();
            try {
                for (final KeyStore.Key key : this.keys.keysOf(module -> true, definition, read::tree)) {
                    // The key's space, not the type: types that share a key clash with each other too.
                    final String slot = key.space() + "\n" + key.name() + "\n" + key.value();
                    final String other = holders.get(slot);
                    if (other != null) {
                        problem = DocumentKeys.ONE.equals(key.name())
                                ? "A project has only one " + DocumentKeys.spoken(definition) + ", and \"" + other
                                + "\" is one already. Leave one of them out."
                                : "The " + key.name() + " \"" + key.value() + "\" is taken by \"" + other
                                + "\"; leave one of them out or change the key";
                        break;
                    }
                    claimed.add(slot);
                }
            } catch (final ApiException refused) {
                problem = Objects.requireNonNullElse(refused.getMessage(), "The keys of the document cannot be read");
            }
            if (problem != null) {
                failed.put(read.item().path(), read.item().withProblem(problem));
                each.remove();
            } else {
                claimed.forEach(slot -> holders.put(slot, read.item().path()));
            }
        }
    }

    /**
     * A document read from files.
     *
     * @param id         the id it gets
     * @param item       the file or directory it was read from
     * @param recognizer the format that read it
     * @param tree       its content, encoded by its module's codec
     * @param languages  the languages it works in, empty if its type does not work in languages
     * @param place      the path of the format's own place in the upload
     * @param unresolved the paths its format asked for that found nothing, in the order asked
     * @param named      the paths of the upload's files its format found
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record Read(@NotNull String id,
                        @NotNull LayoutPlan.Item item,
                        @NotNull LayoutPlan.Recognizer recognizer,
                        @NotNull JsonNode tree,
                        @NotNull List<String> languages,
                        @NotNull String place,
                        @NotNull Set<String> unresolved,
                        @NotNull Set<String> named) {

        /**
         * Returns the document with other content.
         *
         * @param content   the content
         * @param languages its languages
         * @return the copy
         */
        @NotNull
        Read with(@NotNull final JsonNode content, @NotNull final List<String> languages) {
            return new Read(this.id, this.item, this.recognizer, content, languages, this.place, this.unresolved,
                    this.named);
        }

        /**
         * Returns the place of the document's folder, for the import's notes.
         *
         * @return the folder's path in the upload, empty at the top
         */
        @NotNull
        String folder() {
            return this.item.folder();
        }
    }

    /**
     * What reading files gave.
     *
     * @param tree      the content, or {@code null} if reading failed
     * @param languages the languages it works in
     * @param problem   why reading failed, or {@code null}
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private record ReadResult(@Nullable JsonNode tree, @NotNull List<String> languages, @Nullable String problem) {
    }

    /**
     * The documents of an upload as they were read, for the linking pass.
     *
     * <p>Contents are decoded when a type is first asked for; a document whose content does not decode is left out.
     *
     * @author Erik Pförtner
     * @since 0.1.0
     */
    private static final class ImportedDocuments implements ProjectDocuments {

        /**
         * The documents as read.
         */
        @NotNull
        private final List<Read> reads;

        /**
         * The documents decoded so far, by type.
         */
        @NotNull
        private final Map<DocumentType<?>, List<ProjectDocument<?>>> decoded = new HashMap<>();

        /**
         * Creates the view.
         *
         * @param reads the documents as read
         */
        ImportedDocuments(@NotNull final List<Read> reads) {
            this.reads = List.copyOf(reads);
        }

        /**
         * Lists the documents of a type the upload brings.
         *
         * @param <T>  the content type
         * @param type the document type
         * @return the documents, ordered by name and then by id
         * @throws NullPointerException if {@code type} is {@code null}
         */
        @NotNull
        @Override
        @SuppressWarnings("unchecked")
        public <T> List<ProjectDocument<T>> documents(@NotNull final DocumentType<T> type) {
            Objects.requireNonNull(type, "type");
            return (List<ProjectDocument<T>>) (List<?>) this.decoded.computeIfAbsent(type, this::decode);
        }

        /**
         * Decodes the documents of a type.
         *
         * @param type the document type
         * @return the documents, ordered by name and then by id
         */
        @NotNull
        private List<ProjectDocument<?>> decode(@NotNull final DocumentType<?> type) {
            final List<ProjectDocument<?>> found = new ArrayList<>();
            for (final Read read : this.reads) {
                final DocumentDefinition<?> definition = read.recognizer().definition();
                if (definition.type().equals(type)) {
                    decoded(definition, read).ifPresent(found::add);
                }
            }
            found.sort(Comparator.comparing((ProjectDocument<?> document) -> document.name())
                    .thenComparing(ProjectDocument::id));
            return List.copyOf(found);
        }

        /**
         * Decodes one document.
         *
         * @param <T>        the content type
         * @param definition the document type
         * @param read       the document as read
         * @return the document, or empty if it does not decode
         */
        @NotNull
        private static <T> Optional<ProjectDocument<?>> decoded(@NotNull final DocumentDefinition<T> definition,
                                                               @NotNull final Read read) {
            return definition.codec().parse(JsonNodeOps.INSTANCE, read.tree()).result().map(content ->
                    new ProjectDocument<>(definition.type(), read.id(), read.item().name(), content));
        }
    }
}
